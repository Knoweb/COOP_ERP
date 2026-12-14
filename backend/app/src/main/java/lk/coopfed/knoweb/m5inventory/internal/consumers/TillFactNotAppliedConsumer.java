package lk.coopfed.knoweb.m5inventory.internal.consumers;

import com.fasterxml.jackson.databind.JsonNode;
import lk.coopfed.knoweb.kernel.api.Handles;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import org.springframework.stereotype.Component;

/**
 * Fallback consumer for till facts M5 has no dedicated hook for yet (wave 2, M5-04; AGENTS.md:
 * "never reject a fact uploaded by a till for a business reason; apply it and flag it").
 *
 * <p>The till's {@code count.recorded.v1}, {@code writeoff.requested.v1}, {@code repack.executed.v1}
 * and {@code transfer.issued.v1} bundles each have their dedicated hooks in {@link CountBundleConsumer},
 * {@link WriteOffBundleConsumer}, {@link RepackBundleConsumer}, and {@link TransferBundleConsumer} (TILL-SHOP-03).
 */
@Component
class TillFactNotAppliedConsumer {

    static final String CONSUMER = "m5.till-facts-not-applied";

    private final Handles<RecordTillFactNotApplied, Void> record;

    TillFactNotAppliedConsumer(Handles<RecordTillFactNotApplied, Void> record) {
        this.record = record;
    }

    static final String COUNT_RECORDED = "count.recorded.v1";
    static final String WRITEOFF_REQUESTED = "writeoff.requested.v1";
    static final String REPACK_EXECUTED = "repack.executed.v1";
    static final String TRANSFER_ISSUED = "transfer.issued.v1";

    public void onCountRecorded(JsonNode payload, ScopeContext scope) {
        flag(COUNT_RECORDED, payload, scope);
    }

    public void onWriteOffRequested(JsonNode payload, ScopeContext scope) {
        flag(WRITEOFF_REQUESTED, payload, scope);
    }

    public void onRepackExecuted(JsonNode payload, ScopeContext scope) {
        flag(REPACK_EXECUTED, payload, scope);
    }

    public void onTransferIssued(JsonNode payload, ScopeContext scope) {
        flag(TRANSFER_ISSUED, payload, scope);
    }

    public void flag(String factType, JsonNode payload, ScopeContext scope) {
        if (scope == null || scope.deviceId() == null) {
            return;
        }
        record.handle(
                new RecordTillFactNotApplied(factType, Payloads.uuid(payload.path("document"), "document_id")), scope);
    }
}
