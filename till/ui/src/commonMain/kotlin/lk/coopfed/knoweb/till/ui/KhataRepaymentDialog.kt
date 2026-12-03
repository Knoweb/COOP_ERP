package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.snapshot.CustomerAccountView

private const val MAX_KHATA_REFERENCE_LENGTH = 120
private val CUSTOMER_ROW_HEIGHT = 64.dp
private val CUSTOMER_ROW_SPACING = 6.dp
private val CUSTOMER_LIST_VERTICAL_PADDING = 8.dp
private val TWO_COLUMN_BREAKPOINT = 820.dp

/**
 * Responsive Khata Repayment (CPR · Cash) modal matching the light Co-op ERP POS design tokens.
 * Uses a two-column desktop workspace (independently scrollable customer list on the left,
 * selected summary + repayment form on the right) and adapts to a single scrollable column on
 * narrower windows while keeping header and footer actions accessible.
 */
@Composable
internal fun KhataRepaymentDialog(
    c: TillController,
    close: () -> Unit,
) {
    val uiFont = rememberPosFontFamily()
    val draftOperationId = remember { c.newKhataRepaymentOperationId() }

    var searchQuery by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var reference by remember { mutableStateOf("") }
    var amountTouched by remember { mutableStateOf(false) }
    var submittedAttempted by remember { mutableStateOf(false) }
    var submittedInFlight by remember { mutableStateOf(false) }

    val searchFocus = remember { FocusRequester() }
    val amountFocus = remember { FocusRequester() }
    val referenceFocus = remember { FocusRequester() }

    val selected = c.selectedCustomer
    val (parsedAmount, amountValidationError) = remember(amount) {
        validateCashDropAmount(amount, "Enter the repayment amount.")
    }
    val validAmount = parsedAmount != null && amountValidationError == null
    val showAmountError = (amountTouched || submittedAttempted) && amountValidationError != null
    val canSubmit = !c.busy && !submittedInFlight && selected != null && validAmount

    LaunchedEffect(Unit) {
        c.searchCustomers("")
        if (selected == null) {
            searchFocus.requestFocus()
        } else {
            amountFocus.requestFocus()
        }
    }

    LaunchedEffect(c.busy) {
        if (!c.busy) {
            submittedInFlight = false
        }
    }

    val attemptSubmit = {
        submittedAttempted = true
        amountTouched = true
        if (canSubmit && selected != null) {
            submittedInFlight = true
            c.recordKhataRepayment(
                accountId = selected.account.accountId,
                amount = amount,
                reference = reference,
                onDone = close,
                operationId = draftOperationId,
            )
        }
    }

    Dialog(
        onDismissRequest = { if (!c.busy) close() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape && !c.busy) {
                        close()
                        true
                    } else {
                        false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val useTwoColumns = maxWidth >= TWO_COLUMN_BREAKPOINT
            val dialogMaxWidth = if (useTwoColumns) minOf(maxWidth, 1020.dp) else minOf(maxWidth, 580.dp)
            val dialogMaxHeight = maxHeight
            // Header (~46dp), footer (~42dp), dividers + outer gaps + padding (~74dp) = ~162dp
            val workspaceBudget = (dialogMaxHeight - 164.dp).coerceAtLeast(280.dp)

            Surface(
                modifier = Modifier
                    .widthIn(max = dialogMaxWidth)
                    .heightIn(max = dialogMaxHeight)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = Color.White,
                shadowElevation = 14.dp,
                border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KhataRepaymentHeader(
                        uiFont = uiFont,
                        enabled = !c.busy,
                        onClose = close,
                    )

                    HorizontalDivider(color = LightPosPalette.divider)

                    if (useTwoColumns) {
                        // Reserve ~94dp inside Left Column for section heading + Find Customer field;
                        // snap viewport height to an integer row count so no row is half-clipped at rest.
                        val listBudget = (workspaceBudget - 94.dp).coerceAtLeast(rowListHeightForCount(3))
                        val visibleRowCapacity = completeRowCapacity(
                            availableHeight = listBudget,
                            minRows = 3,
                            maxRows = 5,
                        )
                        val snappedListHeight = rowListHeightForCount(visibleRowCapacity)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(Modifier.weight(1.06f)) {
                                KhataCustomerSearchSection(
                                    query = searchQuery,
                                    onQueryChange = { next ->
                                        searchQuery = next
                                        c.searchCustomers(next)
                                    },
                                    results = c.customerResults,
                                    selectedAccountId = selected?.account?.accountId,
                                    listViewportHeight = snappedListHeight,
                                    enabled = !c.busy,
                                    focusRequester = searchFocus,
                                    onNextFocus = { amountFocus.requestFocus() },
                                    onSelectCustomer = { view -> c.selectCustomer(view) },
                                    onActivateCustomer = { view ->
                                        c.selectCustomer(view)
                                        amountFocus.requestFocus()
                                    },
                                    uiFont = uiFont,
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1.0f)
                                    .heightIn(max = workspaceBudget)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                KhataRightColumnContent(
                                    c = c,
                                    selected = selected,
                                    amount = amount,
                                    onAmountChange = { next ->
                                        amount = next
                                        amountTouched = true
                                    },
                                    parsedAmount = parsedAmount.takeIf { validAmount },
                                    amountError = if (showAmountError) amountValidationError else null,
                                    reference = reference,
                                    onReferenceChange = { next ->
                                        reference = next.take(MAX_KHATA_REFERENCE_LENGTH)
                                    },
                                    amountFocus = amountFocus,
                                    referenceFocus = referenceFocus,
                                    onSubmit = attemptSubmit,
                                    uiFont = uiFont,
                                )
                            }
                        }
                    } else {
                        val narrowRows = completeRowCapacity(
                            availableHeight = (dialogMaxHeight * 0.34f).coerceAtLeast(rowListHeightForCount(3)),
                            minRows = 3,
                            maxRows = 3,
                        )
                        val narrowListHeight = rowListHeightForCount(narrowRows)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            KhataCustomerSearchSection(
                                query = searchQuery,
                                onQueryChange = { next ->
                                    searchQuery = next
                                    c.searchCustomers(next)
                                },
                                results = c.customerResults,
                                selectedAccountId = selected?.account?.accountId,
                                listViewportHeight = narrowListHeight,
                                enabled = !c.busy,
                                focusRequester = searchFocus,
                                onNextFocus = { amountFocus.requestFocus() },
                                onSelectCustomer = { view -> c.selectCustomer(view) },
                                onActivateCustomer = { view ->
                                    c.selectCustomer(view)
                                    amountFocus.requestFocus()
                                },
                                uiFont = uiFont,
                            )

                            KhataRightColumnContent(
                                c = c,
                                selected = selected,
                                amount = amount,
                                onAmountChange = { next ->
                                    amount = next
                                    amountTouched = true
                                },
                                parsedAmount = parsedAmount.takeIf { validAmount },
                                amountError = if (showAmountError) amountValidationError else null,
                                reference = reference,
                                onReferenceChange = { next ->
                                    reference = next.take(MAX_KHATA_REFERENCE_LENGTH)
                                },
                                amountFocus = amountFocus,
                                referenceFocus = referenceFocus,
                                onSubmit = attemptSubmit,
                                uiFont = uiFont,
                            )
                        }
                    }

                    HorizontalDivider(color = LightPosPalette.divider)

                    KhataRepaymentFooterActions(
                        uiFont = uiFont,
                        busy = c.busy || submittedInFlight,
                        canSubmit = canSubmit,
                        onCancel = close,
                        onConfirm = attemptSubmit,
                    )
                }
            }
        }
    }
}

