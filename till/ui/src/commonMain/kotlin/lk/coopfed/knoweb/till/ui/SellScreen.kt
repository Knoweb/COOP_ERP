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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lk.coopfed.knoweb.till.core.sale.BasketLine
import lk.coopfed.knoweb.till.core.snapshot.Item

/**
 * Screen 04 — Sales & Billing Workspace.
 *
 * Commercial two-column retail POS workspace aligned with Co-op ERP light-neutral design tokens:
 * - Left (~62%): customer class selector, compact keyboard-first barcode/search entry, and basket table.
 * - Right (~38%): order summary total, compact 2x2 payment grid, secondary sale management tools,
 *   and a visually separated session & cash drawer panel.
 *
 * Preserves all controller state, beneficiary logic, offline digital-payment restrictions, shortcuts
 * (Enter, F2, F3, F4, F5, F7, F8, F10), and dialogs untouched.
 */
@Composable
internal fun SellScreen(c: TillController) {
    val uiFont = rememberPosFontFamily()
    var scan by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Item>>(emptyList()) }
    var payingMode by remember { mutableStateOf<String?>(null) }
    var cashMovementMode by remember { mutableStateOf<String?>(null) }
    var showParked by remember { mutableStateOf(false) }
    var showKhataRepayment by remember { mutableStateOf(false) }
    val scanFocus = remember { FocusRequester() }

    LaunchedEffect(payingMode, cashMovementMode, showParked, showKhataRepayment, c.needsPrice, c.busy, c.beneficiaryMode, c.customerClass) {
        if (payingMode == null && cashMovementMode == null && !showParked && !showKhataRepayment && c.needsPrice == null && !c.busy) {
            scanFocus.requestFocus()
        }
    }

    val submitScan = {
        results = if (results.size == 1) {
            c.add(results.single())
            emptyList()
        } else {
            c.scan(scan)
        }
        scan = ""
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(TillColors.surfaceSubtle)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.F2 -> { if (c.lines.isNotEmpty() && !c.busy) payingMode = "CASH"; true }
                    Key.F3 -> { if (c.lines.isNotEmpty() && !c.busy) payingMode = "CARD"; true }
                    Key.F4 -> { if (c.lines.isNotEmpty() && !c.busy) payingMode = "WALLET"; true }
                    Key.F5 -> { if (c.lines.isNotEmpty() && !c.busy) payingMode = "QR"; true }
                    Key.F6 -> { if (c.lines.isNotEmpty() && !c.busy) payingMode = "ACCOUNT"; true }
                    Key.F7 -> { if (!c.busy) cashMovementMode = "DROP"; true }
                    Key.F8 -> { if (!c.busy) cashMovementMode = "PAYOUT"; true }
                    Key.F9 -> { if (!c.busy) showKhataRepayment = true; true }
                    Key.F10 -> { c.toCloseSession(); true }
                    else -> false
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 1480.dp)
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            val wide = maxWidth >= 900.dp
            if (wide) {
                Row(
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    LeftProductAndBasketColumn(
                        controller = c,
                        uiFont = uiFont,
                        scan = scan,
                        onScanChange = { next ->
                            scan = next
                            results = if (
                                c.beneficiaryMode == TillController.BeneficiaryMode.NONE &&
                                next.length >= 2 &&
                                !next.all(Char::isDigit)
                            ) {
                                c.search(next)
                            } else {
                                emptyList()
                            }
                        },
                        onSubmitScan = submitScan,
                        results = results,
                        onSelectResult = { item ->
                            c.add(item)
                            results = emptyList()
                            scan = ""
                        },
                        scanFocus = scanFocus,
                        modifier = Modifier.weight(0.62f).fillMaxHeight(),
                    )

                    RightBillingPanel(
                        controller = c,
                        uiFont = uiFont,
                        onPay = { mode -> payingMode = mode },
                        onCashMovement = { mode -> cashMovementMode = mode },
                        onOpenKhataRepayment = { showKhataRepayment = true },
                        onOpenParked = { c.refreshParkedSales { showParked = true } },
                        modifier = Modifier
                            .weight(0.38f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    )
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    LeftProductAndBasketColumn(
                        controller = c,
                        uiFont = uiFont,
                        scan = scan,
                        onScanChange = { next ->
                            scan = next
                            results = if (
                                c.beneficiaryMode == TillController.BeneficiaryMode.NONE &&
                                next.length >= 2 &&
                                !next.all(Char::isDigit)
                            ) {
                                c.search(next)
                            } else {
                                emptyList()
                            }
                        },
                        onSubmitScan = submitScan,
                        results = results,
                        onSelectResult = { item ->
                            c.add(item)
                            results = emptyList()
                            scan = ""
                        },
                        scanFocus = scanFocus,
                        modifier = Modifier.fillMaxWidth().height(420.dp),
                    )

                    RightBillingPanel(
                        controller = c,
                        uiFont = uiFont,
                        onPay = { mode -> payingMode = mode },
                        onCashMovement = { mode -> cashMovementMode = mode },
                        onOpenKhataRepayment = { showKhataRepayment = true },
                        onOpenParked = { c.refreshParkedSales { showParked = true } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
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
private fun LeftProductAndBasketColumn(
    controller: TillController,
    uiFont: FontFamily,
    scan: String,
    onScanChange: (String) -> Unit,
    onSubmitScan: () -> Unit,
    results: List<Item>,
    onSelectResult: (Item) -> Unit,
    scanFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProductEntryAndCustomerCard(
            controller = controller,
            uiFont = uiFont,
            scan = scan,
            onScanChange = onScanChange,
            onSubmitScan = onSubmitScan,
            results = results,
            onSelectResult = onSelectResult,
            scanFocus = scanFocus,
        )

        SellFeedbackBanner(controller = controller, uiFont = uiFont)

        BasketTableCard(
            controller = controller,
            uiFont = uiFont,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}

@Composable
private fun ProductEntryAndCustomerCard(
    controller: TillController,
    uiFont: FontFamily,
    scan: String,
    onScanChange: (String) -> Unit,
    onSubmitScan: () -> Unit,
    results: List<Item>,
    onSelectResult: (Item) -> Unit,
    scanFocus: FocusRequester,
) {
    val scanPlaceholder = when (controller.beneficiaryMode) {
        TillController.BeneficiaryMode.MEMBER -> "Scan or enter Member card barcode, then Enter"
        TillController.BeneficiaryMode.EMPLOYEE -> "Enter Employee number, then Enter"
        TillController.BeneficiaryMode.NONE -> "Scan or type a barcode or name, then Enter"
    }

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "CUSTOMER TYPE",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                    )
                    CustomerSegmentedTabs(controller = controller, uiFont = uiFont)
                }

                BeneficiaryStatusBadge(controller = controller, uiFont = uiFont)
            }

            OutlinedTextField(
                value = scan,
                onValueChange = onScanChange,
                singleLine = true,
                label = {
                    Text(
                        text = scanPlaceholder,
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Box(Modifier.padding(start = 4.dp)) {
                        if (controller.beneficiaryMode == TillController.BeneficiaryMode.NONE) {
                            SerialStrokeIcon(LightPosPalette.primary)
                        } else {
                            UserStrokeIcon(LightPosPalette.primary)
                        }
                    }
                },
                trailingIcon = {
                    Row(
                        Modifier.padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (scan.isNotEmpty()) {
                            Text(
                                text = "Clear",
                                color = LightPosPalette.primary,
                                fontFamily = uiFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { onScanChange("") }
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                        Surface(
                            color = Color(0xFFF1F5F9),
                            shape = RoundedCornerShape(5.dp),
                            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        ) {
                            Text(
                                text = "Enter",
                                color = LightPosPalette.textMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                },
                textStyle = TextStyle(
                    fontFamily = uiFont,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = LightPosPalette.textMain,
                ),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = LightPosPalette.primary,
                    unfocusedBorderColor = Color(0xFFCBD5E1),
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color(0xFFFDFEFF),
                    cursorColor = LightPosPalette.primary,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSubmitScan() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(scanFocus),
            )

            if (results.isNotEmpty()) {
                SearchResultsDropdown(
                    results = results,
                    uiFont = uiFont,
                    onSelect = onSelectResult,
                )
            }
        }
    }
}

@Composable
private fun CustomerSegmentedTabs(controller: TillController, uiFont: FontFamily) {
    val generalSelected =
        controller.customerClass == null && controller.beneficiaryMode == TillController.BeneficiaryMode.NONE
    val memberSelected =
        controller.customerClass == "MEMBER" || controller.beneficiaryMode == TillController.BeneficiaryMode.MEMBER
    val employeeSelected =
        controller.customerClass == "EMPLOYEE" || controller.beneficiaryMode == TillController.BeneficiaryMode.EMPLOYEE

    Surface(
        color = Color(0xFFF1F5F9),
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
    ) {
        Row(
            Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SegmentedTabButton(
                label = "General",
                selected = generalSelected,
                uiFont = uiFont,
                onClick = { controller.clearBeneficiary() },
            )
            SegmentedTabButton(
                label = "Member",
                selected = memberSelected,
                uiFont = uiFont,
                onClick = {
                    if (controller.customerClass == "MEMBER") {
                        controller.clearBeneficiary()
                    } else {
                        controller.selectBeneficiaryMode(TillController.BeneficiaryMode.MEMBER)
                    }
                },
            )
            SegmentedTabButton(
                label = "Employee",
                selected = employeeSelected,
                uiFont = uiFont,
                onClick = {
                    if (controller.customerClass == "EMPLOYEE") {
                        controller.clearBeneficiary()
                    } else {
                        controller.selectBeneficiaryMode(TillController.BeneficiaryMode.EMPLOYEE)
                    }
                },
            )
        }
    }
}

@Composable
private fun SegmentedTabButton(
    label: String,
    selected: Boolean,
    uiFont: FontFamily,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) Color.White else Color.Transparent,
        shape = RoundedCornerShape(7.dp),
        border = if (selected) BorderStroke(1.dp, LightPosPalette.pillBlushBorder) else null,
        shadowElevation = if (selected) 1.dp else 0.dp,
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand),
    ) {
        Box(
            Modifier.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (selected) LightPosPalette.primary else Color(0xFF475569),
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun BeneficiaryStatusBadge(controller: TillController, uiFont: FontFamily) {
    when {
        controller.customerClass == "MEMBER" -> {
            val idSuffix = controller.beneficiaryIdentifier?.let { " · $it" } ?: ""
            StatusBadgeChip(
                text = "Member applied$idSuffix",
                fg = LightPosPalette.primary,
                bg = LightPosPalette.pillBlushBg,
                border = LightPosPalette.pillBlushBorder,
                uiFont = uiFont,
            )
        }
        controller.customerClass == "EMPLOYEE" -> {
            val idSuffix = controller.beneficiaryIdentifier?.let { " · $it" } ?: ""
            StatusBadgeChip(
                text = "Employee applied$idSuffix",
                fg = LightPosPalette.secondary,
                bg = LightPosPalette.pillIndigoBg,
                border = LightPosPalette.pillIndigoBorder,
                uiFont = uiFont,
            )
        }
        controller.beneficiaryMode == TillController.BeneficiaryMode.MEMBER -> {
            StatusBadgeChip(
                text = "Scanning member card…",
                fg = LightPosPalette.primary,
                bg = LightPosPalette.pillBlushBg,
                border = LightPosPalette.pillBlushBorder,
                uiFont = uiFont,
            )
        }
        controller.beneficiaryMode == TillController.BeneficiaryMode.EMPLOYEE -> {
            StatusBadgeChip(
                text = "Entering employee number…",
                fg = LightPosPalette.secondary,
                bg = LightPosPalette.pillIndigoBg,
                border = LightPosPalette.pillIndigoBorder,
                uiFont = uiFont,
            )
        }
        else -> {
            Text(
                text = "Standard retail price",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun StatusBadgeChip(
    text: String,
    fg: Color,
    bg: Color,
    border: Color,
    uiFont: FontFamily,
) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, border),
    ) {
        Text(
            text = text,
            color = fg,
            fontFamily = uiFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun SearchResultsDropdown(
    results: List<Item>,
    uiFont: FontFamily,
    onSelect: (Item) -> Unit,
) {
    Surface(
        color = Color(0xFFFAFBFD),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
        shadowElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth()) {
            val visible = results.take(8)
            visible.forEachIndexed { idx, item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(item) }
                        .pointerHoverIcon(PointerIcon.Hand)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = item.name.en,
                            color = LightPosPalette.textMain,
                            fontFamily = uiFont,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = buildString {
                            append(item.skuCode)
                            append(" · ")
                            append(item.baseUom)
                            item.name.si?.takeIf { it.isNotBlank() }?.let {
                                append(" · ")
                                append(it)
                            }
                        }
                        Text(
                            text = meta,
                            color = LightPosPalette.textMuted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Surface(
                        color = if (item.price != null) Color.White else LightPosPalette.disputedBg,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(
                            1.dp,
                            if (item.price != null) Color(0xFFE2E8F0) else LightPosPalette.disputedBorder,
                        ),
                    ) {
                        Text(
                            text = item.price?.let { "LKR ${it.display()}" } ?: "Key price",
                            color = if (item.price != null) LightPosPalette.textMain else LightPosPalette.disputedText,
                            fontFamily = uiFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                if (idx < visible.lastIndex) {
                    HorizontalDivider(color = Color(0xFFE2E8F0))
                }
            }
        }
    }
}

@Composable
private fun SellFeedbackBanner(controller: TillController, uiFont: FontFamily) {
    val text = controller.message ?: controller.status.message ?: return
    val isError = controller.message != null && controller.messageIsError

    Surface(
        color = if (isError) LightPosPalette.alertBg else Color(0xFFF0FDF4),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            1.dp,
            if (isError) LightPosPalette.alertBorder else LightPosPalette.issuedBorder,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (isError) LightPosPalette.alertText else LightPosPalette.issuedText),
            )
            Text(
                text = text,
                color = if (isError) LightPosPalette.alertText else LightPosPalette.issuedText,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BasketTableCard(
    controller: TillController,
    uiFont: FontFamily,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        shadowElevation = 2.dp,
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxSize()) {
            // Card title bar
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFF8FAFC))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BasketStrokeIcon(LightPosPalette.primary, iconSize = 17.dp)
                    Text(
                        text = "Shopping Basket",
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    ) {
                        Text(
                            text = "${controller.lines.size} ${if (controller.lines.size == 1) "line" else "lines"}",
                            color = LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }

                if (controller.customerClass != null) {
                    StatusBadgeChip(
                        text = "${controller.customerClass!!.lowercase().replaceFirstChar { it.uppercase() }} pricing",
                        fg = LightPosPalette.primary,
                        bg = LightPosPalette.pillBlushBg,
                        border = LightPosPalette.pillBlushBorder,
                        uiFont = uiFont,
                    )
                }
            }
            HorizontalDivider(color = Color(0xFFE2E8F0))

            if (controller.lines.isEmpty()) {
                Box(
                    Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            color = LightPosPalette.pillBlushBg,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                            modifier = Modifier.size(56.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                BasketStrokeIcon(LightPosPalette.primary, iconSize = 26.dp)
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Your basket is empty",
                            color = LightPosPalette.textMain,
                            fontFamily = uiFont,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Scan an item to begin a sale",
                            color = LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Enter to scan  ·  F2 Cash  ·  F10 Close session",
                            color = LightPosPalette.placeholderText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                    }
                }
            } else {
                // Table header
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFFCFDFE))
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "ITEM",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "QTY",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(102.dp),
                    )
                    Text(
                        text = "UNIT PRICE",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(102.dp),
                    )
                    Text(
                        text = "TOTAL",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(108.dp),
                    )
                    Spacer(Modifier.width(30.dp))
                }
                HorizontalDivider(color = Color(0xFFE2E8F0))

                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    itemsIndexed(controller.lines) { index, line ->
                        BasketItemRow(
                            line = line,
                            uiFont = uiFont,
                            enabled = !controller.busy,
                            onDecrement = { controller.changeQty(index, -1) },
                            onIncrement = { controller.changeQty(index, +1) },
                            onRemove = { controller.removeLine(index) },
                        )
                        HorizontalDivider(color = Color(0xFFF1F5F9))
                    }
                }
            }
        }
    }
}

@Composable
private fun BasketItemRow(
    line: BasketLine,
    uiFont: FontFamily,
    enabled: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = line.item.name.en,
                color = LightPosPalette.textMain,
                fontFamily = uiFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "${line.item.skuCode} · ${line.item.baseUom}",
                    color = LightPosPalette.textMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
                line.item.name.si?.takeIf { it.isNotBlank() }?.let { localName ->
                    Text(
                        text = "· $localName",
                        color = LightPosPalette.textMuted,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Quantity stepper
        Row(
            Modifier.width(102.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            QtyStepperButton(
                symbol = "−",
                description = "Decrease quantity of ${line.item.name.en}",
                enabled = enabled,
                onClick = onDecrement,
            )
            Text(
                text = line.qty.display(),
                color = LightPosPalette.textMain,
                fontFamily = uiFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(38.dp),
            )
            QtyStepperButton(
                symbol = "+",
                description = "Increase quantity of ${line.item.name.en}",
                enabled = enabled,
                onClick = onIncrement,
            )
        }

        Text(
            text = line.unitPrice.display(),
            color = LightPosPalette.textMuted,
            fontFamily = uiFont,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(102.dp),
        )

        Text(
            text = line.total.display(),
            color = LightPosPalette.textMain,
            fontFamily = uiFont,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(108.dp),
        )

        Surface(
            color = Color(0xFFFDF2F2),
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(1.dp, Color(0xFFFECACA)),
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(enabled = enabled, onClick = onRemove)
                .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it }
                .semantics { contentDescription = "Remove ${line.item.name.en}" },
        ) {
            Box(contentAlignment = Alignment.Center) {
                TrashStrokeIcon(if (enabled) LightPosPalette.alertText else LightPosPalette.disabledText)
            }
        }
    }
}

@Composable
private fun QtyStepperButton(
    symbol: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = Color(0xFFF8FAFC),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it }
            .semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = symbol,
                color = if (enabled) LightPosPalette.textMain else LightPosPalette.disabledText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun RightBillingPanel(
    controller: TillController,
    uiFont: FontFamily,
    onPay: (String) -> Unit,
    onCashMovement: (String) -> Unit,
    onOpenKhataRepayment: () -> Unit,
    onOpenParked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasLines = controller.lines.isNotEmpty()
    val isOnline = controller.status.online == true
    val digitalEnabled = hasLines && !controller.busy && isOnline

    Column(
        modifier = modifier.padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
            // 1. Order Summary Card
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "ORDER SUMMARY",
                            color = LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp,
                        )
                        Surface(
                            color = Color(0xFFF8FAFC),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        ) {
                            Text(
                                text = "${controller.lines.size} ${if (controller.lines.size == 1) "line" else "lines"}",
                                color = LightPosPalette.textMain,
                                fontFamily = uiFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Total",
                            color = LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(bottom = 5.dp),
                        )
                        Text(
                            text = "LKR ${controller.total.display()}",
                            color = LightPosPalette.textMain,
                            fontFamily = uiFont,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                            maxLines = 1,
                        )
                    }

                    if (controller.customerClass != null) {
                        HorizontalDivider(color = LightPosPalette.divider)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Customer tier",
                                color = LightPosPalette.textMuted,
                                fontFamily = uiFont,
                                fontSize = 12.sp,
                            )
                            Text(
                                text = buildString {
                                    append(controller.customerClass!!.lowercase().replaceFirstChar { it.uppercase() })
                                    controller.beneficiaryIdentifier?.let { append(" ($it)") }
                                },
                                color = LightPosPalette.primary,
                                fontFamily = uiFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

        // 2. Payment Methods Card (2x2 grid)
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "PAYMENT METHOD",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                    )
                    if (!isOnline) {
                        Text(
                            text = "Offline · Cash only",
                            color = LightPosPalette.disputedText,
                            fontFamily = uiFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaymentTileButton(
                        label = "Cash",
                        shortcut = "F2",
                        primary = true,
                        enabled = hasLines && !controller.busy,
                        uiFont = uiFont,
                        icon = { color -> CashNoteStrokeIcon(color) },
                        onClick = { onPay("CASH") },
                        modifier = Modifier.weight(1f),
                    )
                    PaymentTileButton(
                        label = "Card",
                        shortcut = "F3",
                        primary = false,
                        enabled = digitalEnabled,
                        uiFont = uiFont,
                        icon = { color -> CardStrokeIcon(color) },
                        onClick = { onPay("CARD") },
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaymentTileButton(
                        label = "Wallet",
                        shortcut = "F4",
                        primary = false,
                        enabled = digitalEnabled,
                        uiFont = uiFont,
                        icon = { color -> WalletStrokeIcon(color) },
                        onClick = { onPay("WALLET") },
                        modifier = Modifier.weight(1f),
                    )
                    PaymentTileButton(
                        label = "QR",
                        shortcut = "F5",
                        primary = false,
                        enabled = digitalEnabled,
                        uiFont = uiFont,
                        icon = { color -> QrStrokeIcon(color) },
                        onClick = { onPay("QR") },
                        modifier = Modifier.weight(1f),
                    )
                }

                OutlinedButton(
                    onClick = { onPay("ACCOUNT") },
                    enabled = hasLines && !controller.busy,
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(
                        1.dp,
                        if (hasLines && !controller.busy) LightPosPalette.pillIndigoBorder else Color(0xFFCBD5E1),
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (hasLines && !controller.busy) LightPosPalette.pillIndigoBg else Color(0xFFF1F5F9),
                        contentColor = LightPosPalette.secondary,
                        disabledContainerColor = Color(0xFFF1F5F9),
                        disabledContentColor = Color(0xFF475569),
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .let { if (hasLines && !controller.busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
                ) {
                    Text(
                        text = "Account / Khata (F6)",
                        fontFamily = uiFont,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }

        // 3. Sale Management Tools Card
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "SALE MANAGEMENT",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                    )
                    controller.lastReceipt?.let { r ->
                        Text(
                            text = "Last: ${r.numberDisplay} · LKR ${r.gross.display()}",
                            color = LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SecondaryToolButton(
                        label = "Park sale",
                        enabled = hasLines && !controller.busy,
                        uiFont = uiFont,
                        onClick = { controller.parkSale() },
                        modifier = Modifier.weight(1f),
                    )
                    SecondaryToolButton(
                        label = "Parked sales",
                        enabled = !controller.busy,
                        uiFont = uiFont,
                        onClick = onOpenParked,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SecondaryToolButton(
                        label = "Clear the sale",
                        enabled = hasLines && !controller.busy,
                        dangerTint = hasLines && !controller.busy,
                        uiFont = uiFont,
                        onClick = { controller.clearSale() },
                        modifier = Modifier.weight(1f),
                    )
                    SecondaryToolButton(
                        label = controller.lastReceipt?.let { "Reprint ${it.numberDisplay}" } ?: "Reprint last receipt",
                        enabled = controller.lastReceipt != null && !controller.busy,
                        uiFont = uiFont,
                        onClick = { controller.reprintLast() },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 4. Cash Drawer & Session Tools (Visually separated from sales/payments)
        Surface(
            color = Color(0xFFF1F5F9),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Color(0xFFD5DCE6)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "SESSION & CASH DRAWER",
                    color = Color(0xFF475569),
                    fontFamily = uiFont,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp,
                )

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DrawerActionButton(
                        label = "Drop",
                        shortcut = "F7",
                        downIcon = true,
                        enabled = !controller.busy,
                        uiFont = uiFont,
                        onClick = { onCashMovement("DROP") },
                        modifier = Modifier.weight(1f),
                    )
                    DrawerActionButton(
                        label = "Pay-out",
                        shortcut = "F8",
                        downIcon = false,
                        enabled = !controller.busy,
                        uiFont = uiFont,
                        onClick = { onCashMovement("PAYOUT") },
                        modifier = Modifier.weight(1f),
                    )
                }

                OutlinedButton(
                    onClick = onOpenKhataRepayment,
                    enabled = !controller.busy,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.White,
                        contentColor = LightPosPalette.textMain,
                        disabledContainerColor = Color(0xFFE2E8F0),
                        disabledContentColor = Color(0xFF64748B),
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .let { if (!controller.busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
                ) {
                    Text(
                        text = "Khata Repayment (F9)",
                        fontFamily = uiFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }

                OutlinedButton(
                    onClick = { controller.toCloseSession() },
                    enabled = !controller.busy,
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, Color(0xFFC7D2FE)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.White,
                        contentColor = LightPosPalette.secondary,
                        disabledContainerColor = Color(0xFFE2E8F0),
                        disabledContentColor = LightPosPalette.disabledText,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .let { if (!controller.busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Close the session",
                            fontFamily = uiFont,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        ShortcutKeyBadge(
                            text = "F10",
                            bg = LightPosPalette.pillIndigoBg,
                            fg = LightPosPalette.secondary,
                            border = LightPosPalette.pillIndigoBorder,
                        )
                    }
                }
            }
        }

        controller.lastRepayment?.let { p ->
            Text(
                text = "Last CPR: ${p.docNumberDisplay} · LKR ${p.amount.display()} · ${p.accountNo}",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        // 5. Compact Printer Footer
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PrinterStrokeIcon(LightPosPalette.textMuted)
            Text(
                text = "Printer: ${controller.printerDescription}",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PaymentTileButton(
    label: String,
    shortcut: String,
    primary: Boolean,
    enabled: Boolean,
    uiFont: FontFamily,
    icon: @Composable (Color) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor = when {
        !enabled -> Color(0xFFF1F5F9)
        primary -> LightPosPalette.primary
        else -> Color.White
    }
    val fgColor = when {
        !enabled -> Color(0xFF475569)
        primary -> Color.White
        else -> LightPosPalette.textMain
    }
    val iconColor = when {
        !enabled -> Color(0xFF64748B)
        primary -> Color.White
        else -> LightPosPalette.primary
    }
    val border = when {
        !enabled -> BorderStroke(1.dp, Color(0xFFCBD5E1))
        primary -> null
        else -> BorderStroke(1.dp, LightPosPalette.pillBlushBorder)
    }

    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = bgColor,
            contentColor = fgColor,
            disabledContainerColor = Color(0xFFF1F5F9),
            disabledContentColor = Color(0xFF475569),
        ),
        border = border,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = modifier
            .height(44.dp)
            .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it },
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                icon(iconColor)
                Text(
                    text = label,
                    fontFamily = uiFont,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            ShortcutKeyBadge(
                text = shortcut,
                bg = when {
                    !enabled -> Color(0xFFE2E8F0)
                    primary -> Color.White.copy(alpha = 0.20f)
                    else -> Color(0xFFF8FAFC)
                },
                fg = when {
                    !enabled -> Color(0xFF475569)
                    primary -> Color.White
                    else -> LightPosPalette.textMuted
                },
                border = when {
                    !enabled -> Color(0xFFCBD5E1)
                    primary -> Color.White.copy(alpha = 0.28f)
                    else -> Color(0xFFE2E8F0)
                },
            )
        }
    }
}

@Composable
private fun SecondaryToolButton(
    label: String,
    enabled: Boolean,
    uiFont: FontFamily,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dangerTint: Boolean = false,
) {
    val fgColor = when {
        !enabled -> Color(0xFF64748B)
        dangerTint -> LightPosPalette.alertText
        else -> LightPosPalette.textMain
    }
    val borderColor = when {
        !enabled -> Color(0xFFE2E8F0)
        dangerTint -> LightPosPalette.alertBorder
        else -> Color(0xFFCBD5E1)
    }
    val bgColor = when {
        !enabled -> Color(0xFFF8FAFC)
        dangerTint -> Color(0xFFFEF2F2)
        else -> Color.White
    }

    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = bgColor,
            contentColor = fgColor,
            disabledContainerColor = Color(0xFFF8FAFC),
            disabledContentColor = Color(0xFF64748B),
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        modifier = modifier
            .height(32.dp)
            .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it },
    ) {
        Text(
            text = label,
            fontFamily = uiFont,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DrawerActionButton(
    label: String,
    shortcut: String,
    downIcon: Boolean,
    enabled: Boolean,
    uiFont: FontFamily,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fg = if (enabled) LightPosPalette.textMain else Color(0xFF64748B)
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.White,
            contentColor = fg,
            disabledContainerColor = Color(0xFFE2E8F0),
            disabledContentColor = Color(0xFF64748B),
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        modifier = modifier
            .height(32.dp)
            .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it },
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DrawerArrowStrokeIcon(fg, down = downIcon)
                Text(
                    text = label,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
            ShortcutKeyBadge(
                text = shortcut,
                bg = Color(0xFFF1F5F9),
                fg = LightPosPalette.textMuted,
                border = Color(0xFFE2E8F0),
            )
        }
    }
}

@Composable
private fun ShortcutKeyBadge(
    text: String,
    bg: Color,
    fg: Color,
    border: Color,
) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(5.dp),
        border = BorderStroke(1.dp, border),
    ) {
        Text(
            text = text,
            color = fg,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}
