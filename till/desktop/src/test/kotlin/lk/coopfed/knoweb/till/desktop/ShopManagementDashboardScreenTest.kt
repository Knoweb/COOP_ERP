package lk.coopfed.knoweb.till.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
class ShopManagementDashboardScreenTest {

    private val shots = File("build/ui-screens").apply { mkdirs() }

    private fun setupShopManagementController(
        primaryTill: Boolean = true,
        positionNo: Int = if (primaryTill) 1 else 2,
        offlineMode: Boolean = false,
        permissions: List<String> = TillPolicy.SHOP_MGMT_PERMISSIONS.toList() + TillPolicy.RECEIPT_ISSUE_PERMISSION,
    ): Triple<TillController, SqlTillStore, ShopDashboardCentral> {
        val home = Files.createTempDirectory("till-shop-mgmt-ui")
        val driver = EncryptedJvmDatabase.open(home.resolve("till.db"), "2a".repeat(32))
        val store = SqlTillStore(driver)
        val zone = TimeZone.of("Asia/Colombo")
        val central = ShopDashboardCentral(primaryTill = primaryTill, positionNo = positionNo, offline = offlineMode)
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

        val rows = listOf(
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
                        permissions.forEach { add(JsonPrimitive(it)) }
                    }
                },
            ),
        )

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
        return Triple(controller, store, central)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.openShopDashboard(
        controller: TillController,
        runSyncFirst: Boolean = false,
    ) {
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.SIGN_IN && !controller.busy }
        controller.signIn(controller.operators.single(), "1234")
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.OPEN_SESSION && !controller.busy }
        controller.openSession("2000.00")
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.SELL && !controller.busy }
        if (runSyncFirst) {
            controller.syncNow()
            waitUntil(timeoutMillis = 10_000) { !controller.busy }
        }
        onNode(hasText("Shop Mgmt") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            controller.screen == Screen.SHOP_MGMT_HOME &&
                !controller.busy &&
                onAllNodes(hasText("Shop Management")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun primaryTill_displaysFiveOperationsNavigatesScreensAndReturnsToSalesMode() {
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 1366, height = 768) {
            val (controller, _, _) = setupShopManagementController(primaryTill = true, positionNo = 1)
            setContent { TillTheme { TillApp(controller) } }
            openShopDashboard(controller)

            // 1. Heading, context, Primary Till authorization banner, and 3-column desktop grid
            onNodeWithText("Shop Management").assertExists()
            onNodeWithText("Manage stock and daily shop operations.").assertExists()
            onNodeWithText("PRIMARY TILL (Lane 1) · Location-series issuance enabled").assertExists()
            onNodeWithText("Primary authorized").assertExists()
            onNodeWithText("Shop Operations").assertExists()
            onNodeWithText("5 of 5 permitted").assertExists()
            onNodeWithTag("shopOperationsGrid_3").assertExists()

            // 2. All 5 cards render expected titles & descriptions
            onNodeWithText("Stock Count").assertExists()
            onNodeWithText("Record physical stock counts and submit location counts.").assertExists()
            onNodeWithText("Write-off").assertExists()
            onNodeWithText("Record damaged, spoiled, or expired stock.").assertExists()
            onNodeWithText("Repack").assertExists()
            onNodeWithText("Record stock repacking operations.").assertExists()
            onNodeWithText("Stock Transfer").assertExists()
            onNodeWithText("Transfer stock between authorized locations.").assertExists()
            onNodeWithText("Receive Goods (GRN)").assertExists()
            onNodeWithText("Record goods received from deliveries.").assertExists()

            // 3. Enabled card navigation opens each existing child screen and returns cleanly
            val routes = listOf(
                "shopCard_count" to Screen.SHOP_COUNT,
                "shopCard_writeoff" to Screen.SHOP_WRITEOFF,
                "shopCard_repack" to Screen.SHOP_REPACK,
                "shopCard_transfer" to Screen.SHOP_TRANSFER,
                "shopCard_grn" to Screen.SHOP_GRN,
            )
            routes.forEach { (tag, expectedScreen) ->
                onNodeWithTag(tag).assertIsEnabled().performClick()
                waitUntil(timeoutMillis = 5_000) { controller.screen == expectedScreen }
                controller.backToShopMgmtHome()
                waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_MGMT_HOME }
            }

            // 4. Shared header Sales Mode action returns to SELL cleanly
            onNode(hasText("Sales Mode") and hasClickAction()).performClick()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SELL && !controller.busy }
            assertEquals("Sales", if (controller.screen == Screen.SELL) "Sales" else "")
        }
    }

    @Test
    fun secondaryTill_andOfflinePendingState_preserveRestrictionsAndQueuedFacts() {
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 1366, height = 768) {
            val (controller, store, _) = setupShopManagementController(
                primaryTill = false,
                positionNo = 2,
                offlineMode = true,
            )
            setContent { TillTheme { TillApp(controller) } }
            openShopDashboard(controller, runSyncFirst = true)

            val pendingBefore = store.pendingCount()
            assertTrue(pendingBefore >= 1L, "Expected at least one pending offline fact preserved")
            assertFalse(controller.isPrimaryTill)

            // 1. Secondary Till banner + offline pending indicators preserved without clearing outbox
            onNodeWithText("SECONDARY TILL (Lane 2) · Location-series documents restricted to Primary Till.").assertExists()
            onNodeWithText("Submission locked").assertExists()
            onNodeWithText("Offline mode · $pendingBefore pending · v1").assertExists()
            onNodeWithText("$pendingBefore queued offline · preserved locally").assertExists()

            // 2. Navigating to GRN shows existing Secondary Till enforcement and disabled Confirm GRN
            onNodeWithTag("shopCard_grn").performClick()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_GRN }
            onNodeWithText("Warning: This is a secondary till. GRN confirmation cannot be issued on this device.").assertExists()
            controller.backToShopMgmtHome()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_MGMT_HOME }

            assertEquals(pendingBefore, store.pendingCount())
        }
    }

    @Test
    fun operatorWithSinglePermission_disablesUnauthorizedCards() {
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 1366, height = 768) {
            val (controller, _, _) = setupShopManagementController(
                primaryTill = true,
                permissions = listOf(TillPolicy.RECEIPT_ISSUE_PERMISSION, TillPolicy.COUNT_RECORD_PERMISSION),
            )
            setContent { TillTheme { TillApp(controller) } }
            openShopDashboard(controller)

            onNodeWithText("1 of 5 permitted").assertExists()
            onNodeWithTag("shopCard_count").assertIsEnabled()
            onNodeWithTag("shopCard_writeoff").assertIsNotEnabled()
            onNodeWithTag("shopCard_repack").assertIsNotEnabled()
            onNodeWithTag("shopCard_transfer").assertIsNotEnabled()
            onNodeWithTag("shopCard_grn").assertIsNotEnabled()

            // Clicking disabled card does not navigate
            onNodeWithTag("shopCard_grn").performClick()
            assertEquals(Screen.SHOP_MGMT_HOME, controller.screen)

            // Clicking permitted card navigates to Stock Count
            onNodeWithTag("shopCard_count").performClick()
            waitUntil(timeoutMillis = 5_000) { controller.screen == Screen.SHOP_COUNT }
        }
    }

    @Test
    fun responsiveGrid_adaptsToMediumAndNarrowWindowsWithoutClipping() {
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 820, height = 700) {
            val (controller, _, _) = setupShopManagementController(primaryTill = true)
            setContent { TillTheme { TillApp(controller) } }
            openShopDashboard(controller)

            onNodeWithTag("shopOperationsGrid_2").assertExists()
            onNodeWithTag("shopCard_grn").performScrollTo().assertExists()
        }

        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 560, height = 700) {
            val (controller, _, _) = setupShopManagementController(primaryTill = false, positionNo = 2)
            setContent { TillTheme { TillApp(controller) } }
            openShopDashboard(controller)

            onNodeWithTag("shopOperationsGrid_1").assertExists()
            onNodeWithTag("shopCard_grn").performScrollTo().assertExists()
            onNode(hasText("Sales Mode") and hasClickAction()).assertExists()
        }
    }

    @Test
    fun capturesShopManagementDashboardScreenshotsAtDesktopResolutions() {
        val resolutions = listOf(
            1280 to 720,
            1366 to 768,
            1536 to 864,
            1920 to 1080,
        )
        resolutions.forEach { (w, h) ->
            @Suppress("DEPRECATION")
            runDesktopComposeUiTest(width = w, height = h) {
                val (controller, _, _) = setupShopManagementController(primaryTill = true, positionNo = 1)
                setContent { TillTheme { TillApp(controller) } }
                openShopDashboard(controller)

                ImageIO.write(
                    onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(),
                    "png",
                    File(shots, "shop-management-primary-${w}x${h}.png"),
                )
            }
        }

        listOf(1366 to 768, 1920 to 1080).forEach { (w, h) ->
            @Suppress("DEPRECATION")
            runDesktopComposeUiTest(width = w, height = h) {
                val (controller, _, _) = setupShopManagementController(
                    primaryTill = false,
                    positionNo = 2,
                    offlineMode = true,
                )
                setContent { TillTheme { TillApp(controller) } }
                openShopDashboard(controller, runSyncFirst = true)

                ImageIO.write(
                    onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(),
                    "png",
                    File(shots, "shop-management-secondary-offline-${w}x${h}.png"),
                )
            }
        }
    }

    private class ShopDashboardCentral(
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
