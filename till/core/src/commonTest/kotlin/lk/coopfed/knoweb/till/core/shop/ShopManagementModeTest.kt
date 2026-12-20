package lk.coopfed.knoweb.till.core.shop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import lk.coopfed.knoweb.till.core.CountingIds
import lk.coopfed.knoweb.till.core.FakeCentral
import lk.coopfed.knoweb.till.core.FakeSignatures
import lk.coopfed.knoweb.till.core.FixedClock
import lk.coopfed.knoweb.till.core.InMemoryStore
import lk.coopfed.knoweb.till.core.NotPrimaryTill
import lk.coopfed.knoweb.till.core.Samples
import lk.coopfed.knoweb.till.core.TillFixture
import lk.coopfed.knoweb.till.core.TillPolicy
import lk.coopfed.knoweb.till.core.TillRefusal
import lk.coopfed.knoweb.till.core.TillService
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.money.Qty
import lk.coopfed.knoweb.till.core.port.PinVerifier
import lk.coopfed.knoweb.till.core.snapshot.Catalogue
import lk.coopfed.knoweb.till.core.snapshot.SnapshotRow
import lk.coopfed.knoweb.till.core.snapshot.SnapshotState
import lk.coopfed.knoweb.till.core.snapshot.SnapshotVerifier

class ShopManagementModeTest {

    private fun createEnrolAnswer(primaryTill: Boolean): JsonObject = buildJsonObject {
        Samples.enrolment().forEach { (k, v) ->
            if (k == "primary_till") put("primary_till", primaryTill) else put(k, v)
        }
    }

    private fun createFixture(
        primaryTill: Boolean = true,
        operators: List<SnapshotRow> = listOf(
            Samples.operator(
                pinHash = "pin:1234",
                id = Samples.OPERATOR,
                name = "Manager",
                permissions = TillPolicy.SHOP_MGMT_PERMISSIONS.toList() + TillPolicy.RECEIPT_ISSUE_PERMISSION,
            ),
        ),
    ): TillFixture {
        val f = TillFixture(operators = operators)
        f.central.enrolAnswer = createEnrolAnswer(primaryTill)
        return f
    }

    @Test
    fun modeSwitch_switchesCurrentModeAndPublishesAuditFact() = runTest {
        val f = createFixture(primaryTill = true).signedInWithSession()
        val service = f.service

        assertEquals(TillService.MODE_SALES, service.currentMode)

        // Switch to Shop Management
        service.switchMode(TillService.MODE_SHOP_MGMT)
        assertEquals(TillService.MODE_SHOP_MGMT, service.currentMode)

        // Verify audit event outbox entry
        val outbox = f.store.pendingOutbox(100)
        val modeSwitchEntry = outbox.find { it.eventType == "audit.mode_switch.v1" }
        assertNotNull(modeSwitchEntry, "Expected audit.mode_switch.v1 in outbox")
        val payload = Json.parseToJsonElement(modeSwitchEntry.json).jsonObject["payload"]!!.jsonObject
        assertEquals("MODE_SWITCH_SHOP_MGMT", payload["event_type_code"]?.jsonPrimitive?.content)
        val beforeState = payload["before_state"]?.jsonObject
        val afterState = payload["after_state"]?.jsonObject
        assertEquals("SALES", beforeState?.get("mode")?.jsonPrimitive?.content)
        assertEquals("SHOP_MGMT", afterState?.get("mode")?.jsonPrimitive?.content)

        // Switch back to Sales
        service.switchMode(TillService.MODE_SALES)
        assertEquals(TillService.MODE_SALES, service.currentMode)

        val outboxAfter = f.store.pendingOutbox(100)
        val secondSwitch = outboxAfter.filter { it.eventType == "audit.mode_switch.v1" }.last()
        val secondPayload = Json.parseToJsonElement(secondSwitch.json).jsonObject["payload"]!!.jsonObject
        val secondBefore = secondPayload["before_state"]?.jsonObject
        val secondAfter = secondPayload["after_state"]?.jsonObject
        assertEquals("SHOP_MGMT", secondBefore?.get("mode")?.jsonPrimitive?.content)
        assertEquals("SALES", secondAfter?.get("mode")?.jsonPrimitive?.content)
    }

    @Test
    fun modeSwitch_sameModeIsNoOp() = runTest {
        val f = createFixture(primaryTill = true).signedInWithSession()
        val service = f.service

        val initialOutboxCount = f.store.pendingOutbox(100).size
        service.switchMode(TillService.MODE_SALES)
        assertEquals(initialOutboxCount, f.store.pendingOutbox(100).size)
    }

