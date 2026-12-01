package lk.coopfed.knoweb.m5inventory.internal.consumers;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.AuditFacade;
import lk.coopfed.knoweb.kernel.api.CommandHandler;
import lk.coopfed.knoweb.kernel.api.EventPublisher;
import lk.coopfed.knoweb.kernel.api.Handles;
import lk.coopfed.knoweb.kernel.api.PolicyClass;
import lk.coopfed.knoweb.kernel.api.ProblemException;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.kernel.api.Subject;
import lk.coopfed.knoweb.m2catalogue.api.BatchRegistration;
import lk.coopfed.knoweb.m2catalogue.api.RegisterBatch;
import lk.coopfed.knoweb.m2catalogue.api.RegisteredBatch;
import lk.coopfed.knoweb.m2catalogue.query.BatchQueries;
import lk.coopfed.knoweb.m2catalogue.query.BatchView;
import lk.coopfed.knoweb.m5inventory.api.LotCondition;
import lk.coopfed.knoweb.m5inventory.api.Movement;
import lk.coopfed.knoweb.m5inventory.api.MovementType;
import lk.coopfed.knoweb.m5inventory.api.PostMovements;
import lk.coopfed.knoweb.m5inventory.api.PostedMovement;
import lk.coopfed.knoweb.m5inventory.api.RepackExecuted;
import lk.coopfed.knoweb.m5inventory.api.StockLedger;
import lk.coopfed.knoweb.m5inventory.internal.control.ControlPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies a repack bundle uploaded by an offline primary till (TILL-SHOP-03, doc 25A §7.4 &amp; §10 M5-12).
 * Consumes source batch, registers synthetic output batch, and produces output stock at the shop location.
 */
@Service
@CommandHandler(permission = "inv.stock.view")
class ApplyRepackBundleHandler implements Handles<ApplyRepackBundle, Integer> {

    static final String AUDIT_EXECUTED = "REPACK_EXECUTED";
    static final String AUDIT_YIELD_EXCEPTION = "REPACK_YIELD_EXCEPTION";

    private final ConsumerStore store;
    private final ControlPolicy policy;
    private final BatchQueries batches;
    private final BatchRegistration registration;
    private final StockLedger ledger;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final AuditFacade audit;
    private final EventPublisher events;

    ApplyRepackBundleHandler(
            ConsumerStore store,
            ControlPolicy policy,
            BatchQueries batches,
            BatchRegistration registration,
            StockLedger ledger,
            JdbcTemplate jdbc,
            Clock clock,
            AuditFacade audit,
            EventPublisher events) {
        this.store = store;
        this.policy = policy;
        this.batches = batches;
        this.registration = registration;
        this.ledger = ledger;
        this.jdbc = jdbc;
        this.clock = clock;
        this.audit = audit;
        this.events = events;
    }

