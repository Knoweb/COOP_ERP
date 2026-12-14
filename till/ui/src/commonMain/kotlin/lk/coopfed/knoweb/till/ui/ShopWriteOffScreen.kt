package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.money.Qty
import lk.coopfed.knoweb.till.core.shop.WriteOffLineInput
import lk.coopfed.knoweb.till.core.shop.WriteOffOperationInput
import lk.coopfed.knoweb.till.core.snapshot.Item

/**
 * Write-off Request (WOF) screen (Doc 25A §8, doc 26 §3.7) styled to match the Co-op ERP
 * Stock Count (CNT) workspace, preserving loss categories, mandatory reason, positive quantity
 * validation, Secondary Till restrictions, and offline submission.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShopWriteOffScreen(c: TillController) {
    val uiFont = rememberPosFontFamily()
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val categories = remember { listOf("DAMAGED", "EXPIRED", "SPOILED", "WASTE") }
    var category by remember { mutableStateOf("DAMAGED") }
    var reason by remember { mutableStateOf("") }
    var reasonTouched by remember { mutableStateOf(false) }

    var searchCode by remember { mutableStateOf("") }
    var inputQty by remember { mutableStateOf("1") }
    var selectedItem by remember { mutableStateOf<Item?>(null) }
    var addAttempted by remember { mutableStateOf(false) }
    var qtyTouched by remember { mutableStateOf(false) }
    val lines = remember { mutableStateListOf<WriteOffLineInput>() }

    val reasonFocus = remember { FocusRequester() }
    val skuFocus = remember { FocusRequester() }
    val qtyFocus = remember { FocusRequester() }

    val trimmedCode = searchCode.trim()
    val resolvedItem = selectedItem ?: if (trimmedCode.isNotEmpty()) {
        c.catalogue.bySkuCode(trimmedCode) ?: c.catalogue.byBarcode(trimmedCode)
    } else {
        null
    }
    val parsedQty = remember(inputQty) { runCatching { Qty.parse(inputQty.trim()) }.getOrNull() }
    val validQty = parsedQty != null && parsedQty.milli > 0

    val reasonError = if (reasonTouched && reason.isBlank()) "Reason is mandatory for write-off requests." else null
    val lookupError = when {
        trimmedCode.isEmpty() && addAttempted -> "Enter a SKU code or scan a barcode."
        trimmedCode.isNotEmpty() && resolvedItem == null && addAttempted ->
            "No catalogue item found for \"$trimmedCode\"."
        else -> null
    }
    val qtyError = when {
        (qtyTouched || addAttempted) && inputQty.trim().isEmpty() -> "Enter a write-off quantity."
        (qtyTouched || addAttempted) && !validQty -> "Quantity must be greater than zero (e.g. 1 or 2.5)."
        else -> null
    }

    val itemsById = remember(c.catalogue.items) { c.catalogue.items.associateBy { it.skuId } }

    LaunchedEffect(Unit) {
        reasonFocus.requestFocus()
    }

    val addItemToWriteOff = {
        addAttempted = true
        qtyTouched = true
        val item = resolvedItem
        val parsed = parsedQty
        if (item != null && parsed != null && parsed.milli > 0) {
            lines.add(
                WriteOffLineInput(
                    skuId = item.skuId,
                    uomCode = item.baseUom,
                    qty = parsed,
                    unitCost = item.price ?: Money.ZERO,
                    lossCategory = category,
                ),
            )
            val newIndex = lines.lastIndex
            searchCode = ""
            selectedItem = null
            inputQty = "1"
            addAttempted = false
            qtyTouched = false
            coroutineScope.launch { listState.animateScrollToItem(newIndex) }
            skuFocus.requestFocus()
        }
    }

    val submitWriteOff = {
        reasonTouched = true
        if (!c.busy && lines.isNotEmpty() && reason.isNotBlank() && c.isPrimaryTill) {
            val input = WriteOffOperationInput(
                category = category,
                reason = reason.trim(),
                lines = lines.toList(),
            )
            c.submitWriteOff(input) {
                c.backToShopMgmtHome()
            }
        }
    }

    ShopScreenWorkspaceShell { maxWidth ->
        val wideDesktop = maxWidth >= 900.dp

        ShopFeedbackStatusBanner(c = c, uiFont = uiFont)

        ShopScreenHeaderCard(
            title = "Write-off Request",
            docCode = "WOF",
            subtitle = "Record damaged, spoiled, or expired stock.",
            icon = { color -> ShopWriteOffIcon(color) },
            c = c,
            uiFont = uiFont,
            onBack = { c.backToShopMgmtHome() },
        )

        if (!c.isPrimaryTill) {
            ShopSecondaryTillWarningBanner(
                warningText = "Warning: This is a secondary till. Write-offs cannot be issued on this device.",
                detailText = "Lane ${c.primaryTillPosition ?: 2} is not the Primary Till. Write-off requests (WOF) can only be issued and submitted from the Primary Till.",
                uiFont = uiFont,
            )
        }

        if (wideDesktop) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("writeoffWorkspaceWide"),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(Modifier.weight(0.46f)) {
                    WriteOffEntryCard(
                        categories = categories,
                        selectedCategory = category,
                        onSelectCategory = { category = it },
                        reason = reason,
                        onReasonChange = {
                            reason = it
                            reasonTouched = true
                        },
                        reasonError = reasonError,
                        searchCode = searchCode,
                        onSearchCodeChange = { next ->
                            searchCode = next
                            selectedItem = c.catalogue.bySkuCode(next.trim()) ?: c.catalogue.byBarcode(next.trim())
                            if (next.isEmpty()) addAttempted = false
                        },
                        selectedItem = resolvedItem,
                        inputQty = inputQty,
                        onQtyChange = {
                            inputQty = it
                            qtyTouched = true
                        },
                        lookupError = lookupError,
                        qtyError = qtyError,
                        enabled = !c.busy,
                        canClickAdd = !c.busy && searchCode.isNotBlank() && inputQty.isNotBlank(),
                        reasonFocus = reasonFocus,
                        skuFocus = skuFocus,
                        qtyFocus = qtyFocus,
                        onReasonNext = { skuFocus.requestFocus() },
                        onSkuEnter = {
                            if (resolvedItem != null) qtyFocus.requestFocus() else addAttempted = true
                        },
                        onAddItem = addItemToWriteOff,
                        uiFont = uiFont,
                    )
                }

                Box(Modifier.weight(0.54f)) {
                    WriteOffItemsCard(
                        lines = lines,
                        itemsById = itemsById,
                        fallbackCategory = category,
                        listState = listState,
                        listMaxHeight = if (c.isPrimaryTill) 245.dp else 210.dp,
                        enabled = !c.busy,
                        onRemove = { idx -> lines.removeAt(idx) },
                        uiFont = uiFont,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("writeoffWorkspaceStacked"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                WriteOffEntryCard(
                    categories = categories,
                    selectedCategory = category,
                    onSelectCategory = { category = it },
                    reason = reason,
                    onReasonChange = {
                        reason = it
                        reasonTouched = true
                    },
                    reasonError = reasonError,
                    searchCode = searchCode,
                    onSearchCodeChange = { next ->
                        searchCode = next
                        selectedItem = c.catalogue.bySkuCode(next.trim()) ?: c.catalogue.byBarcode(next.trim())
                        if (next.isEmpty()) addAttempted = false
                    },
                    selectedItem = resolvedItem,
                    inputQty = inputQty,
                    onQtyChange = {
                        inputQty = it
                        qtyTouched = true
                    },
                    lookupError = lookupError,
                    qtyError = qtyError,
                    enabled = !c.busy,
                    canClickAdd = !c.busy && searchCode.isNotBlank() && inputQty.isNotBlank(),
                    reasonFocus = reasonFocus,
                    skuFocus = skuFocus,
                    qtyFocus = qtyFocus,
                    onReasonNext = { skuFocus.requestFocus() },
                    onSkuEnter = {
                        if (resolvedItem != null) qtyFocus.requestFocus() else addAttempted = true
                    },
                    onAddItem = addItemToWriteOff,
                    uiFont = uiFont,
                )

                WriteOffItemsCard(
                    lines = lines,
                    itemsById = itemsById,
                    fallbackCategory = category,
                    listState = listState,
                    listMaxHeight = 250.dp,
                    enabled = !c.busy,
                    onRemove = { idx -> lines.removeAt(idx) },
                    uiFont = uiFont,
                )
            }
        }

        WriteOffSummaryCard(
            c = c,
            itemCount = lines.size,
            category = category,
            reasonMissing = reason.isBlank(),
            canSubmit = !c.busy && lines.isNotEmpty() && reason.isNotBlank() && c.isPrimaryTill,
            onSubmit = submitWriteOff,
            uiFont = uiFont,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WriteOffEntryCard(
    categories: List<String>,
    selectedCategory: String,
    onSelectCategory: (String) -> Unit,
    reason: String,
    onReasonChange: (String) -> Unit,
    reasonError: String?,
    searchCode: String,
    onSearchCodeChange: (String) -> Unit,
    selectedItem: Item?,
    inputQty: String,
    onQtyChange: (String) -> Unit,
    lookupError: String?,
    qtyError: String?,
    enabled: Boolean,
    canClickAdd: Boolean,
    reasonFocus: FocusRequester,
    skuFocus: FocusRequester,
    qtyFocus: FocusRequester,
    onReasonNext: () -> Unit,
    onSkuEnter: () -> Unit,
    onAddItem: () -> Unit,
    uiFont: FontFamily,
) {
    ShopSectionCard(
        title = "Write-off Details & Item Entry",
        uiFont = uiFont,
        cardPadding = 12.dp,
        contentSpacing = 7.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = "Loss Category",
                color = LightPosPalette.labelText,
                fontFamily = uiFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                categories.forEach { cat ->
                    val active = selectedCategory == cat
                    Surface(
                        color = if (active) LightPosPalette.pillBlushBg else Color(0xFFF8FAFC),
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(
                            width = if (active) 1.5.dp else 1.dp,
                            color = if (active) LightPosPalette.primary else LightPosPalette.headerBorder,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .clickable(enabled = enabled) { onSelectCategory(cat) }
                            .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it }
                            .semantics { role = Role.RadioButton }
                            .testTag("writeoff_cat_$cat"),
                    ) {
                        Text(
                            text = cat,
                            color = if (active) LightPosPalette.primary else LightPosPalette.textMain,
                            fontFamily = uiFont,
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Write-off reason",
                    color = LightPosPalette.labelText,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                Surface(
                    color = LightPosPalette.pillBlushBg,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                ) {
                    Text(
                        text = "Mandatory",
                        color = LightPosPalette.primary,
                        fontFamily = uiFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                    )
                }
            }

            OutlinedTextField(
                value = reason,
                onValueChange = onReasonChange,
                label = {
                    Text(
                        text = "Reason (Mandatory)",
                        color = if (reasonError != null) LightPosPalette.alertText else LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 12.5.sp,
                    )
                },
                placeholder = {
                    Text(
                        text = "Example: Moisture damage during delivery storage",
                        color = LightPosPalette.placeholderText,
                        fontFamily = uiFont,
                        fontSize = 12.sp,
                    )
                },
                singleLine = true,
                enabled = enabled,
                isError = reasonError != null,
                textStyle = TextStyle(
                    fontFamily = uiFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = LightPosPalette.textMain,
                ),
                shape = RoundedCornerShape(11.dp),
                colors = shopInputFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { onReasonNext() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(reasonFocus)
                    .testTag("writeoff_reason"),
            )

            if (reasonError != null) {
                Text(
                    text = reasonError,
                    color = LightPosPalette.alertText,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        HorizontalDivider(color = LightPosPalette.divider)

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                OutlinedTextField(
                    value = searchCode,
                    onValueChange = onSearchCodeChange,
                    label = {
                        Text(
                            text = "SKU / Barcode",
                            color = if (lookupError != null) LightPosPalette.alertText else LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 12.sp,
                        )
                    },
                    placeholder = {
                        Text(
                            text = "Scan or type SKU",
                            color = LightPosPalette.placeholderText,
                            fontFamily = uiFont,
                            fontSize = 12.sp,
                        )
                    },
                    leadingIcon = {
                        Box(Modifier.padding(start = 4.dp), contentAlignment = Alignment.Center) {
                            SearchStrokeIcon(color = LightPosPalette.textMuted)
                        }
                    },
                    singleLine = true,
                    enabled = enabled,
                    isError = lookupError != null,
                    textStyle = TextStyle(
                        fontFamily = uiFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = LightPosPalette.textMain,
                    ),
                    shape = RoundedCornerShape(11.dp),
                    colors = shopInputFieldColors(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { onSkuEnter() }),
                    modifier = Modifier
                        .weight(1.65f)
                        .focusRequester(skuFocus)
                        .testTag("writeoff_sku")
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                                onSkuEnter()
                                true
                            } else {
                                false
                            }
                        },
                )

                OutlinedTextField(
                    value = inputQty,
                    onValueChange = onQtyChange,
                    label = {
                        Text(
                            text = "Quantity",
                            color = if (qtyError != null) LightPosPalette.alertText else LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 12.sp,
                        )
                    },
                    trailingIcon = {
                        Text(
                            text = selectedItem?.baseUom ?: "QTY",
                            color = LightPosPalette.secondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    },
                    singleLine = true,
                    enabled = enabled,
                    isError = qtyError != null,
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = LightPosPalette.textMain,
                    ),
                    shape = RoundedCornerShape(11.dp),
                    colors = shopInputFieldColors(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onAddItem() }),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(qtyFocus)
                        .testTag("writeoff_qty")
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                                onAddItem()
                                true
                            } else {
                                false
                            }
                        },
                )
            }

            if (lookupError != null) {
                Text(
                    text = lookupError,
                    color = LightPosPalette.alertText,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (qtyError != null) {
                Text(
                    text = qtyError,
                    color = LightPosPalette.alertText,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (selectedItem != null) {
            Surface(
                color = LightPosPalette.issuedBg,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, LightPosPalette.issuedBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CheckStrokeIcon(color = LightPosPalette.issuedText)
                    Text(
                        text = "Selected: ${selectedItem.skuCode} · ${selectedItem.name.en} (${selectedItem.baseUom})",
                        color = LightPosPalette.issuedText,
                        fontFamily = uiFont,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        ShopPrimaryActionButton(
            text = "Add Item",
            loadingText = "Adding…",
            busy = false,
            enabled = canClickAdd,
            onClick = onAddItem,
            uiFont = uiFont,
            modifier = Modifier.fillMaxWidth().testTag("writeoff_add_button"),
        )
    }
}

@Composable
private fun WriteOffItemsCard(
    lines: List<WriteOffLineInput>,
    itemsById: Map<String, Item>,
    fallbackCategory: String,
    listState: androidx.compose.foundation.lazy.LazyListState,
    listMaxHeight: Dp,
    enabled: Boolean,
    onRemove: (Int) -> Unit,
    uiFont: FontFamily,
) {
    ShopSectionCard(
        title = "Write-off Items",
        uiFont = uiFont,
        cardPadding = 12.dp,
        contentSpacing = 7.dp,
        trailingHeader = {
            Surface(
                color = if (lines.isNotEmpty()) LightPosPalette.pillBlushBg else Color(0xFFF1F5F9),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    1.dp,
                    if (lines.isNotEmpty()) LightPosPalette.pillBlushBorder else LightPosPalette.headerBorder,
                ),
            ) {
                Text(
                    text = "${lines.size} ${if (lines.size == 1) "item" else "items"}",
                    color = if (lines.isNotEmpty()) LightPosPalette.primary else LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        },
    ) {
        if (lines.isEmpty()) {
            ShopEmptyStatePanel(
                icon = { color -> ShopWriteOffIcon(color) },
                title = "No items added yet",
                subtitle = "Add items to prepare a write-off request.",
                uiFont = uiFont,
                minHeight = 200.dp,
            )
        } else {
            Surface(
                color = Color(0xFFF8FAFC),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, LightPosPalette.headerBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFF1F5F9))
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "#",
                            color = LightPosPalette.textMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(28.dp),
                        )
                        Text(
                            text = "Item / SKU",
                            color = LightPosPalette.labelText,
                            fontFamily = uiFont,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "Quantity",
                            color = LightPosPalette.labelText,
                            fontFamily = uiFont,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(92.dp),
                        )
                        Spacer(Modifier.width(84.dp))
                    }

                    HorizontalDivider(color = LightPosPalette.headerBorder)

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = listMaxHeight)
                            .testTag("writeoffItemsList"),
                        contentPadding = PaddingValues(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(lines) { index, line ->
                            val item = itemsById[line.skuId]
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, LightPosPalette.headerBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        color = LightPosPalette.pillIndigoBg,
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, LightPosPalette.pillIndigoBorder),
                                        modifier = Modifier.width(28.dp),
                                    ) {
                                        Box(Modifier.padding(vertical = 3.dp), contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "${index + 1}",
                                                color = LightPosPalette.secondary,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }

                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = item?.name?.en ?: "SKU ${line.skuId.takeLast(8)}",
                                            color = LightPosPalette.textMain,
                                            fontFamily = uiFont,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${item?.skuCode ?: line.skuId.takeLast(8)} · ${line.lossCategory ?: fallbackCategory}",
                                            color = LightPosPalette.textMuted,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Surface(
                                        color = LightPosPalette.pillBlushBg,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                                        modifier = Modifier.widthIn(min = 92.dp),
                                    ) {
                                        Text(
                                            text = "${line.qty.display()} ${line.uomCode}",
                                            color = LightPosPalette.primary,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }

                                    ShopRemoveRowButton(
                                        enabled = enabled,
                                        onClick = { onRemove(index) },
                                        uiFont = uiFont,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WriteOffSummaryCard(
    c: TillController,
    itemCount: Int,
    category: String,
    reasonMissing: Boolean,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
    uiFont: FontFamily,
) {
    val hint = when {
        !c.isPrimaryTill -> "Submission unavailable: Secondary tills cannot issue WOF location-series documents."
        itemCount == 0 -> "Add at least one item to submit the write-off request."
        reasonMissing -> "Enter the mandatory write-off reason to enable submission."
        c.status.online == false -> "Request will queue locally offline for sync when online."
        else -> "Issues a WOF write-off request document under category $category."
    }

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, LightPosPalette.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Total write-off items: $itemCount",
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Surface(
                        color = LightPosPalette.pillIndigoBg,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, LightPosPalette.pillIndigoBorder),
                    ) {
                        Text(
                            text = category,
                            color = LightPosPalette.secondary,
                            fontFamily = uiFont,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = hint,
                    color = if (!c.isPrimaryTill) LightPosPalette.disputedText else LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                    fontWeight = if (!c.isPrimaryTill) FontWeight.SemiBold else FontWeight.Normal,
                )
            }

            ShopPrimaryActionButton(
                text = "Submit Write-off Request",
                loadingText = "Submitting Request…",
                busy = c.busy,
                enabled = canSubmit,
                onClick = onSubmit,
                uiFont = uiFont,
                modifier = Modifier.widthIn(min = 220.dp).testTag("writeoff_submit_button"),
                height = 44.dp,
            )
        }
    }
}
