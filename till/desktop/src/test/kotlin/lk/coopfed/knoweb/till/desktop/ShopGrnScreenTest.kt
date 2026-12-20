package lk.coopfed.knoweb.till.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Base64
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
import lk.coopfed.knoweb.till.core.port.TillClock
import lk.coopfed.knoweb.till.core.port.UploadAnswer
import lk.coopfed.knoweb.till.core.snapshot.SnapshotRow
import lk.coopfed.knoweb.till.core.snapshot.SnapshotState
import lk.coopfed.knoweb.till.core.snapshot.SnapshotVerifier
import lk.coopfed.knoweb.till.db.EncryptedJvmDatabase
import lk.coopfed.knoweb.till.db.SqlTillStore
import lk.coopfed.knoweb.till.peripherals.jvm.PreviewFolderPrinter
import lk.coopfed.knoweb.till.render.SkiaReceiptRasteriser
import lk.coopfed.knoweb.till.sync.Argon2PinVerifier
import lk.coopfed.knoweb.till.sync.JdkEd25519Verifier
import lk.coopfed.knoweb.till.ui.ShopGrnScreen
import lk.coopfed.knoweb.till.ui.TillController
import lk.coopfed.knoweb.till.ui.TillTheme

@OptIn(ExperimentalTestApi::class)
class ShopGrnScreenTest {

    private class GrnTestCentral(private val primaryTill: Boolean) : Central {
        private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

        override suspend fun enrol(
            serverUrl: String,
            deviceId: String,
            code: String,
            hardwareSerial: String,
            appVersion: String,
        ): JsonObject = buildJsonObject {
            put("device_id", "0190f0de-0000-7000-8000-0000000c0001")
            put("owner_entity_id", "0190f0de-0000-7000-8000-0000000000e3")
            put("location_id", "0190f0de-0000-7000-8000-000000000132")
            put("till_position_id", if (primaryTill) "0190f0de-0000-7000-8000-0000000d0001" else "0190f0de-0000-7000-8000-0000000d0002")
            put("position_no", if (primaryTill) 1 else 2)
            put("primary_till", primaryTill)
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
                        put("prefix", if (primaryTill) "M101-S01-T1-RCT" else "M101-S01-T2-RCT")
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
        override suspend fun snapshot(since: Long): JsonObject = buildJsonObject { }
        override suspend fun upload(batch: JsonObject): UploadAnswer = UploadAnswer.Acknowledged(0, 0, null)
        override suspend fun heartbeat(report: JsonObject): JsonObject = buildJsonObject { }
    }

    private fun setupController(primaryTill: Boolean = true): Pair<TillController, SqlTillStore> {
        val home = Files.createTempDirectory("grn-ui-test")
        val driver = EncryptedJvmDatabase.open(home.resolve("till.db"), "0f".repeat(32))
        val store = SqlTillStore(driver)
        val zone = TimeZone.of("Asia/Colombo")
        val ids = UuidV7({ System.currentTimeMillis() })
        val service = TillService(
            store,
            GrnTestCentral(primaryTill),
            SnapshotVerifier(JdkEd25519Verifier),
            Argon2PinVerifier,
            object : TillClock {
                override fun now() = Clock.System.now()
                override val zone = zone
            },
            ids,
            "0.1.0",
            trialCashierAllowed = false,
        )

        val rows = listOf(
            SnapshotRow(
                "location", "0190f0de-0000-7000-8000-000000000132", null,
                buildJsonObject {
                    put("location_code", "M101-S01")
                    put("name_en", "Isolated Test Shop")
                    put("language", "en")
                },
            ),
            SnapshotRow(
                "sku", "0190f0de-0000-7000-8000-0000000a0001", null,
                buildJsonObject {
                    put("sku_code", "RICE")
                    put("status", "ACTIVE")
                    put("short_name_en", "Samba Rice 5kg")
                    put("base_uom_code", "EA")
                    put("sold_by_weight", false)
                    put("batch_tracked", true)
                    put("expiry_tracked", true)
                    put("has_printed_mrp", true)
                    putJsonArray("barcodes") { add(buildJsonObject { put("barcode", "4790000000013") }) }
                },
            ),
            SnapshotRow(
                "sku", "0190f0de-0000-7000-8000-0000000a0003", null,
                buildJsonObject {
                    put("sku_code", "SUGR")
                    put("status", "ACTIVE")
                    put("short_name_en", "White Sugar 1kg")
                    put("base_uom_code", "EA")
                    put("sold_by_weight", false)
                    put("batch_tracked", false)
                    put("expiry_tracked", false)
                    put("has_printed_mrp", false)
                    putJsonArray("barcodes") { add(buildJsonObject { put("barcode", "4790000000037") }) }
                },
            ),
            SnapshotRow(
                "price", "p-rice", null,
                buildJsonObject {
                    put("sku_id", "0190f0de-0000-7000-8000-0000000a0001")
                    put("unit_price", "1250.00")
                },
            ),
            SnapshotRow(
                "price", "p-sugr", null,
                buildJsonObject {
                    put("sku_id", "0190f0de-0000-7000-8000-0000000a0003")
                    put("unit_price", "250.00")
                },
            ),
            SnapshotRow(
                "operator", "0190f0de-0000-7000-8000-000000000234", null,
                buildJsonObject {
                    put("display_name", "Kamal Perera")
                    put("language", "en")
                    put("pin_hash", "\$argon2id\$v=19\$m=65536,t=3,p=2\$908LNOIyKO6h79VZQmL3TA\$qZ7GKCe9DXMDVBK8w4p2u9fjfohvVFs/M2vH1syzfcQ")
                    putJsonArray("permissions") {
                        add(JsonPrimitive(TillPolicy.GRN_CONFIRM_PERMISSION))
                        add(JsonPrimitive(TillPolicy.RECEIPT_ISSUE_PERMISSION))
                    }
                },
            ),
        )

        runBlocking {
            service.enrol("http://localhost:8080", "0190f0de-0000-7000-8000-0000000c0001", "TESTCODE", "DESKTOP-T1")
            val tables = rows.groupBy { it.table }.mapValues { (_, r) -> r.associateBy { it.rowId } }
            store.saveSnapshot(SnapshotState(1L, tables, emptyList()))
            service.start()
            val op = service.catalogue.operators.first { it.userId == "0190f0de-0000-7000-8000-000000000234" }
            service.signIn(op, "5678")
        }

        val controller = TillController(
            service,
            PreviewFolderPrinter(home.resolve("print")),
            SkiaReceiptRasteriser(),
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            zone,
            syncEveryMillis = 3_600_000,
        )
        return controller to store
    }

