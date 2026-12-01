package lk.coopfed.knoweb.m5inventory.internal.consumers;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** The reads of the consumer-applied commands, in the handler's transaction and scope. */
@Component
class ConsumerStore {

    /** A GOOD lot with stock that a delivery line may be picked from, with what is free of it. */
    record Candidate(UUID stockLotId, UUID locationId, UUID batchId, BigDecimal free) {}

    /** One pick of a pick list: a lot and a quantity, or the short part of a line (no lot). */
    record Pick(UUID locationId, UUID stockLotId, UUID batchId, BigDecimal qty) {}

    record PickList(UUID pickListId, String status) {}

    /** A short row of a pick list: the delivery line, its item, the batch it named (or null), the quantity not found. */
    record ShortPick(UUID deliveryLineId, UUID skuId, UUID batchId, BigDecimal qty) {}

    private final JdbcTemplate jdbc;

    ConsumerStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    int movementsCiting(UUID documentId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from inventory.stock_movement where document_id = ?", Integer.class, documentId);
        return count == null ? 0 : count;
    }

    boolean countTaskExists(UUID taskId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from inventory.count_task where task_id = ?", Integer.class, taskId);
        return count != null && count > 0;
    }

    Optional<UUID> openCountTaskAt(UUID locationId) {
        return jdbc
                .query(
                        "select task_id from inventory.count_task where location_id = ? and status <> 'CLOSED' order by scheduled_at desc limit 1",
                        (rs, n) -> rs.getObject("task_id", UUID.class),
                        locationId)
                .stream()
                .findFirst();
    }

    boolean writeOffExists(UUID writeOffId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from inventory.write_off where write_off_id = ?", Integer.class, writeOffId);
        return count != null && count > 0;
    }

    boolean repackExists(UUID repackId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from inventory.repack where repack_id = ?", Integer.class, repackId);
        return count != null && count > 0;
    }

    boolean transferExists(UUID transferId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from inventory.transfer where transfer_id = ?", Integer.class, transferId);
        return count != null && count > 0;
    }

    BigDecimal goodOnHand(UUID locationId, UUID batchId) {
        BigDecimal sum = jdbc.queryForObject(
                "select coalesce(sum(qty_on_hand), 0) from inventory.stock_lot where location_id = ? and batch_id = ? and condition = 'GOOD'",
                BigDecimal.class,
                locationId,
                batchId);
        return sum != null ? sum : BigDecimal.ZERO;
    }

    record RepackRecipeRow(
            UUID recipeId,
            UUID inputSkuId,
            BigDecimal inputQty,
            UUID outputSkuId,
            BigDecimal outputQty,
            BigDecimal expectedLossPct,
            String status) {}

    Optional<RepackRecipeRow> repackRecipe(UUID recipeId) {
        return jdbc
                .query(
                        """
                select recipe_id, input_sku_id, input_qty, output_sku_id, output_qty,
                       expected_loss_pct, status
                  from inventory.repack_recipe
                 where recipe_id = ?
                """,
                        (rs, n) -> new RepackRecipeRow(
                                rs.getObject("recipe_id", UUID.class),
                                rs.getObject("input_sku_id", UUID.class),
                                rs.getBigDecimal("input_qty"),
                                rs.getObject("output_sku_id", UUID.class),
                                rs.getBigDecimal("output_qty"),
                                rs.getBigDecimal("expected_loss_pct"),
                                rs.getString("status")),
                        recipeId)
                .stream()
                .findFirst();
    }

    /**
     * The GOOD lots of the SKU with stock, of every location the scope reads, in FEFO order
     * (expiry, none last, then received), each with its quantity less what open pick lists hold of
     * it; locked for the rest of the transaction so two delivery notes cannot reserve the same
     * units. Only the named batch when the delivery line names one. Only lots that expire on or
     * after {@code expiresFrom} (wave 2, M5-01): the business date plus the seller's minimum shelf
     * life for a delivery note, so an expired lot never leaves on one.
     *
     * <p>The rows are locked in the ledger's order (location, then batch: {@code
     * LedgerService.LotKey}, {@code StockOnHand}), not in FEFO order (wave 3, M1M2M3M5-19): a
     * dispatch that locked B2 before B1 because B2 expires first, against a write-off approval
     * that locks B1 then B2, was a deadlock pair. So the candidates are found without a lock, then
     * locked one by one in that order, then read again under the lock for what is free of them.
     */
    List<Candidate> lockCandidates(UUID skuId, UUID batchId, LocalDate expiresFrom) {
        List<Candidate> found = candidates(skuId, batchId, expiresFrom, List.of());
        if (found.isEmpty()) {
            return found;
        }
        List<Candidate> ledgerOrder = new ArrayList<>(found);
        ledgerOrder.sort(Comparator.comparing(Candidate::locationId).thenComparing(Candidate::batchId));
        for (Candidate lot : ledgerOrder) {
            jdbc.queryForList(
                    "select stock_lot_id from inventory.stock_lot where stock_lot_id = ? for update",
                    UUID.class,
                    lot.stockLotId());
        }
        return candidates(
                skuId,
                batchId,
                expiresFrom,
                found.stream().map(Candidate::stockLotId).toList());
    }

