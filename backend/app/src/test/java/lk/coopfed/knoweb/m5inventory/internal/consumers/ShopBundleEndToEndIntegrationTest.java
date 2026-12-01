package lk.coopfed.knoweb.m5inventory.internal.consumers;

import static lk.coopfed.knoweb.m5inventory.InventoryFixture.own;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.EventConsumer;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.kernel.internal.event.EventConsumerDispatcher;
import lk.coopfed.knoweb.kernel.internal.event.EventConsumerDispatcher.DeliveryResult;
import lk.coopfed.knoweb.kernel.internal.event.OutboxMessage;
import lk.coopfed.knoweb.kernel.internal.sync.SyncTestKeys;
import lk.coopfed.knoweb.m5inventory.InventoryFixture;
import lk.coopfed.knoweb.m5inventory.api.LotCondition;
import lk.coopfed.knoweb.m5inventory.api.Movement;
import lk.coopfed.knoweb.m5inventory.api.MovementType;
import lk.coopfed.knoweb.m5inventory.api.PostMovements;
import lk.coopfed.knoweb.m5inventory.api.StockLedger;
import lk.coopfed.knoweb.m5inventory.query.InventoryQueries;
import lk.coopfed.knoweb.m5inventory.query.LotBalance;
import lk.coopfed.knoweb.testsupport.OuterCommand;
import lk.coopfed.knoweb.testsupport.PostgresIntegrationTest;
import lk.coopfed.knoweb.testsupport.TillSimulator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Practical End-to-End verification of offline primary till shop operations (TILL-SHOP-03):
 * Desktop Till Bundle Producer
 *   → Offline Outbox
 *   → Sync Gateway (POST /v1/sync/devices/{id}/batches)
 *   → EventApplier (BundleHash, BundleShape, sequence verification, sync_event, device_event_outbox)
 *   → EventConsumerDispatcher (relay queue delivery with device scope)
 *   → M5 Bundle Consumers (Count, WriteOff, Repack, Transfer)
 *   → M5 Inventory Database & Ledger (inventory.* tables, stock_movement ledger, audit_log, domain events).
 */
class ShopBundleEndToEndIntegrationTest extends PostgresIntegrationTest {

    private static final UUID MPCS = UUID.fromString("0190e6a0-0000-7000-8000-000000000002");
    private static final UUID SHOP = UUID.fromString("0190e6a0-0000-7000-8000-000000000101");
    private static final UUID OTHER_LOCATION = UUID.fromString("0190e6a0-0000-7000-8000-000000000102");
    private static final UUID POSITION = UUID.fromString("0190e6a0-0000-7000-8000-000000000201");
    private static final UUID DEVICE = UUID.fromString("0190e6a0-0000-7000-8000-000000000301");
    private static final UUID SERIES = UUID.fromString("0190e6a0-0000-7000-8000-000000000401");

    @Autowired
    TestRestTemplate http;

    @Autowired
    ObjectMapper json;

    @Autowired
    ApplicationContext context;

    @Autowired
    lk.coopfed.knoweb.kernel.internal.event.EventConsumerRegistry registry;

    @Autowired
    lk.coopfed.knoweb.kernel.internal.event.InboxGuard inbox;

    @Autowired
    lk.coopfed.knoweb.kernel.api.AuditFacade audit;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Autowired
    StockLedger ledger;

    @Autowired
    OuterCommand outer;

    @Autowired
    InventoryQueries inventory;

    private InventoryFixture fixture;
    private UUID riceSku;
    private UUID riceBatch;
    private UUID dhalSku;
    private UUID dhalBatch;
    private UUID packSku;
    private UUID recipeId;

