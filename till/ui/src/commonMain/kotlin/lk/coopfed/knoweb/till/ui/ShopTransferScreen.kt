package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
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
import lk.coopfed.knoweb.till.core.shop.StockTransferOperationInput
import lk.coopfed.knoweb.till.core.shop.TransferLineInput
import lk.coopfed.knoweb.till.core.snapshot.Item

/**
 * Issue Stock Transfer (XFR) screen (Doc 25A §8, doc 26 §3.7) styled to match the Co-op ERP
 * Stock Count (CNT) workspace, grouping Destination/Vehicle details, item entry, bounded transfer
 * line list, and summary while preserving authorization and offline persistence.
 */
@Composable
fun ShopTransferScreen(c: TillController) {
    val uiFont = rememberPosFontFamily()
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var destinationLocationId by remember { mutableStateOf("0190f0de-0000-7000-8000-000000000200") }
    var destinationTouched by remember { mutableStateOf(false) }
    var vehicleNo by remember { mutableStateOf("") }

    var searchCode by remember { mutableStateOf("") }
    var inputQty by remember { mutableStateOf("1") }
    var selectedItem by remember { mutableStateOf<Item?>(null) }
    var addAttempted by remember { mutableStateOf(false) }
    var qtyTouched by remember { mutableStateOf(false) }
    val lines = remember { mutableStateListOf<TransferLineInput>() }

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

    val destinationError = if (destinationTouched && destinationLocationId.isBlank()) {
        "Destination Location ID is required."
    } else {
        null
    }
    val lookupError = when {
        trimmedCode.isEmpty() && addAttempted -> "Enter a SKU code or scan a barcode."
        trimmedCode.isNotEmpty() && resolvedItem == null && addAttempted ->
            "No catalogue item found for \"$trimmedCode\"."
        else -> null
    }
    val qtyError = when {
        (qtyTouched || addAttempted) && inputQty.trim().isEmpty() -> "Enter a transfer quantity."
        (qtyTouched || addAttempted) && !validQty -> "Transfer quantity must be greater than zero."
        else -> null
    }

    val itemsById = remember(c.catalogue.items) { c.catalogue.items.associateBy { it.skuId } }

    LaunchedEffect(Unit) {
        skuFocus.requestFocus()
    }

    val addItemToTransfer = {
        addAttempted = true
        qtyTouched = true
        val item = resolvedItem
        val parsed = parsedQty
        if (item != null && parsed != null && parsed.milli > 0) {
            lines.add(
                TransferLineInput(
                    skuId = item.skuId,
                    uomCode = item.baseUom,
                    qty = parsed,
                    unitCost = item.price ?: Money.ZERO,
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

    val issueTransfer = {
        destinationTouched = true
        if (!c.busy && lines.isNotEmpty() && destinationLocationId.isNotBlank() && c.isPrimaryTill) {
            val input = StockTransferOperationInput(
                destinationLocationId = destinationLocationId.trim(),
                vehicleNo = vehicleNo.trim().takeIf { it.isNotBlank() },
                lines = lines.toList(),
            )
            c.submitStockTransfer(input) {
                c.backToShopMgmtHome()
            }
        }
    }

    ShopScreenWorkspaceShell { maxWidth ->
        val wideDesktop = maxWidth >= 900.dp

        ShopFeedbackStatusBanner(c = c, uiFont = uiFont)

        ShopScreenHeaderCard(
            title = "Stock Transfer",
            docCode = "XFR",
            subtitle = "Transfer stock between authorized locations.",
            icon = { color -> ShopTransferIcon(color) },
            c = c,
            uiFont = uiFont,
            onBack = { c.backToShopMgmtHome() },
        )

        if (!c.isPrimaryTill) {
            ShopSecondaryTillWarningBanner(
                warningText = "Warning: This is a secondary till. Stock transfers cannot be issued on this device.",
                detailText = "Lane ${c.primaryTillPosition ?: 2} is not the Primary Till. Inter-location transfers (XFR) can only be issued from the Primary Till.",
                uiFont = uiFont,
            )
        }

        if (wideDesktop) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("transferWorkspaceWide"),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(0.45f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TransferDestinationCard(
                        destinationLocationId = destinationLocationId,
                        onDestinationChange = {
                            destinationLocationId = it
                            destinationTouched = true
                        },
                        destinationError = destinationError,
                        vehicleNo = vehicleNo,
                        onVehicleChange = { vehicleNo = it },
                        enabled = !c.busy,
                        uiFont = uiFont,
                    )

                    TransferAddItemCard(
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
                        skuFocus = skuFocus,
                        qtyFocus = qtyFocus,
                        onSkuEnter = {
                            if (resolvedItem != null) qtyFocus.requestFocus() else addAttempted = true
                        },
                        onAddItem = addItemToTransfer,
                        uiFont = uiFont,
                    )
                }

                Column(
                    modifier = Modifier.weight(0.55f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TransferItemsCard(
                        lines = lines,
                        itemsById = itemsById,
                        listState = listState,
                        listMaxHeight = if (c.isPrimaryTill) 210.dp else 170.dp,
                        emptyMinHeight = if (c.isPrimaryTill) 165.dp else 140.dp,
                        enabled = !c.busy,
                        onRemove = { idx -> lines.removeAt(idx) },
                        uiFont = uiFont,
                    )

                    TransferSummaryCard(
                        c = c,
                        destinationLocationId = destinationLocationId,
                        vehicleNo = vehicleNo,
                        lines = lines,
                        canSubmit = !c.busy && lines.isNotEmpty() && destinationLocationId.isNotBlank() && c.isPrimaryTill,
                        onSubmit = issueTransfer,
                        uiFont = uiFont,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("transferWorkspaceStacked"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TransferDestinationCard(
                    destinationLocationId = destinationLocationId,
                    onDestinationChange = {
                        destinationLocationId = it
                        destinationTouched = true
                    },
                    destinationError = destinationError,
                    vehicleNo = vehicleNo,
                    onVehicleChange = { vehicleNo = it },
                    enabled = !c.busy,
                    uiFont = uiFont,
                )

                TransferAddItemCard(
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
                    skuFocus = skuFocus,
                    qtyFocus = qtyFocus,
                    onSkuEnter = {
                        if (resolvedItem != null) qtyFocus.requestFocus() else addAttempted = true
                    },
                    onAddItem = addItemToTransfer,
                    uiFont = uiFont,
                )

                TransferItemsCard(
                    lines = lines,
                    itemsById = itemsById,
                    listState = listState,
                    listMaxHeight = 250.dp,
                    emptyMinHeight = 185.dp,
                    enabled = !c.busy,
                    onRemove = { idx -> lines.removeAt(idx) },
                    uiFont = uiFont,
                )

                TransferSummaryCard(
                    c = c,
                    destinationLocationId = destinationLocationId,
                    vehicleNo = vehicleNo,
                    lines = lines,
                    canSubmit = !c.busy && lines.isNotEmpty() && destinationLocationId.isNotBlank() && c.isPrimaryTill,
                    onSubmit = issueTransfer,
                    uiFont = uiFont,
                )
            }
        }
    }
}

@Composable
private fun TransferDestinationCard(
    destinationLocationId: String,
    onDestinationChange: (String) -> Unit,
    destinationError: String?,
    vehicleNo: String,
    onVehicleChange: (String) -> Unit,
    enabled: Boolean,
    uiFont: FontFamily,
) {
    ShopSectionCard(
        title = "Transfer Destination",
        uiFont = uiFont,
        cardPadding = 12.dp,
        contentSpacing = 7.dp,
    ) {
        OutlinedTextField(
            value = destinationLocationId,
            onValueChange = onDestinationChange,
            label = {
                Text(
                    text = "Destination Location ID",
                    color = if (destinationError != null) LightPosPalette.alertText else LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                )
            },
            singleLine = true,
            enabled = enabled,
            isError = destinationError != null,
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = LightPosPalette.textMain,
            ),
            shape = RoundedCornerShape(11.dp),
            colors = shopInputFieldColors(),
            modifier = Modifier.fillMaxWidth().testTag("transfer_dest_id"),
        )

        if (destinationError != null) {
            Text(
                text = destinationError,
                color = LightPosPalette.alertText,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        OutlinedTextField(
            value = vehicleNo,
            onValueChange = onVehicleChange,
            label = {
                Text(
                    text = "Vehicle No (Optional)",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                )
            },
            placeholder = {
                Text(
                    text = "Example: WP LK-4821",
                    color = LightPosPalette.placeholderText,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                )
            },
            singleLine = true,
            enabled = enabled,
            textStyle = TextStyle(
                fontFamily = uiFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = LightPosPalette.textMain,
            ),
            shape = RoundedCornerShape(11.dp),
            colors = shopInputFieldColors(),
            modifier = Modifier.fillMaxWidth().testTag("transfer_vehicle_no"),
        )
    }
}

@Composable
private fun TransferAddItemCard(
    searchCode: String,
    onSearchCodeChange: (String) -> Unit,
    selectedItem: Item?,
    inputQty: String,
    onQtyChange: (String) -> Unit,
    lookupError: String?,
    qtyError: String?,
    enabled: Boolean,
    canClickAdd: Boolean,
    skuFocus: FocusRequester,
    qtyFocus: FocusRequester,
    onSkuEnter: () -> Unit,
    onAddItem: () -> Unit,
    uiFont: FontFamily,
) {
    ShopSectionCard(
        title = "Add Transfer Items",
        uiFont = uiFont,
        cardPadding = 12.dp,
        contentSpacing = 7.dp,
    ) {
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
                        text = "Scan or enter SKU",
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
                    .testTag("transfer_sku")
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
                        text = "Transfer Qty",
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
                    .testTag("transfer_qty")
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
            modifier = Modifier.fillMaxWidth().testTag("transfer_add_button"),
        )
    }
}

@Composable
private fun TransferItemsCard(
    lines: List<TransferLineInput>,
    itemsById: Map<String, Item>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    listMaxHeight: Dp,
    emptyMinHeight: Dp,
    enabled: Boolean,
    onRemove: (Int) -> Unit,
    uiFont: FontFamily,
) {
    ShopSectionCard(
        title = "Transfer Items",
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
                icon = { color -> ShopTransferIcon(color) },
                title = "No transfer items added yet",
                subtitle = "Scan or enter items on the left to build this transfer sheet.",
                uiFont = uiFont,
                minHeight = emptyMinHeight,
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
                            text = "Transfer Qty",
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
                            .heightIn(min = 140.dp, max = listMaxHeight)
                            .testTag("transferItemsList"),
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
                                            text = "SKU: ${item?.skuCode ?: line.skuId.takeLast(8)}",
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
private fun TransferSummaryCard(
    c: TillController,
    destinationLocationId: String,
    vehicleNo: String,
    lines: List<TransferLineInput>,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
    uiFont: FontFamily,
) {
    val qtyTotalsSummary = remember(lines.toList()) {
        lines.groupBy { it.uomCode }
            .entries
            .joinToString(" · ") { (uom, grp) ->
                val sumMilli = grp.sumOf { it.qty.milli }
                "${Qty(sumMilli).display()} $uom"
            }
    }
    val destDisplay = destinationLocationId.trim().ifBlank { "Not specified" }
    val hint = when {
        !c.isPrimaryTill -> "Submission unavailable: Secondary tills cannot issue XFR location-series transfers."
        destinationLocationId.isBlank() -> "Enter a Destination Location ID to enable transfer issuance."
        lines.isEmpty() -> "Add at least one item to issue the stock transfer."
        c.status.online == false -> "Transfer will save to the local offline queue for sync when online."
        else -> buildString {
            append("Transfer lines: ${lines.size}")
            if (qtyTotalsSummary.isNotEmpty()) append(" ($qtyTotalsSummary)")
            if (vehicleNo.isNotBlank()) append(" · Vehicle: ${vehicleNo.trim()}")
        }
    }

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, LightPosPalette.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Transfer lines: ${lines.size}",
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
                        text = "Destination: ${if (destDisplay.length > 22) "${destDisplay.take(8)}…${destDisplay.takeLast(8)}" else destDisplay}",
                        color = LightPosPalette.secondary,
                        fontFamily = FontFamily.Monospace,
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            ShopPrimaryActionButton(
                text = "Issue Stock Transfer",
                loadingText = "Issuing Transfer…",
                busy = c.busy,
                enabled = canSubmit,
                onClick = onSubmit,
                uiFont = uiFont,
                modifier = Modifier.fillMaxWidth().testTag("transfer_submit_button"),
                height = 40.dp,
            )
        }
    }
}
