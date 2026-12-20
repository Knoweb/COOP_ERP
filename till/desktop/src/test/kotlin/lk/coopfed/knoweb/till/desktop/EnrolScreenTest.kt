package lk.coopfed.knoweb.till.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import lk.coopfed.knoweb.till.core.TillService
import lk.coopfed.knoweb.till.core.id.UuidV7
import lk.coopfed.knoweb.till.core.model.DeviceIdentity
import lk.coopfed.knoweb.till.core.port.Central
import lk.coopfed.knoweb.till.core.port.CentralRefused
import lk.coopfed.knoweb.till.core.port.TillClock
import lk.coopfed.knoweb.till.core.port.UploadAnswer
import lk.coopfed.knoweb.till.core.snapshot.SnapshotVerifier
import lk.coopfed.knoweb.till.db.EncryptedJvmDatabase
import lk.coopfed.knoweb.till.db.SqlTillStore
import lk.coopfed.knoweb.till.peripherals.jvm.PreviewFolderPrinter
import lk.coopfed.knoweb.till.render.SkiaReceiptRasteriser
import lk.coopfed.knoweb.till.sync.Argon2PinVerifier
import lk.coopfed.knoweb.till.sync.JdkEd25519Verifier
import lk.coopfed.knoweb.till.ui.EnrolDefaults
import lk.coopfed.knoweb.till.ui.TillApp
import lk.coopfed.knoweb.till.ui.TillController

@OptIn(ExperimentalTestApi::class)
class EnrolScreenTest {

    private fun newTestContext(refuseEnrol: Boolean = false): Pair<TillController, RecordingCentral> {
        val home = Files.createTempDirectory("till-enrol-ui")
        val driver = EncryptedJvmDatabase.open(home.resolve("till.db"), "0f".repeat(32))
        val zone = TimeZone.of("Asia/Colombo")
        val central = RecordingCentral(refuseEnrol)
        val service = TillService(
            SqlTillStore(driver),
            central,
            SnapshotVerifier(JdkEd25519Verifier),
            Argon2PinVerifier,
            object : TillClock {
                override fun now() = Clock.System.now()
                override val zone = zone
            },
            UuidV7({ System.currentTimeMillis() }),
            "0.1.0",
            trialCashierAllowed = true,
        )
        val controller = TillController(
            service,
            PreviewFolderPrinter(home.resolve("print")),
            SkiaReceiptRasteriser(),
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            zone,
            syncEveryMillis = 3_600_000,
        )
        return controller to central
    }

    @Test
    fun headerAndFormValidationMatchWebErpContract() = runComposeUiTest {
        val (controller, _) = newTestContext()
        setContent {
            TillApp(controller, EnrolDefaults(serverUrl = "http://localhost:8080", deviceId = "", code = ""))
        }

        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Enrol this till")).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasText("Co-op")).assertExists()
        onNode(hasText("ERP")).assertExists()
        onNode(hasText("Point of Sale")).assertExists()
        onNode(hasText("Device: Not enrolled")).assertExists()
        onNode(hasText("Not synced yet · 0 to upload · snapshot v0")).assertExists()

        onNode(hasText("Enrol and take the snapshot")).assertIsNotEnabled()
        onNode(hasText("Central server address, device id, and one-time code are required to enrol.")).assertExists()

        onNode(hasSetTextAction() and hasContentDescription("Device id"))
            .performTextReplacement("0190f0de-0000-7000-8000-0000000c0001")
        onNode(hasText("Enrol and take the snapshot")).assertIsNotEnabled()

        onNode(hasSetTextAction() and hasContentDescription("One-time code"))
            .performTextReplacement("CODE-9999")
        onNode(hasText("Enrol and take the snapshot")).assertIsEnabled()
    }

    @Test
    fun compactWindowSubmitsEnrolValuesAndDisplaysErrors() = runComposeUiTest {
        val (controller, central) = newTestContext(refuseEnrol = true)
        setContent {
            Box(Modifier.size(560.dp, 680.dp)) {
                TillApp(
                    controller,
                    EnrolDefaults(
                        serverUrl = "http://localhost:8080",
                        deviceId = "0190f0de-0000-7000-8000-0000000c0099",
                        code = "ONCE-42",
                        hardwareSerial = "DESKTOP-TRIAL-S01",
                    ),
                )
            }
        }

        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Enrol this till")).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasText("Enrol and take the snapshot"))
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        waitUntil(timeoutMillis = 10_000) { central.lastEnrolArgs != null }
        assertEquals(
            listOf("http://localhost:8080", "0190f0de-0000-7000-8000-0000000c0099", "ONCE-42", "DESKTOP-TRIAL-S01"),
            central.lastEnrolArgs,
        )
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("The enrolment code has expired", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private class RecordingCentral(private val refuseEnrol: Boolean) : Central {
        var lastEnrolArgs: List<String>? = null

        override suspend fun enrol(
            serverUrl: String,
            deviceId: String,
            code: String,
            hardwareSerial: String,
            appVersion: String,
        ): JsonObject {
            lastEnrolArgs = listOf(serverUrl, deviceId, code, hardwareSerial)
            if (refuseEnrol) {
                throw CentralRefused(422, "The enrolment code has expired")
            }
            return buildJsonObject {
                put("device_id", deviceId)
                put("owner_entity_id", "0190f0de-0000-7000-8000-0000000000e3")
                put("location_id", "0190f0de-0000-7000-8000-000000000132")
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
                    put("full_snapshot_required", false)
                }
                putJsonObject("signing_key") {
                    put("key_id", "test")
                    put("algorithm", "Ed25519")
                    put("public_key", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
                }
            }
        }

        override fun identify(device: DeviceIdentity) {}
        override suspend fun snapshot(since: Long) = throw UnsupportedOperationException()
        override suspend fun upload(batch: JsonObject): UploadAnswer = throw UnsupportedOperationException()
        override suspend fun heartbeat(report: JsonObject) = buildJsonObject { }
    }
}