    @BeforeEach
    void setupShopAndReferenceData() {
        JdbcTemplate db = superuserJdbc();
        forget(db);
        fixture = new InventoryFixture(db);
        fixture.clean();

        // 1. Entities & Locations
        fixture.entity(MPCS, "MPCS01", "MPCS");
        db.update(
                """
                insert into party.location (location_id, owner_entity_id, location_code, location_type, name_en, status)
                values (?, ?, 'SHOP01', 'SHOP', 'Main Society Shop', 'ACTIVE')
                """,
                SHOP,
                MPCS);
        db.update(
                """
                insert into party.location (location_id, owner_entity_id, location_code, location_type, name_en, status)
                values (?, ?, 'WHS01', 'WAREHOUSE', 'Central Warehouse', 'ACTIVE')
                """,
                OTHER_LOCATION,
                MPCS);

        // 2. Till Position & Device (Primary till)
        db.update(
                "insert into party.till_position (till_position_id, location_id, position_no, owner_entity_id) values (?, ?, 1, ?)",
                POSITION,
                SHOP,
                MPCS);
        db.update(
                """
                insert into party.device (device_id, hardware_serial, device_kind, owner_entity_id,
                                          current_till_position_id, status, enrolled_at, location_id)
                values (?, 'SN-SHOP-0001', 'POS_TERMINAL', ?, ?, 'ACTIVE', now(), ?)
                """,
                DEVICE,
                MPCS,
                POSITION,
                SHOP);
        db.update("insert into kernel.device_sync_cursor (device_id, owner_entity_id) values (?, ?)", DEVICE, MPCS);

        // 3. Items, Batches and Initial Stock
        riceSku = fixture.sku(MPCS, "RICE-5KG");
        riceBatch = fixture.batch(riceSku, MPCS, "B-RICE-2026", LocalDate.of(2027, 12, 31));
        dhalSku = fixture.sku(MPCS, "DHAL-1KG");
        dhalBatch = fixture.batch(dhalSku, MPCS, "B-DHAL-2026", LocalDate.of(2027, 12, 31));
        packSku = fixture.plainSku(MPCS, "RICE-PK-10KG", "REPACK_OUTPUT");

        // Assortments
        for (UUID sku : List.of(riceSku, dhalSku, packSku)) {
            db.update(
                    """
                    insert into catalogue.location_assortment (location_id, sku_id, reasons, sell_through, since, owner_entity_id)
                    values (?, ?, ARRAY['LOCAL']::text[], false, now(), ?)
                    on conflict (location_id, sku_id) do nothing
                    """,
                    SHOP,
                    sku,
                    MPCS);
        }

        // Post Initial Stock: 10 RICE at 100.00 each, 20 DHAL at 50.00 each
        outer.run(
                own(MPCS),
                () -> ledger.post(
                        new PostMovements(
                                Ids.next(),
                                null,
                                null,
                                List.of(
                                        new Movement(
                                                SHOP,
                                                riceBatch,
                                                LotCondition.GOOD,
                                                MovementType.RECEIPT,
                                                new BigDecimal("10.000"),
                                                new BigDecimal("100.0000"),
                                                null),
                                        new Movement(
                                                SHOP,
                                                dhalBatch,
                                                LotCondition.GOOD,
                                                MovementType.RECEIPT,
                                                new BigDecimal("20.000"),
                                                new BigDecimal("50.0000"),
                                                null))),
                        own(MPCS)));

        // 4. Repack Recipe: 10 RICE -> 10 PACK (0% expected loss)
        recipeId = Ids.next();
        db.update(
                """
                insert into inventory.repack_recipe (recipe_id, owner_entity_id, name, input_sku_id, input_qty,
                                                    output_sku_id, output_qty, expected_loss_pct, status, defined_at)
                values (?, ?, 'Repack Rice 10kg', ?, 10.000, ?, 10.000, 0.00, 'ACTIVE', now())
                """,
                recipeId,
                MPCS,
                riceSku,
                packSku);

        kernel.reset();
    }

    @AfterEach
    void tearDown() {
        forget(superuserJdbc());
        fixture.clean();
    }

    // =========================================================================
    // STEP 2: WORKFLOW 1 — STOCK COUNT
    // =========================================================================

    @Test
    void stockCountInToleranceAutopostsStockAdjustmentEndToEnd() throws Exception {
        TillSimulator till = till();

        // 1. Initial State
        assertThat(onHand(SHOP, riceSku)).isEqualByComparingTo("10.000");

        // 2. Till produces count.recorded.v1 bundle (counted 10.000, expected 10.000)
        UUID countDocId = Ids.next();
        UUID taskId = Ids.next();
        long seq = 1;
        Map<String, Object> payload = buildCountBundle(
                countDocId, taskId, seq, List.of(countLine(1, riceSku, riceBatch, "10.000", "10.000", "GOOD")));

        till.recordBundle("count.recorded.v1", "count", countDocId, payload);
        assertThat(till.pending()).isEqualTo(1);

        // 3. Upload through isolated Sync Gateway via HTTP
        till.drain(50, Instant.now().plusSeconds(30));
        assertThat(till.pending()).isZero();

        // 4. Deliver through EventConsumerDispatcher
        deliverTheTillsEvents();

        // 5. Verify M5 Inventory Database & Ledger
        Integer countStatus = superuserJdbc()
                .queryForObject(
                        "select count(*) from inventory.count_task where task_id = ? and status = 'CLOSED'",
                        Integer.class,
                        taskId);
        assertThat(countStatus).isEqualTo(1);

        // In tolerance: zero difference, stock remains 10.000
        assertThat(onHand(SHOP, riceSku)).isEqualByComparingTo("10.000");

        // Audit check
        Integer auditCount = superuserJdbc()
                .queryForObject(
                        "select count(*) from kernel.audit_event where event_type_code = 'COUNT_TOLERANCE_CLEARED' and subject_id = ?",
                        Integer.class,
                        taskId);
        assertThat(auditCount).isEqualTo(1);
    }

