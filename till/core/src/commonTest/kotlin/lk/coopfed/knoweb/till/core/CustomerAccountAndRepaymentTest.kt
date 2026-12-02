package lk.coopfed.knoweb.till.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.receipt.ReceiptLayouts
import lk.coopfed.knoweb.till.core.receipt.SlipHeader
import lk.coopfed.knoweb.till.core.session.ZReport
import lk.coopfed.knoweb.till.core.snapshot.Catalogue
import lk.coopfed.knoweb.till.core.snapshot.Language
import lk.coopfed.knoweb.till.core.snapshot.SnapshotRow
import lk.coopfed.knoweb.till.core.snapshot.SnapshotState

class CustomerAccountAndRepaymentTest {

    private companion object {
        const val CUST_SITA = "0190f0de-0000-7000-8000-000000010001"
        const val ACCT_SITA = "0190f0de-0000-7000-8000-000000020001"
        const val CUST_NIMAL = "0190f0de-0000-7000-8000-000000010002"
        const val ACCT_NIMAL = "0190f0de-0000-7000-8000-000000020002"
        const val CUST_KAMALA = "0190f0de-0000-7000-8000-000000010003"
        const val ACCT_KAMALA = "0190f0de-0000-7000-8000-000000020003"
        const val CUST_SUNIL = "0190f0de-0000-7000-8000-000000010004"
        const val ACCT_SUNIL = "0190f0de-0000-7000-8000-000000020004"
    }

    private fun customerRow(
        customerId: String,
        accountId: String,
        accountNo: String,
        nameEn: String,
        nameSi: String?,
        nameTa: String?,
        phone: String?,
        creditLimit: String,
        balance: String,
        offlineCap: String?,
        hardBlock: Boolean,
        status: String,
    ): SnapshotRow = SnapshotRow(
        "customer",
        customerId,
        null,
        buildJsonObject {
            put("display_name", nameEn)
            nameSi?.let { put("display_name_si", it) }
            nameTa?.let { put("display_name_ta", it) }
            put("language", "si")
            phone?.let { put("phone", it) }
            put("account_id", accountId)
            put("account_no", accountNo)
            put("credit_limit", creditLimit)
            put("balance", balance)
            offlineCap?.let { put("offline_cap", it) }
            put("hard_block", hardBlock)
            put("status", status)
            putJsonArray("tags") { add(JsonPrimitive("regular")) }
        },
    )

    private fun customerRows(): List<SnapshotRow> = listOf(
        customerRow(
            CUST_SITA, ACCT_SITA, "A00001", "Sita Kumari", "සීතා කුමාරි", "சீதா குமாரி",
            "0771234567", "15000.00", "1000.00", "5000.00", hardBlock = true, status = "OPEN",
        ),
        customerRow(
            CUST_NIMAL, ACCT_NIMAL, "A00002", "Nimal Perera", "නිමල් පෙරේරා", null,
            "+94719876543", "5000.00", "4500.00", "3000.00", hardBlock = true, status = "OPEN",
        ),
        customerRow(
            CUST_KAMALA, ACCT_KAMALA, "A00003", "Kamala Wijeratne", "කමලා විජේරත්න", null,
            "0765551122", "5000.00", "4800.00", "3000.00", hardBlock = false, status = "OPEN",
        ),
        customerRow(
            CUST_SUNIL, ACCT_SUNIL, "A00004", "Sunil Bandara", "සුනිල් බණ්ඩාර", null,
            "0724449988", "10000.00", "2200.00", "3000.00", hardBlock = true, status = "SUSPENDED",
        ),
    )

    private suspend fun setupTill(
        operators: List<SnapshotRow> = listOf(
            Samples.operator(
                pinHash = "pin:1234",
                id = Samples.OPERATOR,
                name = "Nimali Cashier",
                permissions = listOf(TillPolicy.RECEIPT_ISSUE_PERMISSION),
            ),
        ),
        pin: String = "1234",
    ): TillFixture = TillFixture(operators = operators, extraRows = customerRows()).also {
        it.enrolled()
        it.service.signIn(it.service.catalogue.operators.first(), pin)
        it.service.openSession(Money.parse("2000.00"))
    }