private fun completeRowCapacity(
    availableHeight: Dp,
    minRows: Int,
    maxRows: Int,
): Int {
    val pitch = CUSTOMER_ROW_HEIGHT + CUSTOMER_ROW_SPACING
    val usable = availableHeight - (CUSTOMER_LIST_VERTICAL_PADDING * 2) + CUSTOMER_ROW_SPACING
    val fit = (usable / pitch).toInt()
    return fit.coerceIn(minRows, maxRows)
}

private fun rowListHeightForCount(rowCount: Int): Dp {
    val rows = rowCount.coerceAtLeast(1)
    return (CUSTOMER_ROW_HEIGHT * rows) +
        (CUSTOMER_ROW_SPACING * (rows - 1)) +
        (CUSTOMER_LIST_VERTICAL_PADDING * 2)
}

@Composable
private fun KhataRightColumnContent(
    c: TillController,
    selected: CustomerAccountView?,
    amount: String,
    onAmountChange: (String) -> Unit,
    parsedAmount: Money?,
    amountError: String?,
    reference: String,
    onReferenceChange: (String) -> Unit,
    amountFocus: FocusRequester,
    referenceFocus: FocusRequester,
    onSubmit: () -> Unit,
    uiFont: FontFamily,
) {
    if (c.messageIsError && !c.message.isNullOrBlank()) {
        KhataErrorBanner(message = c.message!!, uiFont = uiFont)
    }

    KhataSelectedCustomerSummary(
        selected = selected,
        parsedAmount = parsedAmount,
        uiFont = uiFont,
    )

    KhataRepaymentAmountField(
        value = amount,
        onValueChange = onAmountChange,
        parsedAmount = parsedAmount,
        errorMessage = amountError,
        enabled = !c.busy,
        focusRequester = amountFocus,
        onNext = { referenceFocus.requestFocus() },
        uiFont = uiFont,
    )

    KhataReferenceField(
        value = reference,
        onValueChange = onReferenceChange,
        enabled = !c.busy,
        focusRequester = referenceFocus,
        onSubmit = onSubmit,
        uiFont = uiFont,
    )

    KhataPrintNotice(uiFont = uiFont)
}

