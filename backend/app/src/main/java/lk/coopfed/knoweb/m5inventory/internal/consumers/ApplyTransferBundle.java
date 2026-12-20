package lk.coopfed.knoweb.m5inventory.internal.consumers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A stock transfer bundle uploaded by an offline primary till (doc 32 §3.1, doc 25A §7.4, TILL-SHOP-03).
 */
record ApplyTransferBundle(
        UUID documentId,
        UUID sourceLocationId,
        UUID destinationLocationId,
        UUID transferRequestId,
        String vehicleNo,
        Instant issuedAt,
        UUID operatorUserId,
        List<Line> lines) {

    record Line(UUID lineId, int lineNo, UUID skuId, UUID batchId, BigDecimal qty, BigDecimal unitCost) {}
}
