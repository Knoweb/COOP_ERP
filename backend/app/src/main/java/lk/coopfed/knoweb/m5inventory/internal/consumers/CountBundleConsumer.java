package lk.coopfed.knoweb.m5inventory.internal.consumers;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lk.coopfed.knoweb.kernel.api.EventConsumer;
import lk.coopfed.knoweb.kernel.api.Handles;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code count.recorded.v1} bundles uploaded by offline primary tills (doc 32 §3.1, doc 25A §7.4).
 */
@Component
class CountBundleConsumer {

    static final String CONSUMER = "m5.count-bundles";
    static final String COUNT_RECORDED = "count.recorded.v1";

    private final Handles<ApplyCountBundle, Integer> handler;

    CountBundleConsumer(Handles<ApplyCountBundle, Integer> handler) {
        this.handler = handler;
    }

    @EventConsumer(types = COUNT_RECORDED, consumer = CONSUMER)
    public void onCountRecorded(JsonNode payload, ScopeContext scope) {
        if (scope == null || scope.deviceId() == null) {
            return;
        }

        JsonNode document = payload.path("document");
        JsonNode linesNode = payload.path("lines");
        JsonNode countNode = payload.path("count");

        List<ApplyCountBundle.Line> lines = new ArrayList<>();
        for (JsonNode line : linesNode) {
            java.util.UUID lineId = Payloads.uuid(line, "line_id");
            if (lineId == null) {
                lineId = lk.coopfed.knoweb.kernel.api.Ids.next();
            }
            java.math.BigDecimal countedQty = line.hasNonNull("counted_qty")
                    ? Payloads.decimal(line, "counted_qty")
                    : Payloads.decimal(line, "qty");
            java.math.BigDecimal expectedQty = Payloads.decimal(line, "expected_qty");
            String cond = line.path("condition").asText("GOOD");
            if (!"GOOD".equalsIgnoreCase(cond) && !"DAMAGED".equalsIgnoreCase(cond)) {
                cond = "GOOD";
            }
            lines.add(new ApplyCountBundle.Line(
                    lineId,
                    line.path("line_no").asInt(1),
                    Payloads.uuid(line, "sku_id"),
                    Payloads.uuid(line, "batch_id"),
                    cond.toUpperCase(),
                    countedQty,
                    expectedQty,
                    line.path("skipped").asBoolean(false),
                    line.path("skip_reason").asText(null)));
        }

        String issued = document.path("issued_at").asText(null);
        Instant issuedAt = issued != null && !issued.isBlank() ? Instant.parse(issued) : null;

        handler.handle(
                new ApplyCountBundle(
                        Payloads.uuid(document, "document_id"),
                        Payloads.uuid(countNode, "task_id"),
                        countNode.hasNonNull("snapshot_version")
                                ? countNode.path("snapshot_version").asLong()
                                : null,
                        Payloads.uuid(document, "location_id"),
                        issuedAt,
                        Payloads.uuid(document, "operator_user_id"),
                        lines),
                scope);
    }
}
