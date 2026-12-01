package lk.coopfed.knoweb.m5inventory.internal.consumers;

import static lk.coopfed.knoweb.m5inventory.InventoryFixture.USER;
import static lk.coopfed.knoweb.m5inventory.InventoryFixture.own;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.kernel.api.PolicyClass;
import lk.coopfed.knoweb.kernel.api.ProblemException;
import lk.coopfed.knoweb.kernel.api.Scope;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.m5inventory.InventoryFixture;
import lk.coopfed.knoweb.m5inventory.api.CountSubmitted;
import lk.coopfed.knoweb.m5inventory.api.LotCondition;
import lk.coopfed.knoweb.m5inventory.api.Movement;
import lk.coopfed.knoweb.m5inventory.api.MovementType;
import lk.coopfed.knoweb.m5inventory.api.PostMovements;
import lk.coopfed.knoweb.m5inventory.api.RepackExecuted;
import lk.coopfed.knoweb.m5inventory.api.StockLedger;
import lk.coopfed.knoweb.m5inventory.api.TransferIssued;
import lk.coopfed.knoweb.m5inventory.api.WriteOffRequested;
import lk.coopfed.knoweb.m5inventory.query.InventoryQueries;
import lk.coopfed.knoweb.m5inventory.query.LotBalance;
import lk.coopfed.knoweb.testsupport.KernelRecorder;
import lk.coopfed.knoweb.testsupport.OuterCommand;
import lk.coopfed.knoweb.testsupport.PostgresIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Integration tests for the M5 shop bundle hooks (TILL-SHOP-03, doc 25A §7.4, doc 32 §3.1):
 * - count.recorded.v1 (CountBundleConsumer / ApplyCountBundleHandler)
 * - writeoff.requested.v1 (WriteOffBundleConsumer / ApplyWriteOffBundleHandler)
 * - repack.executed.v1 (RepackBundleConsumer / ApplyRepackBundleHandler)
 * - transfer.issued.v1 (TransferBundleConsumer / ApplyTransferBundleHandler)
 */
class ShopBundleHooksPostgresIntegrationTest extends PostgresIntegrationTest {

    private static final UUID MPCS = UUID.fromString("0190e6a2-0000-7000-8000-000000000002");

    @Autowired
    CountBundleConsumer countConsumer;

    @Autowired
    WriteOffBundleConsumer writeOffConsumer;

    @Autowired
    RepackBundleConsumer repackConsumer;

    @Autowired
    TransferBundleConsumer transferConsumer;

    @Autowired
    StockLedger ledger;

    @Autowired
    InventoryQueries queries;

    @Autowired
    OuterCommand outer;

    @Autowired
    ObjectMapper mapper;

    private InventoryFixture fixture;
    private UUID shop;
    private UUID destWarehouse;
    private UUID sku;
    private UUID batch;

    @BeforeEach
    void arrange() {
        fixture = new InventoryFixture(superuserJdbc());
        fixture.clean();
        fixture.entity(MPCS, "M5SHOP", "MPCS");
        shop = fixture.location(MPCS, "SHOP");
        destWarehouse = fixture.location(MPCS, "WAREHOUSE");
        sku = fixture.sku(MPCS, "SUGAR1");
        batch = fixture.batch(sku, MPCS, "B1", LocalDate.of(2027, 12, 31));

        // Initial stock: 10 units at Rs 150
        outer.run(
                own(MPCS),
                () -> ledger.post(
                        new PostMovements(
                                Ids.next(),
                                null,
                                null,
                                List.of(new Movement(
                                        shop,
                                        batch,
                                        LotCondition.GOOD,
                                        MovementType.RECEIPT,
                                        new BigDecimal("10.000"),
                                        new BigDecimal("150.0000"),
                                        null))),
                        own(MPCS)));
        kernel.reset();
    }

    @AfterEach
    void clean() {
        fixture.clean();
    }

