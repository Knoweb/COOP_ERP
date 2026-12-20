package lk.coopfed.knoweb.till.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import lk.coopfed.knoweb.till.core.NotPrimaryTill
import lk.coopfed.knoweb.till.core.TillPolicy
import lk.coopfed.knoweb.till.core.TillRefusal
import lk.coopfed.knoweb.till.core.TillService
import lk.coopfed.knoweb.till.core.id.IdGenerator
import lk.coopfed.knoweb.till.core.model.Anomaly
import lk.coopfed.knoweb.till.core.model.CashMovementRecord
import lk.coopfed.knoweb.till.core.model.DeviceIdentity
import lk.coopfed.knoweb.till.core.model.IssuedReceipt
import lk.coopfed.knoweb.till.core.model.OutboxEntry
import lk.coopfed.knoweb.till.core.model.ParkedSaleRecord
import lk.coopfed.knoweb.till.core.model.SessionRecord
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.money.Qty
import lk.coopfed.knoweb.till.core.port.Central
import lk.coopfed.knoweb.till.core.port.PinVerifier
import lk.coopfed.knoweb.till.core.port.SignatureVerifier
import lk.coopfed.knoweb.till.core.port.TillClock
import lk.coopfed.knoweb.till.core.port.TillStore
import lk.coopfed.knoweb.till.core.port.UploadAnswer
import lk.coopfed.knoweb.till.core.receipt.MonoBitmap
import lk.coopfed.knoweb.till.core.shop.GrnLineInput
import lk.coopfed.knoweb.till.core.shop.GrnOperationInput
import lk.coopfed.knoweb.till.core.shop.RepackOperationInput
import lk.coopfed.knoweb.till.core.shop.ShopAuditEvent
import lk.coopfed.knoweb.till.core.shop.ShopDocumentLine
import lk.coopfed.knoweb.till.core.shop.ShopOperationBundle
import lk.coopfed.knoweb.till.core.shop.ShopStateHistory
import lk.coopfed.knoweb.till.core.shop.ShopStockMovement
import lk.coopfed.knoweb.till.core.shop.StockCountLineInput
import lk.coopfed.knoweb.till.core.shop.StockCountOperationInput
import lk.coopfed.knoweb.till.core.shop.StockTransferOperationInput
import lk.coopfed.knoweb.till.core.shop.TransferLineInput
import lk.coopfed.knoweb.till.core.shop.WriteOffLineInput
import lk.coopfed.knoweb.till.core.shop.WriteOffOperationInput
import lk.coopfed.knoweb.till.core.snapshot.SnapshotRow
import lk.coopfed.knoweb.till.core.snapshot.SnapshotState
import lk.coopfed.knoweb.till.core.snapshot.SnapshotVerifier
import lk.coopfed.knoweb.till.peripherals.SimulatorPrinter

class ShopManagementControllerTest {

    private class TestStore(var snapshot: SnapshotState = SnapshotState.EMPTY) : TillStore {
        val settings = mutableMapOf<String, String>()
        val outbox = mutableListOf<OutboxEntry>()
        val shopBundles = mutableListOf<ShopOperationBundle>()
        var session: SessionRecord? = null

