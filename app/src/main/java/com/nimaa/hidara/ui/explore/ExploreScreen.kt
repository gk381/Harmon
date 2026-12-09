package com.nimaa.hidara.ui.explore

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.nimaa.hidara.R
import com.nimaa.hidara.data.model.Category
import com.nimaa.hidara.graph
import com.nimaa.hidara.ui.Load
import com.nimaa.hidara.ui.LocalNav
import com.nimaa.hidara.ui.components.ErrorState
import com.nimaa.hidara.ui.components.PageGutter
import com.nimaa.hidara.ui.components.SectionHeader
import com.nimaa.hidara.ui.components.ShelfRow
import com.nimaa.hidara.ui.components.SkeletonShelf
import com.nimaa.hidara.ui.components.TabPage
import com.nimaa.hidara.ui.components.bounceClick
import com.nimaa.hidara.ui.home.openItem
import com.nimaa.hidara.ui.rememberLoad
import com.nimaa.hidara.ui.theme.hidara
import kotlin.math.abs

/**
 * Explore: where to go when there's nothing in mind. New releases and the
 * charts up top, then every mood and genre as a coloured tile, then what's
 * new on YouTube Music.
 */
@Composable
fun ExploreScreen() {
    val graph = LocalContext.current.graph
    val nav = LocalNav.current
    val modePrefs by graph.settings.prefs.collectAsState()
    val page = rememberLoad("explore" to modePrefs.musicOnly) { graph.music.explore() }
    val moods = rememberLoad("moods") { graph.music.moodsAndGenres() }

    TabPage(title = stringResource(R.string.tab_explore)) {
        when (val state = page.state) {
            is Load.Loading -> item { Column(verticalArrangement = Arrangement.spacedBy(28.dp)) { repeat(2) { SkeletonShelf() } } }
            is Load.Failed -> item { ErrorState(state.message, page.retry, Modifier.padding(top = 12.dp)) }
            is Load.Ready -> {
                val explore = state.value
                val shortcuts = explore.shortcuts.filter { it.browseId != "FEmusic_moods_and_genres" }
                if (shortcuts.isNotEmpty()) {
                    item(key = "shortcuts") {
                        Row(Modifier.padding(horizontal = PageGutter, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            shortcuts.forEach { c ->
                                Shortcut(c, Modifier.weight(1f)) { nav.category(c.browseId, c.params, c.title) }
                            }
                        }
                        Spacer(Modifier.height(26.dp))
                    }
                }
                items(explore.shelves.size, key = { "s" + explore.shelves[it].title }) { i ->
                    ShelfRow(explore.shelves[i], onItem = { openItem(it, nav, graph.player) })
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
        val groups = (moods.state as? Load.Ready)?.value.orEmpty()
        for ((title, tiles) in groups) {
            item(key = "g$title") {
                SectionHeader(title.ifBlank { stringResource(R.string.explore_moods) })
                Spacer(Modifier.height(12.dp))
            }
            items(tiles.chunked(2).size, key = { "g$title$it" }) { row ->
                val pair = tiles.chunked(2)[row]
                Row(Modifier.padding(horizontal = PageGutter, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { c -> CategoryTile(c, Modifier.weight(1f)) { nav.category(c.browseId, c.params, c.title) } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            item(key = "gap$title") { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** New releases, Charts: a tinted pill with its glyph. */
@Composable
private fun Shortcut(category: Category, modifier: Modifier, onClick: () -> Unit) {
    val icon = when {
        category.browseId.contains("charts") -> R.drawable.ph_chart_bar_fill
        category.browseId.contains("new_releases") -> R.drawable.ph_sparkle_fill
        else -> R.drawable.ph_compass_fill
    }
    Row(
        modifier.height(52.dp).clip(MaterialTheme.shapes.medium).background(hidara.bg1).bounceClick(scale = 0.97f, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = hidara.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(category.title, style = MaterialTheme.typography.titleSmall, color = hidara.fg0, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A mood or genre: a flat colour (YouTube Music's own, deepened so white
 * reads on it) with a pale outline emblem in the corner and the name at the
 * bottom. The emblem is picked from the name, so the same mood always gets
 * the same one.
 */
@Composable
fun CategoryTile(category: Category, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val base = category.color?.let { Color(it.toInt()) } ?: palette[abs(category.title.hashCode()) % palette.size]
    val fill = androidx.compose.runtime.remember(base) { deepen(base) }
    Box(
        modifier.aspectRatio(1.62f).clip(MaterialTheme.shapes.medium).background(fill).bounceClick(scale = 0.97f, onClick = onClick),
    ) {
        Emblem(abs(category.title.hashCode()) % 4, Modifier.fillMaxSize(), order = abs(category.title.hashCode() / 4))
        Text(
            category.title,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = MaterialTheme.typography.titleSmall.fontSize * 1.05f),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
        )
    }
}

private val palette = listOf(
    Color(0xFFE8562A), Color(0xFF2D7FF9), Color(0xFF8E44AD), Color(0xFF16A085),
    Color(0xFFD35400), Color(0xFFC0392B), Color(0xFF2C3E50), Color(0xFF27AE60),
)

/** Deep enough for white type, saturated enough to still be the colour. */
private fun deepen(color: Color): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(android.graphics.Color.argb(255, (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt()), hsl)
    hsl[1] = hsl[1].coerceIn(0.3f, 0.62f)
    hsl[2] = hsl[2].coerceIn(0.24f, 0.34f)
    return Color(ColorUtils.HSLToColor(hsl))
}

/**
 * One of four pale outline shapes in the tile's top-right corner: rings, a wave,
 * an arc, stacked bars. Each draws itself in once when the tile first shows
 * (rings opening out, the wave and arc tracing on, the bars rising), each tile
 * a beat after the one before, then holds still: movement on arrival, nothing
 * running after.
 */
@Composable
private fun Emblem(kind: Int, modifier: Modifier, order: Int = 0) {
    val drawn = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(if (com.nimaa.hidara.ui.theme.Lite.on) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (drawn.value >= 1f) return@LaunchedEffect
        kotlinx.coroutines.delay(90L + (order % 8) * 55L)
        drawn.animateTo(1f, androidx.compose.animation.core.tween(1100, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)))
    }
    Canvas(modifier.graphicsLayer { alpha = 0.32f }) {
        val p = drawn.value
        val stroke = Stroke(width = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        val c = Offset(size.width * 0.86f, size.height * 0.2f)
        val r = size.height * 0.42f
        when (kind) {
            0 -> for (i in 1..3) {
                // Opening out from the centre, the outer rings a little behind the inner
                val k = ((p * 1.4f) - (i - 1) * 0.2f).coerceIn(0f, 1f)
                if (k > 0f) drawCircle(Color.White.copy(alpha = k), radius = r * i / 3f * (0.6f + 0.4f * k), center = c, style = stroke)
            }
            1 -> {
                val path = androidx.compose.ui.graphics.Path()
                val y = size.height * 0.24f
                path.moveTo(size.width * 0.5f, y)
                var x = size.width * 0.5f
                var up = true
                while (x < size.width + 20) {
                    path.quadraticTo(x + 14.dp.toPx(), if (up) y - 16.dp.toPx() else y + 16.dp.toPx(), x + 28.dp.toPx(), y)
                    x += 28.dp.toPx()
                    up = !up
                }
                // Traced on from the left
                val measure = androidx.compose.ui.graphics.PathMeasure()
                measure.setPath(path, false)
                val part = androidx.compose.ui.graphics.Path()
                measure.getSegment(0f, measure.length * p, part, true)
                drawPath(part, Color.White, style = stroke)
            }
            2 -> drawArc(Color.White, 140f, 260f * p, false, topLeft = Offset(c.x - r, c.y - r), size = androidx.compose.ui.geometry.Size(r * 2, r * 2), style = stroke)
            else -> for (i in 0..3) {
                // Rising one after another
                val k = ((p * 1.6f) - i * 0.2f).coerceIn(0f, 1f)
                val full = size.height * (0.16f + 0.1f * ((i * 7) % 4))
                val h = full * k
                if (h > 1f) drawRoundRect(
                    Color.White,
                    topLeft = Offset(size.width * (0.62f + i * 0.08f), size.height * 0.08f + (full - h)),
                    size = androidx.compose.ui.geometry.Size(size.width * 0.04f, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f),
                    style = stroke,
                )
            }
        }
    }
}

/** A mood, a genre, New releases or Charts: its shelves, under its name. */
@Composable
fun CategoryScreen(browseId: String, params: String?, title: String) {
    val graph = LocalContext.current.graph
    val nav = LocalNav.current
    val modePrefs by graph.settings.prefs.collectAsState()
    val shelves = rememberLoad((browseId + params) to modePrefs.musicOnly) { graph.music.categoryPage(browseId, params?.ifBlank { null }) }
    TabPage(title = title, onBack = { nav.back() }, actions = {}) {
        when (val state = shelves.state) {
            is Load.Loading -> item { Column(verticalArrangement = Arrangement.spacedBy(28.dp)) { repeat(3) { SkeletonShelf() } } }
            is Load.Failed -> item { ErrorState(state.message, shelves.retry, Modifier.padding(top = 12.dp)) }
            is Load.Ready -> {
                val list = state.value
                if (list.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.explore_empty), style = MaterialTheme.typography.bodyMedium, color = hidara.fg1,
                            modifier = Modifier.padding(PageGutter),
                        )
                    }
                }
                items(list.size, key = { list[it].title + it }) { i ->
                    Spacer(Modifier.height(if (i == 0) 6.dp else 0.dp))
                    ShelfRow(list[i], onItem = { openItem(it, nav, graph.player) })
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }
}