    @Test
    void countRecordedInToleranceAutoPostsAndCompletes() {
        UUID docId = Ids.next();
        UUID taskId = Ids.next();
        ScopeContext scope = at(shop);

        // Count 10 units (zero variance)
        JsonNode bundle = mapper.valueToTree(Map.of(
                "document",
                        Map.of(
                                "document_id", docId.toString(),
                                "doc_type_code", "CNT",
                                "location_id", shop.toString(),
                                "operator_user_id", USER.toString(),
                                "status", "RECORDED"),
                "count", Map.of("task_id", taskId.toString()),
                "lines",
                        List.of(Map.of(
                                "line_id",
                                Ids.next().toString(),
                                "line_no",
                                1,
                                "sku_id",
                                sku.toString(),
                                "batch_id",
                                batch.toString(),
                                "condition",
                                "GOOD",
                                "expected_qty",
                                10.0,
                                "counted_qty",
                                10.0))));

        countConsumer.onCountRecorded(bundle, scope);

        assertThat(queries.balances(shop, sku, true, own(MPCS)))
                .extracting(LotBalance::qtyOnHand)
                .singleElement()
                .satisfies(q -> assertThat(q).isEqualByComparingTo("10"));

        String taskStatus = superuserJdbc()
                .queryForObject("select status from inventory.count_task where task_id = ?", String.class, taskId);
        assertThat(taskStatus).isEqualTo("CLOSED");

        assertThat(kernel.committedAudit())
                .extracting(KernelRecorder.AuditRecord::eventType)
                .contains("COUNT_TOLERANCE_CLEARED");

        assertThat(kernel.committedEvents())
                .filteredOn(e -> e instanceof CountSubmitted)
                .hasSize(1);

        // Idempotency: re-running causes no error and no duplicate events
        kernel.reset();
        countConsumer.onCountRecorded(bundle, scope);
        assertThat(kernel.committedEvents()).isEmpty();
    }

    @Test
    void countRecordedOutOfToleranceRoutesToReviewWithoutMovement() {
        UUID docId = Ids.next();
        UUID taskId = Ids.next();
        ScopeContext scope = at(shop);

        // Count 50 units (variance +40 on 10, clearly outside tolerance)
        JsonNode bundle = mapper.valueToTree(Map.of(
                "document",
                        Map.of(
                                "document_id", docId.toString(),
                                "doc_type_code", "CNT",
                                "location_id", shop.toString(),
                                "operator_user_id", USER.toString(),
                                "status", "RECORDED"),
                "count", Map.of("task_id", taskId.toString()),
                "lines",
                        List.of(Map.of(
                                "line_id",
                                Ids.next().toString(),
                                "line_no",
                                1,
                                "sku_id",
                                sku.toString(),
                                "batch_id",
                                batch.toString(),
                                "condition",
                                "GOOD",
                                "expected_qty",
                                10.0,
                                "counted_qty",
                                50.0))));

        countConsumer.onCountRecorded(bundle, scope);

        // Stock remains 10 (not auto-adjusted)
        assertThat(queries.balances(shop, sku, true, own(MPCS)))
                .extracting(LotBalance::qtyOnHand)
                .singleElement()
                .satisfies(q -> assertThat(q).isEqualByComparingTo("10"));

        // Task created in VARIANCE_REVIEW
        String status = superuserJdbc()
                .queryForObject("select status from inventory.count_task where task_id = ?", String.class, taskId);
        assertThat(status).isEqualTo("VARIANCE_REVIEW");

        assertThat(kernel.committedAudit())
                .extracting(KernelRecorder.AuditRecord::eventType)
                .contains("COUNT_SUBMITTED");

        assertThat(kernel.committedEvents())
                .filteredOn(e -> e instanceof CountSubmitted)
                .hasSize(1);
    }

