package lk.coopfed.knoweb.till.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.time.Clock
import kotlin.time.Duration
import lk.coopfed.knoweb.till.core.NotPrimaryTill
import lk.coopfed.knoweb.till.core.TillPolicy
import lk.coopfed.knoweb.till.core.TillRefusal
import lk.coopfed.knoweb.till.core.TillService
import lk.coopfed.knoweb.till.core.TillStatus
import lk.coopfed.knoweb.till.core.TenderInput
import lk.coopfed.knoweb.till.core.model.Anomaly
import lk.coopfed.knoweb.till.core.model.CustomerPaymentRecord
import lk.coopfed.knoweb.till.core.model.IssuedReceipt
import lk.coopfed.knoweb.till.core.model.ParkedSaleRecord
import lk.coopfed.knoweb.till.core.model.SessionRecord
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.money.Qty
import lk.coopfed.knoweb.till.core.port.CentralRefused
import lk.coopfed.knoweb.till.core.port.CentralUnreachable
import lk.coopfed.knoweb.till.core.receipt.MonoBitmap
import lk.coopfed.knoweb.till.core.receipt.ReceiptLayout
import lk.coopfed.knoweb.till.core.receipt.ReceiptLayouts
import lk.coopfed.knoweb.till.core.receipt.SlipHeader
import lk.coopfed.knoweb.till.core.sale.Basket
import lk.coopfed.knoweb.till.core.sale.BasketLine
import lk.coopfed.knoweb.till.core.sale.TenderTooSmall
import lk.coopfed.knoweb.till.core.session.ZReport
import lk.coopfed.knoweb.till.core.shop.GrnOperationInput
import lk.coopfed.knoweb.till.core.shop.RepackOperationInput
import lk.coopfed.knoweb.till.core.shop.ShopOperationBundle
import lk.coopfed.knoweb.till.core.shop.StockCountOperationInput
import lk.coopfed.knoweb.till.core.shop.StockTransferOperationInput
import lk.coopfed.knoweb.till.core.shop.WriteOffOperationInput
import lk.coopfed.knoweb.till.core.snapshot.CustomerAccountView
import lk.coopfed.knoweb.till.core.snapshot.ExpectedDrop
import lk.coopfed.knoweb.till.core.snapshot.Item
import lk.coopfed.knoweb.till.core.snapshot.Operator
import lk.coopfed.knoweb.till.core.snapshot.SnapshotRejected
import lk.coopfed.knoweb.till.peripherals.PrintJob
import lk.coopfed.knoweb.till.peripherals.PrinterPort
import lk.coopfed.knoweb.till.peripherals.ScanLayer
import lk.coopfed.knoweb.till.peripherals.Symbology
import lk.coopfed.knoweb.till.render.ReceiptRasteriser

/** Where the till is: the screen the cashier sees. */
enum class Screen {
    STARTING,
    ENROL,
    SIGN_IN,
    OPEN_SESSION,
    SELL,
    CLOSE_SESSION,
    Z_REPORT,
    LOCKED,
    SHOP_MGMT_HOME,
    SHOP_GRN,
    SHOP_COUNT,
    SHOP_WRITEOFF,
    SHOP_REPACK,
    SHOP_TRANSFER,
}

/**
 * Drives the shared screens from the [TillService]: holds what the screens show (Compose state),
 * runs each action off the UI thread, turns refusals into a message for the cashier, prints the
 * slips, and uploads in the background. No business rule lives here.
 */
