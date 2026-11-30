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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.money.Qty
import lk.coopfed.knoweb.till.core.shop.RepackOperationInput
import lk.coopfed.knoweb.till.core.shop.StockCountLineInput
import lk.coopfed.knoweb.till.core.shop.StockCountOperationInput
import lk.coopfed.knoweb.till.core.shop.StockTransferOperationInput
import lk.coopfed.knoweb.till.core.shop.TransferLineInput
import lk.coopfed.knoweb.till.core.shop.WriteOffLineInput
import lk.coopfed.knoweb.till.core.shop.WriteOffOperationInput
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
                description = "Offline GRN receiving workflow (TILL-SHOP-02)",
                modifier = Modifier.weight(1f),
                enabled = false,
                onClick = { /* TILL-SHOP-02 */ },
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
