package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.datetime.LocalDate
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.money.Qty
import lk.coopfed.knoweb.till.core.shop.GrnCalculations
import lk.coopfed.knoweb.till.core.shop.GrnDiscrepancyKind
import lk.coopfed.knoweb.till.core.shop.GrnLineInput
import lk.coopfed.knoweb.till.core.shop.GrnOperationInput
import lk.coopfed.knoweb.till.core.shop.RepackOperationInput
import lk.coopfed.knoweb.till.core.shop.StockCountLineInput
import lk.coopfed.knoweb.till.core.shop.StockCountOperationInput
import lk.coopfed.knoweb.till.core.shop.StockTransferOperationInput
import lk.coopfed.knoweb.till.core.shop.TransferLineInput
import lk.coopfed.knoweb.till.core.shop.WriteOffLineInput
import lk.coopfed.knoweb.till.core.shop.WriteOffOperationInput
import lk.coopfed.knoweb.till.core.snapshot.ExpectedDrop
import lk.coopfed.knoweb.till.core.snapshot.Item

/**
 * Shop Management Mode Home (Doc 26 §3.7, 26A §9).
 * Displays primary-till authorization badge and navigation tiles for offline operations.
 */
@Composable
fun ShopMgmtHomeScreen(c: TillController) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Primary Till Authorization Badge (Doc 26 §3.7)
        PrimaryTillBadge(c)

        // 2. Operational Tiles
        Text("Shop Operations", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ShopTile(
                title = "Stock Count",
                description = "Record physical stock take and submit location count",
                modifier = Modifier.weight(1f),
                onClick = { c.openShopCountScreen() },
            )
            ShopTile(
                title = "Write-off",
                description = "Record damaged, spoiled, or expired goods with reason",
                modifier = Modifier.weight(1f),
                onClick = { c.openShopWriteOffScreen() },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ShopTile(
                title = "Repack",
                description = "Execute bulk repack from recipes with output registration",
                modifier = Modifier.weight(1f),
                onClick = { c.openShopRepackScreen() },
            )
            ShopTile(
                title = "Stock Transfer",
                description = "Issue inter-location transfer to another shop or warehouse",
                modifier = Modifier.weight(1f),
                onClick = { c.openShopTransferScreen() },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ShopTile(
                title = "Receive Goods (GRN)",
                description = "Receive delivery notes and local direct supply offline",
                modifier = Modifier.weight(1f),
                enabled = true,
                onClick = { c.openShopGrnScreen() },
            )
            Spacer(Modifier.weight(1f))
        }

        Spacer(Modifier.weight(1f))

        // 3. Return to Selling Button
        Button(
            onClick = { c.exitShopManagement() },
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text("Back to Sales Mode", fontSize = 16.sp)
        }
    }
}

