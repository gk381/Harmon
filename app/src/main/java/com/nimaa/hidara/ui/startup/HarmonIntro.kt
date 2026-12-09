package com.nimaa.hidara.ui.startup

import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.graphics.PathParser
import com.nimaa.hidara.R

private class Letter(data: String) {
    val path: Path = requireNotNull(PathParser.createPathFromPathData(data))
    val measure = PathMeasure(path, false)
    val length: Float = run {
        var total = 0f
        do { total += measure.length } while (measure.nextContour())
        total
    }
    private val partial = Path()
    fun trace(fraction: Float): Path {
        partial.reset()
        measure.setPath(path, false)
        var remaining = fraction.coerceIn(0f, 1f) * length
        do {
            if (remaining <= 0f) break
            val segment = minOf(remaining, measure.length)
            measure.getSegment(0f, segment, partial, true)
            remaining -= segment
        } while (measure.nextContour())
        return partial
    }
}

private fun smooth(value: Float): Float = FastOutSlowInEasing.transform(value.coerceIn(0f, 1f))

/** A local, vector-based startup sequence; no network or video decoding. */
@Composable
fun HarmonIntro(start: Boolean, onFinished: () -> Unit) {
    val context = LocalContext.current
    val finish = rememberUpdatedState(onFinished)
    val progress = remember { Animatable(0f) }
    val opacity = remember { Animatable(1f) }
    val letters = remember { wordmarkPaths.map(::Letter) }
    val wordBounds = remember(letters) {
        val bounds = RectF()
        val glyph = RectF()
        letters.forEach { letter ->
            letter.path.computeBounds(glyph, true)
            bounds.union(glyph)
        }
        bounds
    }
    val icon = remember(context) {
        BitmapFactory.decodeResource(context.resources, R.drawable.harmon_intro_icon)
    }
    val ink = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(233, 232, 235)
            strokeWidth = 24f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }
    val iconPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val dest = remember { RectF() }
    BackHandler { finish.value() }
    LaunchedEffect(start) {
        if (!start) return@LaunchedEffect
        // Six overlapping strokes, followed by a centered glass icon reveal.
        // Animatable respects the system animator duration scale.
        progress.animateTo(1f, tween(1750, easing = LinearEasing))
        opacity.animateTo(0f, tween(240, easing = FastOutSlowInEasing))
        finish.value()
    }
    Canvas(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = opacity.value }
            .semantics { contentDescription = "Harmon" }
            .pointerInput(Unit) {
                // Prevent accidental taps on the already-composed home screen during intro.
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            }
    ) {
        val t = progress.value
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.drawColor(android.graphics.Color.BLACK)
            // Center the vertical lockup using the actual visible glyph bounds.
            val iconSide = 1500f
            val gap = 260f
            val lockupWidth = maxOf(wordBounds.width(), iconSide)
            val lockupHeight = iconSide + gap + wordBounds.height()
            val unit = minOf(size.width * 0.76f / lockupWidth, size.height * 0.40f / lockupHeight)
            val left = size.width / 2f - wordBounds.centerX() * unit
            val baseline = size.height / 2f - (wordBounds.top - gap - iconSide + wordBounds.bottom) / 2f * unit
            native.save()
            native.translate(left, baseline)
            native.scale(unit, unit)
            letters.forEachIndexed { i, letter ->
                val local = (t - i * 0.108f) / 0.23f
                if (local > 0f) {
                    val draw = smooth(local / 0.82f)
                    val fill = smooth((local - 0.64f) / 0.36f)
                    if (fill < 1f) {
                        ink.style = Paint.Style.STROKE
                        ink.alpha = ((1f - fill) * 235).toInt()
                        native.drawPath(letter.trace(draw), ink)
                    }
                    if (fill > 0f) {
                        ink.style = Paint.Style.FILL
                        ink.alpha = (fill * 255).toInt()
                        native.drawPath(letter.path, ink)
                    }
                }
            }
            val reveal = smooth((t - 0.77f) / 0.23f)
            if (reveal > 0f && icon != null) {
                val side = iconSide * (0.86f + 0.14f * reveal)
                val centerX = wordBounds.centerX()
                val centerY = wordBounds.top - gap - iconSide / 2f - (1f - reveal) * 90f
                dest.set(centerX - side / 2, centerY - side / 2, centerX + side / 2, centerY + side / 2)
                iconPaint.alpha = (255f * reveal).toInt()
                native.drawBitmap(icon, null, dest, iconPaint)
            }
            native.restore()
        }
    }
}
