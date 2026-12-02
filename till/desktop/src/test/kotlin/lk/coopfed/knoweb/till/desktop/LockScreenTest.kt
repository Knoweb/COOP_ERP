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
import kotlin.test.assertNotNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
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
class LockScreenTest {

    private val shots = File("build/ui-screens").apply { mkdirs() }

    private class MutableTestClock(
        private var currentInstant: Instant = Clock.System.now(),
        private var currentUptimeMs: Long = 10_000L,
        override val zone: TimeZone = TimeZone.of("Asia/Colombo"),
    ) : TillClock {
        override fun now(): Instant = currentInstant
        override fun elapsedMillis(): Long = currentUptimeMs

        fun advanceUptime(millis: Long) {
            currentUptimeMs += millis
            currentInstant = Instant.fromEpochMilliseconds(currentInstant.toEpochMilliseconds() + millis)
        }
    }

    private fun newController(clock: MutableTestClock = MutableTestClock()): TillController {
        val home = Files.createTempDirectory("till-lock-ui")
        val driver = EncryptedJvmDatabase.open(home.resolve("till.db"), "0f".repeat(32))
        val service = TillService(
            SqlTillStore(driver),
            LockTestCentral(),
            SnapshotVerifier(JdkEd25519Verifier),
            { pin, encodedHash -> encodedHash == "pin:$pin" },
            clock,
            UuidV7({ System.currentTimeMillis() }),
            "0.1.0",
            basePolicy = TillPolicy(idleLock = 5.minutes),
            trialCashierAllowed = false,
        )
        return TillController(
            service,
            PreviewFolderPrinter(home.resolve("print")),
            SkiaReceiptRasteriser(),
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            clock.zone,
            syncEveryMillis = 3_600_000,
        )
    }

