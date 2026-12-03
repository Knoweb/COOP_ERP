package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.time.Instant
import lk.coopfed.knoweb.till.core.TillPolicy
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.time.Times

/**
 * Screen 06 — Close Cash Session (Blind Cash Count).
 *
 * Centered light-theme session-closing card matching the Co-op ERP Desktop POS design language.
 * Enforces the blind-count invariant strictly: system-expected cash, opening float, and calculated
 * variances are never exposed before submission.
 */
@Composable
internal fun CloseSessionScreen(c: TillController) {
    val uiFont = rememberPosFontFamily()
    var countedInput by remember { mutableStateOf("") }
    var touched by remember { mutableStateOf(false) }
    var submitAttempted by remember { mutableStateOf(false) }
    val countFocus = remember { FocusRequester() }

    val (parsedMoney, validationError) = remember(countedInput) { validateCountedCash(countedInput) }
    val showFieldError = (touched || submitAttempted) && validationError != null
    val canSubmit = !c.busy && validationError == null

    LaunchedEffect(Unit) {
        countFocus.requestFocus()
    }

    val submit = {
        submitAttempted = true
        if (canSubmit) {
            c.closeSession(countedInput.trim())
        }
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

        Box(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 580.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = Color.White,
                shadowElevation = 12.dp,
                border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 30.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CloseSessionCardHeader(c = c, uiFont = uiFont)

                    CloseSessionContextSummary(controller = c, uiFont = uiFont)

                    BlindCountNoticeBanner(uiFont = uiFont)

                    CloseSessionErrorBanner(controller = c, uiFont = uiFont)

                    CountedCashField(
                        value = countedInput,
                        onValueChange = { next ->
                            countedInput = next
                            touched = true
                        },
                        parsedMoney = parsedMoney,
                        errorMessage = if (showFieldError) validationError else null,
                        enabled = !c.busy,
                        focusRequester = countFocus,
                        onSubmit = submit,
                        uiFont = uiFont,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CoopGradientCtaButton(
                            text = if (c.busy) "Closing session…" else "Close & Print Z-Report",
                            enabled = canSubmit,
                            busy = c.busy,
                            uiFont = uiFont,
                            onClick = submit,
                        )

                        OutlinedButton(
                            onClick = { c.backToSelling() },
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .let { if (!c.busy) it.pointerHoverIcon(PointerIcon.Hand) else it },
                        ) {
                            Text(
                                text = "Back to Selling",
                                fontFamily = uiFont,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CloseSessionCardHeader(c: TillController, uiFont: FontFamily) {
    val isOpen = c.session != null
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(
            color = LightPosPalette.pillBlushBg,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            modifier = Modifier.size(50.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                CashRegisterStrokeIcon(LightPosPalette.primary)
            }
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Close Cash Session",
                    color = LightPosPalette.textMain,
                    fontFamily = uiFont,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                )

                Surface(
                    color = if (isOpen) LightPosPalette.issuedBg else LightPosPalette.pillIndigoBg,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isOpen) LightPosPalette.issuedBorder else LightPosPalette.pillIndigoBorder,
                    ),
                ) {
                    Text(
                        text = if (isOpen) "Open" else "Closing",
                        color = if (isOpen) LightPosPalette.issuedText else LightPosPalette.secondary,
                        fontFamily = uiFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }

            Text(
                text = "Count the cash in the drawer and enter the total to close your session.",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
            )
        }
    }
}

@Composable
private fun CloseSessionContextSummary(
    controller: TillController,
    uiFont: FontFamily,
) {
    val activeOperator = controller.operator
    val activeSession = controller.session
    val isSupervisor = activeOperator != null && TillPolicy.SUPERVISOR_PERMISSION in activeOperator.permissions
    val openedText = activeSession?.let { s ->
        Times.printed(Instant.fromEpochSeconds(s.openedAt), controller.zoneForScreens)
    }

    Surface(
        color = Color(0xFFFAF7FA),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "SIGNED-IN CASHIER",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = controller.operatorName ?: activeSession?.operatorName ?: "Trial cashier",
                            color = LightPosPalette.textMain,
                            fontFamily = uiFont,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (activeOperator != null) {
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
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }

                if (activeSession != null) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "BUSINESS DATE",
                            color = LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp,
                        )
                        Text(
                            text = activeSession.businessDate.toString(),
                            color = LightPosPalette.textMain,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            HorizontalDivider(color = LightPosPalette.divider)

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "SHOP & REGISTER",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                    )
                    Text(
                        text = controller.shopName,
                        color = LightPosPalette.textMain,
                        fontFamily = uiFont,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = controller.tillLabel,
                        color = LightPosPalette.textMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (openedText != null) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "SESSION OPENED",
                            color = LightPosPalette.textMuted,
                            fontFamily = uiFont,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp,
                        )
                        Text(
                            text = openedText,
                            color = LightPosPalette.textMain,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BlindCountNoticeBanner(uiFont: FontFamily) {
    Surface(
        color = LightPosPalette.pillIndigoBg,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, LightPosPalette.pillIndigoBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(LightPosPalette.secondary),
            )
            Text(
                text = "Blind cash count: the till does not show what it expects before closing.",
                color = LightPosPalette.secondary,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun CloseSessionErrorBanner(controller: TillController, uiFont: FontFamily) {
    val errorText = controller.message?.takeIf { controller.messageIsError } ?: return

    Surface(
        color = LightPosPalette.alertBg,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, LightPosPalette.alertBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(LightPosPalette.alertText),
            )
            Text(
                text = errorText,
                color = LightPosPalette.alertText,
                fontFamily = uiFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun CountedCashField(
    value: String,
    onValueChange: (String) -> Unit,
    parsedMoney: Money?,
    errorMessage: String?,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onSubmit: () -> Unit,
    uiFont: FontFamily,
) {
    val isError = errorMessage != null

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Counted Cash (LKR)",
                color = LightPosPalette.labelText,
                fontFamily = uiFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
            )
            if (parsedMoney != null && errorMessage == null) {
                Text(
                    text = "Rs ${parsedMoney.display()}",
                    color = LightPosPalette.primary,
                    fontFamily = uiFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            enabled = enabled,
            isError = isError,
            placeholder = {
                Text(
                    text = "0.00",
                    color = LightPosPalette.placeholderText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 17.sp,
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
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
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
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = LightPosPalette.textMain,
            ),
            shape = RoundedCornerShape(12.dp),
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
                .semantics { contentDescription = "Counted Cash (LKR)" },
        )

        if (errorMessage != null) {
            Text(
                text = errorMessage,
                color = LightPosPalette.alertText,
                fontFamily = uiFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        } else {
            Text(
                text = "Include all notes and coins physically counted inside the cash drawer.",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 12.sp,
            )
        }
    }
}

internal fun validateCountedCash(raw: String): Pair<Money?, String?> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null to "Enter the counted cash total."
    val parsed = try {
        Money.parse(trimmed.replace(",", ""))
    } catch (_: IllegalArgumentException) {
        return null to "Enter a valid LKR amount (up to 2 decimal places)."
    }
    if (parsed.cents < 0) return parsed to "The count cannot be negative."
    return parsed to null
}
