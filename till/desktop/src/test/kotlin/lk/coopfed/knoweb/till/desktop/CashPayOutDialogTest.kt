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
import androidx.compose.ui.test.onLast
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
import lk.coopfed.knoweb.till.core.money.Money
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
import lk.coopfed.knoweb.till.ui.TillApp
import lk.coopfed.knoweb.till.ui.TillController

@OptIn(ExperimentalTestApi::class)
class CashPayOutDialogTest {

    private val shots = File("build/ui-screens").apply { mkdirs() }

    private fun newFixture(
        central: CashPayOutTestCentral = CashPayOutTestCentral(),
    ): Triple<TillController, TillService, java.nio.file.Path> {
        val home = Files.createTempDirectory("till-cash-payout-ui")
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
        val printDir = home.resolve("print")
        val controller = TillController(
            service,
            PreviewFolderPrinter(printDir),
            SkiaReceiptRasteriser(),
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            zone,
            syncEveryMillis = 3_600_000,
        )
        return Triple(controller, service, printDir)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.openSellSession() {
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
    }

    private fun androidx.compose.ui.test.ComposeUiTest.openCashPayOutDialog() {
        onNode(hasText("Pay-out") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Cash Pay-out")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun cashPayOutDialogValidatesInputsSupportsKeyboardCancelLoadingAndRecordsPayout() = runComposeUiTest {
        val central = CashPayOutTestCentral()
        val (controller, service, printDir) = newFixture(central)
        setContent {
            TillApp(
                controller,
                EnrolDefaults(deviceId = CashPayOutTestCentral.DEVICE, code = "PAYOUT-1"),
            )
        }
        openSellSession()
        openCashPayOutDialog()

        // 1. Header, focus, note, mandatory indicator, and disabled confirm state
        onNode(hasText("Cash Pay-out")).assertExists()
        onNode(hasText("Record a cash payment made from the till drawer.")).assertExists()
        onNode(hasText("Pay-out amount")).assertExists()
        onNode(hasText("Reason")).assertExists()
        onNode(hasText("Mandatory")).assertExists()
        onNode(hasText("A cash pay-out slip will be printed after confirmation.")).assertExists()
        onNode(hasContentDescription("Close Cash Pay-out dialog") and hasClickAction()).assertExists()

        val amountField = onNode(hasSetTextAction() and hasText("Amount (LKR)"))
        val reasonField = onNode(hasSetTextAction() and hasContentDescription("Reason (mandatory)"))
        amountField.assertIsFocused()
        onNode(hasText("Confirm & Print") and hasClickAction()).assertIsNotEnabled()

        // 2. Keyboard Enter on Amount moves focus to Reason; empty amount displays pay-out validation
        amountField.performKeyInput { pressKey(Key.Enter) }
        reasonField.assertIsFocused()
        reasonField.performTextReplacement("Cleaning supplies")
        reasonField.performKeyInput { pressKey(Key.Enter) }
        onNode(hasText("Enter the pay-out amount.")).assertExists()
        onNode(hasText("Confirm & Print") and hasClickAction()).assertIsNotEnabled()

        // 3. Zero, negative, and invalid amounts show clear errors
        amountField.performTextReplacement("0")
        onNode(hasText("Amount must be greater than zero.")).assertExists()
        onNode(hasText("Confirm & Print") and hasClickAction()).assertIsNotEnabled()

        amountField.performTextReplacement("-25")
        onNode(hasText("Amount must be greater than zero.")).assertExists()
        onNode(hasText("Confirm & Print") and hasClickAction()).assertIsNotEnabled()

        amountField.performTextReplacement("xyz")
        onNode(hasText("Enter a valid positive LKR amount.")).assertExists()
        onNode(hasText("Confirm & Print") and hasClickAction()).assertIsNotEnabled()

        // 4. Valid amount + blank reason shows mandatory validation and blocks submission
        amountField.performTextReplacement("350.00")
        onNode(hasText("Rs 350.00")).assertExists()
        reasonField.performTextReplacement("   ")
        onNode(hasText("Reason is mandatory.")).assertExists()
        onNode(hasText("Confirm & Print") and hasClickAction()).assertIsNotEnabled()

        // 5. 200-char limit preserved
        reasonField.performTextReplacement("A".repeat(220))
        onNode(hasText("200/200")).assertExists()

        // 6. Cancel, Close (X), and Escape dismiss without recording any payout or printing
        onNode(hasText("Cancel") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Cash Pay-out")).fetchSemanticsNodes().isEmpty()
        }
        assertTrue(!Files.exists(printDir) || printDir.listDirectoryEntries("*PAYOUT-*.png").isEmpty())

        openCashPayOutDialog()
        onNode(hasContentDescription("Close Cash Pay-out dialog") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Cash Pay-out")).fetchSemanticsNodes().isEmpty()
        }

        openCashPayOutDialog()
        onNode(hasSetTextAction() and hasText("Amount (LKR)"))
            .performKeyInput { pressKey(Key.Escape) }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Cash Pay-out")).fetchSemanticsNodes().isEmpty()
        }

        // 7. Busy / loading state disables Cancel, Close, and shows Recording... preventing duplicate submit
        val busyGate = CompletableDeferred<Unit>()
        central.heartbeatGate = busyGate
        openCashPayOutDialog()
        onNode(hasSetTextAction() and hasText("Amount (LKR)")).performTextReplacement("350")
        onNode(hasSetTextAction() and hasContentDescription("Reason (mandatory)")).performTextReplacement("Courier fee")
        controller.syncNow()
        waitUntil(timeoutMillis = 5_000) { controller.busy }
        onNode(hasText("Recording…")).assertExists()
        onNode(hasText("Cancel") and hasClickAction()).assertIsNotEnabled()
        onNode(hasContentDescription("Close Cash Pay-out dialog") and hasClickAction()).assertIsNotEnabled()
        busyGate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { !controller.busy }

        // 8. Valid Confirm & Print button click records pay-out, closes dialog, and prints slip
        onNode(hasText("Confirm & Print") and hasClickAction()).assertIsEnabled().performClick()
        waitUntil(timeoutMillis = 10_000) {
            !controller.busy &&
                onAllNodes(hasText("Cash Pay-out")).fetchSemanticsNodes().isEmpty() &&
                Files.exists(printDir) &&
                printDir.listDirectoryEntries("*PAYOUT-*.png").size == 1 &&
                printDir.listDirectoryEntries("*PAYOUT-*.bin").size == 1
        }
        assertTrue(controller.message?.contains("Pay-out recorded: LKR 350.00") == true)

        // 9. Keyboard navigation end-to-end: Amount -> Enter -> Reason -> Enter submits
        openCashPayOutDialog()
        onNode(hasSetTextAction() and hasText("Amount (LKR)")).performTextInput("150")
        onNode(hasSetTextAction() and hasText("Amount (LKR)")).performKeyInput { pressKey(Key.Enter) }
        onNode(hasSetTextAction() and hasContentDescription("Reason (mandatory)")).assertIsFocused()
        onNode(hasSetTextAction() and hasContentDescription("Reason (mandatory)")).performTextInput("Postage")
        onNode(hasSetTextAction() and hasContentDescription("Reason (mandatory)")).performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 10_000) {
            !controller.busy &&
                onAllNodes(hasText("Cash Pay-out")).fetchSemanticsNodes().isEmpty() &&
                printDir.listDirectoryEntries("*PAYOUT-*.png").size == 2
        }
        assertEquals(Money.parse("500.00"), service.zReport(controller.session!!.sessionId)?.payouts)
    }

