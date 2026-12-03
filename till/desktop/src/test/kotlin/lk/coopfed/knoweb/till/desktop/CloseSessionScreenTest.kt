package lk.coopfed.knoweb.till.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.v2.runComposeUiTest
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.io.path.listDirectoryEntries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import lk.coopfed.knoweb.till.core.TillPolicy
import lk.coopfed.knoweb.till.core.TillService
import lk.coopfed.knoweb.till.core.id.UuidV7
import lk.coopfed.knoweb.till.core.model.DeviceIdentity
import lk.coopfed.knoweb.till.core.port.Central
import lk.coopfed.knoweb.till.core.port.TillClock
import lk.coopfed.knoweb.till.core.port.UploadAnswer
import lk.coopfed.knoweb.till.core.snapshot.SnapshotRow
import lk.coopfed.knoweb.till.core.snapshot.SnapshotTableDelta
import lk.coopfed.knoweb.till.core.snapshot.SnapshotVerifier
import lk.coopfed.knoweb.till.db.EncryptedJvmDatabase
import lk.coopfed.knoweb.till.db.SqlTillStore
import lk.coopfed.knoweb.till.peripherals.jvm.PreviewFolderPrinter
import lk.coopfed.knoweb.till.render.SkiaReceiptRasteriser
import lk.coopfed.knoweb.till.sync.JdkEd25519Verifier
import lk.coopfed.knoweb.till.ui.EnrolDefaults
import lk.coopfed.knoweb.till.ui.Screen
import lk.coopfed.knoweb.till.ui.TillApp
import lk.coopfed.knoweb.till.ui.TillController

@OptIn(ExperimentalTestApi::class)
class CloseSessionScreenTest {

    private val shots = File("build/ui-screens").apply { mkdirs() }