    @Test
    fun parsesCustomerSnapshotAndLooksUpByPhoneAccountNoAndName() = runTest {
        val till = setupTill()
        val cat: Catalogue = till.service.catalogue

        assertEquals(4, cat.customers.size)
        assertEquals(1, till.service.customerAccounts("077-123-4567").size)
        assertEquals(ACCT_SITA, till.service.customerAccounts("0771234567").single().account.accountId)
        assertEquals(ACCT_SITA, till.service.customerAccounts("+94771234567").single().account.accountId)
        assertEquals(ACCT_NIMAL, till.service.customerAccounts("0719876543").single().account.accountId)
        assertEquals(ACCT_NIMAL, till.service.customerAccounts("a00002").single().account.accountId)
        assertEquals(ACCT_KAMALA, till.service.customerAccounts("Wijeratne").single().account.accountId)
        assertEquals(ACCT_SITA, till.service.customerAccounts("සීතා").single().account.accountId)
        assertEquals(ACCT_SITA, till.service.customerAccounts("சீதா").single().account.accountId)

        val sita = till.service.customerAccountView(ACCT_SITA)!!
        assertEquals("OPEN", sita.account.status)
        assertEquals(Money.parse("15000.00"), sita.account.creditLimit)
        assertEquals(Money.parse("1000.00"), sita.provisionalBalance)
        assertEquals(Money.parse("14000.00"), sita.availableCredit)
        assertEquals(Money.parse("5000.00"), sita.account.offlineCap)
    }

    @Test
    fun accountTenderSucceedsAndMarksOfflineFlagWhenCentralUnreachable() = runTest {
        val till = setupTill()
        till.central.reachable = false
        till.service.syncOnce()
        assertEquals(false, till.service.status.value.online)

        val basket = till.basket(TillFixture.RICE) // 1250.00
        val receipt = till.service.sellForAccount(basket, ACCT_SITA)

        assertTrue(receipt.accountWarnings.isEmpty())
        val tender = receipt.tenders.single()
        assertEquals("ACCOUNT", tender.kind)
        assertEquals(Money.parse("1250.00"), tender.amount)
        assertEquals(ACCT_SITA, tender.customerAccountId)
        assertTrue(tender.offline)

        val updated = till.service.customerAccountView(ACCT_SITA)!!
        assertEquals(Money.parse("2250.00"), updated.provisionalBalance)
        assertEquals(Money.parse("1250.00"), updated.pendingCharges)
    }

    @Test
    fun accountTenderRequiresCustomerSelectionAndOpenStatus() = runTest {
        val till = setupTill()
        val basket = till.basket(TillFixture.DHAL)

        assertFailsWith<TillRefusal> {
            till.service.sell(basket, listOf(TenderInput("ACCOUNT", basket.total, customerAccountId = null)))
        }
        val suspendedErr = assertFailsWith<TillRefusal> {
            till.service.sellForAccount(basket, ACCT_SUNIL)
        }
        assertTrue(suspendedErr.message!!.contains("SUSPENDED"))
        assertNull(till.store.maxReceiptNumber())
    }

    @Test
    fun offlineCapExceededRefusesOfflineAccountSaleWithoutTouchingReceiptOrOutbox() = runTest {
        val till = setupTill()
        till.central.reachable = false
        till.service.syncOnce()

        val basket = till.basket(TillFixture.RICE) // 5 x 1250 = 6250 > offline_cap 5000
        repeat(4) { basket.add(till.service.catalogue.byBarcode(TillFixture.RICE)!!, Money.parse("1250.00")) }
        assertEquals(Money.parse("6250.00"), basket.total)

        val seqBefore = till.store.maxOutboxSeq()
        val err = assertFailsWith<TillRefusal> {
            till.service.sellForAccount(basket, ACCT_SITA)
        }
        assertTrue(err.message!!.contains("Offline cap exceeded"))
        assertNull(till.store.maxReceiptNumber())
        assertEquals(seqBefore, till.store.maxOutboxSeq())
    }

    @Test
    fun hardBlockedAccountRefusesAboveCreditLimitAndSoftLimitAllowsWithWarning() = runTest {
        val till = setupTill()

        // Hard-blocked Nimal: balance 4500, limit 5000, rice 1250 -> 5750 > 5000 => REFUSED
        val hardBasket = till.basket(TillFixture.RICE)
        val hardErr = assertFailsWith<TillRefusal> {
            till.service.sellForAccount(hardBasket, ACCT_NIMAL)
        }
        assertTrue(hardErr.message!!.contains("hard block"))
        assertNull(till.store.maxReceiptNumber())

        // Soft-limit Kamala: balance 4800, limit 5000, rice 1250 -> 6050 > 5000 => ALLOWED WITH WARNING
        val softBasket = till.basket(TillFixture.RICE)
        val receipt = till.service.sellForAccount(softBasket, ACCT_KAMALA)
        assertEquals(1, receipt.accountWarnings.size)
        assertTrue(receipt.accountWarnings.single().contains("Soft credit limit warning"))
        assertEquals(Money.parse("6050.00"), till.service.customerAccountView(ACCT_KAMALA)!!.provisionalBalance)
    }

