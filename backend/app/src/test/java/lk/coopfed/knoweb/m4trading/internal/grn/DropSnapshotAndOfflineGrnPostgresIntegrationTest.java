package lk.coopfed.knoweb.m4trading.internal.grn;

import static lk.coopfed.knoweb.m4trading.TradingFixture.BUYER;
import static lk.coopfed.knoweb.m4trading.TradingFixture.DHAL;
import static lk.coopfed.knoweb.m4trading.TradingFixture.DHAL_PRICE;
import static lk.coopfed.knoweb.m4trading.TradingFixture.RELATIONSHIP;
import static lk.coopfed.knoweb.m4trading.TradingFixture.RICE;
import static lk.coopfed.knoweb.m4trading.TradingFixture.RICE_PRICE;
import static lk.coopfed.knoweb.m4trading.TradingFixture.SELLER;
import static lk.coopfed.knoweb.m4trading.TradingFixture.SHOP;
import static lk.coopfed.knoweb.m4trading.TradingFixture.STRANGER;
import static lk.coopfed.knoweb.m4trading.TradingFixture.WAREHOUSE;
import static lk.coopfed.knoweb.m4trading.TradingFixture.buyer;
import static lk.coopfed.knoweb.m4trading.TradingFixture.seller;
import static lk.coopfed.knoweb.m4trading.TradingFixture.today;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.AuditFacade;
import lk.coopfed.knoweb.kernel.api.AuditReviewReader;
import lk.coopfed.knoweb.kernel.api.ChangeLog;
import lk.coopfed.knoweb.kernel.api.DocumentBaseRepository;
import lk.coopfed.knoweb.kernel.api.DocumentBundleCommand;
import lk.coopfed.knoweb.kernel.api.DocumentBundleHandler;
import lk.coopfed.knoweb.kernel.api.DocumentOrigin;
import lk.coopfed.knoweb.kernel.api.DocumentRecord;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.kernel.api.NumberingService;
import lk.coopfed.knoweb.kernel.api.PolicyClass;
import lk.coopfed.knoweb.kernel.api.Scope;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.kernel.api.SeriesRegistration;
import lk.coopfed.knoweb.kernel.api.SnapshotContributor.Shop;
import lk.coopfed.knoweb.kernel.internal.event.EventConsumerDispatcher;
import lk.coopfed.knoweb.kernel.internal.event.EventConsumerRegistry;
import lk.coopfed.knoweb.kernel.internal.event.InboxGuard;
import lk.coopfed.knoweb.kernel.internal.event.OutboxMessage;
import lk.coopfed.knoweb.m2catalogue.api.BatchRegistered;
import lk.coopfed.knoweb.m4trading.TradingFixture;
import lk.coopfed.knoweb.m4trading.TradingFlow;
import lk.coopfed.knoweb.m4trading.api.DeliveryNoteIssued;
import lk.coopfed.knoweb.m4trading.api.DiscrepancyRaised;
import lk.coopfed.knoweb.m4trading.api.DropSummary;
import lk.coopfed.knoweb.m4trading.api.GrnConfirmed;
import lk.coopfed.knoweb.m4trading.api.IssueDeliveryNote;
import lk.coopfed.knoweb.m4trading.api.JournalPostingsReady;
import lk.coopfed.knoweb.m4trading.internal.delivery.IssueDeliveryNoteHandler;
import lk.coopfed.knoweb.m4trading.internal.snapshot.DropSnapshotContributor;
import lk.coopfed.knoweb.m4trading.internal.snapshot.M4ChangeLogFanOut;
import lk.coopfed.knoweb.m4trading.query.DeliveryQueries;
import lk.coopfed.knoweb.m4trading.query.DeliveryView;
import lk.coopfed.knoweb.m4trading.query.DiscrepancyQueries;
import lk.coopfed.knoweb.m4trading.query.DiscrepancyView;
import lk.coopfed.knoweb.m4trading.query.GrnQueries;
import lk.coopfed.knoweb.m4trading.query.GrnView;
import lk.coopfed.knoweb.m4trading.query.OrderQueries;
import lk.coopfed.knoweb.testsupport.OuterCommand;
import lk.coopfed.knoweb.testsupport.PostgresIntegrationTest;
import lk.coopfed.knoweb.testsupport.TestIdentityProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Isolated Testcontainers PostgreSQL integration tests for M4-12:
 * {@link DropSnapshotContributor}, {@link M4ChangeLogFanOut}, {@link GrnPostIngestHook}, and
 * {@link ConfirmOfflineGrnHandler}.
 */
@Import(TradingFlow.class)
class DropSnapshotAndOfflineGrnPostgresIntegrationTest extends PostgresIntegrationTest {

    private static final UUID SHOP_TWO = UUID.fromString("0190f400-0000-7000-8000-000000000014");
    private static final UUID TRACKED_SKU = UUID.fromString("0190f400-0000-7000-8000-000000000054");
    private static final UUID TILL_POS = UUID.fromString("0190f400-0000-7000-8000-000000000071");
    private static final UUID DEVICE = UUID.fromString("0190f400-0000-7000-8000-000000000081");
    private static final UUID SUPPLIER = UUID.fromString("0190f400-0000-7000-8000-000000000091");

    @Autowired
    TradingFlow flow;

    @Autowired
    DropSnapshotContributor contributor;

    @Autowired
    M4ChangeLogFanOut fanOut;

    @Autowired
    DeliveryQueries deliveries;

    @Autowired
    GrnQueries grns;

    @Autowired
    DiscrepancyQueries discrepancies;

    @Autowired
    CaptureGrnHandler captureGrn;

    @Autowired
    ConfirmGrnHandler confirmGrn;

    @Autowired
    IssueDeliveryNoteHandler issueNote;

    @Autowired
    OrderQueries orders;

    @Autowired
    DocumentBundleHandler bundleHandler;

    @Autowired
    DocumentBaseRepository documents;

    @Autowired
    NumberingService numbering;

    @Autowired
    AuditReviewReader reviewReader;

    @Autowired
    OuterCommand outer;

    @Autowired
    TestRestTemplate http;

    @Autowired
    ChangeLog changeLog;

    @Autowired
    ObjectMapper json;

    @Autowired
    EventConsumerRegistry registry;

    @Autowired
    InboxGuard inbox;

    @Autowired
    AuditFacade auditFacade;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactionManager;

    private UUID grnSeriesId;

