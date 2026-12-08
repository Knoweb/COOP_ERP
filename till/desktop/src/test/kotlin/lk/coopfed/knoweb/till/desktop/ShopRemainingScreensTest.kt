package lk.coopfed.knoweb.till.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import lk.coopfed.knoweb.till.core.TillPolicy
import lk.coopfed.knoweb.till.core.TillService
import lk.coopfed.knoweb.till.core.id.UuidV7
import lk.coopfed.knoweb.till.core.model.Anomaly
import lk.coopfed.knoweb.till.core.model.DeviceIdentity
import lk.coopfed.knoweb.till.core.port.Central
import lk.coopfed.knoweb.till.core.port.CentralUnreachable
import lk.coopfed.knoweb.till.core.port.TillClock
import lk.coopfed.knoweb.till.core.port.UploadAnswer
import lk.coopfed.knoweb.till.core.snapshot.SnapshotRow
import lk.coopfed.knoweb.till.core.snapshot.SnapshotState
import lk.coopfed.knoweb.till.core.snapshot.SnapshotVerifier
import lk.coopfed.knoweb.till.db.EncryptedJvmDatabase
import lk.coopfed.knoweb.till.db.SqlTillStore
import lk.coopfed.knoweb.till.peripherals.jvm.PreviewFolderPrinter
import lk.coopfed.knoweb.till.render.SkiaReceiptRasteriser
import lk.coopfed.knoweb.till.sync.JdkEd25519Verifier
import lk.coopfed.knoweb.till.ui.Screen
import lk.coopfed.knoweb.till.ui.TillApp
import lk.coopfed.knoweb.till.ui.TillController
import lk.coopfed.knoweb.till.ui.TillTheme

@OptIn(ExperimentalTestApi::class)
class ShopRemainingScreensTest {

    private val shots = File("build/ui-screens").apply { mkdirs() }

    private data class ShopFixture(
        val controller: TillController,
        val store: SqlTillStore,
        val scope: CoroutineScope,
        val driver: AutoCloseable,
    ) : AutoCloseable {
        override fun close() {
            controller.stop()
            scope.cancel()
            driver.close()
        }
    }

