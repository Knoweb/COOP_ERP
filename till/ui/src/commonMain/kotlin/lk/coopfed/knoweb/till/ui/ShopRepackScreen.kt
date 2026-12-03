package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lk.coopfed.knoweb.till.core.money.Qty
import lk.coopfed.knoweb.till.core.shop.RepackOperationInput

/**
 * Execute Repack (RPK) screen (Doc 25A §8, doc 26 §3.7) styled to match the Co-op ERP
 * Stock Count (CNT) workspace, grouping Recipe, Input Stock, and Output Product alongside a
 * structured summary while preserving UUID defaults, quantity validation, and Secondary Till guards.
 */
@Composable
fun ShopRepackScreen(c: TillController) {
    val uiFont = rememberPosFontFamily()

    var recipeId by remember { mutableStateOf("0190f0de-0000-7000-8000-000000000777") }
    var inputLotId by remember { mutableStateOf("0190f0de-0000-7000-8000-000000000301") }
    var outputSkuId by remember { mutableStateOf("0190f0de-0000-7000-8000-000000000105") }
    var outputUom by remember { mutableStateOf("PK") }
    var actualOutputQty by remember { mutableStateOf("10") }

    val parsedQty = remember(actualOutputQty) { runCatching { Qty.parse(actualOutputQty.trim()) }.getOrNull() }
    val isQtyPositive = parsedQty != null && parsedQty.milli > 0
    val isQtyError = actualOutputQty.isNotBlank() && !isQtyPositive
    val qtyErrorMessage = when {
        actualOutputQty.isBlank() -> null
        parsedQty == null -> "Quantity must be a valid number"
        parsedQty.milli <= 0 -> "Quantity must be greater than zero"
        else -> null
    }

    val matchedOutputItem = remember(outputSkuId, c.catalogue.items) {
        val trimmed = outputSkuId.trim()
        c.catalogue.items.firstOrNull { it.skuId == trimmed || it.skuCode == trimmed }
    }

    val canExecute = !c.busy &&
        recipeId.isNotBlank() &&
        inputLotId.isNotBlank() &&
        outputSkuId.isNotBlank() &&
        isQtyPositive &&
        c.isPrimaryTill

    val submitRepack = {
        if (parsedQty != null && parsedQty.milli > 0 && canExecute) {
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
    }

    ShopScreenWorkspaceShell { maxWidth ->
        val wideDesktop = maxWidth >= 900.dp

        ShopFeedbackStatusBanner(c = c, uiFont = uiFont)

        ShopScreenHeaderCard(
            title = "Stock Repack",
            docCode = "RPK",
            subtitle = "Convert bulk input lots into packed output stock using an authorized recipe.",
            icon = { color -> ShopRepackIcon(color) },
            c = c,
            uiFont = uiFont,
            onBack = { c.backToShopMgmtHome() },
        )

        if (!c.isPrimaryTill) {
            ShopSecondaryTillWarningBanner(
                warningText = "Warning: This is a secondary till. Repack operations cannot be issued on this device.",
                detailText = "Lane ${c.primaryTillPosition ?: 2} is not the Primary Till. Repack documents (RPK) can only be issued from the Primary Till.",
                uiFont = uiFont,
            )
        }

        if (wideDesktop) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("repackWorkspaceWide"),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(0.58f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RepackRecipeAndInputCard(
                        recipeId = recipeId,
                        onRecipeIdChange = { recipeId = it },
                        inputLotId = inputLotId,
                        onInputLotIdChange = { inputLotId = it },
                        enabled = !c.busy,
                        uiFont = uiFont,
                    )

                    RepackOutputProductCard(
                        outputSkuId = outputSkuId,
                        onOutputSkuIdChange = { outputSkuId = it },
                        outputUom = outputUom,
                        onOutputUomChange = { outputUom = it },
                        actualOutputQty = actualOutputQty,
                        onActualOutputQtyChange = { actualOutputQty = it },
                        isQtyError = isQtyError,
                        qtyErrorMessage = qtyErrorMessage,
                        matchedItemLabel = matchedOutputItem?.let { "${it.skuCode} · ${it.name.en}" },
                        enabled = !c.busy,
                        uiFont = uiFont,
                    )
                }

                Box(Modifier.weight(0.42f)) {
                    RepackSummaryCard(
                        c = c,
                        recipeId = recipeId,
                        inputLotId = inputLotId,
                        outputSkuId = outputSkuId,
                        matchedItemLabel = matchedOutputItem?.let { "${it.skuCode} · ${it.name.en}" },
                        outputUom = outputUom,
                        parsedQty = parsedQty.takeIf { isQtyPositive },
                        qtyErrorMessage = qtyErrorMessage,
                        canExecute = canExecute,
                        onExecute = submitRepack,
                        uiFont = uiFont,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("repackWorkspaceStacked"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RepackRecipeAndInputCard(
                    recipeId = recipeId,
                    onRecipeIdChange = { recipeId = it },
                    inputLotId = inputLotId,
                    onInputLotIdChange = { inputLotId = it },
                    enabled = !c.busy,
                    uiFont = uiFont,
                )

                RepackOutputProductCard(
                    outputSkuId = outputSkuId,
                    onOutputSkuIdChange = { outputSkuId = it },
                    outputUom = outputUom,
                    onOutputUomChange = { outputUom = it },
                    actualOutputQty = actualOutputQty,
                    onActualOutputQtyChange = { actualOutputQty = it },
                    isQtyError = isQtyError,
                    qtyErrorMessage = qtyErrorMessage,
                    matchedItemLabel = matchedOutputItem?.let { "${it.skuCode} · ${it.name.en}" },
                    enabled = !c.busy,
                    uiFont = uiFont,
                )

                RepackSummaryCard(
                    c = c,
                    recipeId = recipeId,
                    inputLotId = inputLotId,
                    outputSkuId = outputSkuId,
                    matchedItemLabel = matchedOutputItem?.let { "${it.skuCode} · ${it.name.en}" },
                    outputUom = outputUom,
                    parsedQty = parsedQty.takeIf { isQtyPositive },
                    qtyErrorMessage = qtyErrorMessage,
                    canExecute = canExecute,
                    onExecute = submitRepack,
                    uiFont = uiFont,
                )
            }
        }
    }
}

@Composable
private fun RepackRecipeAndInputCard(
    recipeId: String,
    onRecipeIdChange: (String) -> Unit,
    inputLotId: String,
    onInputLotIdChange: (String) -> Unit,
    enabled: Boolean,
    uiFont: FontFamily,
) {
    ShopSectionCard(
        title = "Repack Recipe & Input Stock",
        uiFont = uiFont,
        cardPadding = 12.dp,
        contentSpacing = 6.dp,
        showDivider = false,
    ) {
        OutlinedTextField(
            value = recipeId,
            onValueChange = onRecipeIdChange,
            label = {
                Text(
                    text = "Recipe ID",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                )
            },
            singleLine = true,
            enabled = enabled,
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = LightPosPalette.textMain,
            ),
            shape = RoundedCornerShape(11.dp),
            colors = shopInputFieldColors(),
            modifier = Modifier.fillMaxWidth().testTag("repack_recipe_id"),
        )

        OutlinedTextField(
            value = inputLotId,
            onValueChange = onInputLotIdChange,
            label = {
                Text(
                    text = "Input Lot ID",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                )
            },
            singleLine = true,
            enabled = enabled,
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = LightPosPalette.textMain,
            ),
            shape = RoundedCornerShape(11.dp),
            colors = shopInputFieldColors(),
            modifier = Modifier.fillMaxWidth().testTag("repack_input_lot_id"),
        )
    }
}