@Composable
private fun KhataRepaymentHeader(
    uiFont: FontFamily,
    enabled: Boolean,
    onClose: () -> Unit,
) {
    val closeInteraction = remember { MutableInteractionSource() }
    val closeHovered by closeInteraction.collectIsHoveredAsState()

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            color = LightPosPalette.pillBlushBg,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            modifier = Modifier.size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                WalletStrokeIcon(color = LightPosPalette.primary, iconSize = 20.dp)
            }
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Khata Repayment",
                    color = LightPosPalette.textMain,
                    fontFamily = uiFont,
                    fontSize = 18.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.3).sp,
                )
                Surface(
                    color = LightPosPalette.pillIndigoBg,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, LightPosPalette.pillIndigoBorder),
                ) {
                    Text(
                        text = "CPR · Cash",
                        color = LightPosPalette.secondary,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = "Find a customer's credit account and record a cash repayment.",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
            )
        }

        Surface(
            color = if (enabled && closeHovered) LightPosPalette.pillBlushBg else Color(0xFFF8FAFC),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(
                1.dp,
                if (enabled && closeHovered) LightPosPalette.pillBlushBorder else LightPosPalette.headerBorder,
            ),
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .hoverable(closeInteraction)
                .clickable(enabled = enabled, onClickLabel = "Close Khata Repayment dialog", onClick = onClose)
                .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it }
                .semantics {
                    contentDescription = "Close Khata Repayment dialog"
                    role = Role.Button
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                KhataCloseXIcon(
                    color = when {
                        !enabled -> LightPosPalette.disabledText
                        closeHovered -> LightPosPalette.primary
                        else -> LightPosPalette.textMuted
                    },
                )
            }
        }
    }
}

