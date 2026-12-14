package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shared light-neutral POS workspace frame used by Shop Management workflow screens (WOF, RPK, XFR, GRN),
 * visually consistent with the approved Shop Management Dashboard and Stock Count (CNT) screen.
 */
@Composable
internal fun ShopScreenWorkspaceShell(
    content: @Composable androidx.compose.foundation.layout.ColumnScope.(maxWidth: Dp) -> Unit,
) {
    val pageScroll = rememberScrollState()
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
                .padding(horizontal = 24.dp, vertical = 8.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            val availableWidth = maxWidth
            Column(
                modifier = Modifier
                    .widthIn(max = 1180.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                content(availableWidth)
            }
        }
    }
}

@Composable
internal fun ShopFeedbackStatusBanner(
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
internal fun ShopScreenHeaderCard(
    title: String,
    docCode: String,
    subtitle: String,
    icon: @Composable (Color) -> Unit,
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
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
                    icon(LightPosPalette.primary)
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
                        text = title,
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 19.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                    )
                    Surface(
                        color = LightPosPalette.pillIndigoBg,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, LightPosPalette.pillIndigoBorder),
                    ) {
                        Text(
                            text = docCode,
                            color = LightPosPalette.secondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = subtitle,
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ShopHeaderContextPill(label = "Shop", value = c.shopName, uiFont = uiFont)
                    ShopHeaderContextPill(label = "Till", value = "Lane $lane · ${c.tillLabel}", uiFont = uiFont)
                    c.operatorName?.let {
                        ShopHeaderContextPill(
                            label = "Operator",
                            value = it,
                            accent = LightPosPalette.primary,
                            uiFont = uiFont,
                        )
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
                    ShopBackArrowIcon(color = if (c.busy) LightPosPalette.disabledText else LightPosPalette.textMain)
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
private fun ShopHeaderContextPill(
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
internal fun ShopSecondaryTillWarningBanner(
    warningText: String,
    detailText: String,
    uiFont: FontFamily,
) {
    Surface(
        color = LightPosPalette.disputedBg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, LightPosPalette.disputedBorder),
        modifier = Modifier.fillMaxWidth(),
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
                    ShopWarningTriangleIcon(color = LightPosPalette.disputedText)
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = warningText,
                    color = LightPosPalette.disputedText,
                    fontFamily = uiFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = detailText,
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
internal fun ShopSectionCard(
    title: String,
    subtitle: String? = null,
    uiFont: FontFamily,
    modifier: Modifier = Modifier,
    cardPadding: Dp = 14.dp,
    contentSpacing: Dp = 9.dp,
    showDivider: Boolean = true,
    trailingHeader: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, LightPosPalette.cardBorder),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(cardPadding),
            verticalArrangement = Arrangement.spacedBy(contentSpacing),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            color = LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 12.sp,
                        )
                    }
                }
                if (trailingHeader != null) {
                    trailingHeader()
                }
            }

            if (showDivider) {
                HorizontalDivider(color = LightPosPalette.divider)
            }

            content()
        }
    }
}