    @Test
    fun splitTenderCashPlusAccountUpdatesProvisionalBalanceAndZReportCashOnly() = runTest {
        val till = setupTill()
        val basket = till.basket(TillFixture.RICE) // 1250.00
        val receipt = till.service.sell(
            basket,
            listOf(
                TenderInput(kind = "CASH", amount = Money.parse("250.00"), tendered = Money.parse("500.00")),
                TenderInput(kind = "ACCOUNT", amount = Money.parse("1000.00"), customerAccountId = ACCT_SITA),
            ),
        )

        assertEquals(Money.parse("1500.00"), receipt.tendered)
        assertEquals(Money.parse("250.00"), receipt.change)
        assertEquals(2, receipt.tenders.size)
        assertEquals(Money.parse("2000.00"), till.service.customerAccountView(ACCT_SITA)!!.provisionalBalance)

        val z = till.service.closeSession(Money.parse("2250.00"))
        assertEquals(Money.parse("250.00"), z.cashSales)
        assertEquals(Money.parse("1250.00"), z.grossSales)
        // float 2000 + cashSales 250 = 2250
        assertEquals(Money.parse("2250.00"), z.expectedCash)
    }

    @Test
    fun provisionalBalanceTracksUnackedChargesAndRepaymentsThenClearsOnSync() = runTest {
        val till = setupTill()

        // Take an offline ACCOUNT sale (+1250) and an offline CPR repayment (-400)
        till.service.sellForAccount(till.basket(TillFixture.RICE), ACCT_SITA)
        val payment = till.service.recordCustomerRepayment(ACCT_SITA, Money.parse("400.00"), "CASH", "RCPT-REF-1")
        assertEquals(Money.parse("2250.00"), payment.balanceBefore)
        assertEquals(Money.parse("1850.00"), payment.balanceAfter)

        val midView = till.service.customerAccountView(ACCT_SITA)!!
        assertEquals(Money.parse("1250.00"), midView.pendingCharges)
        assertEquals(Money.parse("400.00"), midView.pendingRepayments)
        assertEquals(Money.parse("1850.00"), midView.provisionalBalance)

        // Central now acknowledges uploaded events and serves snapshot v8 with settled balance 1850.00
        val refreshedRows = till.rows.filterNot { it.rowId == CUST_SITA } + customerRow(
            CUST_SITA, ACCT_SITA, "A00001", "Sita Kumari", "සීතා කුමාරි", "சீதா குமாரி",
            "0771234567", "15000.00", "1850.00", "5000.00", hardBlock = true, status = "OPEN",
        )
        till.central.snapshotAnswer = Samples.snapshotAnswer(8, refreshedRows)
        till.service.syncOnce()
        till.service.refreshSnapshot()

        val postSyncView = till.service.customerAccountView(ACCT_SITA)!!
        assertEquals(Money.ZERO, postSyncView.pendingCharges)
        assertEquals(Money.ZERO, postSyncView.pendingRepayments)
        assertEquals(Money.parse("1850.00"), postSyncView.provisionalBalance)
    }