    @Test
    fun capturesCashPayOutDialogScreenshotsAtDesktopResolutions() {
        val resolutions = listOf(1280 to 720, 1366 to 768)
        resolutions.forEach { (w, h) ->
            @Suppress("DEPRECATION")
            runDesktopComposeUiTest(width = w, height = h) {
                val (controller, _, _) = newFixture()
                setContent {
                    TillApp(
                        controller,
                        EnrolDefaults(deviceId = CashPayOutTestCentral.DEVICE, code = "PAYOUT-SHOT-${w}x${h}"),
                    )
                }
                openSellSession()
                openCashPayOutDialog()

                onNode(hasSetTextAction() and hasText("Amount (LKR)")).performTextInput("350")
                onNode(hasSetTextAction() and hasContentDescription("Reason (mandatory)"))
                    .performTextReplacement("Cleaning supplies")

                ImageIO.write(
                    onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(),
                    "png",
                    File(shots, "cash-payout-dialog-${w}x${h}.png"),
                )
            }
        }
    }

    private class CashPayOutTestCentral : Central {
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
                SnapshotRow(
                    "sku",
                    "0190f0de-0000-7000-8000-0000000a0001",
                    null,
                    buildJsonObject {
                        put("sku_code", "RICE-01")
                        put("status", "SHARED")
                        put("short_name_en", "Samba rice 5 kg")
                        put("short_name_si", "සම්බා සහල් 5 kg")
                        put("base_uom_code", "EA")
                        put("sold_by_weight", false)
                        putJsonArray("barcodes") { add(buildJsonObject { put("barcode", "4790000000013") }) }
                    },
                ),
            )
            val priceRows = listOf(
                SnapshotRow(
                    "price",
                    "p190f0de-0000-7000-8000-0000000a0001",
                    null,
                    buildJsonObject {
                        put("sku_id", "0190f0de-0000-7000-8000-0000000a0001")
                        put("unit_price", "1290.00")
                    },
                ),
            )
            val tables = mapOf(
                "location" to locationRows,
                "operator" to operatorRows,
                "sku" to skus,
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

        companion object {
            const val DEVICE = "0190f0de-0000-7000-8000-0000000c0001"
            const val LOCATION = "0190f0de-0000-7000-8000-000000000132"
        }
    }
}