        override fun <T> transaction(block: () -> T): T = block()
        override fun setting(key: String): String? = settings[key]
        override fun putSetting(key: String, value: String) { settings[key] = value }
        override fun removeSetting(key: String) { settings.remove(key) }
        override fun loadSnapshot(): SnapshotState = snapshot
        override fun saveSnapshot(state: SnapshotState) { snapshot = state }
        override fun appendOutbox(entry: OutboxEntry) { outbox.add(entry) }
        override fun pendingOutbox(limit: Int): List<OutboxEntry> = outbox
        override fun pendingOutboxOfTypes(eventTypes: Set<String>): List<OutboxEntry> = outbox.filter { it.eventType in eventTypes }
        override fun pendingCount(): Long = outbox.size.toLong()
        override fun acknowledgeUpTo(deviceSeq: Long, atMillis: Long) {}
        override fun purgeAcknowledged(beforeMillis: Long): Long = 0L
        override fun outboxHolds(deviceSeq: Long): Boolean = false
        override fun unacknowledgeFrom(deviceSeq: Long) {}
        override fun maxOutboxSeq(): Long? = outbox.maxOfOrNull { it.deviceSeq }
        override fun saveSession(session: SessionRecord) { this.session = session }
        override fun openSession(): SessionRecord? = session
        override fun session(sessionId: String): SessionRecord? = session
        override fun saveCashMovement(movement: CashMovementRecord) {}
        override fun cashMovementsOfSession(sessionId: String): List<CashMovementRecord> = emptyList()
        override fun saveReceipt(receipt: IssuedReceipt) {}
        override fun receiptsOfSession(sessionId: String): List<IssuedReceipt> = emptyList()
        override fun maxReceiptNumber(): Long? = null
        override fun saveCustomerPayment(payment: lk.coopfed.knoweb.till.core.model.CustomerPaymentRecord) {}
        override fun customerPayment(documentId: String): lk.coopfed.knoweb.till.core.model.CustomerPaymentRecord? = null
        override fun customerPaymentsOfSession(sessionId: String): List<lk.coopfed.knoweb.till.core.model.CustomerPaymentRecord> = emptyList()
        override fun maxCustomerPaymentNumber(): Long? = null
        override fun saveParkedSale(sale: ParkedSaleRecord) {}
        override fun parkedSale(id: String): ParkedSaleRecord? = null
        override fun parkedSalesOfSession(sessionId: String): List<ParkedSaleRecord> = emptyList()
        override fun deleteParkedSale(id: String) {}
        override fun addAnomaly(anomaly: Anomaly) {}
        override fun anomalies(limit: Int): List<Anomaly> = emptyList()
        override fun unseenAnomalyCount(): Long = 0L
        override fun markAnomaliesSeen() {}
        override fun quarantinedAmong(deviceSeqs: Collection<Long>): Long = 0L
        override fun saveShopOperation(bundle: ShopOperationBundle) { shopBundles.add(bundle) }
        override fun documentLines(documentId: String): List<ShopDocumentLine> =
            shopBundles.firstOrNull { it.document.documentId == documentId }?.lines ?: emptyList()
        override fun stateHistoryOf(documentId: String): List<ShopStateHistory> = emptyList()
        override fun stockMovementsOf(documentId: String): List<ShopStockMovement> = emptyList()
        override fun auditEventsOf(documentId: String): List<ShopAuditEvent> = emptyList()
    }