    @Test
    void stockCountOutOfToleranceRoutesToVarianceReviewWithoutMovementEndToEnd() throws Exception {
        TillSimulator till = till();

        // 1. Initial State
        assertThat(onHand(SHOP, riceSku)).isEqualByComparingTo("10.000");

        // 2. Till produces count.recorded.v1 with large variance (counted 6.000, expected 10.000 -> -40% variance)
        UUID countDocId = Ids.next();
        UUID taskId = Ids.next();
        long seq = 1;
        Map<String, Object> payload = buildCountBundle(
                countDocId, taskId, seq, List.of(countLine(1, riceSku, riceBatch, "6.000", "10.000", "GOOD")));

        till.recordBundle("count.recorded.v1", "count", countDocId, payload);

        // 3. Upload through isolated Sync Gateway via HTTP
        till.drain(50, Instant.now().plusSeconds(30));
        assertThat(till.pending()).isZero();

        // 4. Deliver through EventConsumerDispatcher
        deliverTheTillsEvents();

        // 5. Verify M5 Inventory Database & Ledger
        String status = superuserJdbc()
                .queryForObject("select status from inventory.count_task where task_id = ?", String.class, taskId);
        assertThat(status).isEqualTo("VARIANCE_REVIEW");

        // Stock NOT adjusted before supervisor approval
        assertThat(onHand(SHOP, riceSku)).isEqualByComparingTo("10.000");

        // Zero movements posted for this task
        Integer movements = superuserJdbc()
                .queryForObject(
                        "select count(*) from inventory.stock_movement where document_id = ?", Integer.class, taskId);
        assertThat(movements).isZero();

        // Audit check
        Integer auditCount = superuserJdbc()
                .queryForObject(
                        "select count(*) from kernel.audit_event where event_type_code = 'COUNT_SUBMITTED' and subject_id = ?",
                        Integer.class,
                        taskId);
        assertThat(auditCount).isEqualTo(1);
    }

    // =========================================================================
    // STEP 2: WORKFLOW 2 — WRITE-OFF
    // =========================================================================

    @Test
    void writeOffCreatesDraftWithoutStockDeductionEndToEnd() throws Exception {
        TillSimulator till = till();

        // 1. Initial State
        assertThat(onHand(SHOP, dhalSku)).isEqualByComparingTo("20.000");

        // 2. Till produces writeoff.requested.v1 bundle (2 units spoilage)
        UUID writeOffId = Ids.next();
        long seq = 1;
        Map<String, Object> payload = buildWriteOffBundle(
                writeOffId,
                seq,
                "SPOILAGE",
                List.of(docLine(1, dhalSku, dhalBatch, "2.000", "50.0000", "100.00", "GOOD")));

        till.recordBundle("writeoff.requested.v1", "writeoff", writeOffId, payload);

        // 3. Upload through isolated Sync Gateway via HTTP
        till.drain(50, Instant.now().plusSeconds(30));
        assertThat(till.pending()).isZero();

        // 4. Deliver through EventConsumerDispatcher
        deliverTheTillsEvents();

        // 5. Verify M5 Inventory Database & Ledger
        Map<String, Object> writeOffRow = superuserJdbc()
                .queryForMap(
                        "select status, category, note from inventory.write_off where write_off_id = ?", writeOffId);
        assertThat(writeOffRow.get("status")).isEqualTo("DRAFT");
        assertThat(writeOffRow.get("category")).isEqualTo("SPOILAGE");
        assertThat(writeOffRow.get("note")).isEqualTo("Damaged goods in shop");

        BigDecimal lineQty = superuserJdbc()
                .queryForObject(
                        "select qty from inventory.write_off_line where write_off_id = ?",
                        BigDecimal.class,
                        writeOffId);
        assertThat(lineQty).isEqualByComparingTo("2.000");

        // NO stock movement before supervisor approval
        assertThat(onHand(SHOP, dhalSku)).isEqualByComparingTo("20.000");
        Integer movements = superuserJdbc()
                .queryForObject(
                        "select count(*) from inventory.stock_movement where document_id = ?",
                        Integer.class,
                        writeOffId);
        assertThat(movements).isZero();

        // Audit check
        Integer auditCount = superuserJdbc()
                .queryForObject(
                        "select count(*) from kernel.audit_event where event_type_code = 'WRITEOFF_REQUESTED' and subject_id = ?",
                        Integer.class,
                        writeOffId);
        assertThat(auditCount).isEqualTo(1);
    }

