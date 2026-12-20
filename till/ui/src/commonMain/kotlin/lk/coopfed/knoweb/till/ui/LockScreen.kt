package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lk.coopfed.knoweb.till.core.TillPolicy
import lk.coopfed.knoweb.till.core.snapshot.Operator

/**
 * Screen 05 — Till Locked.
 *
 * Centered two-pane enterprise lock screen matching the Co-op ERP light-neutral POS theme:
 * - Left pane: Co-op ERP brand badge, signed-in operator avatar with initials, role badge,
 *   register identity, active session/basket preservation summary, and sync status.
 * - Right pane: Secure masked PIN unlock form (with Enter key support, validation feedback,
 *   touch/mouse numeric keypad, Unlock CTA, and Switch operator flow).
 *
 * Preserves all authentication, inactivity-lock, session, and basket state cleanly via [TillController].
 */
@Composable
internal fun LockScreen(c: TillController) {
    val uiFont = rememberPosFontFamily()
    val currentOp = c.operator
    val trial = currentOp?.pinHash == null && c.trialCashierOffered
    var switching by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<Operator?>(null) }
    var pinState by remember { mutableStateOf(TextFieldValue("")) }
    var showPin by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(false) }
    var submitAttempted by remember { mutableStateOf(false) }
    val pinFocus = remember { FocusRequester() }

    val resetPinForm = {
        pinState = TextFieldValue("")
        showPin = false
        touched = false
        submitAttempted = false
    }

    LaunchedEffect(c.screen) {
        if (c.screen != Screen.LOCKED) {
            resetPinForm()
            switching = false
            chosen = null
        }
    }

    LaunchedEffect(currentOp?.userId) {
        resetPinForm()
    }

    val handlePinValueChange: (TextFieldValue) -> Unit = { next ->
        val filtered = next.text.filter(Char::isDigit).take(8)
        val selection = if (filtered == next.text) {
            TextRange(
                next.selection.start.coerceIn(0, filtered.length),
                next.selection.end.coerceIn(0, filtered.length),
            )
        } else {
            // Keep cursor aligned after stripping non-digits or enforcing max PIN length.
            val digitsBeforeCursor = next.text
                .take(next.selection.start.coerceIn(0, next.text.length))
                .count(Char::isDigit)
                .coerceIn(0, filtered.length)
            TextRange(digitsBeforeCursor)
        }
        val textChanged = filtered != pinState.text
        pinState = next.copy(
            text = filtered,
            selection = selection,
            composition = null,
        )
        if (textChanged || next.text.isNotEmpty()) {
            touched = true
        }
    }

    val handleKeypadDigit: (Char) -> Unit = { digit ->
        val current = pinState.text
        if (current.length < 8) {
            val updated = current + digit
            pinState = TextFieldValue(
                text = updated,
                selection = TextRange(updated.length),
            )
            touched = true
        } else if (pinState.selection.end != current.length || !pinState.selection.collapsed) {
            pinState = pinState.copy(selection = TextRange(current.length))
        }
        pinFocus.requestFocus()
    }

    val handleKeypadBackspace: () -> Unit = {
        val current = pinState.text
        val updated = if (current.isNotEmpty()) current.dropLast(1) else ""
        pinState = TextFieldValue(
            text = updated,
            selection = TextRange(updated.length),
        )
        touched = true
        pinFocus.requestFocus()
    }

    val handleKeypadClear: () -> Unit = {
        pinState = TextFieldValue(text = "", selection = TextRange(0))
        touched = true
        pinFocus.requestFocus()
    }

    val handleToggleShowPin: () -> Unit = {
        showPin = !showPin
        pinFocus.requestFocus()
    }

    val attemptCurrentUnlock = {
        submitAttempted = true
        if (!c.busy && (trial || pinState.text.length >= 4)) {
            c.unlock(pinState.text)
        }
    }

    val attemptSwitchUnlock: (Operator) -> Unit = { op ->
        submitAttempted = true
        if (!c.busy && pinState.text.length >= 4) {
            c.unlockWithOperator(op, pinState.text)
        }
    }

    val handleStartSwitching = {
        switching = true
        chosen = c.operators.firstOrNull { it.userId != currentOp?.userId } ?: c.operators.firstOrNull()
        resetPinForm()
    }

    val handleBackToCurrent = {
        switching = false
        chosen = null
        resetPinForm()
    }

    val handleChooseColleague: (Operator) -> Unit = { op ->
        chosen = op
        resetPinForm()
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
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            val wide = maxWidth >= 780.dp

            Surface(
                modifier = Modifier
                    .widthIn(max = 880.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = Color.White,
                shadowElevation = 10.dp,
                border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            ) {
                if (wide) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        OperatorAndTerminalPanel(
                            controller = c,
                            currentOp = currentOp,
                            uiFont = uiFont,
                            compact = false,
                            modifier = Modifier.weight(0.42f).fillMaxHeight(),
                        )
                        Box(
                            Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(LightPosPalette.headerBorder),
                        )
                        UnlockFormPanel(
                            controller = c,
                            currentOp = currentOp,
                            trial = trial,
                            switching = switching,
                            chosen = chosen,
                            pinState = pinState,
                            showPin = showPin,
                            touched = touched,
                            submitAttempted = submitAttempted,
                            pinFocus = pinFocus,
                            uiFont = uiFont,
                            onPinChange = handlePinValueChange,
                            onKeypadDigit = handleKeypadDigit,
                            onKeypadBackspace = handleKeypadBackspace,
                            onKeypadClear = handleKeypadClear,
                            onToggleShowPin = handleToggleShowPin,
                            onUnlockCurrent = attemptCurrentUnlock,
                            onUnlockChosen = attemptSwitchUnlock,
                            onStartSwitching = handleStartSwitching,
                            onBackToCurrent = handleBackToCurrent,
                            onChooseColleague = handleChooseColleague,
                            modifier = Modifier.weight(0.58f).fillMaxHeight(),
                        )
                    }
                } else {
                    Column(Modifier.fillMaxWidth()) {
                        OperatorAndTerminalPanel(
                            controller = c,
                            currentOp = currentOp,
                            uiFont = uiFont,
                            compact = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        HorizontalDivider(color = LightPosPalette.headerBorder)
                        UnlockFormPanel(
                            controller = c,
                            currentOp = currentOp,
                            trial = trial,
                            switching = switching,
                            chosen = chosen,
                            pinState = pinState,
                            showPin = showPin,
                            touched = touched,
                            submitAttempted = submitAttempted,
                            pinFocus = pinFocus,
                            uiFont = uiFont,
                            onPinChange = handlePinValueChange,
                            onKeypadDigit = handleKeypadDigit,
                            onKeypadBackspace = handleKeypadBackspace,
                            onKeypadClear = handleKeypadClear,
                            onToggleShowPin = handleToggleShowPin,
                            onUnlockCurrent = attemptCurrentUnlock,
                            onUnlockChosen = attemptSwitchUnlock,
                            onStartSwitching = handleStartSwitching,
                            onBackToCurrent = handleBackToCurrent,
                            onChooseColleague = handleChooseColleague,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OperatorAndTerminalPanel(
    controller: TillController,
    currentOp: Operator?,
    uiFont: FontFamily,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val activeName = controller.operatorName ?: "Trial cashier"
    val isSupervisor = currentOp != null && TillPolicy.SUPERVISOR_PERMISSION in currentOp.permissions
    val (_, syncStyle) = syncPillStyle(controller)
    val sessionValue = controller.session?.let { s ->
        if (controller.lines.isNotEmpty()) {
            "Open · ${controller.lines.size} ${if (controller.lines.size == 1) "item" else "items"} held"
        } else {
            "Open · ${s.businessDate}"
        }
    } ?: "No active session"

    Column(
        modifier = modifier
            .background(Color(0xFFFAF7FA))
            .padding(horizontal = 24.dp, vertical = if (compact) 18.dp else 26.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 18.dp),
    ) {
        // Brand & lock state header
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CoopLogoMedallion(size = 36.dp, borderWidth = 1.5.dp, shadowElevation = 2.dp)
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "Co-op ERP POS",
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = controller.shopName,
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                color = LightPosPalette.pillBlushBg,
                shape = RoundedCornerShape(7.dp),
                border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            ) {
                Text(
                    text = "Locked",
                    color = LightPosPalette.primary,
                    fontFamily = uiFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }

        HorizontalDivider(color = LightPosPalette.divider)

        // Signed-in Operator Identity
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (isSupervisor) LightPosPalette.secondary else LightPosPalette.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = initialsOf(activeName),
                        color = Color.White,
                        fontFamily = uiFont,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "LOCKED OPERATOR",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                    )
                    Text(
                        text = activeName,
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (currentOp != null) {
                        Surface(
                            color = if (isSupervisor) LightPosPalette.pillIndigoBg else LightPosPalette.pillBlushBg,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isSupervisor) LightPosPalette.pillIndigoBorder else LightPosPalette.pillBlushBorder,
                            ),
                        ) {
                            Text(
                                text = if (isSupervisor) "Supervisor" else "Cashier",
                                color = if (isSupervisor) LightPosPalette.secondary else LightPosPalette.primary,
                                fontFamily = uiFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }

        // Terminal & Session Details
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                LockContextRow(
                    label = "Register",
                    value = controller.tillLabel,
                    uiFont = uiFont,
                    monoValue = true,
                )
                HorizontalDivider(color = Color(0xFFF1F5F9))
                LockContextRow(
                    label = "Session",
                    value = sessionValue,
                    uiFont = uiFont,
                    valueColor = if (controller.session != null) LightPosPalette.issuedText else LightPosPalette.textMuted,
                )
                HorizontalDivider(color = Color(0xFFF1F5F9))
                LockContextRow(
                    label = "Sync",
                    value = "${syncStyle.label} · v${controller.status.snapshotVersion} · ${controller.status.pendingFacts} pending",
                    uiFont = uiFont,
                    valueColor = syncStyle.fg,
                )
            }
        }

        if (!compact) {
            Spacer(Modifier.weight(1f))
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(LightPosPalette.issuedText),
            )
            Text(
                text = "Current basket and session remain safely preserved.",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
            )
        }
    }
}

@Composable
private fun LockContextRow(
    label: String,
    value: String,
    uiFont: FontFamily,
    valueColor: Color = LightPosPalette.textMain,
    monoValue: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            color = LightPosPalette.textMuted,
            fontFamily = uiFont,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = value,
            color = valueColor,
            fontFamily = if (monoValue) FontFamily.Monospace else uiFont,
            fontSize = if (monoValue) 11.5.sp else 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun UnlockFormPanel(
    controller: TillController,
    currentOp: Operator?,
    trial: Boolean,
    switching: Boolean,
    chosen: Operator?,
    pinState: TextFieldValue,
    showPin: Boolean,
    touched: Boolean,
    submitAttempted: Boolean,
    pinFocus: FocusRequester,
    uiFont: FontFamily,
    onPinChange: (TextFieldValue) -> Unit,
    onKeypadDigit: (Char) -> Unit,
    onKeypadBackspace: () -> Unit,
    onKeypadClear: () -> Unit,
    onToggleShowPin: () -> Unit,
    onUnlockCurrent: () -> Unit,
    onUnlockChosen: (Operator) -> Unit,
    onStartSwitching: () -> Unit,
    onBackToCurrent: () -> Unit,
    onChooseColleague: (Operator) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pin = pinState.text
    val activeTarget = if (switching) chosen else currentOp
    val targetLabel = activeTarget?.displayName ?: "operator"
    val showValidationError = (touched || submitAttempted) && pin.length < 4
    val validationText = when {
        !showValidationError -> null
        pin.isEmpty() -> "PIN is required"
        else -> "Enter at least 4 digits (${pin.length}/4)"
    }
    val controllerError = controller.message?.takeIf { controller.messageIsError }

    Column(
        modifier = modifier.padding(horizontal = 28.dp, vertical = 24.dp),
        verticalArrangement = if (trial && !switching) {
            Arrangement.spacedBy(18.dp, Alignment.CenterVertically)
        } else {
            Arrangement.spacedBy(14.dp)
        },
    ) {
        // Header with lock icon
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = LightPosPalette.pillBlushBg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                modifier = Modifier.size(46.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    LockStrokeIcon(LightPosPalette.primary)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Till locked",
                    color = LightPosPalette.textMain,
                    fontFamily = uiFont,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                )
                Text(
                    text = when {
                        switching -> "Select colleague and enter PIN to switch operator and unlock."
                        trial -> "This till was locked due to inactivity. Continue as trial cashier to resume."
                        else -> "This till was locked due to inactivity. Enter your PIN to continue."
                    },
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            }
        }

        // Controller authentication error banner (e.g., wrong PIN / lockout)
        if (controllerError != null) {
            Surface(
                color = LightPosPalette.alertBg,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, LightPosPalette.alertBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(LightPosPalette.alertText))
                    Text(
                        text = controllerError,
                        color = LightPosPalette.alertText,
                        fontFamily = uiFont,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        if (!switching) {
            if (!trial) {
                MaskedPinField(
                    pinState = pinState,
                    onPinChange = onPinChange,
                    showPin = showPin,
                    onToggleShowPin = onToggleShowPin,
                    label = "PIN for $targetLabel",
                    errorText = validationText,
                    enabled = !controller.busy,
                    focusRequester = pinFocus,
                    uiFont = uiFont,
                    onSubmit = onUnlockCurrent,
                )

                LockPinKeypad(
                    uiFont = uiFont,
                    enabled = !controller.busy,
                    onDigit = onKeypadDigit,
                    onBackspace = onKeypadBackspace,
                    onClear = onKeypadClear,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                CoopGradientCtaButton(
                    text = if (controller.busy) "Checking…" else "Unlock",
                    enabled = !controller.busy && (trial || pin.length >= 4),
                    busy = controller.busy,
                    uiFont = uiFont,
                    onClick = onUnlockCurrent,
                )

                if (controller.operators.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onStartSwitching,
                        enabled = !controller.busy,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.White,
                            contentColor = LightPosPalette.textMain,
                            disabledContainerColor = Color(0xFFF8FAFC),
                            disabledContentColor = LightPosPalette.disabledText,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .let { if (!controller.busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
                    ) {
                        Text(
                            text = "Switch operator",
                            fontFamily = uiFont,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        } else {
            // Switch operator selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "SELECT OPERATOR",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp,
                )

                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 176.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    controller.operators.forEach { op ->
                        val selected = chosen?.userId == op.userId
                        val isSup = TillPolicy.SUPERVISOR_PERMISSION in op.permissions
                        Surface(
                            color = if (selected) LightPosPalette.pillBlushBg else Color(0xFFF8FAFC),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) LightPosPalette.primary else Color(0xFFE2E8F0),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !controller.busy) { onChooseColleague(op) }
                                .let { if (!controller.busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(if (isSup) LightPosPalette.secondary else LightPosPalette.primary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = initialsOf(op.displayName),
                                        color = Color.White,
                                        fontFamily = uiFont,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    text = op.displayName,
                                    color = LightPosPalette.textMain,
                                    fontFamily = uiFont,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (isSup) "Supervisor" else "Cashier",
                                    color = if (isSup) LightPosPalette.secondary else LightPosPalette.primary,
                                    fontFamily = uiFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            chosen?.let { op ->
                MaskedPinField(
                    pinState = pinState,
                    onPinChange = onPinChange,
                    showPin = showPin,
                    onToggleShowPin = onToggleShowPin,
                    label = "PIN for ${op.displayName}",
                    errorText = validationText,
                    enabled = !controller.busy,
                    focusRequester = pinFocus,
                    uiFont = uiFont,
                    onSubmit = { onUnlockChosen(op) },
                )

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onBackToCurrent,
                        enabled = !controller.busy,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.White,
                            contentColor = LightPosPalette.textMain,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(50.dp)
                            .let { if (!controller.busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
                    ) {
                        Text(
                            text = "Back",
                            fontFamily = uiFont,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    CoopGradientCtaButton(
                        text = if (controller.busy) "Checking…" else "Unlock as ${op.displayName}",
                        enabled = !controller.busy && pin.length >= 4,
                        busy = controller.busy,
                        uiFont = uiFont,
                        onClick = { onUnlockChosen(op) },
                        modifier = Modifier.weight(1f),
                    )
                }
            } ?: OutlinedButton(
                onClick = onBackToCurrent,
                enabled = !controller.busy,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                modifier = Modifier.fillMaxWidth().height(42.dp),
            ) {
                Text("Back", fontFamily = uiFont, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun MaskedPinField(
    pinState: TextFieldValue,
    onPinChange: (TextFieldValue) -> Unit,
    showPin: Boolean,
    onToggleShowPin: () -> Unit,
    label: String,
    errorText: String?,
    enabled: Boolean,
    focusRequester: FocusRequester,
    uiFont: FontFamily,
    onSubmit: () -> Unit,
) {
    val hasError = errorText != null
    val toggleLabel = if (showPin) "Hide PIN" else "Show PIN"
    val toggleInteraction = remember { MutableInteractionSource() }
    val toggleHovered by toggleInteraction.collectIsHoveredAsState()

    // Request focus from inside MaskedPinField so BoxWithConstraints subcomposition has already attached the field.
    LaunchedEffect(label, enabled) {
        if (enabled) {
            focusRequester.requestFocus()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        OutlinedTextField(
            value = pinState,
            onValueChange = onPinChange,
            label = {
                Text(
                    text = label,
                    color = if (hasError) LightPosPalette.alertText else LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                LockStrokeIcon(if (hasError) LightPosPalette.alertText else LightPosPalette.primary)
            },
            trailingIcon = {
                Surface(
                    color = when {
                        !enabled -> Color.Transparent
                        showPin || toggleHovered -> LightPosPalette.pillBlushBg
                        else -> Color.Transparent
                    },
                    shape = RoundedCornerShape(8.dp),
                    border = if (enabled && (showPin || toggleHovered)) {
                        BorderStroke(1.dp, LightPosPalette.pillBlushBorder)
                    } else {
                        null
                    },
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        // Prevent pointer clicks on the visibility toggle from stealing field focus or resetting selection.
                        .focusProperties { canFocus = false }
                        .hoverable(toggleInteraction)
                        .clickable(
                            enabled = enabled,
                            onClickLabel = toggleLabel,
                            onClick = onToggleShowPin,
                        )
                        .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it }
                        .semantics {
                            contentDescription = toggleLabel
                            role = Role.Button
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        PinVisibilityStrokeIcon(
                            revealed = showPin,
                            color = when {
                                !enabled -> LightPosPalette.disabledText
                                hasError -> LightPosPalette.alertText
                                showPin || toggleHovered -> LightPosPalette.primary
                                else -> LightPosPalette.textMuted
                            },
                        )
                    }
                }
            },
            singleLine = true,
            enabled = enabled,
            isError = hasError,
            visualTransformation = if (showPin) VisualTransformation.None else PasswordVisualTransformation(),
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
                color = LightPosPalette.textMain,
            ),
            shape = RoundedCornerShape(11.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = LightPosPalette.primary,
                unfocusedBorderColor = Color(0xFFCBD5E1),
                errorBorderColor = LightPosPalette.alertText,
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color(0xFFFCFDFE),
                cursorColor = LightPosPalette.primary,
            ),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                        onSubmit()
                        true
                    } else {
                        false
                    }
                }
                .semantics { contentDescription = label },
        )

        if (errorText != null) {
            Text(
                text = errorText,
                color = LightPosPalette.alertText,
                fontFamily = uiFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        } else {
            Text(
                text = "Enter 4–8 digits using keyboard or keypad, then press Enter.",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
            )
        }
    }
}

@Composable
private fun LockPinKeypad(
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
        listOf("C", "0", "←"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { key ->
                    val isAction = key == "C" || key == "←"
                    val interaction = remember { MutableInteractionSource() }
                    val hovered by interaction.collectIsHoveredAsState()
                    val bg = when {
                        !enabled -> Color(0xFFF1F5F9)
                        hovered && isAction -> LightPosPalette.pillBlushBg
                        hovered -> Color(0xFFF8FAFC)
                        isAction -> Color(0xFFFAF5F8)
                        else -> Color.White
                    }
                    Surface(
                        color = bg,
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isAction) LightPosPalette.pillBlushBorder else Color(0xFFE2E8F0),
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(9.dp))
                            // Prevent keypad button clicks from stealing focus and resetting text cursor selection.
                            .focusProperties { canFocus = false }
                            .hoverable(interaction)
                            .clickable(enabled = enabled) {
                                when (key) {
                                    "C" -> onClear()
                                    "←" -> onBackspace()
                                    else -> onDigit(key.first())
                                }
                            }
                            .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it }
                            .semantics {
                                contentDescription = when (key) {
                                    "C" -> "Clear PIN"
                                    "←" -> "Backspace PIN"
                                    else -> "Digit $key"
                                }
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = key,
                                color = if (isAction) LightPosPalette.primary else LightPosPalette.textMain,
                                fontFamily = uiFont,
                                fontSize = if (isAction) 14.sp else 15.sp,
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
private fun PinVisibilityStrokeIcon(
    revealed: Boolean,
    color: Color,
) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val eyePath = Path().apply {
            moveTo(w * 0.11f, h * 0.50f)
            cubicTo(w * 0.28f, h * 0.22f, w * 0.72f, h * 0.22f, w * 0.89f, h * 0.50f)
            cubicTo(w * 0.72f, h * 0.78f, w * 0.28f, h * 0.78f, w * 0.11f, h * 0.50f)
            close()
        }
        drawPath(eyePath, color = color, style = stroke)
        drawCircle(
            color = color,
            radius = w * 0.13f,
            center = Offset(w * 0.50f, h * 0.50f),
            style = stroke,
        )
        if (revealed) {
            drawLine(
                color = color,
                start = Offset(w * 0.18f, h * 0.82f),
                end = Offset(w * 0.82f, h * 0.18f),
                strokeWidth = w * 0.095f,
                cap = StrokeCap.Round,
            )
        }
    }
}

private fun initialsOf(displayName: String): String {
    val parts = displayName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (parts.isEmpty()) return "?"
    return parts.take(2).joinToString("") { part ->
        part.first().uppercaseChar().toString()
    }
}