    private fun createController(
        primaryTill: Boolean = true,
        permissions: List<String> = TillPolicy.SHOP_MGMT_PERMISSIONS.toList() + TillPolicy.RECEIPT_ISSUE_PERMISSION,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    ): Pair<TillController, TestStore> = runBlocking {
        val skuRow = SnapshotRow(
            "sku", "sku-rice", null,
            buildJsonObject {
                put("sku_code", "RICE")
                put("status", "ACTIVE")
                put("short_name_en", "Rice 5kg")
                put("base_uom_code", "EA")
                put("sold_by_weight", false)
                putJsonArray("barcodes") { add(buildJsonObject { put("barcode", "4790000000013") }) }
            },
        )
        val operatorRow = SnapshotRow(
            "operator", "op-1", null,
            buildJsonObject {
                put("display_name", "Test Operator")
                put("language", "en")
                put("pin_hash", "pin:1234")
                putJsonArray("permissions") { permissions.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
            },
        )
        val locationRow = SnapshotRow(
            "location", "loc-1", null,
            buildJsonObject {
                put("location_code", "S01")
                put("name_en", "Test Shop")
            },
        )
        val priceRow = SnapshotRow(
            "price", "p-rice", null,
            buildJsonObject {
                put("sku_id", "sku-rice")
                put("unit_price", "1250.00")
            },
        )
        val snapshot = SnapshotState(
            1,
            mapOf(
                "sku" to mapOf("sku-rice" to skuRow),
                "operator" to mapOf("op-1" to operatorRow),
                "location" to mapOf("loc-1" to locationRow),
                "price" to mapOf("p-rice" to priceRow),
            ),
            emptyList(),
        )

        val store = TestStore(snapshot)
        val enrolJson = buildJsonObject {
            put("device_id", "0190f0de-0000-7000-8000-0000000c0001")
            put("owner_entity_id", "0190f0de-0000-7000-8000-0000000000e3")
            put("location_id", "loc-1")
            put("till_position_id", "0190f0de-0000-7000-8000-0000000d0002")
            put("position_no", 1)
            put("primary_till", primaryTill)
            put("next_device_seq", 1)
            putJsonObject("credential") {
                put("client_id", "device-test")
                put("client_secret", "not-a-secret")
                put("token_endpoint", "http://localhost/token")
            }
            putJsonArray("series") {
                add(buildJsonObject {
                    put("series_id", "0190f0de-0000-7000-8000-0000000e0001")
                    put("doc_type_code", "RCT")
                    put("scope", "TILL_POSITION")
                    put("prefix", "S01-T1")
                    put("next_number", 1)
                })
            }
            putJsonObject("snapshot") { put("version", 0); put("full_snapshot_required", true) }
            putJsonObject("signing_key") { put("key_id", "k1"); put("algorithm", "Ed25519"); put("public_key", "key") }
        }

        val central = object : Central {
            override fun identify(device: DeviceIdentity) {}
            override suspend fun enrol(serverUrl: String, deviceId: String, code: String, hardwareSerial: String, appVersion: String): JsonObject = enrolJson
            override suspend fun snapshot(since: Long): JsonObject = JsonObject(emptyMap())
            override suspend fun upload(batch: JsonObject): UploadAnswer = UploadAnswer.Acknowledged(0, 0, null)
            override suspend fun heartbeat(report: JsonObject): JsonObject = JsonObject(emptyMap())
        }

        var nextId = 0L
        val service = TillService(
            store = store,
            central = central,
            verifier = SnapshotVerifier(SignatureVerifier { _, _, _ -> true }),
            pins = PinVerifier { pin, hash -> hash == "pin:$pin" },
            clock = object : TillClock {
                override fun now() = kotlin.time.Instant.fromEpochMilliseconds(1732521600000L)
                override val zone = TimeZone.of("Asia/Colombo")
                override fun elapsedMillis(): Long = 1000
            },
            ids = object : IdGenerator {
                override fun next(): String = "0190f0de-0000-7000-8000-" + (++nextId).toString().padStart(12, '0')
            },
            appVersion = "0.1.0",
            localPrices = mapOf("sku-rice" to Money.parse("1250.00")),
        )

        service.start()
        service.enrol("http://localhost:8080", "0190f0de-0000-7000-8000-0000000c0001", "CODE", "DESKTOP-T1")
        service.signIn(service.catalogue.operators.first(), "1234")
        service.openSession(Money.parse("1000.00"))

        val controller = TillController(
            service = service,
            printer = SimulatorPrinter(),
            rasteriser = { _, _ -> MonoBitmap(1, 1) },
            scope = scope,
            zone = TimeZone.of("Asia/Colombo"),
            initialScreen = Screen.SELL,
        )
        controller to store
    }

    @Test
    fun enterAndExitShopManagement_transitionsScreens() = runBlocking {
        val (c, _) = createController(primaryTill = true)

        assertEquals(Screen.SELL, c.screen)
        assertTrue(c.canEnterShopManagement)
        assertTrue(c.isPrimaryTill)
        assertEquals(TillService.MODE_SALES, c.currentMode)

        // Enter shop management
        c.enterShopManagement()
        assertEquals(Screen.SHOP_MGMT_HOME, c.screen)
        assertEquals(TillService.MODE_SHOP_MGMT, c.currentMode)

        // Exit shop management
        c.exitShopManagement()
        assertEquals(Screen.SELL, c.screen)
        assertEquals(TillService.MODE_SALES, c.currentMode)
    }

    @Test
    fun enterShopManagement_refusesIfBasketHasItems() = runBlocking {
        val (c, _) = createController(primaryTill = true)

        // Scan an item into basket
        c.scan("4790000000013")
        assertTrue(c.lines.isNotEmpty())

        // Attempt to enter shop management
        c.enterShopManagement()
        // Controller sets message and keeps screen SELL
        assertEquals(Screen.SELL, c.screen)
        assertTrue(c.message?.contains("Park or clear the current sale") == true)
    }

    @Test
    fun shopManagementScreenNavigation() = runBlocking {
        val (c, _) = createController(primaryTill = true)
        c.enterShopManagement()

        c.openShopCountScreen()
        assertEquals(Screen.SHOP_COUNT, c.screen)

        c.backToShopMgmtHome()
        assertEquals(Screen.SHOP_MGMT_HOME, c.screen)

        c.openShopWriteOffScreen()
        assertEquals(Screen.SHOP_WRITEOFF, c.screen)

        c.backToShopMgmtHome()
        assertEquals(Screen.SHOP_MGMT_HOME, c.screen)

        c.openShopRepackScreen()
        assertEquals(Screen.SHOP_REPACK, c.screen)

        c.backToShopMgmtHome()
        assertEquals(Screen.SHOP_MGMT_HOME, c.screen)

        c.openShopTransferScreen()
        assertEquals(Screen.SHOP_TRANSFER, c.screen)

        c.backToShopMgmtHome()
        assertEquals(Screen.SHOP_MGMT_HOME, c.screen)
    }

    @Test
    fun secondaryTill_flagsPrimaryTillFalseAndBlocksOperations() = runBlocking {
        val (c, _) = createController(primaryTill = false)

        assertFalse(c.isPrimaryTill)
        c.enterShopManagement()

        var doneCalled = false
        c.submitStockCount(
            StockCountOperationInput(
                lines = listOf(
                    StockCountLineInput(skuId = "sku-rice", uomCode = "EA", countedQty = Qty.of(10)),
                ),
            ),
        ) { doneCalled = true }

        assertFalse(doneCalled)
        assertTrue(c.message?.contains("secondary till") == true)
    }

    @Test
    fun primaryTill_submitsOperationsSuccessfully() = runBlocking {
        val (c, store) = createController(primaryTill = true)
        c.enterShopManagement()

        var doneCount = false
        c.submitStockCount(
            StockCountOperationInput(
                lines = listOf(
                    StockCountLineInput(skuId = "sku-rice", uomCode = "EA", countedQty = Qty.of(10)),
                ),
            ),
        ) { doneCount = true }
        assertTrue(doneCount)
        assertTrue(c.message?.contains("Stock count recorded") == true)

        var doneWriteOff = false
        c.submitWriteOff(
            WriteOffOperationInput(
                category = "DAMAGED",
                reason = "Damaged during handling",
                lines = listOf(
                    WriteOffLineInput(
                        skuId = "sku-rice",
                        uomCode = "EA",
                        qty = Qty.of(1),
                        unitCost = Money.parse("1250.00"),
                        lossCategory = "DAMAGED",
                    ),
                ),
            ),
        ) { doneWriteOff = true }
        assertTrue(doneWriteOff)
        assertTrue(c.message?.contains("Write-off requested") == true)

        var doneRepack = false
        c.submitRepack(
            RepackOperationInput(
                recipeId = "rec-1",
                inputLotIds = listOf("lot-1"),
                outputSkuId = "sku-rice",
                outputUom = "EA",
                actualOutputQty = Qty.of(5),
            ),
        ) { doneRepack = true }
        assertTrue(doneRepack)
        assertTrue(c.message?.contains("Repack executed") == true)

        var doneTransfer = false
        c.submitStockTransfer(
            StockTransferOperationInput(
                destinationLocationId = "loc-dest-1",
                lines = listOf(
                    TransferLineInput(
                        skuId = "sku-rice",
                        uomCode = "EA",
                        qty = Qty.of(3),
                        unitCost = Money.parse("1250.00"),
                    ),
                ),
            ),
        ) { doneTransfer = true }
        assertTrue(doneTransfer)
        assertTrue(c.message?.contains("Stock transfer issued") == true)

        assertEquals(4, store.shopBundles.size)
    }

    @Test
    fun repackOperation_secondaryTill_refusesOperation() {
        runBlocking {
            val (c, _) = createController(primaryTill = false)
            c.enterShopManagement()

            var doneRepack = false
            c.submitRepack(
                RepackOperationInput(
                    recipeId = "rec-1",
                    inputLotIds = listOf("lot-1"),
                    outputSkuId = "sku-rice",
                    outputUom = "EA",
                    actualOutputQty = Qty.of(5),
                ),
            ) { doneRepack = true }

            assertFalse(doneRepack)
            assertTrue(c.message?.contains("secondary till") == true)
        }
    }

    @Test
    fun repackOperation_domainRejectsZeroOrNegativeQuantity() {
        val testDevice = DeviceIdentity(
            serverUrl = "http://localhost:8080",
            deviceId = "0190f0de-0000-7000-8000-0000000c0001",
            hardwareSerial = "DESKTOP-T1",
            ownerEntityId = "0190f0de-0000-7000-8000-0000000000e3",
            locationId = "loc-1",
            tillPositionId = "0190f0de-0000-7000-8000-0000000d0002",
            positionNo = 1,
            primaryTill = true,
            clientId = "device-test",
            clientSecret = "not-a-secret",
            tokenEndpoint = "http://localhost/token",
            signingKeyId = "k1",
            signingPublicKey = "key",
            receiptSeriesId = "0190f0de-0000-7000-8000-0000000e0001",
            receiptPrefix = "S01-T1",
        )

        assertFailsWith<IllegalArgumentException> {
            lk.coopfed.knoweb.till.core.shop.ShopBundleBuilder.buildRepackBundle(
                device = testDevice,
                operatorUserId = "op-1",
                businessDate = kotlinx.datetime.LocalDate(2026, 11, 30),
                clockReading = lk.coopfed.knoweb.till.core.model.ClockReading(
                    occurredAt = kotlin.time.Instant.fromEpochMilliseconds(1732521600000L),
                    rawInstant = kotlin.time.Instant.fromEpochMilliseconds(1732521600000L),
                    clockOffsetMs = null,
                    offlineTimed = true,
                ),
                zone = TimeZone.of("Asia/Colombo"),
                input = RepackOperationInput(
                    recipeId = "rec-1",
                    inputLotIds = listOf("lot-1"),
                    outputSkuId = "sku-rice",
                    outputUom = "EA",
                    actualOutputQty = Qty.ZERO,
                ),
                docNumber = 1L,
                deviceSeq = 1L,
            )
        }
    }

    @Test
    fun grnScreenNavigationAndSubmission_primaryAndSecondaryAndDuplicateGuard() = runBlocking {
        val (primary, store) = createController(primaryTill = true)
        primary.enterShopManagement()
        primary.openShopGrnScreen()
        assertEquals(Screen.SHOP_GRN, primary.screen)

        val opId = primary.newGrnDraftOperationId()
        var confirmedDocNo: String? = null
        val input = GrnOperationInput(
            deliveryNoteNo = "DN-1001",
            supplierRef = "SUP-MILL-01",
            lines = listOf(
                GrnLineInput(
                    skuId = "sku-rice",
                    batchNo = "B-001",
                    uomCode = "EA",
                    expectedQty = Qty.of(10),
                    receivedQty = Qty.of(8),
                    damagedQty = Qty.of(1),
                    unitCost = Money.parse("1100.00"),
                    expiryDate = kotlinx.datetime.LocalDate(2027, 1, 15),
                    printedMrp = Money.parse("1250.00"),
                ),
            ),
        )
        primary.submitGrn(input, operationId = opId) { bundle ->
            assertEquals("GRN", bundle.document.docTypeCode)
            confirmedDocNo = bundle.document.docNumberDisplay
        }
        val docNo = requireNotNull(confirmedDocNo)
        assertTrue(docNo.isNotBlank())
        assertTrue(primary.message?.contains("GRN confirmed: $docNo") == true)
        assertEquals(1, store.shopBundles.size)

        // Re-submitting with the same operationId is refused without adding a duplicate bundle
        var duplicateDone = false
        primary.submitGrn(input, operationId = opId) { duplicateDone = true }
        assertFalse(duplicateDone)
        assertTrue(primary.messageIsError)
        assertEquals(1, store.shopBundles.size)

        // Active basket guard blocks submitGrn
        primary.exitShopManagement()
        primary.scan("4790000000013")
        assertTrue(primary.lines.isNotEmpty())
        var basketDone = false
        primary.submitGrn(input, operationId = primary.newGrnDraftOperationId()) { basketDone = true }
        assertFalse(basketDone)
        assertTrue(primary.message?.contains("current sale") == true)

        // Secondary till refuses submitGrn
        val (secondary, secStore) = createController(primaryTill = false)
        secondary.enterShopManagement()
        secondary.openShopGrnScreen()
        assertEquals(Screen.SHOP_GRN, secondary.screen)
        var secDone = false
        secondary.submitGrn(input, operationId = secondary.newGrnDraftOperationId()) { secDone = true }
        assertFalse(secDone)
        assertTrue(secondary.message?.contains("secondary till") == true)
        assertEquals(0, secStore.shopBundles.size)
    }

    @Test
    fun rapidLockAndUnlockWithDefaultDispatcher_neverLeavesScreenLocked() = runBlocking {
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Default)
        val (c, _) = createController(primaryTill = true, scope = scope)
        try {
            c.start()
            val startMark = TimeSource.Monotonic.markNow()
            while ((c.busy || c.screen != Screen.SIGN_IN) && startMark.elapsedNow() < 5.seconds) {
                kotlinx.coroutines.delay(5)
            }
            c.signIn(c.operators.first(), "1234")
            val signInMark = TimeSource.Monotonic.markNow()
            while ((c.busy || c.screen != Screen.SELL) && signInMark.elapsedNow() < 5.seconds) {
                kotlinx.coroutines.delay(5)
            }
            assertEquals(Screen.SELL, c.screen)

            repeat(300) { iter ->
                c.lock()
                val lockMark = TimeSource.Monotonic.markNow()
                while (c.screen != Screen.LOCKED && lockMark.elapsedNow() < 2.seconds) {
                    kotlinx.coroutines.delay(1)
                }
                assertEquals(Screen.LOCKED, c.screen, "expected LOCKED at iter $iter")

                c.unlock("1234")
                val unlockMark = TimeSource.Monotonic.markNow()
                while ((c.busy || c.message != "Till unlocked") && unlockMark.elapsedNow() < 2.seconds) {
                    kotlinx.coroutines.delay(1)
                }
                // Let any in-flight watchStatus collector emission settle.
                kotlinx.coroutines.delay(2)
                assertEquals(
                    Screen.SELL,
                    c.screen,
                    "screen stuck at ${c.screen} (screenBeforeLock=${c.screenBeforeLock}) after unlock at iter $iter",
                )
            }
        } finally {
            job.cancel()
        }
    }

