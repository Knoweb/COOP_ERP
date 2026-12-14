package lk.coopfed.knoweb.till.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import lk.coopfed.knoweb.till.core.TillPolicy
import lk.coopfed.knoweb.till.core.snapshot.Operator

/**
 * Flagship Co-op Maroon architectural palette: an outer silk maroon-to-rose gradient framing a
 * unified two-wing terminal sheet — deep Co-op Maroon left hero showcase paired with a warm
 * tinted satin rose-silk operator workspace on the right.
 */
private object PosSignInPalette {
    val maroonBrand = Color(0xFF63083F)
    val maroonRich = Color(0xFF780B4D)
    val maroonDeep = Color(0xFF420429)

    // Smooth outer canvas gradient (approved Co-op Maroon toning softly down without white wash)
    val bgTop = Color(0xFF711B4E)
    val bgMid = Color(0xFF8C3367)
    val bgLower = Color(0xFFA75483)
    val bgBottom = Color(0xFFBA6B97)

    val coopIndigo = Color(0xFF2E3192)
    val coopBlue = Color(0xFF0072BC)

    val spectrumStops = listOf(maroonRich, Color(0xFFD9465F), Color(0xFFE58F32), Color(0xFFE6BF3A), Color(0xFF28966C), coopBlue)

    // Right architectural surface: soft tinted satin rose-pearl (not stark #FFFFFF, high legibility)
    val panelStart = Color(0xFFF8EFF5)
    val panelEnd = Color(0xFFF1E3EC)
    val panelElevated = Color(0xFFFCF7FA)
    val rowHover = Color(0xFFECDAE6)
    val hairLine = Color(0xFFE3CEDC)
    val fieldBorder = Color(0xFFD9BFCF)

    val softBlush = Color(0xFFF5E6F0)
    val softBlushBorder = Color(0xFFE4C1D7)
    val supervisorBg = Color(0xFFE8EAFA)
    val supervisorBorder = Color(0xFFC5CAF2)

    val textHeroSoft = Color(0xFFFFF8FB)
    val textHeroMuted = Color(0xFFE8CEDD)
    val textMain = Color(0xFF220C1A)
    val textMuted = Color(0xFF66485B)
    val placeholder = Color(0xFF947789)
}

/**
 * Screen 02 — Modern Desktop POS Operator Launcher & Sign-In.
 *
 * Step 1 (`chosen == null` initially): shows the unified two-wing terminal sheet with zero
 * pre-selected operators and the `Shop Operators` directory ready on the right.
 * Step 2 (`chosen != null`): clicking any operator transitions the right wing seamlessly into that
 * operator's PIN keypad view (`← All operators` returns cleanly to Step 1).
 */
