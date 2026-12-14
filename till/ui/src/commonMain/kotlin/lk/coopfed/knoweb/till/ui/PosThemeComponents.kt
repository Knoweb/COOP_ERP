package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lk.coopfed.knoweb.till.ui.generated.resources.Res
import lk.coopfed.knoweb.till.ui.generated.resources.coop_logo
import lk.coopfed.knoweb.till.ui.generated.resources.noto_sans_bold
import lk.coopfed.knoweb.till.ui.generated.resources.noto_sans_regular
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.painterResource

/**
 * Shared light-theme Desktop POS palette aligned with COOP ERP brand tokens.
 */
internal object LightPosPalette {
    val primary = Color(0xFF8E0E5B)
    val primaryMid = Color(0xFFA31068)
    val secondary = Color(0xFF2E3192)

    val canvasStart = Color(0xFFF3F6FB)
    val canvasEnd = Color(0xFFF8F4FA)
    val glowRose = Color(0xFFFCE7F3)
    val glowIndigo = Color(0xFFE0E7FF)
    val glowSky = Color(0xFFE0F2FE)

    val headerBg = Color(0xF5FFFFFF)
    val headerBorder = Color(0xFFE2E8F0)

    val sideTileStart = Color(0xFFFBF1F7)
    val sideTileEnd = Color(0xFFEDF1FB)
    val formTileStart = Color(0xFFF7F5FA)
    val formTileEnd = Color(0xFFF2F5FA)
    val cardBorder = Color(0xFFE2D9E8)
    val divider = Color(0xFFE6E1EC)

    val textMain = Color(0xFF0F172A)
    val labelText = Color(0xFF1E293B)
    val textMuted = Color(0xFF64748B)
    val placeholderText = Color(0xFF94A3B8)
    val inputBg = Color(0xFFFFFFFF)
    val inputBorder = Color(0x478E0E5B)

    val pillBlushBg = Color(0xFFFDF2F8)
    val pillBlushBorder = Color(0xFFF5CFE3)
    val pillIndigoBg = Color(0xFFEEF2FF)
    val pillIndigoBorder = Color(0xFFC7D2FE)
    val issuedText = Color(0xFF15803D)
    val issuedBg = Color(0xFFDCFCE7)
    val issuedBorder = Color(0xFF86EFAC)
    val disputedText = Color(0xFFB45309)
    val disputedBg = Color(0xFFFEF3C7)
    val disputedBorder = Color(0xFFFCD34D)
    val alertText = Color(0xFFDC2626)
    val alertBg = Color(0xFFFEF2F2)
    val alertBorder = Color(0xFFFCA5A5)
    val disabledBg = Color(0xFFE2E8F0)
    val disabledBorder = Color(0xFFCBD5E1)
    val disabledText = Color(0xFF64748B)
}

internal data class LightPillStyle(
    val label: String,
    val fg: Color,
    val bg: Color,
    val border: Color,
    val dot: Color,
)

@Composable
internal fun rememberPosFontFamily(): FontFamily {
    val regular = Font(Res.font.noto_sans_regular, FontWeight.Normal)
    val medium = Font(Res.font.noto_sans_regular, FontWeight.Medium)
    val semiBold = Font(Res.font.noto_sans_bold, FontWeight.SemiBold)
    val bold = Font(Res.font.noto_sans_bold, FontWeight.Bold)
    val extraBold = Font(Res.font.noto_sans_bold, FontWeight.ExtraBold)
    return remember(regular, bold) { FontFamily(regular, medium, semiBold, bold, extraBold) }
}

@Composable
internal fun LightPastelBlurBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val span = maxOf(w, h)

        drawCircle(
            brush = Brush.radialGradient(
                0.0f to LightPosPalette.glowIndigo.copy(alpha = 0.85f),
                0.45f to LightPosPalette.glowIndigo.copy(alpha = 0.35f),
                1.0f to Color.Transparent,
                center = Offset(w * 0.14f, h * 0.20f),
                radius = span * 0.55f,
            ),
            radius = span * 0.55f,
            center = Offset(w * 0.14f, h * 0.20f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                0.0f to LightPosPalette.glowRose.copy(alpha = 0.88f),
                0.48f to LightPosPalette.glowRose.copy(alpha = 0.38f),
                1.0f to Color.Transparent,
                center = Offset(w * 0.86f, h * 0.82f),
                radius = span * 0.56f,
            ),
            radius = span * 0.56f,
            center = Offset(w * 0.86f, h * 0.82f),
        )

        drawCircle(
            brush = Brush.radialGradient(
                0.0f to LightPosPalette.glowSky.copy(alpha = 0.72f),
                0.50f to LightPosPalette.glowSky.copy(alpha = 0.24f),
                1.0f to Color.Transparent,
                center = Offset(w * 0.84f, h * 0.22f),
                radius = span * 0.45f,
            ),
            radius = span * 0.45f,
            center = Offset(w * 0.84f, h * 0.22f),
        )
    }
}

