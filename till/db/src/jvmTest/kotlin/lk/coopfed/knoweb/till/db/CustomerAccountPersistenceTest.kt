package lk.coopfed.knoweb.till.db

import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import lk.coopfed.knoweb.till.core.TillService
import lk.coopfed.knoweb.till.core.id.UuidV7
import lk.coopfed.knoweb.till.core.model.Anomaly
import lk.coopfed.knoweb.till.core.model.DeviceIdentity
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.port.Central
import lk.coopfed.knoweb.till.core.port.PinVerifier
import lk.coopfed.knoweb.till.core.port.Settings
import lk.coopfed.knoweb.till.core.port.SignatureVerifier
import lk.coopfed.knoweb.till.core.port.TillClock
import lk.coopfed.knoweb.till.core.port.UploadAnswer
import lk.coopfed.knoweb.till.core.sale.Basket
import lk.coopfed.knoweb.till.core.snapshot.SnapshotRow
import lk.coopfed.knoweb.till.core.snapshot.SnapshotState
import lk.coopfed.knoweb.till.core.snapshot.SnapshotVerifier

/**
 * Restart durability & encrypted SQLite persistence for TILL-SELL-08:
 * verifies ACCOUNT charges, CPR repayments, provisional balances, and CPR counter repair across restarts.
 */
class CustomerAccountPersistenceTest {

    private val passAllPins = PinVerifier { pin, _ -> pin == "1234" }
    private val passAllSigs = SignatureVerifier { _, _, _ -> true }
    private val fixedClock = object : TillClock {
        override fun now() = Instant.parse("2026-12-01T08:00:00Z")
        override val zone = TimeZone.of("Asia/Colombo")
    }
    private val offlineCentral = object : Central {
        override fun identify(device: DeviceIdentity) {}
        override suspend fun enrol(serverUrl: String, deviceId: String, code: String, hardwareSerial: String, appVersion: String) =
            JsonObject(emptyMap())
        override suspend fun snapshot(since: Long) = JsonObject(emptyMap())
        override suspend fun upload(batch: JsonObject): UploadAnswer = error("offline")
        override suspend fun heartbeat(report: JsonObject) = JsonObject(emptyMap())
    }

