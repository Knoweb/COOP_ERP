package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lk.coopfed.knoweb.till.core.TillPolicy

private data class ShopOperationSpec(
    val id: String,
    val docCode: String,
    val title: String,
    val description: String,
    val requiredPermission: String,
    val onOpen: () -> Unit,
    val icon: @Composable (Color) -> Unit,
)

/**
 * Redesigned Shop Management Mode dashboard matching the light Co-op ERP Sales workspace.
 * Surfaces terminal Primary/Secondary authorization, live offline sync context, operator
 * permissions, and a responsive operation grid for the five shop inventory workflows.
 */
@Composable
internal fun ShopMgmtHomeScreen(c: TillController) {
    val uiFont = rememberPosFontFamily()
    val scrollState = rememberScrollState()

    val operations = remember(c) {
        listOf(
            ShopOperationSpec(
                id = "count",
                docCode = "CNT",
                title = "Stock Count",
                description = "Record physical stock counts and submit location counts.",
                requiredPermission = TillPolicy.COUNT_RECORD_PERMISSION,
                onOpen = { c.openShopCountScreen() },
                icon = { color -> ClipboardCountStrokeIcon(color) },
            ),
            ShopOperationSpec(
                id = "writeoff",
                docCode = "WOF",
                title = "Write-off",
                description = "Record damaged, spoiled, or expired stock.",
                requiredPermission = TillPolicy.WRITEOFF_REQUEST_PERMISSION,
                onOpen = { c.openShopWriteOffScreen() },
                icon = { color -> WriteOffStrokeIcon(color) },
            ),
            ShopOperationSpec(
                id = "repack",
                docCode = "RPK",
                title = "Repack",
                description = "Record stock repacking operations.",
                requiredPermission = TillPolicy.REPACK_EXECUTE_PERMISSION,
                onOpen = { c.openShopRepackScreen() },
                icon = { color -> RepackStrokeIcon(color) },
            ),
            ShopOperationSpec(
                id = "transfer",
                docCode = "TRF",
                title = "Stock Transfer",
                description = "Transfer stock between authorized locations.",
                requiredPermission = TillPolicy.TRANSFER_ISSUE_PERMISSION,
                onOpen = { c.openShopTransferScreen() },
                icon = { color -> TransferArrowsStrokeIcon(color) },
            ),
            ShopOperationSpec(
                id = "grn",
                docCode = "GRN",
                title = "Receive Goods (GRN)",
                description = "Record goods received from deliveries.",
                requiredPermission = TillPolicy.GRN_CONFIRM_PERMISSION,
                onOpen = { c.openShopGrnScreen() },
                icon = { color -> DeliveryGrnStrokeIcon(color) },
            ),
        )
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
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp, vertical = 14.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            val columnCount = when {
                maxWidth >= 960.dp -> 3
                maxWidth >= 640.dp -> 2
                else -> 1
            }

            Column(
                modifier = Modifier
                    .widthIn(max = 1160.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ShopDashboardFeedbackBanner(c = c, uiFont = uiFont)

                ShopDashboardHeaderCard(c = c, uiFont = uiFont)

                TerminalAuthorizationBanner(c = c, uiFont = uiFont)

                ShopOperationsSectionHeader(
                    c = c,
                    permittedCount = operations.count { operatorHasShopPermission(c, it.requiredPermission) },
                    totalCount = operations.size,
                    uiFont = uiFont,
                )

                ShopOperationsGrid(
                    c = c,
                    operations = operations,
                    columns = columnCount,
                    uiFont = uiFont,
                )
            }
        }
    }
}

private fun operatorHasShopPermission(c: TillController, permission: String): Boolean {
    val op = c.operator ?: return true
    if (op.permissions.isEmpty()) return true
    return TillPolicy.SUPERVISOR_PERMISSION in op.permissions || permission in op.permissions
}