@Composable
fun SignInScreen(c: TillController) {
    val uiFont = rememberPosFontFamily()
    var chosen by remember { mutableStateOf<Operator?>(null) }
    var pin by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var dismissedMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(c.operators) {
        val current = chosen
        if (current != null) {
            chosen = c.operators.firstOrNull { it.userId == current.userId }
            if (chosen == null) pin = ""
        }
    }

    val rawMessage = c.message ?: c.status.message
    val visibleMessage = if (rawMessage != null && rawMessage != dismissedMessage) rawMessage else null
    val visibleIsError = c.message != null && c.messageIsError && visibleMessage == c.message

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0.0f to PosSignInPalette.bgTop,
                0.35f to PosSignInPalette.bgMid,
                0.70f to PosSignInPalette.bgLower,
                1.0f to PosSignInPalette.bgBottom,
            ),
        ),
    ) {
        CoopArchitecturalSilkBackdrop(Modifier.fillMaxSize())

        Column(Modifier.fillMaxSize()) {
            PosTopMaroonHeader(c, uiFont)

            for (banner in c.status.banners) {
                Text(
                    banner,
                    color = LightPosPalette.alertText,
                    fontFamily = uiFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(LightPosPalette.alertBg)
                        .padding(horizontal = 24.dp, vertical = 9.dp),
                )
            }

            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp, vertical = 22.dp),
                contentAlignment = Alignment.Center,
            ) {
                val wide = maxWidth >= 820.dp

                Surface(
                    modifier = Modifier
                        .widthIn(max = if (wide) 1040.dp else 540.dp)
                        .fillMaxWidth()
                        .let { if (wide) it.height(545.dp) else it },
                    shape = RoundedCornerShape(26.dp),
                    color = Color.Transparent,
                    shadowElevation = 28.dp,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                ) {
                    if (wide) {
                        Row(Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp))) {
                            LeftMaroonHeroWing(
                                controller = c,
                                uiFont = uiFont,
                                compact = false,
                                modifier = Modifier.weight(0.41f).fillMaxHeight(),
                            )
                            RightTerminalWorkspaceWing(
                                controller = c,
                                chosen = chosen,
                                onSelectOperator = { op ->
                                    chosen = op
                                    pin = ""
                                    if (c.messageIsError) dismissedMessage = rawMessage
                                },
                                onBackToOperators = {
                                    if (!c.busy) {
                                        chosen = null
                                        pin = ""
                                        if (c.messageIsError) dismissedMessage = rawMessage
                                    }
                                },
                                pin = pin,
                                onPinChange = { nextPin ->
                                    pin = nextPin.filter(Char::isDigit).take(8)
                                    if (c.messageIsError) dismissedMessage = rawMessage
                                },
                                onSubmitPin = {
                                    dismissedMessage = null
                                    chosen?.let { c.signIn(it, pin) }
                                },
                                searchQuery = searchQuery,
                                onSearchQueryChange = { searchQuery = it },
                                visibleMessage = visibleMessage,
                                visibleIsError = visibleIsError,
                                uiFont = uiFont,
                                compact = false,
                                modifier = Modifier.weight(0.59f).fillMaxHeight(),
                            )
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))) {
                            LeftMaroonHeroWing(
                                controller = c,
                                uiFont = uiFont,
                                compact = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            RightTerminalWorkspaceWing(
                                controller = c,
                                chosen = chosen,
                                onSelectOperator = { op ->
                                    chosen = op
                                    pin = ""
                                    if (c.messageIsError) dismissedMessage = rawMessage
                                },
                                onBackToOperators = {
                                    if (!c.busy) {
                                        chosen = null
                                        pin = ""
                                        if (c.messageIsError) dismissedMessage = rawMessage
                                    }
                                },
                                pin = pin,
                                onPinChange = { nextPin ->
                                    pin = nextPin.filter(Char::isDigit).take(8)
                                    if (c.messageIsError) dismissedMessage = rawMessage
                                },
                                onSubmitPin = {
                                    dismissedMessage = null
                                    chosen?.let { c.signIn(it, pin) }
                                },
                                searchQuery = searchQuery,
                                onSearchQueryChange = { searchQuery = it },
                                visibleMessage = visibleMessage,
                                visibleIsError = visibleIsError,
                                uiFont = uiFont,
                                compact = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoopArchitecturalSilkBackdrop(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "silkWave")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 15000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "drift",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val span = maxOf(w, h)

        // Subtle luminous glows
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to Color(0x36D9468F),
                0.55f to Color(0x129D174D),
                1.0f to Color.Transparent,
                center = Offset(w * (0.16f + 0.06f * drift), h * 0.24f),
                radius = span * 0.45f * pulse,
            ),
            radius = span * 0.45f * pulse,
            center = Offset(w * (0.16f + 0.06f * drift), h * 0.24f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to Color(0x284F46E5),
                0.55f to Color(0x0E2E3192),
                1.0f to Color.Transparent,
                center = Offset(w * (0.86f - 0.05f * drift), h * 0.78f),
                radius = span * 0.44f,
            ),
            radius = span * 0.44f,
            center = Offset(w * (0.86f - 0.05f * drift), h * 0.78f),
        )

        // Fine flowing architectural silk ribbons across the backdrop
        val wave1 = Path().apply {
            moveTo(0f, h * 0.68f)
            cubicTo(w * 0.30f, h * (0.48f + 0.06f * drift), w * 0.68f, h * (0.84f - 0.06f * drift), w, h * 0.56f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(wave1, color = Color.White.copy(alpha = 0.045f))

        val wave2 = Path().apply {
            moveTo(0f, h * 0.76f)
            cubicTo(w * 0.34f, h * (0.90f - 0.05f * drift), w * 0.70f, h * (0.58f + 0.05f * drift), w, h * 0.74f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(wave2, color = Color.White.copy(alpha = 0.04f))

        drawCircle(
            color = Color.White.copy(alpha = 0.065f),
            radius = span * 0.26f * pulse,
            center = Offset(w * 0.10f, h * 0.84f),
            style = Stroke(width = 1.2f),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.055f),
            radius = span * 0.22f * (2f - pulse),
            center = Offset(w * 0.90f, h * 0.16f),
            style = Stroke(width = 1.2f),
        )
    }
}

@Composable
private fun PosTopMaroonHeader(c: TillController, uiFont: FontFamily) {
    val s = c.status
    val (syncText, _) = syncPillStyle(c)
    val (syncFg, syncBg, syncBorder, syncDot) = when (s.online) {
        true -> Quad4(Color(0xFFDCFCE7), Color(0x2B16A34A), Color(0x664ADE80), Color(0xFF4ADE80))
        false -> Quad4(Color(0xFFFEF3C7), Color(0x2BD97706), Color(0x66FBBF24), Color(0xFFFBBF24))
        null -> Quad4(Color(0xFFF1F5F9), Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.26f), Color(0xFFE2E8F0))
    }

    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(3.dp).background(
                Brush.horizontalGradient(colors = PosSignInPalette.spectrumStops),
            ),
        )
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(PosSignInPalette.maroonBrand, PosSignInPalette.maroonRich),
                    ),
                )
                .padding(horizontal = 28.dp, vertical = 12.dp),
        ) {
            val wide = maxWidth >= 700.dp
            val leftBlock = @Composable {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(13.dp),
                ) {
                    CoopLogoMedallion(size = 44.dp, borderWidth = 1.5.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Text(
                                text = c.shopName,
                                color = PosSignInPalette.textHeroSoft,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Surface(
                                color = Color.White.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                            ) {
                                Text(
                                    text = "Co-op ERP",
                                    color = Color.White,
                                    fontFamily = uiFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(
                            text = c.tillLabel,
                            color = PosSignInPalette.textHeroMuted,
                            fontFamily = uiFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
            val rightBlock = @Composable {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LightStatusPill(
                        uiFont = uiFont,
                        text = syncText,
                        textColor = syncFg,
                        bgColor = syncBg,
                        borderColor = syncBorder,
                        dotColor = syncDot,
                    )
                    if (s.problems > 0) {
                        OutlinedButton(
                            onClick = { c.showProblems() },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0x88FCA5A5)),
                            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
                        ) {
                            Text(
                                "${s.problems} problem${if (s.problems == 1L) "" else "s"} for the office",
                                color = Color(0xFFFEE2E2),
                                fontFamily = uiFont,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { c.syncNow() },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.34f)),
                        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 8.dp),
                        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
                    ) {
                        Text(
                            text = "Sync now",
                            color = Color.White,
                            fontFamily = uiFont,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            if (wide) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    leftBlock()
                    rightBlock()
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    leftBlock()
                    rightBlock()
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.16f))
    }
}

@Composable
private fun LeftMaroonHeroWing(
    controller: TillController,
    uiFont: FontFamily,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableStateOf(currentLocalDateTime()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = currentLocalDateTime()
            delay(15_000)
        }
    }
    val s = controller.status

    Box(
        modifier.background(
            Brush.linearGradient(
                colors = listOf(
                    PosSignInPalette.maroonRich,
                    PosSignInPalette.maroonBrand,
                    PosSignInPalette.maroonDeep,
                ),
            ),
        ),
    ) {
        // Subtle geometric watermark arcs inside the left hero wing
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                color = Color.White.copy(alpha = 0.045f),
                radius = w * 0.55f,
                center = Offset(w * 0.92f, h * 0.14f),
                style = Stroke(width = 1.5f),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.035f),
                radius = w * 0.72f,
                center = Offset(w * 0.12f, h * 0.96f),
                style = Stroke(width = 1.5f),
            )
        }

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 30.dp, vertical = 28.dp),
            verticalArrangement = if (compact) Arrangement.spacedBy(18.dp) else Arrangement.SpaceBetween,
        ) {
            // Top emblem & POS station tag
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CoopLogoMedallion(size = 54.dp, borderWidth = 2.dp, shadowElevation = 6.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Co-op ERP",
                        color = PosSignInPalette.textHeroSoft,
                        fontFamily = uiFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = "POINT OF SALE TERMINAL",
                        color = PosSignInPalette.textHeroMuted,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                    )
                }
            }

            // Center clock, date & store name
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = formatClockHm(now),
                        color = PosSignInPalette.textHeroSoft,
                        fontFamily = uiFont,
                        fontSize = if (compact) 38.sp else 52.sp,
                        fontWeight = FontWeight.Light,
                        letterSpacing = (-2).sp,
                    )
                    Box(
                        Modifier
                            .width(2.dp)
                            .height(44.dp)
                            .background(Color.White.copy(alpha = 0.28f), RoundedCornerShape(2.dp)),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = formatFriendlyDate(now),
                            color = PosSignInPalette.textHeroSoft,
                            fontFamily = uiFont,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = formatWeekday(now.dayOfWeek),
                            color = PosSignInPalette.textHeroMuted,
                            fontFamily = uiFont,
                            fontSize = 13.sp,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = controller.shopName,
                        color = PosSignInPalette.textHeroSoft,
                        fontSize = if (compact) 19.sp else 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (controller.operators.isEmpty()) "Ready for trial cashier sign-in."
                        else "Select your operator profile on the right to enter your PIN.",
                        color = PosSignInPalette.textHeroMuted,
                        fontFamily = uiFont,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                }
            }

            // Bottom subtle telemetry divider (clean editorial specs, no scattered cards)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.16f))
                HeroSpecRow(label = "Register", value = controller.tillLabel, uiFont = uiFont)
                HeroSpecRow(
                    label = "Snapshot",
                    value = "v${s.snapshotVersion} · " + if (s.pendingFacts.toLong() == 0L) "Up to date"
                    else "${s.pendingFacts} queued",
                    uiFont = uiFont,
                )
                HeroSpecRow(
                    label = "Staff",
                    value = if (controller.operators.isEmpty()) "Trial cashier mode"
                    else "${controller.operators.size} active operator${if (controller.operators.size == 1) "" else "s"}",
                    uiFont = uiFont,
                )
            }
        }
    }
}

