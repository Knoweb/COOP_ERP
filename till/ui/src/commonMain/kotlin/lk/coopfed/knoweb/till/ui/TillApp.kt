package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
    DisposableEffect(controller) {
        onDispose { controller.stop() }
    }
    TillTheme {
        Surface(
            Modifier.fillMaxSize().onPreviewKeyEvent {
                controller.recordActivity()
                false
            },
            color = MaterialTheme.colorScheme.background,
        ) {
            if (controller.screen == Screen.ENROL || controller.screen == Screen.SIGN_IN) {
                Box(Modifier.fillMaxSize()) {
                    when (controller.screen) {
                        Screen.ENROL -> EnrolScreen(controller, defaults)
                        Screen.SIGN_IN -> SignInScreen(controller)
                        else -> Unit
                    }
                    controller.problemsShown?.let { ProblemsDialog(controller, it) }
                }
            } else if (
                controller.screen == Screen.OPEN_SESSION ||
                controller.screen == Screen.SELL ||
                controller.screen == Screen.LOCKED ||
                controller.screen == Screen.CLOSE_SESSION ||
                controller.screen == Screen.Z_REPORT ||
                controller.screen == Screen.SHOP_MGMT_HOME ||
                controller.screen == Screen.SHOP_COUNT ||
                controller.screen == Screen.SHOP_WRITEOFF ||
                controller.screen == Screen.SHOP_REPACK ||
                controller.screen == Screen.SHOP_TRANSFER ||
                controller.screen == Screen.SHOP_GRN
            ) {
                Column(Modifier.fillMaxSize()) {
                    TopBar(controller)
                    Banners(controller)
                    controller.problemsShown?.let { ProblemsDialog(controller, it) }
                    when (controller.screen) {
                        Screen.OPEN_SESSION -> OpenSessionScreen(controller)
                        Screen.SELL -> SellScreen(controller)
                        Screen.LOCKED -> LockScreen(controller)
                        Screen.CLOSE_SESSION -> CloseSessionScreen(controller)
                        Screen.Z_REPORT -> ZReportScreen(controller)
                        Screen.SHOP_MGMT_HOME -> ShopMgmtHomeScreen(controller)
                        Screen.SHOP_COUNT -> ShopCountScreen(controller)
                        Screen.SHOP_WRITEOFF -> ShopWriteOffScreen(controller)
                        Screen.SHOP_REPACK -> ShopRepackScreen(controller)
                        Screen.SHOP_TRANSFER -> ShopTransferScreen(controller)
                        Screen.SHOP_GRN -> ShopGrnScreen(controller)
                        else -> Unit
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    TopBar(controller)
                    Banners(controller)
                    MessageBar(controller)
                    controller.problemsShown?.let { ProblemsDialog(controller, it) }
                    Box(Modifier.fillMaxSize().padding(16.dp)) {
                        when (controller.screen) {
                            Screen.STARTING -> Text("Opening the till's database…")
                            Screen.ENROL, Screen.SIGN_IN, Screen.OPEN_SESSION -> Unit
                            Screen.SELL -> SellScreen(controller)
                            Screen.CLOSE_SESSION -> CloseSessionScreen(controller)
                            Screen.Z_REPORT -> ZReportScreen(controller)
                            Screen.LOCKED -> LockScreen(controller)
                            Screen.SHOP_MGMT_HOME, Screen.SHOP_GRN, Screen.SHOP_COUNT, Screen.SHOP_WRITEOFF, Screen.SHOP_REPACK, Screen.SHOP_TRANSFER -> Unit
                        }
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
    val uiFont = rememberPosFontFamily()
    val s = c.status
    val (syncText, syncStyle) = syncPillStyle(c)
    val leftContent = @Composable {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CoopLogoMedallion(size = 38.dp, borderWidth = 1.5.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = c.shopName,
                        color = LightPosPalette.textMain,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        color = LightPosPalette.pillBlushBg,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                    ) {
                        Text(
                            text = "Co-op ERP",
                            color = LightPosPalette.primary,
                            fontFamily = uiFont,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Surface(
                        color = LightPosPalette.pillIndigoBg,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, LightPosPalette.pillIndigoBorder),
                    ) {
                        Text(
                            text = "POS",
                            color = LightPosPalette.secondary,
                            fontFamily = uiFont,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = c.tillLabel,
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val operator = c.operatorName
                    if (operator != null) {
                        Text(
                            text = "·",
                            color = LightPosPalette.placeholderText,
                            fontFamily = uiFont,
                            fontSize = 11.5.sp,
                        )
                        Text(
                            text = operator,
                            color = LightPosPalette.primary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
    val rightContent = @Composable {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LightStatusPill(
                uiFont = uiFont,
                text = syncText,
                textColor = syncStyle.fg,
                bgColor = syncStyle.bg,
                borderColor = syncStyle.border,
                dotColor = syncStyle.dot,
            )
            if (s.problems > 0) {
                // Facts central refused and other problems the office must see (TWK-05).
                HeaderActionButton(
                    text = "${s.problems} problem${if (s.problems == 1L) "" else "s"} for the office",
                    textColor = LightPosPalette.alertText,
                    borderColor = LightPosPalette.alertBorder,
                    bgColor = LightPosPalette.alertBg,
                    onClick = { c.showProblems() },
                )
            }
            if (c.screen != Screen.ENROL && c.screen != Screen.STARTING && c.screen != Screen.LOCKED) {
                HeaderActionButton(
                    text = "Sync now",
                    textColor = LightPosPalette.textMain,
                    borderColor = LightPosPalette.headerBorder,
                    onClick = { c.syncNow() },
                )
            }
            if (c.canEnterShopManagement && c.screen == Screen.SELL) {
                HeaderActionButton(
                    text = "Shop Mgmt",
                    textColor = LightPosPalette.secondary,
                    borderColor = LightPosPalette.pillIndigoBorder,
                    bgColor = LightPosPalette.pillIndigoBg,
                    onClick = { c.enterShopManagement() },
                )
            }
            if (c.screen in setOf(Screen.SHOP_MGMT_HOME, Screen.SHOP_GRN, Screen.SHOP_COUNT, Screen.SHOP_WRITEOFF, Screen.SHOP_REPACK, Screen.SHOP_TRANSFER)) {
                HeaderActionButton(
                    text = "Sales Mode",
                    textColor = LightPosPalette.primary,
                    borderColor = LightPosPalette.pillBlushBorder,
                    bgColor = LightPosPalette.pillBlushBg,
                    onClick = { c.exitShopManagement() },
                )
            }
            if (c.operatorName != null && c.screen != Screen.SIGN_IN && c.screen != Screen.LOCKED) {
                HeaderActionButton(
                    text = "Lock",
                    textColor = LightPosPalette.textMain,
                    borderColor = LightPosPalette.headerBorder,
                    onClick = { c.lock() },
                )
                HeaderActionButton(
                    text = "Sign out",
                    textColor = LightPosPalette.primary,
                    borderColor = LightPosPalette.pillBlushBorder,
                    bgColor = LightPosPalette.pillBlushBg,
                    onClick = { c.signOut() },
                )
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(3.dp).background(
                androidx.compose.ui.graphics.Brush.horizontalGradient(
                    colors = listOf(LightPosPalette.primary, LightPosPalette.primaryMid, LightPosPalette.secondary),
                ),
            ),
        )
        Surface(
            color = LightPosPalette.headerBg,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                if (maxWidth >= 900.dp) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.weight(1f)) { leftContent() }
                        rightContent()
                    }
                } else {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        leftContent()
                        rightContent()
                    }
                }
            }
        }
        HorizontalDivider(color = LightPosPalette.headerBorder)
    }
}

@Composable
private fun HeaderActionButton(
    text: String,
    textColor: Color,
    borderColor: Color,
    bgColor: Color = Color.White,
    onClick: () -> Unit,
) {
    Surface(
        color = bgColor,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .height(34.dp)
            .pointerHoverIcon(PointerIcon.Hand),
    ) {
        OutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            border = null,
            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 0.dp),
            modifier = Modifier.height(34.dp),
        ) {
            Text(
                text = text,
                color = textColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                softWrap = false,
                maxLines = 1,
            )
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
    val uiFont = rememberPosFontFamily()
    Dialog(
        onDismissRequest = { c.closeProblems() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(16.dp),
            shadowElevation = 12.dp,
            border = BorderStroke(1.dp, LightPosPalette.cardBorder),
            modifier = Modifier
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .widthIn(max = 580.dp)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        color = LightPosPalette.disputedBg,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, LightPosPalette.disputedBorder),
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            ShopWarningTriangleIcon(color = LightPosPalette.disputedText)
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Problems for the office",
                            color = LightPosPalette.textMain,
                            fontFamily = uiFont,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = "Central could not apply these synced facts. They remain issued on this till until repaired at central.",
                            color = LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 12.sp,
                        )
                    }
                    Surface(
                        color = LightPosPalette.disputedBg,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, LightPosPalette.disputedBorder),
                    ) {
                        Text(
                            text = "${problems.size} ${if (problems.size == 1) "problem" else "problems"}",
                            color = LightPosPalette.disputedText,
                            fontFamily = uiFont,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                HorizontalDivider(color = LightPosPalette.divider)

                Surface(
                    color = Color(0xFFF8FAFC),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, LightPosPalette.headerBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 100.dp, max = 380.dp),
                        contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(problems) { _, p ->
                            val isQuarantined = p.kind == Anomaly.QUARANTINED
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isQuarantined) LightPosPalette.disputedBorder else LightPosPalette.headerBorder,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = Times.printed(Instant.fromEpochMilliseconds(p.notedAt), c.zoneForScreens) + " · " + p.kind,
                                            color = LightPosPalette.textMuted,
                                            fontFamily = uiFont,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Surface(
                                            color = if (isQuarantined) LightPosPalette.disputedBg else Color(0xFFF1F5F9),
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(
                                                1.dp,
                                                if (isQuarantined) LightPosPalette.disputedBorder else LightPosPalette.headerBorder,
                                            ),
                                        ) {
                                            Text(
                                                text = p.kind,
                                                color = if (isQuarantined) LightPosPalette.disputedText else LightPosPalette.textMain,
                                                fontFamily = uiFont,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = p.detail,
                                        color = LightPosPalette.textMain,
                                        fontFamily = uiFont,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        lineHeight = 18.sp,
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ShopPrimaryActionButton(
                        text = "Seen",
                        loadingText = "Seen",
                        busy = false,
                        enabled = true,
                        onClick = { c.closeProblems() },
                        uiFont = uiFont,
                        modifier = Modifier.widthIn(min = 120.dp),
                        height = 40.dp,
                    )
                }
            }
        }
    }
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
internal fun BusinessDateDialog(c: TillController, close: () -> Unit) {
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
internal fun ParkedSalesDialog(c: TillController, close: () -> Unit) {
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
internal fun CashMovementDialog(c: TillController, mode: String, close: () -> Unit) {
    if (mode == "DROP") {
        CashDropDialog(c = c, close = close)
    } else {
        CashPayOutDialog(c = c, close = close)
    }
}

@Composable
internal fun CashDialog(c: TillController, close: () -> Unit) {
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
internal fun DigitalPayDialog(c: TillController, kind: String, close: () -> Unit) {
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
internal fun PriceDialog(c: TillController, item: Item) {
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
internal fun AccountPayDialog(c: TillController, close: () -> Unit) {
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