    private fun newFixture(central: CloseSessionTestCentral = CloseSessionTestCentral()): Pair<TillController, java.nio.file.Path> {
        val home = Files.createTempDirectory("till-close-session-ui")
        val driver = EncryptedJvmDatabase.open(home.resolve("till.db"), "0f".repeat(32))
        val zone = TimeZone.of("Asia/Colombo")
        val service = TillService(
            SqlTillStore(driver),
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
        val controller = TillController(
            service,
            PreviewFolderPrinter(home.resolve("print")),
            SkiaReceiptRasteriser(),
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            zone,
            syncEveryMillis = 3_600_000,
        )
        return controller to home.resolve("print")
    }

    private fun androidx.compose.ui.test.ComposeUiTest.reachCloseSessionAfterSale() {
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("Enrol and take the snapshot")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Enrol and take the snapshot")).performClick()
        waitUntil(timeoutMillis = 15_000) {
            onAllNodes(hasText("Nimali Jayawardena")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Nimali Jayawardena") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("PIN for Nimali Jayawardena")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasSetTextAction() and hasContentDescription("PIN for Nimali Jayawardena"))
            .performTextReplacement("1234")
        onNode(hasText("Sign in") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("Open Cash Session")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Open Session") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("Your basket is empty")).fetchSemanticsNodes().isNotEmpty()
        }

        // Complete a 1,290.00 cash sale on top of 2,000.00 float (expected drawer cash = 3,290.00)
        val scan = onNode(hasSetTextAction() and hasText("Scan or type a barcode or name, then Enter"))
        scan.performTextInput("4790000000013")
        scan.performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("LKR 1,290.00")).fetchSemanticsNodes().isNotEmpty()
        }
        scan.performKeyInput { pressKey(Key.F2) }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Cash: LKR 1,290.00")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasSetTextAction() and hasText("Cash given (LKR)")).performTextReplacement("1500")
        onNode(hasText("Complete (Enter)") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Your basket is empty")).fetchSemanticsNodes().isNotEmpty()
        }

        onNode(hasText("Close the session") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Close Cash Session")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun closeSessionEnforcesBlindCountValidationBackToSellingAndPrintsZReport() = runComposeUiTest {
        val central = CloseSessionTestCentral()
        val (controller, printDir) = newFixture(central)
        setContent {
            TillApp(
                controller,
                EnrolDefaults(deviceId = CloseSessionTestCentral.DEVICE, code = "CLOSE-1"),
            )
        }
        reachCloseSessionAfterSale()

        // 1. Header & session context preserved
        onNode(hasContentDescription("Co-op ERP logo")).assertExists()
        onNode(hasText("Co-op ERP")).assertExists()
        onNode(hasText("POS")).assertExists()
        onAllNodes(hasText("Nimali Jayawardena")).onFirst().assertExists()
        onAllNodes(hasText("Kuliyapitiya City Shop")).onFirst().assertExists()
        onAllNodes(hasText("M101-S01-T2-RCT · DESKTOP-TRIAL-S01")).onFirst().assertExists()
        onNode(hasText("Close Cash Session")).assertExists()
        onNode(hasText("Count the cash in the drawer and enter the total to close your session.")).assertExists()

        // 2. Blind count rule: expected cash (3,290.00), opening float (2,000.00), sales (1,290.00), and variance must NOT appear
        listOf("3,290.00", "3290.00", "2,000.00", "2000.00", "1,290.00", "1290.00", "Expected cash", "Variance").forEach { secret ->
            assertTrue(
                onAllNodes(hasText(secret, substring = true)).fetchSemanticsNodes().isEmpty(),
                "Blind count violated: unexpected value '$secret' rendered on Close Cash Session screen",
            )
        }

        // 3. Initial focus + empty/invalid/negative validation + Enter handling
        val countedField = onNode(hasSetTextAction() and hasContentDescription("Counted Cash (LKR)"))
        countedField.assertIsFocused()
        onNode(hasText("Close & Print Z-Report") and hasClickAction()).assertIsNotEnabled()

        countedField.performKeyInput { pressKey(Key.Enter) }
        onNode(hasText("Enter the counted cash total.")).assertExists()
        assertEquals(Screen.CLOSE_SESSION, controller.screen)

        countedField.performTextReplacement("abc")
        onNode(hasText("Enter a valid LKR amount (up to 2 decimal places).")).assertExists()
        onNode(hasText("Close & Print Z-Report") and hasClickAction()).assertIsNotEnabled()

        countedField.performTextReplacement("-50")
        onNode(hasText("The count cannot be negative.")).assertExists()
        onNode(hasText("Close & Print Z-Report") and hasClickAction()).assertIsNotEnabled()

        // 4. Back to Selling preserves active session cleanly
        onNode(hasText("Back to Selling") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            controller.screen == Screen.SELL
        }
        assertNotNull(controller.session)
        onNode(hasText("Close the session") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            controller.screen == Screen.CLOSE_SESSION
        }

        // 5. While busy, Close action disables and shows loading text to prevent duplicate submission
        val busyGate = CompletableDeferred<Unit>()
        central.heartbeatGate = busyGate
        onNode(hasSetTextAction() and hasContentDescription("Counted Cash (LKR)")).performTextReplacement("3290")
        onNode(hasText("Rs 3,290.00")).assertExists()
        onNode(hasText("Close & Print Z-Report") and hasClickAction()).assertIsEnabled()

        onNode(hasText("Sync now") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Closing session…")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Closing session…")).assertIsNotEnabled()
        onNode(hasText("Back to Selling") and hasClickAction()).assertIsNotEnabled()

        busyGate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) {
            !controller.busy && onAllNodes(hasText("Close & Print Z-Report")).fetchSemanticsNodes().isNotEmpty()
        }

        // 6. Valid counted cash submission closes session, produces Z-report (zero variance), and prints slip
        onNode(hasText("Close & Print Z-Report") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 15_000) {
            controller.screen == Screen.Z_REPORT && controller.lastZReport != null
        }
        assertEquals("0.00", controller.lastZReport?.variance?.plain())
        waitUntil(timeoutMillis = 10_000) {
            printDir.listDirectoryEntries("*Z-*.png").isNotEmpty() &&
                printDir.listDirectoryEntries("*Z-*.bin").isNotEmpty()
        }
    }

    @Test
    fun capturesCloseSessionScreenshotsAtStandardDesktopResolutions() {
        val resolutions = listOf(1280 to 720, 1366 to 768, 1536 to 864, 1920 to 1080)
        resolutions.forEach { (w, h) ->
            @Suppress("DEPRECATION")
            runDesktopComposeUiTest(width = w, height = h) {
                val (controller, _) = newFixture()
                setContent {
                    TillApp(
                        controller,
                        EnrolDefaults(deviceId = CloseSessionTestCentral.DEVICE, code = "CLOSE-SHOT-${w}x${h}"),
                    )
                }
                reachCloseSessionAfterSale()

                ImageIO.write(
                    onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(),
                    "png",
                    File(shots, "close-session-${w}x${h}.png"),
                )
            }
        }
    }

    private class CloseSessionTestCentral : Central {
        private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        @Volatile var heartbeatGate: CompletableDeferred<Unit>? = null

