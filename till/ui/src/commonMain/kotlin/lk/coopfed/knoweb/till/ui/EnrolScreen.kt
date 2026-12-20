package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Screen 01 — Light-theme Desktop POS Device Enrolment featuring a light pastel blurred backdrop,
 * elevated light header with large Co-op ERP typography, and a Bento two-tile setup shell with a
 * soft-tinted (non-white) form panel.
 */
@Composable
fun EnrolScreen(c: TillController, d: EnrolDefaults) {
    val uiFont = rememberPosFontFamily()
    var server by remember { mutableStateOf(d.serverUrl) }
    var device by remember { mutableStateOf(d.deviceId) }
    var code by remember { mutableStateOf(d.code) }
    var serial by remember { mutableStateOf(d.hardwareSerial) }

    val canSubmit = !c.busy && server.isNotBlank() && device.isNotBlank() && code.isNotBlank()
    val submit = {
        if (canSubmit) {
            c.enrol(server, device, code, serial)
        }
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(
                colors = listOf(LightPosPalette.canvasStart, LightPosPalette.canvasEnd),
            ),
        ),
    ) {
        LightPastelBlurBackdrop(Modifier.fillMaxSize())

        Column(Modifier.fillMaxSize()) {
            EnrolHeader(c, uiFont)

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

            Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                BentoEnrolCard(
                    controller = c,
                    uiFont = uiFont,
                    server = server,
                    onServerChange = { server = it },
                    device = device,
                    onDeviceChange = { device = it },
                    code = code,
                    onCodeChange = { code = it },
                    serial = serial,
                    onSerialChange = { serial = it },
                    canSubmit = canSubmit,
                    onSubmit = submit,
                )
            }
        }
    }
}