    @BeforeEach
    void arrange() {
        cleanSyncAndDeviceState();
        TradingFixture.arrange(superuserJdbc());
        cleanCatalogAndSeriesState();
        JdbcTemplate db = superuserJdbc();
        // Second shop for cross-location RLS checks.
        db.update(
                """
                insert into party.location (location_id, owner_entity_id, location_code, location_type, name_en, status)
                values (?, ?, 'S2', 'SHOP', 'Location S2', 'ACTIVE')
                on conflict (location_id) do nothing
                """,
                SHOP_TWO,
                BUYER);
        // Tracked SKU requiring MRP and expiry date for offline flagging checks.
        db.update(
                """
                insert into catalogue.sku (
                    sku_id, sku_code, short_name_en, short_name_si, short_name_ta, base_uom_code, tax_category_id,
                    status, owner_entity_id, batch_tracked, expiry_tracked, has_printed_mrp)
                values (?, 'M4-MILK', 'M4 Milk Powder', 'M4-MILK', 'M4-MILK', 'EA', ?, 'SHARED', ?, true, true, true)
                on conflict (sku_id) do nothing
                """,
                TRACKED_SKU,
                TradingFixture.EXEMPT_CATEGORY,
                PostgresIntegrationTest.TEST_FEDERATION);
        // Active catalogue supplier for local supply offline GRN check.
        db.update(
                """
                insert into catalogue.supplier (supplier_id, owner_entity_id, name, status)
                values (?, ?, 'Local Supplier One', 'ACTIVE')
                on conflict (supplier_id) do nothing
                """,
                SUPPLIER,
                BUYER);
        // Enrolled till position and active sync device at SHOP.
        db.update(
                "insert into party.till_position (till_position_id, location_id, position_no, owner_entity_id) values (?, ?, 1, ?)",
                TILL_POS,
                SHOP,
                BUYER);
        db.update("update party.location set primary_till_position_id = ? where location_id = ?", TILL_POS, SHOP);
        db.update(
                """
                insert into party.device (device_id, hardware_serial, device_kind, owner_entity_id,
                                          current_till_position_id, status, enrolled_at, location_id)
                values (?, 'SN-M412-0001', 'POS_TERMINAL', ?, ?, 'ACTIVE', now(), ?)
                """,
                DEVICE,
                BUYER,
                TILL_POS,
                SHOP);
        db.update("insert into kernel.device_sync_cursor (device_id, owner_entity_id) values (?, ?)", DEVICE, BUYER);
        grnSeriesId = outer.run(
                shopOwnScope(BUYER, SHOP, DEVICE),
                () -> numbering.registerSeries(
                        SeriesRegistration.forLocation("GRN", BUYER, SHOP, TradingFixture.BUYER_CODE, "S1", DEVICE),
                        shopOwnScope(BUYER, SHOP, DEVICE)));
        kernel.reset();
    }

    @AfterEach
    void tearDown() {
        cleanSyncAndDeviceState();
        TradingFixture.clean(superuserJdbc());
        cleanCatalogAndSeriesState();
    }

    private void cleanSyncAndDeviceState() {
        JdbcTemplate db = superuserJdbc();
        for (String table : List.of(
                "inventory.stock_alert_state",
                "inventory.stock_movement",
                "inventory.stock_lot",
                "inventory.movement_sequence",
                "inventory.entity_sku_cost",
                "reporting.projection_state",
                "reporting.trade_document_event",
                "reporting.trade_line_fact",
                "integration.journal_posting",
                "kernel.event_inbox")) {
            db.update("delete from " + table + " where owner_entity_id in (?, ?, ?)", BUYER, SELLER, STRANGER);
        }
        db.update("delete from kernel.event_outbox where owner_entity_id in (?, ?, ?)", BUYER, SELLER, STRANGER);
        db.update("delete from kernel.audit_event where owner_entity_id in (?, ?, ?)", BUYER, SELLER, STRANGER);
        db.update("delete from kernel.sync_event where owner_entity_id in (?, ?, ?)", BUYER, SELLER, STRANGER);
        db.update("delete from kernel.sync_quarantine where owner_entity_id in (?, ?, ?)", BUYER, SELLER, STRANGER);
        db.update("delete from kernel.device_sync_cursor where owner_entity_id in (?, ?, ?)", BUYER, SELLER, STRANGER);
        db.update("delete from kernel.change_log where owner_entity_id in (?, ?, ?)", BUYER, SELLER, STRANGER);
        db.update(
                "delete from kernel.location_snapshot_version where owner_entity_id in (?, ?, ?)",
                BUYER,
                SELLER,
                STRANGER);
        db.update("delete from party.device where device_id = ?", DEVICE);
        db.update("update party.location set primary_till_position_id = null where location_id = ?", SHOP);
        db.update("delete from party.till_position where till_position_id = ?", TILL_POS);
        db.update("delete from party.location where location_id = ?", SHOP_TWO);
    }

    private void cleanCatalogAndSeriesState() {
        JdbcTemplate db = superuserJdbc();
        db.update("delete from kernel.numbering_series where owner_entity_id in (?, ?, ?)", BUYER, SELLER, STRANGER);
        db.update("delete from catalogue.batch_key where sku_id = ?", TRACKED_SKU);
        db.update("delete from catalogue.batch where sku_id = ?", TRACKED_SKU);
        db.update("delete from catalogue.sku where sku_id = ?", TRACKED_SKU);
        db.update("delete from catalogue.supplier where supplier_id = ?", SUPPLIER);
    }

