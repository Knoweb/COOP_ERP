package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.time.Instant
import lk.coopfed.knoweb.till.core.model.Anomaly
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.snapshot.CustomerAccountView
import lk.coopfed.knoweb.till.core.snapshot.Item
import lk.coopfed.knoweb.till.core.snapshot.Operator
import lk.coopfed.knoweb.till.core.time.Times

/**
 * The till, one screen at a time (research report 7A.2): enrol, sign in, open the session, sell,
 * close with the blind count, the Z-report. Every action has a key on a PC: Enter adds the scan,
 * F2 takes cash, F10 closes the session, Esc cancels a dialog. The scan field keeps the focus, so a
 * keyboard-mode scanner always types into it.
 */
@Composable
fun TillApp(controller: TillController, defaults: EnrolDefaults = EnrolDefaults()) {
    LaunchedEffect(Unit) { controller.start() }
    TillTheme {
        Surface(
            Modifier.fillMaxSize().onPreviewKeyEvent {
                controller.recordActivity()
                false
            },
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(Modifier.fillMaxSize()) {
                TopBar(controller)
                Banners(controller)
                MessageBar(controller)
                controller.problemsShown?.let { ProblemsDialog(controller, it) }
                Box(Modifier.fillMaxSize().padding(16.dp)) {
                    when (controller.screen) {
                        Screen.STARTING -> Text("Opening the till's database…")
                        Screen.ENROL -> EnrolScreen(controller, defaults)
                        Screen.SIGN_IN -> SignInScreen(controller)
                        Screen.OPEN_SESSION -> OpenSessionScreen(controller)
                        Screen.SELL -> SellScreen(controller)
                        Screen.CLOSE_SESSION -> CloseSessionScreen(controller)
                        Screen.Z_REPORT -> ZReportScreen(controller)
                        Screen.LOCKED -> LockScreen(controller)
                        Screen.SHOP_MGMT_HOME -> ShopMgmtHomeScreen(controller)
                        Screen.SHOP_GRN -> ShopGrnScreen(controller)
                        Screen.SHOP_COUNT -> ShopCountScreen(controller)
                        Screen.SHOP_WRITEOFF -> ShopWriteOffScreen(controller)
                        Screen.SHOP_REPACK -> ShopRepackScreen(controller)
                        Screen.SHOP_TRANSFER -> ShopTransferScreen(controller)
                    }
                }
            }
        }
    }
}

/** What the enrol form is filled with: the local stack's addresses and the trial till's serial. */
data class EnrolDefaults(
    val serverUrl: String = "http://localhost:8080",
    val deviceId: String = "",
    val code: String = "",
    val hardwareSerial: String = "DESKTOP-TRIAL-S01",
)

@Composable
private fun TopBar(c: TillController) {
    val s = c.status
    Row(
        Modifier.fillMaxWidth().background(TillColors.accent).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(c.shopName, color = TillColors.onAccent, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(listOfNotNull(c.tillLabel, c.operatorName).joinToString(" · "), color = TillColors.onAccent, fontSize = 13.sp)
        }
        val (label, fg, bg) = when (s.online) {
            true -> Triple("Online", TillColors.issuedText, TillColors.issuedBg)
            false -> Triple("Offline", TillColors.disputedText, TillColors.disputedBg)
            null -> Triple("Not synced yet", TillColors.text, TillColors.surfaceSubtle)
        }
        Text(
            "$label · ${s.pendingFacts} to upload · snapshot v${s.snapshotVersion}",
            color = fg, modifier = Modifier.background(bg).padding(horizontal = 10.dp, vertical = 4.dp), fontSize = 13.sp,
        )
        if (s.problems > 0) {
            // Facts central refused and other problems the office must see (TWK-05).
            OutlinedButton(onClick = { c.showProblems() }) {
                Text("${s.problems} problem${if (s.problems == 1L) "" else "s"} for the office", color = TillColors.onAccent)
            }
        }
        if (c.screen != Screen.ENROL && c.screen != Screen.STARTING && c.screen != Screen.LOCKED) {
            OutlinedButton(onClick = { c.syncNow() }) { Text("Sync now", color = TillColors.onAccent) }
        }
        if (c.canEnterShopManagement && c.screen == Screen.SELL) {
            OutlinedButton(onClick = { c.enterShopManagement() }) { Text("Shop Mgmt", color = TillColors.onAccent) }
        }
        if (c.screen in setOf(Screen.SHOP_MGMT_HOME, Screen.SHOP_GRN, Screen.SHOP_COUNT, Screen.SHOP_WRITEOFF, Screen.SHOP_REPACK, Screen.SHOP_TRANSFER)) {
            OutlinedButton(onClick = { c.exitShopManagement() }) { Text("Sales Mode", color = TillColors.onAccent) }
        }
        if (c.operatorName != null && c.screen != Screen.SIGN_IN && c.screen != Screen.LOCKED) {
            OutlinedButton(onClick = { c.lock() }) { Text("Lock", color = TillColors.onAccent) }
            OutlinedButton(onClick = { c.signOut() }) { Text("Sign out", color = TillColors.onAccent) }
        }
    }
}

