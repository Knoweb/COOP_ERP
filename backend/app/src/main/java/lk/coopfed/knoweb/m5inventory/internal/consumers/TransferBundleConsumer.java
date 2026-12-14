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
 * Consumes {@code transfer.issued.v1} bundles uploaded by offline primary tills (doc 32 §3.1, doc 25A §7.4).
 */
@Component
class TransferBundleConsumer {

    static final String CONSUMER = "m5.transfer-bundles";
    static final String TRANSFER_ISSUED = "transfer.issued.v1";

    private final Handles<ApplyTransferBundle, Integer> handler;

    TransferBundleConsumer(Handles<ApplyTransferBundle, Integer> handler) {
        this.handler = handler;
    }

    @EventConsumer(types = TRANSFER_ISSUED, consumer = CONSUMER)
    public void onTransferIssued(JsonNode payload, ScopeContext scope) {
        if (scope == null || scope.deviceId() == null) {
            return;
        }

        JsonNode document = payload.path("document");
        JsonNode linesNode = payload.path("lines");
        JsonNode transferNode = payload.path("transfer");

        List<ApplyTransferBundle.Line> lines = new ArrayList<>();
        for (JsonNode line : linesNode) {
            java.util.UUID lineId = Payloads.uuid(line, "line_id");
            if (lineId == null) {
                lineId = lk.coopfed.knoweb.kernel.api.Ids.next();
            }
            lines.add(new ApplyTransferBundle.Line(
                    lineId,
                    line.path("line_no").asInt(1),
                    Payloads.uuid(line, "sku_id"),
                    Payloads.uuid(line, "batch_id"),
                    Payloads.decimal(line, "qty"),
                    line.hasNonNull("unit_cost_at_issue")
                            ? Payloads.decimal(line, "unit_cost_at_issue")
                            : Payloads.decimal(line, "unit_cost")));
        }

        String issued = document.path("issued_at").asText(null);
        Instant issuedAt = issued != null && !issued.isBlank() ? Instant.parse(issued) : null;

        handler.handle(
                new ApplyTransferBundle(
                        Payloads.uuid(document, "document_id"),
                        Payloads.uuid(document, "location_id"),
                        Payloads.uuid(transferNode, "destination_location_id"),
                        Payloads.uuid(transferNode, "transfer_request_id"),
                        transferNode.path("vehicle_no").asText(null),
                        issuedAt,
                        Payloads.uuid(document, "operator_user_id"),
                        lines),
                scope);
    }
}