    @Test
    void expectedDropSnapshotFiltersByShopStatusAndConfirmedGrnAndServesHttpSnapshot() {
        UUID noteId = flow.dispatchedNote(SHOP);
        DeliveryView dn = deliveries.getDeliveryNote(noteId, buyer()).orElseThrow();
        UUID dropId = dn.drops().get(0).dropId();

        // Also seed a DRAFT note for SHOP (must not appear in expected_drop).
        var secondOrder = flow.acceptedOrder();
        UUID draftNoteId = flow.draftNote(secondOrder, SHOP);
        DeliveryView draftDn = deliveries.getDeliveryNote(draftNoteId, seller()).orElseThrow();

        // Request live signed snapshot over HTTP /v1/sync/locations/{SHOP}/snapshot as device.
        ResponseEntity<JsonNode> snapshotResp = http.exchange(
                "/v1/sync/locations/" + SHOP + "/snapshot",
                HttpMethod.GET,
                new HttpEntity<>(TestIdentityProvider.deviceHeaders(DEVICE)),
                JsonNode.class);
        assertThat(snapshotResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode expectedDropTable = snapshotResp.getBody().path("tables").path("expected_drop");
        JsonNode upserts = expectedDropTable.path("upserts");
        assertThat(upserts).hasSize(1);
        JsonNode row = upserts.get(0);
        assertThat(row.path("row_id").asText()).isEqualTo(dropId.toString());
        JsonNode data = row.path("data");
        assertThat(data.path("drop_id").asText()).isEqualTo(dropId.toString());
        assertThat(data.path("dn_number").asText()).isEqualTo(dn.docNumberDisplay());
        assertThat(data.path("seller_entity_id").asText()).isEqualTo(SELLER.toString());
        assertThat(data.path("seller_name").asText()).isEqualTo(TradingFixture.SELLER_CODE + " Distributors");
        assertThat(data.path("bill_to_entity_id").asText()).isEqualTo(BUYER.toString());
        assertThat(data.path("delivery_document_id").asText()).isEqualTo(noteId.toString());
        assertThat(data.path("dispatched_at").asText()).isNotBlank();
        assertThat(data.path("eta").asText()).isEqualTo(today().plusDays(3).toString());
        assertThat(data.path("lines")).hasSize(2);
        assertThat(data.path("lines").get(0).path("sku_id").asText()).isEqualTo(RICE.toString());
        assertThat(data.path("lines").get(0).path("uom").asText()).isEqualTo("EA");
        assertThat(data.path("lines").get(0).path("dispatched_qty").asText()).isEqualTo("10.000");

        // Shop 2, Buyer warehouse, and Stranger cannot see Shop 1's drop under RLS.
        inTx(ScopeContext.dev(TradingFixture.BUYER_USER, BUYER, SHOP_TWO), () -> {
            assertThat(contributor.allRows(DropSnapshotContributor.TABLE, new Shop(BUYER, SHOP_TWO)))
                    .isEmpty();
            assertThat(contributor.rows(DropSnapshotContributor.TABLE, new Shop(BUYER, SHOP_TWO), List.of(dropId)))
                    .isEmpty();
        });
        inTx(ScopeContext.dev(TradingFixture.BUYER_USER, BUYER, WAREHOUSE), () -> {
            assertThat(contributor.allRows(DropSnapshotContributor.TABLE, new Shop(BUYER, WAREHOUSE)))
                    .isEmpty();
        });
        inTx(ScopeContext.dev(Ids.next(), STRANGER, SHOP), () -> {
            assertThat(contributor.allRows(DropSnapshotContributor.TABLE, new Shop(STRANGER, SHOP)))
                    .isEmpty();
        });

        // Draft DN is never exposed in SHOP's expected_drop.
        inTx(shopOwnScope(BUYER, SHOP, DEVICE), () -> {
            UUID draftDropId = draftDn.drops().get(0).dropId();
            assertThat(contributor.rows(DropSnapshotContributor.TABLE, new Shop(BUYER, SHOP), List.of(draftDropId)))
                    .isEmpty();
        });

        // Confirming an offline GRN via the sync batch endpoint excludes the drop from expected_drop.
        ObjectNode confirmGrnEv = offlineGrnBundle(
                1L,
                Ids.next(),
                grnSeriesId,
                1L,
                "D4B-S1-GRN-0000001",
                SELLER,
                dropId,
                noteId,
                SELLER,
                null,
                null,
                List.of(grnLineMap(
                        Ids.next(), 1, RICE, null, "B-EXP-1", "10.000", "10.000", "0.000", RICE_PRICE, null, null)));
        ResponseEntity<JsonNode> uploadResp = uploadBatch(Ids.next(), 1L, List.of(confirmGrnEv));
        assertThat(uploadResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(outcomes(uploadResp.getBody())).containsExactly("APPLIED");

        ResponseEntity<JsonNode> afterConfirm = http.exchange(
                "/v1/sync/locations/" + SHOP + "/snapshot",
                HttpMethod.GET,
                new HttpEntity<>(TestIdentityProvider.deviceHeaders(DEVICE)),
                JsonNode.class);
        assertThat(afterConfirm.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(afterConfirm.getBody().path("tables").path("expected_drop").path("upserts"))
                .isEmpty();
    }

    @Test
    void changeLogFanOutPublishesUrgentUpsertsAndTombstonesForDeltaSync() throws Exception {
        // Urgent ETA (today + 1 day): DN issued fan-out produces urgent=true UPSERT on expected_drop.
        UUID urgentOrderId = flow.acceptedOrder().orderId();
        superuserJdbc()
                .update(
                        "update trading.order_allocation set committed_eta = ? where order_id = ?",
                        java.sql.Date.valueOf(today().plusDays(1)),
                        urgentOrderId);
        var urgentOrder = orders.getOrder(urgentOrderId, seller()).orElseThrow();
        UUID noteId = flow.draftNote(urgentOrder, SHOP);
        String dnNo = issueNote.handle(new IssueDeliveryNote(noteId), seller());
        DeliveryView dn = deliveries.getDeliveryNote(noteId, seller()).orElseThrow();
        UUID dropId = dn.drops().get(0).dropId();
        List<DropSummary> dropSummaries = dn.drops().stream()
                .map(d -> new DropSummary(
                        d.dropId(), d.seq(), d.shipToLocationId(), d.billToEntityId(), d.orderIds(), d.lines()))
                .toList();

        // Seed an initial snapshot baseline (version 1) before publishing the new urgent DN change.
        inTx(
                seller(),
                () -> changeLog.append(
                        List.of(new ChangeLog.Target(BUYER, SHOP)),
                        List.of(ChangeLog.Change.upsert(DropSnapshotContributor.TABLE, dropId)),
                        null,
                        false,
                        seller()));
        long vBaseline = superuserJdbc()
                .queryForObject(
                        "select current_version from kernel.location_snapshot_version where location_id = ?",
                        Long.class,
                        SHOP);

        DeliveryNoteIssued issuedEvent =
                new DeliveryNoteIssued(noteId, dnNo, SELLER, BUYER, List.of(urgentOrderId), dropSummaries, null);
        JsonNode issuedPayload = json.valueToTree(issuedEvent);
        inTx(seller(), () -> fanOut.onDeliveryNoteIssued(issuedPayload, seller()));

        Map<String, Object> upsertLog = superuserJdbc()
                .queryForMap(
                        """
                        select version, table_name, row_id, op, urgent
                          from kernel.change_log
                         where location_id = ? and owner_entity_id = ? and row_id = ?
                         order by version desc limit 1
                        """,
                        SHOP,
                        BUYER,
                        dropId);
        assertThat(upsertLog.get("table_name")).isEqualTo("expected_drop");
        assertThat(upsertLog.get("op")).isEqualTo("UPSERT");
        assertThat(upsertLog.get("urgent")).isEqualTo(true);

        // Device downloads /changes?since=vBaseline and delta /snapshot?since=vBaseline.
        ResponseEntity<JsonNode> changesResp = http.exchange(
                "/v1/sync/locations/" + SHOP + "/changes?since=" + vBaseline,
                HttpMethod.GET,
                new HttpEntity<>(TestIdentityProvider.deviceHeaders(DEVICE)),
                JsonNode.class);
        assertThat(changesResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(changesResp.getBody().path("entries")).hasSize(1);
        assertThat(changesResp.getBody().path("entries").get(0).path("urgent").asBoolean())
                .isTrue();
        assertThat(changesResp.getBody().path("entries").get(0).path("op").asText())
                .isEqualTo("UPSERT");

        ResponseEntity<JsonNode> delta1 = http.exchange(
                "/v1/sync/locations/" + SHOP + "/snapshot?since=" + vBaseline,
                HttpMethod.GET,
                new HttpEntity<>(TestIdentityProvider.deviceHeaders(DEVICE)),
                JsonNode.class);
        assertThat(delta1.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(delta1.getBody().path("full_snapshot_required").asBoolean()).isFalse();
        assertThat(delta1.getBody().path("urgent").asBoolean()).isTrue();
        assertThat(delta1.getBody().path("tables").path("expected_drop").path("upserts"))
                .hasSize(1);
        long v1 = delta1.getBody().path("version").asLong();

        // When GRN confirms, GrnConfirmed fan-out appends DELETE tombstone; delta since v1 carries tombstone.
        GrnConfirmed confirmedEvent = new GrnConfirmed(
                Ids.next(),
                dnNo,
                BUYER,
                SHOP,
                SELLER,
                RELATIONSHIP,
                dropId,
                noteId,
                null,
                Instant.now(),
                false,
                List.of());
        inTx(buyer(), () -> fanOut.onGrnConfirmed(json.valueToTree(confirmedEvent), buyer()));

        ResponseEntity<JsonNode> delta2 = http.exchange(
                "/v1/sync/locations/" + SHOP + "/snapshot?since=" + v1,
                HttpMethod.GET,
                new HttpEntity<>(TestIdentityProvider.deviceHeaders(DEVICE)),
                JsonNode.class);
        assertThat(delta2.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(delta2.getBody().path("tables").path("expected_drop").path("tombstones"))
                .hasSize(1);
        assertThat(delta2.getBody()
                        .path("tables")
                        .path("expected_drop")
                        .path("tombstones")
                        .get(0)
                        .path("row_id")
                        .asText())
                .isEqualTo(dropId.toString());

        // Non-urgent ETA (> today + 1 day) leaves urgent=false; undelivered drop appends DELETE tombstone.
        var nonUrgentOrder = flow.acceptedOrder();
        UUID note2Id = flow.draftNote(nonUrgentOrder, SHOP);
        String dn2No = issueNote.handle(new IssueDeliveryNote(note2Id), seller());
        DeliveryView dn2 = deliveries.getDeliveryNote(note2Id, seller()).orElseThrow();
        UUID drop2Id = dn2.drops().get(0).dropId();
        List<DropSummary> drop2Summaries = dn2.drops().stream()
                .map(d -> new DropSummary(
                        d.dropId(), d.seq(), d.shipToLocationId(), d.billToEntityId(), d.orderIds(), d.lines()))
                .toList();
        inTx(
                seller(),
                () -> fanOut.onDeliveryNoteIssued(
                        json.valueToTree(new DeliveryNoteIssued(
                                note2Id,
                                dn2No,
                                SELLER,
                                BUYER,
                                List.of(nonUrgentOrder.orderId()),
                                drop2Summaries,
                                null)),
                        seller()));
        Boolean nonUrgentFlag = superuserJdbc()
                .queryForObject(
                        "select urgent from kernel.change_log where location_id = ? and row_id = ? order by version desc limit 1",
                        Boolean.class,
                        SHOP,
                        drop2Id);
        assertThat(nonUrgentFlag).isFalse();

        ObjectNode undelivered = json.createObjectNode();
        undelivered.put("dropId", drop2Id.toString());
        undelivered.put("billToEntityId", BUYER.toString());
        undelivered.put("shipToLocationId", SHOP.toString());
        inTx(seller(), () -> fanOut.onDropUndelivered(undelivered, seller()));
        String opAfterUndelivered = superuserJdbc()
                .queryForObject(
                        "select op from kernel.change_log where location_id = ? and row_id = ? order by version desc limit 1",
                        String.class,
                        SHOP,
                        drop2Id);
        assertThat(opAfterUndelivered).isEqualTo("DELETE");
    }

    @Test
    void offlineGrnBundleWithVarianceUploadsOverHttpPersistsGrnBatchesDiscrepancyJournalsAndEvents() {
        UUID noteId = flow.dispatchedNote(SHOP);
        DeliveryView dn = deliveries.getDeliveryNote(noteId, buyer()).orElseThrow();
        UUID dropId = dn.drops().get(0).dropId();

        UUID grnId = Ids.next();
        UUID line1Id = Ids.next();
        UUID line2Id = Ids.next();
        // Send both drop_id and seller_entity_id in supplier_id (exact Till ShopManagementScreens behavior),
        // with short + damaged on RICE (expected 10, received 8, damaged 2) and full receipt on DHAL (4).
        ObjectNode grnEvent = offlineGrnBundle(
                1L,
                grnId,
                grnSeriesId,
                1L,
                "D4B-S1-GRN-0000001",
                SELLER,
                dropId,
                noteId,
                SELLER,
                null,
                null,
                List.of(
                        grnLineMap(
                                line1Id, 1, RICE, null, "RICE-B1", "10.000", "8.000", "2.000", RICE_PRICE, null, null),
                        grnLineMap(
                                line2Id, 2, DHAL, null, "DHAL-B1", "4.000", "4.000", "0.000", DHAL_PRICE, null, null)));

        ResponseEntity<JsonNode> uploadResp = uploadBatch(Ids.next(), 1L, List.of(grnEvent));
        assertThat(uploadResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(outcomes(uploadResp.getBody())).containsExactly("APPLIED");
        assertThat(cursor()).isEqualTo(1L);

        // Verify kernel document preserved identity + origin OFFLINE, and trading.doc_grn stored cleanly.
        DocumentRecord doc = outer.run(buyer(), () -> documents.findById(grnId).orElseThrow());
        assertThat(doc.origin()).isEqualTo(DocumentOrigin.OFFLINE);
        assertThat(doc.docNumberDisplay()).isEqualTo("D4B-S1-GRN-0000001");
        GrnView grn = grns.getGrn(grnId, buyer()).orElseThrow();
        assertThat(grn.dropId()).isEqualTo(dropId);
        assertThat(grn.sellerEntityId()).isEqualTo(SELLER);
        assertThat(grn.discrepancyId()).isNotNull();
        assertThat(grn.lines()).hasSize(2);
        assertThat(grn.lines().get(0).batchId()).isNotNull();
        // RICE is non-batch-tracked in TradingFixture, so M2 registers a synthetic batch S-<docNo>-<lineNo>.
        assertThat(grn.lines().get(0).batchNo()).isEqualTo("S-D4B-S1-GRN-0000001-1");
        assertThat(grn.lines().get(0).unitCost()).isEqualByComparingTo(RICE_PRICE);

        // Verify supplier_id is NULL on trading.doc_grn (drop-based CHECK passes cleanly).
        UUID dbSupplier = superuserJdbc()
                .queryForObject("select supplier_id from trading.doc_grn where document_id = ?", UUID.class, grnId);
        assertThat(dbSupplier).isNull();

        // Verify delivery drop/note derived status became RECEIVED / CLOSED.
        DeliveryView refreshedDn = deliveries.getDeliveryNote(noteId, seller()).orElseThrow();
        assertThat(refreshedDn.status()).isEqualTo("CLOSED");
        assertThat(refreshedDn.drops().get(0).status()).isEqualTo("RECEIVED");
        assertThat(refreshedDn.drops().get(0).grnId()).isEqualTo(grnId);

        // Verify Discrepancy was raised (SHORT 8 vs 10 + DAMAGED 2 -> MIXED).
        DiscrepancyView disc =
                discrepancies.getDiscrepancy(grn.discrepancyId(), buyer()).orElseThrow();
        assertThat(disc.kind()).isEqualTo("MIXED");
        assertThat(disc.lines()).hasSize(1);
        assertThat(disc.lines().get(0).varianceQty()).isEqualByComparingTo("-2.000");

        // Verify batches registered in M2 catalogue.batch.
        Integer registeredBatchCount = superuserJdbc()
                .queryForObject(
                        "select count(*) from catalogue.batch where origin_document_id = ?", Integer.class, grnId);
        assertThat(registeredBatchCount).isEqualTo(2);

        // Verify canonical events (GrnConfirmed, DiscrepancyRaised, JournalPostingsReady, BatchRegistered) & audit.
        assertThat(kernel.committedEvents())
                .filteredOn(e -> e instanceof GrnConfirmed c && c.grnId().equals(grnId))
                .singleElement()
                .satisfies(e -> {
                    GrnConfirmed gc = (GrnConfirmed) e;
                    assertThat(gc.variance()).isTrue();
                    assertThat(gc.dropId()).isEqualTo(dropId);
                    assertThat(gc.lines()).allMatch(l -> l.batchId() != null && l.unitCost() != null);
                });
        assertThat(kernel.committedEvents())
                .filteredOn(e -> e instanceof DiscrepancyRaised dr && dr.grnId().equals(grnId))
                .hasSize(1);
        assertThat(kernel.committedEvents())
                .filteredOn(e ->
                        e instanceof JournalPostingsReady jp && jp.documentId().equals(grnId))
                .singleElement()
                .satisfies(e -> {
                    JournalPostingsReady jpr = (JournalPostingsReady) e;
                    // 8 * 120 + 4 * 80 = 960 + 320 = 1280.00
                    assertThat(jpr.postings().get(0).amount()).isEqualByComparingTo("1280.00");
                });
        assertThat(kernel.committedEvents()).hasAtLeastOneElementOfType(BatchRegistered.class);
        assertThat(kernel.committedAudit())
                .anyMatch(a -> a.eventType().equals(ConfirmGrnHandler.AUDIT_CONFIRMED)
                        && a.subject().id().equals(grnId));
    }

    @Test
    void multipleGrnsInOneBatchAndDuplicateReplayPreserveIdempotencyWithoutSkippingSecondEvent() {
        UUID grn1Id = Ids.next();
        UUID grn2Id = Ids.next();
        ObjectNode ev1 = offlineGrnBundle(
                1L,
                grn1Id,
                grnSeriesId,
                1L,
                "D4B-S1-GRN-0000001",
                null,
                null,
                null,
                SUPPLIER,
                null,
                null,
                List.of(grnLineMap(
                        Ids.next(), 1, RICE, null, "LOC-B1", null, "5.000", "0.000", RICE_PRICE, null, null)));
        ObjectNode ev2 = offlineGrnBundle(
                2L,
                grn2Id,
                grnSeriesId,
                2L,
                "D4B-S1-GRN-0000002",
                null,
                null,
                null,
                SUPPLIER,
                null,
                null,
                List.of(grnLineMap(
                        Ids.next(), 1, DHAL, null, "LOC-B2", null, "3.000", "0.000", DHAL_PRICE, null, null)));

        // Both GRNs inside one HTTP batch upload: second GRN must NOT be skipped by outer batch Idempotency-Key.
        ResponseEntity<JsonNode> firstUpload = uploadBatch(Ids.next(), 1L, List.of(ev1, ev2));
        assertThat(firstUpload.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(outcomes(firstUpload.getBody())).containsExactly("APPLIED", "APPLIED");
        assertThat(grns.getGrn(grn1Id, buyer())).isPresent();
        assertThat(grns.getGrn(grn2Id, buyer())).isPresent();

        kernel.reset();
        // Resending grn1 with the SAME batchId yields stored replay idempotently, and resending the same
        // document_id under a new event_id/seq yields an APPLIED bundle summary marked duplicate without
        // emitting duplicate GrnConfirmed or inserting duplicate doc_grn/batch rows.
        ObjectNode exactReplay = ev1.deepCopy();
        exactReplay.put("event_id", Ids.next().toString());
        exactReplay.put("device_seq", 3L);
        ResponseEntity<JsonNode> replayResp = uploadBatch(Ids.next(), 3L, List.of(exactReplay));
        assertThat(replayResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(outcomes(replayResp.getBody())).containsExactly("APPLIED");
        assertThat(kernel.committedEvents()).noneMatch(e -> e instanceof GrnConfirmed);
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from trading.doc_grn where document_id = ?", Integer.class, grn1Id))
                .isEqualTo(1);
        // Same batch_id resent -> identical stored ack outcomes & zero extra events.
        UUID batch3 = Ids.next();
        ObjectNode dupEventIdCheck = ev2.deepCopy();
        dupEventIdCheck.put("device_seq", 4L);
        // Reusing an already applied event_id (ev1.event_id) at seq 4 quarantines as DUPLICATE_ID rather than
        // double-applying.
        dupEventIdCheck.put("event_id", ev1.path("event_id").asText());
        ResponseEntity<JsonNode> dupIdResp = uploadBatch(batch3, 4L, List.of(dupEventIdCheck));
        assertThat(dupIdResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(outcomes(dupIdResp.getBody())).containsExactly("QUARANTINED");
        assertThat(kernel.committedEvents()).noneMatch(e -> e instanceof GrnConfirmed);
    }

    @Test
    void missingMrpExpiryUnexpectedSkuDuplicateDropAndE09DirectDropAreAppliedAndFlaggedNeverRejected() {
        UUID noteId = flow.dispatchedNote(SHOP);
        DeliveryView dn = deliveries.getDeliveryNote(noteId, buyer()).orElseThrow();
        UUID dropId = dn.drops().get(0).dropId();

        // 1. Tracked SKU missing printed_mrp and expiry_date + unexpected SKU on drop: applies cleanly and audits
        // REVIEW!
        UUID grn1Id = Ids.next();
        ObjectNode flaggedDropEv = offlineGrnBundle(
                1L,
                grn1Id,
                grnSeriesId,
                1L,
                "D4B-S1-GRN-0000001",
                SELLER,
                dropId,
                noteId,
                SELLER,
                null,
                null,
                List.of(grnLineMap(
                        Ids.next(),
                        1,
                        TRACKED_SKU,
                        null,
                        "MILK-NOMRP",
                        null,
                        "2.000",
                        "0.000",
                        new BigDecimal("450.0000"),
                        null,
                        null)));

        // 2. Duplicate GRN on the same dropId: applies cleanly with DUPLICATE_DROP_GRN flag.
        UUID grn2Id = Ids.next();
        ObjectNode duplicateDropEv = offlineGrnBundle(
                2L,
                grn2Id,
                grnSeriesId,
                2L,
                "D4B-S1-GRN-0000002",
                SELLER,
                dropId,
                noteId,
                SELLER,
                null,
                null,
                List.of(grnLineMap(
                        Ids.next(), 1, RICE, null, "RICE-DUP", "10.000", "10.000", "0.000", RICE_PRICE, null, null)));

        // 3. E-09 Direct-Drop GRN without drop_id or supplier_id (carrying delivery_note_no only):
        // persists document & flags E09_DIRECT_DROP_DEFERRED for REVIEW without inventing E-09 matching.
        UUID grn3Id = Ids.next();
        ObjectNode directDropEv = offlineGrnBundle(
                3L,
                grn3Id,
                grnSeriesId,
                3L,
                "D4B-S1-GRN-0000003",
                null,
                null,
                null,
                null,
                "D4S-DN-UNSCHED-77",
                "Local Direct Drop",
                List.of(grnLineMap(
                        Ids.next(), 1, DHAL, null, "DHAL-DIR", null, "6.000", "0.000", DHAL_PRICE, null, null)));

        // 4. Valid tracked-SKU GRN line with printed MRP and expiry registers a real M2 batch.
        UUID validTrackedGrnId = Ids.next();
        ObjectNode validTrackedEv = offlineGrnBundle(
                4L,
                validTrackedGrnId,
                grnSeriesId,
                4L,
                "D4B-S1-GRN-0000004",
                null,
                null,
                null,
                SUPPLIER,
                null,
                null,
                List.of(grnLineMap(
                        Ids.next(),
                        1,
                        TRACKED_SKU,
                        null,
                        "MILK-VALID",
                        null,
                        "2.000",
                        "0.000",
                        new BigDecimal("450.0000"),
                        today().plusDays(120),
                        new BigDecimal("520.00"))));

        ResponseEntity<JsonNode> resp =
                uploadBatch(Ids.next(), 1L, List.of(flaggedDropEv, duplicateDropEv, directDropEv, validTrackedEv));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(outcomes(resp.getBody())).containsExactly("APPLIED", "APPLIED", "APPLIED", "APPLIED");
        assertThat(cursor()).isEqualTo(4L);

        // Verify missing MRP/expiry deferred new batch registration cleanly without rejecting till upload,
        // while valid tracked-SKU line registered its batch in catalogue.batch.
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select batch_id from trading.doc_grn_line where document_id = ?", UUID.class, grn1Id))
                .isNull();
        Map<String, Object> validBatchRow = superuserJdbc()
                .queryForMap(
                        "select batch_no, printed_mrp, expiry_date from catalogue.batch where origin_document_id = ?",
                        validTrackedGrnId);
        assertThat(validBatchRow.get("batch_no")).isEqualTo("MILK-VALID");
        assertThat((BigDecimal) validBatchRow.get("printed_mrp")).isEqualByComparingTo("520.00");

        String[] flags1 = offlineFlagsOf(grn1Id);
        assertThat(flags1)
                .containsExactlyInAnyOrder(
                        ConfirmOfflineGrnHandler.FLAG_UNEXPECTED_SKU,
                        ConfirmOfflineGrnHandler.FLAG_MRP_MISSING,
                        ConfirmOfflineGrnHandler.FLAG_EXPIRY_MISSING,
                        ConfirmOfflineGrnHandler.FLAG_BATCH_DEFERRED);

        String[] flags2 = offlineFlagsOf(grn2Id);
        assertThat(flags2).contains(ConfirmOfflineGrnHandler.FLAG_DUPLICATE_DROP_GRN);

        Map<String, Object> directRow = superuserJdbc()
                .queryForMap(
                        "select delivery_note_no, supplier_ref, drop_id, supplier_id from trading.doc_grn where document_id = ?",
                        grn3Id);
        assertThat(directRow.get("delivery_note_no")).isEqualTo("D4S-DN-UNSCHED-77");
        assertThat(directRow.get("drop_id")).isNull();
        assertThat(directRow.get("supplier_id")).isNull();
        assertThat(offlineFlagsOf(grn3Id)).contains(ConfirmOfflineGrnHandler.FLAG_E09_DIRECT_DROP_DEFERRED);

        Map<String, Object> directLineRow = superuserJdbc()
                .queryForMap("select batch_id, unit_cost from trading.doc_grn_line where document_id = ?", grn3Id);
        assertThat(directLineRow.get("batch_id")).isNull();
        assertThat(directLineRow.get("unit_cost")).isNull();
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from catalogue.batch where origin_document_id = ?",
                                Integer.class,
                                grn3Id))
                .isZero();

        // Verify REVIEW audit records are written cleanly, and downstream stock/accounting/discrepancy events
        // are withheld for BATCH_REGISTRATION_DEFERRED (grn1Id) and E09_DIRECT_DROP_DEFERRED (grn3Id).
        assertThat(kernel.committedAudit())
                .filteredOn(a -> a.eventType().equals(ConfirmOfflineGrnHandler.AUDIT_FLAGGED)
                        && a.subject().id().equals(grn1Id))
                .hasSize(1);
        assertThat(kernel.committedAudit())
                .filteredOn(a -> a.eventType().equals(ConfirmOfflineGrnHandler.AUDIT_E09_DEFERRED)
                        && a.subject().id().equals(grn3Id))
                .hasSize(1);
        assertThat(kernel.committedEvents())
                .noneMatch(e -> (e instanceof GrnConfirmed c
                                && (c.grnId().equals(grn1Id) || c.grnId().equals(grn3Id)))
                        || (e instanceof DiscrepancyRaised dr
                                && (dr.grnId().equals(grn1Id) || dr.grnId().equals(grn3Id)))
                        || (e instanceof JournalPostingsReady jp
                                && (jp.documentId().equals(grn1Id)
                                        || jp.documentId().equals(grn3Id))));
        UUID registeredValidBatchId = superuserJdbc()
                .queryForObject(
                        "select batch_id from trading.doc_grn_line where document_id = ?",
                        UUID.class,
                        validTrackedGrnId);
        assertThat(registeredValidBatchId).isNotNull();
        assertThat(kernel.committedEvents())
                .filteredOn(e -> e instanceof GrnConfirmed c && c.grnId().equals(validTrackedGrnId))
                .singleElement()
                .satisfies(e -> {
                    GrnConfirmed gc = (GrnConfirmed) e;
                    assertThat(gc.dropId()).isNull();
                    assertThat(gc.lines()).singleElement().satisfies(l -> {
                        assertThat(l.batchId()).isEqualTo(registeredValidBatchId);
                        assertThat(l.unitCost()).isEqualByComparingTo("450.0000");
                    });
                });
        assertThat(kernel.committedEvents())
                .filteredOn(e ->
                        e instanceof JournalPostingsReady jp && jp.documentId().equals(validTrackedGrnId))
                .singleElement()
                .satisfies(e -> {
                    JournalPostingsReady jpr = (JournalPostingsReady) e;
                    assertThat(jpr.postings().get(0).amount()).isEqualByComparingTo("900.00");
                });
    }

    @Test
    void offlineDropGrnEventsDeliverCleanlyToM5InventoryM8ReportingAndM9Journal() {
        UUID noteId = flow.dispatchedNote(SHOP);
        DeliveryView dn = deliveries.getDeliveryNote(noteId, buyer()).orElseThrow();
        UUID dropId = dn.drops().get(0).dropId();

        UUID grnId = Ids.next();
        ObjectNode grnEvent = offlineGrnBundle(
                1L,
                grnId,
                grnSeriesId,
                1L,
                "D4B-S1-GRN-0000001",
                SELLER,
                dropId,
                noteId,
                SELLER,
                null,
                null,
                List.of(
                        grnLineMap(
                                Ids.next(),
                                1,
                                RICE,
                                null,
                                "RICE-B1",
                                "10.000",
                                "8.000",
                                "2.000",
                                RICE_PRICE,
                                null,
                                null),
                        grnLineMap(
                                Ids.next(),
                                2,
                                DHAL,
                                null,
                                "DHAL-B1",
                                "4.000",
                                "4.000",
                                "0.000",
                                DHAL_PRICE,
                                null,
                                null)));

        ResponseEntity<JsonNode> uploadResp = uploadBatch(Ids.next(), 1L, List.of(grnEvent));
        assertThat(uploadResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(outcomes(uploadResp.getBody())).containsExactly("APPLIED");

        EventConsumerDispatcher dispatcher = new EventConsumerDispatcher(
                registry,
                inbox,
                new lk.coopfed.knoweb.kernel.internal.event.DeadLetter(msg -> {}),
                auditFacade,
                json,
                jdbc,
                transactionManager);
        List<OutboxMessage> buyerEvents = superuserJdbc()
                .query(
                        """
                        select event_id, event_type, occurred_at, source, source_seq, owner_entity_id, location_id,
                               aggregate_type, aggregate_id, correlation_id, causation_id, actor_user_id,
                               engine_version, payload::text as payload
                          from kernel.event_outbox
                         where owner_entity_id = ?
                           and event_type in ('grn.confirmed.v1', 'discrepancy.raised.v1', 'journal.postings_ready.v1')
                         order by source_seq
                        """,
                        (rs, i) -> new OutboxMessage(
                                rs.getObject("event_id", UUID.class),
                                rs.getString("event_type"),
                                rs.getTimestamp("occurred_at").toInstant(),
                                rs.getString("source"),
                                rs.getLong("source_seq"),
                                rs.getObject("owner_entity_id", UUID.class),
                                rs.getObject("location_id", UUID.class),
                                rs.getString("aggregate_type"),
                                rs.getObject("aggregate_id", UUID.class),
                                rs.getObject("correlation_id", UUID.class),
                                rs.getObject("causation_id", UUID.class),
                                rs.getObject("actor_user_id", UUID.class),
                                rs.getString("engine_version"),
                                rs.getString("payload")),
                        BUYER);

        assertThat(buyerEvents)
                .extracting(OutboxMessage::eventType)
                .containsExactlyInAnyOrder("grn.confirmed.v1", "discrepancy.raised.v1", "journal.postings_ready.v1");

        for (OutboxMessage message : buyerEvents) {
            if ("grn.confirmed.v1".equals(message.eventType())) {
                assertThat(dispatcher.deliver("m5.receipts", message, 1))
                        .isEqualTo(EventConsumerDispatcher.DeliveryResult.APPLIED);
                assertThat(dispatcher.deliver("m8.trade", message, 1))
                        .isEqualTo(EventConsumerDispatcher.DeliveryResult.APPLIED);
            } else if ("discrepancy.raised.v1".equals(message.eventType())) {
                assertThat(dispatcher.deliver("m8.trade", message, 1))
                        .isEqualTo(EventConsumerDispatcher.DeliveryResult.APPLIED);
            } else if ("journal.postings_ready.v1".equals(message.eventType())) {
                assertThat(dispatcher.deliver("m9.journal", message, 1))
                        .isEqualTo(EventConsumerDispatcher.DeliveryResult.APPLIED);
            }
        }

        // M5 stock lots received (6.000 GOOD + 2.000 DAMAGED RICE = 8.000, plus 4.000 GOOD DHAL = 12.000) at SHOP.
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select coalesce(sum(qty_on_hand), 0) from inventory.stock_lot where owner_entity_id = ? and location_id = ?",
                                BigDecimal.class,
                                BUYER,
                                SHOP))
                .isEqualByComparingTo("12.000");

        // M8 trade projection recorded GRN + DISCREPANCY document events & 2 RECEIVED line facts.
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from reporting.trade_document_event where document_id = ? and doc_type = 'GRN'",
                                Integer.class,
                                grnId))
                .isEqualTo(1);
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from reporting.trade_document_event where owner_entity_id = ? and doc_type = 'DISCREPANCY'",
                                Integer.class,
                                BUYER))
                .isEqualTo(1);
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from reporting.trade_line_fact where document_id = ? and measure = 'RECEIVED'",
                                Integer.class,
                                grnId))
                .isEqualTo(2);

        // M9 journal posting recorded BUYER GOODS entry (1280.00).
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select coalesce(sum(amount), 0) from integration.journal_posting where document_id = ? and owner_entity_id = ?",
                                BigDecimal.class,
                                grnId,
                                BUYER))
                .isEqualByComparingTo("1280.00");
    }

    @Test
    void hookFailureRollsBackKernelHeaderLinesAndDocGrnAtomically() {
        UUID grnId = Ids.next();
        ObjectNode ev = offlineGrnBundle(
                1L,
                grnId,
                grnSeriesId,
                1L,
                "D4B-S1-GRN-0000001",
                null,
                null,
                null,
                SUPPLIER,
                null,
                null,
                List.of(grnLineMap(Ids.next(), 1, RICE, null, "B-RB", null, "2.000", "0.000", RICE_PRICE, null, null)));

        // Force failure inside ConfirmOfflineGrnHandler by passing an invalid null location on scope and payload.
        ((ObjectNode) ev.path("payload").path("document")).remove("location_id");
        String rehashed = bundleHash(
                ev.path("payload").path("document"), ev.path("payload").path("lines"));
        ((ObjectNode) ev.path("payload")).put("content_hash", rehashed);
        ev.put("content_hash", rehashed);

        DocumentBundleCommand cmd = new DocumentBundleCommand(
                UUID.fromString(ev.path("event_id").asText()),
                "grn.confirmed.v1",
                Instant.parse(ev.path("occurred_at").asText()),
                null,
                1L,
                "1.5.0",
                null,
                rehashed,
                ev.path("payload"));

        ScopeContext noLocationOwn = ScopeContext.dev(TradingFixture.BUYER_USER, BUYER, null);
        assertThatThrownBy(() -> bundleHandler.ingest(cmd, noLocationOwn))
                .hasMessageContaining("m4.grn.location_unknown");

        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from kernel.document where document_id = ?", Integer.class, grnId))
                .isZero();
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from trading.doc_grn where document_id = ?", Integer.class, grnId))
                .isZero();
        assertThat(kernel.committedEvents()).isEmpty();
        assertThat(kernel.committedAudit()).isEmpty();
    }

    // ---- helpers --------------------------------------------------------------------------------

    private ObjectNode offlineGrnBundle(
            long seq,
            UUID documentId,
            UUID seriesId,
            long docNumber,
            String docNumberDisplay,
            UUID counterpartyEntityId,
            UUID dropId,
            UUID deliveryDocumentId,
            UUID supplierId,
            String deliveryNoteNo,
            String supplierRef,
            List<Map<String, Object>> lineMaps) {
        ObjectNode event = json.createObjectNode();
        event.put("event_id", Ids.next().toString());
        event.put("event_type", "grn.confirmed.v1");
        event.put("device_seq", seq);
        event.put("occurred_at", Instant.now().toString());
        event.put("actor_user_id", TradingFixture.BUYER_USER.toString());
        event.put("engine_version", "1.5.0");

        ObjectNode payload = json.createObjectNode();
        ObjectNode document = payload.putObject("document");
        document.put("document_id", documentId.toString());
        document.put("doc_type_code", "GRN");
        document.put("series_id", seriesId.toString());
        document.put("doc_number", docNumber);
        document.put("doc_number_display", docNumberDisplay);
        document.put("owner_entity_id", BUYER.toString());
        if (counterpartyEntityId != null) {
            document.put("counterparty_entity_id", counterpartyEntityId.toString());
        }
        document.put("location_id", SHOP.toString());
        document.put("till_position_id", TILL_POS.toString());
        document.put("device_id", DEVICE.toString());
        document.put("status", "CONFIRMED");
        document.put("issued_at", Instant.now().toString());
        document.put("business_date", today().toString());
        document.put("operator_user_id", TradingFixture.BUYER_USER.toString());
        document.put("currency", "LKR");
        document.put("net_amount", "100.00");
        document.put("tax_amount", "0.00");
        document.put("gross_amount", "100.00");
        document.put("origin", "OFFLINE");
        document.put("device_seq", seq);

        ArrayNode lines = payload.putArray("lines");
        lineMaps.forEach(m -> lines.add(json.valueToTree(m)));

        ObjectNode grn = payload.putObject("grn");
        if (dropId != null) {
            grn.put("drop_id", dropId.toString());
        }
        if (deliveryDocumentId != null) {
            grn.put("delivery_document_id", deliveryDocumentId.toString());
        }
        if (supplierId != null) {
            grn.put("supplier_id", supplierId.toString());
        }
        if (deliveryNoteNo != null) {
            grn.put("delivery_note_no", deliveryNoteNo);
        }
        if (supplierRef != null) {
            grn.put("supplier_ref", supplierRef);
        }
        grn.put("received_on", today().toString());
        grn.put("counted_by", TradingFixture.BUYER_USER.toString());
        grn.put("confirmed_by", TradingFixture.BUYER_USER.toString());
        grn.put("confirmed_at", Instant.now().toString());

        ArrayNode history = payload.putArray("state_history");
        history.addObject()
                .put("from_status", "DRAFT")
                .put("to_status", "CONFIRMED")
                .put("occurred_at", Instant.now().toString())
                .put("actor_user_id", TradingFixture.BUYER_USER.toString());

        String hash = bundleHash(document, lines);
        payload.put("content_hash", hash);
        event.set("payload", payload);
        event.put("content_hash", hash);
        return event;
    }

    private static Map<String, Object> grnLineMap(
            Object lineId,
            int lineNo,
            UUID skuId,
            UUID batchId,
            String batchNo,
            String expectedQty,
            String receivedQty,
            String damagedQty,
            BigDecimal unitCost,
            LocalDate expiryDate,
            BigDecimal printedMrp) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("line_no", lineNo);
        m.put("line_id", lineId.toString());
        m.put("sku_id", skuId.toString());
        if (batchId != null) {
            m.put("batch_id", batchId.toString());
        }
        if (batchNo != null) {
            m.put("batch_no", batchNo);
        }
        m.put("uom_code", "EA");
        m.put("qty", receivedQty);
        if (expectedQty != null) {
            m.put("expected_qty", expectedQty);
        }
        m.put("received_qty", receivedQty);
        if (damagedQty != null) {
            m.put("damaged_qty", damagedQty);
        }
        if (expiryDate != null) {
            m.put("expiry_date", expiryDate.toString());
        }
        if (printedMrp != null) {
            m.put("printed_mrp", printedMrp.toPlainString());
        }
        m.put("unit_price", unitCost.toPlainString());
        m.put("unit_cost_at_issue", unitCost.toPlainString());
        m.put("tax_amount", "0.00");
        m.put(
                "line_total",
                unitCost.multiply(new BigDecimal(receivedQty))
                        .setScale(2, java.math.RoundingMode.HALF_UP)
                        .toPlainString());
        return m;
    }

    private static String bundleHash(JsonNode document, JsonNode lines) {
        return lk.coopfed.knoweb.kernel.internal.document.BundleHash.of(document, lines);
    }

    private ResponseEntity<JsonNode> uploadBatch(UUID batchId, long firstSeq, List<ObjectNode> events) {
        ObjectNode batch = json.createObjectNode();
        batch.put("batch_id", batchId.toString());
        batch.put("first_seq", firstSeq);
        batch.put("last_seq", firstSeq + events.size() - 1);
        batch.put("app_version", "1.5.0");
        batch.put("snapshot_version_in_use", 0);
        batch.put("device_clock", Instant.now().toString());
        ArrayNode arr = batch.putArray("events");
        events.forEach(arr::add);

        HttpHeaders headers = TestIdentityProvider.deviceHeaders(DEVICE);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        return http.exchange(
                "/v1/sync/devices/" + DEVICE + "/batches",
                HttpMethod.POST,
                new HttpEntity<>(batch, headers),
                JsonNode.class);
    }

    private static List<String> outcomes(JsonNode ack) {
        List<String> list = new ArrayList<>();
        ack.path("outcomes").forEach(o -> list.add(o.path("outcome").asText()));
        return list;
    }

    private long cursor() {
        return superuserJdbc()
                .queryForObject(
                        "select last_applied_seq from kernel.device_sync_cursor where device_id = ?",
                        Long.class,
                        DEVICE);
    }

    private ScopeContext shopOwnScope(UUID entityId, UUID locationId, UUID deviceId) {
        Scope s = new Scope(entityId, locationId);
        return new ScopeContext(
                TradingFixture.BUYER_USER,
                deviceId,
                entityId,
                List.of(s),
                s,
                PolicyClass.OWN,
                null,
                null,
                Locale.ENGLISH,
                Ids.next());
    }

    private String[] offlineFlagsOf(UUID grnId) {
        return superuserJdbc()
                .queryForObject(
                        "select coalesce(array_to_string(offline_flags, ','), '') from trading.doc_grn where document_id = ?",
                        String.class,
                        grnId)
                .split(",");
    }

    private void inTx(ScopeContext scope, Runnable work) {
        outer.run(scope, () -> {
            work.run();
            return null;
        });
    }
}
