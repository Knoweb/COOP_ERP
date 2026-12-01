package lk.coopfed.knoweb.m5inventory.internal.consumers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A write-off bundle uploaded by an offline primary till (doc 32 §3.1, doc 25A §7.4, TILL-SHOP-03).
 */
record ApplyWriteOffBundle(
        UUID documentId,
        UUID locationId,
        String category,
        String reason,
        UUID witnessUserId,
        Instant issuedAt,
        UUID operatorUserId,
        List<Line> lines,
        List<Attachment> attachments) {

    record Line(
            UUID lineId, int lineNo, UUID skuId, UUID batchId, BigDecimal qty, String condition, BigDecimal unitCost) {}

    record Attachment(UUID attachmentId, String fileName, String contentHash, String contentType, Long byteSize) {}
}
