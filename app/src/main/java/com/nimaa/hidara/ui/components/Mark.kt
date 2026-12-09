package com.nimaa.hidara.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Harmon: a waveform H, scaled to the existing brand slot. */
@Composable
fun Mark(modifier: Modifier = Modifier, size: Dp = 28.dp, ink: Brush = MarkInk) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 660f
        scale(s, s, pivot = Offset.Zero) {
            translate(-182f, -182f) {
                val line = Path().apply {
                    moveTo(282f, 280f); lineTo(282f, 744f)
                    moveTo(742f, 280f); lineTo(742f, 744f)
                    moveTo(282f, 512f); lineTo(410f, 512f)
                    lineTo(480f, 398f); lineTo(550f, 626f)
                    lineTo(620f, 512f); lineTo(742f, 512f)
                }
                drawPath(line, ink, style = Stroke(width = 68f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
        }
    }
}

val MarkInk = Brush.linearGradient(
    0f to Color(0xFFFFFFFF),
    0.55f to Color(0xFFFFE6D6),
    1f to Color(0xFFFFB98A),
    start = Offset(280f, 830f),
    end = Offset(720f, 230f),
)