    @Test
    void writeOffRequestedCreatesDraftDocumentWithoutStockMovement() {
        UUID docId = Ids.next();
        ScopeContext scope = at(shop);

        JsonNode bundle = mapper.valueToTree(Map.of(
                "document",
                        Map.of(
                                "document_id", docId.toString(),
                                "doc_type_code", "WOF",
                                "location_id", shop.toString(),
                                "operator_user_id", USER.toString(),
                                "status", "REQUESTED"),
                "writeoff",
                        Map.of(
                                "category", "WASTE",
                                "reason", "Damaged bag"),
                "lines",
                        List.of(Map.of(
                                "line_id",
                                Ids.next().toString(),
                                "line_no",
                                1,
                                "sku_id",
                                sku.toString(),
                                "batch_id",
                                batch.toString(),
                                "qty",
                                2.0,
                                "unit_cost_at_issue",
                                150.0,
                                "loss_category",
                                "WASTE"))));

        writeOffConsumer.onWriteOffRequested(bundle, scope);

        // Stock remains 10 because write-off is DRAFT pending witness/approval
        assertThat(queries.balances(shop, sku, true, own(MPCS)))
                .extracting(LotBalance::qtyOnHand)
                .singleElement()
                .satisfies(q -> assertThat(q).isEqualByComparingTo("10"));

        String docStatus = superuserJdbc()
                .queryForObject("select status from inventory.write_off where write_off_id = ?", String.class, docId);
        assertThat(docStatus).isEqualTo("DRAFT");

        assertThat(kernel.committedAudit())
                .extracting(KernelRecorder.AuditRecord::eventType)
                .contains("WRITEOFF_REQUESTED");

        assertThat(kernel.committedEvents())
                .filteredOn(e -> e instanceof WriteOffRequested)
                .hasSize(1);

        // Idempotency check
        kernel.reset();
        writeOffConsumer.onWriteOffRequested(bundle, scope);
        assertThat(kernel.committedEvents()).isEmpty();
    }

    @Test
    void repackExecutedConsumesInputProducesOutput() {
        UUID docId = Ids.next();
        ScopeContext scope = at(shop);

        // Plain loose item and pack item
        UUID looseSku = fixture.plainSku(MPCS, "RICE LOOSE", "PURCHASED");
        UUID looseBatch = fixture.batch(looseSku, MPCS, "RL1", LocalDate.of(2027, 6, 30));
        UUID packSku = fixture.plainSku(MPCS, "RICE PACK 1KG", "REPACK_OUTPUT");

        // Receipt 20 units of loose item
        outer.run(
                own(MPCS),
                () -> ledger.post(
                        new PostMovements(
                                Ids.next(),
                                null,
                                null,
                                List.of(new Movement(
                                        shop,
                                        looseBatch,
                                        LotCondition.GOOD,
                                        MovementType.RECEIPT,
                                        new BigDecimal("20.000"),
                                        new BigDecimal("180.0000"),
                                        null))),
                        own(MPCS)));

        // Create active recipe in inventory.repack_recipe: 10 units in -> 10 packs out
        UUID recipeId = Ids.next();
        superuserJdbc()
                .update(
                        """
                insert into inventory.repack_recipe
                    (recipe_id, owner_entity_id, name, input_sku_id, input_qty, output_sku_id, output_qty,
                     expected_loss_pct, defined_by, defined_at, status)
                values (?, ?, 'Rice 1kg Pack', ?, 10.0, ?, 10.0, 0.0, ?, now(), 'ACTIVE')
                """,
                        recipeId,
                        MPCS,
                        looseSku,
                        packSku,
                        USER);

        JsonNode bundle = mapper.valueToTree(Map.of(
                "document",
                        Map.of(
                                "document_id", docId.toString(),
                                "doc_type_code", "RPK",
                                "location_id", shop.toString(),
                                "operator_user_id", USER.toString(),
                                "status", "EXECUTED"),
                "repack", Map.of("recipe_id", recipeId.toString(), "actual_output_qty", 10.0),
                "lines",
                        List.of(Map.of(
                                "line_id",
                                Ids.next().toString(),
                                "line_no",
                                1,
                                "sku_id",
                                packSku.toString(),
                                "qty",
                                10.0))));

        kernel.reset();
        repackConsumer.onRepackExecuted(bundle, scope);

        // Loose stock reduced by 10 (20 -> 10)
        assertThat(queries.balances(shop, looseSku, true, own(MPCS)))
                .extracting(LotBalance::qtyOnHand)
                .singleElement()
                .satisfies(q -> assertThat(q).isEqualByComparingTo("10"));

        // Pack stock produced: 10
        assertThat(queries.balances(shop, packSku, true, own(MPCS)))
                .extracting(LotBalance::qtyOnHand)
                .singleElement()
                .satisfies(q -> assertThat(q).isEqualByComparingTo("10"));

        assertThat(kernel.committedAudit())
                .extracting(KernelRecorder.AuditRecord::eventType)
                .contains("STOCK_POSTED", "REPACK_EXECUTED");

        assertThat(kernel.committedEvents())
                .filteredOn(e -> e instanceof RepackExecuted)
                .hasSize(1);

        // Idempotency check: duplicate event does not double-post
        kernel.reset();
        repackConsumer.onRepackExecuted(bundle, scope);
        assertThat(kernel.committedEvents()).isEmpty();
    }