@Composable
private fun HeroSpecRow(label: String, value: String, uiFont: FontFamily) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            color = PosSignInPalette.textHeroMuted,
            fontFamily = uiFont,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = value,
            color = PosSignInPalette.textHeroSoft,
            fontFamily = uiFont,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RightTerminalWorkspaceWing(
    controller: TillController,
    chosen: Operator?,
    onSelectOperator: (Operator) -> Unit,
    onBackToOperators: () -> Unit,
    pin: String,
    onPinChange: (String) -> Unit,
    onSubmitPin: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    visibleMessage: String?,
    visibleIsError: Boolean,
    uiFont: FontFamily,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.background(
            Brush.verticalGradient(
                colors = listOf(PosSignInPalette.panelStart, PosSignInPalette.panelEnd),
            ),
        ),
    ) {
        if (controller.operators.isEmpty()) {
            RightTrialCashierView(controller, visibleMessage, visibleIsError, uiFont, compact)
        } else {
            AnimatedContent(
                targetState = chosen,
                transitionSpec = { fadeIn(tween(170)) togetherWith fadeOut(tween(130)) },
                label = "operatorToPinTransition",
            ) { selectedOperator ->
                if (selectedOperator == null) {
                    RightOperatorDirectoryView(
                        controller = controller,
                        searchQuery = searchQuery,
                        onSearchQueryChange = onSearchQueryChange,
                        onSelectOperator = onSelectOperator,
                        uiFont = uiFont,
                        compact = compact,
                    )
                } else {
                    RightOperatorPinView(
                        controller = controller,
                        operator = selectedOperator,
                        pin = pin,
                        onPinChange = onPinChange,
                        onSubmitPin = onSubmitPin,
                        onBack = onBackToOperators,
                        visibleMessage = visibleMessage,
                        visibleIsError = visibleIsError,
                        uiFont = uiFont,
                        compact = compact,
                    )
                }
            }
        }
    }
}

