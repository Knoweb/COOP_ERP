package lk.coopfed.knoweb;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lk.coopfed.knoweb.testsupport.PostgresIntegrationTest;
import lk.coopfed.knoweb.testsupport.ScaffoldProof;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * The demo server's situation (wave 2 fix plan, "a Flyway test start on a database at the previous
 * migration"): a database whose every stream stands at the number before this pull request's
 * migrations (kernel {@code V0086} since PR 17, m1security {@code V0020} since M1M2M3M5-26,
 * m1party {@code V0014} (V0016 since M1M2M3M5-26, V0017 since wave 4 TD-03), m2catalogue
 * {@code V0008} (since CAT-01), m3pricing {@code V0005}, m5inventory {@code V0008} since INV-01, m7customers {@code V0002} since PR 09,
 * m8reporting {@code V0006} since PR 08) migrates to the new numbers
 * with Flyway strict (out of order false, as application.yml's default), in the order {@code
 * FlywayConfig} runs the streams. The streams depend on each other at run time only (a policy
 * naming a kernel function, M2's trigger calling an M5 function), so each later number must apply
 * on a database where the other streams are at their previous numbers too.
 */
class ModuleMigrationsFromThePreviousNumberIntegrationTest extends PostgresIntegrationTest {

    private static final String DATABASE = "zz_modules_from_previous";

    /** FlywayConfig's streams, in its order: location, schema, and the version before this change. */
    private static final Map<String, String> PREVIOUS = previous();

    private static Map<String, String> previous() {
        Map<String, String> streams = new LinkedHashMap<>();
        // Wave 2, PR 17: kernel V0087 (change_log_append tests the class) from V0086.
        // Wave 4 (K4-01, K4-03): kernel V0092 (floor_alerted, config_value own_write) from V0091.
        // Wave 4, M3R-09: kernel V0093 (the audit review reader role) from V0091 (#339 takes V0092).
        // Wave 4, TILL-PLAT-07: kernel V0094 (release registry and central update) from V0093.
        // TILL-DATA-11: kernel V0095 (device sequence gaps) from V0094.
        streams.put("kernel", "94");
        streams.put("hello", null);
        // CAT-14: m1party V0018 (party.resolve_counterparty_entity) from V0014 as well.
        streams.put("m1party", "14");
        // Wave 2, PR 17 (m1security V0020, user_has_any_assignment tests the class): from V0019,
        // where the demo server stands after PR 11.
        // Wave 3, M1M2M3M5-26 (m1security V0021, security.role_holder_shops): from V0020.
        streams.put("m1security", "20");
        // CAT-06: m2catalogue V0011 (location_assortment) from V0010.
        streams.put("m2catalogue", "11");
        // PRC-11: m3pricing V0011 (superseded line closure) from V0010.
        streams.put("m3pricing", "10");
        // Wave 2, PR 07: m4trading V0010 (extension rows until issue) on a database at V0009.
        streams.put("m4trading", "9");
        // INV-07, INV-09 and INV-05: m5inventory V0012-V0016 (receipt, shortfall, cancellation,
        // Federation opening-balance countersign and insert-only pick overrides) from V0011.
        streams.put("m5inventory", "11");
        streams.put("m6pos", null);
        streams.put("m7customers", "2");
        // Wave 2, PR 08: m8reporting V0007 (projections by location, event and line) from V0006.
        streams.put("m8reporting", "6");
        // Wave 2, PR 14: m9integration V0006 (the stored file, the owner in the posting key, the
        // contact door) on a database at V0005. In the scaffold proof the stream is the copy's
        // (V0001 up from hello), which has no V0005: it is migrated whole, and M9's own checks
        // below are left out.
        streams.put("m9integration", ScaffoldProof.active() ? null : "5");
        return streams;
    }

    private static final Map<String, String> SCHEMA = Map.ofEntries(
            Map.entry("kernel", "kernel"),
            Map.entry("hello", "hello"),
            Map.entry("m1party", "party"),
            Map.entry("m1security", "security"),
            Map.entry("m2catalogue", "catalogue"),
            Map.entry("m3pricing", "pricing"),
            Map.entry("m4trading", "trading"),
            Map.entry("m5inventory", "inventory"),
            Map.entry("m6pos", "pos"),
            Map.entry("m7customers", "customers"),
            Map.entry("m8reporting", "reporting"),
            Map.entry("m9integration", "integration"));

    @AfterEach
    void dropTheDatabase() {
        superuserJdbc().execute("drop database if exists " + DATABASE + " with (force)");
    }

    @Test
    void everyStreamAtItsPreviousNumberMigratesToTheNewOneStrictly() {
        superuserJdbc().execute("drop database if exists " + DATABASE + " with (force)");
        superuserJdbc().execute("create database " + DATABASE + " owner coop_migrator");
        String url = POSTGRES.getJdbcUrl().replace("/coop_erp", "/" + DATABASE);

        for (Map.Entry<String, String> stream : PREVIOUS.entrySet()) {
            FluentConfiguration configuration = flyway(url, stream.getKey());
            if (stream.getValue() != null) {
                configuration.target(MigrationVersion.fromVersion(stream.getValue()));
            }
            Flyway before = configuration.load();
            before.migrate();
            if (stream.getValue() != null) {
                assertThat(before.info().current().getVersion())
                        .as(stream.getKey() + " at its previous number")
                        .isEqualByComparingTo(MigrationVersion.fromVersion(stream.getValue()));
            }
        }

        // The demo server's database, with a quarantined ceiling of the Federation's and a lot, so
        // the altered policies and functions apply over rows.
        JdbcTemplate admin =
                new JdbcTemplate(new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()));
        admin.update(
                "insert into kernel.system_identity (singleton, entity_id) values (true, ?::uuid)", TEST_FEDERATION_ID);
        String legacyTransfer = "0190e8ab-0000-7000-8000-000000000001";
        String legacySource = "0190e8ab-0000-7000-8000-000000000002";
        String legacyDestination = "0190e8ab-0000-7000-8000-000000000003";
        String legacyIssuer = "0190e8ab-0000-7000-8000-000000000004";
        String legacyLine = "0190e8ab-0000-7000-8000-000000000005";
        admin.update(
                """
                insert into inventory.transfer
                    (transfer_id, owner_entity_id, location_id, to_location_id, issued_by, issued_at)
                values (?::uuid, ?::uuid, ?::uuid, ?::uuid, ?::uuid, '2026-10-20T04:30:00Z')
                """,
                legacyTransfer,
                TEST_FEDERATION_ID,
                legacySource,
                legacyDestination,
                legacyIssuer);
        admin.update(
                """
                insert into inventory.transfer_line
                    (line_id, transfer_id, owner_entity_id, location_id, to_location_id,
                     line_no, batch_id, sku_id, qty, unit_cost)
                values (?::uuid, ?::uuid, ?::uuid, ?::uuid, ?::uuid,
                        1, gen_random_uuid(), gen_random_uuid(), 7.000, 125.5000)
                """,
                legacyLine,
                legacyTransfer,
                TEST_FEDERATION_ID,
                legacySource,
                legacyDestination);
        admin.update(
                """
                insert into inventory.transfer_dispatch
                    (transfer_id, owner_entity_id, location_id, to_location_id, dispatched_by, dispatched_at)
                values (?::uuid, ?::uuid, ?::uuid, ?::uuid, ?::uuid, '2026-10-20T04:30:00Z')
                """,
                legacyTransfer,
                TEST_FEDERATION_ID,
                legacySource,
                legacyDestination,
                legacyIssuer);
        admin.update(
                """
                insert into inventory.transfer_receipt
                    (transfer_id, owner_entity_id, location_id, from_location_id, received_by, received_at)
                values (?::uuid, ?::uuid, ?::uuid, ?::uuid, ?::uuid, '2026-10-20T05:30:00Z')
                """,
                legacyTransfer,
                TEST_FEDERATION_ID,
                legacyDestination,
                legacySource,
                legacyIssuer);
        // An M9 posting and an export over it, as the demo server holds them before V0006.
        if (!ScaffoldProof.active()) {
            insertTheDemoServersPostingAndExport(admin);
        }

        // Two lines of a till receipt projected before V0007: keyed by line_id, no number.
        String receipt = "0190e8aa-0000-7000-8000-000000000001";
        for (String line : List.of("0190e8aa-0000-7000-8000-0000000000a2", "0190e8aa-0000-7000-8000-0000000000a1")) {
            admin.update(
                    """
                    insert into reporting.shop_sale_line_fact
                           (line_id, receipt_id, owner_entity_id, location_id, business_date, sku_id, qty, line_total)
                    values (?::uuid, ?::uuid, ?::uuid, gen_random_uuid(), date '2026-09-26', gen_random_uuid(), 1, 10.00)
                    """,
                    line,
                    receipt,
                    TEST_FEDERATION_ID);
        }

        Map<String, Integer> after = new LinkedHashMap<>();
        for (String stream : PREVIOUS.keySet()) {
            Flyway latest = flyway(url, stream).load();
            latest.migrate();
            after.put(
                    stream,
                    Integer.parseInt(latest.info().current().getVersion().getVersion()));
        }

        assertThat(after)
                .containsEntry("kernel", 95)
                .containsEntry("m1party", 18)
                .containsEntry("m1security", 21)
                .containsEntry("m2catalogue", 14)
                .containsEntry("m3pricing", 11)
                .containsEntry("m5inventory", 22)
                // Wave 3 (M7M8M9-04): m7customers V0005 replaces the re-key functions in place.
                // PGL-M3-01: m7customers V0006 adds regional registration & centralized loyalty.
                // PGL-M3-03: m7customers V0007 adds loyalty rewards & insurance.
                // W5-09: m7customers V0008 restricts insurance claim RLS to OWN society.
                .containsEntry("m7customers", 8)
                .containsEntry("m8reporting", 11);

        // What the new numbers leave in place, read from the catalogue.
        List<String> functions = admin.queryForList(
                """
                select n.nspname || '.' || p.proname
                  from pg_proc p join pg_namespace n on n.oid = p.pronamespace
                 where n.nspname || '.' || p.proname in ('kernel.document_open_for_write',
                       'party.caller_trades_with', 'inventory.caller_holds_lot_of')
                 order by 1
                """,
                String.class);
        assertThat(functions)
                .containsExactly(
                        "inventory.caller_holds_lot_of", "kernel.document_open_for_write", "party.caller_trades_with");
        // Wave 2, PR 17: the last two definer functions test the class, and keep their grant.
        for (String function : List.of(
                "kernel.change_log_append(uuid, uuid, text[], uuid[], text[], date, boolean)",
                "security.user_has_any_assignment(uuid)",
                // Wave 3, M1M2M3M5-26: the holders of a role, for its manager only.
                "security.role_holder_shops(uuid)")) {
            assertThat(admin.queryForObject(
                            "select position('kernel.scope_class()' in prosrc) > 0"
                                    + " and has_function_privilege('coop_app', oid, 'EXECUTE')"
                                    + " from pg_proc where oid = ?::regprocedure",
                            Boolean.class,
                            function))
                    .as(function + " tests the class and stays executable by the application")
                    .isTrue();
        }
        assertThat(admin.queryForObject(
                        "select has_function_privilege('coop_app', 'inventory.entity_holds_lot_of(uuid, uuid)', 'EXECUTE')",
                        Boolean.class))
                .as("the two-argument lot question is the migrator's alone")
                .isFalse();
        assertThat(admin.queryForObject(
                        "select with_check from pg_policies where schemaname = 'pricing'"
                                + " and tablename = 'control_price' and policyname = 'own_write'",
                        String.class))
                .contains("kernel.system_entity()");

        // Wave 2, PR 14: m9integration V0006 over a database at V0005, with a posting and an export
        // of the demo's in place: the key changes under rows, and the export has no file row. Not
        // in the scaffold proof, where the stream is the copy's.
        if (!ScaffoldProof.active()) {
            assertWhatM9sV0006LeavesInPlace(admin, after);
        }

        // Wave 2, PR 07: m4trading V0010 over a database at V0009.
        // Wave 3, M4-09: m4trading V0013 (the invoice line view of a PARTY session joins doc_invoice).
        // PRC-10: m4trading V0014 (order adjustments).
        // CAT-12: m4trading V0015 (inter-entity receivable opening balances).
        // ORD-10: m4trading V0016 (discrepancy photos).
        // M4-12: m4trading V0017 (offline direct-drop metadata and source check).
        assertThat(after).containsEntry("m4trading", 17);
        assertThat(admin.queryForObject(
                        "select count(*) from information_schema.columns"
                                + " where table_schema = 'trading' and table_name = 'doc_grn'"
                                + " and column_name in ('delivery_note_no', 'supplier_ref', 'offline_flags')",
                        Integer.class))
                .isEqualTo(3);
        assertThat(admin.queryForObject(
                        "select with_check from pg_policies where schemaname = 'trading'"
                                + " and tablename = 'doc_grn_line' and policyname = 'document_write'",
                        String.class))
                .contains("kernel.document_open_for_write(document_id)");
        assertThat(admin.queryForObject("select to_regclass('trading.opening_receivable')::text", String.class))
                .isEqualTo("trading.opening_receivable");
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity from pg_class where oid = 'trading.opening_receivable'::regclass",
                        Boolean.class))
                .isTrue();

        assertThat(admin.queryForObject("select to_regclass('trading.discrepancy_photo')::text", String.class))
                .isEqualTo("trading.discrepancy_photo");
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity from pg_class where oid = 'trading.discrepancy_photo'::regclass",
                        Boolean.class))
                .isTrue();

        // PGL-M3-01: m7customers V0006 (regional registration & centralized loyalty).
        assertThat(admin.queryForObject("select to_regclass('customers.loyalty_customer')::text", String.class))
                .isEqualTo("customers.loyalty_customer");
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity from pg_class where oid = 'customers.loyalty_customer'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity from pg_class where oid = 'customers.loyalty_permitted_location'::regclass",
                        Boolean.class))
                .isTrue();

        // PGL-M2-08: Department category migration and RLS.
        assertThat(admin.queryForObject("select to_regclass('catalogue.department_category')::text", String.class))
                .isEqualTo("catalogue.department_category");
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity"
                                + " from pg_class where oid = 'catalogue.department_category'::regclass",
                        Boolean.class))
                .isTrue();

        // PGL-M3-03: Loyalty rewards and insurance.
        assertThat(admin.queryForObject("select to_regclass('customers.loyalty_reward_policy')::text", String.class))
                .isEqualTo("customers.loyalty_reward_policy");
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity"
                                + " from pg_class where oid = 'customers.loyalty_reward_policy'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity"
                                + " from pg_class where oid = 'customers.loyalty_spend'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity"
                                + " from pg_class where oid = 'customers.loyalty_monthly_reward'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity"
                                + " from pg_class where oid = 'customers.loyalty_points_ledger'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity"
                                + " from pg_class where oid = 'customers.loyalty_insurance_claim'::regclass",
                        Boolean.class))
                .isTrue();

        // Wave 2, PR 10: m5inventory V0008 over a database at V0007.
        assertThat(admin.queryForObject(
                        "select count(*) from information_schema.columns where table_schema = 'inventory'"
                                + " and table_name = 'count_line' and column_name = 'counted_at'",
                        Integer.class))
                .isEqualTo(1);

        // INV-01: m5inventory V0009 over a database at V0008.
        assertThat(admin.queryForObject(
                        "select count(*) from information_schema.tables where table_schema = 'inventory'"
                                + " and table_name = 'expiry_task'",
                        Integer.class))
                .isEqualTo(1);

        // INV-07: a completed legacy receipt is backfilled from its immutable issued line without
        // changing the existing dispatch fact.
        assertThat(admin.queryForMap(
                        "select owner_entity_id::text, location_id::text, to_location_id::text,"
                                + " dispatched_by::text,"
                                + " dispatched_at = '2026-10-20T04:30:00Z'::timestamptz as issue_time_preserved"
                                + " from inventory.transfer_dispatch where transfer_id = ?::uuid",
                        legacyTransfer))
                .containsEntry("owner_entity_id", TEST_FEDERATION_ID.toString())
                .containsEntry("location_id", legacySource)
                .containsEntry("to_location_id", legacyDestination)
                .containsEntry("dispatched_by", legacyIssuer)
                .containsEntry("issue_time_preserved", true);
        assertThat(admin.queryForMap(
                        "select transfer_line_id::text, owner_entity_id::text, location_id::text,"
                                + " from_location_id::text, received_qty"
                                + " from inventory.transfer_receipt_line where transfer_id = ?::uuid",
                        legacyTransfer))
                .containsEntry("transfer_line_id", legacyLine)
                .containsEntry("owner_entity_id", TEST_FEDERATION_ID.toString())
                .containsEntry("location_id", legacyDestination)
                .containsEntry("from_location_id", legacySource)
                .containsEntry("received_qty", new java.math.BigDecimal("7.000"));
        // PGL-M2-01: m5inventory V0017 (reorder controls)
        // PGL-M2-03: m5inventory V0018 (stock repricing and waste/spoilage write-offs)
        // PGL-M2-09: m5inventory V0021 (mobile stock-taking scans)
        assertThat(admin.queryForObject(
                        "select count(*) from information_schema.tables where table_schema = 'inventory'"
                                + " and table_name = 'stock_take_scan'",
                        Integer.class))
                .isEqualTo(1);
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity from pg_class where oid = 'inventory.stock_take_scan'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select count(*) from information_schema.tables where table_schema = 'inventory'"
                                + " and table_name = 'stock_repricing'",
                        Integer.class))
                .isEqualTo(1);
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity from pg_class where oid = 'inventory.stock_repricing'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select count(*) from information_schema.tables where table_schema = 'inventory'"
                                + " and table_name = 'reorder_control'",
                        Integer.class))
                .isEqualTo(1);
        assertThat(admin.queryForObject(
                        "select relrowsecurity and relforcerowsecurity from pg_class where oid = 'inventory.reorder_control'::regclass",
                        Boolean.class))
                .isTrue();

        for (String table : List.of(
                "transfer_line",
                "transfer_receipt",
                "transfer_receipt_line",
                "transfer_cancellation",
                "transfer_shortfall",
                "transfer_shortfall_line")) {
            assertThat(admin.queryForObject(
                            "select relrowsecurity and relforcerowsecurity"
                                    + " from pg_class where oid = ('inventory.' || ?)::regclass",
                            Boolean.class,
                            table))
                    .as("inventory.%s keeps ENABLE/FORCE RLS", table)
                    .isTrue();
        }

        // Wave 2, PR 08: m8reporting V0007 over a database at V0006 with rows in it. The old lines
        // are numbered in their line_id order under the new key, as the migrator (not a superuser)
        // could only do with the table's FORCE lifted for that statement, and FORCE is back.
        // POL-M1-01: m8reporting V0008 adds reporting.shop_target with 4-class RLS.
        // POL-M1-08: m8reporting V0009 adds reporting.profit_center with 4-class RLS.
        // PGL-M1-04: m8reporting V0010 adds reporting.asset with 4-class RLS.
        assertThat(after).containsEntry("m8reporting", 11);
        assertThat(admin.queryForObject("select to_regclass('reporting.shop_target')::text", String.class))
                .isEqualTo("reporting.shop_target");
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'reporting.shop_target'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject("select to_regclass('reporting.profit_center')::text", String.class))
                .isEqualTo("reporting.profit_center");
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'reporting.profit_center'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject("select to_regclass('reporting.asset')::text", String.class))
                .isEqualTo("reporting.asset");
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'reporting.asset'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForList(
                        "select line_id::text || ':' || line_no from reporting.shop_sale_line_fact order by line_no",
                        String.class))
                .containsExactly("0190e8aa-0000-7000-8000-0000000000a1:1", "0190e8aa-0000-7000-8000-0000000000a2:2");
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'reporting.shop_sale_line_fact'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select qual from pg_policies where schemaname = 'reporting'"
                                + " and tablename = 'trade_document_event' and policyname = 'own_read'",
                        String.class))
                .contains("kernel.scope_location()");
        assertThat(admin.queryForObject("select to_regclass('reporting.credit_limit_fact')::text", String.class))
                .isEqualTo("reporting.credit_limit_fact");
    }

    /** An M9 posting and an export over it, as the demo server holds them before M9's V0006. */
    private static void insertTheDemoServersPostingAndExport(JdbcTemplate admin) {
        admin.update(
                """
                insert into integration.journal_posting (posting_id, owner_entity_id, document_id, seq, doc_type_code,
                    doc_number_display, line_kind, side, debit_role, credit_role, amount_source, amount, business_date,
                    recorded_at)
                values ('0190e9f0-0000-7000-8000-000000000001', ?::uuid, '0190e9f0-0000-7000-8000-000000000002', 1,
                    'INV', 'D101-INV-000001', 'GOODS', 'SELLER', 'RECEIVABLE', 'REVENUE', 'net', 10.00, '2026-08-05',
                    '2026-08-05T04:00:00Z')
                """,
                TEST_FEDERATION_ID);
        admin.update(
                """
                insert into integration.journal_export (export_id, owner_entity_id, period_from, period_to, format,
                    provisional, status, line_count, total_debit, total_credit, content_hash, generated_at,
                    requested_by, requested_at)
                values ('0190e9f0-0000-7000-8000-000000000003', ?::uuid, '2026-08-01', '2026-08-31', 'CSV', false,
                    'GENERATED', 1, 10.00, 10.00, repeat('0', 64), '2026-09-01T04:00:00Z',
                    '0190e9f0-0000-7000-8000-000000000004', '2026-09-01T04:00:00Z')
                """,
                TEST_FEDERATION_ID);
    }

    /** M9's V0006 over the demo server's rows: the new posting key, the closed door, the definer function. */
    private static void assertWhatM9sV0006LeavesInPlace(JdbcTemplate admin, Map<String, Integer> after) {
        assertThat(after).containsEntry("m9integration", 13);
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'integration.hr_employee'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'integration.attendance_record'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'integration.payroll_contribution'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'integration.notification_request'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'integration.delivery_trip'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'integration.delivery_record'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'integration.vehicle_location_update'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'integration.payment_intent'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForObject(
                        "select relforcerowsecurity from pg_class where oid = 'integration.payment_event_log'::regclass",
                        Boolean.class))
                .isTrue();
        assertThat(admin.queryForList(
                        "select conname from pg_constraint where conrelid = 'integration.journal_posting'::regclass"
                                + " and contype = 'u'",
                        String.class))
                .containsExactly("journal_posting_owner_document_seq_uq");
        assertThat(admin.queryForObject(
                        "select count(*) from pg_policies where schemaname = 'integration'"
                                + " and tablename = 'notification_contact' and policyname = 'fed_view'",
                        Integer.class))
                .isZero();
        assertThat(admin.queryForObject(
                        "select prosrc from pg_proc p join pg_namespace n on n.oid = p.pronamespace"
                                + " where n.nspname = 'integration' and p.proname = 'notification_recipients'",
                        String.class))
                .contains("kernel.scope_class() = 'OWN'")
                .contains("party.caller_trades_with(p_entity)");
    }

    /** One stream as FlywayConfig runs it, strict. */
    private static FluentConfiguration flyway(String url, String stream) {
        String schema = SCHEMA.get(stream);
        return Flyway.configure()
                .dataSource(url, "coop_migrator", "coop_migrator")
                .locations("classpath:db/migration/" + stream)
                .schemas(schema)
                .defaultSchema(schema)
                .outOfOrder(false)
                .validateOnMigrate(true);
    }
}
