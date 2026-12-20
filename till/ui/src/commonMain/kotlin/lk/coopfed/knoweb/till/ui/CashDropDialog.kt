package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import lk.coopfed.knoweb.till.core.money.Money

private const val MAX_CASH_DROP_REASON_LENGTH = 200

internal data class CashMovementModalConfig(
    val title: String,
    val description: String,
    val closeDescription: String,
    val amountHeading: String,
    val emptyAmountMessage: String,
    val reasonExample: String,
    val infoNote: String,
)

/**
 * Cash Drop (Safe) modal dialog matching the Co-op ERP light-neutral Desktop POS design system.
 * Preserves existing [TillController.recordCashDrop] validation, persistence, slip printing,
 * and drawer kick behavior.
 */
@Composable
internal fun CashDropDialog(
    c: TillController,
    close: () -> Unit,
) {
    CashMovementFormDialog(
        c = c,
        config = CashMovementModalConfig(
            title = "Cash Drop (Safe)",
            description = "Record cash transferred from the drawer to the safe.",
            closeDescription = "Close Cash Drop dialog",
            amountHeading = "Drop amount",
            emptyAmountMessage = "Enter the drop amount.",
            reasonExample = "Example: Mid-day excess cash deposit to safe.",
            infoNote = "A cash-drop slip will be printed after confirmation.",
        ),
        icon = { CashSafeStrokeIcon(LightPosPalette.primary) },
        onSubmit = { amount, reason -> c.recordCashDrop(amount, reason, close) },
        close = close,
    )
}

@Composable
internal fun CashMovementFormDialog(
    c: TillController,
    config: CashMovementModalConfig,
    icon: @Composable () -> Unit,
    onSubmit: (amount: String, reason: String) -> Unit,
    close: () -> Unit,
) {
    val uiFont = rememberPosFontFamily()
    var amount by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var amountTouched by remember { mutableStateOf(false) }
    var reasonTouched by remember { mutableStateOf(false) }
    var submitAttempted by remember { mutableStateOf(false) }
    var submittedInFlight by remember { mutableStateOf(false) }

    val amountFocus = remember { FocusRequester() }
    val reasonFocus = remember { FocusRequester() }

    val (parsedAmount, amountValidationError) = remember(amount, config.emptyAmountMessage) {
        validateCashDropAmount(amount, config.emptyAmountMessage)
    }
    val reasonValidationError = remember(reason) { validateCashDropReason(reason) }

    val showAmountError = (amountTouched || submitAttempted) && amountValidationError != null
    val showReasonError = (reasonTouched || submitAttempted) && reasonValidationError != null
    val canSubmit = !c.busy && !submittedInFlight && amountValidationError == null && reasonValidationError == null

    LaunchedEffect(Unit) {
        amountFocus.requestFocus()
    }

    LaunchedEffect(c.busy, c.messageIsError) {
        if (!c.busy) {
            submittedInFlight = false
        }
    }

    val attemptSubmit = {
        submitAttempted = true
        amountTouched = true
        reasonTouched = true
        if (canSubmit) {
            submittedInFlight = true
            onSubmit(amount, reason)
        }
    }

    Dialog(
        onDismissRequest = { if (!c.busy) close() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 468.dp)
                .fillMaxWidth()
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape && !c.busy) {
                        close()
                        true
                    } else {
                        false
                    }
                },
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = Color.White,
                shadowElevation = 14.dp,
                border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CashMovementDialogHeader(
                        title = config.title,
                        description = config.description,
                        closeDescription = config.closeDescription,
                        icon = icon,
                        uiFont = uiFont,
                        enabled = !c.busy,
                        onClose = close,
                    )

                    HorizontalDivider(color = LightPosPalette.divider)

                    if (c.messageIsError && !c.message.isNullOrBlank()) {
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
                                    text = c.message!!,
                                    color = LightPosPalette.alertText,
                                    fontFamily = uiFont,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    CashMovementAmountField(
                        heading = config.amountHeading,
                        value = amount,
                        onValueChange = { next ->
                            amount = next
                            amountTouched = true
                        },
                        parsedAmount = parsedAmount,
                        errorMessage = if (showAmountError) amountValidationError else null,
                        enabled = !c.busy,
                        focusRequester = amountFocus,
                        onNext = { reasonFocus.requestFocus() },
                        uiFont = uiFont,
                    )

                    CashMovementReasonField(
                        value = reason,
                        onValueChange = { next ->
                            reason = next.take(MAX_CASH_DROP_REASON_LENGTH)
                            reasonTouched = true
                        },
                        exampleText = config.reasonExample,
                        errorMessage = if (showReasonError) reasonValidationError else null,
                        enabled = !c.busy,
                        focusRequester = reasonFocus,
                        onSubmit = attemptSubmit,
                        uiFont = uiFont,
                    )

                    CashMovementInfoNote(text = config.infoNote, uiFont = uiFont)

                    CashMovementFooterActions(
                        uiFont = uiFont,
                        busy = c.busy || submittedInFlight,
                        canSubmit = canSubmit,
                        onCancel = close,
                        onConfirm = attemptSubmit,
                    )
                }
            }
        }
    }
}