    @Test
    void transferIssuedDeductsSourceStockAndRecordsTransfer() {
        UUID docId = Ids.next();
        ScopeContext scope = at(shop);

        JsonNode bundle = mapper.valueToTree(Map.of(
                "document",
                        Map.of(
                                "document_id", docId.toString(),
                                "doc_type_code", "XFR",
                                "location_id", shop.toString(),
                                "operator_user_id", USER.toString(),
                                "status", "ISSUED"),
                "transfer",
                        Map.of("destination_location_id", destWarehouse.toString(), "notes", "Inter-branch transfer"),
                "lines",
                        List.of(Map.of(
                                "line_id",
                                Ids.next().toString(),
                                "line_no",
                                1,
                                "sku_id",
                                sku.toString(),
                                "batch_id",
                                batch.toString(),
                                "qty",
                                3.0,
                                "unit_cost_at_issue",
                                150.0))));

        transferConsumer.onTransferIssued(bundle, scope);

        // Source stock reduced by 3 (10 -> 7)
        assertThat(queries.balances(shop, sku, true, own(MPCS)))
                .extracting(LotBalance::qtyOnHand)
                .singleElement()
                .satisfies(q -> assertThat(q).isEqualByComparingTo("7"));

        String destId = superuserJdbc()
                .queryForObject(
                        "select to_location_id::text from inventory.transfer where transfer_id = ?",
                        String.class,
                        docId);
        assertThat(destId).isEqualTo(destWarehouse.toString());

        assertThat(kernel.committedAudit())
                .extracting(KernelRecorder.AuditRecord::eventType)
                .contains("STOCK_POSTED", "TRANSFER_ISSUED");

        assertThat(kernel.committedEvents())
                .filteredOn(e -> e instanceof TransferIssued)
                .hasSize(1);

        // Idempotency check
        kernel.reset();
        transferConsumer.onTransferIssued(bundle, scope);
        assertThat(kernel.committedEvents()).isEmpty();
    }

    @Test
    void centralEventsWithoutDeviceIdAreIgnored() {
        UUID id = Ids.next();
        ScopeContext centralScope = central(shop);

        JsonNode countBundle = mapper.valueToTree(Map.of("document", Map.of("document_id", id.toString())));
        countConsumer.onCountRecorded(countBundle, centralScope);

        JsonNode writeOffBundle = mapper.valueToTree(Map.of("document", Map.of("document_id", id.toString())));
        writeOffConsumer.onWriteOffRequested(writeOffBundle, centralScope);

        JsonNode repackBundle = mapper.valueToTree(Map.of("document", Map.of("document_id", id.toString())));
        repackConsumer.onRepackExecuted(repackBundle, centralScope);

        JsonNode transferBundle = mapper.valueToTree(Map.of("document", Map.of("document_id", id.toString())));
        transferConsumer.onTransferIssued(transferBundle, centralScope);

        assertThat(kernel.committedAudit()).isEmpty();
        assertThat(kernel.committedEvents()).isEmpty();
    }