    // =========================================================================
    // STEP 2: WORKFLOW 3 — REPACK
    // =========================================================================

    @Test
    void repackTransformsLotsAndConservesValuationEndToEnd() throws Exception {
        TillSimulator till = till();

        // 1. Initial State: Input 10 RICE, Output 0 PACK
        assertThat(onHand(SHOP, riceSku)).isEqualByComparingTo("10.000");
        assertThat(onHand(SHOP, packSku)).isEqualByComparingTo("0.000");

        UUID inputLotId = superuserJdbc()
                .queryForObject(
                        "select stock_lot_id from inventory.stock_lot where sku_id = ? and location_id = ? and qty_on_hand > 0 limit 1",
                        UUID.class,
                        riceSku,
                        SHOP);

        // 2. Till produces repack.executed.v1 bundle (10 RICE -> 10 PACK)
        UUID repackId = Ids.next();
        long seq = 1;
        Map<String, Object> payload = buildRepackBundle(
                repackId,
                seq,
                recipeId,
                "10.000",
                "10.000",
                "0.000",
                List.of(inputLotId),
                List.of(docLine(1, packSku, null, "10.000", "100.0000", "1000.00", "GOOD")));

        till.recordBundle("repack.executed.v1", "repack", repackId, payload);

        // 3. Upload through isolated Sync Gateway via HTTP
        till.drain(50, Instant.now().plusSeconds(30));
        assertThat(till.pending()).isZero();

        // 4. Deliver through EventConsumerDispatcher
        deliverTheTillsEvents();

        // 5. Verify M5 Inventory Database & Ledger
        Integer repacks = superuserJdbc()
                .queryForObject("select count(*) from inventory.repack where repack_id = ?", Integer.class, repackId);
        assertThat(repacks).isEqualTo(1);

        // Input deducted, Output produced
        assertThat(onHand(SHOP, riceSku)).isEqualByComparingTo("0.000");
        assertThat(onHand(SHOP, packSku)).isEqualByComparingTo("10.000");

        // Stock movement ledger check
        List<Map<String, Object>> movements = superuserJdbc()
                .queryForList(
                        "select movement_type, qty_delta, unit_cost_at_movement from inventory.stock_movement where document_id = ? order by movement_seq",
                        repackId);
        assertThat(movements).hasSize(2);
        assertThat(movements.get(0).get("movement_type")).isEqualTo("REPACK_CONSUME");
        assertThat(new BigDecimal(movements.get(0).get("qty_delta").toString())).isEqualByComparingTo("-10.000");
        assertThat(movements.get(1).get("movement_type")).isEqualTo("REPACK_PRODUCE");
        assertThat(new BigDecimal(movements.get(1).get("qty_delta").toString())).isEqualByComparingTo("10.000");

        // Cost valuation conservation check (10 * 100.00 = 1000.00 before and after)
        BigDecimal inputUnitCost =
                new BigDecimal(movements.get(0).get("unit_cost_at_movement").toString());
        BigDecimal outputUnitCost =
                new BigDecimal(movements.get(1).get("unit_cost_at_movement").toString());
        assertThat(inputUnitCost).isEqualByComparingTo(outputUnitCost);

        // Audit check
        Integer auditCount = superuserJdbc()
                .queryForObject(
                        "select count(*) from kernel.audit_event where event_type_code = 'REPACK_EXECUTED' and subject_id = ?",
                        Integer.class,
                        repackId);
        assertThat(auditCount).isEqualTo(1);
    }

    // =========================================================================
    // STEP 2: WORKFLOW 4 — STOCK TRANSFER
    // =========================================================================

