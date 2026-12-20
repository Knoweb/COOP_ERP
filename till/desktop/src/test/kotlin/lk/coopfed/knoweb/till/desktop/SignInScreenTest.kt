package lk.coopfed.knoweb.till.desktop

import androidx.compose.ui.graphics.toAwtImage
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
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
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
import lk.coopfed.knoweb.till.core.port.PinVerifier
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
class SignInScreenTest {

    private val shots = File("build/ui-screens").apply { mkdirs() }

    private fun newSignedInShopController(operatorCount: Int = 10): TillController {
        val home = Files.createTempDirectory("till-signin-ui")
        val driver = EncryptedJvmDatabase.open(home.resolve("till.db"), "0f".repeat(32))
        val zone = TimeZone.of("Asia/Colombo")
        val central = OperatorsCentral(operatorCount)
        val pinVerifier = object : PinVerifier {
            override fun verify(pin: String, encodedHash: String): Boolean = encodedHash == "pin:$pin"
        }
        val service = TillService(
            SqlTillStore(driver),
            central,
            SnapshotVerifier(JdkEd25519Verifier),
            pinVerifier,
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
    fun twoStepOperatorLauncherRequiresSelectionBeforePinAndSignsIn() = runComposeUiTest {
        val controller = newSignedInShopController(operatorCount = 10)
        setContent {
            TillApp(
                controller,
                EnrolDefaults(deviceId = OperatorsCentral.DEVICE, code = "SIGNIN-TEST"),
            )
        }

        // Enrol once to land on Screen 02 with 10 shop operators
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Enrol and take the snapshot")).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasText("Enrol and take the snapshot")).performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("Shop Operators")).fetchSemanticsNodes().isNotEmpty() }

        onAllNodes(hasText("කුලියාපිටිය නගර සාප්පුව")).onFirst().assertExists()
        onAllNodes(hasText("10")).onFirst().assertExists()
        // Initial launcher must NOT pre-select any operator or open the PIN dialog
        assertEquals(0, onAllNodes(hasText("Operator Sign In")).fetchSemanticsNodes().size)
        assertEquals(0, onAllNodes(hasText("PIN for Kamal Perera")).fetchSemanticsNodes().size)

        ImageIO.write(
            onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(),
            "png",
            File(shots, "2a-sign-in-launcher.png"),
        )

        // Search operator and clear search
        onNode(hasSetTextAction() and hasContentDescription("Search operator"))
            .performTextReplacement("Kamal")
        onNode(hasText("1/10")).assertExists()
        onAllNodes(hasText("Clear") and hasClickAction()).onFirst().performClick()
        onAllNodes(hasText("10")).onFirst().assertExists()

        // Clicking an operator opens the PIN dialog
        onNode(hasText("Kamal Perera") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("PIN for Kamal Perera")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Operator Sign In")).assertExists()
        onNode(hasText("Sign in") and hasClickAction()).assertIsNotEnabled()

        // Wrong PIN renders inline inside the PIN dialog; returning to launcher clears it
        listOf("9", "9", "9", "9").forEach { digit ->
            onNode(hasText(digit, substring = false) and hasClickAction() and !hasSetTextAction()).performClick()
        }
        onNode(hasText("Sign in") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("Wrong PIN", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }

        onNode(hasText("← All operators") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("Operator Sign In")).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(0, onAllNodes(hasText("Wrong PIN", substring = true)).fetchSemanticsNodes().size)

        // Select Kamal again, enter valid PIN via keypad, verify Show/Hide and sign in
        onNode(hasText("Kamal Perera") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("PIN for Kamal Perera")).fetchSemanticsNodes().isNotEmpty()
        }
        listOf("1", "2", "3", "4").forEach { digit ->
            onNode(hasText(digit, substring = false) and hasClickAction() and !hasSetTextAction()).performClick()
        }
        onNode(hasText("Show") and hasClickAction()).performClick()
        onNode(hasText("Hide") and hasClickAction()).assertExists()
        onNode(hasText("Sign in") and hasClickAction()).assertIsEnabled()

        ImageIO.write(
            onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(),
            "png",
            File(shots, "2b-sign-in-operators.png"),
        )

        onNode(hasText("Sign in") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.OPEN_SESSION }
        assertEquals("Kamal Perera", controller.operatorName)
    }

    @Test
    fun twoOperatorShopLauncherStartsUnselected() = runComposeUiTest {
        val controller = newSignedInShopController(operatorCount = 2)
        setContent {
            TillApp(
                controller,
                EnrolDefaults(deviceId = OperatorsCentral.DEVICE, code = "SIGNIN-TWO"),
            )
        }

        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Enrol and take the snapshot")).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasText("Enrol and take the snapshot")).performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("Shop Operators")).fetchSemanticsNodes().isNotEmpty() }

        assertEquals(0, onAllNodes(hasText("Operator Sign In")).fetchSemanticsNodes().size)
        onNode(hasText("Kamal Perera") and hasClickAction()).assertExists()
        onNode(hasText("Nimali Jayawardena") and hasClickAction()).assertExists()

        ImageIO.write(
            onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(),
            "png",
            File(shots, "2c-sign-in-two-operators.png"),
        )

        onNode(hasText("Nimali Jayawardena") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("PIN for Nimali Jayawardena")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private class OperatorsCentral(private val operatorCount: Int = 10) : Central {
        private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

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
            val names = listOf(
                "Kamal Perera" to true,
                "Nimali Jayawardena" to false,
                "Ruwan Bandara" to false,
                "Sanduni Silva" to true,
                "Tharindu Fernando" to false,
                "Dilani Wijesinghe" to false,
                "Kasun Senanayake" to false,
                "Madhavi Herath" to false,
                "Chamara Gunasekara" to false,
                "Anushka Rajapaksa" to false,
            ).take(operatorCount)
            val operatorRows = names.mapIndexed { idx, (name, supervisor) ->
                val suffix = (idx + 1).toString().padStart(2, '0')
                SnapshotRow(
                    "operator",
                    "0190f0de-0000-7000-8000-0000000b00$suffix",
                    null,
                    buildJsonObject {
                        put("display_name", name)
                        put("language", "EN")
                        put("pin_hash", "pin:1234")
                        putJsonArray("permissions") {
                            if (supervisor) {
                                add(JsonPrimitive(TillPolicy.SUPERVISOR_PERMISSION))
                            }
                        }
                    },
                )
            }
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

        override suspend fun upload(batch: JsonObject): UploadAnswer {
            return UploadAnswer.Acknowledged(1, 1, 0)
        }

        override suspend fun heartbeat(report: JsonObject) = buildJsonObject { put("snapshot_version", 1000) }

        companion object {
            const val DEVICE = "0190f0de-0000-7000-8000-0000000c0001"
            const val LOCATION = "0190f0de-0000-7000-8000-000000000132"
        }
    }
}