    @Test
    void malformedOrMissingFieldsRefused() {
        ScopeContext scope = at(shop);

        // Missing lines in count
        JsonNode emptyCount = mapper.valueToTree(Map.of(
                "document", Map.of("document_id", Ids.next().toString(), "location_id", shop.toString()),
                "lines", List.of()));
        assertThatThrownBy(() -> countConsumer.onCountRecorded(emptyCount, scope))
                .isInstanceOf(ProblemException.class);

        // Missing lines in write-off
        JsonNode emptyWriteOff = mapper.valueToTree(Map.of(
                "document", Map.of("document_id", Ids.next().toString(), "location_id", shop.toString()),
                "lines", List.of()));
        assertThatThrownBy(() -> writeOffConsumer.onWriteOffRequested(emptyWriteOff, scope))
                .isInstanceOf(ProblemException.class);

        // Missing destination or same destination in transfer
        JsonNode sameDestTransfer = mapper.valueToTree(Map.of(
                "document", Map.of("document_id", Ids.next().toString(), "location_id", shop.toString()),
                "transfer", Map.of("destination_location_id", shop.toString()),
                "lines", List.of(Map.of("sku_id", sku.toString(), "batch_id", batch.toString(), "qty", 1.0))));
        assertThatThrownBy(() -> transferConsumer.onTransferIssued(sameDestTransfer, scope))
                .isInstanceOf(ProblemException.class);

        // Non-positive output quantity in repack
        JsonNode invalidRepack = mapper.valueToTree(Map.of(
                "document", Map.of("document_id", Ids.next().toString(), "location_id", shop.toString()),
                "repack", Map.of("recipe_id", Ids.next().toString(), "actual_output_qty", 0.0),
                "lines", List.of()));
        assertThatThrownBy(() -> repackConsumer.onRepackExecuted(invalidRepack, scope))
                .isInstanceOf(ProblemException.class);

        assertThat(kernel.committedAudit()).isEmpty();
        assertThat(kernel.committedEvents()).isEmpty();
    }

    @Test
    void crossLocationEventsRefused() {
        ScopeContext scope = at(shop);
        UUID otherShop = fixture.location(MPCS, "SHOP");

        JsonNode crossLocationCount = mapper.valueToTree(Map.of(
                "document", Map.of("document_id", Ids.next().toString(), "location_id", otherShop.toString()),
                "lines", List.of(Map.of("sku_id", sku.toString(), "batch_id", batch.toString(), "qty", 5.0))));
        assertThatThrownBy(() -> countConsumer.onCountRecorded(crossLocationCount, scope))
                .isInstanceOfSatisfying(
                        ProblemException.class, e -> assertThat(e.messageId()).isEqualTo("m5.location.not_in_scope"));

        JsonNode crossLocationTransfer = mapper.valueToTree(Map.of(
                "document", Map.of("document_id", Ids.next().toString(), "location_id", otherShop.toString()),
                "transfer", Map.of("destination_location_id", destWarehouse.toString()),
                "lines", List.of(Map.of("sku_id", sku.toString(), "batch_id", batch.toString(), "qty", 1.0))));
        assertThatThrownBy(() -> transferConsumer.onTransferIssued(crossLocationTransfer, scope))
                .isInstanceOfSatisfying(
                        ProblemException.class, e -> assertThat(e.messageId()).isEqualTo("m5.location.not_in_scope"));

        assertThat(kernel.committedAudit()).isEmpty();
        assertThat(kernel.committedEvents()).isEmpty();
    }