    @Test
    fun cprRepaymentAllocatesTillPositionSeriesUpdatesZReportAndPreventsDuplicates() = runTest {
        val till = setupTill()
        // Suspended Sunil can still make cash khata repayments
        val opId = "0190f0de-0000-7000-8000-000000090001"
        val first = till.service.recordCustomerRepayment(
            ACCT_SUNIL,
            Money.parse("700.00"),
            method = "CASH",
            reference = "KHATA-CASH-1",
            operationId = opId,
        )
        assertEquals(1L, first.docNumber)
        assertEquals("S01-T2-CPR-1", first.docNumberDisplay)
        assertEquals("0190f0de-0000-7000-8000-0000000e0002", first.seriesId)
        assertEquals(Money.parse("2200.00"), first.balanceBefore)
        assertEquals(Money.parse("1500.00"), first.balanceAfter)

        // Duplicate operationId must be rejected
        assertFailsWith<TillRefusal> {
            till.service.recordCustomerRepayment(ACCT_SUNIL, Money.parse("700.00"), operationId = opId)
        }

        // Next CPR increments strictly in TILL_POSITION CPR series without touching RCT counter
        val second = till.service.recordCustomerRepayment(ACCT_SITA, Money.parse("300.00"))
        assertEquals(2L, second.docNumber)
        assertEquals("S01-T2-CPR-2", second.docNumberDisplay)
        assertNull(till.store.maxReceiptNumber())

        // Z-report reflects cash repayments in drawer expected cash (float 2000 + 700 + 300 = 3000)
        val z = till.service.closeSession(Money.parse("3000.00"))
        assertEquals(Money.parse("1000.00"), z.cashRepayments)
        assertEquals(Money.parse("3000.00"), z.expectedCash)
        assertEquals(Money.ZERO, z.variance)

        // Verify trilingual CPR receipt slip renders cleanly
        val header = SlipHeader("Kuliyapitiya", "S01", "2")
        for (lang in Language.entries) {
            val slip = ReceiptLayouts.customerPayment(first, header, lang, TimeZone.of("Asia/Colombo"))
            assertTrue(slip.blocks.isNotEmpty())
        }
    }

    @Test
    fun offlineOutboxEventsCarryValidSchemasAndZeroForbiddenPii() = runTest {
        val till = setupTill()
        till.service.sellForAccount(till.basket(TillFixture.RICE), ACCT_SITA)
        till.service.recordCustomerRepayment(ACCT_SITA, Money.parse("250.00"), "CASH", "SLIP-7")

        val pending = till.store.pendingOutbox(20)
        val receiptEvt = Json.parseToJsonElement(pending.single { it.eventType == "receipt.issued.v1" }.json).jsonObject
        val cprEvt = Json.parseToJsonElement(pending.single { it.eventType == "customer_payment.issued.v1" }.json).jsonObject

        val forbiddenKeys = setOf("phone", "display_name", "display_name_si", "display_name_ta", "customer_name", "nic", "nic_hash", "nic_last4")
        fun assertNoForbiddenKeys(el: kotlinx.serialization.json.JsonElement) {
            when (el) {
                is JsonObject -> el.forEach { (k, v) ->
                    assertFalse(k.lowercase() in forbiddenKeys, "Forbidden PII key '$k' leaked into outbox event")
                    assertNoForbiddenKeys(v)
                }
                is JsonArray -> el.forEach { assertNoForbiddenKeys(it) }
                else -> Unit
            }
        }
        assertNoForbiddenKeys(receiptEvt)
        assertNoForbiddenKeys(cprEvt)

        // Verify exact contract shape expected by ReceiptTenderConsumer & TillPaymentConsumer
        val rTender = receiptEvt.getValue("payload").jsonObject.getValue("tenders").jsonArray.single().jsonObject
        assertEquals("ACCOUNT", rTender.getValue("kind").jsonPrimitive.content)
        assertEquals(ACCT_SITA, rTender.getValue("customer_account_id").jsonPrimitive.content)
        assertEquals("1250.00", rTender.getValue("amount").jsonPrimitive.content)

        val cprPayload = cprEvt.getValue("payload").jsonObject
        val doc = cprPayload.getValue("document").jsonObject
        val pay = cprPayload.getValue("payment").jsonObject
        assertEquals("CPR", doc.getValue("doc_type_code").jsonPrimitive.content)
        assertEquals(1L, doc.getValue("doc_number").jsonPrimitive.long)
        assertEquals("S01-T2-CPR-1", doc.getValue("doc_number_display").jsonPrimitive.content)
        assertEquals(ACCT_SITA, pay.getValue("customer_account_id").jsonPrimitive.content)
        assertEquals("CASH", pay.getValue("method").jsonPrimitive.content)
        assertEquals("250.00", pay.getValue("amount").jsonPrimitive.content)
        assertEquals("OLDEST_FIRST", pay.getValue("allocation_mode").jsonPrimitive.content)
    }

    @Test
    fun transactionRollbackLeavesNoPartialCprNumberOrOutboxOrPayment() = runTest {
        val till = setupTill()
        val seqBefore = till.store.maxOutboxSeq()
        till.store.failNextCommit = true

        assertFailsWith<IllegalStateException> {
            till.service.recordCustomerRepayment(ACCT_SITA, Money.parse("500.00"))
        }

        assertNull(till.store.maxCustomerPaymentNumber())
        assertEquals(seqBefore, till.store.maxOutboxSeq())

        // Retry after power returns allocates #1 cleanly with no gap
        val recovered = till.service.recordCustomerRepayment(ACCT_SITA, Money.parse("500.00"))
        assertEquals(1L, recovered.docNumber)
    }

