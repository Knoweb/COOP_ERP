package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.time.Instant
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.session.ZReport
import lk.coopfed.knoweb.till.core.time.Times

/**
 * Screen 07 — Z-Report / Closed Cash Session Summary.
 *
 * Centered light-theme reconciliation summary matching the Co-op ERP Desktop POS design system.
 * Strictly read-only presentation of [TillController.lastZReport]: never alters session math,
 * variance calculations, or print behavior.
 */
@Composable
internal fun ZReportScreen(c: TillController) {
    val z = c.lastZReport ?: return
    val uiFont = rememberPosFontFamily()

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
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            val compactWidth = maxWidth < 580.dp

            Surface(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = Color.White,
                shadowElevation = 10.dp,
                border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (compactWidth) 18.dp else 26.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    ZReportHeaderSection(c = c, z = z, uiFont = uiFont, compact = compactWidth)

                    SalesSummarySection(z = z, uiFont = uiFont, compact = compactWidth)

                    CashReconciliationSection(z = z, uiFont = uiFont)

                    ReconciliationSummarySection(z = z, uiFont = uiFont)

                    ZReportActionsRow(c = c, uiFont = uiFont, compact = compactWidth)

                    ZReportPrintStatusSection(c = c, uiFont = uiFont)
                }
            }
        }
    }
}