        override suspend fun enrol(
            serverUrl: String,
            deviceId: String,
            code: String,
            hardwareSerial: String,
            appVersion: String,
        ) = buildJsonObject {
            put("device_id", DEVICE)
            put("owner_entity_id", "0190f0de-0000-7000-8000-0000000000e3")
            put("location_id", LOCATION)
            put("till_position_id", "0190f0de-0000-7000-8000-0000000d0002")
            put("position_no", 2)
            put("primary_till", false)
            putJsonObject("credential") {
                put("client_id", "device-test")
                put("client_secret", "not-a-secret")
                put("token_endpoint", "http://localhost/token")
            }
            put("next_device_seq", 1)
            putJsonArray("series") {
                add(
                    buildJsonObject {
                        put("series_id", "0190f0de-0000-7000-8000-0000000e0001")
                        put("doc_type_code", "RCT")
                        put("scope", "TILL_POSITION")
                        put("prefix", "M101-S01-T2-RCT")
                        put("next_number", 1)
                    },
                )
            }
            putJsonObject("snapshot") {
                put("version", 0)
                put("full_snapshot_required", true)
            }
            putJsonObject("signing_key") {
                put("key_id", "test")
                put("algorithm", "Ed25519")
                put("public_key", Base64.getEncoder().encodeToString(keys.public.encoded))
            }
        }

        override fun identify(device: DeviceIdentity) {}

        override suspend fun snapshot(since: Long): JsonObject {
            val locationRows = listOf(
                SnapshotRow(
                    "location",
                    LOCATION,
                    null,
                    buildJsonObject {
                        put("location_code", "KUR-01")
                        put("name_en", "Kuliyapitiya City Shop")
                        put("name_si", "කුලියාපිටිය නගර සාප්පුව")
                        put("language", "en")
                    },
                ),
            )
            val operatorRows = listOf(
                SnapshotRow(
                    "operator",
                    "0190f0de-0000-7000-8000-000000000102",
                    null,
                    buildJsonObject {
                        put("display_name", "Nimali Jayawardena")
                        put("language", "en")
                        put("pin_hash", "pin:1234")
                        putJsonArray("permissions") {
                            add(JsonPrimitive(TillPolicy.RECEIPT_ISSUE_PERMISSION))
                        }
                    },
                ),
            )
            val skus = listOf(
                sku("0190f0de-0000-7000-8000-0000000a0001", "Samba rice 5 kg", "සම්බා සහල් 5 kg", "4790000000013", "RICE-01", "1290.00"),
            )
            val priceRows = skus.map { (skuRow, price) ->
                SnapshotRow(
                    "price",
                    "p" + skuRow.rowId.drop(1),
                    null,
                    buildJsonObject {
                        put("sku_id", skuRow.rowId)
                        put("unit_price", price)
                    },
                )
            }
            val tables = mapOf(
                "location" to locationRows,
                "operator" to operatorRows,
                "sku" to skus.map { it.first },
                "price" to priceRows,
            )
            val manifest = buildJsonObject {
                put("full", true)
                put("location_id", LOCATION)
                put("since", 0)
                putJsonObject("tables") {
                    for ((name, list) in tables.toSortedMap()) {
                        putJsonObject(name) {
                            put("sha256", SnapshotVerifier.tableHash(SnapshotTableDelta(list, emptyList())))
                            put("tombstones", 0)
                            put("upserts", list.size)
                        }
                    }
                }
                put("version", 1000)
            }.toString()
            val signature = Signature.getInstance("Ed25519").run {
                initSign(keys.private)
                update(manifest.toByteArray())
                Base64.getEncoder().encodeToString(sign())
            }
            return buildJsonObject {
                put("location_id", LOCATION)
                put("version", 1000)
                put("full_snapshot_required", true)
                put("urgent", false)
                putJsonObject("tables") {
                    for ((name, list) in tables) {
                        putJsonObject(name) {
                            put("upserts", JsonArray(list.map { buildJsonObject { put("row_id", it.rowId); put("data", it.data!!) } }))
                            put("tombstones", buildJsonArray {})
                        }
                    }
                }
                put("manifest", manifest)
                put("signature", signature)
                put("key_id", "test")
            }
        }

        override suspend fun upload(batch: JsonObject): UploadAnswer {
            val first = (batch.getValue("first_seq") as JsonPrimitive).content.toLong()
            val count = (batch.getValue("events") as JsonArray).size
            return UploadAnswer.Acknowledged(first + count - 1, 1000, 0)
        }

        override suspend fun heartbeat(report: JsonObject): JsonObject {
            heartbeatGate?.await()
            return buildJsonObject { put("snapshot_version", 1000) }
        }

        private fun sku(id: String, en: String, si: String, barcode: String, skuCode: String, price: String) = SnapshotRow(
            "sku",
            id,
            null,
            buildJsonObject {
                put("sku_code", skuCode)
                put("status", "SHARED")
                put("short_name_en", en)
                put("short_name_si", si)
                put("base_uom_code", "EA")
                put("sold_by_weight", false)
                putJsonArray("barcodes") { add(buildJsonObject { put("barcode", barcode) }) }
            },
        ) to price

        companion object {
            const val DEVICE = "0190f0de-0000-7000-8000-0000000c0001"
            const val LOCATION = "0190f0de-0000-7000-8000-000000000132"
        }
    }
}
