package lk.coopfed.knoweb.m5inventory.internal.consumers;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.LinkedHashMap;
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
import lk.coopfed.knoweb.m5inventory.api.LossCategory;
import lk.coopfed.knoweb.m5inventory.api.WriteOffRequested;
import lk.coopfed.knoweb.m5inventory.internal.control.ControlPolicy;
import lk.coopfed.knoweb.m5inventory.internal.control.StockOnHand;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies a write-off bundle uploaded by an offline primary till (TILL-SHOP-03, doc 25A §7.4 &amp; §10 M5-11).
 * Creates the WOF document in DRAFT status awaiting online supervisor witness/approval per H-03 rules.
 */
@Service
@CommandHandler(permission = "inv.stock.view")
class ApplyWriteOffBundleHandler implements Handles<ApplyWriteOffBundle, Integer> {

    static final String AUDIT_REQUESTED = "WRITEOFF_REQUESTED";

    private final ConsumerStore store;
    private final ControlPolicy policy;
    private final StockOnHand stock;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final AuditFacade audit;
    private final EventPublisher events;

    ApplyWriteOffBundleHandler(
            ConsumerStore store,
            ControlPolicy policy,
            StockOnHand stock,
            JdbcTemplate jdbc,
            Clock clock,
            AuditFacade audit,
            EventPublisher events) {
        this.store = store;
        this.policy = policy;
        this.stock = stock;
        this.jdbc = jdbc;
        this.clock = clock;
        this.audit = audit;
        this.events = events;
    }

    @Override
    @Transactional
    public Integer handle(ApplyWriteOffBundle command, ScopeContext scope) {
        if (scope == null
                || scope.policyClass() != PolicyClass.OWN
                || scope.entityId() == null
                || scope.locationId() == null) {
            throw new ProblemException("m5.sale.location_required");
        }
        if (command.documentId() == null) {
            throw new ProblemException("m5.ledger.document_required");
        }
        if (command.category() == null || command.category().isBlank()) {
            throw new ProblemException("m5.writeoff.category_required");
        }
        if (command.lines() == null || command.lines().isEmpty()) {
            throw new ProblemException("m5.writeoff.lines_required");
        }
        if (command.locationId() != null && !command.locationId().equals(scope.locationId())) {
            throw new ProblemException("m5.location.not_in_scope");
        }

        // Idempotency: avoid double-inserting write-off document
        if (store.writeOffExists(command.documentId())) {
            return 0;
        }

        LossCategory lossCategory;
        try {
            lossCategory = LossCategory.valueOf(command.category().strip().toUpperCase());
        } catch (IllegalArgumentException e) {
            lossCategory = LossCategory.OTHER;
        }

        UUID locationId = scope.locationId();
        Timestamp issuedAt =
                command.issuedAt() != null ? Timestamp.from(command.issuedAt()) : Timestamp.from(clock.instant());

        BigDecimal totalValue = BigDecimal.ZERO;
        boolean zeroCostLine = false;

        for (ApplyWriteOffBundle.Line line : command.lines()) {
            if (line.batchId() == null
                    || line.skuId() == null
                    || line.qty() == null
                    || line.qty().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ProblemException("m5.writeoff.line_invalid");
            }
            BigDecimal unitCost = line.unitCost();
            if (unitCost == null || unitCost.compareTo(BigDecimal.ZERO) == 0) {
                unitCost = stock.unitValue(line.skuId(), locationId, line.batchId(), "GOOD", scope);
            }
            if (unitCost == null || unitCost.compareTo(BigDecimal.ZERO) == 0) {
                zeroCostLine = true;
                unitCost = BigDecimal.ZERO;
            }
            totalValue = totalValue.add(line.qty().multiply(unitCost));
        }

        int band = policy.band(totalValue, zeroCostLine, scope);

        jdbc.update(
                """
                insert into inventory.write_off
                    (write_off_id, owner_entity_id, location_id, category, note, status, requested_by, requested_at,
                     value, band, witness_user_id, remote_witness)
                values (?, ?, ?, ?, ?, 'DRAFT', ?, ?, ?, ?, ?, false)
                """,
                command.documentId(),
                scope.entityId(),
                locationId,
                lossCategory.name(),
                command.reason(),
                command.operatorUserId(),
                issuedAt,
                totalValue,
                band,
                command.witnessUserId());

        for (ApplyWriteOffBundle.Line line : command.lines()) {
            UUID lineId = line.lineId() != null ? line.lineId() : Ids.next();
            String condition = line.condition() != null ? line.condition().toUpperCase() : "GOOD";
            if (!"GOOD".equals(condition) && !"DAMAGED".equals(condition)) {
                condition = "GOOD";
            }
            jdbc.update(
                    """
                    insert into inventory.write_off_line
                        (line_id, write_off_id, owner_entity_id, location_id, line_no, batch_id, sku_id, condition, qty)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    lineId,
                    command.documentId(),
                    scope.entityId(),
                    locationId,
                    line.lineNo(),
                    line.batchId(),
                    line.skuId(),
                    condition,
                    line.qty());
        }

        if (command.attachments() != null) {
            for (ApplyWriteOffBundle.Attachment att : command.attachments()) {
                jdbc.update(
                        """
                        insert into inventory.write_off_photo
                            (attachment_id, write_off_id, owner_entity_id, location_id, added_by, added_at)
                        values (?, ?, ?, ?, ?, ?)
                        """,
                        att.attachmentId(),
                        command.documentId(),
                        scope.entityId(),
                        locationId,
                        command.operatorUserId(),
                        issuedAt);
            }
        }

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("writeOffId", command.documentId());
        after.put("locationId", locationId);
        after.put("category", lossCategory.name());
        after.put("lines", command.lines().size());
        after.put("value", totalValue);
        after.put("band", band);

        audit.record(
                AUDIT_REQUESTED,
                Subject.of("write_off", command.documentId()),
                null,
                after,
                scope,
                "Write-off bundle uploaded by till drafted pending supervisor witness/approval");

        events.publish(new WriteOffRequested(
                command.documentId(),
                scope.entityId(),
                locationId,
                lossCategory.name(),
                command.lines().size()));

        return command.lines().size();
    }
}
