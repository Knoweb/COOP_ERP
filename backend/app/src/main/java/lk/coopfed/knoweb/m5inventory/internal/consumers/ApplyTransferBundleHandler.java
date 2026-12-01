package lk.coopfed.knoweb.m5inventory.internal.consumers;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.AuditFacade;
import lk.coopfed.knoweb.kernel.api.CommandHandler;
import lk.coopfed.knoweb.kernel.api.EventPublisher;
import lk.coopfed.knoweb.kernel.api.Handles;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.kernel.api.PolicyClass;
import lk.coopfed.knoweb.kernel.api.ProblemException;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.kernel.api.Subject;
import lk.coopfed.knoweb.m5inventory.api.LotCondition;
import lk.coopfed.knoweb.m5inventory.api.Movement;
import lk.coopfed.knoweb.m5inventory.api.MovementType;
import lk.coopfed.knoweb.m5inventory.api.PostMovements;
import lk.coopfed.knoweb.m5inventory.api.PostedMovement;
import lk.coopfed.knoweb.m5inventory.api.StockLedger;
import lk.coopfed.knoweb.m5inventory.api.TransferIssued;
import lk.coopfed.knoweb.m5inventory.internal.control.StockOnHand;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies a stock transfer bundle uploaded by an offline primary till (TILL-SHOP-03, doc 25A §7.4 &amp; §10 M5-13).
 * Posts TRANSFER_OUT movements at the source shop and records the transfer in transit.
 */
@Service
@CommandHandler(permission = "inv.stock.view")
class ApplyTransferBundleHandler implements Handles<ApplyTransferBundle, Integer> {

    static final String AUDIT_ISSUED = "TRANSFER_ISSUED";

    private final ConsumerStore store;
    private final StockOnHand stock;
    private final StockLedger ledger;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final AuditFacade audit;
    private final EventPublisher events;

    ApplyTransferBundleHandler(
            ConsumerStore store,
            StockOnHand stock,
            StockLedger ledger,
            JdbcTemplate jdbc,
            Clock clock,
            AuditFacade audit,
            EventPublisher events) {
        this.store = store;
        this.stock = stock;
        this.ledger = ledger;
        this.jdbc = jdbc;
        this.clock = clock;
        this.audit = audit;
        this.events = events;
    }

    @Override
    @Transactional
    public Integer handle(ApplyTransferBundle command, ScopeContext scope) {
        if (scope == null
                || scope.policyClass() != PolicyClass.OWN
                || scope.entityId() == null
                || scope.locationId() == null) {
            throw new ProblemException("m5.sale.location_required");
        }
        if (command.documentId() == null) {
            throw new ProblemException("m5.ledger.document_required");
        }
        if (command.sourceLocationId() != null && !command.sourceLocationId().equals(scope.locationId())) {
            throw new ProblemException("m5.location.not_in_scope");
        }
        if (command.destinationLocationId() == null
                || command.destinationLocationId().equals(scope.locationId())) {
            throw new ProblemException("m5.transfer.same_location");
        }
        if (command.lines() == null || command.lines().isEmpty()) {
            throw new ProblemException("m5.transfer.lines_required");
        }

        // Idempotency: avoid double-applying uploaded transfer
        if (store.transferExists(command.documentId()) || store.movementsCiting(command.documentId()) > 0) {
            return 0;
        }

        UUID sourceLocationId = scope.locationId();
        Timestamp issuedAt =
                command.issuedAt() != null ? Timestamp.from(command.issuedAt()) : Timestamp.from(clock.instant());

        List<Movement> movements = new ArrayList<>();
        List<UUID> lineIds = new ArrayList<>();
        for (ApplyTransferBundle.Line line : command.lines()) {
            if (line.batchId() == null
                    || line.skuId() == null
                    || line.qty() == null
                    || line.qty().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ProblemException("m5.transfer.line_invalid");
            }
            UUID lineId = line.lineId() != null ? line.lineId() : Ids.next();
            lineIds.add(lineId);
            BigDecimal unitCost = line.unitCost();
            if (unitCost == null || unitCost.compareTo(BigDecimal.ZERO) == 0) {
                unitCost = stock.unitValue(line.skuId(), sourceLocationId, line.batchId(), "GOOD", scope);
            }
            if (unitCost == null) {
                unitCost = BigDecimal.ZERO;
            }
            movements.add(new Movement(
                    sourceLocationId,
                    line.batchId(),
                    LotCondition.GOOD,
                    MovementType.TRANSFER_OUT,
                    line.qty().negate(),
                    unitCost,
                    lineId));
        }

        List<PostedMovement> posted =
                ledger.post(new PostMovements(command.documentId(), null, null, movements), scope);

        jdbc.update(
                """
                insert into inventory.transfer
                    (transfer_id, owner_entity_id, location_id, to_location_id, issued_by, issued_at)
                values (?, ?, ?, ?, ?, ?)
                """,
                command.documentId(),
                scope.entityId(),
                sourceLocationId,
                command.destinationLocationId(),
                command.operatorUserId(),
                issuedAt);

        for (int i = 0; i < command.lines().size(); i++) {
            ApplyTransferBundle.Line line = command.lines().get(i);
            BigDecimal lineCost = i < posted.size() ? posted.get(i).unitCostAtMovement() : line.unitCost();
            if (lineCost == null) {
                lineCost = BigDecimal.ZERO;
            }
            jdbc.update(
                    """
                    insert into inventory.transfer_line
                        (line_id, transfer_id, owner_entity_id, location_id, to_location_id, line_no, batch_id, sku_id, qty, unit_cost)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    lineIds.get(i),
                    command.documentId(),
                    scope.entityId(),
                    sourceLocationId,
                    command.destinationLocationId(),
                    line.lineNo(),
                    line.batchId(),
                    line.skuId(),
                    line.qty(),
                    lineCost);
        }

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("transferId", command.documentId());
        after.put("fromLocationId", sourceLocationId);
        after.put("toLocationId", command.destinationLocationId());
        after.put("lines", command.lines().size());
        if (command.transferRequestId() != null) {
            after.put("transferRequestId", command.transferRequestId());
        }

        audit.record(
                AUDIT_ISSUED,
                Subject.of("transfer", command.documentId()),
                null,
                after,
                scope,
                "Transfer bundle uploaded by till issued in transit");

        events.publish(new TransferIssued(
                command.documentId(),
                scope.entityId(),
                sourceLocationId,
                command.destinationLocationId(),
                command.lines().size(),
                command.transferRequestId()));

        return command.lines().size();
    }
}
