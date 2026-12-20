package lk.coopfed.knoweb.m5inventory.internal.consumers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A repack bundle uploaded by an offline primary till (doc 32 §3.1, doc 25A §7.4, TILL-SHOP-03).
 */
record ApplyRepackBundle(
        UUID documentId,
        UUID locationId,
        UUID recipeId,
        List<UUID> inputLotIds,
        BigDecimal inputQty,
        BigDecimal actualOutputQty,
        Instant executedAt,
        UUID operatorUserId,
        UUID outputSkuId,
        UUID outputBatchId) {}