@Composable
private fun PrimaryTillBadge(c: TillController) {
    val isPrimary = c.isPrimaryTill
    val pos = c.primaryTillPosition ?: 1
    val (text, fg, bg) = if (isPrimary) {
        Triple(
            "PRIMARY TILL (Lane $pos) · Location-series issuance enabled",
            TillColors.issuedText,
            TillColors.issuedBg,
        )
    } else {
        Triple(
            "SECONDARY TILL (Lane $pos) · Location-series documents restricted to Primary Till",
            TillColors.disputedText,
            TillColors.disputedBg,
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = bg,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(text, color = fg, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    if (isPrimary) "GRN, counts, write-offs, repacks, and transfers will be issued with dense location numbers."
                    else "This till cannot issue location-series documents. Operations must be submitted on the primary till.",
                    color = TillColors.textMuted,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun ShopTile(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier.height(130.dp).clickable(enabled = enabled, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (enabled) TillColors.surface else TillColors.surfaceSubtle,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (enabled) 2.dp else 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = if (enabled) TillColors.text else TillColors.textMuted,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    description,
                    fontSize = 12.sp,
                    color = TillColors.textMuted,
                )
            }
            if (!enabled) {
                Text("Separate Task", fontSize = 11.sp, color = TillColors.disputedText, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/**
 * Stock Count Screen (Doc 25A §8, doc 26 §3.7).
 */
@Composable
fun ShopCountScreen(c: TillController) {
    var searchCode by remember { mutableStateOf("") }
    val lines = remember { mutableStateListOf<StockCountLineInput>() }
    var inputQty by remember { mutableStateOf("1") }
    var selectedItem by remember { mutableStateOf<Item?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Stock Count (CNT)", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { c.backToShopMgmtHome() }) { Text("Back") }
        }

        if (!c.isPrimaryTill) {
            Text(
                "Warning: This is a secondary till. Stock counts cannot be issued on this device.",
                color = TillColors.alertText,
                modifier = Modifier.fillMaxWidth().background(TillColors.alertBg).padding(8.dp),
            )
        }

        // Add line entry
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = searchCode,
                onValueChange = {
                    searchCode = it
                    selectedItem = c.catalogue.bySkuCode(it.trim()) ?: c.catalogue.byBarcode(it.trim())
                },
                label = { Text("SKU / Barcode") },
                singleLine = true,
                modifier = Modifier.weight(2f),
            )
            OutlinedTextField(
                value = inputQty,
                onValueChange = { inputQty = it },
                label = { Text("Counted Qty") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    val item = selectedItem ?: c.catalogue.bySkuCode(searchCode.trim()) ?: c.catalogue.byBarcode(searchCode.trim())
                    val parsed = runCatching { Qty.parse(inputQty.trim()) }.getOrNull()
                    if (item != null && parsed != null && parsed.milli >= 0) {
                        lines.add(
                            StockCountLineInput(
                                skuId = item.skuId,
                                uomCode = item.baseUom,
                                countedQty = parsed,
                            )
                        )
                        searchCode = ""
                        selectedItem = null
                        inputQty = "1"
                    }
                },
                enabled = searchCode.isNotBlank() && inputQty.isNotBlank(),
            ) {
                Text("Add")
            }
        }

        selectedItem?.let {
            Text("Selected: ${it.skuCode} · ${it.name.en} (${it.baseUom})", color = TillColors.textMuted, fontSize = 12.sp)
        }

        // Lines table
        Text("Counted Items (${lines.size}):", fontWeight = FontWeight.SemiBold)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().background(TillColors.surface).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(lines) { index, line ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${index + 1}. SKU: ${line.skuId.takeLast(8)} · Qty: ${line.countedQty.display()} ${line.uomCode}")
                    OutlinedButton(onClick = { lines.removeAt(index) }) { Text("Remove") }
                }
                HorizontalDivider()
            }
        }

        // Submission
        Button(
            onClick = {
                val input = StockCountOperationInput(lines = lines.toList())
                c.submitStockCount(input) {
                    c.backToShopMgmtHome()
                }
            },
            enabled = !c.busy && lines.isNotEmpty() && c.isPrimaryTill,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text(if (c.busy) "Recording Count…" else "Submit Stock Count")
        }
    }
}

/**
 * Write-off Screen (Doc 25A §8, doc 26 §3.7).
 */
@Composable
fun ShopWriteOffScreen(c: TillController) {
    var category by remember { mutableStateOf("DAMAGED") }
    var reason by remember { mutableStateOf("") }
    var searchCode by remember { mutableStateOf("") }
    var inputQty by remember { mutableStateOf("1") }
    val lines = remember { mutableStateListOf<WriteOffLineInput>() }
    var selectedItem by remember { mutableStateOf<Item?>(null) }

    val categories = listOf("DAMAGED", "EXPIRED", "SPOILED", "WASTE")

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Write-off Request (WOF)", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { c.backToShopMgmtHome() }) { Text("Back") }
        }

        if (!c.isPrimaryTill) {
            Text(
                "Warning: This is a secondary till. Write-offs cannot be issued on this device.",
                color = TillColors.alertText,
                modifier = Modifier.fillMaxWidth().background(TillColors.alertBg).padding(8.dp),
            )
        }

        // Category selection
        Text("Loss Category:", fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            categories.forEach { cat ->
                if (category == cat) {
                    Button(onClick = { category = cat }) { Text(cat) }
                } else {
                    OutlinedButton(onClick = { category = cat }) { Text(cat) }
                }
            }
        }

        OutlinedTextField(
            value = reason,
            onValueChange = { reason = it },
            label = { Text("Reason (Mandatory)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        // Item input
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = searchCode,
                onValueChange = {
                    searchCode = it
                    selectedItem = c.catalogue.bySkuCode(it.trim()) ?: c.catalogue.byBarcode(it.trim())
                },
                label = { Text("SKU / Barcode") },
                singleLine = true,
                modifier = Modifier.weight(2f),
            )
            OutlinedTextField(
                value = inputQty,
                onValueChange = { inputQty = it },
                label = { Text("Quantity") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    val item = selectedItem ?: c.catalogue.bySkuCode(searchCode.trim()) ?: c.catalogue.byBarcode(searchCode.trim())
                    val parsed = runCatching { Qty.parse(inputQty.trim()) }.getOrNull()
                    if (item != null && parsed != null && parsed.milli > 0) {
                        lines.add(
                            WriteOffLineInput(
                                skuId = item.skuId,
                                uomCode = item.baseUom,
                                qty = parsed,
                                unitCost = item.price ?: Money.ZERO,
                                lossCategory = category,
                            )
                        )
                        searchCode = ""
                        selectedItem = null
                        inputQty = "1"
                    }
                },
                enabled = searchCode.isNotBlank() && inputQty.isNotBlank(),
            ) {
                Text("Add")
            }
        }

        selectedItem?.let {
            Text("Selected: ${it.skuCode} · ${it.name.en} (${it.baseUom})", color = TillColors.textMuted, fontSize = 12.sp)
        }

        // Lines table
        Text("Write-off Items (${lines.size}):", fontWeight = FontWeight.SemiBold)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().background(TillColors.surface).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(lines) { index, line ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${index + 1}. SKU: ${line.skuId.takeLast(8)} · Qty: ${line.qty.display()} ${line.uomCode}")
                    OutlinedButton(onClick = { lines.removeAt(index) }) { Text("Remove") }
                }
                HorizontalDivider()
            }
        }

        // Submission
        Button(
            onClick = {
                val input = WriteOffOperationInput(
                    category = category,
                    reason = reason.trim(),
                    lines = lines.toList(),
                )
                c.submitWriteOff(input) {
                    c.backToShopMgmtHome()
                }
            },
            enabled = !c.busy && lines.isNotEmpty() && reason.isNotBlank() && c.isPrimaryTill,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text(if (c.busy) "Submitting Request…" else "Submit Write-off Request")
        }
    }
}