@Composable
private fun CashMovementDialogHeader(
    title: String,
    description: String,
    closeDescription: String,
    icon: @Composable () -> Unit,
    uiFont: FontFamily,
    enabled: Boolean,
    onClose: () -> Unit,
) {
    val closeInteraction = remember { MutableInteractionSource() }
    val closeHovered by closeInteraction.collectIsHoveredAsState()

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            color = LightPosPalette.pillBlushBg,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            modifier = Modifier.size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                icon()
            }
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = LightPosPalette.textMain,
                fontFamily = uiFont,
                fontSize = 18.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.3).sp,
            )
            Text(
                text = description,
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
            )
        }

        Surface(
            color = if (enabled && closeHovered) LightPosPalette.pillBlushBg else Color(0xFFF8FAFC),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(
                1.dp,
                if (enabled && closeHovered) LightPosPalette.pillBlushBorder else LightPosPalette.headerBorder,
            ),
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .hoverable(closeInteraction)
                .clickable(enabled = enabled, onClickLabel = closeDescription, onClick = onClose)
                .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it }
                .semantics {
                    contentDescription = closeDescription
                    role = Role.Button
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                CloseXStrokeIcon(
                    color = when {
                        !enabled -> LightPosPalette.disabledText
                        closeHovered -> LightPosPalette.primary
                        else -> LightPosPalette.textMuted
                    },
                )
            }
        }
    }
}