@Composable
private fun RightOperatorDirectoryView(
    controller: TillController,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSelectOperator: (Operator) -> Unit,
    uiFont: FontFamily,
    compact: Boolean,
) {
    val operators = controller.operators
    val trimmed = searchQuery.trim()
    val filtered = remember(operators, trimmed) {
        if (trimmed.isEmpty()) operators
        else operators.filter { it.displayName.contains(trimmed, ignoreCase = true) }
    }
    val showSearch = operators.size > 4 || trimmed.isNotEmpty()

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 30.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "Shop Operators",
                        color = PosSignInPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                    )
                    Text(
                        text = "Select your profile to continue",
                        color = PosSignInPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 13.sp,
                    )
                }

                Surface(
                    color = PosSignInPalette.softBlush,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, PosSignInPalette.softBlushBorder),
                ) {
                    Text(
                        text = if (trimmed.isEmpty()) "${operators.size}" else "${filtered.size}/${operators.size}",
                        color = PosSignInPalette.maroonRich,
                        fontFamily = uiFont,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 5.dp),
                    )
                }
            }

            if (showSearch) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = {
                        Text(
                            "Search operator by name…",
                            color = PosSignInPalette.placeholder,
                            fontFamily = uiFont,
                            fontSize = 13.5.sp,
                        )
                    },
                    leadingIcon = { SearchStrokeIcon(PosSignInPalette.maroonRich) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            Text(
                                text = "Clear",
                                color = PosSignInPalette.maroonRich,
                                fontFamily = uiFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(PosSignInPalette.softBlush)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable { onSearchQueryChange("") }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    } else null,
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 14.sp, color = PosSignInPalette.textMain),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PosSignInPalette.maroonRich,
                        unfocusedBorderColor = PosSignInPalette.fieldBorder,
                        focusedContainerColor = PosSignInPalette.panelElevated,
                        unfocusedContainerColor = PosSignInPalette.panelElevated,
                        cursorColor = PosSignInPalette.maroonRich,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Search operator" },
                )
            }
        }

        HorizontalDivider(color = PosSignInPalette.hairLine)

        if (filtered.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .let { if (compact) it.height(170.dp) else it.weight(1f) }
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No operator matches \"$trimmed\"",
                    color = PosSignInPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 14.sp,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .let { if (compact) it.heightIn(max = 310.dp) else it.weight(1f) },
            ) {
                itemsIndexed(filtered, key = { _, op -> op.userId }) { index, operator ->
                    ExecutiveOperatorRow(
                        operator = operator,
                        uiFont = uiFont,
                        onClick = { onSelectOperator(operator) },
                    )
                    if (index < filtered.lastIndex) {
                        HorizontalDivider(
                            color = PosSignInPalette.hairLine,
                            modifier = Modifier.padding(horizontal = 30.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExecutiveOperatorRow(
    operator: Operator,
    uiFont: FontFamily,
    onClick: () -> Unit,
) {
    val isSupervisor = TillPolicy.SUPERVISOR_PERMISSION in operator.permissions
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()

    Row(
        Modifier
            .fillMaxWidth()
            .background(if (hovered) PosSignInPalette.rowHover else Color.Transparent)
            .hoverable(interactionSource)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 30.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (isSupervisor) PosSignInPalette.coopIndigo else PosSignInPalette.maroonRich),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = operatorInitials(operator.displayName),
                color = Color.White,
                fontFamily = uiFont,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = operator.displayName,
                color = PosSignInPalette.textMain,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    color = if (isSupervisor) PosSignInPalette.supervisorBg else PosSignInPalette.softBlush,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isSupervisor) PosSignInPalette.supervisorBorder else PosSignInPalette.softBlushBorder,
                    ),
                ) {
                    Text(
                        text = if (isSupervisor) "Supervisor" else "Cashier",
                        color = if (isSupervisor) PosSignInPalette.coopIndigo else PosSignInPalette.maroonRich,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = operator.language.name,
                    color = PosSignInPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Surface(
            color = if (hovered) PosSignInPalette.maroonRich else PosSignInPalette.panelElevated,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(
                1.dp,
                if (hovered) PosSignInPalette.maroonRich else PosSignInPalette.fieldBorder,
            ),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Unlock",
                    color = if (hovered) Color.White else PosSignInPalette.maroonRich,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                ArrowStrokeIcon(color = if (hovered) Color.White else PosSignInPalette.maroonRich)
            }
        }
    }
}

@Composable
private fun RightOperatorPinView(
    controller: TillController,
    operator: Operator,
    pin: String,
    onPinChange: (String) -> Unit,
    onSubmitPin: () -> Unit,
    onBack: () -> Unit,
    visibleMessage: String?,
    visibleIsError: Boolean,
    uiFont: FontFamily,
    compact: Boolean,
) {
    var showPin by remember(operator.userId) { mutableStateOf(false) }
    val pinFocus = remember { FocusRequester() }
    val isSupervisor = TillPolicy.SUPERVISOR_PERMISSION in operator.permissions

    LaunchedEffect(operator.userId) {
        pinFocus.requestFocus()
    }

    Column(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyUp && ev.key == Key.Escape) {
                    onBack()
                    true
                } else {
                    false
                }
            }
            .let { if (compact) it else it.verticalScroll(rememberScrollState()) }
            .padding(horizontal = 30.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Navigation bar inside right panel
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                color = PosSignInPalette.panelElevated,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, PosSignInPalette.fieldBorder),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(enabled = !controller.busy, onClick = onBack),
            ) {
                Text(
                    text = "← All operators",
                    color = PosSignInPalette.maroonRich,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }

            Text(
                text = "Operator Sign In",
                color = PosSignInPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Selected profile ribbon
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(PosSignInPalette.panelElevated)
                .border(1.dp, PosSignInPalette.hairLine, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (isSupervisor) PosSignInPalette.coopIndigo else PosSignInPalette.maroonRich),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = operatorInitials(operator.displayName),
                    color = Color.White,
                    fontFamily = uiFont,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = operator.displayName,
                    color = PosSignInPalette.textMain,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isSupervisor) "Supervisor · ${operator.language.name}"
                    else "Cashier · ${operator.language.name}",
                    color = PosSignInPalette.maroonRich,
                    fontFamily = uiFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        InlineStatusBanner(visibleMessage, visibleIsError, uiFont)

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                text = "PIN for ${operator.displayName}",
                color = PosSignInPalette.textMain,
                fontFamily = uiFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = pin,
                onValueChange = onPinChange,
                placeholder = {
                    Text(
                        "Enter 4–8 digit PIN",
                        color = PosSignInPalette.placeholder,
                        fontFamily = uiFont,
                        fontSize = 13.5.sp,
                    )
                },
                leadingIcon = { LockStrokeIcon(PosSignInPalette.maroonRich) },
                trailingIcon = {
                    Text(
                        text = if (showPin) "Hide" else "Show",
                        color = PosSignInPalette.maroonRich,
                        fontFamily = uiFont,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { showPin = !showPin }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                },
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.5.sp,
                ),
                visualTransformation = if (showPin) VisualTransformation.None else PasswordVisualTransformation(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = PosSignInPalette.maroonRich,
                    unfocusedBorderColor = PosSignInPalette.fieldBorder,
                    focusedContainerColor = PosSignInPalette.panelElevated,
                    unfocusedContainerColor = PosSignInPalette.panelElevated,
                    focusedTextColor = PosSignInPalette.textMain,
                    unfocusedTextColor = PosSignInPalette.textMain,
                    cursorColor = PosSignInPalette.maroonRich,
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (!controller.busy && pin.length >= 4) onSubmitPin() },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(pinFocus)
                    .semantics { contentDescription = "PIN for ${operator.displayName}" },
            )
        }

        PinKeypadGrid(
            uiFont = uiFont,
            enabled = !controller.busy,
            onDigit = { digit -> if (pin.length < 8) onPinChange(pin + digit) },
            onBackspace = { if (pin.isNotEmpty()) onPinChange(pin.dropLast(1)) },
            onClear = { onPinChange("") },
        )

        MaroonGradientCtaButton(
            text = if (controller.busy) "Checking…" else "Sign in",
            enabled = !controller.busy && pin.length >= 4,
            busy = controller.busy,
            uiFont = uiFont,
            onClick = onSubmitPin,
        )
    }
}

