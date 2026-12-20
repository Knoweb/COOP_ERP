package lk.coopfed.knoweb.m7customers;

import static lk.coopfed.knoweb.m7customers.CustomersFixture.OTHER;
import static lk.coopfed.knoweb.m7customers.CustomersFixture.SHOP;
import static lk.coopfed.knoweb.m7customers.CustomersFixture.SOCIETY;
import static lk.coopfed.knoweb.m7customers.CustomersFixture.office;
import static lk.coopfed.knoweb.m7customers.CustomersFixture.other;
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
import lk.coopfed.knoweb.kernel.api.AuditFacade;
import lk.coopfed.knoweb.kernel.api.EventConsumer;
import lk.coopfed.knoweb.kernel.api.Handles;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.kernel.internal.event.DeadLetter;
import lk.coopfed.knoweb.kernel.internal.event.EventConsumerDispatcher;
import lk.coopfed.knoweb.kernel.internal.event.EventConsumerDispatcher.DeliveryResult;
import lk.coopfed.knoweb.kernel.internal.event.EventConsumerRegistry;
import lk.coopfed.knoweb.kernel.internal.event.InboxGuard;
import lk.coopfed.knoweb.kernel.internal.event.OutboxMessage;
import lk.coopfed.knoweb.kernel.internal.sync.SyncTestKeys;
import lk.coopfed.knoweb.m5inventory.InventoryFixture;
import lk.coopfed.knoweb.m5inventory.api.LotCondition;
import lk.coopfed.knoweb.m5inventory.api.Movement;
import lk.coopfed.knoweb.m5inventory.api.MovementType;
import lk.coopfed.knoweb.m5inventory.api.PostMovements;
import lk.coopfed.knoweb.m5inventory.api.StockLedger;
import lk.coopfed.knoweb.m6pos.api.ReceiptRecorded;
import lk.coopfed.knoweb.m7customers.api.AccountCharged;
import lk.coopfed.knoweb.m7customers.api.AmendAccountLimits;
import lk.coopfed.knoweb.m7customers.api.CustomerPaymentRecorded;
import lk.coopfed.knoweb.m7customers.api.OpenAccount;
import lk.coopfed.knoweb.m7customers.api.PostAccountTender;
import lk.coopfed.knoweb.m7customers.api.RegisterCustomer;
import lk.coopfed.knoweb.m7customers.query.AccountQueries;
import lk.coopfed.knoweb.testsupport.OuterCommand;
import lk.coopfed.knoweb.testsupport.PostgresIntegrationTest;
import lk.coopfed.knoweb.testsupport.TillSimulator;
import lk.coopfed.knoweb.testsupport.TillSimulator.Sale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * TILL-SELL-08 sync wire-compatibility test: verifies that Central's {@code customer} snapshot
 * rows deserialize to what the KMP till expects, and that KMP-shaped {@code receipt.issued.v1}
 * (split CASH + ACCOUNT tender) and {@code customer_payment.issued.v1} (CPR) events upload cleanly
 * through {@code /v1/sync/devices/{id}/batches} with zero quarantine and drive M6, M5, and M7
 * consumers idempotently.
 */
class TillAccountAndRepaymentCompatibilityIntegrationTest extends PostgresIntegrationTest {

    private static final UUID POSITION = UUID.fromString("0190f800-0000-7000-8000-000000000201");
    private static final UUID DEVICE = UUID.fromString("0190f800-0000-7000-8000-000000000301");
    private static final UUID RCT_SERIES = UUID.fromString("0190f800-0000-7000-8000-000000000401");
    private static final UUID CPR_SERIES = UUID.fromString("0190f800-0000-7000-8000-000000000402");

    @Autowired
    TestRestTemplate http;

    @Autowired
    ApplicationContext context;

    @Autowired
    ObjectMapper json;

    @Autowired
    EventConsumerRegistry registry;

    @Autowired
    InboxGuard inbox;

    @Autowired
    AuditFacade audit;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Autowired
    Handles<RegisterCustomer, UUID> register;

    @Autowired
    Handles<OpenAccount, UUID> open;

