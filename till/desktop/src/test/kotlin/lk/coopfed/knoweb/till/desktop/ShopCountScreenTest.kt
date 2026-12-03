package lk.coopfed.knoweb.till.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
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
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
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
class ShopCountScreenTest {

    private val shots = File("build/ui-screens").apply { mkdirs() }

    private fun setupCountFixture(
        primaryTill: Boolean = true,
        positionNo: Int = if (primaryTill) 1 else 2,
        offlineMode: Boolean = false,
        extraSkuCount: Int = 12,
    ): Pair<TillController, SqlTillStore> {
        val home = Files.createTempDirectory("till-shop-count-ui")
        val driver = EncryptedJvmDatabase.open(home.resolve("till.db"), "3b".repeat(32))
        val store = SqlTillStore(driver)
        val zone = TimeZone.of("Asia/Colombo")
        val central = CountTestCentral(primaryTill = primaryTill, positionNo = positionNo, offline = offlineMode)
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
                        add(JsonPrimitive(TillPolicy.COUNT_RECORD_PERMISSION))
                    }
                },
            ),
            skuRow(
                skuId = "0190f0de-0000-7000-8000-0000000a0001",
                skuCode = "RICE",
                name = "Samba Rice 5kg",
                uom = "EA",
                barcode = "4790000000013",
            ),
            skuRow(
                skuId = "0190f0de-0000-7000-8000-0000000a0003",
                skuCode = "SUGR",
                name = "White Sugar 1kg",
                uom = "KG",
                barcode = "4790000000037",
            ),
        )

        for (i in 1..extraSkuCount) {
            val suffix = i.toString().padStart(2, '0')
            rows += skuRow(
                skuId = "0190f0de-0000-7000-8000-0000000b00$suffix",
                skuCode = "ITEM$suffix",
                name = "Cooperative Stock Item $suffix",
                uom = if (i % 3 == 0) "KG" else "EA",
                barcode = "47900000010$suffix",
            )
        }

        val controller = TillController(
            service,
            PreviewFolderPrinter(home.resolve("prints")),
            SkiaReceiptRasteriser(),
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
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
        return controller to store
    }

    private fun skuRow(
        skuId: String,
        skuCode: String,
        name: String,
        uom: String,
        barcode: String,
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
            putJsonArray("barcodes") { add(buildJsonObject { put("barcode", barcode) }) }
        },
    )

    private fun androidx.compose.ui.test.ComposeUiTest.openStockCountScreen(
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
        controller.openShopCountScreen()
        waitUntil(timeoutMillis = 5_000) {
            controller.screen == Screen.SHOP_COUNT &&
                onAllNodes(hasText("Add Item to Count")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.addItem(code: String, qty: String) {
        onNodeWithTag("count_sku").performScrollTo().performTextReplacement(code)
        onNodeWithTag("count_qty").performScrollTo().performTextReplacement(qty)
        onNodeWithTag("count_add_button").performScrollTo().performClick()
    }

    @Test
    fun primaryTill_validatesInputsSupportsLongScrollAndSubmitsStockCount() {
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 1366, height = 768) {
            val (controller, store) = setupCountFixture(primaryTill = true, extraSkuCount = 12)
            setContent { TillTheme { TillApp(controller) } }
            openStockCountScreen(controller)

            // 1. Header, 40/60 layout, empty state, and disabled submit
            onNodeWithText("Stock Count").assertExists()
            onNodeWithText("CNT").assertExists()
            onNodeWithText("Record physical stock quantities for your shop.").assertExists()
            onNodeWithTag("stockCountWorkspaceWide").assertExists()
            onNodeWithText("Add Item to Count").assertExists()
            onNodeWithText("Counted Items").assertExists()
            onNodeWithText("0 items").assertExists()
            onNodeWithText("No items counted yet").assertExists()
            onNodeWithText("Scan or enter an item to begin your stock count.").assertExists()
            onNodeWithText("Total counted items: 0").assertExists()
            onNodeWithTag("count_submit_button").assertIsNotEnabled()

            // 2. Lookup & quantity validation
            onNodeWithTag("count_sku").performTextReplacement("MISSING_SKU")
            onNodeWithTag("count_add_button").performClick()
            onNodeWithText("No catalogue item found for \"MISSING_SKU\".").assertExists()
            onNodeWithText("0 items").assertExists()

            onNodeWithTag("count_sku").performTextReplacement("RICE")
            onNodeWithText("Selected: RICE · Samba Rice 5kg (EA)").assertExists()
            onNodeWithTag("count_qty").performTextReplacement("-2")
            onNodeWithText("Enter a valid non-negative quantity (e.g. 1 or 2.5).").assertExists()
            onNodeWithTag("count_add_button").performClick()
            onNodeWithText("0 items").assertExists()

            // 3. Add via SKU, Barcode, Enter key, zero physical count, and Remove row
            onNodeWithTag("count_qty").performTextReplacement("12")
            onNodeWithTag("count_qty").performKeyInput { pressKey(Key.Enter) }
            onNodeWithText("1 item").assertExists()
            onNodeWithText("12 EA").assertExists()

            addItem("4790000000037", "0")
            onNodeWithText("2 items").assertExists()
            onNodeWithText("White Sugar 1kg").assertExists()
            onNodeWithText("0 KG").assertExists()

            onAllNodesWithText("Remove").onLast().performClick()
            onNodeWithText("1 item").assertExists()

            // 4. Long list scrolling reaches final added item while keeping submit accessible
            for (i in 1..12) {
                val suffix = i.toString().padStart(2, '0')
                addItem("ITEM$suffix", "$i")
            }
            onNodeWithText("13 items").assertExists()
            onNodeWithText("Total counted items: 13").assertExists()
            onNodeWithTag("stockCountItemsList").performScrollToNode(hasText("Cooperative Stock Item 12"))
            onNodeWithText("Cooperative Stock Item 12").assertExists()
            onNodeWithTag("stockCountItemsList").performScrollToNode(hasText("Samba Rice 5kg"))
            onNodeWithText("Samba Rice 5kg").assertExists()

            // 5. Submit records CNT document and outbox count.recorded.v1, then returns to dashboard
            onNodeWithTag("count_submit_button").assertIsEnabled().performClick()
            waitUntil(timeoutMillis = 10_000) {
                !controller.busy &&
                    controller.screen == Screen.SHOP_MGMT_HOME &&
                    store.pendingOutbox(50).any { it.eventType == "count.recorded.v1" }
            }
            assertTrue(controller.message?.contains("Stock count recorded:") == true)
        }
    }

    @Test
    fun secondaryTill_preservesRestrictionsOfflinePendingFactsAndBackNavigation() {
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 1366, height = 768) {
            val (controller, store) = setupCountFixture(
                primaryTill = false,
                positionNo = 2,
                offlineMode = true,
            )
            setContent { TillTheme { TillApp(controller) } }
            openStockCountScreen(controller, syncFirst = true)

            val pendingBefore = store.pendingCount()
            assertFalse(controller.isPrimaryTill)
            assertTrue(pendingBefore >= 1L)

            // Warning banner and disabled submission wording
            onNodeWithText("This is a secondary till. Stock counts cannot be issued on this device.").assertExists()
            onNodeWithText("Primary Till required").assertExists()
            onNodeWithText("Submission unavailable: Secondary tills cannot issue CNT location-series documents.").assertExists()
            onNodeWithTag("count_submit_button").assertIsNotEnabled()

            // Adding an item locally updates count without enabling submission
            addItem("RICE", "4")
            onNodeWithText("1 item").assertExists()
            onNodeWithText("Total counted items: 1").assertExists()
            onNodeWithTag("count_submit_button").assertIsNotEnabled()

            // Back returns to Shop Management Dashboard without disturbing pending offline queue
            onNode(hasText("Back") and hasClickAction()).performClick()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_MGMT_HOME }
            assertEquals(pendingBefore, store.pendingCount())
        }
    }

    @Test
    fun responsiveLayout_adaptsBetweenWideDesktopAndSmallerWindow() {
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 760, height = 720) {
            val (controller, _) = setupCountFixture(primaryTill = true)
            setContent { TillTheme { TillApp(controller) } }
            openStockCountScreen(controller)

            onNodeWithTag("stockCountWorkspaceStacked").assertExists()
            addItem("RICE", "5")
            onNodeWithTag("count_submit_button").performScrollTo().assertIsEnabled()
        }
    }

    @Test
    fun capturesStockCountScreenshotsAtDesktopResolutions() {
        listOf(1280 to 720, 1366 to 768, 1536 to 864, 1920 to 1080).forEach { (w, h) ->
            @Suppress("DEPRECATION")
            runDesktopComposeUiTest(width = w, height = h) {
                val (controller, _) = setupCountFixture(primaryTill = true)
                setContent { TillTheme { TillApp(controller) } }
                openStockCountScreen(controller)

                if (w == 1366 || w == 1920) {
                    ImageIO.write(
                        onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(),
                        "png",
                        File(shots, "shop-count-empty-${w}x${h}.png"),
                    )
                }

                addItem("RICE", "12")
                addItem("4790000000037", "5.5")
                addItem("ITEM01", "8")
                addItem("ITEM02", "14")
                addItem("ITEM03", "3.25")
                onNodeWithTag("count_sku").performTextReplacement("ITEM04")

                ImageIO.write(
                    onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(),
                    "png",
                    File(shots, "shop-count-populated-${w}x${h}.png"),
                )
            }
        }

        listOf(1366 to 768, 1920 to 1080).forEach { (w, h) ->
            @Suppress("DEPRECATION")
            runDesktopComposeUiTest(width = w, height = h) {
                val (controller, _) = setupCountFixture(
                    primaryTill = false,
                    positionNo = 2,
                    offlineMode = true,
                )
                setContent { TillTheme { TillApp(controller) } }
                openStockCountScreen(controller, syncFirst = true)
                addItem("RICE", "6")

                ImageIO.write(
                    onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(),
                    "png",
                    File(shots, "shop-count-secondary-${w}x${h}.png"),
                )
            }
        }
    }

    private class CountTestCentral(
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
                add(buildJsonObject {
                    put("series_id", "0190f0de-0000-7000-8000-0000000e000$positionNo")
                    put("doc_type_code", "RCT")
                    put("scope", "TILL_POSITION")
                    put("prefix", "M101-S01-T$positionNo-RCT")
                    put("next_number", 1)
                })
                if (primaryTill) {
                    add(buildJsonObject {
                        put("series_id", "0190f0de-0000-7000-8000-0000000f0001")
                        put("doc_type_code", "CNT")
                        put("scope", "LOCATION")
                        put("prefix", "M101-S01-CNT")
                        put("next_number", 1)
                    })
                }
            }
            putJsonObject("snapshot") { put("version", 0); put("full_snapshot_required", true) }
            putJsonObject("signing_key") {
                put("key_id", "test")
                put("algorithm", "Ed25519")
                put("public_key", Base64.getEncoder().encodeToString(keys.public.encoded))
            }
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