@Composable
private fun RightTrialCashierView(
    c: TillController,
    visibleMessage: String?,
    visibleIsError: Boolean,
    uiFont: FontFamily,
    compact: Boolean,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 34.dp, vertical = 30.dp),
        verticalArrangement = if (compact) Arrangement.spacedBy(16.dp) else Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Sign in",
                color = PosSignInPalette.textMain,
                fontFamily = uiFont,
                fontSize = 25.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
            )
            Text(
                text = c.shopName,
                color = PosSignInPalette.textMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        HorizontalDivider(color = PosSignInPalette.hairLine)

        InlineStatusBanner(visibleMessage, visibleIsError, uiFont)

        if (c.trialCashierOffered) {
            Text(
                text = "The snapshot has no operator with a PIN for this shop yet. This PC is set up for the trial: continue as the till's trial cashier.",
                color = PosSignInPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
            Spacer(Modifier.height(4.dp))
            MaroonGradientCtaButton(
                text = "Continue as trial cashier",
                enabled = !c.busy,
                busy = c.busy,
                uiFont = uiFont,
                onClick = { c.signInTrialCashier() },
            )
        } else {
            Text(
                text = "This till has no operator for this shop. The office must assign an operator with a PIN to this shop; " +
                    "the till receives them with its next snapshot.",
                color = PosSignInPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
        }
    }
}

@Composable
private fun PinKeypadGrid(
    uiFont: FontFamily,
    enabled: Boolean,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("Clear", "0", "Del"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                row.forEach { key ->
                    val isAction = key == "Clear" || key == "Del"
                    Surface(
                        color = if (isAction) PosSignInPalette.softBlush else PosSignInPalette.panelElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isAction) PosSignInPalette.softBlushBorder else PosSignInPalette.hairLine,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(enabled = enabled) {
                                when (key) {
                                    "Clear" -> onClear()
                                    "Del" -> onBackspace()
                                    else -> onDigit(key.first())
                                }
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = key,
                                color = if (isAction) PosSignInPalette.maroonRich else PosSignInPalette.textMain,
                                fontFamily = uiFont,
                                fontSize = if (isAction) 12.5.sp else 15.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaroonGradientCtaButton(
    text: String,
    enabled: Boolean,
    busy: Boolean,
    uiFont: FontFamily,
    onClick: () -> Unit,
) {
    val ctaBrush = Brush.horizontalGradient(
        colors = listOf(
            PosSignInPalette.maroonBrand,
            PosSignInPalette.maroonRich,
            PosSignInPalette.coopIndigo,
        ),
    )
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            contentColor = Color.White,
            disabledContentColor = LightPosPalette.disabledText,
        ),
        border = if (enabled) null else BorderStroke(1.dp, LightPosPalette.disabledBorder),
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(
                    if (enabled) Modifier.background(ctaBrush, RoundedCornerShape(12.dp))
                    else Modifier.background(LightPosPalette.disabledBg, RoundedCornerShape(12.dp)),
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
                    ArrowStrokeIcon(color = if (enabled) Color.White else LightPosPalette.disabledText)
                }
            }
        }
    }
}

@Composable
private fun InlineStatusBanner(
    text: String?,
    isError: Boolean,
    uiFont: FontFamily,
) {
    if (text == null) return
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isError) LightPosPalette.alertBg else LightPosPalette.issuedBg)
            .border(
                1.dp,
                if (isError) LightPosPalette.alertBorder else LightPosPalette.issuedBorder,
                RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (isError) LightPosPalette.alertText else LightPosPalette.issuedText),
        )
        Text(
            text = text,
            color = if (isError) LightPosPalette.alertText else LightPosPalette.issuedText,
            fontFamily = uiFont,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun operatorInitials(displayName: String): String {
    val parts = displayName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (parts.isEmpty()) return "?"
    return parts.take(2).joinToString("") { part ->
        part.first().uppercaseChar().toString()
    }
}

private fun currentLocalDateTime(): LocalDateTime =
    Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

private fun formatClockHm(t: LocalDateTime): String =
    "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"

private fun formatFriendlyDate(t: LocalDateTime): String {
    val mon = when (t.month) {
        Month.JANUARY -> "Jan"
        Month.FEBRUARY -> "Feb"
        Month.MARCH -> "Mar"
        Month.APRIL -> "Apr"
        Month.MAY -> "May"
        Month.JUNE -> "Jun"
        Month.JULY -> "Jul"
        Month.AUGUST -> "Aug"
        Month.SEPTEMBER -> "Sep"
        Month.OCTOBER -> "Oct"
        Month.NOVEMBER -> "Nov"
        Month.DECEMBER -> "Dec"
    }
    return "${t.day.toString().padStart(2, '0')} $mon ${t.year}"
}

private fun formatWeekday(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "Monday"
    DayOfWeek.TUESDAY -> "Tuesday"
    DayOfWeek.WEDNESDAY -> "Wednesday"
    DayOfWeek.THURSDAY -> "Thursday"
    DayOfWeek.FRIDAY -> "Friday"
    DayOfWeek.SATURDAY -> "Saturday"
    DayOfWeek.SUNDAY -> "Sunday"
}

private data class Quad4<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