    @Autowired
    Handles<AmendAccountLimits, UUID> amendLimits;

    @Autowired
    Handles<PostAccountTender, UUID> tender;

    @Autowired
    AccountQueries accounts;

    @Autowired
    StockLedger ledger;

    @Autowired
    OuterCommand outer;

    private InventoryFixture inventoryFixture;

    @BeforeEach
    void arrange() {
        JdbcTemplate db = superuserJdbc();
        cleanShopAndCustomers(db);
        CustomersFixture.arrange(db);
        inventoryFixture = new InventoryFixture(db);
        inventoryFixture.clean();
        db.update(
                "insert into party.till_position (till_position_id, location_id, position_no, owner_entity_id) values (?, ?, 1, ?)",
                POSITION,
                SHOP,
                SOCIETY);
        db.update(
                """
                insert into party.device (device_id, hardware_serial, device_kind, owner_entity_id,
                                          current_till_position_id, status, enrolled_at, location_id)
                values (?, 'SN-TILL-SELL-08', 'POS_TERMINAL', ?, ?, 'ACTIVE', now(), ?)
                """,
                DEVICE,
                SOCIETY,
                POSITION,
                SHOP);
        db.update("insert into kernel.device_sync_cursor (device_id, owner_entity_id) values (?, ?)", DEVICE, SOCIETY);
        db.update(
                """
                insert into kernel.numbering_series (series_id, doc_type_code, series_scope, owner_entity_id,
                                                     location_id, till_position_id, prefix, holder_device_id)
                values (?, 'RCT', 'TILL_POSITION', ?, ?, ?, 'M7S-S1-T1', ?),
                       (?, 'CPR', 'TILL_POSITION', ?, ?, ?, 'M7S-S1-T1-CPR', ?)
                """,
                RCT_SERIES,
                SOCIETY,
                SHOP,
                POSITION,
                DEVICE,
                CPR_SERIES,
                SOCIETY,
                SHOP,
                POSITION,
                DEVICE);
        seedItem(db, "RICE5", "4790001000011", "10");
        kernel.reset();
    }

    @AfterEach
    void clean() {
        cleanShopAndCustomers(superuserJdbc());
        if (inventoryFixture != null) {
            inventoryFixture.clean();
        }
        CustomersFixture.clean(superuserJdbc());
    }

