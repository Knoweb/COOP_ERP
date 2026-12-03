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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.money.Qty
import lk.coopfed.knoweb.till.core.shop.GrnCalculations
import lk.coopfed.knoweb.till.core.shop.GrnDiscrepancyKind
import lk.coopfed.knoweb.till.core.shop.GrnLineInput
import lk.coopfed.knoweb.till.core.shop.GrnOperationInput
import lk.coopfed.knoweb.till.core.shop.GrnReviewSummary
import lk.coopfed.knoweb.till.core.snapshot.ExpectedDrop
import lk.coopfed.knoweb.till.core.snapshot.Item

private data class GrnDraftLine(
    val item: Item,
    val input: GrnLineInput,
)

private data class GrnLineParseResult(
    val line: GrnLineInput? = null,
    val error: String? = null,
)

private fun lookupGrnItem(c: TillController, query: String): Item? {
    val q = query.trim()
    if (q.isEmpty()) return null
    return c.catalogue.bySkuCode(q) ?: c.catalogue.byGtin(q) ?: c.catalogue.byBarcode(q)
}

private fun validateGrnHeader(
    deliveryNoteNo: String,
    supplierRef: String,
    supplierIdText: String,
    dropIdText: String,
): String? {
    if (supplierIdText.isNotBlank() && !GrnCalculations.isValidUuid(supplierIdText)) {
        return "Supplier UUID must be a valid UUID"
    }
    if (dropIdText.isNotBlank() && !GrnCalculations.isValidUuid(dropIdText)) {
        return "Drop ID must be a valid UUID"
    }
    if (deliveryNoteNo.isBlank() && supplierRef.isBlank() && supplierIdText.isBlank()) {
        return "Enter a Delivery Note number or Supplier details"
    }
    return null
}

private fun validateAndBuildGrnLine(
    item: Item?,
    expectedQtyText: String,
    receivedQtyText: String,
    damagedQtyText: String,
    unitCostText: String,
    batchNoText: String,
    expiryDateText: String,
    printedMrpText: String,
): GrnLineParseResult {
    if (item == null) {
        return GrnLineParseResult(error = "Select a valid SKU or scan a known barcode")
    }
    val expectedQty = if (expectedQtyText.isBlank()) {
        null
    } else {
        val parsed = runCatching { Qty.parse(expectedQtyText.trim()) }.getOrNull()
            ?: return GrnLineParseResult(error = "Expected Qty must be a valid number")
        if (parsed.milli < 0L) {
            return GrnLineParseResult(error = "Expected Qty cannot be negative")
        }
        parsed
    }

    val receivedQty = runCatching { Qty.parse(receivedQtyText.trim()) }.getOrNull()
        ?: return GrnLineParseResult(error = "Received Qty must be a valid number")
    if (receivedQty.milli < 0L) {
        return GrnLineParseResult(error = "Received Qty cannot be negative")
    }

    val damagedQty = if (damagedQtyText.isBlank()) {
        Qty.ZERO
    } else {
        runCatching { Qty.parse(damagedQtyText.trim()) }.getOrNull()
            ?: return GrnLineParseResult(error = "Damaged Qty must be a valid number")
    }
    if (damagedQty.milli < 0L) {
        return GrnLineParseResult(error = "Damaged Qty cannot be negative")
    }
    if (damagedQty.milli > receivedQty.milli) {
        return GrnLineParseResult(error = "Damaged Qty cannot exceed Received Qty")
    }

    val unitCost = if (unitCostText.isBlank()) {
        Money.ZERO
    } else {
        runCatching { Money.parse(unitCostText.trim()) }.getOrNull()
            ?: return GrnLineParseResult(error = "Unit Cost must be a valid amount")
    }
    if (unitCost.cents < 0L) {
        return GrnLineParseResult(error = "Unit Cost cannot be negative")
    }

    val trimmedBatchNo = batchNoText.trim().takeIf { it.isNotEmpty() }
    if (trimmedBatchNo != null && trimmedBatchNo.length > 40) {
        return GrnLineParseResult(error = "Batch No must be 40 characters or fewer")
    }
    if (receivedQty.milli > 0L && item.batchTracked && trimmedBatchNo == null) {
        return GrnLineParseResult(error = "Batch No is required for ${item.skuCode}")
    }

    val parsedExpiry = if (expiryDateText.isBlank()) {
        null
    } else {
        runCatching { LocalDate.parse(expiryDateText.trim()) }.getOrNull()
            ?: return GrnLineParseResult(error = "Expiry Date must use YYYY-MM-DD format")
    }
    if (receivedQty.milli > 0L && item.expiryTracked && parsedExpiry == null) {
        return GrnLineParseResult(error = "Expiry Date is required for ${item.skuCode}")
    }

    val parsedMrp = if (printedMrpText.isBlank()) {
        null
    } else {
        val mrp = runCatching { Money.parse(printedMrpText.trim()) }.getOrNull()
            ?: return GrnLineParseResult(error = "Printed MRP must be a valid amount")
        if (mrp.cents <= 0L) {
            return GrnLineParseResult(error = "Printed MRP must be greater than zero")
        }
        mrp
    }
    if (receivedQty.milli > 0L && item.hasPrintedMrp && parsedMrp == null) {
        return GrnLineParseResult(error = "Printed MRP is required for ${item.skuCode}")
    }

    return GrnLineParseResult(
        line = GrnLineInput(
            skuId = item.skuId,
            batchNo = trimmedBatchNo,
            uomCode = item.baseUom,
            receivedQty = receivedQty,
            damagedQty = damagedQty,
            expectedQty = expectedQty,
            unitCost = unitCost,
            expiryDate = parsedExpiry,
            printedMrp = parsedMrp,
        ),
    )
}

