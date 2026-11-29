package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.MeasurementLevel
import com.example.model.VariableType
import com.example.ui.theme.NominalBlue
import com.example.ui.theme.NominalGreen
import com.example.ui.theme.NominalRed
import com.example.ui.theme.OrdinalBarsBlue
import com.example.ui.theme.ScaleGold

@Composable
fun MeasurementIcon(
    measure: MeasurementLevel,
    type: VariableType,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    val textMeasurer = rememberTextMeasurer()
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        when (measure) {
            MeasurementLevel.SCALE -> {
                // Diagonal ruler
                val path = Path().apply {
                    moveTo(w * 0.12f, h * 0.72f)
                    lineTo(w * 0.72f, h * 0.12f)
                    lineTo(w * 0.88f, h * 0.28f)
                    lineTo(w * 0.28f, h * 0.88f)
                    close()
                }
                drawPath(path, color = ScaleGold)
                drawPath(path, color = Color(0xFF92400E), style = Stroke(width = 1.1f))
                // Ruler ticks
                for (i in 1..3) {
                    val f = i * 0.2f
                    val x = w * (0.18f + f * 0.7f)
                    val y = h * (0.74f - f * 0.7f)
                    drawLine(
                        color = Color(0xFF78350F),
                        start = Offset(x, y),
                        end = Offset(x + w * 0.08f, y + h * 0.08f),
                        strokeWidth = 1.1f
                    )
                }
            }
            MeasurementLevel.ORDINAL -> {
                // Three ascending bars
                val barW = w * 0.22f
                drawRoundRect(
                    color = NominalRed,
                    topLeft = Offset(w * 0.08f, h * 0.58f),
                    size = Size(barW, h * 0.30f),
                    cornerRadius = CornerRadius(2f, 2f)
                )
                drawRoundRect(
                    color = NominalGreen,
                    topLeft = Offset(w * 0.36f, h * 0.38f),
                    size = Size(barW, h * 0.50f),
                    cornerRadius = CornerRadius(2f, 2f)
                )
                drawRoundRect(
                    color = OrdinalBarsBlue,
                    topLeft = Offset(w * 0.64f, h * 0.16f),
                    size = Size(barW, h * 0.72f),
                    cornerRadius = CornerRadius(2f, 2f)
                )
            }
            MeasurementLevel.NOMINAL -> {
                // Three overlapping Venn circles
                val r = w * 0.23f
                drawCircle(color = NominalRed, radius = r, center = Offset(w * 0.34f, h * 0.35f))
                drawCircle(color = NominalGreen, radius = r, center = Offset(w * 0.60f, h * 0.42f))
                drawCircle(color = NominalBlue, radius = r, center = Offset(w * 0.42f, h * 0.62f))
            }
        }

        if (type == VariableType.STRING) {
            drawCircle(
                color = Color(0xFFFDE68A),
                radius = w * 0.22f,
                center = Offset(w * 0.78f, h * 0.78f)
            )
            drawCircle(
                color = Color(0xFFB45309),
                radius = w * 0.22f,
                center = Offset(w * 0.78f, h * 0.78f),
                style = Stroke(width = 1f)
            )
            val measured = textMeasurer.measure(
                "a",
                style = TextStyle(fontSize = (size.value * 0.34f).sp, fontWeight = FontWeight.Bold, color = Color(0xFF78350F))
            )
            drawText(
                measured,
                topLeft = Offset(w * 0.78f - measured.size.width / 2f, h * 0.78f - measured.size.height / 2f)
            )
        } else if (type == VariableType.DATE) {
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(w * 0.52f, h * 0.52f),
                size = Size(w * 0.42f, h * 0.42f),
                cornerRadius = CornerRadius(2f, 2f)
            )
            drawRoundRect(
                color = Color(0xFF1D4ED8),
                topLeft = Offset(w * 0.52f, h * 0.52f),
                size = Size(w * 0.42f, h * 0.14f)
            )
            drawRoundRect(
                color = Color(0xFF334155),
                topLeft = Offset(w * 0.52f, h * 0.52f),
                size = Size(w * 0.42f, h * 0.42f),
                style = Stroke(width = 1f)
            )
        }
    }
}