@Composable
private fun ShopDashboardFeedbackBanner(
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp),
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
private fun ShopDashboardHeaderCard(
    c: TillController,
    uiFont: FontFamily,
) {
    val status = c.status
    val lane = c.primaryTillPosition ?: 1
    val connectivityLabel = when (status.online) {
        true -> "Online"
        false -> "Offline mode"
        null -> "Offline ready"
    }
    val (connFg, connBg, connBorder, connDot) = when (status.online) {
        true -> listOf(
            LightPosPalette.issuedText,
            LightPosPalette.issuedBg,
            LightPosPalette.issuedBorder,
            LightPosPalette.issuedText,
        )
        false -> listOf(
            LightPosPalette.disputedText,
            LightPosPalette.disputedBg,
            LightPosPalette.disputedBorder,
            LightPosPalette.disputedText,
        )
        null -> listOf(
            LightPosPalette.textMuted,
            Color(0xFFF1F5F9),
            LightPosPalette.headerBorder,
            LightPosPalette.textMuted,
        )
    }

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, LightPosPalette.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = LightPosPalette.pillBlushBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, LightPosPalette.pillBlushBorder),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        ShopOpsStrokeIcon(color = LightPosPalette.primary)
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Shop Management",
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
                                text = "Back-office mode",
                                color = LightPosPalette.secondary,
                                fontFamily = uiFont,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = "Manage stock and daily shop operations.",
                        color = LightPosPalette.textMuted,
                        fontFamily = uiFont,
                        fontSize = 12.5.sp,
                    )
                }
            }

            HorizontalDivider(color = LightPosPalette.divider)

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ContextMetricPill(
                    label = "Shop",
                    value = c.shopName,
                    uiFont = uiFont,
                )
                ContextMetricPill(
                    label = "Till",
                    value = "Lane $lane · ${c.tillLabel}",
                    uiFont = uiFont,
                )
                c.operatorName?.let { operator ->
                    ContextMetricPill(
                        label = "Operator",
                        value = operator,
                        accent = LightPosPalette.primary,
                        uiFont = uiFont,
                    )
                }
                LightStatusPill(
                    uiFont = uiFont,
                    text = "$connectivityLabel · ${status.pendingFacts} pending · v${status.snapshotVersion}",
                    textColor = connFg,
                    bgColor = connBg,
                    borderColor = connBorder,
                    dotColor = connDot,
                )
            }
        }
    }
}