class TillController(
    private val service: TillService,
    private val printer: PrinterPort,
    private val rasteriser: ReceiptRasteriser,
    private val scope: CoroutineScope,
    private val zone: TimeZone,
    private val paperDots: Int = MonoBitmap.DOTS_80MM,
    private val syncEveryMillis: Long = 20_000,
    val scanLayer: ScanLayer = ScanLayer(),
    initialScreen: Screen = Screen.STARTING,
) {
    var screen by mutableStateOf(initialScreen)
        private set
    var screenBeforeLock by mutableStateOf<Screen?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    /** The last thing to tell the cashier, good or bad. */
    var message by mutableStateOf<String?>(null)
        private set
    var messageIsError by mutableStateOf(false)
        private set
    var status by mutableStateOf(TillStatus())
        private set
    var session by mutableStateOf<SessionRecord?>(null)
        private set
    var lastReceipt by mutableStateOf<IssuedReceipt?>(null)
        private set
    var lastRepayment by mutableStateOf<CustomerPaymentRecord?>(null)
        private set
    var lastZReport by mutableStateOf<ZReport?>(null)
        private set
    var selectedCustomer by mutableStateOf<CustomerAccountView?>(null)
        private set
    val customerResults = mutableStateListOf<CustomerAccountView>()
    /** An item scanned with no price in the snapshot or the price book: the cashier keys it. */
    var needsPrice by mutableStateOf<Item?>(null)
        private set
    /** The problems list while the supervisor looks at it; closing it marks them seen. */
    var problemsShown by mutableStateOf<List<Anomaly>?>(null)
        private set
    /** The business date the till last opened, and today's by its clock, for the open-session screen. */
    var businessDate by mutableStateOf<LocalDate?>(null)
        private set
    var clockDate by mutableStateOf<LocalDate?>(null)
        private set

    enum class BeneficiaryMode { NONE, MEMBER, EMPLOYEE }

    var beneficiaryMode by mutableStateOf(BeneficiaryMode.NONE)
        private set
    var customerClass by mutableStateOf<String?>(null)
        private set
    var beneficiaryIdentifier by mutableStateOf<String?>(null)
        private set

    val parkedSales = mutableStateListOf<ParkedSaleRecord>()
    private var resumedParkedSaleId: String? = null

    fun selectBeneficiaryMode(mode: BeneficiaryMode) {
        recordActivity()
        beneficiaryMode = mode
        message = when (mode) {
            BeneficiaryMode.MEMBER -> "Scan or enter Member card barcode"
            BeneficiaryMode.EMPLOYEE -> "Enter Employee number"
            BeneficiaryMode.NONE -> null
        }
        messageIsError = false
    }

    fun clearBeneficiary() {
        recordActivity()
        beneficiaryMode = BeneficiaryMode.NONE
        customerClass = null
        beneficiaryIdentifier = null
        basket.clearBeneficiary()
        say("Beneficiary cleared: General customer")
    }

    private val basket = Basket()
    val lines = mutableStateListOf<BasketLine>()
    var total by mutableStateOf(Money.ZERO)
        private set

    val catalogue get() = service.catalogue
    val operators: List<Operator> get() = service.catalogue.operators
    /** Operators who may sign a correction of the business date. */
    val supervisors: List<Operator> get() = operators.filter { TillPolicy.SUPERVISOR_PERMISSION in it.permissions }
    /** Whether the sign-in screen offers the trial's stand-in cashier (the PC opted in and no operator was ever sent). */
    val trialCashierOffered: Boolean get() = service.trialCashierOffered
    val operator: Operator? get() = service.operator
    val operatorName: String? get() = service.operator?.displayName
    val shopName: String get() = service.catalogue.shop?.name?.get(service.shopLanguage) ?: service.device?.let { "Shop ${it.locationId.takeLast(4)}" } ?: "COOP till"
    val tillLabel: String get() = service.device?.let { "${it.receiptPrefix} · ${it.hardwareSerial}" } ?: "not enrolled"
    val printerDescription: String get() = printer.description
    val idleLockDuration: Duration get() = service.idleLockDuration
    val isLocked: Boolean get() = service.isLocked || screen == Screen.LOCKED
    val isPrimaryTill: Boolean get() = service.device?.primaryTill == true
    val primaryTillPosition: Int? get() = service.device?.positionNo
    val canEnterShopManagement: Boolean get() = service.operator?.let { op ->
        op.userId == service.trialOperatorId() || op.permissions.any { it in TillPolicy.SHOP_MGMT_PERMISSIONS }
    } ?: false
    val currentMode: String get() = service.currentMode
    val expectedDrops: List<ExpectedDrop> get() = service.catalogue.expectedDrops
    /** The shop's time zone, for times shown on screen. */
    val zoneForScreens: TimeZone get() = zone

    private var syncJob: Job? = null
    private var idleJob: Job? = null
    private var statusJob: Job? = null
    private val lockTransitionMutex = Mutex()

    fun start() = act {
        service.start()
        session = service.currentSession()
        screen = if (service.isEnrolled && !service.isRevoked) Screen.SIGN_IN else Screen.ENROL
        refreshDates()
        watchStatus()
        if (service.isEnrolled) {
            startSyncLoop()
            startIdleLoop()
        }
    }

    /** Cancels background polling and status loops when the hosting UI is disposed. */
    fun stop() {
        syncJob?.cancel()
        syncJob = null
        idleJob?.cancel()
        idleJob = null
        statusJob?.cancel()
        statusJob = null
    }

    // ---- enrolment ----

    fun enrol(serverUrl: String, deviceId: String, code: String, serial: String) = act {
        service.enrol(serverUrl, deviceId, code, serial)
        val version = service.refreshSnapshot()
        say("Enrolled. Snapshot version $version: ${service.catalogue.items.size} items, ${operators.size} operators.")
        screen = Screen.SIGN_IN
        startSyncLoop()
    }

    // ---- signing in ----

    fun signIn(operator: Operator, pin: String) = act {
        withContext(Dispatchers.Default) { service.signIn(operator, pin) }
        afterSignIn()
    }

    fun switchOperator(operator: Operator, pin: String, reason: String? = null) = act {
        withContext(Dispatchers.Default) { service.switchOperator(operator, pin, reason) }
        afterSignIn()
        say("Switched operator to ${service.operator?.displayName}")
    }

    fun signInTrialCashier() = act {
        service.signInTrialCashier()
        afterSignIn()
    }

    private suspend fun afterSignIn() {
        session = service.currentSession()
        refreshDates()
        screen = if (session == null) Screen.OPEN_SESSION else Screen.SELL
        screenBeforeLock = null
        startIdleLoop()
        say("Signed in as ${service.operator?.displayName}")
    }

    fun signOut() {
        service.signOut()
        selectedCustomer = null
        customerResults.clear()
        lastRepayment = null
        screenBeforeLock = null
        screen = Screen.SIGN_IN
    }

    // ---- idle lock and activity ----

    fun startIdleLoop() {
        if (idleJob?.isActive == true) return
        idleJob = scope.launch {
            while (isActive) {
                delay(1_000)
                lockTransitionMutex.withLock { checkIdleIfNeeded() }
            }
        }
    }

    fun checkIdle() {
        if (lockTransitionMutex.tryLock()) {
            try {
                checkIdleIfNeeded()
            } finally {
                lockTransitionMutex.unlock()
            }
        } else {
            scope.launch {
                lockTransitionMutex.withLock { checkIdleIfNeeded() }
            }
        }
    }

    private fun checkIdleIfNeeded() {
        if (screen != Screen.LOCKED && service.operator != null) {
            if (service.checkIdleLock()) {
                screenBeforeLock = screen
                screen = Screen.LOCKED
                say("Till locked due to inactivity")
            }
        }
    }

    fun recordActivity() {
        if (screen != Screen.LOCKED) {
            service.recordActivity()
        }
    }

    fun lock() {
        if (lockTransitionMutex.tryLock()) {
            try {
                lockIfNeeded()
            } finally {
                lockTransitionMutex.unlock()
            }
        } else {
            scope.launch {
                lockTransitionMutex.withLock { lockIfNeeded() }
            }
        }
    }

    private fun lockIfNeeded() {
        if (service.operator != null && screen != Screen.LOCKED) {
            screenBeforeLock = screen
            screen = Screen.LOCKED
            say("Till locked")
            service.lock()
        }
    }

    fun unlock(pin: String) = act {
        withContext(Dispatchers.Default) { service.unlock(pin) }
        lockTransitionMutex.withLock {
            restoreUnlockedScreen("Till unlocked")
        }
    }

    fun unlockWithOperator(operator: Operator, pin: String) = act {
        withContext(Dispatchers.Default) { service.unlock(operator, pin) }
        lockTransitionMutex.withLock {
            restoreUnlockedScreen("Till unlocked as ${service.operator?.displayName}")
        }
    }

    private fun restoreUnlockedScreen(statusMessage: String) {
        if (!service.isLocked) {
            screen = screenBeforeLock?.takeIf { it != Screen.LOCKED }
                ?: if (session == null) Screen.OPEN_SESSION else Screen.SELL
            screenBeforeLock = null
            say(statusMessage)
        }
    }

    // ---- session ----

    fun openSession(float: String) = act {
        recordActivity()
        session = service.openSession(parseMoney(float))
        screen = Screen.SELL
        say("Session open with a float of LKR ${session!!.floatAmount.display()}")
        refreshDates()
        syncSoon()
    }

    /**
     * A supervisor moves the till's business date back (decision D-4): [supervisor] null only on a
     * trial till with no operators.
     */
    fun correctBusinessDate(date: String, supervisor: Operator?, pin: String, onDone: () -> Unit = {}) = act {
        val parsed = try {
            LocalDate.parse(date.trim())
        } catch (e: IllegalArgumentException) {
            throw TillRefusal("\"$date\" is not a date (yyyy-mm-dd)")
        }
        withContext(Dispatchers.Default) { service.correctBusinessDate(parsed, supervisor, pin) }
        refreshDates()
        onDone()
        say("The business date is now $parsed")
    }

    private suspend fun refreshDates() {
        businessDate = service.currentBusinessDate()
        clockDate = service.clockDate()
    }

    // ---- problems for the office ----

    fun showProblems() = act {
        problemsShown = service.problems()
    }

    fun closeProblems() {
        problemsShown = null
        scope.launch { runCatching { service.markProblemsSeen() } }
    }

    fun toCloseSession() {
        recordActivity()
        if (lines.isNotEmpty()) return say("Finish or clear the sale first", error = true)
        screen = Screen.CLOSE_SESSION
    }

    fun backToSelling() {
        recordActivity()
        screen = Screen.SELL
    }

    // ---- shop management ----

    fun enterShopManagement() = act {
        recordActivity()
        if (lines.isNotEmpty()) {
            throw TillRefusal("Park or clear the current sale before entering Shop Management")
        }
        service.switchMode(TillService.MODE_SHOP_MGMT)
        screen = Screen.SHOP_MGMT_HOME
        say("Entered Shop Management Mode")
    }

    fun exitShopManagement() = act {
        recordActivity()
        service.switchMode(TillService.MODE_SALES)
        screen = Screen.SELL
        say("Returned to Sales Mode")
    }

    fun openShopGrnScreen() {
        recordActivity()
        screen = Screen.SHOP_GRN
    }

    fun openShopCountScreen() {
        recordActivity()
        screen = Screen.SHOP_COUNT
    }

    fun openShopWriteOffScreen() {
        recordActivity()
        screen = Screen.SHOP_WRITEOFF
    }

    fun openShopRepackScreen() {
        recordActivity()
        screen = Screen.SHOP_REPACK
    }

    fun openShopTransferScreen() {
        recordActivity()
        screen = Screen.SHOP_TRANSFER
    }

    fun backToShopMgmtHome() {
        recordActivity()
        screen = Screen.SHOP_MGMT_HOME
    }

    fun newGrnDraftOperationId(): String = service.newOperationId()

    fun submitGrn(
        input: GrnOperationInput,
        operationId: String? = null,
        onDone: (ShopOperationBundle) -> Unit = {},
    ) = act {
        recordActivity()
        if (lines.isNotEmpty()) {
            throw TillRefusal("Park or clear the current sale before confirming a GRN")
        }
        if (!isPrimaryTill) {
            throw NotPrimaryTill("Location-series operations can only be issued on the primary till. This device is a secondary till.")
        }
        val bundle = service.recordGrn(input, operationId)
        onDone(bundle)
        say("GRN confirmed: ${bundle.document.docNumberDisplay}")
        syncSoon()
    }

    fun submitStockCount(input: StockCountOperationInput, onDone: () -> Unit = {}) = act {
        recordActivity()
        if (!isPrimaryTill) {
            throw NotPrimaryTill("Location-series operations can only be issued on the primary till. This device is a secondary till.")
        }
        val bundle = service.recordStockCount(input)
        onDone()
        say("Stock count recorded: ${bundle.document.docNumberDisplay}")
        syncSoon()
    }

    fun submitWriteOff(input: WriteOffOperationInput, onDone: () -> Unit = {}) = act {
        recordActivity()
        if (!isPrimaryTill) {
            throw NotPrimaryTill("Location-series operations can only be issued on the primary till. This device is a secondary till.")
        }
        val bundle = service.recordWriteOff(input)
        onDone()
        say("Write-off requested: ${bundle.document.docNumberDisplay}")
        syncSoon()
    }

    fun submitRepack(input: RepackOperationInput, onDone: () -> Unit = {}) = act {
        recordActivity()
        if (!isPrimaryTill) {
            throw NotPrimaryTill("Location-series operations can only be issued on the primary till. This device is a secondary till.")
        }
        val bundle = service.recordRepack(input)
        onDone()
        say("Repack executed: ${bundle.document.docNumberDisplay}")
        syncSoon()
    }

    fun submitStockTransfer(input: StockTransferOperationInput, onDone: () -> Unit = {}) = act {
        recordActivity()
        if (!isPrimaryTill) {
            throw NotPrimaryTill("Location-series operations can only be issued on the primary till. This device is a secondary till.")
        }
        val bundle = service.recordStockTransfer(input)
        onDone()
        say("Stock transfer issued: ${bundle.document.docNumberDisplay}")
        syncSoon()
    }

    fun closeSession(counted: String) = act {
        recordActivity()
        val z = service.closeSession(parseMoney(counted))
        lastZReport = z
        session = null
        screen = Screen.Z_REPORT
        say("Session closed. Variance LKR ${z.variance?.display()}")
        print("Z-${z.session.businessDate}", ReceiptLayouts.zReport(z, header(), service.shopLanguage, zone), kickDrawer = false)
        syncSoon()
    }

    fun afterZReport() {
        screen = Screen.OPEN_SESSION
        scope.launch { runCatching { refreshDates() } }
    }

    fun reprintZReport() = act {
        lastZReport?.let { z -> print("Z-${z.session.businessDate}-reprint", ReceiptLayouts.zReport(z, header(), service.shopLanguage, zone), false) }
    }

    // ---- selling ----

    /** A code from the scan field: parsed through the scan layer, then looked up or searched. */
    fun scan(code: String, atMillis: Long? = null): List<Item> {
        recordActivity()
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return emptyList()

        if (beneficiaryMode == BeneficiaryMode.MEMBER) {
            if (service.catalogue.isMemberEligible(trimmed)) {
                customerClass = "MEMBER"
                beneficiaryIdentifier = trimmed
                basket.setBeneficiary("MEMBER", trimmed)
                beneficiaryMode = BeneficiaryMode.NONE
                say("Member verified: MEMBER class applied")
            } else {
                say("Member barcode \"$trimmed\" not recognized or inactive", error = true)
            }
            return emptyList()
        }

        if (beneficiaryMode == BeneficiaryMode.EMPLOYEE) {
            if (service.catalogue.isEmployeeEligible(trimmed)) {
                customerClass = "EMPLOYEE"
                beneficiaryIdentifier = trimmed
                basket.setBeneficiary("EMPLOYEE", trimmed)
                beneficiaryMode = BeneficiaryMode.NONE
                say("Employee verified: EMPLOYEE class applied")
            } else {
                say("Employee number \"$trimmed\" not recognized or inactive", error = true)
            }
            return emptyList()
        }

        val scanResult = if (atMillis != null) scanLayer.parse(trimmed, atMillis) else scanLayer.parse(trimmed)
        if (scanResult == null) {
            // Deduplicated (dual-mark read or scanner bounce within 700 ms)
            return emptyList()
        }

        // 1. Malformed or invalid structured barcodes must fail safely immediately
        if (scanResult.isMalformed) {
            say(scanResult.error ?: "Invalid barcode \"$trimmed\"", error = true)
            return emptyList()
        }

        // 2. Resolve product by GTIN, SKU code, or raw barcode
        val gtin = scanResult.gtin
        val itemCode = scanResult.code
        val isStructured = gtin != null || itemCode != null || scanResult.symbology != Symbology.UNKNOWN

        val item = when {
            gtin != null -> service.catalogue.byGtin(gtin) ?: service.catalogue.byBarcode(gtin)
            itemCode != null -> service.catalogue.bySkuCode(itemCode) ?: service.catalogue.byBarcode(itemCode)
            scanResult.symbology != Symbology.UNKNOWN -> service.catalogue.byBarcode(scanResult.rawData)
            else -> service.catalogue.byBarcode(trimmed)
        }

        if (item != null) {
            val weightGrams = scanResult.weightGrams
            if (weightGrams != null) {
                // Scanned barcode encodes an explicit weight (internal 20..24 label or GS1 AI 3103)
                if (!item.soldByWeight) {
                    say("Cannot apply weight to unit product \"${item.name.en}\"", error = true)
                    return emptyList()
                }
                if (weightGrams <= 0L) {
                    say("Weighed item scanned without valid weight", error = true)
                    return emptyList()
                }
                add(item, Qty(weightGrams))
            } else {
                // Standard barcode with no embedded weight:
                // Preserves existing manual workflow for soldByWeight items (defaults to 1.000 kg, editable)
                // and 1 unit for sold-by-unit items.
                add(item, Qty.ONE)
            }
            return emptyList()
        }

        // 3. Structured barcode not found in snapshot
        if (isStructured) {
            say("No item with barcode or code \"$trimmed\" in the snapshot", error = true)
            return emptyList()
        }

        // 4. Non-structured input falls back to manual search (legacy codes or product names)
        val found = service.catalogue.search(trimmed)
        if (found.isEmpty()) say("No item with barcode or name \"$trimmed\" in the snapshot", error = true)
        return found
    }

    fun search(query: String): List<Item> {
        recordActivity()
        return service.catalogue.search(query)
    }

    fun add(item: Item, qty: Qty = Qty.ONE) {
        recordActivity()
        val price = item.price
        if (price == null) {
            needsPrice = item
            return
        }
        basket.add(item, price, qty)
        refreshBasket()
        message = null
    }

    fun addWithKeyedPrice(price: String) {
        recordActivity()
        val item = needsPrice ?: return
        try {
            basket.add(item, parseMoney(price))
            needsPrice = null
            refreshBasket()
        } catch (e: TillRefusal) {
            say(e.message ?: "Not a price", error = true)
        }
    }

    fun cancelKeyedPrice() {
        recordActivity()
        needsPrice = null
    }

    fun changeQty(index: Int, delta: Int) {
        recordActivity()
        val line = lines.getOrNull(index) ?: return
        val next = line.qty.milli + delta * 1000L
        if (next <= 0) basket.remove(index) else basket.setQty(index, lk.coopfed.knoweb.till.core.money.Qty(next))
        refreshBasket()
    }

    fun removeLine(index: Int) {
        recordActivity()
        basket.remove(index)
        refreshBasket()
    }

    fun clearSale() {
        recordActivity()
        basket.clear()
        resumedParkedSaleId = null
        beneficiaryMode = BeneficiaryMode.NONE
        customerClass = null
        beneficiaryIdentifier = null
        refreshBasket()
    }

    fun parkedAgeMinutes(sale: ParkedSaleRecord): Long =
        ((Clock.System.now().epochSeconds - sale.parkedAt).coerceAtLeast(0)) / 60

    fun parkSale(onDone: () -> Unit = {}) = act {
        recordActivity()
        service.parkSale(basket, resumedParkedSaleId)
        resumedParkedSaleId = null
        beneficiaryMode = BeneficiaryMode.NONE
        customerClass = null
        beneficiaryIdentifier = null
        refreshBasket()
        reloadParkedSales()
        onDone()
        say("Sale parked without using a receipt number")
    }

    fun refreshParkedSales(onDone: () -> Unit = {}) = act {
        recordActivity()
        reloadParkedSales()
        onDone()
    }

    private suspend fun reloadParkedSales() {
        parkedSales.clear()
        parkedSales.addAll(service.parkedSales())
    }

    fun resumeParkedSale(id: String, onDone: () -> Unit = {}) = act {
        recordActivity()
        if (lines.isNotEmpty()) throw TillRefusal("Park or clear the current sale first")
        val (parked, restored) = service.resumeParkedSale(id)
        basket.clear()
        restored.lines.forEach { basket.add(it.item, it.unitPrice, it.qty) }
        basket.setBeneficiary(restored.customerClass, restored.beneficiaryIdentifier)
        customerClass = restored.customerClass
        beneficiaryIdentifier = restored.beneficiaryIdentifier
        beneficiaryMode = BeneficiaryMode.NONE
        resumedParkedSaleId = parked.id
        refreshBasket()
        onDone()
        say("Parked sale resumed")
    }

    /** Cash tendered; the receipt is numbered, stored, printed, and the drawer opens. */
    fun payCash(tendered: String, onDone: () -> Unit = {}) = act {
        recordActivity()
        val receipt = service.sellForCash(basket, parseMoney(tendered), resumedParkedSaleId)
        resumedParkedSaleId = null
        refreshBasket()
        lastReceipt = receipt
        onDone()
        say("${receipt.numberDisplay}: change LKR ${receipt.change.display()}")
        print(receipt.numberDisplay, ReceiptLayouts.receipt(receipt, header(), service.shopLanguage, zone), kickDrawer = true)
        syncSoon()
    }

    /** Card tendered on standalone terminal; receipt printed, drawer does NOT open. */
    fun payCard(reference: String, onDone: () -> Unit = {}) = act {
        recordActivity()
        val receipt = service.sellForCard(basket, reference, resumedParkedSaleId)
        resumedParkedSaleId = null
        refreshBasket()
        lastReceipt = receipt
        onDone()
        say("${receipt.numberDisplay}: Card LKR ${receipt.gross.display()} (Ref: $reference)")
        print(receipt.numberDisplay, ReceiptLayouts.receipt(receipt, header(), service.shopLanguage, zone), kickDrawer = false)
        syncSoon()
    }

    /** Mobile wallet payment on standalone terminal / app; receipt printed, drawer does NOT open. */
    fun payWallet(reference: String, onDone: () -> Unit = {}) = act {
        recordActivity()
        val receipt = service.sellForWallet(basket, reference, resumedParkedSaleId)
        resumedParkedSaleId = null
        refreshBasket()
        lastReceipt = receipt
        onDone()
        say("${receipt.numberDisplay}: Wallet LKR ${receipt.gross.display()} (Ref: $reference)")
        print(receipt.numberDisplay, ReceiptLayouts.receipt(receipt, header(), service.shopLanguage, zone), kickDrawer = false)
        syncSoon()
    }

    /** QR payment on terminal / dynamic QR; receipt printed, drawer does NOT open. */
    fun payQr(reference: String, onDone: () -> Unit = {}) = act {
        recordActivity()
        val receipt = service.sellForQr(basket, reference, resumedParkedSaleId)
        resumedParkedSaleId = null
        refreshBasket()
        lastReceipt = receipt
        onDone()
        say("${receipt.numberDisplay}: QR LKR ${receipt.gross.display()} (Ref: $reference)")
        print(receipt.numberDisplay, ReceiptLayouts.receipt(receipt, header(), service.shopLanguage, zone), kickDrawer = false)
        syncSoon()
    }

    // ---- khata credit & repayments (TILL-SELL-08) ----

    fun searchCustomers(query: String) {
        recordActivity()
        scope.launch {
            try {
                val found = service.customerAccounts(query)
                customerResults.clear()
                customerResults.addAll(found)
            } catch (e: TillRefusal) {
                customerResults.clear()
                say(e.message ?: "Customer lookup refused", error = true)
            }
        }
    }

    fun selectCustomer(account: CustomerAccountView) {
        recordActivity()
        selectedCustomer = account
    }

    fun clearSelectedCustomer() {
        recordActivity()
        selectedCustomer = null
    }

    /** Charges the full basket to the selected customer's khata account; receipt printed, drawer stays closed. */
    fun payAccount(onDone: () -> Unit = {}) = act {
        recordActivity()
        val target = selectedCustomer ?: throw TillRefusal("Select a customer credit account")
        val receipt = service.sellForAccount(basket, target.account.accountId, resumedParkedSaleId)
        resumedParkedSaleId = null
        refreshBasket()
        refreshSelectedCustomerState(target.account.accountId)
        lastReceipt = receipt
        onDone()
        val baseMsg = "${receipt.numberDisplay}: Account ${target.account.accountNo} LKR ${receipt.gross.display()}"
        val warn = receipt.accountWarnings.joinToString(" · ")
        say(if (warn.isNotEmpty()) "$baseMsg · WARNING: $warn" else baseMsg)
        print(receipt.numberDisplay, ReceiptLayouts.receipt(receipt, header(), service.shopLanguage, zone), kickDrawer = false)
        syncSoon()
    }

    /** Split payment: partial customer khata account charge plus cash for the remainder. */
    fun paySplitAccountAndCash(cashTendered: String, accountAmount: String, onDone: () -> Unit = {}) = act {
        recordActivity()
        val target = selectedCustomer ?: throw TillRefusal("Select a customer credit account")
        val acctAmt = parseMoney(accountAmount)
        if (acctAmt <= Money.ZERO || acctAmt >= total) {
            throw TillRefusal("Split account amount must be between LKR 0.01 and LKR ${total.display()}")
        }
        val cashApplied = total - acctAmt
        val cashGiven = parseMoney(cashTendered)
        val tenders = listOf(
            TenderInput(kind = "CASH", amount = cashApplied, tendered = cashGiven),
            TenderInput(kind = "ACCOUNT", amount = acctAmt, customerAccountId = target.account.accountId),
        )
        val receipt = service.sell(basket, tenders, resumedParkedSaleId)
        resumedParkedSaleId = null
        refreshBasket()
        refreshSelectedCustomerState(target.account.accountId)
        lastReceipt = receipt
        onDone()
        val baseMsg = "${receipt.numberDisplay}: Account LKR ${acctAmt.display()} + Cash LKR ${cashApplied.display()} (change ${receipt.change.display()})"
        val warn = receipt.accountWarnings.joinToString(" · ")
        say(if (warn.isNotEmpty()) "$baseMsg · WARNING: $warn" else baseMsg)
        print(receipt.numberDisplay, ReceiptLayouts.receipt(receipt, header(), service.shopLanguage, zone), kickDrawer = true)
        syncSoon()
    }

    /** Allocates a fresh stable operation id for a new Khata Repayment dialog draft. */
    fun newKhataRepaymentOperationId(): String = service.newOperationId()

    /** Records an offline/online cash khata repayment (CPR), prints slip, and opens cash drawer. */
    fun recordKhataRepayment(
        accountId: String,
        amount: String,
        reference: String = "",
        onDone: () -> Unit = {},
        operationId: String? = null,
    ) = act {
        recordActivity()
        val parsed = parseMoney(amount)
        val payment = service.recordCustomerRepayment(accountId, parsed, method = "CASH", reference = reference, operationId = operationId)
        refreshSelectedCustomerState(accountId)
        lastRepayment = payment
        onDone()
        say("${payment.docNumberDisplay}: Paid LKR ${payment.amount.display()} · New balance LKR ${payment.balanceAfter.display()} (provisional)")
        print(
            payment.docNumberDisplay,
            ReceiptLayouts.customerPayment(payment, header(), service.shopLanguage, zone),
            kickDrawer = true,
        )
        syncSoon()
    }

    fun reprintLastRepayment() = act {
        lastRepayment?.let { p ->
            print(
                "${p.docNumberDisplay}-reprint",
                ReceiptLayouts.customerPayment(p, header(), service.shopLanguage, zone, reprint = true),
                kickDrawer = false,
            )
        }
    }

    private suspend fun refreshSelectedCustomerState(accountId: String?) {
        if (accountId != null) {
            runCatching { service.customerAccountView(accountId) }.getOrNull()?.let { selectedCustomer = it }
        }
        if (customerResults.isNotEmpty()) {
            runCatching { service.customerAccounts("", limit = 1000) }.getOrNull()?.let { updated ->
                val byId = updated.associateBy { it.account.accountId }
                for (i in customerResults.indices) {
                    byId[customerResults[i].account.accountId]?.let { customerResults[i] = it }
                }
            }
        }
    }

    /** Cash drop from drawer to safe; recorded, slip printed, and drawer kicks. */
    fun recordCashDrop(amount: String, reason: String, onDone: () -> Unit = {}) = act {
        recordActivity()
        val parsed = parseMoney(amount)
        val movement = service.recordCashDrop(parsed, reason)
        onDone()
        say("Cash drop recorded: LKR ${movement.amount.display()}")
        val layout = ReceiptLayouts.cashMovement(
            movement = movement,
            header = header(),
            operatorName = operatorName ?: "",
            language = service.shopLanguage,
            zone = zone,
        )
        print("DROP-${movement.movementId.takeLast(8)}", layout, kickDrawer = true)
        syncSoon()
    }

    /** Pay-out from drawer; recorded, slip printed, and drawer kicks. */
    fun recordPayout(amount: String, reason: String, onDone: () -> Unit = {}) = act {
        recordActivity()
        val parsed = parseMoney(amount)
        val movement = service.recordPayout(parsed, reason)
        onDone()
        say("Pay-out recorded: LKR ${movement.amount.display()}")
        val layout = ReceiptLayouts.cashMovement(
            movement = movement,
            header = header(),
            operatorName = operatorName ?: "",
            language = service.shopLanguage,
            zone = zone,
        )
        print("PAYOUT-${movement.movementId.takeLast(8)}", layout, kickDrawer = true)
        syncSoon()
    }

    fun reprintLast() = act {
        lastReceipt?.let { r -> print("${r.numberDisplay}-reprint", ReceiptLayouts.receipt(r, header(), service.shopLanguage, zone, reprint = true), false) }
    }

    // ---- sync ----

    fun syncNow() = act {
        val sent = service.syncOnce()
        refreshSelectedCustomerState(selectedCustomer?.account?.accountId)
        if (service.status.value.online == true) say("Synced: $sent facts acknowledged, snapshot v${service.status.value.snapshotVersion}")
    }

    private fun startSyncLoop() {
        if (syncJob?.isActive == true) return
        syncJob = scope.launch {
            while (isActive) {
                runCatching { service.syncOnce() }
                delay(syncEveryMillis)
            }
        }
    }

    private fun syncSoon() {
        scope.launch { runCatching { service.syncOnce() } }
    }

    private fun watchStatus() {
        if (statusJob?.isActive == true) return
        statusJob = scope.launch {
            service.status.collect {
                lockTransitionMutex.withLock {
                    val wasRevoked = status.revoked
                    status = it
                    // Central revoked the till: back to enrolment (a new code ends the revoke, D-3).
                    if (it.revoked && !wasRevoked && screen != Screen.ENROL) {
                        screen = Screen.ENROL
                        lines.clear()
                        basket.clear()
                    } else if (!it.revoked && wasRevoked && screen == Screen.ENROL && service.isEnrolled) {
                        screen = Screen.SIGN_IN
                    }
                    // Verify live service.isLocked under the mutex so a stale StateFlow
                    // snapshot emitted before unlock() cannot snap the screen back to LOCKED.
                    if (it.locked && service.isLocked &&
                        screen != Screen.LOCKED && screen != Screen.ENROL && screen != Screen.SIGN_IN && screen != Screen.STARTING
                    ) {
                        screenBeforeLock = screen
                        screen = Screen.LOCKED
                    }
                }
            }
        }
    }

    // ---- helpers ----

    private fun header() = SlipHeader(
        shopName = shopName,
        shopCode = service.catalogue.shop?.code ?: "",
        counter = service.device?.positionNo?.toString() ?: "-",
    )

    private suspend fun print(name: String, layout: ReceiptLayout, kickDrawer: Boolean) {
        try {
            val image = withContext(Dispatchers.Default) { rasteriser.rasterise(layout, paperDots) }
            val where = printer.print(PrintJob(name, image, kickDrawer))
            message = (message?.let { "$it · " } ?: "") + "printed to ${where.where}"
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // The sale is already a fact; a printer fault never undoes it.
            say("The sale is saved but printing failed: ${e.message}. Reprint when the printer is back.", error = true)
        }
    }

    private fun refreshBasket() {
        lines.clear()
        lines.addAll(basket.lines)
        total = basket.total
    }

    private fun parseMoney(text: String): Money = try {
        Money.parse(text.replace(",", ""))
    } catch (e: IllegalArgumentException) {
        throw TillRefusal("\"$text\" is not an amount")
    }

    private fun say(text: String, error: Boolean = false) {
        message = text
        messageIsError = error
    }

    /** Runs an action off the screen's thread; a refusal becomes the message, never a crash. */
    private fun act(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: TillRefusal) {
                say(e.message ?: "Refused", error = true)
            } catch (e: TenderTooSmall) {
                say("Cash LKR ${e.tendered.display()} is less than the total LKR ${e.total.display()}", error = true)
            } catch (e: SnapshotRejected) {
                say("The snapshot was refused: ${e.message}. The till keeps the one it has.", error = true)
            } catch (e: CentralUnreachable) {
                say("Central cannot be reached: ${e.message}", error = true)
            } catch (e: CentralRefused) {
                say("Central refused (${e.status}): ${e.problem.take(200)}", error = true)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                say("Something went wrong: ${e.message ?: e::class.simpleName}", error = true)
            } finally {
                busy = false
            }
        }
    }
}
