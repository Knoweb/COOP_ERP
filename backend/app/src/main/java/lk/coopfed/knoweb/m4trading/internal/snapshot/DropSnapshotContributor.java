package lk.coopfed.knoweb.m4trading.internal.snapshot;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Array;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.kernel.api.SnapshotContributor;
import lk.coopfed.knoweb.m1party.query.EntityView;
import lk.coopfed.knoweb.m1party.query.PartyQueries;
import lk.coopfed.knoweb.m2catalogue.query.BatchQueries;
import lk.coopfed.knoweb.m2catalogue.query.BatchView;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Snapshot contributor for expected delivery drops addressed to a receiving shop (24A section 7.3).
 *
 * <p>Serves the {@code expected_drop} snapshot table:
 * <ul>
 *   <li>Only issued or in-transit delivery note drops addressed to {@code shop.locationId()} and
 *       billed to {@code shop.ownerEntityId()}.
 *   <li>Only drops in {@code PLANNED} or {@code DELIVERED} status without an already confirmed GRN
 *       (per CR-24A-1 / M4 deviation 3, RECEIVED is derived from {@code trading.doc_grn}).
 *   <li>Undelivered drops and confirmed-GRN drops are excluded, producing tombstones when removed.
 * </ul>
 */
@Component
public class DropSnapshotContributor implements SnapshotContributor {

    public static final String TABLE = "expected_drop";

    private record DropHeader(
            UUID dropId,
            UUID deliveryDocumentId,
            String dnNumber,
            UUID sellerEntityId,
            UUID billToEntityId,
            List<UUID> orderIds,
            Timestamp dispatchedAt) {}

    private final JdbcTemplate jdbc;
    private final PartyQueries parties;
    private final BatchQueries batches;

    DropSnapshotContributor(JdbcTemplate jdbc, PartyQueries parties, BatchQueries batches) {
        this.jdbc = jdbc;
        this.parties = parties;
        this.batches = batches;
    }

    @Override
    public Set<String> tables() {
        return Set.of(TABLE);
    }

    @Override
    public Map<UUID, Map<String, Object>> rows(String table, Shop shop, Collection<UUID> rowIds) {
        if (!TABLE.equals(table) || shop == null || rowIds == null || rowIds.isEmpty()) {
            return Map.of();
        }
        return read(shop, rowIds);
    }

    @Override
    public Map<UUID, Map<String, Object>> allRows(String table, Shop shop) {
        if (!TABLE.equals(table) || shop == null) {
            return Map.of();
        }
        return read(shop, null);
    }

    private Map<UUID, Map<String, Object>> read(Shop shop, Collection<UUID> rowIds) {
        String dropSql =
                """
                select p.drop_id,
                       p.document_id,
                       d.doc_number_display,
                       dn.seller_entity_id,
                       p.bill_to_entity_id,
                       p.order_ids,
                       dn.dispatched_at
                  from trading.doc_delivery_drop p
                  join trading.doc_delivery dn on dn.document_id = p.document_id
                  join kernel.document d on d.document_id = p.document_id
                 where d.doc_type_code = 'DN'
                   and d.issued_at is not null
                   and d.status in ('ISSUED', 'IN_TRANSIT')
                   and p.ship_to_location_id = ?
                   and p.bill_to_entity_id = ?
                   and p.status in ('PLANNED', 'DELIVERED')
                   and not exists (
                       select 1
                         from trading.doc_grn g
                        where g.drop_id = p.drop_id
                          and g.confirmed_at is not null
                   )
                """
                        + (rowIds == null ? "" : " and p.drop_id = any(?)")
                        + " order by dn.dispatched_at nulls last, d.issued_at, p.drop_id";

        List<DropHeader> headers = jdbc.query(
                connection -> {
                    PreparedStatement ps = connection.prepareStatement(dropSql);
                    ps.setObject(1, shop.locationId());
                    ps.setObject(2, shop.ownerEntityId());
                    if (rowIds != null) {
                        ps.setArray(3, uuids(connection, rowIds));
                    }
                    return ps;
                },
                (rs, rowNum) -> new DropHeader(
                        rs.getObject("drop_id", UUID.class),
                        rs.getObject("document_id", UUID.class),
                        rs.getString("doc_number_display"),
                        rs.getObject("seller_entity_id", UUID.class),
                        rs.getObject("bill_to_entity_id", UUID.class),
                        uuidList(rs.getArray("order_ids")),
                        rs.getTimestamp("dispatched_at")));

        if (headers.isEmpty()) {
            return Map.of();
        }

        ScopeContext shopScope = ScopeContext.dev(null, shop.ownerEntityId(), shop.locationId());
        List<UUID> dropIds = headers.stream().map(DropHeader::dropId).toList();
        Map<UUID, LocalDate> etaByOrder = loadEtas(headers);
        Map<UUID, String> sellerNames = loadSellerNames(headers, shopScope);
        Map<UUID, List<Map<String, Object>>> linesByDrop = loadLines(dropIds, shopScope);

        Map<UUID, Map<String, Object>> result = new LinkedHashMap<>();
        for (DropHeader header : headers) {
            LocalDate eta = earliestEta(header.orderIds(), etaByOrder);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("drop_id", header.dropId().toString());
            row.put("dn_number", header.dnNumber());
            row.put("seller_entity_id", header.sellerEntityId().toString());
            row.put("seller_name", sellerNames.get(header.sellerEntityId()));
            row.put("bill_to_entity_id", header.billToEntityId().toString());
            row.put("delivery_document_id", header.deliveryDocumentId().toString());
            row.put(
                    "dispatched_at",
                    header.dispatchedAt() == null
                            ? null
                            : header.dispatchedAt().toInstant().toString());
            row.put("eta", eta == null ? null : eta.toString());
            row.put("lines", linesByDrop.getOrDefault(header.dropId(), List.of()));
            result.put(header.dropId(), row);
        }
        return result;
    }