@Composable
private fun ContextMetricPill(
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
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = "$label:",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = value,
                color = accent,
                fontFamily = uiFont,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TerminalAuthorizationBanner(
    c: TillController,
    uiFont: FontFamily,
) {
    val isPrimary = c.isPrimaryTill
    val pos = c.primaryTillPosition ?: 1

    val title = if (isPrimary) {
        "PRIMARY TILL (Lane $pos) · Location-series issuance enabled"
    } else {
        "SECONDARY TILL (Lane $pos) · Location-series documents restricted to Primary Till."
    }
    val detail = if (isPrimary) {
        "Stock counts, write-offs, repacks, transfers, and GRN confirmations issue offline with dense location numbers."
    } else {
        "This till cannot issue location-series documents. Operations may be reviewed here, but submission is disabled and must be completed on the Primary Till."
    }

    val fg = if (isPrimary) LightPosPalette.issuedText else LightPosPalette.disputedText
    val bg = if (isPrimary) LightPosPalette.issuedBg else LightPosPalette.disputedBg
    val border = if (isPrimary) LightPosPalette.issuedBorder else LightPosPalette.disputedBorder

    Surface(
        color = bg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("shopTerminalAuthorizationBanner"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                color = Color.White.copy(alpha = 0.85f),
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, border),
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isPrimary) {
                        PrimaryCheckShieldIcon(color = fg)
                    } else {
                        SecondaryWarningIcon(color = fg)
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    color = fg,
                    fontFamily = uiFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = detail,
                    color = LightPosPalette.labelText,
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                )
            }

            Surface(
                color = Color.White,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, border),
            ) {
                Text(
                    text = if (isPrimary) "Primary authorized" else "Submission locked",
                    color = fg,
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
private fun ShopOperationsSectionHeader(
    c: TillController,
    permittedCount: Int,
    totalCount: Int,
    uiFont: FontFamily,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "Shop Operations",
            color = LightPosPalette.textMain,
            fontFamily = uiFont,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.ExtraBold,
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (c.status.pendingFacts > 0 || c.status.online == false) {
                Surface(
                    color = LightPosPalette.pillIndigoBg,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, LightPosPalette.pillIndigoBorder),
                ) {
                    Text(
                        text = if (c.status.pendingFacts > 0) {
                            "${c.status.pendingFacts} queued offline · preserved locally"
                        } else {
                            "Offline queue ready"
                        },
                        color = LightPosPalette.secondary,
                        fontFamily = uiFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }
            Text(
                text = "$permittedCount of $totalCount permitted",
                color = LightPosPalette.textMuted,
                fontFamily = uiFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ShopOperationsGrid(
    c: TillController,
    operations: List<ShopOperationSpec>,
    columns: Int,
    uiFont: FontFamily,
) {
    val rows = remember(operations, columns) { operations.chunked(columns) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("shopOperationsGrid_$columns"),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        for (rowItems in rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (op in rowItems) {
                    val hasPermission = operatorHasShopPermission(c, op.requiredPermission)
                    val enabled = hasPermission && !c.busy
                    ShopOperationCard(
                        spec = op,
                        isPrimaryTill = c.isPrimaryTill,
                        hasPermission = hasPermission,
                        enabled = enabled,
                        uiFont = uiFont,
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(columns - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ShopOperationCard(
    spec: ShopOperationSpec,
    isPrimaryTill: Boolean,
    hasPermission: Boolean,
    enabled: Boolean,
    uiFont: FontFamily,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val highlighted = enabled && (hovered || focused)

    val containerColor = when {
        !hasPermission -> Color(0xFFF8FAFC)
        highlighted -> Color(0xFFFFFBFD)
        else -> Color.White
    }
    val borderColor = when {
        !hasPermission -> LightPosPalette.headerBorder
        highlighted -> LightPosPalette.primary
        !isPrimaryTill -> LightPosPalette.disputedBorder.copy(alpha = 0.85f)
        else -> LightPosPalette.cardBorder
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(15.dp),
        shadowElevation = if (!hasPermission) 0.dp else if (highlighted) 6.dp else 2.dp,
        border = BorderStroke(if (highlighted) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .height(148.dp)
            .clip(RoundedCornerShape(15.dp))
            .hoverable(interactionSource = interaction, enabled = enabled)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClickLabel = "Open ${spec.title}",
                onClick = spec.onOpen,
            )
            .let { if (enabled) it.pointerHoverIcon(PointerIcon.Hand) else it }
            .semantics {
                contentDescription = spec.title
                role = Role.Button
            }
            .testTag("shopCard_${spec.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    color = when {
                        !hasPermission -> LightPosPalette.disabledBg
                        highlighted -> LightPosPalette.primary
                        else -> LightPosPalette.pillBlushBg
                    },
                    shape = RoundedCornerShape(11.dp),
                    border = BorderStroke(
                        1.dp,
                        when {
                            !hasPermission -> LightPosPalette.disabledBorder
                            highlighted -> LightPosPalette.primary
                            else -> LightPosPalette.pillBlushBorder
                        },
                    ),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        spec.icon(
                            when {
                                !hasPermission -> LightPosPalette.disabledText
                                highlighted -> Color.White
                                else -> LightPosPalette.primary
                            },
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!hasPermission) {
                        Surface(
                            color = LightPosPalette.disabledBg,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, LightPosPalette.disabledBorder),
                        ) {
                            Text(
                                text = "Restricted",
                                color = LightPosPalette.disabledText,
                                fontFamily = uiFont,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    } else if (!isPrimaryTill) {
                        Surface(
                            color = LightPosPalette.disputedBg,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, LightPosPalette.disputedBorder),
                        ) {
                            Text(
                                text = "Primary Till only",
                                color = LightPosPalette.disputedText,
                                fontFamily = uiFont,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }

                    Surface(
                        color = if (hasPermission) LightPosPalette.pillIndigoBg else Color(0xFFF1F5F9),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(
                            1.dp,
                            if (hasPermission) LightPosPalette.pillIndigoBorder else LightPosPalette.headerBorder,
                        ),
                    ) {
                        Text(
                            text = spec.docCode,
                            color = if (hasPermission) LightPosPalette.secondary else LightPosPalette.disabledText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = spec.title,
                    color = if (hasPermission) LightPosPalette.textMain else LightPosPalette.disabledText,
                    fontFamily = uiFont,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = spec.description,
                    color = if (hasPermission) LightPosPalette.textMuted else LightPosPalette.placeholderText,
                    fontFamily = uiFont,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = when {
                        !hasPermission -> "Permission required (${spec.requiredPermission})"
                        !isPrimaryTill -> "View workflow (submit on Primary)"
                        else -> "Open workspace"
                    },
                    color = when {
                        !hasPermission -> LightPosPalette.disabledText
                        !isPrimaryTill -> LightPosPalette.disputedText
                        highlighted -> LightPosPalette.primary
                        else -> LightPosPalette.secondary
                    },
                    fontFamily = uiFont,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )

                if (hasPermission) {
                    ArrowRightStrokeIcon(
                        color = if (highlighted) LightPosPalette.primary else LightPosPalette.secondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ShopOpsStrokeIcon(color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(color, Offset(w * 0.14f, h * 0.14f), Size(w * 0.30f, h * 0.30f), CornerRadius(w * 0.06f), style = s)
        drawRoundRect(color, Offset(w * 0.56f, h * 0.14f), Size(w * 0.30f, h * 0.30f), CornerRadius(w * 0.06f), style = s)
        drawRoundRect(color, Offset(w * 0.14f, h * 0.56f), Size(w * 0.30f, h * 0.30f), CornerRadius(w * 0.06f), style = s)
        drawRoundRect(color, Offset(w * 0.56f, h * 0.56f), Size(w * 0.30f, h * 0.30f), CornerRadius(w * 0.06f), style = s)
    }
}

@Composable
private fun ClipboardCountStrokeIcon(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(color, Offset(w * 0.20f, h * 0.20f), Size(w * 0.60f, h * 0.68f), CornerRadius(w * 0.08f), style = s)
        drawRoundRect(color, Offset(w * 0.36f, h * 0.10f), Size(w * 0.28f, h * 0.14f), CornerRadius(w * 0.04f), style = s)
        drawLine(color, Offset(w * 0.33f, h * 0.44f), Offset(w * 0.67f, h * 0.44f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.33f, h * 0.60f), Offset(w * 0.67f, h * 0.60f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.33f, h * 0.74f), Offset(w * 0.54f, h * 0.74f), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
    }
}

@Composable
private fun WriteOffStrokeIcon(color: Color) {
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
private fun RepackStrokeIcon(color: Color) {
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
private fun TransferArrowsStrokeIcon(color: Color) {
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
private fun DeliveryGrnStrokeIcon(color: Color) {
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

@Composable
private fun PrimaryCheckShieldIcon(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = w * 0.105f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val shield = Path().apply {
            moveTo(w * 0.50f, h * 0.12f)
            lineTo(w * 0.82f, h * 0.26f)
            lineTo(w * 0.80f, h * 0.56f)
            lineTo(w * 0.50f, h * 0.88f)
            lineTo(w * 0.20f, h * 0.56f)
            lineTo(w * 0.18f, h * 0.26f)
            close()
        }
        drawPath(shield, color = color, style = s)
        val check = Path().apply {
            moveTo(w * 0.36f, h * 0.50f)
            lineTo(w * 0.47f, h * 0.61f)
            lineTo(w * 0.66f, h * 0.40f)
        }
        drawPath(check, color = color, style = s)
    }
}

@Composable
private fun SecondaryWarningIcon(color: Color) {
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
private fun ArrowRightStrokeIcon(color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = w * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(color, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.78f, h * 0.50f), strokeWidth = w * 0.13f, cap = StrokeCap.Round)
        val head = Path().apply {
            moveTo(w * 0.56f, h * 0.26f)
            lineTo(w * 0.80f, h * 0.50f)
            lineTo(w * 0.56f, h * 0.74f)
        }
        drawPath(head, color = color, style = s)
    }
}
