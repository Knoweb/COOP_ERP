package lk.coopfed.knoweb.m5inventory.internal.consumers;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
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
import lk.coopfed.knoweb.m5inventory.api.CountSubmitted;
import lk.coopfed.knoweb.m5inventory.api.LotCondition;
import lk.coopfed.knoweb.m5inventory.api.Movement;
import lk.coopfed.knoweb.m5inventory.api.MovementType;
import lk.coopfed.knoweb.m5inventory.api.PostMovements;
import lk.coopfed.knoweb.m5inventory.api.StockLedger;
import lk.coopfed.knoweb.m5inventory.internal.control.ControlPolicy;
import lk.coopfed.knoweb.m5inventory.internal.control.StockOnHand;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies a stock count bundle uploaded by an offline primary till (TILL-SHOP-03, doc 25A §7.4 &amp; §10 M5-09).
 * Evaluates tolerances: in-tolerance counts post COUNT_ADJUST movements immediately; variances outside tolerance
 * transition to VARIANCE_REVIEW pending supervisor approval.
 */
@Service
@CommandHandler(permission = "inv.stock.view")
class ApplyCountBundleHandler implements Handles<ApplyCountBundle, Integer> {

    static final String AUDIT_SUBMITTED = "COUNT_SUBMITTED";
    static final String AUDIT_TOLERANCE_CLEARED = "COUNT_TOLERANCE_CLEARED";

    private final ConsumerStore store;
    private final ControlPolicy policy;
    private final StockOnHand stock;
    private final StockLedger ledger;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final AuditFacade audit;
    private final EventPublisher events;

    ApplyCountBundleHandler(
            ConsumerStore store,
            ControlPolicy policy,
            StockOnHand stock,
            StockLedger ledger,
            JdbcTemplate jdbc,
            Clock clock,
            AuditFacade audit,
            EventPublisher events) {
        this.store = store;
        this.policy = policy;
        this.stock = stock;
        this.ledger = ledger;
        this.jdbc = jdbc;
        this.clock = clock;
        this.audit = audit;
        this.events = events;
    }