    @Test
    void stockTransferDeductsSourceStockWithoutPrematurelyIncreasingDestinationEndToEnd() throws Exception {
        TillSimulator till = till();

        // 1. Initial State: SHOP has 20 DHAL, WAREHOUSE has 0 DHAL
        assertThat(onHand(SHOP, dhalSku)).isEqualByComparingTo("20.000");
        assertThat(onHand(OTHER_LOCATION, dhalSku)).isEqualByComparingTo("0.000");

        // 2. Till produces transfer.issued.v1 bundle (5 DHAL transferred to WAREHOUSE)
        UUID transferId = Ids.next();
        long seq = 1;
        Map<String, Object> payload = buildTransferBundle(
                transferId,
                seq,
                OTHER_LOCATION,
                List.of(docLine(1, dhalSku, dhalBatch, "5.000", "50.0000", "250.00", "GOOD")));

        till.recordBundle("transfer.issued.v1", "transfer", transferId, payload);

        // 3. Upload through isolated Sync Gateway via HTTP
        till.drain(50, Instant.now().plusSeconds(30));
        assertThat(till.pending()).isZero();

        // 4. Deliver through EventConsumerDispatcher
        deliverTheTillsEvents();

        // 5. Verify M5 Inventory Database & Ledger
        UUID destLocation = superuserJdbc()
                .queryForObject(
                        "select to_location_id from inventory.transfer where transfer_id = ?", UUID.class, transferId);
        assertThat(destLocation).isEqualTo(OTHER_LOCATION);

        // Source reduced from 20 to 15
        assertThat(onHand(SHOP, dhalSku)).isEqualByComparingTo("15.000");

        // Destination stock NOT increased prematurely
        assertThat(onHand(OTHER_LOCATION, dhalSku)).isEqualByComparingTo("0.000");

        // Ledger verification
        List<Map<String, Object>> movements = superuserJdbc()
                .queryForList(
                        "select movement_type, qty_delta, source from inventory.stock_movement where document_id = ?",
                        transferId);
        assertThat(movements).hasSize(1);
        assertThat(movements.get(0).get("movement_type")).isEqualTo("TRANSFER_OUT");
        assertThat(new BigDecimal(movements.get(0).get("qty_delta").toString())).isEqualByComparingTo("-5.000");
        assertThat(movements.get(0).get("source")).isEqualTo(DEVICE.toString());

        // Audit check
        Integer auditCount = superuserJdbc()
                .queryForObject(
                        "select count(*) from kernel.audit_event where event_type_code = 'TRANSFER_ISSUED' and subject_id = ?",
                        Integer.class,
                        transferId);
        assertThat(auditCount).isEqualTo(1);
    }

    // =========================================================================
    // STEP 3: SAFETY AND FAILURE TESTS
    // =========================================================================

    @Test
    void replayingTransferEventCausesNoDuplicateMovements() throws Exception {
        TillSimulator till = till();

        UUID transferId = Ids.next();
        long seq = 1;
        Map<String, Object> payload = buildTransferBundle(
                transferId,
                seq,
                OTHER_LOCATION,
                List.of(docLine(1, dhalSku, dhalBatch, "3.000", "50.0000", "150.00", "GOOD")));

        till.recordBundle("transfer.issued.v1", "transfer", transferId, payload);
        till.drain(50, Instant.now().plusSeconds(30));
        deliverTheTillsEvents();

        assertThat(onHand(SHOP, dhalSku)).isEqualByComparingTo("17.000");
        Integer initialMovements = superuserJdbc()
                .queryForObject(
                        "select count(*) from inventory.stock_movement where document_id = ?",
                        Integer.class,
                        transferId);
        assertThat(initialMovements).isEqualTo(1);

        // Re-deliver outbox message
        List<OutboxMessage> messages = outboxOf(DEVICE);
        for (OutboxMessage msg : messages) {
            DeliveryResult result = dispatcher().deliver("m5.transfer-bundles", msg, 1);
            assertThat(result).isIn(DeliveryResult.APPLIED, DeliveryResult.DUPLICATE);
        }

        // Movements count remains exactly 1; balance unchanged
        Integer finalMovements = superuserJdbc()
                .queryForObject(
                        "select count(*) from inventory.stock_movement where document_id = ?",
                        Integer.class,
                        transferId);
        assertThat(finalMovements).isEqualTo(1);
        assertThat(onHand(SHOP, dhalSku)).isEqualByComparingTo("17.000");
    }

