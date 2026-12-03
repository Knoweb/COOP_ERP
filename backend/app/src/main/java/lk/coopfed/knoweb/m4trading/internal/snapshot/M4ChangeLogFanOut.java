package lk.coopfed.knoweb.m4trading.internal.snapshot;

import com.fasterxml.jackson.databind.JsonNode;
import java.sql.Array;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.ChangeLog;
import lk.coopfed.knoweb.kernel.api.ChangeLog.Change;
import lk.coopfed.knoweb.kernel.api.ChangeLog.Target;
import lk.coopfed.knoweb.kernel.api.EventConsumer;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.m4trading.api.DeliveryNoteDispatched;
import lk.coopfed.knoweb.m4trading.api.DeliveryNoteIssued;
import lk.coopfed.knoweb.m4trading.api.DropSummary;
import lk.coopfed.knoweb.m4trading.api.GrnConfirmed;
import lk.coopfed.knoweb.m4trading.internal.delivery.DeliveryReads;
import lk.coopfed.knoweb.m4trading.internal.document.TradingClock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Change-log producer for M4 Trading expected drops (24A section 7.3; doc 32 section 5.2).
 *
 * <p>Consumes:
 * <ul>
 *   <li>{@code delivery_note.issued.v1} -> UPSERT {@code expected_drop} for each drop's receiving
 *       shop ({@code urgent = true} when committed ETA is at most 1 day away).
 *   <li>{@code delivery_note.dispatched.v1} -> UPSERT {@code expected_drop} so {@code dispatched_at}
 *       is reflected in the shop's delta.
 *   <li>{@code grn.confirmed.v1} -> DELETE {@code expected_drop} tombstone for the drop on the
 *       receiving shop when {@code dropId} is present.
 *   <li>{@code drop.undelivered.v1} -> DELETE {@code expected_drop} tombstone for the drop's
 *       receiving shop.
 * </ul>
 */
@Component
public class M4ChangeLogFanOut {

    static final String CONSUMER = "m4.snapshot";
    static final String DROP_UNDELIVERED = "drop.undelivered.v1";

    private final ChangeLog changeLog;
    private final JdbcTemplate jdbc;
    private final DeliveryReads deliveries;
    private final TradingClock clock;

    M4ChangeLogFanOut(ChangeLog changeLog, JdbcTemplate jdbc, DeliveryReads deliveries, TradingClock clock) {
        this.changeLog = changeLog;
        this.jdbc = jdbc;
        this.deliveries = deliveries;
        this.clock = clock;
    }

    @EventConsumer(
            types = {DeliveryNoteIssued.TYPE},
            consumer = CONSUMER)
    public void onDeliveryNoteIssued(JsonNode payload, ScopeContext scope) {
        JsonNode drops = payload.path("drops");
        if (!drops.isArray()) {
            return;
        }
        LocalDate urgentCutoff = clock.today().plusDays(1);
        for (JsonNode drop : drops) {
            UUID dropId = uuid(drop, "dropId");
            UUID shipToLocationId = uuid(drop, "shipToLocationId");
            UUID billToEntityId = uuid(drop, "billToEntityId");
            if (dropId == null || shipToLocationId == null || billToEntityId == null) {
                continue;
            }
            Set<UUID> orderIds = uuids(drop.path("orderIds"));
            LocalDate eta = earliestCommittedEta(orderIds);
            boolean urgent = eta != null && !eta.isAfter(urgentCutoff);
            changeLog.append(
                    List.of(new Target(billToEntityId, shipToLocationId)),
                    List.of(Change.upsert(DropSnapshotContributor.TABLE, dropId)),
                    null,
                    urgent,
                    scope);
        }
    }

    @EventConsumer(
            types = {DeliveryNoteDispatched.TYPE},
            consumer = CONSUMER)
    public void onDeliveryNoteDispatched(JsonNode payload, ScopeContext scope) {
        UUID deliveryNoteId = uuid(payload, "deliveryNoteId");
        if (deliveryNoteId == null) {
            return;
        }
        LocalDate urgentCutoff = clock.today().plusDays(1);
        for (DropSummary drop : deliveries.drops(deliveryNoteId)) {
            if (drop.dropId() == null || drop.shipToLocationId() == null || drop.billToEntityId() == null) {
                continue;
            }
            LocalDate eta = earliestCommittedEta(Set.copyOf(drop.orderIds()));
            boolean urgent = eta != null && !eta.isAfter(urgentCutoff);
            changeLog.append(
                    List.of(new Target(drop.billToEntityId(), drop.shipToLocationId())),
                    List.of(Change.upsert(DropSnapshotContributor.TABLE, drop.dropId())),
                    null,
                    urgent,
                    scope);
        }
    }

    @EventConsumer(
            types = {GrnConfirmed.TYPE},
            consumer = CONSUMER)
    public void onGrnConfirmed(JsonNode payload, ScopeContext scope) {
        UUID dropId = uuid(payload, "dropId");
        UUID receiverEntityId = uuid(payload, "receiverEntityId");
        UUID receiverLocationId = uuid(payload, "receiverLocationId");
        if (dropId == null || receiverEntityId == null || receiverLocationId == null) {
            return;
        }
        changeLog.append(
                List.of(new Target(receiverEntityId, receiverLocationId)),
                List.of(Change.delete(DropSnapshotContributor.TABLE, dropId)),
                null,
                false,
                scope);
    }

    @EventConsumer(
            types = {DROP_UNDELIVERED},
            consumer = CONSUMER)
    public void onDropUndelivered(JsonNode payload, ScopeContext scope) {
        UUID dropId = uuid(payload, "dropId");
        UUID billToEntityId = firstUuid(payload, "billToEntityId", "buyerEntityId", "receiverEntityId");
        UUID shipToLocationId = firstUuid(payload, "shipToLocationId", "locationId", "receiverLocationId");
        if (dropId == null || billToEntityId == null || shipToLocationId == null) {
            return;
        }
        changeLog.append(
                List.of(new Target(billToEntityId, shipToLocationId)),
                List.of(Change.delete(DropSnapshotContributor.TABLE, dropId)),
                null,
                false,
                scope);
    }

    private LocalDate earliestCommittedEta(Set<UUID> orderIds) {
        if (orderIds.isEmpty()) {
            return null;
        }
        String sql =
                """
                select min(committed_eta)
                  from trading.order_allocation
                 where order_id = any(?)
                   and committed_eta is not null
                """;
        Date minEta = jdbc.query(
                connection -> {
                    PreparedStatement ps = connection.prepareStatement(sql);
                    Array array = connection.createArrayOf("uuid", orderIds.toArray(new UUID[0]));
                    ps.setArray(1, array);
                    return ps;
                },
                rs -> rs.next() ? rs.getDate(1) : null);
        return minEta == null ? null : minEta.toLocalDate();
    }

    private static UUID firstUuid(JsonNode payload, String... fields) {
        for (String field : fields) {
            UUID value = uuid(payload, field);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static UUID uuid(JsonNode payload, String field) {
        JsonNode node = payload.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        String text = node.asText();
        return text == null || text.isBlank() ? null : UUID.fromString(text);
    }

    private static Set<UUID> uuids(JsonNode arrayNode) {
        if (!arrayNode.isArray()) {
            return Set.of();
        }
        Set<UUID> ids = new LinkedHashSet<>();
        for (JsonNode node : arrayNode) {
            if (node != null && !node.isNull()) {
                String text = node.asText();
                if (text != null && !text.isBlank()) {
                    ids.add(UUID.fromString(text));
                }
            }
        }
        return ids;
    }
}