    @Test
    fun signOut_resetsModeToSales() = runTest {
        val f = createFixture(primaryTill = true).signedInWithSession()
        val service = f.service

        service.switchMode(TillService.MODE_SHOP_MGMT)
        assertEquals(TillService.MODE_SHOP_MGMT, service.currentMode)

        service.signOut()
        assertEquals(TillService.MODE_SALES, service.currentMode)
    }

    @Test
    fun idleLock_inShopManagementMode_usesThreeMinuteTimeout() = runTest {
        val f = createFixture(primaryTill = true).signedInWithSession()
        val service = f.service

        assertEquals(2.minutes, service.idleLockDuration)

        service.switchMode(TillService.MODE_SHOP_MGMT)
        assertEquals(3.minutes, service.idleLockDuration)

        // Advance clock by 2 minutes (less than 3 minutes)
        f.clock.advance(2.minutes)
        service.checkIdleLock()
        assertFalse(service.isLocked, "Till should not lock after 2 minutes")

        // Advance past 3 minutes
        f.clock.advance(1.minutes + 1.seconds)
        service.checkIdleLock()
        assertTrue(service.isLocked, "Till should lock after 3 minutes in Shop Management mode")
    }

    @Test
    fun enterShopManagement_requiresShopManagementPermissions() = runTest {
        val cashierOnly = listOf(
            Samples.operator(
                pinHash = "pin:1234",
                id = "op-cashier",
                name = "Cashier",
                permissions = listOf(TillPolicy.RECEIPT_ISSUE_PERMISSION),
            ),
        )
        val f = createFixture(primaryTill = true, operators = cashierOnly).signedInWithSession()
        val service = f.service

        val err = assertFailsWith<TillRefusal> {
            service.switchMode(TillService.MODE_SHOP_MGMT)
        }
        assertTrue(err.message?.contains("missing shop management permission") == true)
    }

    @Test
    fun operationPermissions_enforcedAtServiceBoundary() = runTest {
        // Operator with only COUNT and RECEIPT_ISSUE permissions
        val countOnlyOperator = listOf(
            Samples.operator(
                pinHash = "pin:1234",
                id = "op-counter",
                name = "Counter",
                permissions = listOf(TillPolicy.COUNT_RECORD_PERMISSION, TillPolicy.RECEIPT_ISSUE_PERMISSION),
            ),
        )
        val f = createFixture(primaryTill = true, operators = countOnlyOperator).signedInWithSession()
        val service = f.service
        service.switchMode(TillService.MODE_SHOP_MGMT)

        // Count operation succeeds
        val countInput = StockCountOperationInput(
            lines = listOf(
                StockCountLineInput(
                    skuId = Samples.SKU_RICE,
                    uomCode = "EA",
                    countedQty = Qty.of(10),
                ),
            ),
        )
        val countBundle = service.recordStockCount(countInput)
        assertNotNull(countBundle)

        // Write-off fails due to lack of WRITEOFF permission
        val writeOffInput = WriteOffOperationInput(
            category = "DAMAGED",
            reason = "Damaged stock",
            lines = listOf(
                WriteOffLineInput(
                    skuId = Samples.SKU_RICE,
                    uomCode = "EA",
                    qty = Qty.of(1),
                    unitCost = Money.parse("100.00"),
                    lossCategory = "DAMAGED",
                ),
            ),
        )
        val writeOffErr = assertFailsWith<TillRefusal> {
            service.recordWriteOff(writeOffInput)
        }
        assertTrue(writeOffErr.message?.contains(TillPolicy.WRITEOFF_REQUEST_PERMISSION) == true)

        // Repack fails due to lack of REPACK permission
        val repackInput = RepackOperationInput(
            recipeId = "rec-1",
            inputLotIds = listOf("lot-1"),
            outputSkuId = Samples.SKU_RICE,
            outputUom = "EA",
            actualOutputQty = Qty.of(5),
        )
        val repackErr = assertFailsWith<TillRefusal> {
            service.recordRepack(repackInput)
        }
        assertTrue(repackErr.message?.contains(TillPolicy.REPACK_EXECUTE_PERMISSION) == true)

        // Transfer fails due to lack of TRANSFER permission
        val transferInput = StockTransferOperationInput(
            destinationLocationId = "0190f0de-0000-7000-8000-000000000999",
            lines = listOf(
                TransferLineInput(
                    skuId = Samples.SKU_RICE,
                    uomCode = "EA",
                    qty = Qty.of(2),
                    unitCost = Money.parse("100.00"),
                ),
            ),
        )
        val transferErr = assertFailsWith<TillRefusal> {
            service.recordStockTransfer(transferInput)
        }
        assertTrue(transferErr.message?.contains(TillPolicy.TRANSFER_ISSUE_PERMISSION) == true)
    }