@Composable
private fun RepackOutputProductCard(
    outputSkuId: String,
    onOutputSkuIdChange: (String) -> Unit,
    outputUom: String,
    onOutputUomChange: (String) -> Unit,
    actualOutputQty: String,
    onActualOutputQtyChange: (String) -> Unit,
    isQtyError: Boolean,
    qtyErrorMessage: String?,
    matchedItemLabel: String?,
    enabled: Boolean,
    uiFont: FontFamily,
) {
    ShopSectionCard(
        title = "Output Product",
        uiFont = uiFont,
        cardPadding = 12.dp,
        contentSpacing = 6.dp,
        showDivider = false,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = outputSkuId,
                onValueChange = onOutputSkuIdChange,
                label = {
                    Text(
                        text = "Output SKU ID",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 12.sp,
                    )
                },
                singleLine = true,
                enabled = enabled,
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = LightPosPalette.textMain,
                ),
                shape = RoundedCornerShape(11.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(2f).testTag("repack_output_sku_id"),
            )

            OutlinedTextField(
                value = outputUom,
                onValueChange = onOutputUomChange,
                label = {
                    Text(
                        text = "Output UOM",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 12.sp,
                    )
                },
                singleLine = true,
                enabled = enabled,
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = LightPosPalette.textMain,
                ),
                shape = RoundedCornerShape(11.dp),
                colors = shopInputFieldColors(),
                modifier = Modifier.weight(0.85f).testTag("repack_output_uom"),
            )
        }

        if (matchedItemLabel != null) {
            Surface(
                color = LightPosPalette.issuedBg,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, LightPosPalette.issuedBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Matched SKU: $matchedItemLabel",
                    color = LightPosPalette.issuedText,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        OutlinedTextField(
            value = actualOutputQty,
            onValueChange = onActualOutputQtyChange,
            label = {
                Text(
                    text = "Actual Output Quantity",
                    color = if (isQtyError) LightPosPalette.alertText else LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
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
                        text = outputUom.trim().ifBlank { "UOM" },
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
            isError = isQtyError,
            supportingText = if (qtyErrorMessage != null) {
                {
                    Text(
                        text = qtyErrorMessage,
                        color = LightPosPalette.alertText,
                        fontFamily = uiFont,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = LightPosPalette.textMain,
            ),
            shape = RoundedCornerShape(11.dp),
            colors = shopInputFieldColors(),
            modifier = Modifier.fillMaxWidth().testTag("repack_output_qty"),
        )
    }
}

@Composable
private fun RepackSummaryCard(
    c: TillController,
    recipeId: String,
    inputLotId: String,
    outputSkuId: String,
    matchedItemLabel: String?,
    outputUom: String,
    parsedQty: Qty?,
    qtyErrorMessage: String?,
    canExecute: Boolean,
    onExecute: () -> Unit,
    uiFont: FontFamily,
) {
    val readinessMessage = when {
        !c.isPrimaryTill -> "Execution disabled: Secondary tills cannot issue RPK documents."
        qtyErrorMessage != null -> "Output quantity validation failed — review the highlighted field."
        parsedQty == null -> "Enter a valid positive output quantity to continue."
        recipeId.isBlank() || inputLotId.isBlank() || outputSkuId.isBlank() ->
            "Recipe ID, Input Lot ID, and Output SKU ID are required."
        else -> "Ready to record offline RPK lot transformation for ${c.shopName}."
    }

    ShopSectionCard(
        title = "Repack Summary",
        uiFont = uiFont,
        cardPadding = 12.dp,
        contentSpacing = 7.dp,
        showDivider = false,
        trailingHeader = {
            Surface(
                color = if (c.isPrimaryTill) LightPosPalette.issuedBg else LightPosPalette.disputedBg,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    1.dp,
                    if (c.isPrimaryTill) LightPosPalette.issuedBorder else LightPosPalette.disputedBorder,
                ),
            ) {
                Text(
                    text = if (c.isPrimaryTill) "Primary Till" else "Secondary Till",
                    color = if (c.isPrimaryTill) LightPosPalette.issuedText else LightPosPalette.disputedText,
                    fontFamily = uiFont,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        },
    ) {
        Surface(
            color = Color(0xFFF8FAFC),
            shape = RoundedCornerShape(11.dp),
            border = BorderStroke(1.dp, LightPosPalette.headerBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                RepackSummaryRow(
                    label = "Recipe ID",
                    value = recipeId.trim().ifBlank { "—" },
                    mono = true,
                    uiFont = uiFont,
                )
                HorizontalDivider(color = LightPosPalette.divider)
                RepackSummaryRow(
                    label = "Input Lot ID",
                    value = inputLotId.trim().ifBlank { "—" },
                    mono = true,
                    uiFont = uiFont,
                )
                HorizontalDivider(color = LightPosPalette.divider)
                RepackSummaryRow(
                    label = "Output SKU ID",
                    value = matchedItemLabel ?: outputSkuId.trim().ifBlank { "—" },
                    mono = matchedItemLabel == null,
                    uiFont = uiFont,
                )
                HorizontalDivider(color = LightPosPalette.divider)
                RepackSummaryRow(
                    label = "Measured Output",
                    value = if (parsedQty != null) {
                        "${parsedQty.display()} ${outputUom.trim().ifBlank { "UOM" }}"
                    } else {
                        "—"
                    },
                    mono = true,
                    valueColor = if (parsedQty != null) LightPosPalette.primary else LightPosPalette.textMuted,
                    uiFont = uiFont,
                )
            }
        }

        Surface(
            color = if (!c.isPrimaryTill || qtyErrorMessage != null) LightPosPalette.disputedBg else Color(0xFFF8FAFC),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(
                1.dp,
                if (!c.isPrimaryTill || qtyErrorMessage != null) LightPosPalette.disputedBorder else LightPosPalette.headerBorder,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = readinessMessage,
                color = if (!c.isPrimaryTill || qtyErrorMessage != null) {
                    LightPosPalette.disputedText
                } else {
                    LightPosPalette.textMuted
                },
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                fontWeight = if (!c.isPrimaryTill || qtyErrorMessage != null) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }

        ShopPrimaryActionButton(
            text = "Execute Repack",
            loadingText = "Executing Repack…",
            busy = c.busy,
            enabled = canExecute,
            onClick = onExecute,
            uiFont = uiFont,
            modifier = Modifier.fillMaxWidth().testTag("repack_submit_button"),
            height = 40.dp,
        )
    }
}

@Composable
private fun RepackSummaryRow(
    label: String,
    value: String,
    mono: Boolean,
    uiFont: FontFamily,
    valueColor: Color = LightPosPalette.textMain,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            color = LightPosPalette.textMuted,
            fontFamily = uiFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = value,
            color = valueColor,
            fontFamily = if (mono) FontFamily.Monospace else uiFont,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
