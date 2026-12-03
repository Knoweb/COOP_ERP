package lk.coopfed.knoweb.till.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Cash Pay-out modal dialog reusing the approved Cash Drop modal frame, currency input,
 * mandatory reason field, and footer actions while preserving [TillController.recordPayout].
 */
@Composable
internal fun CashPayOutDialog(
    c: TillController,
    close: () -> Unit,
) {
    CashMovementFormDialog(
        c = c,
        config = CashMovementModalConfig(
            title = "Cash Pay-out",
            description = "Record a cash payment made from the till drawer.",
            closeDescription = "Close Cash Pay-out dialog",
            amountHeading = "Pay-out amount",
            emptyAmountMessage = "Enter the pay-out amount.",
            reasonExample = "Example: Cleaning supplies or courier fee.",
            infoNote = "A cash pay-out slip will be printed after confirmation.",
        ),
        icon = { CashOutStrokeIcon(LightPosPalette.primary) },
        onSubmit = { amount, reason -> c.recordPayout(amount, reason, close) },
        close = close,
    )
}

@Composable
private fun CashOutStrokeIcon(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Banknote / drawer tray base in lower-left portion
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.12f, h * 0.36f),
            size = Size(w * 0.62f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
            style = stroke,
        )
        drawCircle(
            color = color,
            radius = w * 0.10f,
            center = Offset(w * 0.43f, h * 0.58f),
            style = stroke,
        )
        // Outbound arrow rising top-right
        drawLine(
            color = color,
            start = Offset(w * 0.56f, h * 0.36f),
            end = Offset(w * 0.84f, h * 0.14f),
            strokeWidth = w * 0.095f,
            cap = StrokeCap.Round,
        )
        val arrowHead = Path().apply {
            moveTo(w * 0.64f, h * 0.14f)
            lineTo(w * 0.84f, h * 0.14f)
            lineTo(w * 0.84f, h * 0.34f)
        }
        drawPath(arrowHead, color = color, style = stroke)
    }
}
