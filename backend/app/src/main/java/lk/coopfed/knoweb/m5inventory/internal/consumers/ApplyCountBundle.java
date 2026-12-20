package lk.coopfed.knoweb.m5inventory.internal.consumers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A stock count bundle uploaded by an offline till (doc 32 §3.1, doc 25A §7.4, TILL-SHOP-03).
 *
 * @param documentId       the count document ID (UUIDv7)
 * @param taskId           optional count task ID
 * @param snapshotVersion  optional snapshot version under which the till counted
 * @param locationId       the shop location where the count took place
 * @param issuedAt         the timestamp when the count was recorded on the till
 * @param operatorUserId   the operator who performed the count
 * @param lines            the counted lines
 */
record ApplyCountBundle(
        UUID documentId,
        UUID taskId,
        Long snapshotVersion,
        UUID locationId,
        Instant issuedAt,
        UUID operatorUserId,
        List<Line> lines) {

    record Line(
            UUID lineId,
            int lineNo,
            UUID skuId,
            UUID batchId,
            String condition,
            BigDecimal countedQty,
            BigDecimal expectedQty,
            boolean skipped,
            String skipReason) {}
}
