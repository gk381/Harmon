package com.nimaa.hidara.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The transport glyphs, drawn for the player: solid shapes with softly
 * rounded corners (a fill plus a round-joined stroke of the same colour),
 * heavier than the icon set so they read as the main controls.
 */
object Glyphs {
    private fun glyph(name: String, block: ImageVector.Builder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(block).build()

    private fun ImageVector.Builder.soft(points: List<Pair<Float, Float>>) = path(
        fill = SolidColor(Color.Black),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2.4f,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(points[0].first, points[0].second)
        points.drop(1).forEach { (x, y) -> lineTo(x, y) }
        close()
    }

    private fun ImageVector.Builder.bar(left: Float, right: Float, top: Float, bottom: Float, r: Float) = path(fill = SolidColor(Color.Black)) {
        moveTo(left + r, top)
        lineTo(right - r, top)
        quadTo(right, top, right, top + r)
        lineTo(right, bottom - r)
        quadTo(right, bottom, right - r, bottom)
        lineTo(left + r, bottom)
        quadTo(left, bottom, left, bottom - r)
        lineTo(left, top + r)
        quadTo(left, top, left + r, top)
        close()
    }

    val Play: ImageVector = glyph("Play") { soft(listOf(6.6f to 4.6f, 19.6f to 12f, 6.6f to 19.4f)) }

    val Pause: ImageVector = glyph("Pause") {
        bar(5.2f, 9.8f, 3.8f, 20.2f, 1.6f)
        bar(14.2f, 18.8f, 3.8f, 20.2f, 1.6f)
    }

    val Forward: ImageVector = glyph("Forward") {
        soft(listOf(2.6f to 6.4f, 11.6f to 12f, 2.6f to 17.6f))
        soft(listOf(12.4f to 6.4f, 21.4f to 12f, 12.4f to 17.6f))
    }

    val Backward: ImageVector = glyph("Backward") {
        soft(listOf(21.4f to 6.4f, 12.4f to 12f, 21.4f to 17.6f))
        soft(listOf(11.6f to 6.4f, 2.6f to 12f, 11.6f to 17.6f))
    }
}
