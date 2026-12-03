package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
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
import lk.coopfed.knoweb.till.core.money.Qty
import lk.coopfed.knoweb.till.core.shop.StockCountLineInput
import lk.coopfed.knoweb.till.core.shop.StockCountOperationInput
import lk.coopfed.knoweb.till.core.snapshot.Item

/**
 * Redesigned Stock Count (CNT) workspace (Doc 25A §8, doc 26 §3.7) matching the Co-op ERP
 * light-neutral Shop Management Dashboard and Sales workspace, preserving all catalogue lookups,
 * quantity parsing, line editing, secondary-till enforcement, and offline persistence.
 */
@Composable
fun ShopCountScreen(c: TillController) {
    val uiFont = rememberPosFontFamily()
    val pageScroll = rememberScrollState()
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var searchCode by remember { mutableStateOf("") }
    var inputQty by remember { mutableStateOf("1") }
    var selectedItem by remember { mutableStateOf<Item?>(null) }
    var addAttempted by remember { mutableStateOf(false) }
    var qtyTouched by remember { mutableStateOf(false) }
    val lines = remember { mutableStateListOf<StockCountLineInput>() }

    val skuFocus = remember { FocusRequester() }
    val qtyFocus = remember { FocusRequester() }

    val trimmedCode = searchCode.trim()
    val resolvedItem = selectedItem ?: if (trimmedCode.isNotEmpty()) {
        c.catalogue.bySkuCode(trimmedCode) ?: c.catalogue.byBarcode(trimmedCode)
    } else {
        null
    }
    val parsedQty = remember(inputQty) { runCatching { Qty.parse(inputQty.trim()) }.getOrNull() }
    val validQty = parsedQty != null && parsedQty.milli >= 0

    val lookupError = when {
        trimmedCode.isEmpty() && addAttempted -> "Enter a SKU code or scan a barcode."
        trimmedCode.isNotEmpty() && resolvedItem == null && addAttempted ->
            "No catalogue item found for \"$trimmedCode\"."
        else -> null
    }
    val qtyError = when {
        (qtyTouched || addAttempted) && inputQty.trim().isEmpty() -> "Enter a counted quantity."
        (qtyTouched || addAttempted) && !validQty -> "Enter a valid non-negative quantity (e.g. 1 or 2.5)."
        else -> null
    }

    val itemsById = remember(c.catalogue.items) { c.catalogue.items.associateBy { it.skuId } }

    LaunchedEffect(Unit) {
        skuFocus.requestFocus()
    }

    val addItemToCount = {
        addAttempted = true
        qtyTouched = true
        val item = resolvedItem
        val parsed = parsedQty
        if (item != null && parsed != null && parsed.milli >= 0) {
            lines.add(
                StockCountLineInput(
                    skuId = item.skuId,
                    uomCode = item.baseUom,
                    countedQty = parsed,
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

    val submitCount = {
        if (!c.busy && lines.isNotEmpty() && c.isPrimaryTill) {
            val input = StockCountOperationInput(lines = lines.toList())
            c.submitStockCount(input) {
                c.backToShopMgmtHome()
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(LightPosPalette.canvasStart, LightPosPalette.canvasEnd),
                ),
            ),
    ) {
        LightPastelBlurBackdrop(Modifier.fillMaxSize())

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(pageScroll)
                .padding(horizontal = 24.dp, vertical = 12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            val wideDesktop = maxWidth >= 900.dp

            Column(
                modifier = Modifier
                    .widthIn(max = 1160.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StockCountFeedbackBanner(c = c, uiFont = uiFont)

                StockCountHeaderCard(
                    c = c,
                    uiFont = uiFont,
                    onBack = { c.backToShopMgmtHome() },
                )

                if (!c.isPrimaryTill) {
                    StockCountSecondaryWarningBanner(
                        lane = c.primaryTillPosition ?: 2,
                        uiFont = uiFont,
                    )
                }

                if (wideDesktop) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stockCountWorkspaceWide"),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(Modifier.weight(0.42f)) {
                            AddItemToCountCard(
                                searchCode = searchCode,
                                onSearchCodeChange = { next ->
                                    searchCode = next
                                    selectedItem = c.catalogue.bySkuCode(next.trim()) ?: c.catalogue.byBarcode(next.trim())
                                    if (next.isEmpty()) addAttempted = false
                                },
                                selectedItem = resolvedItem,
                                inputQty = inputQty,
                                onQtyChange = { next ->
                                    inputQty = next
                                    qtyTouched = true
                                },
                                lookupError = lookupError,
                                qtyError = qtyError,
                                enabled = !c.busy,
                                canClickAdd = !c.busy && searchCode.isNotBlank() && inputQty.isNotBlank(),
                                skuFocus = skuFocus,
                                qtyFocus = qtyFocus,
                                onSkuEnter = {
                                    if (resolvedItem != null) {
                                        qtyFocus.requestFocus()
                                    } else {
                                        addAttempted = true
                                    }
                                },
                                onAddItem = addItemToCount,
                                uiFont = uiFont,
                            )
                        }

                        Box(Modifier.weight(0.58f)) {
                            CountedItemsCard(
                                lines = lines,
                                itemsById = itemsById,
                                listState = listState,
                                listMaxHeight = if (c.isPrimaryTill) 244.dp else 196.dp,
                                enabled = !c.busy,
                                onRemoveLine = { index -> lines.removeAt(index) },
                                uiFont = uiFont,
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stockCountWorkspaceStacked"),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AddItemToCountCard(
                            searchCode = searchCode,
                            onSearchCodeChange = { next ->
                                searchCode = next
                                selectedItem = c.catalogue.bySkuCode(next.trim()) ?: c.catalogue.byBarcode(next.trim())
                                if (next.isEmpty()) addAttempted = false
                            },
                            selectedItem = resolvedItem,
                            inputQty = inputQty,
                            onQtyChange = { next ->
                                inputQty = next
                                qtyTouched = true
                            },
                            lookupError = lookupError,
                            qtyError = qtyError,
                            enabled = !c.busy,
                            canClickAdd = !c.busy && searchCode.isNotBlank() && inputQty.isNotBlank(),
                            skuFocus = skuFocus,
                            qtyFocus = qtyFocus,
                            onSkuEnter = {
                                if (resolvedItem != null) {
                                    qtyFocus.requestFocus()
                                } else {
                                    addAttempted = true
                                }
                            },
                            onAddItem = addItemToCount,
                            uiFont = uiFont,
                        )

                        CountedItemsCard(
                            lines = lines,
                            itemsById = itemsById,
                            listState = listState,
                            listMaxHeight = 260.dp,
                            enabled = !c.busy,
                            onRemoveLine = { index -> lines.removeAt(index) },
                            uiFont = uiFont,
                        )
                    }
                }

                StockCountSummaryAndSubmitCard(
                    c = c,
                    itemCount = lines.size,
                    canSubmit = !c.busy && lines.isNotEmpty() && c.isPrimaryTill,
                    onSubmit = submitCount,
                    uiFont = uiFont,
                )
            }
        }
    }
}

@Composable
private fun StockCountFeedbackBanner(
    c: TillController,
    uiFont: FontFamily,
) {
    val message = c.message ?: c.status.message ?: return
    val isError = c.message != null && c.messageIsError

    Surface(
        color = if (isError) LightPosPalette.alertBg else Color(0xFFF0FDF4),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            if (isError) LightPosPalette.alertBorder else LightPosPalette.issuedBorder,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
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
                text = message,
                color = if (isError) LightPosPalette.alertText else LightPosPalette.issuedText,
                fontFamily = uiFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StockCountHeaderCard(
    c: TillController,
    uiFont: FontFamily,
    onBack: () -> Unit,
) {
    val lane = c.primaryTillPosition ?: 1
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, LightPosPalette.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = LightPosPalette.pillBlushBg,
                shape = RoundedCornerShape(11.dp),
                border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    StockCountClipboardIcon(color = LightPosPalette.primary)
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Stock Count",
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                    )
                    Surface(
                        color = LightPosPalette.pillIndigoBg,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, LightPosPalette.pillIndigoBorder),
                    ) {
                        Text(
                            text = "CNT",
                            color = LightPosPalette.secondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = "Record physical stock quantities for your shop.",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HeaderMetaChip(label = "Shop", value = c.shopName, uiFont = uiFont)
                    HeaderMetaChip(label = "Till", value = "Lane $lane · ${c.tillLabel}", uiFont = uiFont)
                    c.operatorName?.let {
                        HeaderMetaChip(label = "Operator", value = it, accent = LightPosPalette.primary, uiFont = uiFont)
                    }
                }
            }

            OutlinedButton(
                onClick = onBack,
                enabled = !c.busy,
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
                    .height(38.dp)
                    .let { if (!c.busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BackChevronIcon(color = if (c.busy) LightPosPalette.disabledText else LightPosPalette.textMain)
                    Text(
                        text = "Back",
                        fontFamily = uiFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderMetaChip(
    label: String,
    value: String,
    uiFont: FontFamily,
    accent: Color = LightPosPalette.textMain,
) {
    Surface(
        color = Color(0xFFF8FAFC),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, LightPosPalette.headerBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "$label:",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = value,
                color = accent,
                fontFamily = uiFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StockCountSecondaryWarningBanner(
    lane: Int,
    uiFont: FontFamily,
) {
    Surface(
        color = LightPosPalette.disputedBg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, LightPosPalette.disputedBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stockCountSecondaryBanner"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                color = Color.White.copy(alpha = 0.85f),
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, LightPosPalette.disputedBorder),
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    StockCountWarningIcon(color = LightPosPalette.disputedText)
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "This is a secondary till. Stock counts cannot be issued on this device.",
                    color = LightPosPalette.disputedText,
                    fontFamily = uiFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = "Lane $lane is not the Primary Till. Location-series CNT documents can only be issued and submitted from the Primary Till.",
                    color = LightPosPalette.labelText,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                )
            }
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, LightPosPalette.disputedBorder),
            ) {
                Text(
                    text = "Primary Till required",
                    color = LightPosPalette.disputedText,
                    fontFamily = uiFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun AddItemToCountCard(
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
    val addGradient = Brush.linearGradient(
        colors = listOf(LightPosPalette.primary, LightPosPalette.primaryMid, LightPosPalette.secondary),
    )

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, LightPosPalette.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Add Item to Count",
                    color = LightPosPalette.textMain,
                    fontFamily = uiFont,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = "Scan a barcode or type a SKU code, then record the physical quantity.",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                )
            }

            HorizontalDivider(color = LightPosPalette.divider)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Item lookup",
                    color = LightPosPalette.labelText,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedTextField(
                    value = searchCode,
                    onValueChange = onSearchCodeChange,
                    label = {
                        Text(
                            text = "SKU / Barcode",
                            color = if (lookupError != null) LightPosPalette.alertText else LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 12.5.sp,
                        )
                    },
                    placeholder = {
                        Text(
                            text = "Scan barcode or enter SKU code",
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
                        if (searchCode.isNotEmpty() && enabled) {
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
                                    .clickable { onSearchCodeChange("") }
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    },
                    singleLine = true,
                    enabled = enabled,
                    isError = lookupError != null,
                    textStyle = TextStyle(
                        fontFamily = uiFont,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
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
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { onSkuEnter() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("count_sku")
                        .focusRequester(skuFocus)
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                                onSkuEnter()
                                true
                            } else {
                                false
                            }
                        },
                )

                if (lookupError != null) {
                    Text(
                        text = lookupError,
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
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CheckStrokeIcon(color = LightPosPalette.issuedText)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = selectedItem.name.en,
                                color = LightPosPalette.textMain,
                                fontFamily = uiFont,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Selected: ${selectedItem.skuCode} · ${selectedItem.name.en} (${selectedItem.baseUom})",
                                color = LightPosPalette.issuedText,
                                fontFamily = uiFont,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Physical quantity",
                    color = LightPosPalette.labelText,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedTextField(
                    value = inputQty,
                    onValueChange = onQtyChange,
                    label = {
                        Text(
                            text = "Counted Qty",
                            color = if (qtyError != null) LightPosPalette.alertText else LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 12.5.sp,
                        )
                    },
                    placeholder = {
                        Text(
                            text = "1",
                            color = LightPosPalette.placeholderText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.5.sp,
                        )
                    },
                    trailingIcon = {
                        Surface(
                            color = LightPosPalette.pillIndigoBg,
                            shape = RoundedCornerShape(7.dp),
                            border = BorderStroke(1.dp, LightPosPalette.pillIndigoBorder),
                            modifier = Modifier.padding(end = 10.dp),
                        ) {
                            Text(
                                text = selectedItem?.baseUom ?: "QTY",
                                color = LightPosPalette.secondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    },
                    singleLine = true,
                    enabled = enabled,
                    isError = qtyError != null,
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 15.sp,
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
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onAddItem() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("count_qty")
                        .focusRequester(qtyFocus)
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                                onAddItem()
                                true
                            } else {
                                false
                            }
                        },
                )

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

            Button(
                onClick = onAddItem,
                enabled = canClickAdd,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    contentColor = Color.White,
                    disabledContentColor = LightPosPalette.disabledText,
                ),
                border = if (canClickAdd) null else BorderStroke(1.dp, LightPosPalette.disabledBorder),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .testTag("count_add_button")
                    .let { if (canClickAdd) it.pointerHoverIcon(PointerIcon.Hand) else it },
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (canClickAdd) {
                                Modifier.background(addGradient, RoundedCornerShape(10.dp))
                            } else {
                                Modifier.background(LightPosPalette.disabledBg, RoundedCornerShape(10.dp))
                            },
                        )
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Add Item",
                        color = if (canClickAdd) Color.White else LightPosPalette.disabledText,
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
private fun CountedItemsCard(
    lines: List<StockCountLineInput>,
    itemsById: Map<String, Item>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    listMaxHeight: Dp,
    enabled: Boolean,
    onRemoveLine: (Int) -> Unit,
    uiFont: FontFamily,
) {
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, LightPosPalette.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Counted Items",
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = "Review physical quantities recorded for this count sheet.",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 12.sp,
                    )
                }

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
            }

            HorizontalDivider(color = LightPosPalette.divider)

            if (lines.isEmpty()) {
                Surface(
                    color = Color(0xFFF8FAFC),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, LightPosPalette.headerBorder),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 176.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Surface(
                            color = LightPosPalette.pillBlushBg,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                StockCountClipboardIcon(color = LightPosPalette.primary)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "No items counted yet",
                            color = LightPosPalette.textMain,
                            fontFamily = uiFont,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Scan or enter an item to begin your stock count.",
                            color = LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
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
                                .padding(horizontal = 18.dp, vertical = 7.dp),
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
                                text = "Counted Qty",
                                color = LightPosPalette.labelText,
                                fontFamily = uiFont,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(96.dp),
                            )
                            Spacer(Modifier.width(84.dp))
                        }

                        HorizontalDivider(color = LightPosPalette.headerBorder)

                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = listMaxHeight)
                                .testTag("stockCountItemsList"),
                            contentPadding = PaddingValues(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            itemsIndexed(lines) { index, line ->
                                CountedItemRow(
                                    index = index,
                                    line = line,
                                    item = itemsById[line.skuId],
                                    enabled = enabled,
                                    onRemove = { onRemoveLine(index) },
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

@Composable
private fun CountedItemRow(
    index: Int,
    line: StockCountLineInput,
    item: Item?,
    enabled: Boolean,
    onRemove: () -> Unit,
    uiFont: FontFamily,
) {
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

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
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
                    text = item?.skuCode?.let { "SKU: $it" } ?: "SKU ID: ${line.skuId.takeLast(8)}",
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
                modifier = Modifier.widthIn(min = 96.dp),
            ) {
                Text(
                    text = "${line.countedQty.display()} ${line.uomCode}",
                    color = LightPosPalette.primary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }

            OutlinedButton(
                onClick = onRemove,
                enabled = enabled,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, LightPosPalette.alertBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.White,
                    contentColor = LightPosPalette.alertText,
                    disabledContainerColor = Color(0xFFF8FAFC),
                    disabledContentColor = LightPosPalette.disabledText,
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier
                    .height(32.dp)
                    .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    TrashStrokeIcon(
                        color = if (enabled) LightPosPalette.alertText else LightPosPalette.disabledText,
                        iconSize = 13.dp,
                    )
                    Text(
                        text = "Remove",
                        fontFamily = uiFont,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun StockCountSummaryAndSubmitCard(
    c: TillController,
    itemCount: Int,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
    uiFont: FontFamily,
) {
    val ctaGradient = Brush.linearGradient(
        colors = listOf(LightPosPalette.primary, LightPosPalette.primaryMid, LightPosPalette.secondary),
    )

    val statusHint = when {
        !c.isPrimaryTill -> "Submission unavailable: Secondary tills cannot issue CNT location-series documents."
        itemCount == 0 -> "Add at least one counted item to enable submission."
        c.status.online == false -> "Count will be stored in the local offline queue for sync when online."
        else -> "Issues a CNT stock count document for ${c.shopName}."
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
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Total counted items: $itemCount",
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Surface(
                        color = if (c.isPrimaryTill) LightPosPalette.issuedBg else LightPosPalette.disputedBg,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(
                            1.dp,
                            if (c.isPrimaryTill) LightPosPalette.issuedBorder else LightPosPalette.disputedBorder,
                        ),
                    ) {
                        Text(
                            text = if (c.isPrimaryTill) {
                                "Primary Till · Lane ${c.primaryTillPosition ?: 1}"
                            } else {
                                "Secondary Till · Restricted"
                            },
                            color = if (c.isPrimaryTill) LightPosPalette.issuedText else LightPosPalette.disputedText,
                            fontFamily = uiFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = statusHint,
                    color = if (!c.isPrimaryTill) LightPosPalette.disputedText else LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                    fontWeight = if (!c.isPrimaryTill) FontWeight.SemiBold else FontWeight.Normal,
                )
            }

            Button(
                onClick = onSubmit,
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
                    .widthIn(min = 210.dp)
                    .height(44.dp)
                    .testTag("count_submit_button")
                    .let { if (canSubmit) it.pointerHoverIcon(PointerIcon.Hand) else it },
            ) {
                Box(
                    Modifier
                        .height(44.dp)
                        .widthIn(min = 210.dp)
                        .then(
                            if (canSubmit) {
                                Modifier.background(ctaGradient, RoundedCornerShape(10.dp))
                            } else {
                                Modifier.background(LightPosPalette.disabledBg, RoundedCornerShape(10.dp))
                            },
                        )
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (c.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                color = LightPosPalette.disabledText,
                                strokeWidth = 2.dp,
                            )
                        }
                        Text(
                            text = if (c.busy) "Recording Count…" else "Submit Stock Count",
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
}

@Composable
private fun StockCountClipboardIcon(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(color, Offset(w * 0.20f, h * 0.20f), Size(w * 0.60f, h * 0.68f), CornerRadius(w * 0.08f), style = s)
        drawRoundRect(color, Offset(w * 0.36f, h * 0.10f), Size(w * 0.28f, h * 0.14f), CornerRadius(w * 0.04f), style = s)
        drawLine(color, Offset(w * 0.33f, h * 0.44f), Offset(w * 0.67f, h * 0.44f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.33f, h * 0.60f), Offset(w * 0.67f, h * 0.60f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.33f, h * 0.74f), Offset(w * 0.54f, h * 0.74f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
    }
}

@Composable
private fun StockCountWarningIcon(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = w * 0.105f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val tri = Path().apply {
            moveTo(w * 0.50f, h * 0.16f)
            lineTo(w * 0.86f, h * 0.82f)
            lineTo(w * 0.14f, h * 0.82f)
            close()
        }
        drawPath(tri, color = color, style = s)
        drawLine(color, Offset(w * 0.50f, h * 0.40f), Offset(w * 0.50f, h * 0.60f), strokeWidth = w * 0.105f, cap = StrokeCap.Round)
        drawCircle(color, radius = w * 0.045f, center = Offset(w * 0.50f, h * 0.72f))
    }
}

@Composable
private fun BackChevronIcon(color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = w * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(color, Offset(w * 0.78f, h * 0.50f), Offset(w * 0.22f, h * 0.50f), strokeWidth = w * 0.13f, cap = StrokeCap.Round)
        val head = Path().apply {
            moveTo(w * 0.44f, h * 0.26f)
            lineTo(w * 0.20f, h * 0.50f)
            lineTo(w * 0.44f, h * 0.74f)
        }
        drawPath(head, color = color, style = s)
    }
}