    @Test
    fun secondaryTill_refusesShopOperationsWithNotPrimaryTill() = runTest {
        // Enrol as secondary till (primary_till = false)
        val f = createFixture(primaryTill = false).signedInWithSession()
        val service = f.service
        assertFalse(service.device?.primaryTill == true, "Device must be secondary till")

        service.switchMode(TillService.MODE_SHOP_MGMT)

        val countInput = StockCountOperationInput(
            lines = listOf(
                StockCountLineInput(skuId = Samples.SKU_RICE, uomCode = "EA", countedQty = Qty.of(10)),
            ),
        )
        assertFailsWith<NotPrimaryTill> {
            service.recordStockCount(countInput)
        }

        val writeOffInput = WriteOffOperationInput(
            category = "DAMAGED",
            reason = "Damaged stock",
            lines = listOf(
                WriteOffLineInput(
                    skuId = Samples.SKU_RICE,
                    uomCode = "EA",
                    qty = Qty.of(1),
                    unitCost = Money.parse("100.00"),
                    lossCategory = "DAMAGED",
                ),
            ),
        )
        assertFailsWith<NotPrimaryTill> {
            service.recordWriteOff(writeOffInput)
        }

        val repackInput = RepackOperationInput(
            recipeId = "rec-1",
            inputLotIds = listOf("lot-1"),
            outputSkuId = Samples.SKU_RICE,
            outputUom = "EA",
            actualOutputQty = Qty.of(5),
        )
        assertFailsWith<NotPrimaryTill> {
            service.recordRepack(repackInput)
        }

        val transferInput = StockTransferOperationInput(
            destinationLocationId = "0190f0de-0000-7000-8000-000000000999",
            lines = listOf(
                TransferLineInput(
                    skuId = Samples.SKU_RICE,
                    uomCode = "EA",
                    qty = Qty.of(2),
                    unitCost = Money.parse("100.00"),
                ),
            ),
        )
        assertFailsWith<NotPrimaryTill> {
            service.recordStockTransfer(transferInput)
        }

        val grnInput = GrnOperationInput(
            supplierId = "0190f0de-0000-7000-8000-000000000555",
            deliveryDocumentId = "0190f0de-0000-7000-8000-000000000444",
            lines = listOf(
                GrnLineInput(
                    skuId = Samples.SKU_RICE,
                    batchId = "0190f0de-0000-7000-8000-000000000201",
                    batchNo = "B-01",
                    uomCode = "EA",
                    receivedQty = Qty.of(10),
                    damagedQty = Qty.ZERO,
                    expectedQty = Qty.of(10),
                    unitCost = Money.parse("100.00"),
                ),
            ),
        )
        assertFailsWith<NotPrimaryTill> {
            service.recordGrn(grnInput)
        }
    }

    @Test
    fun primaryTill_executesAllShopOperationsSuccessfully() = runTest {
        val f = createFixture(primaryTill = true).signedInWithSession()
        val service = f.service
        assertTrue(service.device?.primaryTill == true, "Device must be primary till")

        service.switchMode(TillService.MODE_SHOP_MGMT)

        // 1. Stock count
        val countBundle = service.recordStockCount(
            StockCountOperationInput(
                lines = listOf(
                    StockCountLineInput(skuId = Samples.SKU_RICE, uomCode = "EA", countedQty = Qty.of(25)),
                ),
            ),
        )
        assertEquals("CNT", countBundle.document.docTypeCode)
        assertTrue(countBundle.document.docNumberDisplay.isNotBlank())

        // 2. Write-off
        val writeOffBundle = service.recordWriteOff(
            WriteOffOperationInput(
                category = "DAMAGED",
                reason = "Damaged during handling",
                lines = listOf(
                    WriteOffLineInput(
                        skuId = Samples.SKU_RICE,
                        uomCode = "EA",
                        qty = Qty.of(2),
                        unitCost = Money.parse("1250.00"),
                        lossCategory = "DAMAGED",
                    ),
                ),
            ),
        )
        assertEquals("WOF", writeOffBundle.document.docTypeCode)

        // 3. Repack
        val repackBundle = service.recordRepack(
            RepackOperationInput(
                recipeId = "0190f0de-0000-7000-8000-000000000888",
                inputLotIds = listOf("0190f0de-0000-7000-8000-000000000999"),
                outputSkuId = Samples.SKU_DHAL,
                outputUom = "EA",
                actualOutputQty = Qty.of(10),
            ),
        )
        assertEquals("RPK", repackBundle.document.docTypeCode)

        // 4. Stock transfer
        val transferBundle = service.recordStockTransfer(
            StockTransferOperationInput(
                destinationLocationId = "0190f0de-0000-7000-8000-000000000777",
                lines = listOf(
                    TransferLineInput(
                        skuId = Samples.SKU_DHAL,
                        uomCode = "EA",
                        qty = Qty.of(5),
                        unitCost = Money.parse("385.50"),
                    ),
                ),
            ),
        )
        assertEquals("XFR", transferBundle.document.docTypeCode)

        // Verify outbox has all 4 bundles plus initial session/audit entries
        val outbox = f.store.pendingOutbox(100)
        assertTrue(outbox.any { it.eventType == "count.recorded.v1" })
        assertTrue(outbox.any { it.eventType == "writeoff.requested.v1" })
        assertTrue(outbox.any { it.eventType == "repack.executed.v1" })
        assertTrue(outbox.any { it.eventType == "transfer.issued.v1" })
    }

