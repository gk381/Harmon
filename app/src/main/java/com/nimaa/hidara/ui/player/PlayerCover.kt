package com.nimaa.hidara.ui.player

import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nimaa.hidara.R
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.player.PlayerHub
import com.nimaa.hidara.ui.components.Cover
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How the cover sits in Now Playing: across the whole top, as a card, or as a turning record. */
enum class PlayerStyle {
    Full, Card, Vinyl;

    companion object {
        /** Older settings said Classic for what is now Full. */
        fun of(name: String): PlayerStyle = entries.firstOrNull { it.name == name } ?: Full
    }
}

/** The record's grooves and label hole, over the cover. */
@Composable
internal fun VinylGrooves() {
    Canvas(Modifier.fillMaxSize()) {
        val r = size.minDimension / 2
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(Color.Black.copy(alpha = 0.28f), radius = r, center = c)
        var ring = r * 0.96f
        while (ring > r * 0.36f) {
            drawCircle(Color.Black.copy(alpha = 0.18f), radius = ring, center = c, style = Stroke(width = 1.2f))
            ring -= r * 0.035f
        }
        drawCircle(Color.Black.copy(alpha = 0.55f), radius = r * 0.08f, center = c)
        drawCircle(Color.White.copy(alpha = 0.08f), radius = r * 0.34f, center = c, style = Stroke(width = 2f))
    }
}

/** Little hearts that fly up from the like button each time [trigger] changes to a new value. */
@Composable
fun HeartBurst(trigger: Int, tint: Color, modifier: Modifier = Modifier) {
    if (trigger == 0) return
    val hearts = remember(trigger) {
        List(8) { Triple(Random.nextFloat() * 120f - 150f, 60f + Random.nextFloat() * 70f, 0.6f + Random.nextFloat() * 0.6f) }
    }
    val progress = remember(trigger) { Animatable(0f) }
    LaunchedEffect(trigger) {
        launch { progress.animateTo(1f, tween(900)) }
    }
    if (progress.value >= 1f) return
    Box(modifier, contentAlignment = Alignment.Center) {
        val p = progress.value
        for ((angle, reach, scale) in hearts) {
            val rad = Math.toRadians(angle.toDouble())
            Icon(
                painterResource(R.drawable.ph_heart_fill),
                null,
                tint = tint,
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer {
                        translationX = (cos(rad) * reach * p).toFloat() * density
                        translationY = (sin(rad) * reach * p).toFloat() * density
                        scaleX = scale * (1f - p * 0.3f)
                        scaleY = scale * (1f - p * 0.3f)
                        alpha = 1f - p
                    },
            )
        }
    }
}