@Composable
private fun ZReportHeaderSection(
    c: TillController,
    z: ZReport,
    uiFont: FontFamily,
    compact: Boolean,
) {
    val closedAtText = z.session.closedAt?.let { closedSec ->
        Times.printed(Instant.fromEpochSeconds(closedSec), c.zoneForScreens)
    } ?: z.session.businessDate.toString()
    val registerLabel = c.tillLabel.takeIf { it != "not enrolled" }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CoopLogoMedallion(size = 42.dp, borderWidth = 1.5.dp, shadowElevation = 2.dp)

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Z-Report",
                    color = LightPosPalette.textMain,
                    fontFamily = uiFont,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                )
                Text(
                    text = "Closed session Z-report · ${z.session.businessDate}",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Surface(
                color = LightPosPalette.issuedBg,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, LightPosPalette.issuedBorder),
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(LightPosPalette.issuedText))
                    Text(
                        text = "Session Closed",
                        color = LightPosPalette.issuedText,
                        fontFamily = uiFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        Surface(
            color = Color(0xFFFAF7FA),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (compact) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ZReportMetaCell(label = "CASHIER", value = z.session.operatorName, uiFont = uiFont)
                    if (registerLabel != null) {
                        ZReportMetaCell(label = "REGISTER", value = registerLabel, uiFont = uiFont, mono = true)
                    }
                    ZReportMetaCell(label = "CLOSED", value = closedAtText, uiFont = uiFont, mono = true)
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    ZReportMetaCell(
                        label = "CASHIER",
                        value = z.session.operatorName,
                        uiFont = uiFont,
                        modifier = Modifier.weight(1.0f),
                    )
                    if (registerLabel != null) {
                        ZReportMetaCell(
                            label = "REGISTER",
                            value = registerLabel,
                            uiFont = uiFont,
                            mono = true,
                            modifier = Modifier.weight(1.65f),
                        )
                    }
                    ZReportMetaCell(
                        label = "CLOSED",
                        value = closedAtText,
                        uiFont = uiFont,
                        mono = true,
                        modifier = Modifier.weight(0.95f),
                        alignEnd = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun ZReportMetaCell(
    label: String,
    value: String,
    uiFont: FontFamily,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    alignEnd: Boolean = false,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
    ) {
        Text(
            text = label,
            color = LightPosPalette.textMuted,
            fontFamily = uiFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp,
        )
        Text(
            text = value,
            color = LightPosPalette.textMain,
            fontFamily = if (mono) FontFamily.Monospace else uiFont,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
        )
    }
}

@Composable
private fun SalesSummarySection(
    z: ZReport,
    uiFont: FontFamily,
    compact: Boolean,
) {
    val receiptSubtitle = z.firstReceipt?.let { first ->
        val last = z.lastReceipt
        if (last == null || last == first) first else "$first … $last"
    } ?: "No receipts issued"
    val salesSubtitle = if (z.cashSales < z.grossSales) {
        "Cash: LKR ${z.cashSales.display()}"
    } else {
        "Gross session sales"
    }

    if (compact) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SalesSummaryMetricCard(
                label = "RECEIPTS",
                value = "${z.receiptCount}",
                subtitle = receiptSubtitle,
                uiFont = uiFont,
                accentColor = LightPosPalette.secondary,
                modifier = Modifier.fillMaxWidth(),
            )
            SalesSummaryMetricCard(
                label = "TOTAL SALES",
                value = "LKR ${z.grossSales.display()}",
                subtitle = salesSubtitle,
                uiFont = uiFont,
                accentColor = LightPosPalette.primary,
                modifier = Modifier.fillMaxWidth(),
            )
            SalesSummaryMetricCard(
                label = "OPENING FLOAT",
                value = "LKR ${z.floatAmount.display()}",
                subtitle = "Starting cash float",
                uiFont = uiFont,
                accentColor = LightPosPalette.textMain,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    } else {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SalesSummaryMetricCard(
                label = "RECEIPTS",
                value = "${z.receiptCount}",
                subtitle = receiptSubtitle,
                uiFont = uiFont,
                accentColor = LightPosPalette.secondary,
                modifier = Modifier.weight(0.85f),
            )
            SalesSummaryMetricCard(
                label = "TOTAL SALES",
                value = "LKR ${z.grossSales.display()}",
                subtitle = salesSubtitle,
                uiFont = uiFont,
                accentColor = LightPosPalette.primary,
                modifier = Modifier.weight(1.1f),
            )
            SalesSummaryMetricCard(
                label = "OPENING FLOAT",
                value = "LKR ${z.floatAmount.display()}",
                subtitle = "Starting cash float",
                uiFont = uiFont,
                accentColor = LightPosPalette.textMain,
                modifier = Modifier.weight(1.05f),
            )
        }
    }
}

@Composable
private fun SalesSummaryMetricCard(
    label: String,
    value: String,
    subtitle: String,
    uiFont: FontFamily,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color(0xFFFCFDFE),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        modifier = modifier,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp,
            )
            Text(
                text = value,
                color = accentColor,
                fontFamily = FontFamily.Monospace,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CashReconciliationSection(
    z: ZReport,
    uiFont: FontFamily,
) {
    val variance = z.variance
    val varianceStyle = varianceVisualStyle(variance)

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, LightPosPalette.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "CASH RECONCILIATION",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp,
                )
                Text(
                    text = "All figures in LKR",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            ReconciliationLineRow(
                label = "Opening cash float",
                amount = "LKR ${z.floatAmount.display()}",
                uiFont = uiFont,
            )
            ReconciliationLineRow(
                label = "Cash sales",
                amount = "LKR ${z.cashSales.display()}",
                uiFont = uiFont,
            )
            if (z.cashRepayments > Money.ZERO) {
                ReconciliationLineRow(
                    label = "Khata repayments (cash)",
                    amount = "+ LKR ${z.cashRepayments.display()}",
                    uiFont = uiFont,
                )
            }
            if (z.drops > Money.ZERO) {
                ReconciliationLineRow(
                    label = "Cash drops",
                    amount = "- LKR ${z.drops.display()}",
                    uiFont = uiFont,
                )
            }
            if (z.payouts > Money.ZERO) {
                ReconciliationLineRow(
                    label = "Cash pay-outs",
                    amount = "- LKR ${z.payouts.display()}",
                    uiFont = uiFont,
                )
            }

            HorizontalDivider(color = LightPosPalette.divider)

            ReconciliationLineRow(
                label = "Expected cash",
                amount = "LKR ${z.expectedCash.display()}",
                uiFont = uiFont,
                bold = true,
            )
            ReconciliationLineRow(
                label = "Counted cash",
                amount = z.countedCash?.let { "LKR ${it.display()}" } ?: "-",
                uiFont = uiFont,
                bold = true,
            )

            Surface(
                color = varianceStyle.bg,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, varianceStyle.border),
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Cash variance",
                            color = varianceStyle.fg,
                            fontFamily = uiFont,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Surface(
                            color = Color.White.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, varianceStyle.border),
                        ) {
                            Text(
                                text = varianceStyle.badgeText,
                                color = varianceStyle.fg,
                                fontFamily = uiFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }

                    Text(
                        text = varianceStyle.amountText,
                        color = varianceStyle.fg,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReconciliationLineRow(
    label: String,
    amount: String,
    uiFont: FontFamily,
    bold: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (bold) LightPosPalette.textMain else LightPosPalette.textMuted,
            fontFamily = uiFont,
            fontSize = 13.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
        )
        Text(
            text = amount,
            color = LightPosPalette.textMain,
            fontFamily = FontFamily.Monospace,
            fontSize = if (bold) 13.5.sp else 13.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ReconciliationSummarySection(
    z: ZReport,
    uiFont: FontFamily,
) {
    val variance = z.variance
    val style = varianceVisualStyle(variance)
    val summaryText = when {
        variance == null -> "Counted cash total was not recorded on this session."
        variance.cents == 0L ->
            "Drawer reconciled: counted cash matches expected cash (LKR ${z.expectedCash.display()})."
        variance.cents < 0L ->
            "Expected cash (LKR ${z.expectedCash.display()}) and counted cash " +
                "(LKR ${z.countedCash?.display() ?: "-"}) differ: drawer is short by LKR ${(-variance).display()}."
        else ->
            "Expected cash (LKR ${z.expectedCash.display()}) and counted cash " +
                "(LKR ${z.countedCash?.display() ?: "-"}) differ: drawer is over by LKR ${variance.display()}."
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            color = style.bg,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, style.border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(style.dot))
                Text(
                    text = summaryText,
                    color = style.fg,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 17.sp,
                )
            }
        }

        if (z.refusedFacts > 0) {
            Surface(
                color = LightPosPalette.disputedBg,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, LightPosPalette.disputedBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFD97706)))
                    Text(
                        text = "${z.refusedFacts} session record(s) require office review; sales and drawer cash are included in this report.",
                        color = LightPosPalette.disputedText,
                        fontFamily = uiFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ZReportActionsRow(
    c: TillController,
    uiFont: FontFamily,
    compact: Boolean,
) {
    val ctaGradient = Brush.linearGradient(
        colors = listOf(LightPosPalette.primary, LightPosPalette.primaryMid, LightPosPalette.secondary),
    )

    val printAgainButton: @Composable (Modifier) -> Unit = { mod ->
        OutlinedButton(
            onClick = { c.reprintZReport() },
            enabled = !c.busy,
            shape = RoundedCornerShape(11.dp),
            border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color.White,
                contentColor = LightPosPalette.textMain,
                disabledContainerColor = Color(0xFFF8FAFC),
                disabledContentColor = LightPosPalette.disabledText,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
            modifier = mod
                .height(42.dp)
                .let { if (!c.busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PrinterStrokeIcon(
                    color = if (c.busy) LightPosPalette.disabledText else LightPosPalette.primary,
                    iconSize = 16.dp,
                )
                Text(
                    text = "Print again",
                    fontFamily = uiFont,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    val doneButton: @Composable (Modifier) -> Unit = { mod ->
        val enabled = !c.busy
        Button(
            onClick = { c.afterZReport() },
            enabled = enabled,
            shape = RoundedCornerShape(11.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                contentColor = Color.White,
                disabledContentColor = LightPosPalette.disabledText,
            ),
            border = if (enabled) null else BorderStroke(1.dp, LightPosPalette.disabledBorder),
            contentPadding = PaddingValues(0.dp),
            modifier = mod
                .height(42.dp)
                .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (enabled) {
                            Modifier.background(ctaGradient, RoundedCornerShape(11.dp))
                        } else {
                            Modifier.background(LightPosPalette.disabledBg, RoundedCornerShape(11.dp))
                        },
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CheckStrokeIcon(color = if (enabled) Color.White else LightPosPalette.disabledText)
                    Text(
                        text = "Done",
                        color = if (enabled) Color.White else LightPosPalette.disabledText,
                        fontFamily = uiFont,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }

    if (compact) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            doneButton(Modifier.fillMaxWidth())
            printAgainButton(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            printAgainButton(Modifier.weight(1f))
            doneButton(Modifier.weight(1.35f))
        }
    }
}

@Composable
private fun ZReportPrintStatusSection(
    c: TillController,
    uiFont: FontFamily,
) {
    val msg = c.message ?: return
    if (c.messageIsError) {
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
                    text = msg,
                    color = LightPosPalette.alertText,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        return
    }

    val printPath = extractPrintedDestination(msg) ?: return
    Surface(
        color = Color(0xFFF8FAFC),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, LightPosPalette.headerBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrinterStrokeIcon(color = LightPosPalette.textMuted, iconSize = 14.dp)
            Text(
                text = "Print copy saved",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = printPath,
                color = LightPosPalette.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private data class VarianceVisualStyle(
    val amountText: String,
    val badgeText: String,
    val fg: Color,
    val bg: Color,
    val border: Color,
    val dot: Color,
)

private fun varianceVisualStyle(variance: Money?): VarianceVisualStyle = when {
    variance == null -> VarianceVisualStyle(
        amountText = "-",
        badgeText = "Not Counted",
        fg = LightPosPalette.textMuted,
        bg = Color(0xFFF8FAFC),
        border = LightPosPalette.headerBorder,
        dot = Color(0xFF94A3B8),
    )
    variance.cents == 0L -> VarianceVisualStyle(
        amountText = "LKR ${variance.display()}",
        badgeText = "Exact Match",
        fg = LightPosPalette.issuedText,
        bg = LightPosPalette.issuedBg,
        border = LightPosPalette.issuedBorder,
        dot = Color(0xFF16A34A),
    )
    variance.cents < 0L -> VarianceVisualStyle(
        amountText = "LKR ${variance.display()}",
        badgeText = "Cash Shortage",
        fg = LightPosPalette.alertText,
        bg = LightPosPalette.alertBg,
        border = LightPosPalette.alertBorder,
        dot = LightPosPalette.alertText,
    )
    else -> VarianceVisualStyle(
        amountText = "LKR +${variance.display()}",
        badgeText = "Cash Overage",
        fg = LightPosPalette.disputedText,
        bg = LightPosPalette.disputedBg,
        border = LightPosPalette.disputedBorder,
        dot = Color(0xFFD97706),
    )
}

internal fun extractPrintedDestination(message: String?): String? {
    val raw = message ?: return null
    val marker = "printed to "
    val idx = raw.lastIndexOf(marker)
    if (idx < 0) return null
    return raw.substring(idx + marker.length).trim().takeIf { it.isNotEmpty() }
}