    @Test
    fun grnValidation_enforcesTrackingFlagsAndDamagedGuard() = runComposeUiTest {
        val (controller, _) = setupController(primaryTill = true)
        setContent {
            TillTheme {
                ShopGrnScreen(controller)
            }
        }

        onNodeWithTag("grn_sku").performTextReplacement("4790000000013")
        onNodeWithText("Batch No is required for RICE").assertExists()
        onNodeWithText("Add Line").assertIsNotEnabled()

        onNodeWithTag("grn_batch_no").performTextReplacement("B-2026-12")
        onNodeWithText("Expiry Date is required for RICE").assertExists()
        onNodeWithText("Add Line").assertIsNotEnabled()

        onNodeWithTag("grn_expiry").performTextReplacement("2027-06-30")
        onNodeWithText("Printed MRP is required for RICE").assertExists()
        onNodeWithText("Add Line").assertIsNotEnabled()

        onNodeWithTag("grn_mrp").performTextReplacement("1250.00")
        onNodeWithText("Add Line").assertIsEnabled()

        // Damaged > Received must disable Add Line and show error
        onNodeWithTag("grn_received_qty").performTextReplacement("4")
        onNodeWithTag("grn_damaged_qty").performTextReplacement("5")
        onNodeWithText("Damaged Qty cannot exceed Received Qty").assertExists()
        onNodeWithText("Add Line").assertIsNotEnabled()
    }

    @Test
    fun grnWorkflow_twoStepReviewAndConfirm_recordsOfflineOutboxAndDocument() = runComposeUiTest {
        val (controller, store) = setupController(primaryTill = true)
        setContent {
            TillTheme {
                ShopGrnScreen(controller)
            }
        }

        onNodeWithTag("grn_dn_no").performTextReplacement("DN-LOCAL-2026-01")
        onNodeWithTag("grn_supplier_ref").performTextReplacement("SUP-WAYAMBA-01")
        onNodeWithTag("grn_sku").performTextReplacement("SUGR")
        onNodeWithTag("grn_expected_qty").performTextReplacement("10")
        onNodeWithTag("grn_received_qty").performTextReplacement("8")
        onNodeWithTag("grn_damaged_qty").performTextReplacement("1")
        onNodeWithTag("grn_unit_cost").performTextReplacement("210.00")

        onNodeWithText("Line Preview — Good: 7 · Variance: -2 · Status: MIXED").assertExists()
        onNodeWithText("Add Line").performClick()

        onNodeWithText("Review GRN").performClick()
        onNodeWithText("Discrepancy Status: MIXED (1 discrepant lines) · Total Cost: LKR 1680.00").assertExists()
        onNodeWithText("Confirm GRN").assertIsEnabled()
        onNodeWithText("Confirm GRN").performClick()

        waitUntil(timeoutMillis = 5_000L) {
            store.pendingOutbox(50).any { it.eventType == "grn.confirmed.v1" }
        }

        val outboxEntry = store.pendingOutbox(50).first { it.eventType == "grn.confirmed.v1" }
        assertTrue(outboxEntry.json.contains("DN-LOCAL-2026-01"))
        assertTrue(outboxEntry.json.contains("SUP-WAYAMBA-01"))
    }

    @Test
    fun grnSecondaryTill_displaysWarningAndDisablesConfirmButton() = runComposeUiTest {
        val (controller, _) = setupController(primaryTill = false)
        assertFalse(controller.isPrimaryTill)

        setContent {
            TillTheme {
                ShopGrnScreen(controller)
            }
        }

        onNodeWithText("Warning: This is a secondary till. GRN confirmation cannot be issued on this device.").assertExists()

        onNodeWithTag("grn_dn_no").performTextReplacement("DN-SEC-01")
        onNodeWithTag("grn_sku").performTextReplacement("SUGR")
        onNodeWithText("Add Line").performClick()
        onNodeWithText("Review GRN").performClick()

        onNodeWithText("Confirm GRN").assertIsNotEnabled()
    }
}