    @Test
    fun provisionalBalancesAndCprSequenceSurviveDatabaseRestartAndRepairCounters() = runBlocking {
        val dir = Files.createTempDirectory("khata-persist")
        val dbPath = dir.resolve("till.db")
        val hexKey = "ab".repeat(32)
        val acctId = "0190f0de-0000-7000-8000-000000020001"

        val device = DeviceIdentity(
            serverUrl = "http://127.0.0.1:59999",
            deviceId = "0190f0de-0000-7000-8000-0000000c0001",
            hardwareSerial = "SN-PERSIST-1",
            ownerEntityId = "0190f0de-0000-7000-8000-0000000000e3",
            locationId = "0190f0de-0000-7000-8000-000000000132",
            tillPositionId = "0190f0de-0000-7000-8000-0000000d0001",
            positionNo = 1,
            primaryTill = true,
            clientId = "device-test",
            clientSecret = "not-a-secret",
            tokenEndpoint = "http://127.0.0.1:59999/token",
            signingKeyId = "k1",
            signingPublicKey = Base64.getEncoder().encodeToString(KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public.encoded),
            receiptSeriesId = "0190f0de-0000-7000-8000-0000000e0001",
            receiptPrefix = "M101-S01-T1-RCT",
            cprSeriesId = "0190f0de-0000-7000-8000-0000000f0001",
            cprPrefix = "M101-S01-T1-CPR",
        )

        val rows = listOf(
            SnapshotRow(
                "sku", "sku-1", null,
                buildJsonObject {
                    put("sku_code", "RICE")
                    put("status", "SHARED")
                    put("short_name_en", "Rice")
                    put("base_uom_code", "EA")
                    put("sold_by_weight", false)
                    putJsonArray("barcodes") { add(buildJsonObject { put("barcode", "1001") }) }
                },
            ),
            SnapshotRow(
                "price", "p-1", null,
                buildJsonObject { put("sku_id", "sku-1"); put("unit_price", "1250.00") },
            ),
            SnapshotRow(
                "operator", "op-1", null,
                buildJsonObject {
                    put("display_name", "Cashier One")
                    put("language", "en")
                    put("pin_hash", "ignored")
                    putJsonArray("permissions") { add(JsonPrimitive("pos.receipt.issue")) }
                },
            ),
            SnapshotRow(
                "customer", "cust-1", null,
                buildJsonObject {
                    put("display_name", "Sita Kumari")
                    put("language", "si")
                    put("phone", "0771234567")
                    put("account_id", acctId)
                    put("account_no", "A00001")
                    put("credit_limit", "15000.00")
                    put("balance", "1000.00")
                    put("offline_cap", "5000.00")
                    put("hard_block", true)
                    put("status", "OPEN")
                },
            ),
            SnapshotRow(
                "customer", "cust-soft", null,
                buildJsonObject {
                    put("display_name", "Kamala Soft")
                    put("language", "en")
                    put("phone", "0765551122")
                    put("account_id", "0190f0de-0000-7000-8000-000000020003")
                    put("account_no", "A00003")
                    put("credit_limit", "5000.00")
                    put("balance", "4800.00")
                    put("offline_cap", "3000.00")
                    put("hard_block", false)
                    put("status", "OPEN")
                },
            ),
        )

        val softAcctId = "0190f0de-0000-7000-8000-000000020003"
        val snapshotState = SnapshotState(1L, rows.groupBy { it.table }.mapValues { (_, list) -> list.associateBy { it.rowId } }, emptyList())

        // Session 1: sell on account (+1250), sell soft-limit breach (+1250 -> 6050 > 5000), take CPR (-400)
        EncryptedJvmDatabase.open(dbPath, hexKey).use { driver ->
            val store = SqlTillStore(driver)
            store.putSetting(Settings.DEVICE, Json.encodeToString(DeviceIdentity.serializer(), device))
            store.putSetting(Settings.NEXT_DEVICE_SEQ, "1")
            store.putSetting(Settings.NEXT_RECEIPT_NUMBER, "1")
            store.putSetting(Settings.docNumberKey("CPR"), "1")
            store.saveSnapshot(snapshotState)

            val service = TillService(store, offlineCentral, SnapshotVerifier(passAllSigs), passAllPins, fixedClock, UuidV7({ fixedClock.now().toEpochMilliseconds() }), "0.1.0")
            service.start()
            service.signIn(service.catalogue.operators.single(), "1234")
            service.openSession(Money.parse("2000.00"))

            val basket = Basket().apply { add(service.catalogue.byBarcode("1001")!!, Money.parse("1250.00")) }
            service.sellForAccount(basket, acctId)
            val softBasket = Basket().apply { add(service.catalogue.byBarcode("1001")!!, Money.parse("1250.00")) }
            val softReceipt = service.sellForAccount(softBasket, softAcctId)
            assertEquals(1, softReceipt.accountWarnings.size)
            val cpr = service.recordCustomerRepayment(acctId, Money.parse("400.00"))
            assertEquals(1L, cpr.docNumber)
            assertEquals(Money.parse("1850.00"), cpr.balanceAfter)

            // Simulate corrupted counter behind max issued CPR before shutdown
            store.putSetting(Settings.docNumberKey("CPR"), "1")
        }

        // Session 2: reopen DB, verify restart recovery, soft warning persistence, ZReport cash, & repaired CPR counter
        EncryptedJvmDatabase.open(dbPath, hexKey).use { driver ->
            val store = SqlTillStore(driver)
            val service = TillService(store, offlineCentral, SnapshotVerifier(passAllSigs), passAllPins, fixedClock, UuidV7({ fixedClock.now().toEpochMilliseconds() }), "0.1.0")
            service.start()
            service.signIn(service.catalogue.operators.single(), "1234")

            val recovered = service.customerAccountView(acctId)!!
            assertEquals(Money.parse("1850.00"), recovered.provisionalBalance)
            assertEquals(Money.parse("1250.00"), recovered.pendingCharges)
            assertEquals(Money.parse("400.00"), recovered.pendingRepayments)
            val softRecovered = service.customerAccountView(softAcctId)!!
            assertEquals(Money.parse("6050.00"), softRecovered.provisionalBalance)

            val openSession = store.openSession()!!
            val persistedReceipts = store.receiptsOfSession(openSession.sessionId)
            assertEquals(2, persistedReceipts.size)
            assertEquals(1, persistedReceipts.last().accountWarnings.size)
            assertEquals(1, store.customerPaymentsOfSession(openSession.sessionId).size)
            assertNotNull(store.anomalies(10).firstOrNull { it.kind == Anomaly.COUNTER_REPAIRED && it.reason == "CPR_NUMBER" })

            val nextCpr = service.recordCustomerRepayment(acctId, Money.parse("150.00"))
            assertEquals(2L, nextCpr.docNumber)
            assertEquals(Money.parse("1700.00"), nextCpr.balanceAfter)
            assertTrue(store.pendingCount() >= 5)

            // Z-report includes 400 + 150 = 550 cash repayments -> expected cash = 2000 float + 550 = 2550
            val closed = service.closeSession(Money.parse("2550.00"))
            assertEquals(Money.parse("550.00"), closed.cashRepayments)
            assertEquals(Money.parse("2550.00"), closed.expectedCash)
            assertEquals(Money.ZERO, closed.variance)
        }
    }
}