    @Test
    fun stopCancelsBackgroundLoops_allowingCleanRestart() = runBlocking {
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Default)
        val (c, _) = createController(primaryTill = true, scope = scope)
        try {
            c.start()
            val startMark = TimeSource.Monotonic.markNow()
            while ((c.busy || c.screen != Screen.SIGN_IN) && startMark.elapsedNow() < 5.seconds) {
                kotlinx.coroutines.delay(5)
            }
            c.signIn(c.operators.first(), "1234")
            val signInMark = TimeSource.Monotonic.markNow()
            while ((c.busy || c.screen != Screen.SELL) && signInMark.elapsedNow() < 5.seconds) {
                kotlinx.coroutines.delay(5)
            }
            assertTrue(job.children.any { it.isActive }, "expected active background jobs after start/signIn")

            c.stop()
            val stopMark = TimeSource.Monotonic.markNow()
            while (job.children.any { it.isActive } && stopMark.elapsedNow() < 2.seconds) {
                kotlinx.coroutines.delay(5)
            }
            assertTrue(job.children.none { it.isActive }, "expected stop() to cancel all background loops")

            // Restarting after dispose re-establishes watchers and restores idle/lock flow.
            c.start()
            val restartMark = TimeSource.Monotonic.markNow()
            while ((c.busy || job.children.none { it.isActive }) && restartMark.elapsedNow() < 5.seconds) {
                kotlinx.coroutines.delay(5)
            }
            assertTrue(job.children.any { it.isActive }, "expected restart after stop() to relaunch loops")
        } finally {
            c.stop()
            job.cancel()
        }
    }
}