    private fun androidx.compose.ui.test.ComposeUiTest.signInOpenSessionAddItemAndLock() {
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

        // Scan an item so basket preservation across lock/unlock & operator switch is verified
        val scan = onNode(hasSetTextAction() and hasText("Scan or type a barcode or name, then Enter"))
        scan.performTextInput("4790000000013")
        scan.performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("LKR 1,290.00")).fetchSemanticsNodes().isNotEmpty()
        }

        onNode(hasText("Lock") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("This till was locked due to inactivity. Enter your PIN to continue."))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun lockScreenPinValidationEnterUnlockSwitchOperatorAndInactivityPreserveSessionAndBasket() = runComposeUiTest {
        val clock = MutableTestClock()
        val controller = newController(clock)
        setContent {
            TillApp(
                controller,
                EnrolDefaults(deviceId = LockTestCentral.DEVICE, code = "LOCK-1"),
            )
        }
        signInOpenSessionAddItemAndLock()

        // 1. Header branding + logo + terminal/operator info preserved
        assertEquals(2, onAllNodes(hasContentDescription("Co-op ERP logo")).fetchSemanticsNodes().size)
        onNode(hasText("Co-op ERP POS")).assertExists()
        onNode(hasText("NJ")).assertExists()
        onAllNodes(hasText("Nimali Jayawardena")).onFirst().assertExists()
        onNode(hasText("Cashier")).assertExists()
        onAllNodes(hasText("M101-S01-T2-RCT · DESKTOP-TRIAL-S01")).onFirst().assertExists()
        onNode(hasText("Open · 1 item held")).assertExists()
        onNode(hasText("Till locked")).assertExists()

        // 2. Empty PIN keeps Unlock disabled; short PIN + Enter shows validation; keypad C/Backspace work
        onNode(hasText("Unlock") and hasClickAction()).assertIsNotEnabled()
        val pinField = onNode(hasSetTextAction() and hasContentDescription("PIN for Nimali Jayawardena"))
        pinField.performTextInput("12")
        pinField.performKeyInput { pressKey(Key.Enter) }
        onNode(hasText("Enter at least 4 digits (2/4)")).assertExists()
        onNode(hasText("Unlock") and hasClickAction()).assertIsNotEnabled()

        onNode(hasContentDescription("Backspace PIN")).performClick()
        onNode(hasText("Enter at least 4 digits (1/4)")).assertExists()
        onNode(hasContentDescription("Clear PIN")).performClick()
        onNode(hasText("PIN is required")).assertExists()

        // 3. Keypad digits work together with Enter; wrong PIN shows error and keeps LOCKED
        onNode(hasContentDescription("Digit 9")).performClick()
        onNode(hasContentDescription("Digit 9")).performClick()
        onNode(hasContentDescription("Digit 9")).performClick()
        onNode(hasContentDescription("Digit 9")).performClick()
        onNode(hasText("Unlock") and hasClickAction()).assertIsEnabled()
        pinField.performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(hasText("Wrong PIN")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(Screen.LOCKED, controller.screen)

        // 4. Clear + correct PIN + Enter unlocks to SELL preserving session and basket
        onNode(hasContentDescription("Clear PIN")).performClick()
        pinField.performTextReplacement("1234")
        pinField.performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 10_000) {
            controller.screen == Screen.SELL
        }
        assertNotNull(controller.session)
        assertEquals(1, controller.lines.size)
        assertEquals(Money(129000), controller.total)

        // 5. Simulate inactivity lock after exceeding idleLock (5 min)
        clock.advanceUptime(6 * 60_000L)
        controller.checkIdle()
        waitUntil(timeoutMillis = 5_000) {
            controller.screen == Screen.LOCKED
        }

        // 6. Switch operator to Kamal Perera (Supervisor, PIN 5678) and verify basket/session kept
        onNode(hasText("Switch operator") and hasClickAction()).performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Kamal Perera")).fetchSemanticsNodes().isNotEmpty()
        }
        onNode(hasText("Kamal Perera") and hasClickAction()).performClick()
        val switchPinField = onNode(hasSetTextAction() and hasContentDescription("PIN for Kamal Perera"))
        switchPinField.performTextReplacement("5678")
        onNode(hasText("Unlock as Kamal Perera") and hasClickAction()).performClick()

        waitUntil(timeoutMillis = 10_000) {
            controller.screen == Screen.SELL && controller.operatorName == "Kamal Perera"
        }
        assertNotNull(controller.session)
        assertEquals(1, controller.lines.size)
        assertEquals(Money(129000), controller.total)
    }

    @Test
    fun capturesLockScreenScreenshotsAtStandardDesktopResolutions() {
        val resolutions = listOf(1280 to 720, 1366 to 768, 1536 to 864, 1920 to 1080)
        resolutions.forEach { (w, h) ->
            @Suppress("DEPRECATION")
            runDesktopComposeUiTest(width = w, height = h) {
                val controller = newController()
                setContent {
                    TillApp(
                        controller,
                        EnrolDefaults(deviceId = LockTestCentral.DEVICE, code = "LOCK-SHOT-${w}x${h}"),
                    )
                }
                signInOpenSessionAddItemAndLock()

                ImageIO.write(
                    onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(),
                    "png",
                    File(shots, "lock-${w}x${h}.png"),
                )

                if (w == 1280) {
                    onNode(hasText("Switch operator") and hasClickAction()).performClick()
                    waitUntil(timeoutMillis = 5_000) {
                        onAllNodes(hasText("SELECT OPERATOR")).fetchSemanticsNodes().isNotEmpty()
                    }
                    ImageIO.write(
                        onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(),
                        "png",
                        File(shots, "lock-switch-1280x720.png"),
                    )
                }
            }
        }
    }

    private class LockTestCentral : Central {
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
                SnapshotRow(
                    "operator",
                    "0190f0de-0000-7000-8000-000000000101",
                    null,
                    buildJsonObject {
                        put("display_name", "Kamal Perera")
                        put("language", "en")
                        put("pin_hash", "pin:5678")
                        putJsonArray("permissions") {
                            add(JsonPrimitive(TillPolicy.RECEIPT_ISSUE_PERMISSION))
                            add(JsonPrimitive(TillPolicy.SUPERVISOR_PERMISSION))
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

        override suspend fun heartbeat(report: JsonObject): JsonObject =
            buildJsonObject { put("snapshot_version", 1000) }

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
