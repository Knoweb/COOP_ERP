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
 * Consumes {@code writeoff.requested.v1} bundles uploaded by offline primary tills (doc 32 §3.1, doc 25A §7.4).
 */
@Component
class WriteOffBundleConsumer {

    static final String CONSUMER = "m5.writeoff-bundles";
    static final String WRITEOFF_REQUESTED = "writeoff.requested.v1";

    private final Handles<ApplyWriteOffBundle, Integer> handler;

    WriteOffBundleConsumer(Handles<ApplyWriteOffBundle, Integer> handler) {
        this.handler = handler;
    }

    @EventConsumer(types = WRITEOFF_REQUESTED, consumer = CONSUMER)
    public void onWriteOffRequested(JsonNode payload, ScopeContext scope) {
        if (scope == null || scope.deviceId() == null) {
            return;
        }

        JsonNode document = payload.path("document");
        JsonNode linesNode = payload.path("lines");
        JsonNode writeoffNode = payload.path("writeoff");
        JsonNode attachmentsNode = payload.path("attachments");

        List<ApplyWriteOffBundle.Line> lines = new ArrayList<>();
        for (JsonNode line : linesNode) {
            java.util.UUID lineId = Payloads.uuid(line, "line_id");
            if (lineId == null) {
                lineId = lk.coopfed.knoweb.kernel.api.Ids.next();
            }
            String cond = line.path("condition").asText("GOOD");
            if (!"GOOD".equalsIgnoreCase(cond) && !"DAMAGED".equalsIgnoreCase(cond)) {
                cond = "GOOD";
            }
            lines.add(new ApplyWriteOffBundle.Line(
                    lineId,
                    line.path("line_no").asInt(1),
                    Payloads.uuid(line, "sku_id"),
                    Payloads.uuid(line, "batch_id"),
                    Payloads.decimal(line, "qty"),
                    cond.toUpperCase(),
                    line.hasNonNull("unit_cost_at_issue")
                            ? Payloads.decimal(line, "unit_cost_at_issue")
                            : Payloads.decimal(line, "unit_cost")));
        }

        List<ApplyWriteOffBundle.Attachment> attachments = new ArrayList<>();
        if (attachmentsNode.isArray()) {
            for (JsonNode att : attachmentsNode) {
                attachments.add(new ApplyWriteOffBundle.Attachment(
                        Payloads.uuid(att, "attachment_id"),
                        att.path("file_name").asText(null),
                        att.path("content_hash").asText(null),
                        att.path("content_type").asText(null),
                        att.hasNonNull("byte_size") ? att.path("byte_size").asLong() : null));
            }
        }

        String issued = document.path("issued_at").asText(null);
        Instant issuedAt = issued != null && !issued.isBlank() ? Instant.parse(issued) : null;

        handler.handle(
                new ApplyWriteOffBundle(
                        Payloads.uuid(document, "document_id"),
                        Payloads.uuid(document, "location_id"),
                        writeoffNode.path("category").asText("OTHER"),
                        writeoffNode.path("reason").asText(null),
                        Payloads.uuid(writeoffNode, "witness_user_id"),
                        issuedAt,
                        Payloads.uuid(document, "operator_user_id"),
                        lines,
                        attachments),
                scope);
    }
}