@Composable
private fun CashMovementAmountField(
    heading: String,
    value: String,
    onValueChange: (String) -> Unit,
    parsedAmount: Money?,
    errorMessage: String?,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onNext: () -> Unit,
    uiFont: FontFamily,
) {
    val isError = errorMessage != null
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = heading,
                color = LightPosPalette.labelText,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
            )
            if (parsedAmount != null && !isError) {
                Text(
                    text = "Rs ${parsedAmount.display()}",
                    color = LightPosPalette.primary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = {
                Text(
                    text = "Amount (LKR)",
                    color = if (isError) LightPosPalette.alertText else LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                )
            },
            placeholder = {
                Text(
                    text = "0.00",
                    color = LightPosPalette.placeholderText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 15.5.sp,
                )
            },
            leadingIcon = {
                Surface(
                    color = LightPosPalette.pillBlushBg,
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                    modifier = Modifier.padding(start = 10.dp, end = 4.dp),
                ) {
                    Text(
                        text = "LKR",
                        color = LightPosPalette.primary,
                        fontFamily = uiFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            },
            trailingIcon = {
                if (value.isNotEmpty() && enabled) {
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
                            .clickable { onValueChange("") }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            },
            singleLine = true,
            enabled = enabled,
            isError = isError,
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 16.sp,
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
                imeAction = ImeAction.Next,
            ),
            keyboardActions = KeyboardActions(onNext = { onNext() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                        onNext()
                        true
                    } else {
                        false
                    }
                }
                .semantics { contentDescription = "Amount (LKR)" },
        )

        if (errorMessage != null) {
            Text(
                text = errorMessage,
                color = LightPosPalette.alertText,
                fontFamily = uiFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun CashMovementReasonField(
    value: String,
    onValueChange: (String) -> Unit,
    exampleText: String,
    errorMessage: String?,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onSubmit: () -> Unit,
    uiFont: FontFamily,
) {
    val isError = errorMessage != null
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Reason",
                color = LightPosPalette.labelText,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
            )
            Surface(
                color = LightPosPalette.pillBlushBg,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            ) {
                Text(
                    text = "Mandatory",
                    color = LightPosPalette.primary,
                    fontFamily = uiFont,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = {
                Text(
                    text = "Reason (mandatory)",
                    color = LightPosPalette.placeholderText,
                    fontFamily = uiFont,
                    fontSize = 13.sp,
                )
            },
            singleLine = true,
            enabled = enabled,
            isError = isError,
            textStyle = TextStyle(
                fontFamily = uiFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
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
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                        onSubmit()
                        true
                    } else {
                        false
                    }
                }
                .semantics { contentDescription = "Reason (mandatory)" },
        )

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = errorMessage ?: exampleText,
                color = if (isError) LightPosPalette.alertText else LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                fontWeight = if (isError) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                text = "${value.length}/$MAX_CASH_DROP_REASON_LENGTH",
                color = LightPosPalette.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
            )
        }
    }
}

@Composable
private fun CashMovementInfoNote(
    text: String,
    uiFont: FontFamily,
) {
    Surface(
        color = Color(0xFFF8FAFC),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, LightPosPalette.headerBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrinterStrokeIcon(color = LightPosPalette.secondary, iconSize = 15.dp)
            Text(
                text = text,
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun CashMovementFooterActions(
    uiFont: FontFamily,
    busy: Boolean,
    canSubmit: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val ctaGradient = Brush.linearGradient(
        colors = listOf(LightPosPalette.primary, LightPosPalette.primaryMid, LightPosPalette.secondary),
    )

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedButton(
            onClick = onCancel,
            enabled = !busy,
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
                .weight(1f)
                .height(42.dp)
                .let { if (!busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
        ) {
            Text(
                text = "Cancel",
                fontFamily = uiFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Button(
            onClick = onConfirm,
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
                .weight(1.35f)
                .height(42.dp)
                .let { if (canSubmit) it.pointerHoverIcon(PointerIcon.Hand) else it },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (canSubmit) {
                            Modifier.background(ctaGradient, RoundedCornerShape(10.dp))
                        } else {
                            Modifier.background(LightPosPalette.disabledBg, RoundedCornerShape(10.dp))
                        },
                    )
                    .padding(horizontal = 16.dp),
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
                        text = if (busy) "Recording…" else "Confirm & Print",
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

@Composable
private fun CashSafeStrokeIcon(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.14f, h * 0.16f),
            size = Size(w * 0.72f, h * 0.68f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = stroke,
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.25f, h * 0.27f),
            size = Size(w * 0.50f, h * 0.46f),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
            style = stroke,
        )
        drawCircle(
            color = color,
            radius = w * 0.09f,
            center = Offset(w * 0.46f, h * 0.50f),
            style = stroke,
        )
        drawLine(
            color = color,
            start = Offset(w * 0.64f, h * 0.42f),
            end = Offset(w * 0.64f, h * 0.58f),
            strokeWidth = w * 0.095f,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun CloseXStrokeIcon(color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val w = size.width
        val h = size.height
        val s = w * 0.12f
        drawLine(color, Offset(w * 0.22f, h * 0.22f), Offset(w * 0.78f, h * 0.78f), strokeWidth = s, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.78f, h * 0.22f), Offset(w * 0.22f, h * 0.78f), strokeWidth = s, cap = StrokeCap.Round)
    }
}

internal fun validateCashDropAmount(
    raw: String,
    emptyMessage: String = "Enter the drop amount.",
): Pair<Money?, String?> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null to emptyMessage
    val parsed = try {
        Money.parse(trimmed.replace(",", ""))
    } catch (_: IllegalArgumentException) {
        return null to "Enter a valid positive LKR amount."
    }
    if (parsed <= Money.ZERO) return parsed to "Amount must be greater than zero."
    return parsed to null
}

internal fun validateCashDropReason(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return "Reason is mandatory."
    return null
}
