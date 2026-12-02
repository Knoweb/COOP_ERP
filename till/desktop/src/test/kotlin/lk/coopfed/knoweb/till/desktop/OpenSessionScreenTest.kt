package lk.coopfed.knoweb.till.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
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
import lk.coopfed.knoweb.till.ui.Screen
import lk.coopfed.knoweb.till.ui.TillApp
import lk.coopfed.knoweb.till.ui.TillController

@OptIn(ExperimentalTestApi::class)
class OpenSessionScreenTest {

    private val shots = File("build/ui-screens").apply { mkdirs() }

    private fun newController(
        cashierCanIssueReceipt: Boolean = true,
        central: SessionTestCentral = SessionTestCentral(cashierCanIssueReceipt),
    ): TillController {
        val home = Files.createTempDirectory("till-open-session-ui")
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
        return TillController(
            service,
            PreviewFolderPrinter(home.resolve("print")),
            SkiaReceiptRasteriser(),
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            zone,
            syncEveryMillis = 3_600_000,
        )
    }

    @Test
    fun openSessionValidationContextActionsAndHeaderPreserveContracts() = runComposeUiTest {
        val controller = newController()
        setContent {
            TillApp(
                controller,
                EnrolDefaults(deviceId = SessionTestCentral.DEVICE, code = "OPEN-TEST"),
            )
        }

        // Enrol and sign in as Nimali Jayawardena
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

        // Verify header branding, logo, cashier identity, register info, and actions
        onNode(hasContentDescription("Co-op ERP logo")).assertExists()
        onNode(hasText("Co-op ERP")).assertExists()
        onNode(hasText("POS")).assertExists()
        onAllNodes(hasText("Nimali Jayawardena")).onFirst().assertExists()
        onAllNodes(hasText("M101-S01-T2-RCT · DESKTOP-TRIAL-S01")).onFirst().assertExists()
        onNode(hasText("Online · 0 to upload · snapshot v1000")).assertExists()
        onNode(hasText("Sync now") and hasClickAction()).assertExists()
        onNode(hasText("Lock") and hasClickAction()).assertExists()
        onNode(hasText("Sign out") and hasClickAction()).assertExists()

        // Verify card header, default float, and ready status
        onNode(hasText("Enter the opening cash float to start selling.")).assertExists()
        onNode(hasText("Ready to open")).assertExists()
        onNode(hasText("Opening Float (LKR)")).assertExists()
        onNode(hasText("Rs 2,000.00")).assertExists()
        onNode(hasText("Open Session") and hasClickAction()).assertIsEnabled()

        // Validation: empty, invalid non-numeric, and negative float keep Open Session disabled and show error
        val floatField = onNode(hasSetTextAction() and hasContentDescription("Opening Float (LKR)"))
        floatField.performTextReplacement("")
        onNode(hasText("Enter an opening cash float amount.")).assertExists()
        onNode(hasText("Open Session") and hasClickAction()).assertIsNotEnabled()
        floatField.performKeyInput { pressKey(Key.Enter) }
        assertEquals(Screen.OPEN_SESSION, controller.screen)

        floatField.performTextReplacement("abc")
        onNode(hasText("Enter a valid LKR amount (e.g. 2000.00).")).assertExists()
        onNode(hasText("Open Session") and hasClickAction()).assertIsNotEnabled()

        floatField.performTextReplacement("-500")
        onNode(hasText("The float cannot be negative.")).assertExists()
        onNode(hasText("Open Session") and hasClickAction()).assertIsNotEnabled()

        // Reset chip restores default 2000.00; entering valid 3500.50 enables submission
        onNode(hasText("Default") and hasClickAction()).performClick()
        onNode(hasText("Rs 2,000.00")).assertExists()
        onNode(hasText("Open Session") and hasClickAction()).assertIsEnabled()

        // Verify Lock action preserves session-opening flow when unlocked
        onNode(hasText("Lock") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.LOCKED }
        onNode(hasSetTextAction() and hasText("PIN for Nimali Jayawardena")).performTextReplacement("1234")
        onNode(hasText("Unlock") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.OPEN_SESSION }

        // Open session with custom valid float
        onNode(hasSetTextAction() and hasContentDescription("Opening Float (LKR)")).performTextReplacement("3500.50")
        onNode(hasText("Rs 3,500.50")).assertExists()
        onNode(hasText("Open Session") and hasClickAction()).performClick()

        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.SELL }
        assertNotNull(controller.session)
        assertEquals(Money(350050), controller.session?.floatAmount)
    }

    @Test
    fun unauthorizedCashierDisplaysRefusalErrorInsideCardAndSignOutWorks() = runComposeUiTest {
        val controller = newController(cashierCanIssueReceipt = false)
        setContent {
            TillApp(
                controller,
                EnrolDefaults(deviceId = SessionTestCentral.DEVICE, code = "OPEN-ERR"),
            )
        }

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
            onAllNodes(hasText("may not open a session", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(Screen.OPEN_SESSION, controller.screen)

        onNode(hasText("Sign out") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.SIGN_IN }
    }

    @Test
    fun busyStateDisablesOpenSessionAndShowsLoadingIndicator() = runComposeUiTest {
        val central = SessionTestCentral(cashierCanIssueReceipt = true)
        val controller = newController(central = central)
        setContent {
            TillApp(
                controller,
                EnrolDefaults(deviceId = SessionTestCentral.DEVICE, code = "OPEN-BUSY"),
            )
        }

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

        val syncGate = CompletableDeferred<Unit>()
        central.heartbeatGate = syncGate
        onNode(hasText("Sync now") and hasClickAction()).performClick()

        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("Opening session…")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Opening session…")).assertIsNotEnabled()
        assertEquals(Screen.OPEN_SESSION, controller.screen)

        syncGate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("Open Session")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Open Session") and hasClickAction()).assertIsEnabled()
    }

    @Test
    fun capturesOpenSessionScreenshotsAtStandardDesktopResolutions() {
        listOf(1280 to 720, 1366 to 768, 1920 to 1080).forEach { (w, h) ->
            @Suppress("DEPRECATION")
            runDesktopComposeUiTest(width = w, height = h) {
                val controller = newController()
                setContent {
                    TillApp(
                        controller,
                        EnrolDefaults(deviceId = SessionTestCentral.DEVICE, code = "SHOT-${w}x${h}"),
                    )
                }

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

                ImageIO.write(
                    onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(),
                    "png",
                    File(shots, "open-session-${w}x${h}.png"),
                )
            }
        }
    }

    private class SessionTestCentral(private val cashierCanIssueReceipt: Boolean) : Central {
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
            putJsonObject("snapshot") { put("version", 0); put("full_snapshot_required", true) }
            putJsonObject("signing_key") {
                put("key_id", "test")
                put("algorithm", "Ed25519")
                put("public_key", Base64.getEncoder().encodeToString(keys.public.encoded))
            }
        }

        override fun identify(device: DeviceIdentity) {}

        override suspend fun snapshot(since: Long): JsonObject {
            val locationRow = SnapshotRow(
                "location",
                LOCATION,
                null,
                buildJsonObject {
                    put("location_code", "M101-S01")
                    put("name_en", "Kuliyapitiya Town Shop")
                    put("name_si", "කුලියාපිටිය නගර සාප්පුව")
                    put("language", "SI")
                },
            )
            val operatorRows = listOf(
                SnapshotRow(
                    "operator",
                    "0190f0de-0000-7000-8000-0000000b0002",
                    null,
                    buildJsonObject {
                        put("display_name", "Nimali Jayawardena")
                        put("language", "EN")
                        put("pin_hash", "pin:1234")
                        putJsonArray("permissions") {
                            if (cashierCanIssueReceipt) {
                                add(JsonPrimitive(TillPolicy.RECEIPT_ISSUE_PERMISSION))
                            }
                        }
                    },
                ),
            )
            val tables = mapOf("location" to listOf(locationRow), "operator" to operatorRows)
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
                            put("tombstones", buildJsonArray { })
                        }
                    }
                }
                put("manifest", manifest)
                put("signature", signature)
                put("key_id", "test")
            }
        }

        override suspend fun upload(batch: JsonObject) = UploadAnswer.Acknowledged(1, 1, 0)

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