    @Test
    void repackInvalidRecipeAndInvalidLotRefusedWithoutSubstitution() {
        ScopeContext scope = at(shop);

        // 1. Unknown recipe
        JsonNode unknownRecipe = mapper.valueToTree(Map.of(
                "document", Map.of("document_id", Ids.next().toString(), "location_id", shop.toString()),
                "repack", Map.of("recipe_id", Ids.next().toString(), "actual_output_qty", 5.0),
                "lines", List.of(Map.of("sku_id", sku.toString(), "qty", 5.0))));
        assertThatThrownBy(() -> repackConsumer.onRepackExecuted(unknownRecipe, scope))
                .isInstanceOfSatisfying(
                        ProblemException.class, e -> assertThat(e.messageId()).isEqualTo("m5.recipe.not_found"));

        // Setup valid recipe
        UUID looseSku = fixture.plainSku(MPCS, "FLOUR LOOSE", "PURCHASED");
        UUID packSku = fixture.plainSku(MPCS, "FLOUR 1KG", "REPACK_OUTPUT");
        UUID recipeId = Ids.next();
        superuserJdbc()
                .update(
                        """
                insert into inventory.repack_recipe
                    (recipe_id, owner_entity_id, name, input_sku_id, input_qty, output_sku_id, output_qty,
                     expected_loss_pct, defined_by, defined_at, status)
                values (?, ?, 'Flour Pack', ?, 10.0, ?, 10.0, 0.0, ?, now(), 'ACTIVE')
                """,
                        recipeId,
                        MPCS,
                        looseSku,
                        packSku,
                        USER);

        // 2. Explicitly referenced input lot that does NOT exist at this shop
        UUID nonExistentLot = Ids.next();
        JsonNode invalidLotRepack = mapper.valueToTree(Map.of(
                "document", Map.of("document_id", Ids.next().toString(), "location_id", shop.toString()),
                "repack",
                        Map.of(
                                "recipe_id",
                                recipeId.toString(),
                                "input_lot_ids",
                                List.of(nonExistentLot.toString()),
                                "actual_output_qty",
                                10.0),
                "lines", List.of(Map.of("sku_id", packSku.toString(), "qty", 10.0))));
        assertThatThrownBy(() -> repackConsumer.onRepackExecuted(invalidLotRepack, scope))
                .isInstanceOfSatisfying(ProblemException.class, e -> assertThat(e.messageId())
                        .isEqualTo("m5.repack.insufficient_stock"));

        // 3. Excessive yield above tolerance (e.g. 50 packs from 10kg where recipe is 10->10)
        UUID flourBatch = fixture.batch(looseSku, MPCS, "FB1", LocalDate.of(2027, 6, 30));
        outer.run(
                own(MPCS),
                () -> ledger.post(
                        new PostMovements(
                                Ids.next(),
                                null,
                                null,
                                List.of(new Movement(
                                        shop,
                                        flourBatch,
                                        LotCondition.GOOD,
                                        MovementType.RECEIPT,
                                        new BigDecimal("20.000"),
                                        new BigDecimal("100.0000"),
                                        null))),
                        own(MPCS)));

        JsonNode excessiveYieldRepack = mapper.valueToTree(Map.of(
                "document", Map.of("document_id", Ids.next().toString(), "location_id", shop.toString()),
                "repack", Map.of("recipe_id", recipeId.toString(), "input_qty", 10.0, "actual_output_qty", 50.0),
                "lines", List.of(Map.of("sku_id", packSku.toString(), "qty", 50.0))));
        assertThatThrownBy(() -> repackConsumer.onRepackExecuted(excessiveYieldRepack, scope))
                .isInstanceOfSatisfying(ProblemException.class, e -> assertThat(e.messageId())
                        .isEqualTo("m5.repack.yield_out_of_range"));

        // No movements occurred for any of these
        assertThat(queries.balances(shop, packSku, true, own(MPCS))).isEmpty();
    }

    @Test
    void transactionRollbackOnLineValidationFailure() {
        ScopeContext scope = at(shop);
        UUID docId = Ids.next();

        // Line with negative qty
        JsonNode negativeLineTransfer = mapper.valueToTree(Map.of(
                "document", Map.of("document_id", docId.toString(), "location_id", shop.toString()),
                "transfer", Map.of("destination_location_id", destWarehouse.toString()),
                "lines", List.of(Map.of("sku_id", sku.toString(), "batch_id", batch.toString(), "qty", -5.0))));

        assertThatThrownBy(() -> transferConsumer.onTransferIssued(negativeLineTransfer, scope))
                .isInstanceOfSatisfying(
                        ProblemException.class, e -> assertThat(e.messageId()).isEqualTo("m5.transfer.line_invalid"));

        // Verify total rollback: stock at shop remains 10, no transfer document row inserted
        assertThat(queries.balances(shop, sku, true, own(MPCS)))
                .extracting(LotBalance::qtyOnHand)
                .singleElement()
                .satisfies(q -> assertThat(q).isEqualByComparingTo("10"));

        List<UUID> foundTransfer = superuserJdbc()
                .queryForList("select transfer_id from inventory.transfer where transfer_id = ?", UUID.class, docId);
        assertThat(foundTransfer).isEmpty();
        assertThat(kernel.committedAudit()).isEmpty();
    }

    private static ScopeContext at(UUID location) {
        Scope scope = new Scope(MPCS, location);
        return new ScopeContext(
                USER, Ids.next(), MPCS, List.of(scope), scope, PolicyClass.OWN, Set.of(), null, Locale.ENGLISH, null);
    }

    private static ScopeContext central(UUID location) {
        Scope scope = new Scope(MPCS, location);
        return new ScopeContext(
                USER, null, MPCS, List.of(scope), scope, PolicyClass.OWN, Set.of(), null, Locale.ENGLISH, null);
    }
}