    /** The candidates in FEFO order with what is free of each; only these lots when {@code only} names any. */
    private List<Candidate> candidates(UUID skuId, UUID batchId, LocalDate expiresFrom, List<UUID> only) {
        List<Object> args = new ArrayList<>(List.of(skuId));
        args.add(batchId);
        args.add(batchId);
        args.add(Date.valueOf(expiresFrom));
        String onlyThese = "";
        if (!only.isEmpty()) {
            onlyThese = " and l.stock_lot_id in ("
                    + String.join(",", only.stream().map(id -> "?").toList()) + ")";
            args.addAll(only);
        }
        return jdbc.query(
                """
                select l.stock_lot_id, l.location_id, l.batch_id,
                       l.qty_on_hand - coalesce((select sum(p.qty)
                                                   from inventory.pick_list_line p
                                                   join inventory.pick_list pl on pl.pick_list_id = p.pick_list_id
                                                   left join inventory.pick_override o
                                                     on o.pick_line_id = p.pick_line_id
                                                  where pl.status = 'OPEN'
                                                    and coalesce(o.replacement_stock_lot_id, p.stock_lot_id)
                                                        = l.stock_lot_id), 0) as free
                  from inventory.stock_lot l
                 where l.sku_id = ? and l.condition = 'GOOD' and l.qty_on_hand > 0
                   and (?::uuid is null or l.batch_id = ?)
                   and (l.expiry_date is null or l.expiry_date >= ?)
                """
                        + onlyThese
                        + " order by l.expiry_date nulls last, l.received_at, l.stock_lot_id",
                (rs, n) -> new Candidate(
                        rs.getObject("stock_lot_id", UUID.class),
                        rs.getObject("location_id", UUID.class),
                        rs.getObject("batch_id", UUID.class),
                        rs.getBigDecimal("free")),
                args.toArray());
    }

    Optional<PickList> pickListOf(UUID deliveryDocumentId) {
        return jdbc
                .query(
                        "select pick_list_id, status from inventory.pick_list where delivery_document_id = ? for update",
                        (rs, n) -> new PickList(rs.getObject("pick_list_id", UUID.class), rs.getString("status")),
                        deliveryDocumentId)
                .stream()
                .findFirst();
    }

    /** The short parts of a list: a row per delivery line with no lot, what was not found at the reservation. */
    List<ShortPick> shortPicks(UUID pickListId) {
        return jdbc.query(
                """
                select delivery_line_id, sku_id, batch_id, qty
                  from inventory.pick_list_line
                 where pick_list_id = ? and stock_lot_id is null
                 order by delivery_line_id
                """,
                (rs, n) -> new ShortPick(
                        rs.getObject("delivery_line_id", UUID.class),
                        rs.getObject("sku_id", UUID.class),
                        rs.getObject("batch_id", UUID.class),
                        rs.getBigDecimal("qty")),
                pickListId);
    }

    /** The picks of a list that name a lot (the short parts move nothing). */
    List<Pick> lotPicks(UUID pickListId) {
        return jdbc.query(
                """
                select coalesce(o.location_id, p.location_id) as location_id,
                       coalesce(o.replacement_stock_lot_id, p.stock_lot_id) as stock_lot_id,
                       coalesce(o.replacement_batch_id, p.batch_id) as batch_id,
                       p.qty
                  from inventory.pick_list_line p
                  left join inventory.pick_override o on o.pick_line_id = p.pick_line_id
                 where p.pick_list_id = ? and p.stock_lot_id is not null
                 order by coalesce(o.location_id, p.location_id),
                          coalesce(o.replacement_batch_id, p.batch_id)
                """,
                (rs, n) -> new Pick(
                        rs.getObject("location_id", UUID.class),
                        rs.getObject("stock_lot_id", UUID.class),
                        rs.getObject("batch_id", UUID.class),
                        rs.getBigDecimal("qty")),
                pickListId);
    }
}