@Composable
private fun EnrolHeader(c: TillController, uiFont: FontFamily) {
    val s = c.status
    val deviceText = if (c.tillLabel == "not enrolled") "Device: Not enrolled" else "Device: ${c.tillLabel}"
    val (syncText, syncStyle) = syncPillStyle(c)

    LightPosHeaderShell(
        leftContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CoopLogoMedallion(size = 48.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            text = "Co-op",
                            color = LightPosPalette.primary,
                            fontFamily = uiFont,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                        )
                        Text(
                            text = "ERP",
                            color = LightPosPalette.secondary,
                            fontFamily = uiFont,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                        )
                        Spacer(Modifier.width(2.dp))
                        Surface(
                            color = LightPosPalette.pillBlushBg,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                        ) {
                            Text(
                                text = "POS",
                                color = LightPosPalette.primary,
                                fontFamily = uiFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = "Point of Sale",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        },
        rightContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LightStatusPill(
                    uiFont = uiFont,
                    text = deviceText,
                    textColor = LightPosPalette.primary,
                    bgColor = LightPosPalette.pillBlushBg,
                    borderColor = LightPosPalette.pillBlushBorder,
                    dotColor = LightPosPalette.primary,
                )
                LightStatusPill(
                    uiFont = uiFont,
                    text = syncText,
                    textColor = syncStyle.fg,
                    bgColor = syncStyle.bg,
                    borderColor = syncStyle.border,
                    dotColor = syncStyle.dot,
                )
                if (s.problems > 0) {
                    OutlinedButton(
                        onClick = { c.showProblems() },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, LightPosPalette.alertBorder),
                    ) {
                        Text(
                            "${s.problems} problem${if (s.problems == 1L) "" else "s"} for the office",
                            color = LightPosPalette.alertText,
                            fontFamily = uiFont,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun BentoEnrolCard(
    controller: TillController,
    uiFont: FontFamily,
    server: String,
    onServerChange: (String) -> Unit,
    device: String,
    onDeviceChange: (String) -> Unit,
    code: String,
    onCodeChange: (String) -> Unit,
    serial: String,
    onSerialChange: (String) -> Unit,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val splitBento = maxWidth >= 760.dp

        Surface(
            modifier = Modifier.widthIn(max = if (splitBento) 880.dp else 540.dp).fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = Color.Transparent,
            shadowElevation = 14.dp,
            border = BorderStroke(1.dp, LightPosPalette.cardBorder),
        ) {
            if (splitBento) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .clip(RoundedCornerShape(24.dp)),
                ) {
                    PosSetupSidebarTile(
                        uiFont = uiFont,
                        serial = serial,
                        modifier = Modifier.weight(0.38f).fillMaxHeight(),
                    )
                    VerticalDivider(color = LightPosPalette.divider)
                    EnrolSoftFormTile(
                        controller = controller,
                        uiFont = uiFont,
                        server = server,
                        onServerChange = onServerChange,
                        device = device,
                        onDeviceChange = onDeviceChange,
                        code = code,
                        onCodeChange = onCodeChange,
                        serial = serial,
                        onSerialChange = onSerialChange,
                        canSubmit = canSubmit,
                        onSubmit = onSubmit,
                        compact = false,
                        modifier = Modifier.weight(0.62f).fillMaxHeight(),
                    )
                }
            } else {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))) {
                    PosSetupCompactHeaderTile(uiFont = uiFont, serial = serial)
                    HorizontalDivider(color = LightPosPalette.divider)
                    EnrolSoftFormTile(
                        controller = controller,
                        uiFont = uiFont,
                        server = server,
                        onServerChange = onServerChange,
                        device = device,
                        onDeviceChange = onDeviceChange,
                        code = code,
                        onCodeChange = onCodeChange,
                        serial = serial,
                        onSerialChange = onSerialChange,
                        canSubmit = canSubmit,
                        onSubmit = onSubmit,
                        compact = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PosSetupSidebarTile(uiFont: FontFamily, serial: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(
                Brush.linearGradient(
                    colors = listOf(LightPosPalette.sideTileStart, LightPosPalette.sideTileEnd),
                ),
            )
            .padding(28.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CoopLogoMedallion(size = 72.dp, borderWidth = 2.dp, shadowElevation = 5.dp)
                Text(
                    text = "Terminal Onboarding",
                    color = LightPosPalette.textMain,
                    fontFamily = uiFont,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Quick setup to link this register",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            HorizontalDivider(color = LightPosPalette.divider)

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SetupStepRow(uiFont, "01", "Enrol terminal", "Register device id and code", active = true)
                SetupStepRow(uiFont, "02", "Sync shop snapshot", "Load items, prices, and staff", active = false)
                SetupStepRow(uiFont, "03", "Cashier sign-in", "Open till shift and sell", active = false)
            }
        }

        Spacer(Modifier.height(16.dp))

        Surface(
            color = Color.White.copy(alpha = 0.78f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, LightPosPalette.cardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "TERMINAL SERIAL",
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                )
                Text(
                    text = serial.ifBlank { "Unassigned" },
                    color = LightPosPalette.textMain,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun PosSetupCompactHeaderTile(uiFont: FontFamily, serial: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(LightPosPalette.sideTileStart, LightPosPalette.sideTileEnd),
                ),
            )
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoopLogoMedallion(size = 44.dp)
        Column(Modifier.weight(1f)) {
            Text(
                text = "Terminal Onboarding",
                color = LightPosPalette.textMain,
                fontFamily = uiFont,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Serial: ${serial.ifBlank { "Unassigned" }}",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun SetupStepRow(
    uiFont: FontFamily,
    step: String,
    title: String,
    detail: String,
    active: Boolean,
) {
    Surface(
        color = if (active) Color.White.copy(alpha = 0.90f) else Color.White.copy(alpha = 0.45f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (active) LightPosPalette.pillBlushBorder else LightPosPalette.divider),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (active) LightPosPalette.primary else LightPosPalette.disabledBg),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = step,
                    color = if (active) Color.White else LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = if (active) LightPosPalette.textMain else LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = detail,
                    color = LightPosPalette.textMuted,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                )
            }
        }
    }
}

@Composable
private fun EnrolSoftFormTile(
    controller: TillController,
    uiFont: FontFamily,
    server: String,
    onServerChange: (String) -> Unit,
    device: String,
    onDeviceChange: (String) -> Unit,
    code: String,
    onCodeChange: (String) -> Unit,
    serial: String,
    onSerialChange: (String) -> Unit,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val horizontalPad = if (compact) 22.dp else 34.dp
    val verticalPad = if (compact) 22.dp else 30.dp

    Column(
        modifier
            .background(
                Brush.linearGradient(
                    colors = listOf(LightPosPalette.formTileStart, LightPosPalette.formTileEnd),
                ),
            )
            .padding(horizontal = horizontalPad, vertical = verticalPad),
        verticalArrangement = if (compact) Arrangement.spacedBy(18.dp) else Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Enrol this till",
                color = LightPosPalette.textMain,
                fontFamily = uiFont,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
            )
            Text(
                text = "Type the device id and the one-time code the back office issued for this till.",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
            )
        }

        val activeMessage = controller.message ?: controller.status.message
        if (activeMessage != null) {
            val isError = controller.message != null && controller.messageIsError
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
                    .padding(horizontal = 13.dp, vertical = 10.dp),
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
                    text = activeMessage,
                    color = if (isError) LightPosPalette.alertText else LightPosPalette.issuedText,
                    fontFamily = uiFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!compact) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LightPortalField(
                        uiFont = uiFont,
                        label = "Central (server address)",
                        value = server,
                        onValueChange = onServerChange,
                        placeholder = "http://localhost:8080",
                        leadingIcon = { ServerStrokeIcon(LightPosPalette.primary) },
                        imeAction = ImeAction.Next,
                        onImeAction = { focusManager.moveFocus(FocusDirection.Right) },
                        modifier = Modifier.weight(1.2f),
                    )
                    LightPortalField(
                        uiFont = uiFont,
                        label = "Hardware serial",
                        value = serial,
                        onValueChange = onSerialChange,
                        placeholder = "DESKTOP-TRIAL-S01",
                        leadingIcon = { SerialStrokeIcon(LightPosPalette.primary) },
                        imeAction = ImeAction.Next,
                        onImeAction = { focusManager.moveFocus(FocusDirection.Down) },
                        modifier = Modifier.weight(0.9f),
                    )
                }
            } else {
                LightPortalField(
                    uiFont = uiFont,
                    label = "Central (server address)",
                    value = server,
                    onValueChange = onServerChange,
                    placeholder = "http://localhost:8080",
                    leadingIcon = { ServerStrokeIcon(LightPosPalette.primary) },
                    imeAction = ImeAction.Next,
                    onImeAction = { focusManager.moveFocus(FocusDirection.Down) },
                    modifier = Modifier.fillMaxWidth(),
                )
                LightPortalField(
                    uiFont = uiFont,
                    label = "Hardware serial",
                    value = serial,
                    onValueChange = onSerialChange,
                    placeholder = "DESKTOP-TRIAL-S01",
                    leadingIcon = { SerialStrokeIcon(LightPosPalette.primary) },
                    imeAction = ImeAction.Next,
                    onImeAction = { focusManager.moveFocus(FocusDirection.Down) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            LightPortalField(
                uiFont = uiFont,
                label = "Device id",
                value = device,
                onValueChange = onDeviceChange,
                placeholder = "Device UUID from back office",
                leadingIcon = { DeviceStrokeIcon(LightPosPalette.primary) },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp),
                imeAction = ImeAction.Next,
                onImeAction = { focusManager.moveFocus(FocusDirection.Down) },
                modifier = Modifier.fillMaxWidth(),
            )

            LightPortalField(
                uiFont = uiFont,
                label = "One-time code",
                value = code,
                onValueChange = onCodeChange,
                placeholder = "Enter one-time enrolment code",
                leadingIcon = { KeyStrokeIcon(LightPosPalette.primary) },
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp,
                ),
                imeAction = ImeAction.Done,
                onImeAction = onSubmit,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (!canSubmit && !controller.busy) {
            Text(
                text = "Central server address, device id, and one-time code are required to enrol.",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 12.5.sp,
            )
        }

        CoopGradientCtaButton(
            text = if (controller.busy) "Enrolling…" else "Enrol and take the snapshot",
            enabled = canSubmit,
            busy = controller.busy,
            uiFont = uiFont,
            onClick = onSubmit,
        )
    }
}

@Composable
private fun LightPortalField(
    uiFont: FontFamily,
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    leadingIcon: @Composable () -> Unit,
    textStyle: TextStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: () -> Unit = {},
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    val resolvedStyle = if (textStyle.fontFamily == null) textStyle.copy(fontFamily = uiFont) else textStyle
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = label,
            color = LightPosPalette.labelText,
            fontFamily = uiFont,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = {
                Text(
                    placeholder,
                    color = LightPosPalette.placeholderText,
                    fontFamily = uiFont,
                    fontSize = 13.5.sp,
                )
            },
            leadingIcon = leadingIcon,
            singleLine = true,
            textStyle = resolvedStyle,
            shape = RoundedCornerShape(11.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = LightPosPalette.primary,
                unfocusedBorderColor = LightPosPalette.inputBorder,
                focusedContainerColor = LightPosPalette.inputBg,
                unfocusedContainerColor = LightPosPalette.inputBg,
                focusedTextColor = LightPosPalette.textMain,
                unfocusedTextColor = LightPosPalette.textMain,
                cursorColor = LightPosPalette.primary,
            ),
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            keyboardActions = KeyboardActions(
                onNext = { onImeAction() },
                onDone = { onImeAction() },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = label },
        )
    }
}