    @Test
    void centralSnapshotAndKmpShapedAccountSaleAndCprRepaymentSyncEndToEnd() throws Exception {
        UUID customerId = register.handle(
                new RegisterCustomer(
                        "Sita Kumari",
                        "සීතා කුමාරි",
                        "சீதா குமாரி",
                        "si",
                        "0700000801",
                        List.of("CREDIT_ACCOUNT"),
                        "PAPER",
                        null,
                        null,
                        false),
                office());
        UUID accountId = open.handle(
                new OpenAccount(customerId, new BigDecimal("15000.00"), 30, new BigDecimal("5000.00"), "190000000801"),
                office());
        amendLimits.handle(new AmendAccountLimits(accountId, null, true, null, "Enforce hard block"), office());
        tender.handle(
                new PostAccountTender(
                        PostAccountTender.CHARGE,
                        accountId,
                        new BigDecimal("1000.00"),
                        UUID.randomUUID(),
                        "M7S-S1-T1-0",
                        1,
                        SHOP,
                        LocalDate.of(2026, 9, 25),
                        CustomersFixture.OFFICE_USER,
                        false),
                office());
        kernel.reset();

        TillSimulator till = new TillSimulator(http, json, DEVICE, SHOP, SyncTestKeys.signingKey(context))
                .sellsAs(SOCIETY, POSITION, RCT_SERIES, "M7S-S1-T1");
        till.refreshSnapshot();

        // 1. Verify Central's "customer" snapshot row matches KMP Catalogue fields without leaking PII.
        Map<String, Object> snapRow = till.table("customer").get(customerId);
        assertThat(snapRow).isNotNull();
        assertThat(snapRow.get("account_id")).isEqualTo(accountId.toString());
        assertThat(snapRow.get("display_name")).isEqualTo("Sita Kumari");
        assertThat(snapRow.get("display_name_si")).isEqualTo("සීතා කුමාරි");
        assertThat(snapRow.get("display_name_ta")).isEqualTo("சீதா குமாரி");
        assertThat(snapRow.get("phone")).isEqualTo("+94700000801");
        assertThat(snapRow.get("credit_limit")).isEqualTo("15000.00");
        assertThat(snapRow.get("balance")).isEqualTo("1000.00");
        assertThat(snapRow.get("offline_cap")).isEqualTo("5000.00");
        assertThat(snapRow.get("hard_block")).isEqualTo(true);
        assertThat(snapRow.get("status")).isEqualTo("OPEN");
        assertThat(snapRow).doesNotContainKeys("nic", "nic_hash", "nic_last4");

        // 2. Upload session open, split CASH (250) + ACCOUNT (1000) receipt, CPR repayment (400), session close.
        till.openSession(new BigDecimal("2000.00"));
        till.sell(
                List.of(new Sale("4790001000011", BigDecimal.ONE, new BigDecimal("1250.00"))),
                payload -> payload.put(
                        "tenders",
                        List.of(
                                Map.of(
                                        "seq", 1,
                                        "kind", "CASH",
                                        "amount", "250.00",
                                        "tendered", "500.00",
                                        "change_given", "250.00"),
                                Map.of(
                                        "seq",
                                        2,
                                        "kind",
                                        "ACCOUNT",
                                        "amount",
                                        "1000.00",
                                        "customer_account_id",
                                        accountId.toString(),
                                        "offline",
                                        true))));

        UUID cprDocumentId = UUID.randomUUID();
        Map<String, Object> cprDoc = new LinkedHashMap<>();
        cprDoc.put("document_id", cprDocumentId.toString());
        cprDoc.put("doc_type_code", "CPR");
        cprDoc.put("series_id", CPR_SERIES.toString());
        cprDoc.put("doc_number", 1L);
        cprDoc.put("doc_number_display", "M7S-S1-T1-CPR-1");
        cprDoc.put("location_id", SHOP.toString());
        cprDoc.put("till_position_id", POSITION.toString());
        cprDoc.put("device_id", DEVICE.toString());
        cprDoc.put("business_date", till.businessDate().toString());
        cprDoc.put("operator_user_id", CustomersFixture.OFFICE_USER.toString());

        Map<String, Object> cprPayment = new LinkedHashMap<>();
        cprPayment.put("customer_account_id", accountId.toString());
        cprPayment.put("method", "CASH");
        cprPayment.put("amount", "400.00");
        cprPayment.put("reference", "KHATA-CASH-1");
        cprPayment.put("allocation_mode", "OLDEST_FIRST");

        Map<String, Object> cprPayload = new LinkedHashMap<>();
        cprPayload.put("document", cprDoc);
        cprPayload.put("payment", cprPayment);
        till.record("customer_payment.issued.v1", cprPayload);

        // Close session: 2000 float + 250 cash sale + 400 cash CPR = 2650.00
        till.closeSession(new BigDecimal("2650.00"));

        till.drain(50, Instant.now().plusSeconds(30));
        assertThat(till.pending()).isZero();
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from kernel.sync_quarantine where device_id = ?",
                                Integer.class,
                                DEVICE))
                .isZero();

        // 3. Deliver uploaded events to M5, M6, and M7 consumers and verify final ledger & isolation state.
        deliverTillsEvents();

        assertThat(kernel.committedEvents())
                .filteredOn(ReceiptRecorded.class::isInstance)
                .hasSize(1);
        assertThat(kernel.committedEvents())
                .filteredOn(AccountCharged.class::isInstance)
                .singleElement()
                .satisfies(e -> assertThat(((AccountCharged) e).amount()).isEqualByComparingTo("1000.00"));
        assertThat(kernel.committedEvents())
                .filteredOn(CustomerPaymentRecorded.class::isInstance)
                .singleElement()
                .satisfies(e -> {
                    CustomerPaymentRecorded recorded = (CustomerPaymentRecorded) e;
                    assertThat(recorded.amount()).isEqualByComparingTo("400.00");
                    assertThat(recorded.allocated()).isEqualByComparingTo("400.00");
                    assertThat(recorded.unallocated()).isEqualByComparingTo("0.00");
                });

        // Balance: 1000.00 opening + 1000.00 ACCOUNT sale - 400.00 CPR repayment = 1600.00
        assertThat(accounts.account(accountId, office()).orElseThrow().balance())
                .isEqualByComparingTo("1600.00");
        assertThat(accounts.account(accountId, other())).isEmpty();
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from customers.doc_customer_payment where document_id = ?",
                                Integer.class,
                                cprDocumentId))
                .isEqualTo(1);

        // 4. Redelivery of all outbox events is strictly idempotent.
        deliverTillsEvents();
        assertThat(accounts.account(accountId, office()).orElseThrow().balance())
                .isEqualByComparingTo("1600.00");
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from customers.account_posting where account_id = ?",
                                Integer.class,
                                accountId))
                .isEqualTo(3);
    }

    @Test
    void softLimitBreachAtTillSyncsAndTriggersReviewAuditAndLimitBreachedFlag() throws Exception {
        UUID customerId = register.handle(
                new RegisterCustomer(
                        "Kamala Wijeratne",
                        "කමලා විජේරත්න",
                        null,
                        "si",
                        "0700000802",
                        List.of("CREDIT_ACCOUNT"),
                        "PAPER",
                        null,
                        null,
                        false),
                office());
        UUID accountId = open.handle(
                new OpenAccount(customerId, new BigDecimal("5000.00"), 30, new BigDecimal("3000.00"), "190000000802"),
                office());
        tender.handle(
                new PostAccountTender(
                        PostAccountTender.CHARGE,
                        accountId,
                        new BigDecimal("4800.00"),
                        UUID.randomUUID(),
                        "M7S-S1-T1-0",
                        1,
                        SHOP,
                        LocalDate.of(2026, 9, 25),
                        CustomersFixture.OFFICE_USER,
                        false),
                office());
        kernel.reset();

        TillSimulator till = new TillSimulator(http, json, DEVICE, SHOP, SyncTestKeys.signingKey(context))
                .sellsAs(SOCIETY, POSITION, RCT_SERIES, "M7S-S1-T1");
        till.refreshSnapshot();
        till.openSession(new BigDecimal("2000.00"));
        UUID receiptId = till.sell(
                List.of(new Sale("4790001000011", BigDecimal.ONE, new BigDecimal("1000.00"))),
                payload -> payload.put(
                        "tenders",
                        List.of(Map.of(
                                "seq",
                                1,
                                "kind",
                                "ACCOUNT",
                                "amount",
                                "1000.00",
                                "customer_account_id",
                                accountId.toString(),
                                "offline",
                                true))));
        till.closeSession(new BigDecimal("2000.00"));

        till.drain(50, Instant.now().plusSeconds(30));
        assertThat(till.pending()).isZero();
        deliverTillsEvents();

        // Balance 4800 + 1000 = 5800 (> limit 5000, soft limit): applied, flagged, and REVIEW audited
        assertThat(accounts.account(accountId, office()).orElseThrow().balance())
                .isEqualByComparingTo("5800.00");
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select limit_breached from customers.account_posting where account_id = ? and document_id = ?",
                                Boolean.class,
                                accountId,
                                receiptId))
                .isTrue();
        assertThat(kernel.committedAudit())
                .filteredOn(a -> a.eventType().equals("ACCOUNT_LIMIT_BREACH"))
                .singleElement()
                .satisfies(a -> {
                    assertThat(a.subject().id()).isEqualTo(accountId);
                    assertThat(String.valueOf(a.after())).contains("5800.00", "5000.00");
                });
        assertThat(kernel.committedEvents())
                .filteredOn(AccountCharged.class::isInstance)
                .singleElement()
                .satisfies(e -> {
                    AccountCharged charged = (AccountCharged) e;
                    assertThat(charged.limitBreached()).isTrue();
                    assertThat(charged.offline()).isTrue();
                });

        // Duplicate delivery of the breach receipt must not post twice
        deliverTillsEvents();
        assertThat(accounts.account(accountId, office()).orElseThrow().balance())
                .isEqualByComparingTo("5800.00");
    }

    private void deliverTillsEvents() {
        List<OutboxMessage> messages = superuserJdbc()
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
                        DEVICE.toString());
        assertThat(messages).isNotEmpty();

        EventConsumerDispatcher dispatcher = new EventConsumerDispatcher(
                registry, inbox, new DeadLetter(message -> {}), audit, json, jdbc, transactionManager);
        Map<String, Set<String>> queues = consumerQueues();
        for (OutboxMessage message : messages) {
            for (Map.Entry<String, Set<String>> queue : queues.entrySet()) {
                if (queue.getValue().contains(message.eventType())) {
                    assertThat(dispatcher.deliver(queue.getKey(), message, 1))
                            .as(queue.getKey() + " applies " + message.eventType())
                            .isIn(DeliveryResult.APPLIED, DeliveryResult.DUPLICATE);
                }
            }
        }
    }

    private static Map<String, Set<String>> consumerQueues() {
        Map<String, Set<String>> queues = new TreeMap<>();
        for (String type : List.of(
                "lk.coopfed.knoweb.m6pos.internal.ingest.PosIngestConsumer",
                "lk.coopfed.knoweb.m5inventory.internal.consumers.SaleConsumer",
                "lk.coopfed.knoweb.m7customers.internal.consumers.ReceiptTenderConsumer",
                "lk.coopfed.knoweb.m7customers.internal.payment.TillPaymentConsumer")) {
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

    private void seedItem(JdbcTemplate db, String code, String barcode, String qty) {
        UUID sku = inventoryFixture.sku(SOCIETY, code);
        UUID batch = inventoryFixture.batch(sku, SOCIETY, code, LocalDate.of(2027, 6, 30));
        db.update(
                "insert into catalogue.sku_barcode (barcode, symbology, sku_id, uom_code, owner_entity_id)"
                        + " values (?, 'EAN13', ?, 'EA', ?)",
                barcode,
                sku,
                SOCIETY);
        db.update(
                """
                insert into catalogue.location_assortment (location_id, sku_id, reasons, sell_through, since, owner_entity_id)
                values (?, ?, ARRAY['LOCAL']::text[], false, now(), ?)
                on conflict (location_id, sku_id) do nothing
                """,
                SHOP,
                sku,
                SOCIETY);
        outer.run(
                ScopeContext.dev(null, SOCIETY, null),
                () -> ledger.post(
                        new PostMovements(
                                Ids.next(),
                                null,
                                null,
                                List.of(new Movement(
                                        SHOP,
                                        batch,
                                        LotCondition.GOOD,
                                        MovementType.RECEIPT,
                                        new BigDecimal(qty),
                                        new BigDecimal("100"),
                                        null))),
                        ScopeContext.dev(null, SOCIETY, null)));
    }

    private static void cleanShopAndCustomers(JdbcTemplate db) {
        db.execute(
                "truncate table pos.cash_movement, pos.receipt_tender, pos.receipt_line, pos.receipt, pos.till_session_close,"
                        + " pos.till_session");
        CustomersFixture.cleanAllCustomers(db);
        db.update("delete from kernel.event_outbox where owner_entity_id in (?, ?)", SOCIETY, OTHER);
        for (String table : List.of(
                "kernel.sync_event",
                "kernel.sync_quarantine",
                "kernel.device_heartbeat",
                "kernel.device_sync_cursor",
                "kernel.change_log",
                "kernel.location_snapshot_version",
                "kernel.numbering_series")) {
            db.update("delete from " + table + " where owner_entity_id in (?, ?)", SOCIETY, OTHER);
        }
        db.update("delete from catalogue.location_assortment where owner_entity_id in (?, ?)", SOCIETY, OTHER);
        db.update("delete from catalogue.sku_barcode where owner_entity_id in (?, ?)", SOCIETY, OTHER);
        db.update("delete from party.device where owner_entity_id in (?, ?)", SOCIETY, OTHER);
        db.update("delete from party.till_position where owner_entity_id in (?, ?)", SOCIETY, OTHER);
    }
}
