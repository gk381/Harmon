package com.nimaa.hidara.ui.player

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import com.nimaa.hidara.ui.components.Glyphs

/** The press answer shared by the transport: the glyph dips and a faint disc swells behind it. */
@Composable
private fun Pressable(size: Dp, label: String, onClick: () -> Unit, content: @Composable (Float) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val dip by animateFloatAsState(if (pressed) 0.84f else 1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "dip")
    val disc by animateFloatAsState(if (pressed) 1f else 0f, tween(if (pressed) 90 else 420), label = "disc")
    Box(
        Modifier.size(size * 2f).playerGlass(CircleShape).clickable(interaction, null, onClickLabel = label) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(size * 1.9f).graphicsLayer {
                scaleX = 0.6f + 0.4f * disc
                scaleY = 0.6f + 0.4f * disc
                alpha = disc
            }.clip(CircleShape).background(Color.White.copy(alpha = 0.12f)),
        )
        content(dip)
    }
}

/**
 * Play and pause, trading places: the outgoing shape shrinks and blurs away as
 * the incoming one grows sharp out of the same spot, on one spring, so a
 * quick double tap reverses smoothly rather than restarting.
 */
@Composable
fun PlayPauseButton(playing: Boolean, size: Dp, label: String, onClick: () -> Unit, busy: Boolean = false) {
    val p by animateFloatAsState(if (playing) 1f else 0f, spring(dampingRatio = 0.78f, stiffness = 520f), label = "pp")
    val busyAlpha by animateFloatAsState(if (busy) 0.5f else 1f, tween(200), label = "busy")
    Pressable(size, label, onClick) { dip ->
        Glyph(Glyphs.Play, size, alpha = (1f - p) * busyAlpha, scale = dip * (1f - 0.42f * p), blur = 7f * p)
        Glyph(Glyphs.Pause, size, alpha = p * busyAlpha, scale = dip * (0.58f + 0.42f * p), blur = 7f * (1f - p))
    }
}

@Composable
private fun Glyph(icon: androidx.compose.ui.graphics.vector.ImageVector, size: Dp, alpha: Float, scale: Float, blur: Float) {
    if (alpha <= 0.01f) return
    Icon(
        icon, null, tint = Color.White,
        modifier = Modifier.size(size).graphicsLayer {
            this.alpha = alpha
            scaleX = scale
            scaleY = scale
            if (Build.VERSION.SDK_INT >= 31 && blur > 0.3f && !com.nimaa.hidara.ui.theme.Lite.on) {
                val px = blur * density
                renderEffect = BlurEffect(px, px, TileMode.Decal)
            }
        },
    )
}

private val Conveyor = CubicBezierEasing(0.33f, 0f, 0.15f, 1f)

/**
 * Next and previous as a conveyor: on a tap the front arrow slides out and
 * shrinks away, the back one moves into its place and a new one grows in
 * behind it. Taps during a run queue at most one more.
 */
@Composable
fun SkipButton(forward: Boolean, size: Dp, label: String, onClick: () -> Unit) {
    val run = remember { Animatable(0f) }
    var asked by remember { mutableIntStateOf(0) }
    var done by remember { mutableIntStateOf(0) }
    LaunchedEffect(asked) {
        while (done < asked) {
            run.snapTo(0f)
            run.animateTo(1f, tween(560, easing = Conveyor))
            done++
            run.snapTo(0f)
        }
    }
    Pressable(size, label, onClick = {
        if (asked - done < 2) asked++
        onClick()
    }) { dip ->
        Canvas(Modifier.size(size).graphicsLayer { scaleX = dip; scaleY = dip }) {
            val unit = this.size.width / 24f
            scale(if (forward) 1f else -1f, 1f, pivot = Offset(this.size.width / 2, this.size.height / 2)) {
                scale(unit, unit, pivot = Offset.Zero) { conveyor(run.value) }
            }
        }
    }
}

/** The two arrows of ▶▶ at conveyor position [p]: 0 and 1 are the same still picture. */
private fun DrawScope.conveyor(p: Float) {
    // Back slot at x 2.6, front slot at x 12.4; each arrow is 9 wide
    val shift = 9.8f * p
    arrow(2.6f + shift, 1f)                           // back arrow moving to the front
    arrow(12.4f + shift, 1f - p, alpha = 1f - p)      // front arrow leaving
    if (p > 0f) arrow(2.6f, p, alpha = p)             // new arrow growing in at the back
}

private fun DrawScope.arrow(left: Float, scale: Float, alpha: Float = 1f) {
    if (scale <= 0.01f || alpha <= 0.01f) return
    val path = Path().apply {
        moveTo(left, 6.4f)
        lineTo(left + 9f, 12f)
        lineTo(left, 17.6f)
        close()
    }
    val color = Color.White.copy(alpha = alpha)
    scale(scale, scale, pivot = Offset(left + 4f, 12f)) {
        drawPath(path, color, style = Fill)
        drawPath(path, color, style = Stroke(width = 2.4f, join = StrokeJoin.Round))
    }
}