    @Test
    fun grn_enforcesTrackingFlagsDamagedGuardPermissionAndSecondaryTill() = runTest {
        val trackedSkuId = "0190f0de-0000-7000-8000-0000000a0999"
        val trackedSku = SnapshotRow(
            "sku", trackedSkuId, null,
            buildJsonObject {
                put("sku_code", "MILK")
                put("status", "ACTIVE")
                put("short_name_en", "Milk Powder 400g")
                put("base_uom_code", "EA")
                put("sold_by_weight", false)
                put("batch_tracked", true)
                put("expiry_tracked", true)
                put("has_printed_mrp", true)
            },
        )
        val cashierOnly = Samples.operator(
            pinHash = "pin:1111",
            id = "0190f0de-0000-7000-8000-000000000201",
            name = "Cashier Only",
            permissions = listOf(TillPolicy.RECEIPT_ISSUE_PERMISSION),
        )
        val grnManager = Samples.operator(
            pinHash = "pin:2222",
            id = "0190f0de-0000-7000-8000-000000000202",
            name = "GRN Receiver",
            permissions = listOf(TillPolicy.GRN_CONFIRM_PERMISSION, TillPolicy.RECEIPT_ISSUE_PERMISSION),
        )

        val f = createFixture(
            primaryTill = true,
            operators = listOf(cashierOnly, grnManager),
        )
        f.central.enrolAnswer = createEnrolAnswer(primaryTill = true)
        val fixtureWithSku = TillFixture(
            operators = listOf(cashierOnly, grnManager),
            extraRows = listOf(trackedSku),
            primaryTill = true,
        )
        val s = fixtureWithSku.enrolled()
        val cashierOp = s.service.catalogue.operators.first { it.userId == cashierOnly.rowId }
        val managerOp = s.service.catalogue.operators.first { it.userId == grnManager.rowId }
        s.service.signIn(cashierOp, "1111")

        // Unauthorized cashier is refused
        assertFailsWith<TillRefusal> {
            s.service.recordGrn(
                GrnOperationInput(
                    deliveryNoteNo = "DN-01",
                    lines = listOf(
                        GrnLineInput(
                            skuId = trackedSkuId,
                            batchNo = "B1",
                            uomCode = "EA",
                            receivedQty = Qty.of(2),
                            expiryDate = LocalDate(2027, 12, 31),
                            printedMrp = Money.parse("550.00"),
                        ),
                    ),
                ),
            )
        }

        // Sign in authorized GRN receiver
        s.service.signOut()
        s.service.signIn(managerOp, "2222")

        // Missing batch_no on batch_tracked SKU -> refused
        assertFailsWith<TillRefusal> {
            s.service.recordGrn(
                GrnOperationInput(
                    deliveryNoteNo = "DN-01",
                    lines = listOf(
                        GrnLineInput(
                            skuId = trackedSkuId,
                            uomCode = "EA",
                            receivedQty = Qty.of(2),
                            expiryDate = LocalDate(2027, 12, 31),
                            printedMrp = Money.parse("550.00"),
                        ),
                    ),
                ),
            )
        }

        // Missing expiry_date on expiry_tracked SKU -> refused
        assertFailsWith<TillRefusal> {
            s.service.recordGrn(
                GrnOperationInput(
                    deliveryNoteNo = "DN-01",
                    lines = listOf(
                        GrnLineInput(
                            skuId = trackedSkuId,
                            batchNo = "B1",
                            uomCode = "EA",
                            receivedQty = Qty.of(2),
                            printedMrp = Money.parse("550.00"),
                        ),
                    ),
                ),
            )
        }

        // Missing printed_mrp on has_printed_mrp SKU -> refused
        assertFailsWith<TillRefusal> {
            s.service.recordGrn(
                GrnOperationInput(
                    deliveryNoteNo = "DN-01",
                    lines = listOf(
                        GrnLineInput(
                            skuId = trackedSkuId,
                            batchNo = "B1",
                            uomCode = "EA",
                            receivedQty = Qty.of(2),
                            expiryDate = LocalDate(2027, 12, 31),
                        ),
                    ),
                ),
            )
        }

        // Damaged > received -> refused
        assertFailsWith<TillRefusal> {
            s.service.recordGrn(
                GrnOperationInput(
                    deliveryNoteNo = "DN-01",
                    lines = listOf(
                        GrnLineInput(
                            skuId = trackedSkuId,
                            batchNo = "B1",
                            uomCode = "EA",
                            receivedQty = Qty.of(2),
                            damagedQty = Qty.of(3),
                            expiryDate = LocalDate(2027, 12, 31),
                            printedMrp = Money.parse("550.00"),
                        ),
                    ),
                ),
            )
        }

        // Valid GRN succeeds and queues grn.confirmed.v1
        val grnBundle = s.service.recordGrn(
            GrnOperationInput(
                deliveryNoteNo = "DN-01",
                supplierRef = "SUP-DAIRY-01",
                lines = listOf(
                    GrnLineInput(
                        skuId = trackedSkuId,
                        batchNo = "B1",
                        uomCode = "EA",
                        expectedQty = Qty.of(5),
                        receivedQty = Qty.of(4),
                        damagedQty = Qty.of(1),
                        unitCost = Money.parse("480.00"),
                        expiryDate = LocalDate(2027, 12, 31),
                        printedMrp = Money.parse("550.00"),
                    ),
                ),
            ),
        )
        assertEquals("GRN", grnBundle.document.docTypeCode)
        assertTrue(s.store.pendingOutbox(100).any { it.eventType == "grn.confirmed.v1" })

        // Secondary till blocks GRN
        val secondary = createFixture(primaryTill = false).signedInWithSession()
        assertFailsWith<NotPrimaryTill> {
            secondary.service.recordGrn(
                GrnOperationInput(
                    deliveryNoteNo = "DN-02",
                    lines = listOf(GrnLineInput(skuId = Samples.SKU_RICE, uomCode = "EA", receivedQty = Qty.of(1))),
                ),
            )
        }
    }

