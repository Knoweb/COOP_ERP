package lk.coopfed.knoweb.till.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.v2.runComposeUiTest
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.io.path.listDirectoryEntries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlinx.coroutines.CompletableDeferred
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
import lk.coopfed.knoweb.till.core.money.Money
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
import lk.coopfed.knoweb.till.sync.JdkEd25519Verifier
import lk.coopfed.knoweb.till.ui.Screen
import lk.coopfed.knoweb.till.ui.TillApp
import lk.coopfed.knoweb.till.ui.TillController
import lk.coopfed.knoweb.till.ui.TillTheme

@OptIn(ExperimentalTestApi::class)
class KhataRepaymentDialogTest {

    private val shots = File("build/ui-screens").apply { mkdirs() }

    private fun newFixture(
        central: KhataDialogTestCentral = KhataDialogTestCentral(),
        customerCount: Int = 20,
    ): Triple<TillController, TillService, java.nio.file.Path> {
        val home = Files.createTempDirectory("till-khata-repayment-ui")
        val driver = EncryptedJvmDatabase.open(home.resolve("till.db"), "1f".repeat(32))
        val store = SqlTillStore(driver)
        val zone = TimeZone.of("Asia/Colombo")
        val service = TillService(
            store,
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

        val rows = mutableListOf(
            SnapshotRow(
                "location", "0190f0de-0000-7000-8000-000000000132", null,
                buildJsonObject {
                    put("location_code", "S01")
                    put("name_en", "Kuliyapitiya Town Shop")
                    put("language", "en")
                },
            ),
            SnapshotRow(
                "operator", "op-cashier", null,
                buildJsonObject {
                    put("display_name", "Nimali Jayawardena")
                    put("language", "en")
                    put("pin_hash", "pin:1234")
                    putJsonArray("permissions") { add(JsonPrimitive(TillPolicy.RECEIPT_ISSUE_PERMISSION)) }
                },
            ),
            customerSnapshotRow(
                customerId = "cust-sita",
                accountId = "acct-sita",
                accountNo = "A00001",
                name = "Sita Kumari",
                phone = "0771234567",
                creditLimit = "15000.00",
                balance = "1000.00",
                status = "OPEN",
            ),
            customerSnapshotRow(
                customerId = "cust-sunil",
                accountId = "acct-sunil",
                accountNo = "A00004",
                name = "Sunil Bandara",
                phone = "0724449988",
                creditLimit = "10000.00",
                balance = "2200.00",
                status = "SUSPENDED",
            ),
            customerSnapshotRow(
                customerId = "cust-kamal",
                accountId = "acct-kamal",
                accountNo = "A00008",
                name = "Kamal Perera",
                phone = "0718881122",
                creditLimit = "8000.00",
                balance = "750.00",
                status = "CLOSED",
            ),
        )

        val extraCount = (customerCount - 3).coerceAtLeast(0)
        for (i in 1..extraCount) {
            val suffix = i.toString().padStart(2, '0')
            rows += customerSnapshotRow(
                customerId = "cust-member-$suffix",
                accountId = "acct-member-$suffix",
                accountNo = "A001$suffix",
                name = "Member Customer $suffix",
                phone = "07790001$suffix",
                creditLimit = "12000.00",
                balance = "${(i + 2) * 150}.00",
                status = "OPEN",
            )
        }

        val printDir = home.resolve("prints")
        val controller = TillController(
            service,
            PreviewFolderPrinter(printDir),
            SkiaReceiptRasteriser(),
            CoroutineScope(SupervisorJob() + Dispatchers.Default),
            zone,
            syncEveryMillis = 3_600_000,
        )

        runBlocking {
            service.enrol("http://localhost:8080", "d1", "C1", "SN1")
            store.saveSnapshot(
                SnapshotState(1L, rows.groupBy { it.table }.mapValues { (_, l) -> l.associateBy { it.rowId } }, emptyList()),
            )
            service.start()
        }
        controller.start()
        return Triple(controller, service, printDir)
    }

    private fun customerSnapshotRow(
        customerId: String,
        accountId: String,
        accountNo: String,
        name: String,
        phone: String,
        creditLimit: String,
        balance: String,
        status: String,
    ) = SnapshotRow(
        "customer",
        customerId,
        null,
        buildJsonObject {
            put("display_name", name)
            put("language", "en")
            put("phone", phone)
            put("account_id", accountId)
            put("account_no", accountNo)
            put("credit_limit", creditLimit)
            put("balance", balance)
            put("offline_cap", "5000.00")
            put("hard_block", true)
            put("status", status)
        },
    )

    private fun androidx.compose.ui.test.ComposeUiTest.enterSellScreen(controller: TillController) {
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.SIGN_IN && !controller.busy }
        controller.signIn(controller.operators.single(), "1234")
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.OPEN_SESSION && !controller.busy }
        controller.openSession("2000.00")
        waitUntil(timeoutMillis = 10_000) { controller.screen == Screen.SELL && !controller.busy }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Khata Repayment (F9)")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.openKhataRepaymentDialog() {
        onNode(hasText("Khata Repayment (F9)") and hasClickAction())
            .performScrollTo()
            .performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(hasText("Find a customer's credit account and record a cash repayment.")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun khataRepaymentDialogSearchScrollTwentyAccountsValidationAndSubmission() {
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 1366, height = 768) {
            val central = KhataDialogTestCentral()
            val (controller, _, printDir) = newFixture(central = central, customerCount = 20)
            setContent { TillTheme { TillApp(controller) } }
            enterSellScreen(controller)
            openKhataRepaymentDialog()

            // 1. Header, empty selection state, 20-account badge, and visible scrollbar
            onNode(hasText("Khata Repayment")).assertExists()
            onNode(hasText("CPR · Cash")).assertExists()
            onNode(hasText("Find a customer's credit account and record a cash repayment.")).assertExists()
            onNode(hasContentDescription("Close Khata Repayment dialog") and hasClickAction()).assertExists()
            onNode(hasText("Select a customer account to review their balance and record a cash repayment.")).assertExists()
            onNode(hasText("20 accounts found")).assertExists()
            onNodeWithTag("khataCustomerScrollbar").assertExists()
            onNode(hasText("Record Payment & Print") and hasClickAction()).assertIsNotEnabled()

            // 2. Confirm at least 3 complete customer rows fit inside list bounds without clipping at rest
            val listBounds = onNodeWithTag("khataCustomerResultsList").getBoundsInRoot()
            val initialVisible = controller.customerResults.take(3)
            assertEquals(3, initialVisible.size)
            initialVisible.forEach { customer ->
                val rowBounds = onNode(hasText(customer.account.name.en) and hasClickAction()).getBoundsInRoot()
                assertTrue(
                    rowBounds.top >= listBounds.top && rowBounds.bottom <= listBounds.bottom,
                    "Expected ${customer.account.name.en} ($rowBounds) to fit completely inside list bounds ($listBounds)",
                )
            }

            val searchField = onNode(hasSetTextAction() and hasText("Find Customer"))
            val amountField = onNode(hasSetTextAction() and hasText("Amount (LKR)"))
            val referenceField = onNode(hasSetTextAction() and hasText("Note / Slip Reference"))

            // 3. Populate form inputs first, scroll middle & bottom of 20 accounts, verify inputs do not reset
            amountField.performTextReplacement("250.00")
            referenceField.performTextReplacement("Slip #Keep")

            val middleCustomer = controller.customerResults[10]
            onNodeWithTag("khataCustomerResultsList").performScrollToNode(hasText(middleCustomer.account.name.en))
            onNode(hasText(middleCustomer.account.name.en) and hasClickAction()).assertExists()
            searchField.assertExists()
            amountField.assertExists()
            onNode(hasText("Cancel") and hasClickAction()).assertExists()
            onNode(hasText("Record Payment & Print") and hasClickAction()).assertExists()

            val lastCustomer = controller.customerResults.last()
            onNodeWithTag("khataCustomerResultsList").performScrollToNode(hasText(lastCustomer.account.name.en))
            onNode(hasText(lastCustomer.account.name.en) and hasClickAction()).performClick()
            onNode(hasText("Account ${lastCustomer.account.accountNo}")).assertExists()
            onNode(hasText("Rs 250.00")).assertExists()
            onNode(hasText("Slip #Keep")).assertExists()

            // 4. Search by name, account number, and phone number + empty state + Clear
            searchField.performTextReplacement("NO_MATCH_XYZ")
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("No accounts found")).fetchSemanticsNodes().isNotEmpty()
            }
            onNode(hasText("No matching customer accounts for \"NO_MATCH_XYZ\".")).assertExists()