    @Test
    void repackInvalidLotIdRejectedWithoutStockMutation() throws Exception {
        TillSimulator till = till();

        UUID fakeLotId = UUID.randomUUID();
        UUID repackId = Ids.next();
        long seq = 1;
        Map<String, Object> payload = buildRepackBundle(
                repackId,
                seq,
                recipeId,
                "10.000",
                "10.000",
                "0.000",
                List.of(fakeLotId),
                List.of(docLine(1, packSku, null, "10.000", "100.0000", "1000.00", "GOOD")));

        till.recordBundle("repack.executed.v1", "repack", repackId, payload);
        till.drain(50, Instant.now().plusSeconds(30));

        // Delivering the event fails closed
        List<OutboxMessage> messages = outboxOf(DEVICE);
        for (OutboxMessage msg : messages) {
            DeliveryResult res = dispatcher().deliver("m5.repack-bundles", msg, 1);
            assertThat(res).isEqualTo(DeliveryResult.RETRY); // or failed without movement
        }

        // Balances remain untouched
        assertThat(onHand(SHOP, riceSku)).isEqualByComparingTo("10.000");
        assertThat(onHand(SHOP, packSku)).isEqualByComparingTo("0.000");
        Integer movements = superuserJdbc()
                .queryForObject(
                        "select count(*) from inventory.stock_movement where document_id = ?", Integer.class, repackId);
        assertThat(movements).isZero();
    }

    @Test
    void wrongLocationEventRefusedWithoutStockMutation() throws Exception {
        TillSimulator till = till();

        // Bundle claims to be at OTHER_LOCATION, but device is enrolled at SHOP
        UUID countDocId = Ids.next();
        UUID taskId = Ids.next();
        long seq = 1;
        Map<String, Object> payload = buildCountBundle(
                countDocId, taskId, seq, List.of(countLine(1, riceSku, riceBatch, "10.000", "10.000", "GOOD")));
        // Tamper location in document
        ((Map<String, Object>) payload.get("document")).put("location_id", OTHER_LOCATION.toString());

        till.recordBundle("count.recorded.v1", "count", countDocId, payload);
        till.drain(50, Instant.now().plusSeconds(30));

        // Delivery fails with m5.location.not_in_scope
        List<OutboxMessage> messages = outboxOf(DEVICE);
        for (OutboxMessage msg : messages) {
            DeliveryResult res = dispatcher().deliver("m5.count-bundles", msg, 1);
            assertThat(res).isEqualTo(DeliveryResult.RETRY);
        }

        // No count task created for OTHER_LOCATION
        Integer tasks = superuserJdbc()
                .queryForObject("select count(*) from inventory.count_task where task_id = ?", Integer.class, taskId);
        assertThat(tasks).isZero();
    }

    @Test
    void transactionRollbackOnPartialLineFailureLeavesNoMovements() throws Exception {
        TillSimulator till = till();

        UUID transferId = Ids.next();
        long seq = 1;
        // Multi-line transfer where line 2 has negative quantity (invalid)
        Map<String, Object> payload = buildTransferBundle(
                transferId,
                seq,
                OTHER_LOCATION,
                List.of(
                        docLine(1, dhalSku, dhalBatch, "5.000", "50.0000", "250.00", "GOOD"),
                        docLine(2, riceSku, riceBatch, "-2.000", "100.0000", "-200.00", "GOOD")));

        till.recordBundle("transfer.issued.v1", "transfer", transferId, payload);
        till.drain(50, Instant.now().plusSeconds(30));

        List<OutboxMessage> messages = outboxOf(DEVICE);
        for (OutboxMessage msg : messages) {
            DeliveryResult res = dispatcher().deliver("m5.transfer-bundles", msg, 1);
            assertThat(res).isEqualTo(DeliveryResult.RETRY);
        }

        // Both balances untouched; zero partial movements
        assertThat(onHand(SHOP, dhalSku)).isEqualByComparingTo("20.000");
        assertThat(onHand(SHOP, riceSku)).isEqualByComparingTo("10.000");
        Integer movements = superuserJdbc()
                .queryForObject(
                        "select count(*) from inventory.stock_movement where document_id = ?",
                        Integer.class,
                        transferId);
        assertThat(movements).isZero();
    }

    // =========================================================================
    // HELPER METHODS
    // =========================================================================

    private TillSimulator till() {
        return new TillSimulator(http, json, DEVICE, SHOP, SyncTestKeys.signingKey(context))
                .sellsAs(MPCS, POSITION, SERIES, "M6S1-1");
    }

    private EventConsumerDispatcher dispatcher() {
        return new EventConsumerDispatcher(
                registry,
                inbox,
                new lk.coopfed.knoweb.kernel.internal.event.DeadLetter(message -> {}),
                audit,
                json,
                jdbc,
                transactionManager);
    }

