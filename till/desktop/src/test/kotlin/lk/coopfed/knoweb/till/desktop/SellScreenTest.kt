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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.port.Central
import lk.coopfed.knoweb.till.core.port.CentralUnreachable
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
class SellScreenTest {

    private val shots = File("build/ui-screens").apply { mkdirs() }

    private fun newController(central: SellTestCentral = SellTestCentral()): TillController {
        val home = Files.createTempDirectory("till-sell-ui")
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

    private fun androidx.compose.ui.test.ComposeUiTest.enterSalesSession(code: String) {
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

    @Test
    fun emptyBasketFocusEnabledStatesSearchStepperCustomerAndShortcutsWork() = runComposeUiTest {
        val central = SellTestCentral()
        val controller = newController(central)
        setContent {
            TillApp(
                controller,
                EnrolDefaults(deviceId = SellTestCentral.DEVICE, code = "SELL-1"),
            )
        }
        enterSalesSession("SELL-1")

        // Header branding + original logo + cashier/register identity
        onNode(hasContentDescription("Co-op ERP logo")).assertExists()
        onNode(hasText("Co-op ERP")).assertExists()
        onNode(hasText("POS")).assertExists()
        onNode(hasText("Nimali Jayawardena")).assertExists()
        onNode(hasText("M101-S01-T2-RCT · DESKTOP-TRIAL-S01")).assertExists()

        // Empty basket UI and disabled payment/sale actions
        onNode(hasText("Your basket is empty")).assertExists()
        onNode(hasText("Scan an item to begin a sale")).assertExists()
        onNode(hasText("LKR 0.00")).assertExists()
        onAllNodes(hasText("0 lines")).onFirst().assertExists()

        onNode(hasText("Cash") and hasClickAction()).assertIsNotEnabled()
        onNode(hasText("Card") and hasClickAction()).assertIsNotEnabled()
        onNode(hasText("Wallet") and hasClickAction()).assertIsNotEnabled()
        onNode(hasText("QR") and hasClickAction()).assertIsNotEnabled()
        onNode(hasText("Park sale") and hasClickAction()).assertIsNotEnabled()
        onNode(hasText("Clear the sale") and hasClickAction()).assertIsNotEnabled()
        onNode(hasText("Reprint last receipt") and hasClickAction()).assertIsNotEnabled()

        onNode(hasText("Parked sales") and hasClickAction()).assertIsEnabled()
        onNode(hasText("Drop") and hasClickAction()).assertIsEnabled()
        onNode(hasText("Pay-out") and hasClickAction()).assertIsEnabled()
        onNode(hasText("Close the session") and hasClickAction()).assertIsEnabled()

        // Scanner keeps initial keyboard focus
        val scanField = onNode(hasSetTextAction() and hasText("Scan or type a barcode or name, then Enter"))
        scanField.assertIsFocused()

        // Member selection scans member barcode cleanly and General clears it
        onNode(hasText("Member") and hasClickAction()).performClick()
        val memberField = onNode(hasSetTextAction() and hasText("Scan or enter Member card barcode, then Enter"))
        memberField.performTextInput("MEM-101")
        memberField.performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Member applied · MEM-101")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("MEMBER", controller.customerClass)

        onNode(hasText("General") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            controller.customerClass == null
        }
        assertNull(controller.customerClass)

        // Add items via barcode Enter and live name search dropdown
        val activeScan = onNode(hasSetTextAction() and hasText("Scan or type a barcode or name, then Enter"))
        activeScan.performTextInput("4790000000013")
        activeScan.performKeyInput { pressKey(Key.Enter) }
        activeScan.performTextInput("sunlight")
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Sunlight soap 100g")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Sunlight soap 100g") and hasClickAction()).performClick()

        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("LKR 1,470.00")).fetchSemanticsNodes().isNotEmpty()
        }

        // Increment quantity via stepper (+): Samba 1,290 -> 2 * 1,290 = 2,580; + 180 = 2,760
        onNode(hasContentDescription("Increase quantity of Samba rice 5 kg")).performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("LKR 2,760.00")).fetchSemanticsNodes().isNotEmpty()
        }

        // Online: Cash, Card, Wallet, QR are all enabled
        onNode(hasText("Cash") and hasClickAction()).assertIsEnabled()
        onNode(hasText("Card") and hasClickAction()).assertIsEnabled()
        onNode(hasText("Wallet") and hasClickAction()).assertIsEnabled()
        onNode(hasText("QR") and hasClickAction()).assertIsEnabled()

        // Offline transition: create an unuploaded drop fact while central is unreachable so upload fails -> offline
        central.failSync = true
        onNode(hasText("Drop") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Cash Drop (Safe)")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasSetTextAction() and hasText("Amount (LKR)")).performTextReplacement("100")
        onNode(hasSetTextAction() and hasText("Reason (mandatory)")).performTextReplacement("Safe drop")
        onNode(hasText("Confirm & Print") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Offline · Cash only")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Cash") and hasClickAction()).assertIsEnabled()
        onNode(hasText("Card") and hasClickAction()).assertIsNotEnabled()
        onNode(hasText("Wallet") and hasClickAction()).assertIsNotEnabled()
        onNode(hasText("QR") and hasClickAction()).assertIsNotEnabled()

        // Restore online before shortcuts verification
        central.failSync = false
        onNode(hasText("Sync now") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            controller.status.online == true && !controller.busy
        }
        activeScan.assertIsFocused()

        // Verify F7 Drop, F8 Pay-out, F3 Card, F2 Cash shortcuts
        activeScan.performKeyInput { pressKey(Key.F7) }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Cash Drop (Safe)")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Cancel") and hasClickAction()).performClick()

        activeScan.performKeyInput { pressKey(Key.F8) }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Cash Pay-out")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Cancel") and hasClickAction()).performClick()

        activeScan.performKeyInput { pressKey(Key.F3) }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Card Payment: LKR 2,760.00")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Cancel (Esc)") and hasClickAction()).performClick()

        activeScan.performKeyInput { pressKey(Key.F2) }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Cash: LKR 2,760.00")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasSetTextAction() and hasText("Cash given (LKR)")).performTextReplacement("3000")
        onNode(hasText("Complete (Enter)") and hasClickAction()).performClick()

        waitUntil(timeoutMillis = 5_000) {
            controller.lastReceipt != null && controller.lines.isEmpty()
        }
        assertEquals(Money(276000), controller.lastReceipt?.gross)

        // Reprint enabled after first receipt
        onNode(hasText("Reprint ", substring = true) and hasClickAction()).assertIsEnabled()

        // F10 closes into CloseSessionScreen
        activeScan.performKeyInput { pressKey(Key.F10) }
        waitUntil(timeoutMillis = 5_000) {
            controller.screen == Screen.CLOSE_SESSION
        }
    }

    @Test
    fun capturesSalesWorkspaceScreenshotsAtStandardDesktopResolutions() {
        val resolutions = listOf(1280 to 720, 1366 to 768, 1536 to 864, 1920 to 1080)
        resolutions.forEach { (w, h) ->
            @Suppress("DEPRECATION")
            runDesktopComposeUiTest(width = w, height = h) {
                val controller = newController()
                setContent {
                    TillApp(
                        controller,
                        EnrolDefaults(deviceId = SellTestCentral.DEVICE, code = "SHOT-${w}x${h}"),
                    )
                }
                enterSalesSession("SHOT-${w}x${h}")

                ImageIO.write(
                    onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(),
                    "png",
                    File(shots, "sell-empty-${w}x${h}.png"),
                )

                val scan = onNode(hasSetTextAction() and hasText("Scan or type a barcode or name, then Enter"))
                scan.performTextInput("4790000000013")
                scan.performKeyInput { pressKey(Key.Enter) }
                scan.performTextInput("4790000000020")
                scan.performKeyInput { pressKey(Key.Enter) }
                scan.performTextInput("4790000000037")
                scan.performKeyInput { pressKey(Key.Enter) }
                waitUntil(timeoutMillis = 5_000) {
                    onAllNodes(hasText("LKR 2,620.00")).fetchSemanticsNodes().isNotEmpty()
                }

                ImageIO.write(
                    onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(),
                    "png",
                    File(shots, "sell-populated-${w}x${h}.png"),
                )
            }
        }
    }

    private class SellTestCentral : Central {
        private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        @Volatile var failSync: Boolean = false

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
                sku("0190f0de-0000-7000-8000-0000000a0002", "Nadu rice 5 kg", "නාඩු සහල් 5 kg", "4790000000020", "RICE-02", "1150.00"),
                sku("0190f0de-0000-7000-8000-0000000a0003", "Sunlight soap 100g", "සන්ලයිට් සබන් 100g", "4790000000037", "SOAP-03", "180.00"),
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
            val memberRows = listOf(
                SnapshotRow(
                    "member_discount_eligibility",
                    "m-101",
                    null,
                    buildJsonObject {
                        put("member_no", "MEM-101")
                        put("active", true)
                    },
                ),
            )
            val employeeRows = listOf(
                SnapshotRow(
                    "employee_discount_eligibility",
                    "e-007",
                    null,
                    buildJsonObject {
                        put("employee_no", "EMP-007")
                        put("active", true)
                    },
                ),
            )
            val tables = mapOf(
                "location" to locationRows,
                "operator" to operatorRows,
                "sku" to skus.map { it.first },
                "price" to priceRows,
                "member_discount_eligibility" to memberRows,
                "employee_discount_eligibility" to employeeRows,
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
            if (failSync) throw CentralUnreachable("Simulated offline")
            val first = (batch.getValue("first_seq") as JsonPrimitive).content.toLong()
            val count = (batch.getValue("events") as JsonArray).size
            return UploadAnswer.Acknowledged(first + count - 1, 1000, 0)
        }

        override suspend fun heartbeat(report: JsonObject): JsonObject {
            if (failSync) throw CentralUnreachable("Simulated offline")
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