    @Test
    fun expectedDropSnapshot_parsesTypedDropsAndLines() {
        val dropRow = SnapshotRow(
            "expected_drop", "0190f0de-0000-7000-8000-0000000f0001", null,
            buildJsonObject {
                put("drop_id", "0190f0de-0000-7000-8000-0000000f0001")
                put("dn_number", "DN-2026-500")
                put("seller_entity_id", "0190f0de-0000-7000-8000-000000000555")
                put("seller_name", "National Wholesale")
                putJsonArray("lines") {
                    add(
                        buildJsonObject {
                            put("sku_id", Samples.SKU_RICE)
                            put("uom_code", "EA")
                            put("dispatched_qty", "20.000")
                            put("batch_no", "B-W500")
                            put("expiry_date", "2027-09-30")
                            put("printed_mrp", "1250.00")
                        },
                    )
                }
            },
        )
        val catalogue = Catalogue(
            SnapshotState(
                1L,
                mapOf("expected_drop" to mapOf(dropRow.rowId to dropRow)),
                emptyList(),
            ),
        )
        assertEquals(1, catalogue.expectedDrops.size)
        val drop = catalogue.expectedDrops[0]
        assertEquals("DN-2026-500", drop.dnNumber)
        assertEquals("National Wholesale", drop.sellerName)
        assertEquals(1, drop.lines.size)
        assertEquals(Qty.of(20), drop.lines[0].dispatchedQty)
        assertEquals("B-W500", drop.lines[0].batchNo)
        assertEquals(LocalDate(2027, 9, 30), drop.lines[0].expiryDate)
        assertEquals(Money.parse("1250.00"), drop.lines[0].printedMrp)
    }
}