    private fun setupShopFixture(
        primaryTill: Boolean = true,
        positionNo: Int = if (primaryTill) 1 else 2,
        offlineMode: Boolean = false,
        extraSkuCount: Int = 10,
        includeExpectedDrops: Boolean = false,
    ): ShopFixture {
        val home = Files.createTempDirectory("till-shop-remaining-ui")
        val driver = EncryptedJvmDatabase.open(home.resolve("till.db"), "4c".repeat(32))
        val store = SqlTillStore(driver)
        val zone = TimeZone.of("Asia/Colombo")
        val central = RemainingTestCentral(primaryTill = primaryTill, positionNo = positionNo, offline = offlineMode)
        val service = TillService(
            store,
            central,
            SnapshotVerifier(JdkEd25519Verifier),
            { pin, encodedHash -> encodedHash == "pin:$pin" },
            object : TillClock {
                override fun now() = Clock.System.now()
                override val zone = zone
            },
            UuidV7({ System.currentTimeMillis() }),
            "0.1.0",
            trialCashierAllowed = false,
        )

        val rows = mutableListOf(
            SnapshotRow(
                "location",
                "0190f0de-0000-7000-8000-000000000132",
                null,
                buildJsonObject {
                    put("location_code", "M101-S01")
                    put("name_en", "Kuliyapitiya City Shop")
                    put("language", "en")
                },
            ),
            SnapshotRow(
                "operator",
                "op-manager",
                null,
                buildJsonObject {
                    put("display_name", "Nimali Jayawardena")
                    put("language", "en")
                    put("pin_hash", "pin:1234")
                    putJsonArray("permissions") {
                        add(JsonPrimitive(TillPolicy.RECEIPT_ISSUE_PERMISSION))
                        add(JsonPrimitive(TillPolicy.WRITEOFF_REQUEST_PERMISSION))
                        add(JsonPrimitive(TillPolicy.REPACK_EXECUTE_PERMISSION))
                        add(JsonPrimitive(TillPolicy.TRANSFER_ISSUE_PERMISSION))
                        add(JsonPrimitive(TillPolicy.GRN_CONFIRM_PERMISSION))
                    }
                },
            ),
            skuRow(
                skuId = "0190f0de-0000-7000-8000-0000000a0001",
                skuCode = "RICE",
                name = "Samba Rice 5kg",
                uom = "EA",
                barcode = "4790000000013",
                batchTracked = true,
                expiryTracked = true,
                hasPrintedMrp = true,
            ),
            skuRow(
                skuId = "0190f0de-0000-7000-8000-0000000a0003",
                skuCode = "SUGR",
                name = "White Sugar 1kg",
                uom = "KG",
                barcode = "4790000000037",
            ),
            SnapshotRow(
                "price",
                "p-rice",
                null,
                buildJsonObject {
                    put("sku_id", "0190f0de-0000-7000-8000-0000000a0001")
                    put("unit_price", "1250.00")
                },
            ),
            SnapshotRow(
                "price",
                "p-sugr",
                null,
                buildJsonObject {
                    put("sku_id", "0190f0de-0000-7000-8000-0000000a0003")
                    put("unit_price", "250.00")
                },
            ),
        )

        if (includeExpectedDrops) {
            rows += SnapshotRow(
                "expected_drop",
                "0190f0de-0000-7000-8000-00000000d001",
                null,
                buildJsonObject {
                    put("dn_number", "DN-2026-0912")
                    put("seller_entity_id", "0190f0de-0000-7000-8000-000000000501")
                    put("seller_name", "COOPFED Regional Depot")
                    put("delivery_document_id", "0190f0de-0000-7000-8000-00000000d901")
                    putJsonArray("lines") {
                        add(
                            buildJsonObject {
                                put("sku_id", "0190f0de-0000-7000-8000-0000000a0003")
                                put("uom_code", "KG")
                                put("dispatched_qty", "25.000")
                            },
                        )
                    }
                },
            )
        }

        for (i in 1..extraSkuCount) {
            val suffix = i.toString().padStart(2, '0')
            val skuId = "0190f0de-0000-7000-8000-0000000b00$suffix"
            rows += skuRow(
                skuId = skuId,
                skuCode = "ITEM$suffix",
                name = "Cooperative Stock Item $suffix",
                uom = if (i % 3 == 0) "KG" else "EA",
                barcode = "47900000010$suffix",
            )
            rows += SnapshotRow(
                "price",
                "p-item-$suffix",
                null,
                buildJsonObject {
                    put("sku_id", skuId)
                    put("unit_price", "${100 + i * 10}.00")
                },
            )
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = TillController(
            service,
            PreviewFolderPrinter(home.resolve("prints")),
            SkiaReceiptRasteriser(),
            scope,
            zone,
            syncEveryMillis = 3_600_000,
        )

        runBlocking {
            service.enrol("http://localhost:8080", "0190f0de-0000-7000-8000-0000000c0001", "TESTCODE", "DESKTOP-T$positionNo")
            store.saveSnapshot(
                SnapshotState(1L, rows.groupBy { it.table }.mapValues { (_, list) -> list.associateBy { it.rowId } }, emptyList()),
            )
            service.start()
        }
        controller.start()
        return ShopFixture(controller, store, scope, driver)
    }

    private fun skuRow(
        skuId: String,
        skuCode: String,
        name: String,
        uom: String,
        barcode: String,
        batchTracked: Boolean = false,
        expiryTracked: Boolean = false,
        hasPrintedMrp: Boolean = false,
    ) = SnapshotRow(
        "sku",
        skuId,
        null,
        buildJsonObject {
            put("sku_code", skuCode)
            put("status", "ACTIVE")
            put("short_name_en", name)
            put("base_uom_code", uom)
            put("sold_by_weight", uom == "KG")
            put("batch_tracked", batchTracked)
            put("expiry_tracked", expiryTracked)
            put("has_printed_mrp", hasPrintedMrp)
            putJsonArray("barcodes") { add(buildJsonObject { put("barcode", barcode) }) }
        },
    )

    private fun androidx.compose.ui.test.ComposeUiTest.enterShopManagement(
        controller: TillController,
        syncFirst: Boolean = false,
    ) {
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.SIGN_IN && !controller.busy }
        controller.signIn(controller.operators.single(), "1234")
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.OPEN_SESSION && !controller.busy }
        controller.openSession("2000.00")
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.SELL && !controller.busy }
        if (syncFirst) {
            controller.syncNow()
            waitUntil(timeoutMillis = 10_000) { !controller.busy }
        }
        controller.enterShopManagement()
        waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_MGMT_HOME && !controller.busy }
    }

    private fun runShopUi(
        width: Int,
        height: Int,
        primaryTill: Boolean = true,
        offlineMode: Boolean = false,
        includeExpectedDrops: Boolean = false,
        syncFirst: Boolean = false,
        block: androidx.compose.ui.test.ComposeUiTest.(TillController, SqlTillStore) -> Unit,
    ) {
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = width, height = height) {
            setupShopFixture(
                primaryTill = primaryTill,
                offlineMode = offlineMode,
                includeExpectedDrops = includeExpectedDrops,
            ).use { fixture ->
                setContent { TillTheme { TillApp(fixture.controller) } }
                enterShopManagement(fixture.controller, syncFirst = syncFirst)
                block(fixture.controller, fixture.store)
            }
        }
    }

    @Test
    fun writeOff_primaryWorkflowValidationScrollingAndSubmission() {
        runShopUi(width = 1366, height = 768, primaryTill = true) { controller, store ->
            controller.openShopWriteOffScreen()
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Write-off Details & Item Entry")).fetchSemanticsNodes().isNotEmpty()
            }

            onNodeWithTag("writeoffWorkspaceWide").assertExists()
            onNodeWithText("Write-off Request").assertExists()
            onNodeWithText("WOF").assertExists()
            onNodeWithText("No items added yet").assertExists()
            onNodeWithTag("writeoff_submit_button").assertIsNotEnabled()

            // Category selection + mandatory reason + item/qty validation
            onNodeWithTag("writeoff_cat_EXPIRED").performClick()
            onNodeWithTag("writeoff_reason").performTextReplacement("Past expiry date")
            onNodeWithTag("writeoff_sku").performTextReplacement("MISSING_SKU")
            onNodeWithTag("writeoff_add_button").performClick()
            onNodeWithText("No catalogue item found for \"MISSING_SKU\".").assertExists()

            onNodeWithTag("writeoff_sku").performTextReplacement("RICE")
            onNodeWithTag("writeoff_qty").performTextReplacement("0")
            onNodeWithText("Quantity must be greater than zero (e.g. 1 or 2.5).").assertExists()

            // Add + remove + long list scroll
            onNodeWithTag("writeoff_qty").performTextReplacement("2")
            onNodeWithTag("writeoff_add_button").performClick()
            onNodeWithText("Total write-off items: 1").assertExists()

            onNodeWithTag("writeoff_sku").performTextReplacement("4790000000037")
            onNodeWithTag("writeoff_qty").performTextReplacement("1.5")
            onNodeWithTag("writeoff_add_button").performClick()
            onAllNodesWithText("Remove").onLast().performClick()
            onNodeWithText("Total write-off items: 1").assertExists()

            for (i in 1..10) {
                val suffix = i.toString().padStart(2, '0')
                onNodeWithTag("writeoff_sku").performTextReplacement("ITEM$suffix")
                onNodeWithTag("writeoff_qty").performTextReplacement("$i")
                onNodeWithTag("writeoff_add_button").performClick()
            }
            onNodeWithText("Total write-off items: 11").assertExists()
            onNodeWithTag("writeoffItemsList").performScrollToNode(hasText("Cooperative Stock Item 10"))
            onNodeWithText("Cooperative Stock Item 10").assertExists()

            // Submit persists writeoff.requested.v1
            onNodeWithTag("writeoff_submit_button").assertIsEnabled().performClick()
            waitUntil(timeoutMillis = 10_000) {
                !controller.busy &&
                    controller.screen == Screen.SHOP_MGMT_HOME &&
                    store.pendingOutbox(50).any { it.eventType == "writeoff.requested.v1" }
            }
        }
    }

    @Test
    fun writeOff_secondaryTillPreservesQueueAndBackNavigates() {
        runShopUi(width = 1366, height = 768, primaryTill = false, offlineMode = true, syncFirst = true) { controller, store ->
            val pendingBefore = store.pendingCount()
            assertFalse(controller.isPrimaryTill)

            controller.openShopWriteOffScreen()
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Write-off Details & Item Entry")).fetchSemanticsNodes().isNotEmpty()
            }

            onNodeWithText("Warning: This is a secondary till. Write-offs cannot be issued on this device.").assertExists()
            onNodeWithText("Primary Till required").assertExists()
            onNodeWithTag("writeoff_reason").performTextReplacement("Leaking packet")
            onNodeWithTag("writeoff_sku").performTextReplacement("SUGR")
            onNodeWithTag("writeoff_qty").performTextReplacement("3")
            onNodeWithTag("writeoff_add_button").performClick()
            onNodeWithTag("writeoff_submit_button").assertIsNotEnabled()

            onNode(hasText("Back") and hasClickAction()).performClick()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_MGMT_HOME }
            assertEquals(pendingBefore, store.pendingCount())
        }
    }

    @Test
    fun repack_primarySubmissionMatchedItemAndBackNavigation() {
        runShopUi(width = 1366, height = 768, primaryTill = true) { controller, store ->
            controller.openShopRepackScreen()
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Repack Summary")).fetchSemanticsNodes().isNotEmpty()
            }

            onNodeWithTag("repackWorkspaceWide").assertExists()
            onNodeWithText("Stock Repack").assertExists()
            onNodeWithText("RPK").assertExists()

            // Point output SKU at catalogue RICE UUID -> displays matched item
            onNodeWithTag("repack_output_sku_id").performTextReplacement("0190f0de-0000-7000-8000-0000000a0001")
            onNodeWithText("Matched SKU: RICE · Samba Rice 5kg").assertExists()
            onNodeWithTag("repack_output_qty").performTextReplacement("12.5")

            onNodeWithTag("repack_submit_button").assertIsEnabled().performClick()
            waitUntil(timeoutMillis = 10_000) {
                !controller.busy &&
                    controller.screen == Screen.SHOP_MGMT_HOME &&
                    store.pendingOutbox(50).any { it.eventType == "repack.executed.v1" }
            }

            // Back button works from RPK too
            controller.openShopRepackScreen()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_REPACK }
            onNode(hasText("Back") and hasClickAction()).performClick()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_MGMT_HOME }
        }
    }

    @Test
    fun transfer_primaryWorkflowValidationScrollingAndSecondaryRestrictions() {
        runShopUi(width = 1366, height = 768, primaryTill = true) { controller, store ->
            controller.openShopTransferScreen()
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Transfer Destination")).fetchSemanticsNodes().isNotEmpty()
            }

            onNodeWithTag("transferWorkspaceWide").assertExists()
            onNodeWithText("Stock Transfer").assertExists()
            onNodeWithText("XFR").assertExists()
            onNodeWithText("No transfer items added yet").assertExists()

            onNodeWithTag("transfer_dest_id").performTextReplacement("")
            onNodeWithText("Destination Location ID is required.").assertExists()
            onNodeWithTag("transfer_dest_id").performTextReplacement("0190f0de-0000-7000-8000-000000000255")
            onNodeWithTag("transfer_vehicle_no").performTextReplacement("WP-LK-4821")

            onNodeWithTag("transfer_sku").performTextReplacement("RICE")
            onNodeWithTag("transfer_qty").performTextReplacement("0")
            onNodeWithText("Transfer quantity must be greater than zero.").assertExists()

            for (i in 1..10) {
                val suffix = i.toString().padStart(2, '0')
                onNodeWithTag("transfer_sku").performTextReplacement("ITEM$suffix")
                onNodeWithTag("transfer_qty").performTextReplacement("$i")
                onNodeWithTag("transfer_add_button").performClick()
            }
            onNodeWithText("Transfer lines: 10").assertExists()
            onNodeWithTag("transferItemsList").performScrollToNode(hasText("Cooperative Stock Item 10"))
            onNodeWithText("Cooperative Stock Item 10").assertExists()

            onNodeWithTag("transfer_submit_button").assertIsEnabled().performClick()
            waitUntil(timeoutMillis = 10_000) {
                !controller.busy &&
                    controller.screen == Screen.SHOP_MGMT_HOME &&
                    store.pendingOutbox(50).any { it.eventType == "transfer.issued.v1" }
            }
        }

        // Secondary till restriction + offline preservation + Back navigation
        runShopUi(width = 1366, height = 768, primaryTill = false, offlineMode = true, syncFirst = true) { controller, store ->
            val pendingBefore = store.pendingCount()

            controller.openShopTransferScreen()
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Transfer Destination")).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithText("Warning: This is a secondary till. Stock transfers cannot be issued on this device.").assertExists()
            onNodeWithTag("transfer_sku").performTextReplacement("SUGR")
            onNodeWithTag("transfer_qty").performTextReplacement("4")
            onNodeWithTag("transfer_add_button").performClick()
            onNodeWithTag("transfer_submit_button").assertIsNotEnabled()

            onNode(hasText("Back") and hasClickAction()).performClick()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_MGMT_HOME }
            assertEquals(pendingBefore, store.pendingCount())
        }
    }

    @Test
    fun allFourScreens_adaptToNarrowWindowAsStackedLayouts() {
        runShopUi(width = 760, height = 720, primaryTill = true) { controller, _ ->
            controller.openShopWriteOffScreen()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_WRITEOFF }
            onNodeWithTag("writeoffWorkspaceStacked").assertExists()

            controller.backToShopMgmtHome()
            controller.openShopRepackScreen()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_REPACK }
            onNodeWithTag("repackWorkspaceStacked").assertExists()

            controller.backToShopMgmtHome()
            controller.openShopTransferScreen()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_TRANSFER }
            onNodeWithTag("transferWorkspaceStacked").assertExists()

            controller.backToShopMgmtHome()
            controller.openShopGrnScreen()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_GRN }
            onNodeWithTag("grnWorkspaceStacked").assertExists()
            onNodeWithTag("grn_review_button").performScrollTo().assertExists()
        }
    }

    @Test
    fun capturesVisualScreenshotsAcrossResolutionsForAllFourScreens() {
        // Run each screen in its own Compose test window so slow software rendering stays
        // well below runDesktopComposeUiTest's 1-minute per-block coroutine timeout.
        listOf(1280 to 720, 1366 to 768, 1536 to 864, 1920 to 1080).forEach { (w, h) ->
            // 1. WOF — empty & populated
            runShopUi(width = w, height = h, primaryTill = true, includeExpectedDrops = true) { controller, _ ->
                controller.openShopWriteOffScreen()
                waitUntil(timeoutMillis = 5_000) {
                    onAllNodes(hasText("Write-off Details & Item Entry")).fetchSemanticsNodes().isNotEmpty()
                }
                if (w == 1366) {
                    saveShot("shop-wof-empty-${w}x${h}.png")
                }
                onNodeWithTag("writeoff_cat_EXPIRED").performClick()
                onNodeWithTag("writeoff_reason").performTextReplacement("Storage moisture damage")
                onNodeWithTag("writeoff_sku").performTextReplacement("RICE")
                onNodeWithTag("writeoff_qty").performTextReplacement("2")
                onNodeWithTag("writeoff_add_button").performClick()
                onNodeWithTag("writeoff_sku").performTextReplacement("SUGR")
                onNodeWithTag("writeoff_qty").performTextReplacement("3.5")
                onNodeWithTag("writeoff_add_button").performClick()
                onNodeWithTag("writeoff_sku").performTextReplacement("ITEM01")
                onNodeWithTag("writeoff_qty").performTextReplacement("4")
                onNodeWithTag("writeoff_add_button").performClick()
                if (w in listOf(1280, 1366, 1920)) {
                    saveShot("shop-wof-populated-${w}x${h}.png")
                }
            }

            // 2. RPK — populated
            runShopUi(width = w, height = h, primaryTill = true, includeExpectedDrops = true) { controller, _ ->
                controller.openShopRepackScreen()
                waitUntil(timeoutMillis = 5_000) {
                    onAllNodes(hasText("Repack Summary")).fetchSemanticsNodes().isNotEmpty()
                }
                onNodeWithTag("repack_output_sku_id").performTextReplacement("0190f0de-0000-7000-8000-0000000a0001")
                onNodeWithTag("repack_output_qty").performTextReplacement("12.5")
                if (w in listOf(1280, 1366, 1920)) {
                    saveShot("shop-rpk-populated-${w}x${h}.png")
                }
            }

            // 3. XFR — empty & populated
            runShopUi(width = w, height = h, primaryTill = true, includeExpectedDrops = true) { controller, _ ->
                controller.openShopTransferScreen()
                waitUntil(timeoutMillis = 5_000) {
                    onAllNodes(hasText("Transfer Destination")).fetchSemanticsNodes().isNotEmpty()
                }
                if (w == 1366) {
                    saveShot("shop-xfr-empty-${w}x${h}.png")
                }
                onNodeWithTag("transfer_vehicle_no").performTextReplacement("WP-KA-9910")
                onNodeWithTag("transfer_sku").performTextReplacement("RICE")
                onNodeWithTag("transfer_qty").performTextReplacement("10")
                onNodeWithTag("transfer_add_button").performClick()
                onNodeWithTag("transfer_sku").performTextReplacement("SUGR")
                onNodeWithTag("transfer_qty").performTextReplacement("15")
                onNodeWithTag("transfer_add_button").performClick()
                onNodeWithTag("transfer_sku").performTextReplacement("ITEM02")
                onNodeWithTag("transfer_qty").performTextReplacement("6")
                onNodeWithTag("transfer_add_button").performClick()
                if (w in listOf(1280, 1366, 1920)) {
                    saveShot("shop-xfr-populated-${w}x${h}.png")
                }
            }

            // 4. GRN — empty, populated, and review step
            runShopUi(width = w, height = h, primaryTill = true, includeExpectedDrops = true) { controller, _ ->
                controller.openShopGrnScreen()
                waitUntil(timeoutMillis = 5_000) {
                    onAllNodes(hasText("Delivery Information")).fetchSemanticsNodes().isNotEmpty()
                }
                if (w == 1366) {
                    saveShot("shop-grn-empty-${w}x${h}.png")
                }
                onNodeWithTag("grn_dn_no").performTextReplacement("DN-2026-0912")
                onNodeWithTag("grn_supplier_ref").performTextReplacement("COOPFED Depot")
                onNodeWithTag("grn_sku").performTextReplacement("RICE")
                onNodeWithTag("grn_batch_no").performTextReplacement("B-2026-09")
                onNodeWithTag("grn_expiry").performTextReplacement("2027-06-30")
                onNodeWithTag("grn_expected_qty").performTextReplacement("10")
                onNodeWithTag("grn_received_qty").performTextReplacement("10")
                onNodeWithTag("grn_mrp").performTextReplacement("1250.00")
                onNodeWithTag("grn_unit_cost").performTextReplacement("1100.00")
                onNodeWithText("Add Line").performClick()

                onNodeWithTag("grn_sku").performTextReplacement("SUGR")
                onNodeWithTag("grn_expected_qty").performTextReplacement("10")
                onNodeWithTag("grn_received_qty").performTextReplacement("8")
                onNodeWithTag("grn_damaged_qty").performTextReplacement("1")
                onNodeWithTag("grn_unit_cost").performTextReplacement("210.00")
                onNodeWithText("Add Line").performClick()
                if (w in listOf(1280, 1366, 1920)) {
                    saveShot("shop-grn-populated-${w}x${h}.png")
                }

                if (w == 1366) {
                    onNodeWithTag("grn_review_button").performClick()
                    waitUntil(timeoutMillis = 5_000) {
                        onAllNodes(hasText("Confirm GRN")).fetchSemanticsNodes().isNotEmpty()
                    }
                    saveShot("shop-grn-review-${w}x${h}.png")
                }
            }
        }
    }

    @Test
    fun capturesSecondaryScreenshotsAtDesktopResolution() {
        // Secondary Till visual captures at 1366x768 for all 4 screens
        runShopUi(width = 1366, height = 768, primaryTill = false, offlineMode = true, syncFirst = true) { controller, _ ->
            controller.openShopWriteOffScreen()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_WRITEOFF }
            saveShot("shop-wof-secondary-1366x768.png")

            controller.backToShopMgmtHome()
            controller.openShopRepackScreen()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_REPACK }
            saveShot("shop-rpk-secondary-1366x768.png")

            controller.backToShopMgmtHome()
            controller.openShopTransferScreen()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_TRANSFER }
            saveShot("shop-xfr-secondary-1366x768.png")

            controller.backToShopMgmtHome()
            controller.openShopGrnScreen()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_GRN }
            saveShot("shop-grn-secondary-1366x768.png")
        }
    }

    @Test
    fun problemsDialog_displaysQuarantinedDetailsAndClosesOnSeen() {
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 1366, height = 768) {
            val (controller, store) = setupShopFixture(primaryTill = true)
            setContent { TillTheme { TillApp(controller) } }
            enterShopManagement(controller)

            val baseTime = 1796618100000L
            for (seq in 18L..20L) {
                store.addAnomaly(
                    Anomaly(
                        kind = Anomaly.QUARANTINED,
                        deviceSeq = seq,
                        eventId = "0190f0de-0000-7000-8000-0000000000$seq",
                        reason = "SCHEMA",
                        detail = "Central refused fact $seq (SCHEMA); it stands as issued at the till, the office must repair it at central",
                        notedAt = baseTime + seq * 1000L,
                    ),
                )
            }

            controller.showProblems()
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Problems for the office")).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithText("3 problems").assertExists()
            onNodeWithText("Central refused fact 20 (SCHEMA); it stands as issued at the till, the office must repair it at central").assertExists()
            saveShot("problems-dialog-1366x768.png")

            onNodeWithText("Seen").performClick()
            waitUntil(timeoutMillis = 5_000) { controller.problemsShown == null }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.saveShot(fileName: String) {
        ImageIO.write(
            onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(),
            "png",
            File(shots, fileName),
        )
    }

    private class RemainingTestCentral(
        private val primaryTill: Boolean,
        private val positionNo: Int,
        private val offline: Boolean,
    ) : Central {
        private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

        override suspend fun enrol(
            serverUrl: String,
            deviceId: String,
            code: String,
            hardwareSerial: String,
            appVersion: String,
        ): JsonObject = buildJsonObject {
            put("device_id", deviceId)
            put("owner_entity_id", "0190f0de-0000-7000-8000-0000000000e3")
            put("location_id", "0190f0de-0000-7000-8000-000000000132")
            put("till_position_id", "0190f0de-0000-7000-8000-0000000d000$positionNo")
            put("position_no", positionNo)
            put("primary_till", primaryTill)
            putJsonObject("credential") {
                put("client_id", "device-test")
                put("client_secret", "not-a-secret")
                put("token_endpoint", "http://localhost/token")
            }
            put("next_device_seq", 1)
            putJsonArray("series") {
                add(seriesRow("0190f0de-0000-7000-8000-0000000e000$positionNo", "RCT", "TILL_POSITION", "M101-S01-T$positionNo-RCT"))
                if (primaryTill) {
                    add(seriesRow("0190f0de-0000-7000-8000-0000000f0001", "CNT", "LOCATION", "M101-S01-CNT"))
                    add(seriesRow("0190f0de-0000-7000-8000-0000000f0002", "GRN", "LOCATION", "M101-S01-GRN"))
                    add(seriesRow("0190f0de-0000-7000-8000-0000000f0003", "WOF", "LOCATION", "M101-S01-WOF"))
                    add(seriesRow("0190f0de-0000-7000-8000-0000000f0004", "RPK", "LOCATION", "M101-S01-RPK"))
                    add(seriesRow("0190f0de-0000-7000-8000-0000000f0005", "XFR", "LOCATION", "M101-S01-XFR"))
                }
            }
            putJsonObject("snapshot") { put("version", 0); put("full_snapshot_required", true) }
            putJsonObject("signing_key") {
                put("key_id", "test")
                put("algorithm", "Ed25519")
                put("public_key", Base64.getEncoder().encodeToString(keys.public.encoded))
            }
        }

        private fun seriesRow(id: String, docType: String, scope: String, prefix: String) = buildJsonObject {
            put("series_id", id)
            put("doc_type_code", docType)
            put("scope", scope)
            put("prefix", prefix)
            put("next_number", 1)
        }

        override fun identify(device: DeviceIdentity) {}
        override suspend fun snapshot(since: Long): JsonObject = buildJsonObject { }
        override suspend fun upload(batch: JsonObject): UploadAnswer {
            if (offline) throw CentralUnreachable("Simulated offline network")
            return UploadAnswer.Acknowledged(0, 0, null)
        }
        override suspend fun heartbeat(report: JsonObject): JsonObject = buildJsonObject { }
    }
}