@Composable
internal fun LightPosHeaderShell(
    leftContent: @Composable () -> Unit,
    rightContent: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(3.dp).background(
                Brush.horizontalGradient(
                    colors = listOf(LightPosPalette.primary, LightPosPalette.primaryMid, LightPosPalette.secondary),
                ),
            ),
        )
        Surface(
            color = LightPosPalette.headerBg,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 12.dp)) {
                val wide = maxWidth >= 700.dp
                if (wide) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        leftContent()
                        rightContent()
                    }
                } else {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        leftContent()
                        rightContent()
                    }
                }
            }
        }
        HorizontalDivider(color = LightPosPalette.headerBorder)
    }
}

@Composable
internal fun CoopLogoMedallion(size: Dp, borderWidth: Dp = 1.5.dp, shadowElevation: Dp = 3.dp) {
    Surface(
        shape = CircleShape,
        color = Color.White,
        shadowElevation = shadowElevation,
        border = BorderStroke(borderWidth, LightPosPalette.pillBlushBorder),
        modifier = Modifier.size(size),
    ) {
        Image(
            painter = painterResource(Res.drawable.coop_logo),
            contentDescription = "Co-op ERP logo",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().padding(1.5.dp).clip(CircleShape),
        )
    }
}

@Composable
internal fun LightStatusPill(
    uiFont: FontFamily,
    text: String,
    textColor: Color,
    bgColor: Color,
    borderColor: Color,
    dotColor: Color,
) {
    Surface(
        color = bgColor,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
            Text(
                text = text,
                color = textColor,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
internal fun syncPillStyle(c: TillController): Pair<String, LightPillStyle> {
    val s = c.status
    val style = when (s.online) {
        true -> LightPillStyle(
            "Online",
            LightPosPalette.issuedText,
            LightPosPalette.issuedBg,
            LightPosPalette.issuedBorder,
            Color(0xFF16A34A),
        )
        false -> LightPillStyle(
            "Offline",
            LightPosPalette.disputedText,
            LightPosPalette.disputedBg,
            LightPosPalette.disputedBorder,
            Color(0xFFD97706),
        )
        null -> LightPillStyle(
            "Not synced yet",
            LightPosPalette.textMuted,
            Color(0xFFF8FAFC),
            LightPosPalette.headerBorder,
            Color(0xFF94A3B8),
        )
    }
    return "${style.label} · ${s.pendingFacts} to upload · snapshot v${s.snapshotVersion}" to style
}

@Composable
internal fun CoopGradientCtaButton(
    text: String,
    enabled: Boolean,
    busy: Boolean,
    uiFont: FontFamily,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    val ctaGradient = Brush.linearGradient(
        colors = listOf(LightPosPalette.primary, LightPosPalette.primaryMid, LightPosPalette.secondary),
    )
    Button(
        onClick = onClick,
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
        modifier = modifier
            .heightIn(min = 50.dp)
            .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .then(
                    if (enabled) {
                        Modifier.background(ctaGradient, RoundedCornerShape(11.dp))
                    } else {
                        Modifier.background(LightPosPalette.disabledBg, RoundedCornerShape(11.dp))
                    },
                )
                .padding(horizontal = 20.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = LightPosPalette.disabledText,
                        strokeWidth = 2.dp,
                    )
                }
                Text(
                    text = text,
                    fontFamily = uiFont,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (enabled) Color.White else LightPosPalette.disabledText,
                )
                if (!busy) {
                    ArrowStrokeIcon(
                        color = if (enabled) Color.White else LightPosPalette.disabledText,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ServerStrokeIcon(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(color, radius = w * 0.38f, center = Offset(w / 2f, h / 2f), style = stroke)
        drawOval(color, topLeft = Offset(w * 0.32f, h * 0.12f), size = Size(w * 0.36f, h * 0.76f), style = stroke)
        drawLine(color, Offset(w * 0.14f, h * 0.50f), Offset(w * 0.86f, h * 0.50f), strokeWidth = w * 0.095f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun DeviceStrokeIcon(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.14f, h * 0.18f),
            size = Size(w * 0.72f, h * 0.48f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = stroke,
        )
        drawLine(color, Offset(w * 0.34f, h * 0.82f), Offset(w * 0.66f, h * 0.82f), strokeWidth = w * 0.095f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.50f, h * 0.66f), Offset(w * 0.50f, h * 0.82f), strokeWidth = w * 0.095f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun KeyStrokeIcon(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(color, radius = w * 0.18f, center = Offset(w * 0.32f, h * 0.56f), style = stroke)
        drawLine(color, Offset(w * 0.46f, h * 0.46f), Offset(w * 0.84f, h * 0.24f), strokeWidth = w * 0.095f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.72f, h * 0.31f), Offset(w * 0.79f, h * 0.43f), strokeWidth = w * 0.095f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.84f, h * 0.24f), Offset(w * 0.90f, h * 0.35f), strokeWidth = w * 0.095f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun SerialStrokeIcon(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val s = w * 0.085f
        listOf(0.18f to 1.1f, 0.34f to 0.8f, 0.50f to 1.3f, 0.68f to 0.8f, 0.82f to 1.1f).forEach { (x, mult) ->
            drawLine(color, Offset(w * x, h * 0.26f), Offset(w * x, h * 0.74f), strokeWidth = s * mult, cap = StrokeCap.Round)
        }
    }
}

@Composable
internal fun SearchStrokeIcon(color: Color) {
    Canvas(Modifier.size(17.dp)) {
        val w = size.width
        val h = size.height
        val s = w * 0.10f
        drawCircle(color, radius = w * 0.30f, center = Offset(w * 0.43f, h * 0.43f), style = Stroke(width = s))
        drawLine(color, Offset(w * 0.65f, h * 0.65f), Offset(w * 0.86f, h * 0.86f), strokeWidth = s, cap = StrokeCap.Round)
    }
}

@Composable
internal fun LockStrokeIcon(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.20f, h * 0.44f),
            size = Size(w * 0.60f, h * 0.42f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = stroke,
        )
        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.31f, h * 0.16f),
            size = Size(w * 0.38f, h * 0.50f),
            style = stroke,
        )
    }
}

@Composable
internal fun CheckStrokeIcon(color: Color) {
    Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w * 0.20f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.74f)
            lineTo(w * 0.82f, h * 0.28f)
        }
        drawPath(p, color = color, style = Stroke(width = w * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun ArrowStrokeIcon(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val s = w * 0.11f
        drawLine(color, Offset(w * 0.18f, h * 0.50f), Offset(w * 0.80f, h * 0.50f), strokeWidth = s, cap = StrokeCap.Round)
        val head = Path().apply {
            moveTo(w * 0.54f, h * 0.24f)
            lineTo(w * 0.80f, h * 0.50f)
            lineTo(w * 0.54f, h * 0.76f)
        }
        drawPath(head, color = color, style = Stroke(width = s, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun CashRegisterStrokeIcon(color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Top display screen
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.24f, h * 0.14f),
            size = Size(w * 0.52f, h * 0.28f),
            cornerRadius = CornerRadius(w * 0.07f, w * 0.07f),
            style = stroke,
        )
        // Neck & main till body
        drawLine(color, Offset(w * 0.50f, h * 0.42f), Offset(w * 0.50f, h * 0.52f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
        // Cash drawer base
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.12f, h * 0.52f),
            size = Size(w * 0.76f, h * 0.34f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
            style = stroke,
        )
        // Drawer handle slot
        drawLine(color, Offset(w * 0.36f, h * 0.69f), Offset(w * 0.64f, h * 0.69f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun UserStrokeIcon(color: Color) {
    Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.105f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(color, radius = w * 0.18f, center = Offset(w * 0.50f, h * 0.32f), style = stroke)
        drawArc(
            color = color,
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.56f),
            size = Size(w * 0.60f, h * 0.48f),
            style = stroke,
        )
    }
}

@Composable
internal fun BasketStrokeIcon(color: Color, iconSize: Dp = 20.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Basket trapezoid body
        val body = Path().apply {
            moveTo(w * 0.14f, h * 0.40f)
            lineTo(w * 0.86f, h * 0.40f)
            lineTo(w * 0.76f, h * 0.84f)
            lineTo(w * 0.24f, h * 0.84f)
            close()
        }
        drawPath(body, color = color, style = stroke)
        // Handles
        drawLine(color, Offset(w * 0.36f, h * 0.18f), Offset(w * 0.24f, h * 0.40f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.64f, h * 0.18f), Offset(w * 0.76f, h * 0.40f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
        // Ribs
        drawLine(color, Offset(w * 0.40f, h * 0.54f), Offset(w * 0.42f, h * 0.72f), strokeWidth = w * 0.075f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.60f, h * 0.54f), Offset(w * 0.58f, h * 0.72f), strokeWidth = w * 0.075f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun CashNoteStrokeIcon(color: Color, iconSize: Dp = 18.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.10f, h * 0.24f),
            size = Size(w * 0.80f, h * 0.52f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
            style = stroke,
        )
        drawCircle(color, radius = w * 0.13f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
        drawLine(color, Offset(w * 0.22f, h * 0.50f), Offset(w * 0.24f, h * 0.50f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.76f, h * 0.50f), Offset(w * 0.78f, h * 0.50f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun CardStrokeIcon(color: Color, iconSize: Dp = 18.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.10f, h * 0.22f),
            size = Size(w * 0.80f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.09f, w * 0.09f),
            style = stroke,
        )
        drawLine(color, Offset(w * 0.12f, h * 0.41f), Offset(w * 0.88f, h * 0.41f), strokeWidth = w * 0.10f)
        drawLine(color, Offset(w * 0.22f, h * 0.62f), Offset(w * 0.44f, h * 0.62f), strokeWidth = w * 0.095f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun WalletStrokeIcon(color: Color, iconSize: Dp = 18.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.12f, h * 0.24f),
            size = Size(w * 0.76f, h * 0.54f),
            cornerRadius = CornerRadius(w * 0.09f, w * 0.09f),
            style = stroke,
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.58f, h * 0.42f),
            size = Size(w * 0.30f, h * 0.18f),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
            style = stroke,
        )
        drawCircle(color, radius = w * 0.045f, center = Offset(w * 0.68f, h * 0.51f))
    }
}

@Composable
internal fun QrStrokeIcon(color: Color, iconSize: Dp = 18.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(color, Offset(w * 0.14f, h * 0.14f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.04f), style = stroke)
        drawRoundRect(color, Offset(w * 0.58f, h * 0.14f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.04f), style = stroke)
        drawRoundRect(color, Offset(w * 0.14f, h * 0.58f), Size(w * 0.28f, h * 0.28f), CornerRadius(w * 0.04f), style = stroke)
        drawLine(color, Offset(w * 0.58f, h * 0.58f), Offset(w * 0.72f, h * 0.58f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.84f, h * 0.58f), Offset(w * 0.84f, h * 0.84f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.58f, h * 0.84f), Offset(w * 0.72f, h * 0.84f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.58f, h * 0.70f), Offset(w * 0.72f, h * 0.70f), strokeWidth = w * 0.10f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun TrashStrokeIcon(color: Color, iconSize: Dp = 15.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(color, Offset(w * 0.18f, h * 0.26f), Offset(w * 0.82f, h * 0.26f), strokeWidth = w * 0.095f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.38f, h * 0.16f), Offset(w * 0.62f, h * 0.16f), strokeWidth = w * 0.095f, cap = StrokeCap.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.26f, h * 0.26f),
            size = Size(w * 0.48f, h * 0.58f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            style = stroke,
        )
        drawLine(color, Offset(w * 0.42f, h * 0.40f), Offset(w * 0.42f, h * 0.70f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.58f, h * 0.40f), Offset(w * 0.58f, h * 0.70f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun PrinterStrokeIcon(color: Color, iconSize: Dp = 14.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(color, Offset(w * 0.28f, h * 0.12f), Size(w * 0.44f, h * 0.22f), CornerRadius(w * 0.04f), style = stroke)
        drawRoundRect(color, Offset(w * 0.12f, h * 0.34f), Size(w * 0.76f, h * 0.36f), CornerRadius(w * 0.08f), style = stroke)
        drawRoundRect(color, Offset(w * 0.28f, h * 0.56f), Size(w * 0.44f, h * 0.30f), CornerRadius(w * 0.04f), style = stroke)
    }
}

@Composable
internal fun DrawerArrowStrokeIcon(color: Color, down: Boolean, iconSize: Dp = 15.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val s = w * 0.105f
        drawLine(color, Offset(w * 0.50f, h * 0.16f), Offset(w * 0.50f, h * 0.66f), strokeWidth = s, cap = StrokeCap.Round)
        val arrow = Path().apply {
            if (down) {
                moveTo(w * 0.32f, h * 0.48f)
                lineTo(w * 0.50f, h * 0.68f)
                lineTo(w * 0.68f, h * 0.48f)
            } else {
                moveTo(w * 0.32f, h * 0.34f)
                lineTo(w * 0.50f, h * 0.16f)
                lineTo(w * 0.68f, h * 0.34f)
            }
        }
        drawPath(arrow, color = color, style = Stroke(width = s, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(color, Offset(w * 0.18f, h * 0.84f), Offset(w * 0.82f, h * 0.84f), strokeWidth = s, cap = StrokeCap.Round)
    }
}