@Composable
internal fun ShopEmptyStatePanel(
    icon: @Composable (Color) -> Unit,
    title: String,
    subtitle: String,
    uiFont: FontFamily,
    minHeight: Dp = 176.dp,
) {
    Surface(
        color = Color(0xFFF8FAFC),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, LightPosPalette.headerBorder),
        modifier = Modifier.fillMaxWidth().heightIn(min = minHeight),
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
                modifier = Modifier.size(46.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    icon(LightPosPalette.primary)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                color = LightPosPalette.textMain,
                fontFamily = uiFont,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun ShopPrimaryActionButton(
    text: String,
    loadingText: String,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    uiFont: FontFamily,
    modifier: Modifier = Modifier,
    height: Dp = 42.dp,
) {
    val gradient = Brush.linearGradient(
        colors = listOf(LightPosPalette.primary, LightPosPalette.primaryMid, LightPosPalette.secondary),
    )

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = Color.Transparent,
        contentColor = if (enabled) Color.White else LightPosPalette.disabledText,
        border = if (enabled) null else BorderStroke(1.dp, LightPosPalette.disabledBorder),
        modifier = modifier
            .height(height)
            .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it },
    ) {
        Box(
            Modifier
                .height(height)
                .then(
                    if (enabled) {
                        Modifier.background(gradient, RoundedCornerShape(10.dp))
                    } else {
                        Modifier.background(LightPosPalette.disabledBg, RoundedCornerShape(10.dp))
                    },
                )
                .padding(horizontal = 20.dp),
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
                }
                Text(
                    text = if (busy) loadingText else text,
                    color = if (enabled) Color.White else LightPosPalette.disabledText,
                    fontFamily = uiFont,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
internal fun ShopRemoveRowButton(
    enabled: Boolean,
    onClick: () -> Unit,
    uiFont: FontFamily,
) {
    OutlinedButton(
        onClick = onClick,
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

@Composable
internal fun shopInputFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = LightPosPalette.primary,
    unfocusedBorderColor = Color(0xFFCBD5E1),
    errorBorderColor = LightPosPalette.alertText,
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color(0xFFFCFDFE),
    disabledContainerColor = Color(0xFFF8FAFC),
    cursorColor = LightPosPalette.primary,
)

@Composable
internal fun ShopWarningTriangleIcon(color: Color) {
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
internal fun ShopBackArrowIcon(color: Color) {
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

@Composable
internal fun ShopWriteOffIcon(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(color, Offset(w * 0.16f, h * 0.22f), Size(w * 0.68f, h * 0.62f), CornerRadius(w * 0.09f), style = s)
        drawLine(color, Offset(w * 0.16f, h * 0.38f), Offset(w * 0.84f, h * 0.38f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.38f, h * 0.52f), Offset(w * 0.62f, h * 0.72f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.62f, h * 0.52f), Offset(w * 0.38f, h * 0.72f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun ShopRepackIcon(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(color, Offset(w * 0.14f, h * 0.34f), Size(w * 0.34f, h * 0.44f), CornerRadius(w * 0.06f), style = s)
        drawRoundRect(color, Offset(w * 0.54f, h * 0.44f), Size(w * 0.32f, h * 0.34f), CornerRadius(w * 0.06f), style = s)
        val arrow = Path().apply {
            moveTo(w * 0.32f, h * 0.24f)
            lineTo(w * 0.70f, h * 0.24f)
            lineTo(w * 0.60f, h * 0.15f)
        }
        drawPath(arrow, color = color, style = s)
        drawLine(color, Offset(w * 0.70f, h * 0.24f), Offset(w * 0.60f, h * 0.33f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun ShopTransferIcon(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(color, Offset(w * 0.16f, h * 0.34f), Offset(w * 0.82f, h * 0.34f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        val topHead = Path().apply {
            moveTo(w * 0.66f, h * 0.20f)
            lineTo(w * 0.84f, h * 0.34f)
            lineTo(w * 0.66f, h * 0.48f)
        }
        drawPath(topHead, color = color, style = s)

        drawLine(color, Offset(w * 0.84f, h * 0.66f), Offset(w * 0.18f, h * 0.66f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        val bottomHead = Path().apply {
            moveTo(w * 0.34f, h * 0.52f)
            lineTo(w * 0.16f, h * 0.66f)
            lineTo(w * 0.34f, h * 0.80f)
        }
        drawPath(bottomHead, color = color, style = s)
    }
}

@Composable
internal fun ShopGrnDeliveryIcon(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(color, Offset(w * 0.12f, h * 0.26f), Size(w * 0.50f, h * 0.42f), CornerRadius(w * 0.06f), style = s)
        val cab = Path().apply {
            moveTo(w * 0.62f, h * 0.38f)
            lineTo(w * 0.78f, h * 0.38f)
            lineTo(w * 0.88f, h * 0.52f)
            lineTo(w * 0.88f, h * 0.68f)
            lineTo(w * 0.62f, h * 0.68f)
            close()
        }
        drawPath(cab, color = color, style = s)
        drawCircle(color, radius = w * 0.085f, center = Offset(w * 0.29f, h * 0.76f), style = s)
        drawCircle(color, radius = w * 0.085f, center = Offset(w * 0.74f, h * 0.76f), style = s)
    }
}