    @Override
    @Transactional
    public Integer handle(ApplyCountBundle command, ScopeContext scope) {
        if (scope == null
                || scope.policyClass() != PolicyClass.OWN
                || scope.entityId() == null
                || scope.locationId() == null) {
            throw new ProblemException("m5.sale.location_required");
        }
        if (command.documentId() == null) {
            throw new ProblemException("m5.ledger.document_required");
        }
        if (command.lines() == null || command.lines().isEmpty()) {
            throw new ProblemException("m5.count.lines_required");
        }
        if (command.locationId() != null && !command.locationId().equals(scope.locationId())) {
            throw new ProblemException("m5.location.not_in_scope");
        }

        UUID locationId = scope.locationId();
        UUID taskId = command.taskId();
        if (taskId == null) {
            taskId = store.openCountTaskAt(locationId).orElse(command.documentId());
        }

        // Idempotency: avoid double-applying uploaded count
        if (store.movementsCiting(command.documentId()) > 0 || isTaskSubmitted(taskId)) {
            return 0;
        }

        Timestamp issuedAt =
                command.issuedAt() != null ? Timestamp.from(command.issuedAt()) : Timestamp.from(clock.instant());

        if (!store.countTaskExists(taskId)) {
            jdbc.update(
                    """
                    insert into inventory.count_task
                        (task_id, owner_entity_id, location_id, scope_kind, scope_sku_ids, scheduled_for, status, scheduled_at, started_at)
                    values (?, ?, ?, 'FULL', '{}', ?, 'COUNTING', ?, ?)
                    """,
                    taskId,
                    scope.entityId(),
                    locationId,
                    LocalDate.now(clock),
                    issuedAt,
                    issuedAt);
        }

        List<Movement> adjustmentsToPost = new ArrayList<>();
        BigDecimal totalReviewValue = BigDecimal.ZERO;
        BigDecimal totalAutopostValue = BigDecimal.ZERO;
        int reviewLines = 0;
        int postedLines = 0;

        for (ApplyCountBundle.Line line : command.lines()) {
            if (line.batchId() == null || line.skuId() == null) {
                throw new ProblemException("m5.count.line_invalid");
            }
            if (!line.skipped()
                    && (line.countedQty() == null || line.countedQty().compareTo(BigDecimal.ZERO) < 0)) {
                throw new ProblemException("m5.count.line_invalid");
            }
            UUID lineId = line.lineId() != null ? line.lineId() : Ids.next();
            String condition = line.condition() != null ? line.condition().toUpperCase() : "GOOD";
            if (!"GOOD".equals(condition) && !"DAMAGED".equals(condition)) {
                condition = "GOOD";
            }
            BigDecimal expectedQty = line.expectedQty() != null ? line.expectedQty() : BigDecimal.ZERO;

            if (line.skipped()) {
                jdbc.update(
                        """
                        insert into inventory.count_line
                            (line_id, task_id, owner_entity_id, location_id, line_no, batch_id, sku_id, condition,
                             expected_qty, counted_qty, skip_reason, variance_qty, unit_cost, variance_value, within_tolerance)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, null, ?, 0, 0, 0, true)
                        """,
                        lineId,
                        taskId,
                        scope.entityId(),
                        locationId,
                        line.lineNo(),
                        line.batchId(),
                        line.skuId(),
                        condition,
                        expectedQty,
                        line.skipReason() != null ? line.skipReason() : "SKIPPED");
                continue;
            }

            BigDecimal counted = line.countedQty() != null ? line.countedQty() : BigDecimal.ZERO;
            List<Map<String, Object>> lotRows = jdbc.queryForList(
                    """
                    select qty_on_hand, coalesce(unit_cost, 0) as unit_cost
                      from inventory.stock_lot
                     where location_id = ? and batch_id = ? and condition = ?
                    """,
                    locationId,
                    line.batchId(),
                    condition);

            BigDecimal currentOnHand = lotRows.isEmpty()
                    ? expectedQty
                    : (BigDecimal) lotRows.get(0).get("qty_on_hand");
            BigDecimal unitCost = lotRows.isEmpty()
                    ? stock.unitValue(line.skuId(), locationId, line.batchId(), condition, scope)
                    : (BigDecimal) lotRows.get(0).get("unit_cost");
            if (unitCost == null) {
                unitCost = BigDecimal.ZERO;
            }

            BigDecimal varianceQty = counted.subtract(currentOnHand);
            BigDecimal varianceVal = varianceQty.abs().multiply(unitCost);

            boolean withinQty = policy.withinTolerance(varianceQty, currentOnHand, scope);
            boolean withinVal = policy.withinValueTolerance(varianceVal, scope);
            boolean withinTolerance = withinQty && withinVal;

            jdbc.update(
                    """
                    insert into inventory.count_line
                        (line_id, task_id, owner_entity_id, location_id, line_no, batch_id, sku_id, condition,
                         expected_qty, counted_qty, skip_reason, variance_qty, unit_cost, variance_value, within_tolerance)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, null, ?, ?, ?, ?)
                    """,
                    lineId,
                    taskId,
                    scope.entityId(),
                    locationId,
                    line.lineNo(),
                    line.batchId(),
                    line.skuId(),
                    condition,
                    currentOnHand,
                    counted,
                    varianceQty,
                    unitCost,
                    varianceVal,
                    withinTolerance);

            if (withinTolerance) {
                totalAutopostValue = totalAutopostValue.add(varianceVal);
                if (varianceQty.compareTo(BigDecimal.ZERO) != 0) {
                    adjustmentsToPost.add(new Movement(
                            locationId,
                            line.batchId(),
                            LotCondition.valueOf(condition),
                            MovementType.COUNT_ADJUST,
                            varianceQty,
                            null,
                            line.lineId()));
                }
                postedLines++;
            } else {
                totalReviewValue = totalReviewValue.add(varianceVal);
                reviewLines++;
            }
        }

        boolean canAutopost = reviewLines == 0 && totalAutopostValue.compareTo(policy.autopostValueCap(scope)) <= 0;
        Integer reviewBand = null;

        if (canAutopost) {
            if (!adjustmentsToPost.isEmpty()) {
                ledger.post(new PostMovements(command.documentId(), null, null, adjustmentsToPost), scope);
            }
            jdbc.update(
                    """
                    update inventory.count_task
                       set status = 'CLOSED', outcome = 'POSTED', submitted_by = ?, submitted_at = ?
                     where task_id = ?
                    """,
                    command.operatorUserId(),
                    issuedAt,
                    taskId);

            Map<String, Object> after = new LinkedHashMap<>();
            after.put("taskId", taskId);
            after.put("documentId", command.documentId());
            after.put("outcome", "POSTED");
            after.put("postedLines", postedLines);
            audit.record(
                    AUDIT_TOLERANCE_CLEARED,
                    Subject.of("count_task", taskId),
                    null,
                    after,
                    scope,
                    "Count bundle from till cleared within tolerance and posted");
        } else {
            reviewBand = policy.band(totalReviewValue, scope);
            jdbc.update(
                    """
                    update inventory.count_task
                       set status = 'VARIANCE_REVIEW', review_value = ?, review_band = ?, submitted_by = ?, submitted_at = ?
                     where task_id = ?
                    """,
                    totalReviewValue,
                    reviewBand,
                    command.operatorUserId(),
                    issuedAt,
                    taskId);

            Map<String, Object> after = new LinkedHashMap<>();
            after.put("taskId", taskId);
            after.put("documentId", command.documentId());
            after.put("reviewValue", totalReviewValue);
            after.put("reviewBand", reviewBand);
            audit.record(
                    AUDIT_SUBMITTED,
                    Subject.of("count_task", taskId),
                    null,
                    after,
                    scope,
                    "Count bundle from till submitted with variances requiring review");
        }

        events.publish(new CountSubmitted(
                taskId,
                scope.entityId(),
                locationId,
                command.lines().size(),
                canAutopost ? postedLines : 0,
                canAutopost ? 0 : reviewLines,
                canAutopost ? BigDecimal.ZERO : totalReviewValue,
                reviewBand));

        return adjustmentsToPost.size();
    }

    private boolean isTaskSubmitted(UUID taskId) {
        if (!store.countTaskExists(taskId)) {
            return false;
        }
        Integer count = jdbc.queryForObject(
                "select count(*) from inventory.count_task where task_id = ? and status in ('CLOSED', 'VARIANCE_REVIEW')",
                Integer.class,
                taskId);
        return count != null && count > 0;
    }
}