/**
 * Repack Screen (Doc 25A §8, doc 26 §3.7).
 */
@Composable
fun ShopRepackScreen(c: TillController) {
    var recipeId by remember { mutableStateOf("0190f0de-0000-7000-8000-000000000777") }
    var inputLotId by remember { mutableStateOf("0190f0de-0000-7000-8000-000000000301") }
    var outputSkuId by remember { mutableStateOf("0190f0de-0000-7000-8000-000000000105") }
    var outputUom by remember { mutableStateOf("PK") }
    var actualOutputQty by remember { mutableStateOf("10") }

    val parsedQty = runCatching { Qty.parse(actualOutputQty.trim()) }.getOrNull()
    val isQtyPositive = parsedQty != null && parsedQty.milli > 0
    val isQtyError = actualOutputQty.isNotBlank() && !isQtyPositive
    val qtyErrorMessage = when {
        actualOutputQty.isBlank() -> null
        parsedQty == null -> "Quantity must be a valid number"
        parsedQty.milli <= 0 -> "Quantity must be greater than zero"
        else -> null
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Execute Repack (RPK)", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { c.backToShopMgmtHome() }) { Text("Back") }
        }

        if (!c.isPrimaryTill) {
            Text(
                "Warning: This is a secondary till. Repack operations cannot be issued on this device.",
                color = TillColors.alertText,
                modifier = Modifier.fillMaxWidth().background(TillColors.alertBg).padding(8.dp),
            )
        }

        OutlinedTextField(
            value = recipeId,
            onValueChange = { recipeId = it },
            label = { Text("Recipe ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = inputLotId,
            onValueChange = { inputLotId = it },
            label = { Text("Input Lot ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = outputSkuId,
                onValueChange = { outputSkuId = it },
                label = { Text("Output SKU ID") },
                singleLine = true,
                modifier = Modifier.weight(2f),
            )
            OutlinedTextField(
                value = outputUom,
                onValueChange = { outputUom = it },
                label = { Text("Output UOM") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }

        OutlinedTextField(
            value = actualOutputQty,
            onValueChange = { actualOutputQty = it },
            label = { Text("Actual Output Quantity") },
            singleLine = true,
            isError = isQtyError,
            supportingText = {
                if (qtyErrorMessage != null) {
                    Text(qtyErrorMessage, color = TillColors.alertText)
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.weight(1f))

        Button(
            onClick = {
                if (parsedQty != null && parsedQty.milli > 0) {
                    val input = RepackOperationInput(
                        recipeId = recipeId.trim(),
                        inputLotIds = listOf(inputLotId.trim()),
                        outputSkuId = outputSkuId.trim(),
                        outputUom = outputUom.trim(),
                        actualOutputQty = parsedQty,
                    )
                    c.submitRepack(input) {
                        c.backToShopMgmtHome()
                    }
                }
            },
            enabled = !c.busy && recipeId.isNotBlank() && inputLotId.isNotBlank() && outputSkuId.isNotBlank() && isQtyPositive && c.isPrimaryTill,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text(if (c.busy) "Executing Repack…" else "Execute Repack")
        }
    }
}

/**
 * Stock Transfer Screen (Doc 25A §8, doc 26 §3.7).
 */
@Composable
fun ShopTransferScreen(c: TillController) {
    var destinationLocationId by remember { mutableStateOf("0190f0de-0000-7000-8000-000000000200") }
    var vehicleNo by remember { mutableStateOf("") }
    var searchCode by remember { mutableStateOf("") }
    var inputQty by remember { mutableStateOf("1") }
    val lines = remember { mutableStateListOf<TransferLineInput>() }
    var selectedItem by remember { mutableStateOf<Item?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Issue Stock Transfer (XFR)", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { c.backToShopMgmtHome() }) { Text("Back") }
        }

        if (!c.isPrimaryTill) {
            Text(
                "Warning: This is a secondary till. Stock transfers cannot be issued on this device.",
                color = TillColors.alertText,
                modifier = Modifier.fillMaxWidth().background(TillColors.alertBg).padding(8.dp),
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = destinationLocationId,
                onValueChange = { destinationLocationId = it },
                label = { Text("Destination Location ID") },
                singleLine = true,
                modifier = Modifier.weight(2f),
            )
            OutlinedTextField(
                value = vehicleNo,
                onValueChange = { vehicleNo = it },
                label = { Text("Vehicle No (Optional)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }

        // Add line entry
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = searchCode,
                onValueChange = {
                    searchCode = it
                    selectedItem = c.catalogue.bySkuCode(it.trim()) ?: c.catalogue.byBarcode(it.trim())
                },
                label = { Text("SKU / Barcode") },
                singleLine = true,
                modifier = Modifier.weight(2f),
            )
            OutlinedTextField(
                value = inputQty,
                onValueChange = { inputQty = it },
                label = { Text("Transfer Qty") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    val item = selectedItem ?: c.catalogue.bySkuCode(searchCode.trim()) ?: c.catalogue.byBarcode(searchCode.trim())
                    val parsed = runCatching { Qty.parse(inputQty.trim()) }.getOrNull()
                    if (item != null && parsed != null && parsed.milli > 0) {
                        lines.add(
                            TransferLineInput(
                                skuId = item.skuId,
                                uomCode = item.baseUom,
                                qty = parsed,
                                unitCost = item.price ?: Money.ZERO,
                            )
                        )
                        searchCode = ""
                        selectedItem = null
                        inputQty = "1"
                    }
                },
                enabled = searchCode.isNotBlank() && inputQty.isNotBlank(),
            ) {
                Text("Add")
            }
        }

        selectedItem?.let {
            Text("Selected: ${it.skuCode} · ${it.name.en} (${it.baseUom})", color = TillColors.textMuted, fontSize = 12.sp)
        }

        // Lines table
        Text("Transfer Items (${lines.size}):", fontWeight = FontWeight.SemiBold)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().background(TillColors.surface).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(lines) { index, line ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${index + 1}. SKU: ${line.skuId.takeLast(8)} · Qty: ${line.qty.display()} ${line.uomCode}")
                    OutlinedButton(onClick = { lines.removeAt(index) }) { Text("Remove") }
                }
                HorizontalDivider()
            }
        }

        // Submission
        Button(
            onClick = {
                val input = StockTransferOperationInput(
                    destinationLocationId = destinationLocationId.trim(),
                    vehicleNo = vehicleNo.trim().takeIf { it.isNotBlank() },
                    lines = lines.toList(),
                )
                c.submitStockTransfer(input) {
                    c.backToShopMgmtHome()
                }
            },
            enabled = !c.busy && lines.isNotEmpty() && destinationLocationId.isNotBlank() && c.isPrimaryTill,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text(if (c.busy) "Issuing Transfer…" else "Issue Stock Transfer")
        }
    }
}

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
 * Offline Goods Received Note (GRN) Screen (doc 24 §3.3/§6.7, doc 24A §7.3–7.4 & §8, TILL-SHOP-02).
 * Supports scheduled `expected_drop` snapshot selection when present and manual direct-drop capture
 * (`// assumes doc 10 E-09`) with SKU tracking validation, live discrepancy calculation, and 2-step confirmation.
 */
@Composable
fun ShopGrnScreen(c: TillController) {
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

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (reviewMode) "Review Goods Received Note (GRN)" else "Receive Goods (GRN)",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            OutlinedButton(
                onClick = {
                    if (reviewMode) reviewMode = false else c.backToShopMgmtHome()
                },
            ) {
                Text("Back")
            }
        }

        if (!c.isPrimaryTill) {
            Text(
                "Warning: This is a secondary till. GRN confirmation cannot be issued on this device.",
                color = TillColors.alertText,
                modifier = Modifier.fillMaxWidth().background(TillColors.alertBg).padding(8.dp),
            )
        }

        lastConfirmedDocNo?.let { confirmedDoc ->
            Row(
                modifier = Modifier.fillMaxWidth().background(TillColors.issuedBg).padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Confirmed GRN $confirmedDoc saved offline in outbox.",
                    color = TillColors.issuedText,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = { lastConfirmedDocNo = null }) {
                    Text("Dismiss")
                }
            }
        }

        if (!reviewMode) {
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Expected drop selector or direct-drop guidance (doc 10 E-09)
                if (c.expectedDrops.isNotEmpty()) {
                    Text("Expected Delivery Drops (${c.expectedDrops.size}):", fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        c.expectedDrops.take(4).forEach { drop ->
                            val isSelected = selectedDropId == drop.dropId
                            OutlinedButton(
                                onClick = { applyExpectedDrop(drop) },
                                colors = if (isSelected) {
                                    ButtonDefaults.outlinedButtonColors(containerColor = TillColors.issuedBg)
                                } else {
                                    ButtonDefaults.outlinedButtonColors()
                                },
                            ) {
                                Text("${drop.dnNumber} (${drop.lines.size} lines)")
                            }
                        }
                    }
                } else {
                    Text(
                        "No scheduled drops in offline snapshot — capturing as direct local supply (DN / Supplier ref).",
                        color = TillColors.textMuted,
                        fontSize = 12.sp,
                    )
                }

                // Header inputs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = deliveryNoteNo,
                        onValueChange = {
                            deliveryNoteNo = it
                            lastConfirmedDocNo = null
                        },
                        label = { Text("Delivery Note No / Ref") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("grn_dn_no"),
                    )
                    OutlinedTextField(
                        value = supplierRef,
                        onValueChange = {
                            supplierRef = it
                            lastConfirmedDocNo = null
                        },
                        label = { Text("Supplier Ref") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("grn_supplier_ref"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = supplierIdText,
                        onValueChange = { supplierIdText = it },
                        label = { Text("Supplier UUID (Optional)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("grn_supplier_uuid"),
                    )
                    OutlinedTextField(
                        value = dropIdText,
                        onValueChange = { dropIdText = it },
                        label = { Text("Drop ID UUID (Optional)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("grn_drop_uuid"),
                    )
                }

                if (headerError != null && (deliveryNoteNo.isNotBlank() || supplierRef.isNotBlank() || supplierIdText.isNotBlank() || dropIdText.isNotBlank())) {
                    Text(headerError, color = TillColors.alertText, fontSize = 12.sp)
                }

                HorizontalDivider()

                // Item lookup + line builder
                Text("Add Received Line:", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = searchCode,
                        onValueChange = {
                            searchCode = it
                            val found = lookupGrnItem(c, it)
                            selectedItem = found
                            if (found != null && unitCostText.isBlank()) {
                                unitCostText = (found.price ?: Money.ZERO).plain()
                            }
                        },
                        label = { Text("SKU / Barcode / GTIN") },
                        singleLine = true,
                        modifier = Modifier.weight(2f).testTag("grn_sku"),
                    )
                    OutlinedTextField(
                        value = expectedQtyText,
                        onValueChange = { expectedQtyText = it },
                        label = { Text("Expected Qty") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("grn_expected_qty"),
                    )
                    OutlinedTextField(
                        value = receivedQtyText,
                        onValueChange = { receivedQtyText = it },
                        label = { Text("Received Qty") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("grn_received_qty"),
                    )
                    OutlinedTextField(
                        value = damagedQtyText,
                        onValueChange = { damagedQtyText = it },
                        label = { Text("Damaged Qty") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("grn_damaged_qty"),
                    )
                }

                selectedItem?.let { item ->
                    val flags = buildList {
                        if (item.batchTracked) add("Batch Required")
                        if (item.expiryTracked) add("Expiry Required")
                        if (item.hasPrintedMrp) add("MRP Required")
                    }.ifEmpty { listOf("Standard Item (No mandatory batch/expiry/MRP)") }
                    Text(
                        "Selected: ${item.skuCode} · ${item.name.en} (${item.baseUom}) · ${flags.joinToString(" · ")}",
                        color = TillColors.textMuted,
                        fontSize = 12.sp,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = batchNoText,
                        onValueChange = { batchNoText = it },
                        label = { Text(if (selectedItem?.batchTracked == true) "Batch No *" else "Batch No") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("grn_batch_no"),
                    )
                    OutlinedTextField(
                        value = expiryDateText,
                        onValueChange = { expiryDateText = it },
                        label = { Text(if (selectedItem?.expiryTracked == true) "Expiry (YYYY-MM-DD) *" else "Expiry (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("grn_expiry"),
                    )
                    OutlinedTextField(
                        value = printedMrpText,
                        onValueChange = { printedMrpText = it },
                        label = { Text(if (selectedItem?.hasPrintedMrp == true) "MRP (LKR) *" else "MRP (LKR)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("grn_mrp"),
                    )
                    OutlinedTextField(
                        value = unitCostText,
                        onValueChange = { unitCostText = it },
                        label = { Text("Unit Cost (LKR)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("grn_unit_cost"),
                    )
                    Button(
                        onClick = {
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
                                lastConfirmedDocNo = null
                                clearLineEntry()
                            }
                        },
                        enabled = selectedItem != null && lineParse.line != null && lineParse.error == null,
                    ) {
                        Text("Add Line")
                    }
                }

                livePreviewDiscrepancy?.let { disc ->
                    val varianceText = disc.varianceQty?.let { " · Variance: ${it.display()}" } ?: ""
                    Text(
                        "Line Preview — Good: ${disc.goodQty.display()}$varianceText · Status: ${disc.kind.name}",
                        color = if (disc.kind == GrnDiscrepancyKind.MATCH) TillColors.issuedText else TillColors.disputedText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                lineParse.error?.let { err ->
                    Text(err, color = TillColors.alertText, fontSize = 12.sp)
                }

                HorizontalDivider()

                // Staged lines list
                Text("GRN Lines (${draftLines.size}):", fontWeight = FontWeight.SemiBold)
                if (draftLines.isEmpty()) {
                    Text(
                        "No lines added yet. Scan or enter SKU details above to add received goods.",
                        color = TillColors.textMuted,
                        fontSize = 12.sp,
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth().background(TillColors.surface).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        draftLines.forEachIndexed { index, draft ->
                            val line = draft.input
                            val disc = GrnCalculations.lineDiscrepancy(line)
                            val expPart = line.expectedQty?.let { "Exp ${it.display()} / " } ?: ""
                            val batchPart = line.batchNo?.let { " · Batch $it" } ?: ""
                            val expiryPart = line.expiryDate?.let { " · Exp $it" } ?: ""
                            val mrpPart = line.printedMrp?.let { " · MRP ${it.plain()}" } ?: ""
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${index + 1}. ${draft.item.skuCode} · ${draft.item.name.en} (${line.uomCode})",
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        "${expPart}Recv ${line.receivedQty.display()} · Dmg ${line.damagedQty.display()} · Good ${disc.goodQty.display()} · Cost ${line.unitCost.plain()}$batchPart$expiryPart$mrpPart",
                                        fontSize = 12.sp,
                                        color = TillColors.textMuted,
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        disc.kind.name,
                                        color = if (disc.kind == GrnDiscrepancyKind.MATCH) TillColors.issuedText else TillColors.disputedText,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                    )
                                    OutlinedButton(onClick = { draftLines.removeAt(index) }) {
                                        Text("Remove")
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }

            // Summary footer + proceed to Review
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = TillColors.surfaceSubtle,
                tonalElevation = 1.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            "Lines: ${summary.lineCount} · Received: ${summary.totalReceivedQty.display()} · Good: ${summary.totalGoodQty.display()} · Damaged: ${summary.totalDamagedQty.display()}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                        Text(
                            "Overall Discrepancy: ${summary.overallDiscrepancy.name} · Net Cost: LKR ${summary.totalNetCost.plain()}",
                            fontSize = 12.sp,
                            color = TillColors.textMuted,
                        )
                    }
                    Button(
                        onClick = { reviewMode = true },
                        enabled = !c.busy && draftLines.isNotEmpty() && headerError == null,
                    ) {
                        Text("Review GRN")
                    }
                }
            }
        } else {
            // Step 2: Review & Confirm
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = TillColors.surfaceSubtle,
                tonalElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "Delivery Note: ${deliveryNoteNo.ifBlank { "(none)" }} · Supplier: ${supplierRef.ifBlank { supplierIdText.ifBlank { "(none)" } }}",
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Lines: ${summary.lineCount} · Total Expected: ${summary.totalExpectedQty.display()} · Total Received: ${summary.totalReceivedQty.display()} · Good: ${summary.totalGoodQty.display()} · Damaged: ${summary.totalDamagedQty.display()}",
                        fontSize = 13.sp,
                    )
                    Text(
                        "Discrepancy Status: ${summary.overallDiscrepancy.name} (${summary.discrepancyLineCount} discrepant lines) · Total Cost: LKR ${summary.totalNetCost.plain()}",
                        color = if (summary.overallDiscrepancy == GrnDiscrepancyKind.MATCH) TillColors.issuedText else TillColors.disputedText,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().background(TillColors.surface).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(draftLines) { index, draft ->
                    val line = draft.input
                    val disc = GrnCalculations.lineDiscrepancy(line)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${index + 1}. ${draft.item.skuCode} · ${draft.item.name.en}", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Recv ${line.receivedQty.display()} · Good ${disc.goodQty.display()} · Dmg ${line.damagedQty.display()} · Cost ${line.unitCost.plain()}" +
                                    (line.batchNo?.let { " · Batch $it" } ?: "") +
                                    (line.expiryDate?.let { " · Exp $it" } ?: "") +
                                    (line.printedMrp?.let { " · MRP ${it.plain()}" } ?: ""),
                                fontSize = 12.sp,
                                color = TillColors.textMuted,
                            )
                        }
                        Text(
                            disc.kind.name,
                            fontWeight = FontWeight.Bold,
                            color = if (disc.kind == GrnDiscrepancyKind.MATCH) TillColors.issuedText else TillColors.disputedText,
                        )
                    }
                    HorizontalDivider()
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { reviewMode = false },
                    enabled = !c.busy,
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Text("Edit Lines")
                }
                Button(
                    onClick = {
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
                    enabled = !c.busy && c.isPrimaryTill && draftLines.isNotEmpty() && headerError == null,
                    modifier = Modifier.weight(2f).height(48.dp),
                ) {
                    Text(if (c.busy) "Confirming GRN…" else "Confirm GRN")
                }
            }
        }
    }
}
