package lk.coopfed.knoweb.m5inventory.internal.consumers;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.EventConsumer;
import lk.coopfed.knoweb.kernel.api.Handles;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code repack.executed.v1} bundles uploaded by offline primary tills (doc 32 §3.1, doc 25A §7.4).
 */
@Component
class RepackBundleConsumer {

    static final String CONSUMER = "m5.repack-bundles";
    static final String REPACK_EXECUTED = "repack.executed.v1";

    private final Handles<ApplyRepackBundle, Integer> handler;

    RepackBundleConsumer(Handles<ApplyRepackBundle, Integer> handler) {
        this.handler = handler;
    }

    @EventConsumer(types = REPACK_EXECUTED, consumer = CONSUMER)
    public void onRepackExecuted(JsonNode payload, ScopeContext scope) {
        if (scope == null || scope.deviceId() == null) {
            return;
        }

        JsonNode document = payload.path("document");
        JsonNode repackNode = payload.path("repack");
        JsonNode linesNode = payload.path("lines");

        List<UUID> inputLotIds = new ArrayList<>();
        if (repackNode.path("input_lot_ids").isArray()) {
            for (JsonNode idNode : repackNode.path("input_lot_ids")) {
                if (!idNode.isNull() && !idNode.asText().isBlank()) {
                    inputLotIds.add(UUID.fromString(idNode.asText()));
                }
            }
        }

        UUID outputSkuId = null;
        UUID outputBatchId = null;
        if (linesNode.isArray() && !linesNode.isEmpty()) {
            JsonNode firstLine = linesNode.get(0);
            outputSkuId = Payloads.uuid(firstLine, "sku_id");
            outputBatchId = Payloads.uuid(firstLine, "batch_id");
        }

        String issued = document.path("issued_at").asText(null);
        Instant executedAt = issued != null && !issued.isBlank() ? Instant.parse(issued) : null;

        handler.handle(
                new ApplyRepackBundle(
                        Payloads.uuid(document, "document_id"),
                        Payloads.uuid(document, "location_id"),
                        Payloads.uuid(repackNode, "recipe_id"),
                        inputLotIds,
                        Payloads.decimal(repackNode, "input_qty"),
                        Payloads.decimal(repackNode, "actual_output_qty"),
                        executedAt,
                        Payloads.uuid(document, "operator_user_id"),
                        outputSkuId,
                        outputBatchId),
                scope);
    }
}
