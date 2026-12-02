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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import lk.coopfed.knoweb.till.core.TillPolicy
import lk.coopfed.knoweb.till.core.money.Money

/**
 * Screen 03 — Open Cash Session.
 *
 * Renders the centered light-theme session-opening card over the neutral POS canvas using the
 * shared Co-op ERP visual language, while keeping controller session-opening and supervisor
 * business-date correction callbacks intact.
 */
@Composable
internal fun OpenSessionScreen(c: TillController) {
    val uiFont = rememberPosFontFamily()
    var floatInput by remember { mutableStateOf("2000.00") }
    var touched by remember { mutableStateOf(false) }
    var submitAttempted by remember { mutableStateOf(false) }
    var correctingDate by remember { mutableStateOf(false) }

    val (parsedMoney, validationError) = remember(floatInput) { validateOpeningFloat(floatInput) }
    val showFieldError = (touched || submitAttempted) && validationError != null
    val canSubmit = !c.busy && validationError == null

    val submit = {
        submitAttempted = true
        if (canSubmit) {
            c.openSession(floatInput.trim())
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
                .padding(horizontal = 24.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = Color.White,
                shadowElevation = 14.dp,
                border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    OpenSessionCardHeader(uiFont)

                    SessionContextSummary(
                        controller = c,
                        uiFont = uiFont,
                        onCorrectDate = { correctingDate = true },
                    )

                    OpenSessionMessageBanner(c, uiFont)

                    OpeningFloatField(
                        value = floatInput,
                        onValueChange = { next ->
                            floatInput = next
                            touched = true
                        },
                        parsedMoney = parsedMoney,
                        errorMessage = if (showFieldError) validationError else null,
                        enabled = !c.busy,
                        onSubmit = submit,
                        uiFont = uiFont,
                    )

                    CoopGradientCtaButton(
                        text = if (c.busy) "Opening session…" else "Open Session",
                        enabled = canSubmit,
                        busy = c.busy,
                        uiFont = uiFont,
                        onClick = submit,
                    )
                }
            }
        }
    }

    if (correctingDate) {
        BusinessDateDialog(c) { correctingDate = false }
    }
}

@Composable
private fun OpenSessionCardHeader(uiFont: FontFamily) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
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
            Text(
                text = "Open Cash Session",
                color = LightPosPalette.textMain,
                fontFamily = uiFont,
                fontSize = 23.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
            )
            Text(
                text = "Enter the opening cash float to start selling.",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 13.5.sp,
            )
        }
    }
}

@Composable
private fun SessionContextSummary(
    controller: TillController,
    uiFont: FontFamily,
    onCorrectDate: () -> Unit,
) {
    val activeOperator = controller.operator
    val isSupervisor = activeOperator != null && TillPolicy.SUPERVISOR_PERMISSION in activeOperator.permissions
    val sessionStatusText = controller.session?.let { "Open" } ?: "Ready to open"
    val businessDate = controller.businessDate
    val canCorrectDate = businessDate != null && controller.clockDate?.let { it < businessDate } == true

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
                            text = controller.operatorName ?: "Trial cashier",
                            color = LightPosPalette.textMain,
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

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "SESSION STATUS",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                    )
                    Surface(
                        color = if (controller.session != null) LightPosPalette.issuedBg else LightPosPalette.pillIndigoBg,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(
                            1.dp,
                            if (controller.session != null) LightPosPalette.issuedBorder else LightPosPalette.pillIndigoBorder,
                        ),
                    ) {
                        Text(
                            text = sessionStatusText,
                            color = if (controller.session != null) LightPosPalette.issuedText else LightPosPalette.secondary,
                            fontFamily = uiFont,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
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

                if (businessDate != null) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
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
                            text = businessDate.toString(),
                            color = LightPosPalette.textMain,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (canCorrectDate) {
                HorizontalDivider(color = LightPosPalette.divider)
                OutlinedButton(
                    onClick = onCorrectDate,
                    enabled = !controller.busy,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, LightPosPalette.disputedBorder),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                    modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
                ) {
                    Text(
                        text = "Move the business date back (supervisor)",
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
private fun OpenSessionMessageBanner(c: TillController, uiFont: FontFamily) {
    val text = c.message ?: c.status.message ?: return
    val isError = c.message != null && c.messageIsError

    Surface(
        color = if (isError) LightPosPalette.alertBg else LightPosPalette.issuedBg,
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(
            1.dp,
            if (isError) LightPosPalette.alertBorder else LightPosPalette.issuedBorder,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun OpeningFloatField(
    value: String,
    onValueChange: (String) -> Unit,
    parsedMoney: Money?,
    errorMessage: String?,
    enabled: Boolean,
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
                text = "Opening Float (LKR)",
                color = LightPosPalette.labelText,
                fontFamily = uiFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
            )
            if (parsedMoney != null) {
                Text(
                    text = "Rs ${parsedMoney.display()}",
                    color = LightPosPalette.primary,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            isError = isError,
            singleLine = true,
            placeholder = {
                Text(
                    text = "2000.00",
                    color = LightPosPalette.placeholderText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 18.sp,
                )
            },
            leadingIcon = {
                Surface(
                    color = LightPosPalette.pillBlushBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                    modifier = Modifier.padding(start = 8.dp),
                ) {
                    Text(
                        text = "LKR",
                        color = LightPosPalette.primary,
                        fontFamily = uiFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            },
            trailingIcon = if (value != "2000.00") {
                {
                    Text(
                        text = "Default",
                        color = LightPosPalette.primary,
                        fontFamily = uiFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(LightPosPalette.pillBlushBg)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(enabled = enabled) { onValueChange("2000.00") }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            } else null,
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = LightPosPalette.textMain,
            ),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = LightPosPalette.primary,
                unfocusedBorderColor = LightPosPalette.inputBorder,
                errorBorderColor = LightPosPalette.alertText,
                focusedContainerColor = LightPosPalette.inputBg,
                unfocusedContainerColor = LightPosPalette.inputBg,
                errorContainerColor = Color(0xFFFFFAFA),
                cursorColor = LightPosPalette.primary,
            ),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "Opening Float (LKR)" },
        )

        if (errorMessage != null) {
            Text(
                text = errorMessage,
                color = LightPosPalette.alertText,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            )
        } else {
            Text(
                text = "Count cash in drawer before opening · Default Rs 2,000.00",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 12.sp,
            )
        }
    }
}

private fun validateOpeningFloat(raw: String): Pair<Money?, String?> {
    val cleaned = raw.trim().replace(",", "")
    if (cleaned.isEmpty()) {
        return null to "Enter an opening cash float amount."
    }
    val parsed = runCatching { Money.parse(cleaned) }.getOrNull()
        ?: return null to "Enter a valid LKR amount (e.g. 2000.00)."
    if (parsed.cents < 0) {
        return null to "The float cannot be negative."
    }
    return parsed to null
}