    @Override
    @Transactional
    public Integer handle(ApplyRepackBundle command, ScopeContext scope) {
        if (scope == null
                || scope.policyClass() != PolicyClass.OWN
                || scope.entityId() == null
                || scope.locationId() == null) {
            throw new ProblemException("m5.sale.location_required");
        }
        if (command.documentId() == null) {
            throw new ProblemException("m5.ledger.document_required");
        }
        if (command.locationId() != null && !command.locationId().equals(scope.locationId())) {
            throw new ProblemException("m5.location.not_in_scope");
        }
        if (command.actualOutputQty() == null || command.actualOutputQty().compareTo(BigDecimal.ZERO) <= 0) {
            throw new ProblemException("m5.repack.qty_invalid");
        }

        // Idempotency: avoid double-applying uploaded repack
        if (store.repackExists(command.documentId()) || store.movementsCiting(command.documentId()) > 0) {
            return 0;
        }

        ConsumerStore.RepackRecipeRow recipe = command.recipeId() != null
                ? store.repackRecipe(command.recipeId()).orElse(null)
                : null;
        if (recipe == null) {
            throw new ProblemException("m5.recipe.not_found");
        }

        UUID locationId = scope.locationId();
        Timestamp executedAt =
                command.executedAt() != null ? Timestamp.from(command.executedAt()) : Timestamp.from(clock.instant());

        // Resolve input batch: find from explicitly referenced lot or first available GOOD lot of input SKU
        UUID inputBatchId = null;
        if (command.inputLotIds() != null && !command.inputLotIds().isEmpty()) {
            List<Map<String, Object>> found = jdbc.queryForList(
                    "select batch_id, sku_id from inventory.stock_lot where stock_lot_id = ? and location_id = ?",
                    command.inputLotIds().get(0),
                    locationId);
            if (found.isEmpty()) {
                throw new ProblemException("m5.repack.insufficient_stock");
            }
            UUID lotSkuId = (UUID) found.get(0).get("sku_id");
            if (!lotSkuId.equals(recipe.inputSkuId())) {
                throw new ProblemException("m5.repack.input_mismatch");
            }
            inputBatchId = (UUID) found.get(0).get("batch_id");
        } else {
            List<UUID> found = jdbc.queryForList(
                    """
                    select batch_id from inventory.stock_lot
                     where location_id = ? and sku_id = ? and condition = 'GOOD' and qty_on_hand > 0
                     order by expiry_date nulls last, received_at limit 1
                    """,
                    UUID.class,
                    locationId,
                    recipe.inputSkuId());
            if (!found.isEmpty()) {
                inputBatchId = found.get(0);
            }
        }
        if (inputBatchId == null) {
            throw new ProblemException("m5.repack.insufficient_stock");
        }

        BatchView inputBatch = batches.getBatch(inputBatchId, scope).orElse(null);

        // Input consumption scaled from recipe if not specified: inputQty = actualOutputQty * (recipe.inputQty /
        // recipe.outputQty)
        BigDecimal consumedQty = command.inputQty() != null
                ? command.inputQty()
                : command.actualOutputQty()
                        .multiply(recipe.inputQty())
                        .divide(recipe.outputQty(), 3, RoundingMode.HALF_UP);

        BigDecimal onHand = store.goodOnHand(locationId, inputBatchId);
        if (onHand.compareTo(consumedQty) < 0) {
            throw new ProblemException("m5.repack.insufficient_stock", Map.of("batchId", inputBatchId));
        }

        BigDecimal expectedOutput = consumedQty
                .multiply(recipe.outputQty())
                .multiply(BigDecimal.valueOf(100).subtract(recipe.expectedLossPct()))
                .divide(recipe.inputQty().multiply(BigDecimal.valueOf(100)), 3, RoundingMode.HALF_UP);

        BigDecimal yieldTol = expectedOutput
                .multiply(policy.repackYieldTolerancePct(scope))
                .divide(BigDecimal.valueOf(100), 3, RoundingMode.HALF_UP);
        if (command.actualOutputQty().compareTo(expectedOutput.add(yieldTol)) > 0) {
            throw new ProblemException(
                    "m5.repack.yield_out_of_range",
                    Map.of("actual", command.actualOutputQty(), "expected", expectedOutput));
        }

        // Post REPACK_CONSUME
        List<PostedMovement> consumed = ledger.post(
                new PostMovements(
                        command.documentId(),
                        null,
                        null,
                        List.of(new Movement(
                                locationId,
                                inputBatchId,
                                LotCondition.GOOD,
                                MovementType.REPACK_CONSUME,
                                consumedQty.negate(),
                                null,
                                null))),
                scope);

        BigDecimal inputCost = consumed.get(0).unitCostAtMovement();
        BigDecimal outputCost =
                consumedQty.multiply(inputCost).divide(command.actualOutputQty(), 4, RoundingMode.HALF_UP);

        // Register or resolve output batch in M2
        UUID outputBatchId = command.outputBatchId();
        if (outputBatchId == null || batches.getBatch(outputBatchId, scope).isEmpty()) {
            RegisteredBatch registered = registration.register(
                    new RegisterBatch(
                            recipe.outputSkuId(),
                            null,
                            null,
                            null,
                            inputBatch != null ? inputBatch.expiryDate() : null,
                            null,
                            command.documentId(),
                            "RPK-" + command.documentId().toString().substring(0, 8),
                            1),
                    scope);
            outputBatchId = registered.batchId();
        }

        // Post REPACK_PRODUCE
        ledger.post(
                new PostMovements(
                        command.documentId(),
                        null,
                        null,
                        List.of(new Movement(
                                locationId,
                                outputBatchId,
                                LotCondition.GOOD,
                                MovementType.REPACK_PRODUCE,
                                command.actualOutputQty(),
                                outputCost,
                                null))),
                scope);

        BigDecimal variance = expectedOutput.subtract(command.actualOutputQty());

        jdbc.update(
                """
                insert into inventory.repack
                    (repack_id, owner_entity_id, location_id, recipe_id, input_batch_id, input_sku_id, input_qty,
                     input_unit_cost, output_sku_id, output_batch_id, expected_output_qty, actual_output_qty,
                     variance_qty, output_unit_cost, executed_by, executed_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                command.documentId(),
                scope.entityId(),
                locationId,
                recipe.recipeId(),
                inputBatchId,
                recipe.inputSkuId(),
                consumedQty,
                inputCost,
                recipe.outputSkuId(),
                outputBatchId,
                expectedOutput,
                command.actualOutputQty(),
                variance,
                outputCost,
                command.operatorUserId(),
                executedAt);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("repackId", command.documentId());
        after.put("locationId", locationId);
        after.put("recipeId", recipe.recipeId());
        after.put("outputBatchId", outputBatchId);
        after.put("actualOutputQty", command.actualOutputQty());
        after.put("varianceQty", variance);

        audit.record(
                AUDIT_EXECUTED,
                Subject.of("repack", command.documentId()),
                null,
                after,
                scope,
                "Repack bundle uploaded by till executed");

        if (command.actualOutputQty().compareTo(expectedOutput.subtract(yieldTol)) < 0) {
            audit.record(
                    AUDIT_YIELD_EXCEPTION,
                    Subject.of("repack", command.documentId()),
                    null,
                    after,
                    scope,
                    "Repack bundle from till produced below expected yield tolerance");
        }

        events.publish(new RepackExecuted(
                command.documentId(),
                scope.entityId(),
                locationId,
                recipe.recipeId(),
                outputBatchId,
                command.actualOutputQty(),
                variance));

        return 2;
    }
}