/**
 * Offline Goods Received Note (GRN) Screen (doc 24 §3.3/§6.7, doc 24A §7.3–7.4 & §8, TILL-SHOP-02)
 * styled to match the Co-op ERP Stock Count (CNT) workspace, grouping Delivery Information,
 * Add Received Item (Product, Quantity, Pricing), Received Items list, GRN Summary, and Review & Confirm.
 */
@Composable
fun ShopGrnScreen(c: TillController) {
    val uiFont = rememberPosFontFamily()
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var draftOperationId by remember { mutableStateOf(c.newGrnDraftOperationId()) }
    var reviewMode by remember { mutableStateOf(false) }
    var lastConfirmedDocNo by remember { mutableStateOf<String?>(null) }

    var selectedDropId by remember { mutableStateOf<String?>(null) }
    var deliveryNoteNo by remember { mutableStateOf("") }
    var supplierRef by remember { mutableStateOf("") }
    var supplierIdText by remember { mutableStateOf("") }
    var dropIdText by remember { mutableStateOf("") }
    var deliveryDocumentIdText by remember { mutableStateOf("") }

    var searchCode by remember { mutableStateOf("") }
    var selectedItem by remember { mutableStateOf<Item?>(null) }
    var expectedQtyText by remember { mutableStateOf("") }
    var receivedQtyText by remember { mutableStateOf("1") }
    var damagedQtyText by remember { mutableStateOf("0") }
    var unitCostText by remember { mutableStateOf("") }
    var batchNoText by remember { mutableStateOf("") }
    var expiryDateText by remember { mutableStateOf("") }
    var printedMrpText by remember { mutableStateOf("") }

    val draftLines = remember { mutableStateListOf<GrnDraftLine>() }

    fun applyExpectedDrop(drop: ExpectedDrop) {
        selectedDropId = drop.dropId
        dropIdText = if (GrnCalculations.isValidUuid(drop.dropId)) drop.dropId else ""
        supplierIdText = drop.sellerEntityId.orEmpty()
        deliveryDocumentIdText = drop.deliveryDocumentId.orEmpty()
        deliveryNoteNo = drop.dnNumber
        supplierRef = drop.sellerName.orEmpty()
        lastConfirmedDocNo = null
        draftLines.clear()
        val itemsById = c.catalogue.items.associateBy { it.skuId }
        drop.lines.forEach { dropLine ->
            val item = itemsById[dropLine.skuId]
            if (item != null) {
                draftLines.add(
                    GrnDraftLine(
                        item = item,
                        input = GrnLineInput(
                            skuId = dropLine.skuId,
                            batchId = dropLine.batchId,
                            batchNo = dropLine.batchNo,
                            uomCode = dropLine.uomCode,
                            receivedQty = dropLine.dispatchedQty,
                            damagedQty = Qty.ZERO,
                            expectedQty = dropLine.dispatchedQty,
                            unitCost = item.price ?: Money.ZERO,
                            expiryDate = dropLine.expiryDate,
                            printedMrp = dropLine.printedMrp,
                        ),
                    ),
                )
            }
        }
    }

    fun clearLineEntry() {
        searchCode = ""
        selectedItem = null
        expectedQtyText = ""
        receivedQtyText = "1"
        damagedQtyText = "0"
        unitCostText = ""
        batchNoText = ""
        expiryDateText = ""
        printedMrpText = ""
    }

    fun startFreshDraft() {
        draftOperationId = c.newGrnDraftOperationId()
        reviewMode = false
        selectedDropId = null
        deliveryNoteNo = ""
        supplierRef = ""
        supplierIdText = ""
        dropIdText = ""
        deliveryDocumentIdText = ""
        draftLines.clear()
        clearLineEntry()
    }

    val headerError = validateGrnHeader(deliveryNoteNo, supplierRef, supplierIdText, dropIdText)
    val lineParse = if (selectedItem != null) {
        validateAndBuildGrnLine(
            item = selectedItem,
            expectedQtyText = expectedQtyText,
            receivedQtyText = receivedQtyText,
            damagedQtyText = damagedQtyText,
            unitCostText = unitCostText,
            batchNoText = batchNoText,
            expiryDateText = expiryDateText,
            printedMrpText = printedMrpText,
        )
    } else {
        GrnLineParseResult()
    }
    val lineInputs = draftLines.map { it.input }
    val summary = GrnCalculations.reviewSummary(lineInputs)
    val livePreviewDiscrepancy = lineParse.line?.let { GrnCalculations.lineDiscrepancy(it) }

    val addLine = {
        val item = selectedItem ?: lookupGrnItem(c, searchCode)
        val res = validateAndBuildGrnLine(
            item = item,
            expectedQtyText = expectedQtyText,
            receivedQtyText = receivedQtyText,
            damagedQtyText = damagedQtyText,
            unitCostText = unitCostText,
            batchNoText = batchNoText,
            expiryDateText = expiryDateText,
            printedMrpText = printedMrpText,
        )
        if (item != null && res.line != null) {
            draftLines.add(GrnDraftLine(item = item, input = res.line))
            val addedIdx = draftLines.lastIndex
            lastConfirmedDocNo = null
            clearLineEntry()
            coroutineScope.launch { listState.animateScrollToItem(addedIdx) }
        }
    }

    ShopScreenWorkspaceShell { maxWidth ->
        val wideDesktop = maxWidth >= 900.dp

        ShopFeedbackStatusBanner(c = c, uiFont = uiFont)

        ShopScreenHeaderCard(
            title = if (reviewMode) "Review Goods Received Note (GRN)" else "Receive Goods (GRN)",
            docCode = if (reviewMode) "GRN · Review" else "GRN",
            subtitle = if (reviewMode) {
                "Verify discrepancies, batch tracking, and net cost before confirming receipt."
            } else {
                "Record goods received from scheduled deliveries or direct local supply."
            },
            icon = { color -> ShopGrnDeliveryIcon(color) },
            c = c,
            uiFont = uiFont,
            onBack = { if (reviewMode) reviewMode = false else c.backToShopMgmtHome() },
        )

        if (!c.isPrimaryTill) {
            ShopSecondaryTillWarningBanner(
                warningText = "Warning: This is a secondary till. GRN confirmation cannot be issued on this device.",
                detailText = "Lane ${c.primaryTillPosition ?: 2} is not the Primary Till. You can stage delivery details here, but GRN confirmation is locked to the Primary Till.",
                uiFont = uiFont,
            )
        }

        lastConfirmedDocNo?.let { confirmedDoc ->
            Surface(
                color = LightPosPalette.issuedBg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, LightPosPalette.issuedBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Confirmed GRN $confirmedDoc saved offline in outbox.",
                        color = LightPosPalette.issuedText,
                        fontFamily = uiFont,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Dismiss",
                        color = LightPosPalette.issuedText,
                        fontFamily = uiFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { lastConfirmedDocNo = null }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }

        if (!reviewMode) {
            GrnDeliveryInformationCard(
                c = c,
                selectedDropId = selectedDropId,
                onSelectDrop = ::applyExpectedDrop,
                deliveryNoteNo = deliveryNoteNo,
                onDeliveryNoteNoChange = {
                    deliveryNoteNo = it
                    lastConfirmedDocNo = null
                },
                supplierRef = supplierRef,
                onSupplierRefChange = {
                    supplierRef = it
                    lastConfirmedDocNo = null
                },
                supplierIdText = supplierIdText,
                onSupplierIdChange = { supplierIdText = it },
                dropIdText = dropIdText,
                onDropIdChange = { dropIdText = it },
                headerError = headerError,
                uiFont = uiFont,
            )

            if (wideDesktop) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("grnWorkspaceWide"),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(Modifier.weight(0.52f)) {
                        GrnAddReceivedItemCard(
                            c = c,
                            searchCode = searchCode,
                            onSearchCodeChange = {
                                searchCode = it
                                val found = lookupGrnItem(c, it)
                                selectedItem = found
                                if (found != null && unitCostText.isBlank()) {
                                    unitCostText = (found.price ?: Money.ZERO).plain()
                                }
                            },
                            selectedItem = selectedItem,
                            batchNoText = batchNoText,
                            onBatchChange = { batchNoText = it },
                            expiryDateText = expiryDateText,
                            onExpiryChange = { expiryDateText = it },
                            expectedQtyText = expectedQtyText,
                            onExpectedChange = { expectedQtyText = it },
                            receivedQtyText = receivedQtyText,
                            onReceivedChange = { receivedQtyText = it },
                            damagedQtyText = damagedQtyText,
                            onDamagedChange = { damagedQtyText = it },
                            printedMrpText = printedMrpText,
                            onMrpChange = { printedMrpText = it },
                            unitCostText = unitCostText,
                            onCostChange = { unitCostText = it },
                            lineParse = lineParse,
                            liveDiscrepancyText = livePreviewDiscrepancy?.let { disc ->
                                val varianceText = disc.varianceQty?.let { " · Variance: ${it.display()}" } ?: ""
                                "Line Preview — Good: ${disc.goodQty.display()}$varianceText · Status: ${disc.kind.name}"
                            },
                            liveDiscrepancyIsMatch = livePreviewDiscrepancy?.kind == GrnDiscrepancyKind.MATCH,
                            canAdd = selectedItem != null && lineParse.line != null && lineParse.error == null && !c.busy,
                            onAddLine = addLine,
                            uiFont = uiFont,
                        )
                    }

                    Box(Modifier.weight(0.48f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            GrnReceivedItemsCard(
                                draftLines = draftLines,
                                listState = listState,
                                listMaxHeight = if (c.isPrimaryTill) 190.dp else 155.dp,
                                emptyMinHeight = if (c.isPrimaryTill) 155.dp else 130.dp,
                                enabled = !c.busy,
                                onRemove = { idx -> draftLines.removeAt(idx) },
                                uiFont = uiFont,
                            )

                            GrnSummaryAndReviewCard(
                                c = c,
                                summary = summary,
                                hasLines = draftLines.isNotEmpty(),
                                headerError = headerError,
                                onReview = { reviewMode = true },
                                uiFont = uiFont,
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("grnWorkspaceStacked"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GrnAddReceivedItemCard(
                        c = c,
                        searchCode = searchCode,
                        onSearchCodeChange = {
                            searchCode = it
                            val found = lookupGrnItem(c, it)
                            selectedItem = found
                            if (found != null && unitCostText.isBlank()) {
                                unitCostText = (found.price ?: Money.ZERO).plain()
                            }
                        },
                        selectedItem = selectedItem,
                        batchNoText = batchNoText,
                        onBatchChange = { batchNoText = it },
                        expiryDateText = expiryDateText,
                        onExpiryChange = { expiryDateText = it },
                        expectedQtyText = expectedQtyText,
                        onExpectedChange = { expectedQtyText = it },
                        receivedQtyText = receivedQtyText,
                        onReceivedChange = { receivedQtyText = it },
                        damagedQtyText = damagedQtyText,
                        onDamagedChange = { damagedQtyText = it },
                        printedMrpText = printedMrpText,
                        onMrpChange = { printedMrpText = it },
                        unitCostText = unitCostText,
                        onCostChange = { unitCostText = it },
                        lineParse = lineParse,
                        liveDiscrepancyText = livePreviewDiscrepancy?.let { disc ->
                            val varianceText = disc.varianceQty?.let { " · Variance: ${it.display()}" } ?: ""
                            "Line Preview — Good: ${disc.goodQty.display()}$varianceText · Status: ${disc.kind.name}"
                        },
                        liveDiscrepancyIsMatch = livePreviewDiscrepancy?.kind == GrnDiscrepancyKind.MATCH,
                        canAdd = selectedItem != null && lineParse.line != null && lineParse.error == null && !c.busy,
                        onAddLine = addLine,
                        uiFont = uiFont,
                    )

                    GrnReceivedItemsCard(
                        draftLines = draftLines,
                        listState = listState,
                        listMaxHeight = 250.dp,
                        emptyMinHeight = 180.dp,
                        enabled = !c.busy,
                        onRemove = { idx -> draftLines.removeAt(idx) },
                        uiFont = uiFont,
                    )

                    GrnSummaryAndReviewCard(
                        c = c,
                        summary = summary,
                        hasLines = draftLines.isNotEmpty(),
                        headerError = headerError,
                        onReview = { reviewMode = true },
                        uiFont = uiFont,
                    )
                }
            }
        } else {
            GrnReviewStepContent(
                c = c,
                deliveryNoteNo = deliveryNoteNo,
                supplierRef = supplierRef,
                supplierIdText = supplierIdText,
                summary = summary,
                draftLines = draftLines,
                headerError = headerError,
                onEditLines = { reviewMode = false },
                onConfirmGrn = {
                    val input = GrnOperationInput(
                        lines = draftLines.map { it.input },
                        supplierId = supplierIdText.trim().takeIf { it.isNotEmpty() },
                        dropId = dropIdText.trim().takeIf { it.isNotEmpty() },
                        deliveryDocumentId = deliveryDocumentIdText.trim().takeIf { it.isNotEmpty() },
                        deliveryNoteNo = deliveryNoteNo.trim().takeIf { it.isNotEmpty() },
                        supplierRef = supplierRef.trim().takeIf { it.isNotEmpty() },
                    )
                    c.submitGrn(input, draftOperationId) { bundle ->
                        lastConfirmedDocNo = bundle.document.docNumberDisplay
                        startFreshDraft()
                    }
                },
                uiFont = uiFont,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GrnDeliveryInformationCard(
    c: TillController,
    selectedDropId: String?,
    onSelectDrop: (ExpectedDrop) -> Unit,
    deliveryNoteNo: String,
    onDeliveryNoteNoChange: (String) -> Unit,
    supplierRef: String,
    onSupplierRefChange: (String) -> Unit,
    supplierIdText: String,
    onSupplierIdChange: (String) -> Unit,
    dropIdText: String,
    onDropIdChange: (String) -> Unit,
    headerError: String?,
    uiFont: FontFamily,
) {
    ShopSectionCard(
        title = "Delivery Information",
        subtitle = null,
        uiFont = uiFont,
        cardPadding = 10.dp,
        contentSpacing = 5.dp,
        showDivider = false,
        trailingHeader = {
            if (c.expectedDrops.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Expected Drops (${c.expectedDrops.size}):",
                        color = LightPosPalette.labelText,
                        fontFamily = uiFont,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    c.expectedDrops.take(3).forEach { drop ->
                        val selected = selectedDropId == drop.dropId
                        Surface(
                            color = if (selected) LightPosPalette.issuedBg else Color(0xFFF8FAFC),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) LightPosPalette.issuedBorder else LightPosPalette.headerBorder,
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(enabled = !c.busy) { onSelectDrop(drop) },
                        ) {
                            Text(
                                text = "${drop.dnNumber} (${drop.lines.size} lines)",
                                color = if (selected) LightPosPalette.issuedText else LightPosPalette.textMain,
                                fontFamily = uiFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            } else {
                Surface(
                    color = Color(0xFFF8FAFC),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, LightPosPalette.headerBorder),
                ) {
                    Text(
                        text = "Direct Local Supply",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }
        },
    ) {

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = deliveryNoteNo,
                onValueChange = onDeliveryNoteNoChange,
                label = { Text("Delivery Note No / Ref", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 12.sp) },
                singleLine = true,
                enabled = !c.busy,
                textStyle = TextStyle(fontFamily = uiFont, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(1f).testTag("grn_dn_no"),
            )
            OutlinedTextField(
                value = supplierRef,
                onValueChange = onSupplierRefChange,
                label = { Text("Supplier Ref", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 12.sp) },
                singleLine = true,
                enabled = !c.busy,
                textStyle = TextStyle(fontFamily = uiFont, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(1f).testTag("grn_supplier_ref"),
            )
            OutlinedTextField(
                value = supplierIdText,
                onValueChange = onSupplierIdChange,
                label = { Text("Supplier UUID (Optional)", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 12.sp) },
                singleLine = true,
                enabled = !c.busy,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(1f).testTag("grn_supplier_uuid"),
            )
            OutlinedTextField(
                value = dropIdText,
                onValueChange = onDropIdChange,
                label = { Text("Drop ID UUID (Optional)", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 12.sp) },
                singleLine = true,
                enabled = !c.busy,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(1f).testTag("grn_drop_uuid"),
            )
        }

        if (headerError != null && (deliveryNoteNo.isNotBlank() || supplierRef.isNotBlank() || supplierIdText.isNotBlank() || dropIdText.isNotBlank())) {
            Text(
                text = headerError,
                color = LightPosPalette.alertText,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun GrnAddReceivedItemCard(
    c: TillController,
    searchCode: String,
    onSearchCodeChange: (String) -> Unit,
    selectedItem: Item?,
    batchNoText: String,
    onBatchChange: (String) -> Unit,
    expiryDateText: String,
    onExpiryChange: (String) -> Unit,
    expectedQtyText: String,
    onExpectedChange: (String) -> Unit,
    receivedQtyText: String,
    onReceivedChange: (String) -> Unit,
    damagedQtyText: String,
    onDamagedChange: (String) -> Unit,
    printedMrpText: String,
    onMrpChange: (String) -> Unit,
    unitCostText: String,
    onCostChange: (String) -> Unit,
    lineParse: GrnLineParseResult,
    liveDiscrepancyText: String?,
    liveDiscrepancyIsMatch: Boolean,
    canAdd: Boolean,
    onAddLine: () -> Unit,
    uiFont: FontFamily,
) {
    ShopSectionCard(
        title = "Add Received Item",
        uiFont = uiFont,
        cardPadding = 10.dp,
        contentSpacing = 5.dp,
        showDivider = false,
        trailingHeader = {
            selectedItem?.let { item ->
                val flags = buildList {
                    if (item.batchTracked) add("Batch*")
                    if (item.expiryTracked) add("Exp*")
                    if (item.hasPrintedMrp) add("MRP*")
                }.ifEmpty { listOf("Standard") }
                Surface(
                    color = LightPosPalette.issuedBg,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, LightPosPalette.issuedBorder),
                ) {
                    Text(
                        text = "${item.skuCode} · ${item.name.en} (${item.baseUom}) · ${flags.joinToString(" · ")}",
                        color = LightPosPalette.issuedText,
                        fontFamily = uiFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        },
    ) {
        // Product & Tracking Information (Row 1: SKU + Batch + Expiry)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = searchCode,
                onValueChange = onSearchCodeChange,
                label = { Text("SKU / Barcode", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 11.5.sp) },
                leadingIcon = {
                    Box(Modifier.padding(start = 2.dp), contentAlignment = Alignment.Center) {
                        SearchStrokeIcon(color = LightPosPalette.textMuted)
                    }
                },
                singleLine = true,
                enabled = !c.busy,
                textStyle = TextStyle(fontFamily = uiFont, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(1.35f).testTag("grn_sku"),
            )
            OutlinedTextField(
                value = batchNoText,
                onValueChange = onBatchChange,
                label = { Text(if (selectedItem?.batchTracked == true) "Batch No *" else "Batch No", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 11.5.sp) },
                singleLine = true,
                enabled = !c.busy,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(0.85f).testTag("grn_batch_no"),
            )
            OutlinedTextField(
                value = expiryDateText,
                onValueChange = onExpiryChange,
                label = { Text(if (selectedItem?.expiryTracked == true) "Expiry (YYYY-MM-DD)*" else "Expiry (YYYY-MM-DD)", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 11.sp) },
                singleLine = true,
                enabled = !c.busy,
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(1.0f).testTag("grn_expiry"),
            )
        }

        // Quantity Information (Row 2: Expected + Received + Damaged)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = expectedQtyText,
                onValueChange = onExpectedChange,
                label = { Text("Expected Qty", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 11.5.sp) },
                singleLine = true,
                enabled = !c.busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(1f).testTag("grn_expected_qty"),
            )
            OutlinedTextField(
                value = receivedQtyText,
                onValueChange = onReceivedChange,
                label = { Text("Received Qty", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 11.5.sp) },
                singleLine = true,
                enabled = !c.busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(1f).testTag("grn_received_qty"),
            )
            OutlinedTextField(
                value = damagedQtyText,
                onValueChange = onDamagedChange,
                label = { Text("Damaged Qty", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 11.5.sp) },
                singleLine = true,
                enabled = !c.busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(1f).testTag("grn_damaged_qty"),
            )
        }

        // Pricing Information (Row 3: MRP + Unit Cost)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = printedMrpText,
                onValueChange = onMrpChange,
                label = { Text(if (selectedItem?.hasPrintedMrp == true) "MRP (LKR) *" else "MRP (LKR)", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 11.5.sp) },
                singleLine = true,
                enabled = !c.busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(1f).testTag("grn_mrp"),
            )
            OutlinedTextField(
                value = unitCostText,
                onValueChange = onCostChange,
                label = { Text("Unit Cost (LKR)", color = LightPosPalette.textMuted, fontFamily = uiFont, fontSize = 11.5.sp) },
                singleLine = true,
                enabled = !c.busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = LightPosPalette.textMain),
                shape = RoundedCornerShape(10.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(1f).testTag("grn_unit_cost"),
            )
        }

        liveDiscrepancyText?.let { text ->
            Surface(
                color = if (liveDiscrepancyIsMatch) LightPosPalette.issuedBg else LightPosPalette.disputedBg,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(
                    1.dp,
                    if (liveDiscrepancyIsMatch) LightPosPalette.issuedBorder else LightPosPalette.disputedBorder,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = text,
                    color = if (liveDiscrepancyIsMatch) LightPosPalette.issuedText else LightPosPalette.disputedText,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        lineParse.error?.let { err ->
            Text(
                text = err,
                color = LightPosPalette.alertText,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        ShopPrimaryActionButton(
            text = "Add Line",
            loadingText = "Adding…",
            busy = false,
            enabled = canAdd,
            onClick = onAddLine,
            uiFont = uiFont,
            modifier = Modifier.fillMaxWidth(),
            height = 40.dp,
        )
    }
}

@Composable
private fun GrnReceivedItemsCard(
    draftLines: List<GrnDraftLine>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    listMaxHeight: Dp,
    emptyMinHeight: Dp,
    enabled: Boolean,
    onRemove: (Int) -> Unit,
    uiFont: FontFamily,
) {
    ShopSectionCard(
        title = "Received Items",
        uiFont = uiFont,
        cardPadding = 10.dp,
        contentSpacing = 5.dp,
        showDivider = false,
        trailingHeader = {
            Surface(
                color = if (draftLines.isNotEmpty()) LightPosPalette.pillBlushBg else Color(0xFFF1F5F9),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    1.dp,
                    if (draftLines.isNotEmpty()) LightPosPalette.pillBlushBorder else LightPosPalette.headerBorder,
                ),
            ) {
                Text(
                    text = "GRN Lines (${draftLines.size})",
                    color = if (draftLines.isNotEmpty()) LightPosPalette.primary else LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        },
    ) {
        if (draftLines.isEmpty()) {
            ShopEmptyStatePanel(
                icon = { color -> ShopGrnDeliveryIcon(color) },
                title = "No lines added yet",
                subtitle = "Scan or enter SKU details in Add Received Item to stage goods.",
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
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = listMaxHeight)
                        .testTag("grnLinesList"),
                    contentPadding = PaddingValues(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(draftLines) { index, draft ->
                        val line = draft.input
                        val disc = GrnCalculations.lineDiscrepancy(line)
                        val expPart = line.expectedQty?.let { "Exp ${it.display()} / " } ?: ""
                        val batchPart = line.batchNo?.let { " · Batch $it" } ?: ""
                        val expiryPart = line.expiryDate?.let { " · Exp $it" } ?: ""
                        val mrpPart = line.printedMrp?.let { " · MRP ${it.plain()}" } ?: ""
                        val isMatch = disc.kind == GrnDiscrepancyKind.MATCH

                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, LightPosPalette.headerBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    color = LightPosPalette.pillIndigoBg,
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(1.dp, LightPosPalette.pillIndigoBorder),
                                    modifier = Modifier.width(26.dp),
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
                                        text = "${draft.item.skuCode} · ${draft.item.name.en} (${line.uomCode})",
                                        color = LightPosPalette.textMain,
                                        fontFamily = uiFont,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${expPart}Recv ${line.receivedQty.display()} · Dmg ${line.damagedQty.display()} · Good ${disc.goodQty.display()} · Cost ${line.unitCost.plain()}$batchPart$expiryPart$mrpPart",
                                        color = LightPosPalette.textMuted,
                                        fontFamily = uiFont,
                                        fontSize = 11.5.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                Surface(
                                    color = if (isMatch) LightPosPalette.issuedBg else LightPosPalette.disputedBg,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isMatch) LightPosPalette.issuedBorder else LightPosPalette.disputedBorder,
                                    ),
                                ) {
                                    Text(
                                        text = disc.kind.name,
                                        color = if (isMatch) LightPosPalette.issuedText else LightPosPalette.disputedText,
                                        fontFamily = uiFont,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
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

@Composable
private fun GrnSummaryAndReviewCard(
    c: TillController,
    summary: GrnReviewSummary,
    hasLines: Boolean,
    headerError: String?,
    onReview: () -> Unit,
    uiFont: FontFamily,
) {
    val canReview = !c.busy && hasLines && headerError == null

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, LightPosPalette.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Lines: ${summary.lineCount} · Received: ${summary.totalReceivedQty.display()} · Good: ${summary.totalGoodQty.display()} · Dmg: ${summary.totalDamagedQty.display()}",
                    color = LightPosPalette.textMain,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Overall Discrepancy: ${summary.overallDiscrepancy.name} · Net Cost: LKR ${summary.totalNetCost.plain()}",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            ShopPrimaryActionButton(
                text = "Review GRN",
                loadingText = "Review GRN",
                busy = false,
                enabled = canReview,
                onClick = onReview,
                uiFont = uiFont,
                modifier = Modifier.widthIn(min = 148.dp).testTag("grn_review_button"),
                height = 40.dp,
            )
        }
    }
}

@Composable
private fun GrnReviewStepContent(
    c: TillController,
    deliveryNoteNo: String,
    supplierRef: String,
    supplierIdText: String,
    summary: GrnReviewSummary,
    draftLines: List<GrnDraftLine>,
    headerError: String?,
    onEditLines: () -> Unit,
    onConfirmGrn: () -> Unit,
    uiFont: FontFamily,
) {
    val isMatch = summary.overallDiscrepancy == GrnDiscrepancyKind.MATCH
    val canConfirm = !c.busy && c.isPrimaryTill && draftLines.isNotEmpty() && headerError == null

    ShopSectionCard(
        title = "GRN Review Summary",
        subtitle = "Confirm delivery header totals and discrepancy status before issuing GRN.",
        uiFont = uiFont,
    ) {
        Text(
            text = "Delivery Note: ${deliveryNoteNo.ifBlank { "(none)" }} · Supplier: ${supplierRef.ifBlank { supplierIdText.ifBlank { "(none)" } }}",
            color = LightPosPalette.textMain,
            fontFamily = uiFont,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Lines: ${summary.lineCount} · Total Expected: ${summary.totalExpectedQty.display()} · Total Received: ${summary.totalReceivedQty.display()} · Good: ${summary.totalGoodQty.display()} · Damaged: ${summary.totalDamagedQty.display()}",
            color = LightPosPalette.labelText,
            fontFamily = uiFont,
            fontSize = 12.5.sp,
        )
        Surface(
            color = if (isMatch) LightPosPalette.issuedBg else LightPosPalette.disputedBg,
            shape = RoundedCornerShape(9.dp),
            border = BorderStroke(1.dp, if (isMatch) LightPosPalette.issuedBorder else LightPosPalette.disputedBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Discrepancy Status: ${summary.overallDiscrepancy.name} (${summary.discrepancyLineCount} discrepant lines) · Total Cost: LKR ${summary.totalNetCost.plain()}",
                color = if (isMatch) LightPosPalette.issuedText else LightPosPalette.disputedText,
                fontFamily = uiFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }

    ShopSectionCard(
        title = "Verified Delivery Lines (${draftLines.size})",
        uiFont = uiFont,
    ) {
        Surface(
            color = Color(0xFFF8FAFC),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, LightPosPalette.headerBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 270.dp),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(draftLines) { index, draft ->
                    val line = draft.input
                    val disc = GrnCalculations.lineDiscrepancy(line)
                    val lineIsMatch = disc.kind == GrnDiscrepancyKind.MATCH
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, LightPosPalette.headerBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${index + 1}. ${draft.item.skuCode} · ${draft.item.name.en}",
                                    color = LightPosPalette.textMain,
                                    fontFamily = uiFont,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Recv ${line.receivedQty.display()} · Good ${disc.goodQty.display()} · Dmg ${line.damagedQty.display()} · Cost ${line.unitCost.plain()}" +
                                        (line.batchNo?.let { " · Batch $it" } ?: "") +
                                        (line.expiryDate?.let { " · Exp $it" } ?: "") +
                                        (line.printedMrp?.let { " · MRP ${it.plain()}" } ?: ""),
                                    color = LightPosPalette.textMuted,
                                    fontFamily = uiFont,
                                    fontSize = 11.5.sp,
                                )
                            }
                            Surface(
                                color = if (lineIsMatch) LightPosPalette.issuedBg else LightPosPalette.disputedBg,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (lineIsMatch) LightPosPalette.issuedBorder else LightPosPalette.disputedBorder,
                                ),
                            ) {
                                Text(
                                    text = disc.kind.name,
                                    color = if (lineIsMatch) LightPosPalette.issuedText else LightPosPalette.disputedText,
                                    fontFamily = uiFont,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(
            onClick = onEditLines,
            enabled = !c.busy,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color.White,
                contentColor = LightPosPalette.textMain,
                disabledContainerColor = Color(0xFFF8FAFC),
                disabledContentColor = LightPosPalette.disabledText,
            ),
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
                .let { if (!c.busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
        ) {
            Text(
                text = "Edit Lines",
                fontFamily = uiFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        ShopPrimaryActionButton(
            text = "Confirm GRN",
            loadingText = "Confirming GRN…",
            busy = c.busy,
            enabled = canConfirm,
            onClick = onConfirmGrn,
            uiFont = uiFont,
            modifier = Modifier.weight(2f),
            height = 44.dp,
        )
    }
}