@Composable
private fun KhataErrorBanner(
    message: String,
    uiFont: FontFamily,
) {
    Surface(
        color = LightPosPalette.alertBg,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, LightPosPalette.alertBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(LightPosPalette.alertText))
            Text(
                text = message,
                color = LightPosPalette.alertText,
                fontFamily = uiFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun KhataCustomerSearchSection(
    query: String,
    onQueryChange: (String) -> Unit,
    results: List<CustomerAccountView>,
    selectedAccountId: String?,
    listViewportHeight: Dp,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onNextFocus: () -> Unit,
    onSelectCustomer: (CustomerAccountView) -> Unit,
    onActivateCustomer: (CustomerAccountView) -> Unit,
    uiFont: FontFamily,
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val showScrollbar by remember(results.size) {
        derivedStateOf {
            results.isNotEmpty() && (listState.canScrollForward || listState.canScrollBackward)
        }
    }

    fun stepSelection(delta: Int) {
        if (results.isEmpty()) return
        val currentIdx = results.indexOfFirst { it.account.accountId == selectedAccountId }
        val nextIdx = when {
            currentIdx < 0 && delta > 0 -> 0
            currentIdx < 0 && delta < 0 -> results.lastIndex
            else -> (currentIdx + delta).coerceIn(0, results.lastIndex)
        }
        onSelectCustomer(results[nextIdx])
        coroutineScope.launch { listState.animateScrollToItem(nextIdx) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Customer account",
                color = LightPosPalette.labelText,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
            )
            Surface(
                color = LightPosPalette.pillIndigoBg,
                shape = RoundedCornerShape(99.dp),
                border = BorderStroke(1.dp, LightPosPalette.pillIndigoBorder),
            ) {
                Text(
                    text = when (results.size) {
                        0 -> "No accounts found"
                        1 -> "1 account found"
                        else -> "${results.size} accounts found"
                    },
                    color = LightPosPalette.secondary,
                    fontFamily = uiFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            label = {
                Text(
                    text = "Find Customer",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                )
            },
            placeholder = {
                Text(
                    text = "Search by customer name, account no., or phone",
                    color = LightPosPalette.placeholderText,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                )
            },
            leadingIcon = {
                Box(Modifier.padding(start = 6.dp), contentAlignment = Alignment.Center) {
                    SearchStrokeIcon(color = LightPosPalette.textMuted)
                }
            },
            trailingIcon = {
                if (query.isNotEmpty() && enabled) {
                    Text(
                        text = "Clear",
                        color = LightPosPalette.primary,
                        fontFamily = uiFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { onQueryChange("") }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            },
            singleLine = true,
            enabled = enabled,
            textStyle = TextStyle(
                fontFamily = uiFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = LightPosPalette.textMain,
            ),
            shape = RoundedCornerShape(11.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = LightPosPalette.primary,
                unfocusedBorderColor = Color(0xFFCBD5E1),
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color(0xFFFCFDFE),
                disabledContainerColor = Color(0xFFF8FAFC),
                cursorColor = LightPosPalette.primary,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(
                onNext = {
                    if (selectedAccountId == null && results.isNotEmpty()) {
                        onActivateCustomer(results.first())
                    } else {
                        onNextFocus()
                    }
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown || !enabled) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionDown -> {
                            stepSelection(+1)
                            true
                        }
                        Key.DirectionUp -> {
                            stepSelection(-1)
                            true
                        }
                        Key.Enter, Key.NumPadEnter -> {
                            if (selectedAccountId == null && results.isNotEmpty()) {
                                onActivateCustomer(results.first())
                            } else {
                                onNextFocus()
                            }
                            true
                        }
                        else -> false
                    }
                },
        )

        Surface(
            color = Color(0xFFF8FAFC),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, LightPosPalette.headerBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (results.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(listViewportHeight)
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = if (query.isBlank()) {
                                "No customer credit accounts available offline."
                            } else {
                                "No matching customer accounts for \"${query.trim()}\"."
                            },
                            color = LightPosPalette.textMain,
                            fontFamily = uiFont,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Try searching by customer name, account number, or phone number.",
                            color = LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 11.5.sp,
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(listViewportHeight),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("khataCustomerResultsList"),
                        contentPadding = PaddingValues(
                            start = 8.dp,
                            top = CUSTOMER_LIST_VERTICAL_PADDING,
                            end = if (showScrollbar) 4.dp else 8.dp,
                            bottom = CUSTOMER_LIST_VERTICAL_PADDING,
                        ),
                        verticalArrangement = Arrangement.spacedBy(CUSTOMER_ROW_SPACING),
                    ) {
                        items(results, key = { it.account.accountId }) { view ->
                            KhataCustomerResultRow(
                                view = view,
                                isSelected = selectedAccountId == view.account.accountId,
                                enabled = enabled,
                                onSelect = { onActivateCustomer(view) },
                                uiFont = uiFont,
                            )
                        }
                    }

                    if (showScrollbar) {
                        KhataResultsScrollbar(
                            listState = listState,
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(top = 6.dp, bottom = 6.dp, end = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KhataResultsScrollbar(
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    val layoutInfo by remember { derivedStateOf { listState.layoutInfo } }
    val totalCount = layoutInfo.totalItemsCount
    val visibleItems = layoutInfo.visibleItemsInfo
    if (totalCount <= 0 || visibleItems.isEmpty()) return

    val firstItem = visibleItems.first()
    val avgItemPx = visibleItems.sumOf { it.size }.toFloat() / visibleItems.size.coerceAtLeast(1)
    val viewportPx = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(1)
    val spacingPx = with(density) { CUSTOMER_ROW_SPACING.toPx() }
    val stepPx = (avgItemPx + spacingPx).coerceAtLeast(1f)
    val totalContentPx = ((stepPx * totalCount) - spacingPx + (layoutInfo.beforeContentPadding + layoutInfo.afterContentPadding))
        .coerceAtLeast(viewportPx.toFloat())
    val maxScrollPx = (totalContentPx - viewportPx).coerceAtLeast(1f)
    val currentScrollPx = (firstItem.index * stepPx) - firstItem.offset + layoutInfo.beforeContentPadding
    val fractionScrolled = (currentScrollPx / maxScrollPx).coerceIn(0f, 1f)
    val thumbFraction = (viewportPx / totalContentPx).coerceIn(0.14f, 0.92f)

    BoxWithConstraints(
        modifier = modifier
            .width(10.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(Color(0xFFE2E8F0).copy(alpha = 0.65f))
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .testTag("khataCustomerScrollbar")
            .pointerInput(totalCount, stepPx, viewportPx) {
                detectTapGestures { offset ->
                    val trackHeight = size.height.toFloat().coerceAtLeast(1f)
                    val targetFraction = (offset.y / trackHeight).coerceIn(0f, 1f)
                    val targetScroll = targetFraction * maxScrollPx
                    val targetIndex = (targetScroll / stepPx).toInt().coerceIn(0, (totalCount - 1).coerceAtLeast(0))
                    val targetOffset = (targetScroll - (targetIndex * stepPx)).roundToInt().coerceAtLeast(0)
                    coroutineScope.launch { listState.scrollToItem(targetIndex, targetOffset) }
                }
            }
            .pointerInput(totalCount, stepPx, viewportPx) {
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    val trackHeight = size.height.toFloat().coerceAtLeast(1f)
                    val thumbHeightPx = (trackHeight * thumbFraction).coerceAtLeast(24f)
                    val movableTrackPx = (trackHeight - thumbHeightPx).coerceAtLeast(1f)
                    val deltaScrollPx = (dragAmount / movableTrackPx) * maxScrollPx
                    val latestFirst = listState.layoutInfo.visibleItemsInfo.firstOrNull() ?: return@detectVerticalDragGestures
                    val latestScrollPx = (latestFirst.index * stepPx) - latestFirst.offset + listState.layoutInfo.beforeContentPadding
                    val nextScrollPx = (latestScrollPx + deltaScrollPx).coerceIn(0f, maxScrollPx)
                    val targetIndex = (nextScrollPx / stepPx).toInt().coerceIn(0, (totalCount - 1).coerceAtLeast(0))
                    val targetOffset = (nextScrollPx - (targetIndex * stepPx)).roundToInt().coerceAtLeast(0)
                    coroutineScope.launch { listState.scrollToItem(targetIndex, targetOffset) }
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        val trackHeightPx = with(density) { maxHeight.toPx() }
        val thumbHeightPx = (trackHeightPx * thumbFraction).coerceAtLeast(with(density) { 28.dp.toPx() })
        val movableTrackPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
        val thumbOffsetPx = (movableTrackPx * fractionScrolled).roundToInt()
        val thumbHeightDp = with(density) { thumbHeightPx.toDp() }

        Box(
            modifier = Modifier
                .offset { IntOffset(0, thumbOffsetPx) }
                .padding(horizontal = 2.dp)
                .fillMaxWidth()
                .height(thumbHeightDp)
                .clip(RoundedCornerShape(99.dp))
                .background(
                    if (hovered) {
                        LightPosPalette.primary.copy(alpha = 0.78f)
                    } else {
                        LightPosPalette.primary.copy(alpha = 0.45f)
                    },
                ),
        )
    }
}

@Composable
private fun KhataCustomerResultRow(
    view: CustomerAccountView,
    isSelected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    uiFont: FontFamily,
) {
    val account = view.account
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val statusBadge = khataStatusStyle(account.status)

    Surface(
        color = when {
            isSelected -> LightPosPalette.pillBlushBg
            hovered && enabled -> Color(0xFFFCFDFE)
            else -> Color.White
        },
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = when {
                isSelected -> LightPosPalette.primary
                hovered && enabled -> LightPosPalette.pillBlushBorder
                else -> LightPosPalette.headerBorder
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(CUSTOMER_ROW_HEIGHT)
            .clip(RoundedCornerShape(10.dp))
            .hoverable(interaction)
            .clickable(enabled = enabled, onClick = onSelect)
            .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = account.name.en,
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        color = if (isSelected) Color.White else Color(0xFFF1F5F9),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, LightPosPalette.headerBorder),
                    ) {
                        Text(
                            text = account.accountNo,
                            color = LightPosPalette.labelText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }

                if (isSelected) {
                    Surface(
                        color = LightPosPalette.primary,
                        shape = RoundedCornerShape(5.dp),
                    ) {
                        Text(
                            text = "Selected",
                            color = Color.White,
                            fontFamily = uiFont,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }

                KhataStatusBadge(style = statusBadge, uiFont = uiFont)
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Limit LKR ${account.creditLimit.display()} · Avail LKR ${view.availableCredit.display()}",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                )
                Text(
                    text = "Balance LKR ${view.provisionalBalance.display()}",
                    color = if (view.provisionalBalance > Money.ZERO) LightPosPalette.primary else LightPosPalette.textMain,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun KhataSelectedCustomerSummary(
    selected: CustomerAccountView?,
    parsedAmount: Money?,
    uiFont: FontFamily,
) {
    if (selected == null) {
        Surface(
            color = Color(0xFFF8FAFC),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, LightPosPalette.headerBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, LightPosPalette.headerBorder),
                    modifier = Modifier.size(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        UserStrokeIcon(color = LightPosPalette.textMuted)
                    }
                }
                Text(
                    text = "Select a customer account to review their balance and record a cash repayment.",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                )
            }
        }
        return
    }

    val account = selected.account
    val statusBadge = khataStatusStyle(account.status)
    val projectedBalance = parsedAmount?.let { selected.provisionalBalance - it }

    Surface(
        color = Color(0xFFFDFBFE),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    color = LightPosPalette.pillBlushBg,
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        UserStrokeIcon(color = LightPosPalette.primary)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = account.name.en,
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Account ${account.accountNo}",
                        color = LightPosPalette.textMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                    )
                }
                KhataStatusBadge(style = statusBadge, uiFont = uiFont)
            }

            HorizontalDivider(color = LightPosPalette.divider)

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KhataMetricTile(
                    label = "Current balance (provisional)",
                    value = "LKR ${selected.provisionalBalance.display()}",
                    valueColor = LightPosPalette.textMain,
                    uiFont = uiFont,
                    modifier = Modifier.weight(1.15f),
                )
                KhataMetricTile(
                    label = "Credit limit",
                    value = "LKR ${account.creditLimit.display()}",
                    valueColor = LightPosPalette.labelText,
                    uiFont = uiFont,
                    modifier = Modifier.weight(0.95f),
                )
                KhataMetricTile(
                    label = "Available credit",
                    value = "LKR ${selected.availableCredit.display()}",
                    valueColor = if (selected.availableCredit < Money.ZERO) {
                        LightPosPalette.alertText
                    } else {
                        LightPosPalette.issuedText
                    },
                    uiFont = uiFont,
                    modifier = Modifier.weight(0.95f),
                )
            }

            if (account.status == "SUSPENDED") {
                Surface(
                    color = LightPosPalette.disputedBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, LightPosPalette.disputedBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Account suspended for new credit purchases — cash khata repayments are still permitted.",
                        color = LightPosPalette.disputedText,
                        fontFamily = uiFont,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            } else if (account.status != "OPEN") {
                Surface(
                    color = LightPosPalette.alertBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, LightPosPalette.alertBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Account is ${account.status} and cannot accept cash repayments at the till.",
                        color = LightPosPalette.alertText,
                        fontFamily = uiFont,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            if (projectedBalance != null) {
                Surface(
                    color = LightPosPalette.pillBlushBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "New balance after payment (provisional)",
                            color = LightPosPalette.labelText,
                            fontFamily = uiFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "LKR ${projectedBalance.display()}",
                            color = LightPosPalette.primary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KhataMetricTile(
    label: String,
    value: String,
    valueColor: Color,
    uiFont: FontFamily,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            color = LightPosPalette.textMuted,
            fontFamily = uiFont,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            color = valueColor,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun KhataStatusBadge(
    style: LightPillStyle,
    uiFont: FontFamily,
) {
    Surface(
        color = style.bg,
        shape = RoundedCornerShape(99.dp),
        border = BorderStroke(1.dp, style.border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(style.dot))
            Text(
                text = style.label,
                color = style.fg,
                fontFamily = uiFont,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

private fun khataStatusStyle(status: String): LightPillStyle = when (status.uppercase()) {
    "OPEN" -> LightPillStyle(
        label = "OPEN",
        fg = LightPosPalette.issuedText,
        bg = LightPosPalette.issuedBg,
        border = LightPosPalette.issuedBorder,
        dot = LightPosPalette.issuedText,
    )
    "SUSPENDED" -> LightPillStyle(
        label = "SUSPENDED",
        fg = LightPosPalette.disputedText,
        bg = LightPosPalette.disputedBg,
        border = LightPosPalette.disputedBorder,
        dot = LightPosPalette.disputedText,
    )
    else -> LightPillStyle(
        label = status.uppercase(),
        fg = LightPosPalette.alertText,
        bg = LightPosPalette.alertBg,
        border = LightPosPalette.alertBorder,
        dot = LightPosPalette.alertText,
    )
}

@Composable
private fun KhataRepaymentAmountField(
    value: String,
    onValueChange: (String) -> Unit,
    parsedAmount: Money?,
    errorMessage: String?,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onNext: () -> Unit,
    uiFont: FontFamily,
) {
    val isError = errorMessage != null
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Cash repayment amount",
                color = LightPosPalette.labelText,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
            )
            if (parsedAmount != null && !isError) {
                Text(
                    text = "Rs ${parsedAmount.display()}",
                    color = LightPosPalette.primary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = {
                Text(
                    text = "Amount (LKR)",
                    color = if (isError) LightPosPalette.alertText else LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                )
            },
            placeholder = {
                Text(
                    text = "0.00",
                    color = LightPosPalette.placeholderText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 15.5.sp,
                )
            },
            leadingIcon = {
                Surface(
                    color = LightPosPalette.pillBlushBg,
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                    modifier = Modifier.padding(start = 10.dp, end = 4.dp),
                ) {
                    Text(
                        text = "LKR",
                        color = LightPosPalette.primary,
                        fontFamily = uiFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            },
            trailingIcon = {
                if (value.isNotEmpty() && enabled) {
                    Text(
                        text = "Clear",
                        color = LightPosPalette.primary,
                        fontFamily = uiFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { onValueChange("") }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            },
            singleLine = true,
            enabled = enabled,
            isError = isError,
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = LightPosPalette.textMain,
            ),
            shape = RoundedCornerShape(11.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = LightPosPalette.primary,
                unfocusedBorderColor = Color(0xFFCBD5E1),
                errorBorderColor = LightPosPalette.alertText,
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color(0xFFFCFDFE),
                disabledContainerColor = Color(0xFFF8FAFC),
                cursorColor = LightPosPalette.primary,
            ),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next,
            ),
            keyboardActions = KeyboardActions(onNext = { onNext() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                        onNext()
                        true
                    } else {
                        false
                    }
                },
        )

        if (isError) {
            Text(
                text = errorMessage!!,
                color = LightPosPalette.alertText,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun KhataReferenceField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onSubmit: () -> Unit,
    uiFont: FontFamily,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "Reference (optional)",
            color = LightPosPalette.labelText,
            fontFamily = uiFont,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
        )

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = {
                Text(
                    text = "Note / Slip Reference",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                )
            },
            placeholder = {
                Text(
                    text = "Example: Receipt slip #204 or counter book ref",
                    color = LightPosPalette.placeholderText,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                )
            },
            singleLine = true,
            enabled = enabled,
            textStyle = TextStyle(
                fontFamily = uiFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = LightPosPalette.textMain,
            ),
            shape = RoundedCornerShape(11.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = LightPosPalette.primary,
                unfocusedBorderColor = Color(0xFFCBD5E1),
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color(0xFFFCFDFE),
                disabledContainerColor = Color(0xFFF8FAFC),
                cursorColor = LightPosPalette.primary,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                        onSubmit()
                        true
                    } else {
                        false
                    }
                },
        )

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Optional — no phone, NIC, or personal info.",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.sp,
            )
            Text(
                text = "${value.length}/$MAX_KHATA_REFERENCE_LENGTH",
                color = LightPosPalette.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
            )
        }
    }
}

@Composable
private fun KhataPrintNotice(uiFont: FontFamily) {
    Surface(
        color = Color(0xFFF8FAFC),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, LightPosPalette.headerBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrinterStrokeIcon(color = LightPosPalette.secondary, iconSize = 14.dp)
            Text(
                text = "A customer repayment receipt (CPR) will be printed and the cash drawer opened.",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun KhataRepaymentFooterActions(
    uiFont: FontFamily,
    busy: Boolean,
    canSubmit: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val ctaGradient = Brush.linearGradient(
        colors = listOf(LightPosPalette.primary, LightPosPalette.primaryMid, LightPosPalette.secondary),
    )

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedButton(
            onClick = onCancel,
            enabled = !busy,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color.White,
                contentColor = LightPosPalette.textMain,
                disabledContainerColor = Color(0xFFF8FAFC),
                disabledContentColor = LightPosPalette.disabledText,
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
            modifier = Modifier
                .weight(1f)
                .height(42.dp)
                .let { if (!busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
        ) {
            Text(
                text = "Cancel",
                fontFamily = uiFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Button(
            onClick = onConfirm,
            enabled = canSubmit,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                contentColor = Color.White,
                disabledContentColor = LightPosPalette.disabledText,
            ),
            border = if (canSubmit) null else BorderStroke(1.dp, LightPosPalette.disabledBorder),
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier
                .weight(1.45f)
                .height(42.dp)
                .let { if (canSubmit) it.pointerHoverIcon(PointerIcon.Hand) else it },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (canSubmit) {
                            Modifier.background(ctaGradient, RoundedCornerShape(10.dp))
                        } else {
                            Modifier.background(LightPosPalette.disabledBg, RoundedCornerShape(10.dp))
                        },
                    )
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            color = LightPosPalette.disabledText,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Spacer(Modifier)
                    }
                    Text(
                        text = if (busy) "Recording…" else "Record Payment & Print",
                        color = if (canSubmit) Color.White else LightPosPalette.disabledText,
                        fontFamily = uiFont,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun KhataCloseXIcon(color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val w = size.width
        val h = size.height
        val s = w * 0.12f
        drawLine(color, Offset(w * 0.22f, h * 0.22f), Offset(w * 0.78f, h * 0.78f), strokeWidth = s, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.78f, h * 0.22f), Offset(w * 0.22f, h * 0.78f), strokeWidth = s, cap = StrokeCap.Round)
    }
}
