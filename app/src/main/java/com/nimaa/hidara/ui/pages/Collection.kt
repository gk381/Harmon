package com.nimaa.hidara.ui.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nimaa.hidara.R
import com.nimaa.hidara.ui.components.Cover
import com.nimaa.hidara.ui.components.PageGutter
import com.nimaa.hidara.ui.components.TintPill
import com.nimaa.hidara.ui.theme.hidara

/**
 * The top of an album, playlist, mix or Liked songs: the cover centred and
 * lifted off the page, the name, who made it in the tint (tap for the artist),
 * a quiet line of details, then Play and Shuffle side by side. The cover
 * glows faintly behind it all, blurred.
 */
@Composable
fun CollectionHeader(
    title: String,
    cover: String?,
    lines: List<String>,
    onPlay: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    modifier: Modifier = Modifier,
    coverShape: Shape = MaterialTheme.shapes.large,
    onSubtitle: (() -> Unit)? = null,
    /** Drawn in place of [cover] (a mix's four covers). */
    art: (@Composable () -> Unit)? = null,
    /** The image blurred behind the header; the cover unless given. */
    backdrop: String? = cover,
    description: String? = null,
    /** A moving cover to play over [cover], once it has a frame to show. */
    motion: String? = null,
) {
    val sheet = com.nimaa.hidara.ui.player.LocalPlayerSheet.current
    val playerClosed by remember { derivedStateOf { (sheet?.offset ?: 1f) > 0.99f } }
    Box(modifier.fillMaxWidth()) {
        if (backdrop != null) {
            val blurs = android.os.Build.VERSION.SDK_INT >= 31 && !com.nimaa.hidara.ui.theme.Lite.on
            AsyncImage(
                backdrop, null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        alpha = if (blurs) 0.5f else 0.18f
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(0f to Color.Black, 0.55f to Color.Black.copy(alpha = 0.6f), 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                    }
                    .blur(80.dp, BlurredEdgeTreatment.Rectangle),
            )
        }
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(top = 60.dp, start = PageGutter, end = PageGutter),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(250.dp).shadow(28.dp, coverShape, ambientColor = Color.Black, spotColor = Color.Black)) {
                if (art != null) art() else Cover(cover, Modifier.size(250.dp), shape = coverShape)
                if (motion != null) {
                    Box(Modifier.size(250.dp).clip(coverShape)) {
                        com.nimaa.hidara.ui.player.MotionVideo(motion, playing = playerClosed, maxPixels = 720)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                title, style = MaterialTheme.typography.headlineSmall.copy(fontSize = MaterialTheme.typography.headlineSmall.fontSize * 1.05f),
                color = hidara.fg0, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
            lines.forEachIndexed { i, line ->
                val clickable = i == 0 && onSubtitle != null
                Text(
                    if (i == 0) line else line.uppercase(),
                    style = if (i == 0) MaterialTheme.typography.headlineSmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(500), fontSize = MaterialTheme.typography.headlineSmall.fontSize * 0.95f)
                    else MaterialTheme.typography.labelSmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(500)),
                    color = if (i == 0) hidara.accent else hidara.fg2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = if (i == 0) 2.dp else 6.dp).then(if (clickable) Modifier.clickable(onClick = onSubtitle!!) else Modifier),
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                onPlay?.let { TintPill(R.drawable.ph_play_fill, stringResource(R.string.play), it, Modifier.weight(1f)) }
                onShuffle?.let { TintPill(R.drawable.ph_shuffle, stringResource(R.string.shuffle), it, Modifier.weight(1f)) }
            }
            description?.takeIf { it.isNotBlank() }?.let { text ->
                var open by remember { mutableStateOf(false) }
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = hidara.fg2,
                    maxLines = if (open) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp).clickable { open = !open },
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

/** "12 songs, 48 minutes" and the like, under a list. */
@Composable
fun ListFooter(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = hidara.fg2,
        modifier = Modifier.padding(horizontal = PageGutter, vertical = 18.dp),
    )
}

fun totalMinutes(durations: List<Long?>): Int = (durations.sumOf { it ?: 0L } / 60_000).toInt()