    @Test
    fun unauthorizedOperatorIsRefusedCustomerLookupAccountSaleAndRepayment() = runTest {
        val cashierOperator = Samples.operator(
            pinHash = "pin:1234",
            id = Samples.OPERATOR,
            name = "Nimali Cashier",
            permissions = listOf(TillPolicy.RECEIPT_ISSUE_PERMISSION),
        )
        val stockOnlyOperator = Samples.operator(
            pinHash = "pin:9999",
            id = "0190f0de-0000-7000-8000-0000000b0099",
            name = "Stock Clerk",
            permissions = listOf("inv.stock.view", "shop.count.record"),
        )
        val till = setupTill(operators = listOf(cashierOperator, stockOnlyOperator), pin = "1234")
        till.service.signIn(till.service.catalogue.operators.first { it.userId == "0190f0de-0000-7000-8000-0000000b0099" }, "9999")

        assertFailsWith<TillRefusal> { till.service.customerAccounts("Sita") }
        assertFailsWith<TillRefusal> { till.service.recordCustomerRepayment(ACCT_SITA, Money.parse("100.00")) }
        assertFailsWith<TillRefusal> { till.service.sellForAccount(till.basket(TillFixture.RICE), ACCT_SITA) }
    }

    @Test
    fun invalidZeroNegativeNonCashAndClosedRepaymentsAreRefusedCleanly() = runTest {
        val closedRow = customerRow(
            "0190f0de-0000-7000-8000-000000010005",
            "0190f0de-0000-7000-8000-000000020005",
            "A00005",
            "Closed Account",
            null,
            null,
            "0770000005",
            "5000.00",
            "100.00",
            "1000.00",
            hardBlock = true,
            status = "CLOSED",
        )
        val till = setupTill()
        val closedRows = till.rows + closedRow
        till.central.snapshotAnswer = Samples.snapshotAnswer(8, closedRows)
        till.service.refreshSnapshot()

        val seqBefore = till.store.maxOutboxSeq()
        assertFailsWith<TillRefusal> { till.service.recordCustomerRepayment(ACCT_SITA, Money.ZERO) }
        assertFailsWith<TillRefusal> { till.service.recordCustomerRepayment(ACCT_SITA, Money.parse("-10.00")) }
        assertFailsWith<TillRefusal> { till.service.recordCustomerRepayment(ACCT_SITA, Money.parse("50.00"), method = "CARD") }
        assertFailsWith<TillRefusal> { till.service.recordCustomerRepayment(" ", Money.parse("50.00")) }
        assertFailsWith<TillRefusal> { till.service.recordCustomerRepayment("0190f0de-0000-7000-8000-000000020099", Money.parse("50.00")) }
        assertFailsWith<TillRefusal> {
            till.service.recordCustomerRepayment("0190f0de-0000-7000-8000-000000020005", Money.parse("50.00"))
        }

        assertNull(till.store.maxCustomerPaymentNumber())
        assertEquals(seqBefore, till.store.maxOutboxSeq())
    }

    @Test
    fun duplicateAccountTendersInOneReceiptAggregateAndRollbackLeavesNoSideEffects() = runTest {
        val till = setupTill()
        // Nimal has balance 4500, limit 5000 (available 500), hard_block = true
        val basket = till.basket(TillFixture.RICE) // 1250.00
        assertFailsWith<TillRefusal> {
            till.service.sell(
                basket,
                listOf(
                    TenderInput(kind = "CASH", amount = Money.parse("450.00"), tendered = Money.parse("450.00")),
                    TenderInput(kind = "ACCOUNT", amount = Money.parse("400.00"), customerAccountId = ACCT_NIMAL),
                    TenderInput(kind = "ACCOUNT", amount = Money.parse("400.00"), customerAccountId = ACCT_NIMAL),
                ),
            )
        }
        assertNull(till.store.maxReceiptNumber())
        assertEquals(Money.parse("4500.00"), till.service.customerAccountView(ACCT_NIMAL)!!.provisionalBalance)

        // Exact limit boundary allowed while online even when above offline cap
        till.central.reachable = true
        till.service.syncOnce()
        val exactCapBasket = till.basket(TillFixture.RICE) // 1250.00 x 5 = 6250 > offlineCap 5000, allowed online within 15000 limit
        repeat(4) { exactCapBasket.add(till.service.catalogue.byBarcode(TillFixture.RICE)!!, Money.parse("1250.00")) }
        val onlineSale = till.service.sellForAccount(exactCapBasket, ACCT_SITA)
        assertEquals(Money.parse("6250.00"), onlineSale.gross)
        assertEquals(Money.parse("7250.00"), till.service.customerAccountView(ACCT_SITA)!!.provisionalBalance)

        // DB failure during sellForAccount must roll back receipt number, outbox, and balance cleanly
        val seqBeforeRollback = till.store.maxOutboxSeq()
        val rctBeforeRollback = till.store.maxReceiptNumber()
        till.store.failNextCommit = true
        assertFailsWith<IllegalStateException> {
            till.service.sellForAccount(till.basket(TillFixture.RICE), ACCT_SITA)
        }
        assertEquals(seqBeforeRollback, till.store.maxOutboxSeq())
        assertEquals(rctBeforeRollback, till.store.maxReceiptNumber())
        assertEquals(Money.parse("7250.00"), till.service.customerAccountView(ACCT_SITA)!!.provisionalBalance)
    }