    private Map<UUID, LocalDate> loadEtas(List<DropHeader> headers) {
        Set<UUID> orderIds = new LinkedHashSet<>();
        for (DropHeader header : headers) {
            orderIds.addAll(header.orderIds());
        }
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        String sql =
                """
                select order_id, committed_eta
                  from trading.order_allocation
                 where order_id = any(?)
                   and committed_eta is not null
                """;
        Map<UUID, LocalDate> byOrder = new HashMap<>();
        jdbc.query(
                connection -> {
                    PreparedStatement ps = connection.prepareStatement(sql);
                    ps.setArray(1, uuids(connection, orderIds));
                    return ps;
                },
                rs -> {
                    UUID orderId = rs.getObject("order_id", UUID.class);
                    Date eta = rs.getDate("committed_eta");
                    if (eta != null) {
                        byOrder.put(orderId, eta.toLocalDate());
                    }
                });
        return byOrder;
    }

    private Map<UUID, String> loadSellerNames(List<DropHeader> headers, ScopeContext shopScope) {
        Map<UUID, String> names = new HashMap<>();
        for (DropHeader header : headers) {
            UUID sellerId = header.sellerEntityId();
            if (sellerId != null && !names.containsKey(sellerId)) {
                String name = parties.getEntity(sellerId, shopScope)
                        .map(EntityView::legalNameEn)
                        .orElse(null);
                names.put(sellerId, name);
            }
        }
        return names;
    }

    private Map<UUID, List<Map<String, Object>>> loadLines(List<UUID> dropIds, ScopeContext shopScope) {
        String lineSql =
                """
                select dl.line_id,
                       dl.drop_id,
                       kl.line_no,
                       kl.sku_id,
                       kl.batch_id,
                       kl.uom_code,
                       dl.dispatched_qty
                  from trading.doc_delivery_line dl
                  join kernel.document_line kl on kl.document_line_id = dl.line_id
                 where dl.drop_id = any(?)
                 order by dl.drop_id, kl.line_no, dl.line_id
                """;

        Map<UUID, Optional<BatchView>> batchCache = new HashMap<>();
        return jdbc.query(
                connection -> {
                    PreparedStatement ps = connection.prepareStatement(lineSql);
                    ps.setArray(1, uuids(connection, dropIds));
                    return ps;
                },
                rs -> {
                    Map<UUID, List<Map<String, Object>>> byDrop = new LinkedHashMap<>();
                    while (rs.next()) {
                        UUID dropId = rs.getObject("drop_id", UUID.class);
                        UUID skuId = rs.getObject("sku_id", UUID.class);
                        UUID batchId = rs.getObject("batch_id", UUID.class);
                        String uom = rs.getString("uom_code");
                        BigDecimal qty = rs.getBigDecimal("dispatched_qty");

                        BatchView batch = batchId == null
                                ? null
                                : batchCache
                                        .computeIfAbsent(batchId, id -> batches.getBatch(id, shopScope))
                                        .orElse(null);

                        Map<String, Object> line = new LinkedHashMap<>();
                        line.put("sku_id", skuId.toString());
                        line.put("uom", uom);
                        line.put("uom_code", uom);
                        line.put(
                                "dispatched_qty",
                                qty == null
                                        ? "0.000"
                                        : qty.setScale(3, RoundingMode.HALF_UP).toPlainString());
                        line.put("batch_id", batchId == null ? null : batchId.toString());
                        line.put("batch_no", batch == null ? null : batch.batchNo());
                        line.put(
                                "expiry_date",
                                batch == null || batch.expiryDate() == null
                                        ? null
                                        : batch.expiryDate().toString());
                        line.put(
                                "printed_mrp",
                                batch == null || batch.printedMrp() == null
                                        ? null
                                        : batch.printedMrp()
                                                .setScale(2, RoundingMode.HALF_UP)
                                                .toPlainString());
                        byDrop.computeIfAbsent(dropId, ignored -> new ArrayList<>())
                                .add(line);
                    }
                    return byDrop;
                });
    }

    private static LocalDate earliestEta(List<UUID> orderIds, Map<UUID, LocalDate> byOrder) {
        LocalDate earliest = null;
        for (UUID orderId : orderIds) {
            LocalDate eta = byOrder.get(orderId);
            if (eta != null && (earliest == null || eta.isBefore(earliest))) {
                earliest = eta;
            }
        }
        return earliest;
    }

    private static List<UUID> uuidList(Array sqlArray) throws SQLException {
        if (sqlArray == null) {
            return List.of();
        }
        Object raw = sqlArray.getArray();
        if (!(raw instanceof UUID[] uuids) || uuids.length == 0) {
            return List.of();
        }
        List<UUID> result = new ArrayList<>(uuids.length);
        for (UUID id : uuids) {
            if (id != null) {
                result.add(id);
            }
        }
        return List.copyOf(result);
    }

    private static Array uuids(Connection connection, Collection<UUID> ids) throws SQLException {
        return connection.createArrayOf("uuid", ids.toArray(new UUID[0]));
    }
}