    private void deliverTheTillsEvents() {
        List<OutboxMessage> messages = outboxOf(DEVICE);
        Map<String, Set<String>> queues = consumerQueues();
        assertThat(messages).isNotEmpty();
        for (OutboxMessage message : messages) {
            for (Map.Entry<String, Set<String>> queue : queues.entrySet()) {
                if (queue.getValue().contains(message.eventType())) {
                    DeliveryResult res = dispatcher().deliver(queue.getKey(), message, 1);
                    assertThat(res).isIn(DeliveryResult.APPLIED, DeliveryResult.DUPLICATE);
                }
            }
        }
    }

    private List<OutboxMessage> outboxOf(UUID device) {
        return superuserJdbc()
                .query(
                        """
                select event_id, event_type, occurred_at, source, source_seq, owner_entity_id, location_id,
                       aggregate_type, aggregate_id, correlation_id, causation_id, actor_user_id,
                       engine_version, payload::text as payload
                  from kernel.event_outbox
                 where source = ?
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
                        device.toString());
    }

    private static Map<String, Set<String>> consumerQueues() {
        Map<String, Set<String>> queues = new TreeMap<>();
        for (String type : List.of(
                "lk.coopfed.knoweb.m5inventory.internal.consumers.CountBundleConsumer",
                "lk.coopfed.knoweb.m5inventory.internal.consumers.WriteOffBundleConsumer",
                "lk.coopfed.knoweb.m5inventory.internal.consumers.RepackBundleConsumer",
                "lk.coopfed.knoweb.m5inventory.internal.consumers.TransferBundleConsumer")) {
            try {
                for (Method method : Class.forName(type).getDeclaredMethods()) {
                    EventConsumer annotation = method.getAnnotation(EventConsumer.class);
                    if (annotation != null) {
                        queues.computeIfAbsent(annotation.consumer(), ignored -> new TreeSet<>())
                                .addAll(List.of(annotation.types()));
                    }
                }
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(e);
            }
        }
        return queues;
    }

    private BigDecimal onHand(UUID locationId, UUID sku) {
        return inventory.balances(locationId, sku, true, own(MPCS)).stream()
                .map(LotBalance::qtyOnHand)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Map<String, Object> buildCountBundle(
            UUID documentId, UUID taskId, long seq, List<Map<String, Object>> lines) {
        Map<String, Object> doc = baseDocument(documentId, "CNT", seq, "0.00");
        Map<String, Object> countMeta = new LinkedHashMap<>();
        countMeta.put("task_id", taskId.toString());
        countMeta.put("snapshot_version", 1);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("document", doc);
        payload.put("lines", lines);
        payload.put("count", countMeta);
        payload.put(
                "state_history",
                List.of(Map.of(
                        "from_status",
                        "DRAFT",
                        "to_status",
                        "RECORDED",
                        "occurred_at",
                        Instant.now().toString(),
                        "actor_user_id",
                        UUID.randomUUID().toString())));
        return payload;
    }

    private Map<String, Object> buildWriteOffBundle(
            UUID documentId, long seq, String lossCategory, List<Map<String, Object>> lines) {
        Map<String, Object> doc = baseDocument(documentId, "WOF", seq, "100.00");
        Map<String, Object> writeoffMeta = new LinkedHashMap<>();
        writeoffMeta.put("category", lossCategory);
        writeoffMeta.put("reason", "Damaged goods in shop");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("document", doc);
        payload.put("lines", lines);
        payload.put("writeoff", writeoffMeta);
        payload.put(
                "state_history",
                List.of(Map.of(
                        "from_status",
                        "DRAFT",
                        "to_status",
                        "REQUESTED",
                        "occurred_at",
                        Instant.now().toString(),
                        "actor_user_id",
                        UUID.randomUUID().toString())));
        return payload;
    }

    private Map<String, Object> buildRepackBundle(
            UUID documentId,
            long seq,
            UUID recipe,
            String inputQty,
            String expectedOutputQty,
            String lossQty,
            List<UUID> inputLots,
            List<Map<String, Object>> lines) {
        Map<String, Object> doc = baseDocument(documentId, "RPK", seq, "1000.00");
        Map<String, Object> repackMeta = new LinkedHashMap<>();
        repackMeta.put("recipe_id", recipe.toString());
        repackMeta.put("input_lot_ids", inputLots.stream().map(UUID::toString).toList());
        repackMeta.put("actual_output_qty", expectedOutputQty);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("document", doc);
        payload.put("lines", lines);
        payload.put("repack", repackMeta);
        payload.put(
                "state_history",
                List.of(Map.of(
                        "from_status",
                        "DRAFT",
                        "to_status",
                        "EXECUTED",
                        "occurred_at",
                        Instant.now().toString(),
                        "actor_user_id",
                        UUID.randomUUID().toString())));
        return payload;
    }

    private Map<String, Object> buildTransferBundle(
            UUID documentId, long seq, UUID destLocationId, List<Map<String, Object>> lines) {
        Map<String, Object> doc = baseDocument(documentId, "XFR", seq, "250.00");
        Map<String, Object> transferMeta = new LinkedHashMap<>();
        transferMeta.put("destination_location_id", destLocationId.toString());
        transferMeta.put("vehicle_no", "WP-CAB-1234");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("document", doc);
        payload.put("lines", lines);
        payload.put("transfer", transferMeta);
        payload.put(
                "state_history",
                List.of(Map.of(
                        "from_status",
                        "DRAFT",
                        "to_status",
                        "ISSUED",
                        "occurred_at",
                        Instant.now().toString(),
                        "actor_user_id",
                        UUID.randomUUID().toString())));
        return payload;
    }

    private Map<String, Object> baseDocument(UUID documentId, String docType, long seq, String gross) {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("document_id", documentId.toString());
        doc.put("doc_type_code", docType);
        doc.put("series_id", SERIES.toString());
        doc.put("doc_number", seq);
        doc.put("doc_number_display", "SHOP01-" + docType + "-" + seq);
        doc.put("owner_entity_id", MPCS.toString());
        doc.put("location_id", SHOP.toString());
        doc.put("till_position_id", POSITION.toString());
        doc.put("device_id", DEVICE.toString());
        doc.put("issued_at", Instant.now().toString());
        doc.put("business_date", LocalDate.now().toString());
        doc.put("operator_user_id", UUID.randomUUID().toString());
        doc.put("currency", "LKR");
        doc.put("net_amount", gross);
        doc.put("tax_amount", "0.00");
        doc.put("gross_amount", gross);
        doc.put("origin", "OFFLINE");
        doc.put("device_seq", seq);
        return doc;
    }

    private Map<String, Object> countLine(
            int lineNo, UUID sku, UUID batch, String countedQty, String expectedQty, String condition) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("line_no", lineNo);
        line.put("line_id", Ids.next().toString());
        line.put("sku_id", sku.toString());
        if (batch != null) {
            line.put("batch_id", batch.toString());
        }
        line.put("uom_code", "EA");
        line.put("counted_qty", countedQty);
        line.put("qty", countedQty);
        line.put("expected_qty", expectedQty);
        line.put("condition", condition);
        line.put("unit_price", "0.00");
        line.put("tax_amount", "0.00");
        line.put("line_total", "0.00");
        return line;
    }

    private Map<String, Object> docLine(
            int lineNo, UUID sku, UUID batch, String qty, String unitPrice, String lineTotal, String condition) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("line_no", lineNo);
        line.put("line_id", Ids.next().toString());
        line.put("sku_id", sku.toString());
        if (batch != null) {
            line.put("batch_id", batch.toString());
        }
        line.put("uom_code", "EA");
        line.put("qty", qty);
        line.put("unit_price", unitPrice);
        line.put("tax_amount", "0.00");
        line.put("line_total", lineTotal);
        line.put("unit_cost_at_issue", unitPrice);
        line.put("condition", condition);
        return line;
    }

    private static void forget(JdbcTemplate db) {
        db.execute(
                "truncate table inventory.pick_override, inventory.stock_movement, inventory.stock_lot, inventory.transfer_line,"
                        + " inventory.transfer, inventory.write_off_line, inventory.write_off,"
                        + " inventory.count_line, inventory.count_task, inventory.repack,"
                        + " inventory.repack_recipe cascade");
        db.update("delete from kernel.event_outbox where owner_entity_id = ?", MPCS);
        for (String table : List.of(
                "kernel.sync_event",
                "kernel.sync_quarantine",
                "kernel.device_heartbeat",
                "kernel.device_sync_cursor",
                "kernel.change_log",
                "kernel.location_snapshot_version",
                "kernel.audit_event")) {
            db.update("delete from " + table + " where owner_entity_id = ?", MPCS);
        }
        db.update("delete from catalogue.location_assortment where owner_entity_id = ?", MPCS);
        db.update("delete from catalogue.sku_barcode where owner_entity_id = ?", MPCS);
        db.update("delete from party.device where owner_entity_id = ?", MPCS);
        db.update("delete from party.till_position where owner_entity_id = ?", MPCS);
        db.update("delete from kernel.location_business_date where location_id in (?, ?)", SHOP, OTHER_LOCATION);
        db.update("delete from party.location where owner_entity_id = ?", MPCS);
    }
}
