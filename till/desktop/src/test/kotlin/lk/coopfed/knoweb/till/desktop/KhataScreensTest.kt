package lk.coopfed.knoweb.till.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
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
import lk.coopfed.knoweb.till.ui.TillApp
import lk.coopfed.knoweb.till.ui.TillController
import lk.coopfed.knoweb.till.ui.TillTheme

@OptIn(ExperimentalTestApi::class)
class KhataScreensTest {

    private class KhataTestCentral : Central {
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
            put("till_position_id", "0190f0de-0000-7000-8000-0000000d0001")
            put("position_no", 1)
            put("primary_till", true)
            putJsonObject("credential") {
                put("client_id", "device-test")
                put("client_secret", "not-a-secret")
                put("token_endpoint", "http://localhost/token")
            }
            put("next_device_seq", 1)
            putJsonArray("series") {
                add(buildJsonObject {
                    put("series_id", "0190f0de-0000-7000-8000-0000000e0001")
                    put("doc_type_code", "RCT")
                    put("scope", "TILL_POSITION")
                    put("prefix", "M101-S01-T1-RCT")
                    put("next_number", 1)
                })
                add(buildJsonObject {
                    put("series_id", "0190f0de-0000-7000-8000-0000000f0001")
                    put("doc_type_code", "CPR")
                    put("scope", "TILL_POSITION")
                    put("prefix", "M101-S01-T1-CPR")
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
        override suspend fun upload(batch: JsonObject): UploadAnswer = UploadAnswer.Acknowledged(0, 0, null)
        override suspend fun heartbeat(report: JsonObject): JsonObject = buildJsonObject { }
    }

    private fun setupSignedInController(): Triple<TillController, SqlTillStore, TillService> {
        val home = Files.createTempDirectory("khata-ui-test")
        val driver = EncryptedJvmDatabase.open(home.resolve("till.db"), "1f".repeat(32))
        val store = SqlTillStore(driver)
        val zone = TimeZone.of("Asia/Colombo")
        val ids = UuidV7({ System.currentTimeMillis() })
        val service = TillService(
            store,
            KhataTestCentral(),
            SnapshotVerifier(JdkEd25519Verifier),
            Argon2PinVerifier,
            object : TillClock {
                override fun now() = Clock.System.now()
                override val zone = zone
            },
            ids,
            "0.1.0",
            trialCashierAllowed = true,
        )

        val rows = listOf(
            SnapshotRow(
                "location", "0190f0de-0000-7000-8000-000000000132", null,
                buildJsonObject {
                    put("location_code", "S01")
                    put("name_en", "Kuliyapitiya town shop")
                    put("language", "en")
                },
            ),
            SnapshotRow(
                "sku", "sku-rice", null,
                buildJsonObject {
                    put("sku_code", "RICE")
                    put("status", "ACTIVE")
                    put("short_name_en", "Samba Rice 5kg")
                    put("base_uom_code", "EA")
                    put("sold_by_weight", false)
                    putJsonArray("barcodes") { add(buildJsonObject { put("barcode", "4790000000013") }) }
                },
            ),
            SnapshotRow(
                "price", "p-rice", null,
                buildJsonObject { put("sku_id", "sku-rice"); put("unit_price", "1250.00") },
            ),
            SnapshotRow(
                "operator", "op-cashier", null,
                buildJsonObject {
                    put("display_name", "Nimali Cashier")
                    put("language", "en")
                    put("pin_hash", "\$argon2id\$v=19\$m=65536,t=3,p=2\$YKJZ+HhfOVd56BBEjJSQog\$rSa2t8Zor0Ml+6eOsWnoXzGZd2dXY40RamtRuM3Nk5o")
                    putJsonArray("permissions") { add(JsonPrimitive(TillPolicy.RECEIPT_ISSUE_PERMISSION)) }
                },
            ),
            SnapshotRow(
                "customer", "cust-sita", null,
                buildJsonObject {
                    put("display_name", "Sita Kumari")
                    put("language", "en")
                    put("phone", "0771234567")
                    put("account_id", "acct-sita")
                    put("account_no", "A00001")
                    put("credit_limit", "15000.00")
                    put("balance", "1000.00")
                    put("offline_cap", "5000.00")
                    put("hard_block", true)
                    put("status", "OPEN")
                },
            ),
            SnapshotRow(
                "customer", "cust-sunil", null,
                buildJsonObject {
                    put("display_name", "Sunil Bandara")
                    put("language", "en")
                    put("phone", "0724449988")
                    put("account_id", "acct-sunil")
                    put("account_no", "A00004")
                    put("credit_limit", "10000.00")
                    put("balance", "2200.00")
                    put("offline_cap", "3000.00")
                    put("hard_block", true)
                    put("status", "SUSPENDED")
                },
            ),
        )

        val printerDir = home.resolve("prints")
        val controller = TillController(
            service,
            PreviewFolderPrinter(printerDir),
            SkiaReceiptRasteriser(),
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            zone,
            syncEveryMillis = 3_600_000,
        )

        runBlocking {
            service.enrol("http://localhost:8080", "d1", "C1", "SN1")
            store.saveSnapshot(SnapshotState(1L, rows.groupBy { it.table }.mapValues { (_, l) -> l.associateBy { it.rowId } }, emptyList()))
            service.start()
        }

        controller.start()
        return Triple(controller, store, service)
    }

    @Test
    fun accountPayDialogAndKhataRepaymentDialogCompleteTransactionsEndToEnd() = runComposeUiTest {
        val (controller, store, _) = setupSignedInController()
        setContent { TillTheme { TillApp(controller) } }

        waitUntil(timeoutMillis = 10_000) { controller.screen == lk.coopfed.knoweb.till.ui.Screen.SIGN_IN && !controller.busy }
        controller.signIn(controller.operators.single(), "1234")
        waitUntil(timeoutMillis = 15_000) { controller.screen == lk.coopfed.knoweb.till.ui.Screen.OPEN_SESSION && !controller.busy }
        controller.openSession("2000.00")
        waitUntil(timeoutMillis = 10_000) { controller.screen == lk.coopfed.knoweb.till.ui.Screen.SELL && !controller.busy }

        // Add rice to basket and open Account / Khata dialog
        controller.scan("4790000000013")
        waitUntil(timeoutMillis = 5_000) { controller.lines.size == 1 }
        onNodeWithText("Account / Khata (F6)").performClick()

        // Wait for customers to load, verify suspended Sunil disables completion while Sita enables it
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Sunil Bandara · A00004").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Sunil Bandara · A00004").performClick()
        onNodeWithText("Complete Account Sale").assertIsNotEnabled()

        onNodeWithText("Sita Kumari · A00001").performClick()
        onNodeWithText("Complete Account Sale").assertIsEnabled()
        onNodeWithText("Complete Account Sale").performClick()

        waitUntil(timeoutMillis = 5_000) { controller.lastReceipt != null && !controller.busy }
        assertEquals("A00001", controller.selectedCustomer?.account?.accountNo)
        assertEquals("2250.00", controller.selectedCustomer?.provisionalBalance?.plain())

        // Now record a cash khata repayment via Khata Repayment (F9)
        onNodeWithText("Khata Repayment (F9)").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Record Payment & Print").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Amount (LKR)").performTextReplacement("500.00")
        onNodeWithText("Record Payment & Print").assertIsEnabled()
        onNodeWithText("Record Payment & Print").performClick()

        waitUntil(timeoutMillis = 5_000) { controller.lastRepayment != null && !controller.busy }
        assertEquals("M101-S01-T1-CPR-1", controller.lastRepayment!!.docNumberDisplay)
        assertEquals("1750.00", controller.lastRepayment!!.balanceAfter.plain())
        assertTrue(store.pendingOutboxOfTypes(setOf("customer_payment.issued.v1")).size == 1)

        // Retrying the same repayment operationId through the controller must never create a duplicate CPR
        val retryOpId = "0190f0de-0000-7000-8000-000000099901"
        controller.recordKhataRepayment("acct-sita", "250.00", reference = "RETRY-1", operationId = retryOpId)
        waitUntil(timeoutMillis = 5_000) { !controller.busy && controller.lastRepayment?.docNumberDisplay == "M101-S01-T1-CPR-2" }
        assertEquals("1500.00", controller.selectedCustomer?.provisionalBalance?.plain())

        controller.recordKhataRepayment("acct-sita", "250.00", reference = "RETRY-1", operationId = retryOpId)
        waitUntil(timeoutMillis = 5_000) { !controller.busy && controller.messageIsError }
        assertTrue(controller.message?.contains("already recorded") == true)
        assertEquals("1500.00", controller.selectedCustomer?.provisionalBalance?.plain())
        assertEquals(2, store.pendingOutboxOfTypes(setOf("customer_payment.issued.v1")).size)
    }
}