/** What a supervisor must see on every screen: a revoke, the version floor, a stale snapshot, uploading stopped. */
@Composable
private fun Banners(c: TillController) {
    for (banner in c.status.banners) {
        Text(
            banner,
            color = TillColors.alertText,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.fillMaxWidth().background(TillColors.alertBg).padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ProblemsDialog(c: TillController, problems: List<Anomaly>) {
    AlertDialog(
        onDismissRequest = { c.closeProblems() },
        title = { Text("Problems for the office") },
        text = {
            LazyColumn(Modifier.widthIn(max = 640.dp)) {
                itemsIndexed(problems) { _, p ->
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(
                            Times.printed(Instant.fromEpochMilliseconds(p.notedAt), c.zoneForScreens) + " · " + p.kind,
                            color = TillColors.textMuted, fontSize = 12.sp,
                        )
                        Text(p.detail)
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { Button(onClick = { c.closeProblems() }) { Text("Seen") } },
    )
}

@Composable
private fun MessageBar(c: TillController) {
    val text = c.message ?: c.status.message ?: return
    val error = c.message != null && c.messageIsError
    Text(
        text,
        color = if (error) TillColors.alertText else TillColors.text,
        modifier = Modifier.fillMaxWidth().background(if (error) TillColors.alertBg else TillColors.surface).padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    Surface(Modifier.widthIn(max = 560.dp), tonalElevation = 1.dp, shadowElevation = 2.dp) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            content()
        }
    }
}

@Composable
private fun EnrolScreen(c: TillController, d: EnrolDefaults) {
    var server by remember { mutableStateOf(d.serverUrl) }
    var device by remember { mutableStateOf(d.deviceId) }
    var code by remember { mutableStateOf(d.code) }
    var serial by remember { mutableStateOf(d.hardwareSerial) }
    Panel("Enrol this till") {
        Text("Type the device id and the one-time code the back office issued for this till.", color = TillColors.textMuted)
        OutlinedTextField(server, { server = it }, label = { Text("Central (server address)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(device, { device = it }, label = { Text("Device id") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(code, { code = it }, label = { Text("One-time code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(serial, { serial = it }, label = { Text("Hardware serial") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = { c.enrol(server, device, code, serial) }, enabled = !c.busy && device.isNotBlank() && code.isNotBlank()) {
            Text(if (c.busy) "Enrolling…" else "Enrol and take the snapshot")
        }
    }
}

@Composable
private fun SignInScreen(c: TillController) {
    var chosen by remember { mutableStateOf<Operator?>(null) }
    var pin by remember { mutableStateOf("") }
    Panel("Sign in") {
        if (c.operators.isEmpty() && c.trialCashierOffered) {
            Text(
                "The snapshot has no operator with a PIN for this shop yet. This PC is set up for the trial: continue as the till's trial cashier.",
                color = TillColors.textMuted,
            )
            Button(onClick = { c.signInTrialCashier() }, enabled = !c.busy) { Text("Continue as trial cashier") }
        } else if (c.operators.isEmpty()) {
            // TWK-04: no stand-in on a till that did not opt in, or once the shop has had operators.
            Text(
                "This till has no operator for this shop. The office must assign an operator with a PIN to this shop; " +
                    "the till receives them with its next snapshot.",
                color = TillColors.textMuted,
            )
        } else {
            c.operators.forEach { op ->
                Text(
                    op.displayName,
                    modifier = Modifier.fillMaxWidth().clickable { chosen = op; pin = "" }
                        .background(if (chosen == op) TillColors.issuedBg else TillColors.surface).padding(10.dp),
                )
            }
            chosen?.let { op ->
                OutlinedTextField(
                    pin, { pin = it.filter(Char::isDigit).take(8) }, label = { Text("PIN for ${op.displayName}") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { c.signIn(op, pin) }),
                )
                Button(onClick = { c.signIn(op, pin) }, enabled = !c.busy && pin.length >= 4) { Text(if (c.busy) "Checking…" else "Sign in") }
            }
        }
    }
}

@Composable
private fun LockScreen(c: TillController) {
    val currentOp = c.operator
    val trial = currentOp?.pinHash == null && c.trialCashierOffered
    var switching by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<Operator?>(null) }
    var pin by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Panel("Till locked") {
        if (!switching) {
            if (trial) {
                Text(
                    "The till locked due to inactivity. Continue as trial cashier to resume.",
                    color = TillColors.textMuted,
                )
            } else {
                Text(
                    "The till locked due to inactivity. Enter PIN for ${currentOp?.displayName ?: "operator"} to resume.",
                    color = TillColors.textMuted,
                )
                OutlinedTextField(
                    pin, { pin = it.filter(Char::isDigit).take(8) },
                    label = { Text("PIN for ${currentOp?.displayName ?: "operator"}") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (pin.length >= 4) c.unlock(pin) }),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { c.unlock(pin) }, enabled = !c.busy && (trial || pin.length >= 4)) {
                    Text(if (c.busy) "Checking…" else "Unlock")
                }
                if (c.operators.isNotEmpty()) {
                    OutlinedButton(onClick = { switching = true; pin = "" }) {
                        Text("Switch operator")
                    }
                }
            }
        } else {
            Text("Select colleague and enter PIN to switch operator and unlock:", color = TillColors.textMuted)
            c.operators.forEach { op ->
                Text(
                    op.displayName,
                    modifier = Modifier.fillMaxWidth().clickable { chosen = op; pin = "" }
                        .background(if (chosen == op) TillColors.issuedBg else TillColors.surface).padding(10.dp),
                )
            }
            chosen?.let { op ->
                OutlinedTextField(
                    pin, { pin = it.filter(Char::isDigit).take(8) },
                    label = { Text("PIN for ${op.displayName}") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (pin.length >= 4) c.unlockWithOperator(op, pin) }),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { c.unlockWithOperator(op, pin) }, enabled = !c.busy && pin.length >= 4) {
                        Text(if (c.busy) "Checking…" else "Unlock as ${op.displayName}")
                    }
                    OutlinedButton(onClick = { switching = false; pin = "" }) {
                        Text("Back")
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenSessionScreen(c: TillController) {
    var float by remember { mutableStateOf("2000.00") }
    var correcting by remember { mutableStateOf(false) }
    Panel("Open the session") {
        Text("Count the float into the drawer and key it.", color = TillColors.textMuted)
        OutlinedTextField(
            float, { float = it }, label = { Text("Float (LKR)") }, singleLine = true,
            keyboardActions = KeyboardActions(onDone = { c.openSession(float) }),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        )
        Button(onClick = { c.openSession(float) }, enabled = !c.busy) { Text("Open session") }
        val date = c.businessDate
        if (date != null) {
            Text("The till's business date: $date", color = TillColors.textMuted)
            // A date opened from a wrong PC clock is corrected by a supervisor (decision D-4).
            if (c.clockDate?.let { it < date } == true) {
                OutlinedButton(onClick = { correcting = true }) { Text("Move the business date back (supervisor)") }
            }
        }
    }
    if (correcting) BusinessDateDialog(c) { correcting = false }
}

@Composable
private fun BusinessDateDialog(c: TillController, close: () -> Unit) {
    var date by remember { mutableStateOf(c.clockDate?.toString() ?: "") }
    var supervisor by remember { mutableStateOf(c.supervisors.firstOrNull()) }
    var pin by remember { mutableStateOf("") }
    val trial = c.supervisors.isEmpty() && c.trialCashierOffered
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Move the business date back") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Receipts and sessions already issued keep their date. Check the PC's date and time first.",
                    color = TillColors.textMuted,
                )
                OutlinedTextField(date, { date = it }, label = { Text("Business date (yyyy-mm-dd)") }, singleLine = true)
                if (!trial) {
                    if (c.supervisors.isEmpty()) {
                        Text("No operator of this shop may correct the business date; ask the office.", color = TillColors.alertText)
                    }
                    c.supervisors.forEach { op ->
                        Text(
                            op.displayName,
                            modifier = Modifier.fillMaxWidth().clickable { supervisor = op }
                                .background(if (supervisor == op) TillColors.issuedBg else TillColors.surface).padding(8.dp),
                        )
                    }
                    OutlinedTextField(
                        pin, { pin = it.filter(Char::isDigit).take(8) }, label = { Text("Supervisor's PIN") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { c.correctBusinessDate(date, if (trial) null else supervisor, pin, close) },
                enabled = !c.busy && (trial || (supervisor != null && pin.length >= 4)),
            ) { Text("Correct") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun SellScreen(c: TillController) {
    var scan by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Item>>(emptyList()) }
    var payingMode by remember { mutableStateOf<String?>(null) }
    var cashMovementMode by remember { mutableStateOf<String?>(null) }
    var showParked by remember { mutableStateOf(false) }
    var showKhataRepayment by remember { mutableStateOf(false) }
    val scanFocus = remember { FocusRequester() }
    LaunchedEffect(payingMode, cashMovementMode, showKhataRepayment, c.needsPrice) {
        if (payingMode == null && cashMovementMode == null && !showKhataRepayment && c.needsPrice == null) scanFocus.requestFocus()
    }

    Row(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.F2 -> { if (c.lines.isNotEmpty()) payingMode = "CASH"; true }
                Key.F3 -> { if (c.lines.isNotEmpty()) payingMode = "CARD"; true }
                Key.F4 -> { if (c.lines.isNotEmpty()) payingMode = "WALLET"; true }
                Key.F5 -> { if (c.lines.isNotEmpty()) payingMode = "QR"; true }
                Key.F6 -> { if (c.lines.isNotEmpty()) payingMode = "ACCOUNT"; true }
                Key.F7 -> { cashMovementMode = "DROP"; true }
                Key.F8 -> { cashMovementMode = "PAYOUT"; true }
                Key.F9 -> { showKhataRepayment = true; true }
                Key.F10 -> { c.toCloseSession(); true }
                else -> false
            }
        },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(3f).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (c.customerClass == null && c.beneficiaryMode == TillController.BeneficiaryMode.NONE) {
                    Button(onClick = { c.clearBeneficiary() }) { Text("General") }
                } else {
                    OutlinedButton(onClick = { c.clearBeneficiary() }) { Text("General") }
                }

                if (c.customerClass == "MEMBER" || c.beneficiaryMode == TillController.BeneficiaryMode.MEMBER) {
                    Button(onClick = {
                        if (c.customerClass == "MEMBER") c.clearBeneficiary()
                        else c.selectBeneficiaryMode(TillController.BeneficiaryMode.MEMBER)
                    }) {
                        Text(if (c.customerClass == "MEMBER") "Member: Applied" else "Member (Scanning...)")
                    }
                } else {
                    OutlinedButton(onClick = { c.selectBeneficiaryMode(TillController.BeneficiaryMode.MEMBER) }) {
                        Text("Member")
                    }
                }

                if (c.customerClass == "EMPLOYEE" || c.beneficiaryMode == TillController.BeneficiaryMode.EMPLOYEE) {
                    Button(onClick = {
                        if (c.customerClass == "EMPLOYEE") c.clearBeneficiary()
                        else c.selectBeneficiaryMode(TillController.BeneficiaryMode.EMPLOYEE)
                    }) {
                        Text(if (c.customerClass == "EMPLOYEE") "Employee: Applied" else "Employee (Entering...)")
                    }
                } else {
                    OutlinedButton(onClick = { c.selectBeneficiaryMode(TillController.BeneficiaryMode.EMPLOYEE) }) {
                        Text("Employee")
                    }
                }
            }
            val scanLabel = when (c.beneficiaryMode) {
                TillController.BeneficiaryMode.MEMBER -> "Scan or enter Member card barcode, then Enter"
                TillController.BeneficiaryMode.EMPLOYEE -> "Enter Employee number, then Enter"
                TillController.BeneficiaryMode.NONE -> "Scan or type a barcode or name, then Enter"
            }
            OutlinedTextField(
                scan,
                { scan = it; results = if (c.beneficiaryMode == TillController.BeneficiaryMode.NONE && it.length >= 2 && !it.all(Char::isDigit)) c.search(it) else emptyList() },
                label = { Text(scanLabel) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(scanFocus),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    results = if (results.size == 1) { c.add(results.single()); emptyList() } else c.scan(scan)
                    scan = ""
                }),
            )
            if (results.isNotEmpty()) {
                Surface(tonalElevation = 2.dp) {
                    Column {
                        results.take(8).forEach { item ->
                            Row(
                                Modifier.fillMaxWidth().clickable { c.add(item); results = emptyList(); scan = "" }.padding(8.dp),
                            ) {
                                Text("${item.name.en}  ${item.name.si ?: ""}", Modifier.weight(1f))
                                Text(item.price?.display() ?: "no price", color = TillColors.textMuted)
                            }
                        }
                    }
                }
            }
            Basket(c)
        }
        Column(
            Modifier.weight(2f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Surface(Modifier.fillMaxWidth(), tonalElevation = 1.dp) {
                Column(Modifier.padding(8.dp)) {
                    Text("Total", color = TillColors.textMuted, fontSize = 12.sp)
                    Text("LKR ${c.total.display()}", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text("${c.lines.size} lines", color = TillColors.textMuted, fontSize = 12.sp)
                }
            }
            val compactPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 32.dp) {
                Button(
                    onClick = { payingMode = "CASH" },
                    enabled = c.lines.isNotEmpty() && !c.busy,
                    contentPadding = compactPadding,
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                ) {
                    Text("Cash  (F2)", fontSize = 17.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { payingMode = "CARD" },
                        enabled = c.lines.isNotEmpty() && !c.busy,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f).height(34.dp),
                    ) {
                        Text("Card (F3)", fontSize = 12.sp)
                    }
                    Button(
                        onClick = { payingMode = "WALLET" },
                        enabled = c.lines.isNotEmpty() && !c.busy,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f).height(34.dp),
                    ) {
                        Text("Wallet (F4)", fontSize = 12.sp)
                    }
                    Button(
                        onClick = { payingMode = "QR" },
                        enabled = c.lines.isNotEmpty() && !c.busy,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f).height(34.dp),
                    ) {
                        Text("QR (F5)", fontSize = 12.sp)
                    }
                }
                Button(
                    onClick = { payingMode = "ACCOUNT" },
                    enabled = c.lines.isNotEmpty() && !c.busy,
                    contentPadding = compactPadding,
                    modifier = Modifier.fillMaxWidth().height(36.dp),
                ) {
                    Text("Account / Khata (F6)", fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { cashMovementMode = "DROP" },
                        enabled = !c.busy,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f).height(32.dp),
                    ) {
                        Text("Drop (F7)", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { cashMovementMode = "PAYOUT" },
                        enabled = !c.busy,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f).height(32.dp),
                    ) {
                        Text("Pay-out (F8)", fontSize = 12.sp)
                    }
                }
                OutlinedButton(
                    onClick = { showKhataRepayment = true },
                    enabled = !c.busy,
                    contentPadding = compactPadding,
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                ) {
                    Text("Khata Repayment (F9)", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { c.clearSale() },
                    enabled = c.lines.isNotEmpty(),
                    contentPadding = compactPadding,
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                ) { Text("Clear the sale", fontSize = 12.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { c.parkSale() },
                        enabled = c.lines.isNotEmpty() && !c.busy,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f).height(32.dp),
                    ) { Text("Park sale", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = { c.refreshParkedSales { showParked = true } },
                        enabled = !c.busy,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f).height(32.dp),
                    ) { Text("Parked sales", fontSize = 12.sp) }
                }
                OutlinedButton(
                    onClick = { c.reprintLast() },
                    enabled = c.lastReceipt != null,
                    contentPadding = compactPadding,
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                ) {
                    Text("Reprint ${c.lastReceipt?.numberDisplay ?: "last receipt"}", fontSize = 12.sp)
                }
                if (c.canEnterShopManagement) {
                    OutlinedButton(
                        onClick = { c.enterShopManagement() },
                        contentPadding = compactPadding,
                        modifier = Modifier.fillMaxWidth().height(32.dp),
                    ) {
                        Text("Shop Management", fontSize = 12.sp)
                    }
                }
                OutlinedButton(
                    onClick = { c.toCloseSession() },
                    contentPadding = compactPadding,
                    modifier = Modifier.fillMaxWidth().height(34.dp),
                ) { Text("Close the session  (F10)", fontSize = 13.sp) }
            }
            c.lastReceipt?.let { r ->
                Text("Last: ${r.numberDisplay} · LKR ${r.gross.display()} · change ${r.change.display()}", color = TillColors.textMuted, fontSize = 12.sp)
            }
            c.lastRepayment?.let { p ->
                Text("Last CPR: ${p.docNumberDisplay} · LKR ${p.amount.display()} · ${p.accountNo}", color = TillColors.textMuted, fontSize = 12.sp)
            }
            Text("Printer: ${c.printerDescription}", color = TillColors.textMuted, fontSize = 11.sp)
        }
    }
    when (payingMode) {
        "CASH" -> CashDialog(c) { payingMode = null }
        "CARD", "WALLET", "QR" -> DigitalPayDialog(c, payingMode!!) { payingMode = null }
        "ACCOUNT" -> AccountPayDialog(c) { payingMode = null }
    }
    cashMovementMode?.let { mode ->
        CashMovementDialog(c, mode) { cashMovementMode = null }
    }
    if (showKhataRepayment) {
        KhataRepaymentDialog(c) { showKhataRepayment = false }
    }
    if (showParked) {
        ParkedSalesDialog(c) { showParked = false }
    }
    c.needsPrice?.let { PriceDialog(c, it) }
}

@Composable
private fun ParkedSalesDialog(c: TillController, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Parked sales") },
        text = {
            if (c.parkedSales.isEmpty()) {
                Text("No sales are parked in this session.", color = TillColors.textMuted)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(c.parkedSales, key = { it.id }) { sale ->
                        Surface(Modifier.fillMaxWidth(), tonalElevation = 1.dp) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("${sale.lines.size} line${if (sale.lines.size == 1) "" else "s"}", fontWeight = FontWeight.Bold)
                                    val total = sale.lines.fold(lk.coopfed.knoweb.till.core.money.Money.ZERO) { sum, line ->
                                        sum + line.qty.times(line.unitPrice)
                                    }
                                    Text("LKR ${total.display()}", color = TillColors.textMuted)
                                    Text(
                                        "Parked ${c.parkedAgeMinutes(sale)} min ago by ${sale.operatorUserId.takeLast(8)}",
                                        color = TillColors.textMuted,
                                        fontSize = 12.sp,
                                    )
                                }
                                Button(onClick = { c.resumeParkedSale(sale.id, close) }, enabled = !c.busy) { Text("Resume") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Close") } },
    )
}

@Composable
private fun CashMovementDialog(c: TillController, mode: String, close: () -> Unit) {
    var amount by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val isDrop = mode == "DROP"
    val title = if (isDrop) "Cash Drop (Safe)" else "Cash Pay-out"
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (isDrop) "Record cash dropped from drawer into safe. Drawer will open and slip will print."
                    else "Record pay-out from drawer. Drawer will open and slip will print.",
                    color = TillColors.textMuted,
                )
                OutlinedTextField(
                    amount,
                    { amount = it },
                    label = { Text("Amount (LKR)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    reason,
                    { reason = it },
                    label = { Text("Reason (mandatory)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isDrop) c.recordCashDrop(amount, reason, close)
                    else c.recordPayout(amount, reason, close)
                },
                enabled = !c.busy && amount.isNotBlank() && reason.isNotBlank(),
            ) { Text("Confirm & Print") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun Basket(c: TillController) {
    Surface(Modifier.fillMaxWidth(), tonalElevation = 1.dp) {
        LazyColumn(Modifier.fillMaxWidth()) {
            itemsIndexed(c.lines) { i, line ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(line.item.name.en, fontWeight = FontWeight.Medium)
                        line.item.name.si?.let { Text(it, color = TillColors.textMuted, fontSize = 13.sp) }
                    }
                    TextButton(onClick = { c.changeQty(i, -1) }) { Text("−") }
                    Text(line.qty.display(), Modifier.width(40.dp), textAlign = TextAlign.Center)
                    TextButton(onClick = { c.changeQty(i, +1) }) { Text("+") }
                    Text("× ${line.unitPrice.display()}", Modifier.width(110.dp), textAlign = TextAlign.End, color = TillColors.textMuted)
                    Text(line.total.display(), Modifier.width(120.dp), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { c.removeLine(i) }) { Text("Remove") }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun CashDialog(c: TillController, close: () -> Unit) {
    var given by remember { mutableStateOf(c.total.plain()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Cash: LKR ${c.total.display()}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    given, { given = it }, label = { Text("Cash given (LKR)") }, singleLine = true,
                    modifier = Modifier.focusRequester(focus).onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { close(); true } else false
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { c.payCash(given, close) }),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("500", "1000", "5000").forEach { note -> OutlinedButton(onClick = { given = note }) { Text(note) } }
                }
            }
        },
        confirmButton = { Button(onClick = { c.payCash(given, close) }, enabled = !c.busy) { Text("Complete (Enter)") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel (Esc)") } },
    )
}

@Composable
private fun DigitalPayDialog(c: TillController, kind: String, close: () -> Unit) {
    var reference by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val isOnline = c.status.online == true
    val titleKind = when (kind.uppercase()) {
        "CARD" -> "Card"
        "WALLET" -> "Wallet"
        "QR" -> "QR"
        else -> kind
    }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val onComplete = {
        if (reference.isNotBlank() && isOnline) {
            when (kind.uppercase()) {
                "CARD" -> c.payCard(reference.trim(), close)
                "WALLET" -> c.payWallet(reference.trim(), close)
                "QR" -> c.payQr(reference.trim(), close)
            }
        }
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Text("$titleKind Payment: LKR ${c.total.display()}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isOnline) {
                    Text(
                        "Offline: $titleKind payments are refused while offline (Cash only per FR-POS-040)",
                        color = TillColors.disputedText,
                        modifier = Modifier.background(TillColors.disputedBg).padding(8.dp),
                    )
                } else {
                    Text(
                        "Authorize $titleKind on standalone terminal/app, then key the approval reference. Never enter card numbers, PINs or CVV.",
                        color = TillColors.textMuted,
                        fontSize = 13.sp,
                    )
                }
                OutlinedTextField(
                    reference, { reference = it },
                    label = { Text("Terminal Approval Reference") },
                    singleLine = true,
                    enabled = isOnline,
                    modifier = Modifier.focusRequester(focus).onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { close(); true } else false
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onComplete() }),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onComplete,
                enabled = !c.busy && isOnline && reference.isNotBlank(),
            ) {
                Text("Complete (Enter)")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel (Esc)") } },
    )
}

@Composable
private fun PriceDialog(c: TillController, item: Item) {
    var price by remember(item) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { c.cancelKeyedPrice() },
        title = { Text("Price of ${item.name.en}") },
        text = {
            Column {
                Text("The snapshot carries no price for this item yet; key the shelf price.", color = TillColors.textMuted)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    price, { price = it }, label = { Text("Unit price (LKR)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { c.addWithKeyedPrice(price) }),
                )
            }
        },
        confirmButton = { Button(onClick = { c.addWithKeyedPrice(price) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = { c.cancelKeyedPrice() }) { Text("Cancel") } },
    )
}

@Composable
private fun CustomerLookupSection(c: TillController) {
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { c.searchCustomers("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            query,
            { query = it; c.searchCustomers(it) },
            label = { Text("Find customer (phone, account no, or name)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(c.customerResults, key = { it.account.accountId }) { view ->
                val a = view.account
                val isSelected = c.selectedCustomer?.account?.accountId == a.accountId
                val bg = when {
                    isSelected -> TillColors.issuedBg
                    a.status != "OPEN" -> TillColors.disputedBg
                    else -> TillColors.surface
                }
                Column(
                    Modifier.fillMaxWidth().clickable { c.selectCustomer(view) }.background(bg).padding(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${a.name.en} · ${a.accountNo}", fontWeight = FontWeight.Bold)
                        Text(a.status, color = if (a.status == "OPEN") TillColors.textMuted else TillColors.disputedText, fontSize = 12.sp)
                    }
                    Text(
                        "Phone: ${a.phone ?: "-"} · Balance: LKR ${view.provisionalBalance.display()} · Limit: LKR ${a.creditLimit.display()}",
                        fontSize = 12.sp,
                        color = TillColors.textMuted,
                    )
                    Text(
                        "Available: LKR ${view.availableCredit.display()} · Offline cap: ${a.offlineCap?.let { "LKR ${it.display()}" } ?: "None"} · ${if (a.hardBlock) "Hard block" else "Soft limit"}",
                        fontSize = 12.sp,
                        color = TillColors.textMuted,
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun AccountPayDialog(c: TillController, close: () -> Unit) {
    var splitMode by remember { mutableStateOf(false) }
    var accountAmount by remember(c.total) { mutableStateOf(c.total.plain()) }
    var cashGiven by remember(c.total) { mutableStateOf("0.00") }
    val selected = c.selectedCustomer
    val isOnline = c.status.online == true

    val parsedCharge = runCatching { Money.parse(accountAmount.replace(",", "")) }.getOrNull() ?: Money.ZERO
    val effectiveCharge = if (splitMode) parsedCharge else c.total
    val splitCashNeeded = if (splitMode && parsedCharge > Money.ZERO && parsedCharge < c.total) c.total - parsedCharge else Money.ZERO
    val overOfflineCap = !isOnline && selected?.account?.offlineCap != null && effectiveCharge > selected.account.offlineCap!!
    val projected = selected?.let { it.provisionalBalance + effectiveCharge }
    val overLimit = selected != null && projected != null && projected > selected.account.creditLimit

    AlertDialog(
        onDismissRequest = close,
        title = { Text("Account / Khata Tender: LKR ${c.total.display()}") },
        text = {
            Column(Modifier.widthIn(min = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CustomerLookupSection(c)
                selected?.let { view ->
                    val a = view.account
                    if (a.status != "OPEN") {
                        Text(
                            "Refused: Account ${a.accountNo} is ${a.status}.",
                            color = TillColors.disputedText,
                            modifier = Modifier.fillMaxWidth().background(TillColors.disputedBg).padding(8.dp),
                        )
                    } else if (overOfflineCap) {
                        Text(
                            "Offline cap exceeded: LKR ${effectiveCharge.display()} > cap LKR ${a.offlineCap?.display()}. Reduce account share via Split or connect.",
                            color = TillColors.disputedText,
                            modifier = Modifier.fillMaxWidth().background(TillColors.disputedBg).padding(8.dp),
                        )
                    } else if (overLimit && a.hardBlock) {
                        Text(
                            "Hard block: projected balance LKR ${projected.display()} exceeds limit LKR ${a.creditLimit.display()}.",
                            color = TillColors.disputedText,
                            modifier = Modifier.fillMaxWidth().background(TillColors.disputedBg).padding(8.dp),
                        )
                    } else if (overLimit) {
                        Text(
                            "Soft-limit warning: projected balance LKR ${projected.display()} exceeds limit LKR ${a.creditLimit.display()}. Allowed with review flag.",
                            color = TillColors.alertText,
                            modifier = Modifier.fillMaxWidth().background(TillColors.alertBg).padding(8.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!splitMode) Button(onClick = { splitMode = false }) { Text("Full Account") }
                    else OutlinedButton(onClick = { splitMode = false }) { Text("Full Account") }
                    if (splitMode) Button(onClick = {
                        splitMode = true
                        accountAmount = ""
                        cashGiven = ""
                    }) { Text("Split (Account + Cash)") }
                    else OutlinedButton(onClick = {
                        splitMode = true
                        val cap = selected?.account?.offlineCap
                        if (!isOnline && cap != null && cap > Money.ZERO && cap < c.total) {
                            accountAmount = cap.plain()
                            cashGiven = (c.total - cap).plain()
                        } else {
                            accountAmount = ""
                            cashGiven = ""
                        }
                    }) { Text("Split (Account + Cash)") }
                }
                if (splitMode) {
                    OutlinedTextField(
                        accountAmount,
                        { accountAmount = it },
                        label = { Text("Charge to Account (LKR)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    Text("Remaining cash due: LKR ${splitCashNeeded.display()}", fontWeight = FontWeight.Medium)
                    OutlinedTextField(
                        cashGiven,
                        { cashGiven = it },
                        label = { Text("Cash tendered (LKR)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (splitMode) c.paySplitAccountAndCash(cashGiven, accountAmount, close)
                    else c.payAccount(close)
                },
                enabled = !c.busy && selected != null && selected.account.status == "OPEN" && !overOfflineCap &&
                    !(overLimit && selected.account.hardBlock) &&
                    (!splitMode || (parsedCharge > Money.ZERO && parsedCharge < c.total && cashGiven.isNotBlank())),
            ) { Text("Complete Account Sale") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun KhataRepaymentDialog(c: TillController, close: () -> Unit) {
    var draftOperationId by remember { mutableStateOf(c.newKhataRepaymentOperationId()) }
    var amount by remember { mutableStateOf("") }
    var reference by remember { mutableStateOf("") }
    val selected = c.selectedCustomer
    val parsedAmount = runCatching { Money.parse(amount.replace(",", "")) }.getOrNull()
    val validAmount = parsedAmount != null && parsedAmount > Money.ZERO

    AlertDialog(
        onDismissRequest = close,
        title = { Text("Khata Repayment (CPR · Cash)") },
        text = {
            Column(Modifier.widthIn(min = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CustomerLookupSection(c)
                selected?.let { view ->
                    val newBalance = parsedAmount?.let { view.provisionalBalance - it }
                    Surface(Modifier.fillMaxWidth(), tonalElevation = 1.dp) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "Customer: ${view.account.name.en} (${view.account.accountNo}) · Status: ${view.account.status}",
                                fontWeight = FontWeight.Bold,
                            )
                            Text("Current balance (provisional): LKR ${view.provisionalBalance.display()}")
                            if (newBalance != null && validAmount) {
                                Text(
                                    "New balance after payment: LKR ${newBalance.display()} (provisional)",
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    amount,
                    { amount = it },
                    label = { Text("Cash repayment amount (LKR)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    reference,
                    { reference = it },
                    label = { Text("Note / Slip Reference (optional, no PII)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    selected?.let { c.recordKhataRepayment(it.account.accountId, amount, reference, close, draftOperationId) }
                },
                enabled = !c.busy && selected != null && validAmount,
            ) { Text("Record Payment & Print") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun CloseSessionScreen(c: TillController) {
    var counted by remember { mutableStateOf("") }
    Panel("Close the session") {
        Text("Count the cash in the drawer and key the total. The till does not show what it expects.", color = TillColors.textMuted)
        OutlinedTextField(
            counted, { counted = it }, label = { Text("Counted cash (LKR)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { c.closeSession(counted) }),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { c.closeSession(counted) }, enabled = !c.busy && counted.isNotBlank()) { Text("Close and print the Z-report") }
            OutlinedButton(onClick = { c.backToSelling() }) { Text("Back to selling") }
        }
    }
}

@Composable
private fun ZReportScreen(c: TillController) {
    val z = c.lastZReport ?: return
    Panel("Z-report · ${z.session.businessDate}") {
        @Composable
        fun line(label: String, value: String, bold: Boolean = false) = Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f))
            Text(value, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        }
        line("Cashier", z.session.operatorName)
        line("Receipts", "${z.receiptCount}" + (z.firstReceipt?.let { "  ($it … ${z.lastReceipt})" } ?: ""))
        line("Sales", "LKR ${z.grossSales.display()}", bold = true)
        if (z.cashRepayments > Money.ZERO) {
            line("Khata repayments (cash)", "LKR ${z.cashRepayments.display()}")
        }
        line("Float", z.floatAmount.display())
        line("Expected cash", z.expectedCash.display(), bold = true)
        line("Counted cash", z.countedCash?.display() ?: "-")
        line("Variance", z.variance?.display() ?: "-", bold = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { c.afterZReport() }) { Text("Done") }
            OutlinedButton(onClick = { c.reprintZReport() }) { Text("Print again") }
        }
    }
}