    @Test
    fun partialAckAndSnapshotLagNeverDoubleCountAcknowledgedTransactions() = runTest {
        val till = setupTill()
        // Receipt #1 (+1250) and CPR #1 (-250) -> balance 2000.00
        till.service.sellForAccount(till.basket(TillFixture.RICE), ACCT_SITA)
        till.service.recordCustomerRepayment(ACCT_SITA, Money.parse("250.00"))
        assertEquals(Money.parse("2000.00"), till.service.customerAccountView(ACCT_SITA)!!.provisionalBalance)

        // Upload & ack batch, then simulate Central coalesced snapshot already reflecting +1250/-250 while a NEW unacked CPR #2 (-300) is issued
        till.service.syncOnce()
        till.service.recordCustomerRepayment(ACCT_SITA, Money.parse("300.00"))
        val settledRows = till.rows.filterNot { it.rowId == CUST_SITA } + customerRow(
            CUST_SITA, ACCT_SITA, "A00001", "Sita Kumari", "සීතා කුමාරි", "சீதா குமாரி",
            "0771234567", "15000.00", "2000.00", "5000.00", hardBlock = true, status = "OPEN",
        )
        till.central.snapshotAnswer = Samples.snapshotAnswer(8, settledRows)
        till.service.refreshSnapshot()

        val view = till.service.customerAccountView(ACCT_SITA)!!
        assertEquals(Money.ZERO, view.pendingCharges)
        assertEquals(Money.parse("300.00"), view.pendingRepayments)
        assertEquals(Money.parse("1700.00"), view.provisionalBalance)
    }

    @Test
    fun concurrentLocalSalesAndCprRepaymentsKeepUniqueDenseNumbersAndExactBalances() = runTest {
        val till = setupTill()
        coroutineScope {
            repeat(4) {
                launch {
                    till.service.sellForAccount(till.basket(TillFixture.DHAL), ACCT_SITA) // +385.50 each -> +1542.00
                }
                launch {
                    till.service.recordCustomerRepayment(ACCT_SITA, Money.parse("100.00")) // -100.00 each -> -400.00
                }
            }
        }
        val session = till.service.currentSession()!!
        val receipts = till.store.receiptsOfSession(session.sessionId)
        val payments = till.store.customerPaymentsOfSession(session.sessionId)
        assertEquals(listOf(1L, 2L, 3L, 4L), receipts.map { it.number }.sorted())
        assertEquals(listOf(1L, 2L, 3L, 4L), payments.map { it.docNumber }.sorted())
        assertEquals(4, payments.map { it.docNumberDisplay }.toSet().size)

        val seqs = (receipts.map { it.deviceSeq } + payments.map { it.deviceSeq }).sorted()
        assertEquals(8, seqs.toSet().size)
        assertEquals((seqs.first()..seqs.last()).toList(), seqs)

        // Starting 1000.00 + (4 * 385.50) - (4 * 100.00) = 2142.00
        assertEquals(Money.parse("2142.00"), till.service.customerAccountView(ACCT_SITA)!!.provisionalBalance)
        val z = till.service.closeSession(Money.parse("2400.00")) // float 2000 + 400 CPR cash
        assertEquals(Money.parse("400.00"), z.cashRepayments)
        assertEquals(Money.parse("2400.00"), z.expectedCash)
        assertEquals(Money.ZERO, z.variance)
    }
}