            searchField.performTextReplacement("0724449988")
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Sunil Bandara")).fetchSemanticsNodes().isNotEmpty()
            }
            onNode(hasText("1 account found")).assertExists()
            onNode(hasText("Sunil Bandara") and hasClickAction()).performClick()
            onNode(hasText("Account suspended for new credit purchases — cash khata repayments are still permitted.")).assertExists()
            amountField.performTextReplacement("200.00")
            onNode(hasText("Record Payment & Print") and hasClickAction()).assertIsEnabled()

            // Account number search + Closed account refusal surfaced cleanly without inventing rules
            searchField.performTextReplacement("A00008")
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Kamal Perera")).fetchSemanticsNodes().isNotEmpty()
            }
            onNode(hasText("Kamal Perera") and hasClickAction()).performClick()
            onNode(hasText("Account is CLOSED and cannot accept cash repayments at the till.")).assertExists()
            onNode(hasText("Record Payment & Print") and hasClickAction()).performClick()
            waitUntil(timeoutMillis = 5_000) {
                controller.messageIsError &&
                    onAllNodes(hasText("Customer account A00008 is CLOSED and cannot accept repayments at the till")).fetchSemanticsNodes().isNotEmpty()
            }

            // 5. Select Sita Kumari by name and verify summary card metrics & amount validation
            searchField.performTextReplacement("Sita")
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Sita Kumari")).fetchSemanticsNodes().isNotEmpty()
            }
            onNode(hasText("Sita Kumari") and hasClickAction()).performClick()
            onNode(hasText("Selected")).assertExists()
            onNode(hasText("Account A00001")).assertExists()
            onNode(hasText("Current balance (provisional)")).assertExists()
            onNode(hasText("LKR 1,000.00")).assertExists()
            onNode(hasText("LKR 15,000.00")).assertExists()
            onNode(hasText("LKR 14,000.00")).assertExists()

            amountField.performTextReplacement("")
            referenceField.performKeyInput { pressKey(Key.Enter) }
            onNode(hasText("Enter the repayment amount.")).assertExists()
            onNode(hasText("Record Payment & Print") and hasClickAction()).assertIsNotEnabled()

            amountField.performTextReplacement("0")
            onNode(hasText("Amount must be greater than zero.")).assertExists()
            onNode(hasText("Record Payment & Print") and hasClickAction()).assertIsNotEnabled()

            amountField.performTextReplacement("-50")
            onNode(hasText("Amount must be greater than zero.")).assertExists()
            onNode(hasText("Record Payment & Print") and hasClickAction()).assertIsNotEnabled()

            amountField.performTextReplacement("abc")
            onNode(hasText("Enter a valid positive LKR amount.")).assertExists()
            onNode(hasText("Record Payment & Print") and hasClickAction()).assertIsNotEnabled()

            amountField.performTextReplacement("350.00")
            onNode(hasText("Rs 350.00")).assertExists()
            onNode(hasText("New balance after payment (provisional)")).assertExists()
            onNode(hasText("LKR 650.00")).assertExists()
            onNode(hasText("Record Payment & Print") and hasClickAction()).assertIsEnabled()

            // 6. Cancel / Close (X) / Escape dismiss cleanly without recording any repayment
            onNode(hasText("Cancel") and hasClickAction()).performClick()
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Khata Repayment")).fetchSemanticsNodes().isEmpty()
            }
            assertNull(controller.lastRepayment)

            openKhataRepaymentDialog()
            onNode(hasContentDescription("Close Khata Repayment dialog") and hasClickAction()).performClick()
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Khata Repayment")).fetchSemanticsNodes().isEmpty()
            }

            openKhataRepaymentDialog()
            onNode(hasSetTextAction() and hasText("Find Customer"))
                .performClick()
                .performKeyInput { pressKey(Key.Escape) }
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("Khata Repayment")).fetchSemanticsNodes().isEmpty()
            }

            // 7. Busy state disables Cancel, Close, and shows Recording... preventing duplicate submit
            openKhataRepaymentDialog()
            onNode(hasSetTextAction() and hasText("Amount (LKR)")).performTextReplacement("350.00")
            onNode(hasSetTextAction() and hasText("Note / Slip Reference")).performTextReplacement("Slip #204")
            val busyGate = CompletableDeferred<Unit>()
            central.busyGate = busyGate
            controller.syncNow()
            waitUntil(timeoutMillis = 5_000) {
                controller.busy && onAllNodes(hasText("Recording…")).fetchSemanticsNodes().isNotEmpty()
            }
            onNode(hasText("Recording…")).assertExists()
            onNode(hasText("Cancel") and hasClickAction()).assertIsNotEnabled()
            onNode(hasContentDescription("Close Khata Repayment dialog") and hasClickAction()).assertIsNotEnabled()
            central.busyGate = null
            busyGate.complete(Unit)
            waitUntil(timeoutMillis = 5_000) { !controller.busy }

            // 8. Submit records repayment, prints CPR slip, and updates customer balance
            onNode(hasText("Record Payment & Print") and hasClickAction()).assertIsEnabled().performClick()
            waitUntil(timeoutMillis = 10_000) {
                !controller.busy &&
                    controller.lastRepayment != null &&
                    onAllNodes(hasText("Khata Repayment")).fetchSemanticsNodes().isEmpty() &&
                    Files.exists(printDir) &&
                    printDir.listDirectoryEntries("*CPR-*.png").size == 1 &&
                    printDir.listDirectoryEntries("*CPR-*.bin").size == 1
            }
            assertEquals(Money.parse("350.00"), controller.lastRepayment?.amount)
            assertEquals("Slip #204", controller.lastRepayment?.reference)
            assertEquals("650.00", controller.selectedCustomer?.provisionalBalance?.plain())
            assertTrue(controller.message?.contains("350.00") == true)
        }
    }

    @Test
    fun narrowWindowSwitchesToSingleColumnAndKeepsFooterAndInputsReachable() {
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 760, height = 640) {
            val (controller, _, _) = newFixture(customerCount = 20)
            setContent { TillTheme { TillApp(controller) } }
            enterSellScreen(controller)
            openKhataRepaymentDialog()

            onNode(hasText("20 accounts found")).assertExists()
            onNodeWithTag("khataCustomerScrollbar").assertExists()

            val lastCustomer = controller.customerResults.last()
            onNodeWithTag("khataCustomerResultsList").performScrollToNode(hasText(lastCustomer.account.name.en))
            onNode(hasText(lastCustomer.account.name.en) and hasClickAction()).performClick()

            onNode(hasSetTextAction() and hasText("Amount (LKR)"))
                .performScrollTo()
                .performTextReplacement("400.00")
            onNode(hasText("Cancel") and hasClickAction()).assertExists()
            onNode(hasText("Record Payment & Print") and hasClickAction()).assertIsEnabled()
        }
    }

    @Test
    fun capturesKhataRepaymentDialogScreenshotsAtDesktopResolutions() {
        val resolutions = listOf(
            1280 to 720,
            1366 to 768,
            1536 to 864,
            1920 to 1080,
        )
        resolutions.forEach { (w, h) ->
            @Suppress("DEPRECATION")
            runDesktopComposeUiTest(width = w, height = h) {
                val (controller, _, _) = newFixture(customerCount = 20)
                setContent { TillTheme { TillApp(controller) } }
                enterSellScreen(controller)
                openKhataRepaymentDialog()

                val firstCustomer = controller.customerResults.first()
                onNode(hasText(firstCustomer.account.name.en) and hasClickAction()).performClick()
                onNode(hasSetTextAction() and hasText("Amount (LKR)")).performTextReplacement("500.00")
                onNode(hasSetTextAction() and hasText("Note / Slip Reference")).performTextReplacement("Slip #884")

                ImageIO.write(
                    onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(),
                    "png",
                    File(shots, "khata-repayment-dialog-${w}x${h}.png"),
                )
            }
        }

        // Capture scrolled-to-bottom state with the 20th customer selected and form visible
        @Suppress("DEPRECATION")
        runDesktopComposeUiTest(width = 1366, height = 768) {
            val (controller, _, _) = newFixture(customerCount = 20)
            setContent { TillTheme { TillApp(controller) } }
            enterSellScreen(controller)
            openKhataRepaymentDialog()

            val lastCustomer = controller.customerResults.last()
            onNodeWithTag("khataCustomerResultsList").performScrollToNode(hasText(lastCustomer.account.name.en))
            onNode(hasText(lastCustomer.account.name.en) and hasClickAction()).performClick()
            onNode(hasSetTextAction() and hasText("Amount (LKR)")).performTextReplacement("650.00")
            onNode(hasSetTextAction() and hasText("Note / Slip Reference")).performTextReplacement("Slip #920")

            ImageIO.write(
                onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(),
                "png",
                File(shots, "khata-repayment-dialog-scrolled-bottom-1366x768.png"),
            )
        }
    }

    private class KhataDialogTestCentral : Central {
        private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        @Volatile var busyGate: CompletableDeferred<Unit>? = null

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
        override suspend fun snapshot(since: Long): JsonObject {
            busyGate?.await()
            return buildJsonObject { }
        }
        override suspend fun upload(batch: JsonObject): UploadAnswer {
            busyGate?.await()
            return UploadAnswer.Acknowledged(0, 0, null)
        }
        override suspend fun heartbeat(report: JsonObject): JsonObject {
            busyGate?.await()
            return buildJsonObject { }
        }
    }
}
