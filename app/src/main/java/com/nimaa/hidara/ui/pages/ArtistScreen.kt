package com.nimaa.hidara.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nimaa.hidara.R
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.graph
import com.nimaa.hidara.ui.Load
import com.nimaa.hidara.ui.LocalNav
import com.nimaa.hidara.ui.components.DetailPage
import com.nimaa.hidara.ui.components.ErrorState
import com.nimaa.hidara.ui.components.GlassButton
import com.nimaa.hidara.ui.components.Glyphs
import com.nimaa.hidara.ui.components.IosMenu
import com.nimaa.hidara.ui.components.MenuAction
import com.nimaa.hidara.ui.components.MenuHeader
import com.nimaa.hidara.ui.components.PageGutter
import com.nimaa.hidara.ui.components.RowGap
import com.nimaa.hidara.ui.components.SectionHeader
import com.nimaa.hidara.ui.components.ShelfRow
import com.nimaa.hidara.ui.components.SkeletonRows
import com.nimaa.hidara.ui.components.SongMenu
import com.nimaa.hidara.ui.components.SongRow
import com.nimaa.hidara.ui.components.StatusBarSpace
import com.nimaa.hidara.ui.components.bounceClick
import com.nimaa.hidara.ui.home.openItem
import com.nimaa.hidara.ui.rememberLoad
import com.nimaa.hidara.ui.theme.hidara
import kotlinx.coroutines.launch

/**
 * An artist: their picture across the top of the page with the name over its
 * foot and a round play button for their radio, then their top songs, their
 * shelves (albums, singles, videos, fans also like) and what they're about.
 */
@Composable
fun ArtistScreen(id: String) {
    val context = LocalContext.current
    val graph = context.graph
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val modePrefs by graph.settings.prefs.collectAsState()
    val page = rememberLoad(id to modePrefs.musicOnly) { graph.music.artist(id) }
    val following by graph.library.isArtistSaved(id).collectAsState(false)
    val current by graph.player.current.collectAsState()
    val playing by graph.player.isPlaying.collectAsState()
    var menuFor by remember { mutableStateOf<Song?>(null) }
    var menu by remember { mutableStateOf(false) }
    menuFor?.let { SongMenu(it, onDismiss = { menuFor = null }) }
    val ready = (page.state as? Load.Ready)?.value

    fun playRadio() {
        val radio = ready?.radioId ?: return
        scope.launch {
            runCatching { graph.music.next(null, radio).songs }.getOrNull()?.let { graph.player.play(it, source = ready.artist.title) }
        }
    }

    if (menu && ready != null) {
        val top = ready.shelves.firstOrNull()?.items?.filterIsInstance<Song>().orEmpty()
        IosMenu(
            onDismiss = { menu = false },
            header = { MenuHeader(ready.artist.thumbnail, ready.artist.title, ready.subscribers.orEmpty(), round = true) },
            groups = listOf(
                buildList {
                    if (ready.radioId != null) add(MenuAction(stringResource(R.string.radio), R.drawable.ph_radio) { playRadio(); menu = false })
                    if (top.isNotEmpty()) add(MenuAction(stringResource(R.string.shuffle), R.drawable.ph_shuffle) { graph.player.play(top, source = ready.artist.title, shuffle = true); menu = false })
                    add(MenuAction(stringResource(if (following) R.string.following else R.string.follow), if (following) R.drawable.ph_check_circle_fill else R.drawable.ph_plus_circle) {
                        scope.launch { graph.library.setArtistSaved(ready.artist, !following) }
                        menu = false
                    })
                    add(MenuAction(stringResource(R.string.share), R.drawable.ph_export) { shareLink(context, ready.artist.title, "https://music.youtube.com/channel/$id"); menu = false })
                },
            ),
        )
    }

    DetailPage(
        title = ready?.artist?.title.orEmpty(),
        solidAfter = 320.dp,
        actions = { backdrop ->
            if (ready != null) {
                GlassButton(
                    if (following) R.drawable.ph_check else R.drawable.ph_plus,
                    stringResource(if (following) R.string.following else R.string.follow),
                    { scope.launch { graph.library.setArtistSaved(ready.artist, !following) } },
                    backdrop = backdrop, tint = if (following) hidara.accent else Color.White,
                )
                RowGap()
                GlassButton(R.drawable.ph_dots_three_fill, stringResource(R.string.more), { menu = true }, backdrop = backdrop)
            }
        },
    ) {
        when (val state = page.state) {
            is Load.Loading -> item { StatusBarSpace(); Spacer(Modifier.height(64.dp)); SkeletonRows(10) }
            is Load.Failed -> item { StatusBarSpace(); Spacer(Modifier.height(64.dp)); ErrorState(state.message, page.retry) }
            is Load.Ready -> {
                val artist = state.value
                item(key = "hero") {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                        AsyncImage(artist.artist.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.25f), 0.25f to Color.Transparent, 0.6f to Color.Transparent, 1f to hidara.bg0)))
                        Row(Modifier.align(Alignment.BottomStart).padding(start = PageGutter, end = PageGutter, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    artist.artist.title, style = MaterialTheme.typography.displayLarge, color = Color.White,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                                artist.subscribers?.let { count ->
                                    // YouTube sends just "14.1M"; say what it counts
                                    val words = count.any { it.isLetter() && it.uppercaseChar() !in "KMB" }
                                    Text(if (words) count else stringResource(R.string.subscribers, count), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
                                }
                            }
                            if (artist.radioId != null) {
                                Box(
                                    Modifier.padding(start = 12.dp).size(54.dp).shadow(14.dp, CircleShape).clip(CircleShape).background(hidara.accent).bounceClick { playRadio() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Glyphs.Play, stringResource(R.string.radio), tint = Color.White, modifier = Modifier.padding(start = 3.dp).size(24.dp))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                artist.shelves.forEachIndexed { index, shelf ->
                    val songs = shelf.items.filterIsInstance<Song>()
                    if (index == 0 && songs.size == shelf.items.size) {
                        item(key = "title$index") {
                            SectionHeader(shelf.title)
                            Spacer(Modifier.height(4.dp))
                        }
                        items(songs.take(5).size, key = { "top${songs[it].id}" }) { i ->
                            val song = songs[i]
                            SongRow(
                                song, onClick = { graph.player.play(songs, i, artist.artist.title) },
                                isCurrent = current?.id == song.id, isPlaying = playing, onMore = { menuFor = song },
                            )
                        }
                    } else {
                        item(key = "shelf$index") {
                            Spacer(Modifier.height(28.dp))
                            ShelfRow(shelf, onItem = { openItem(it, nav, graph.player, artist.artist.title) })
                        }
                    }
                }
                artist.description?.let { about ->
                    item(key = "about") {
                        Spacer(Modifier.height(30.dp))
                        SectionHeader(stringResource(R.string.artist_about))
                        Spacer(Modifier.height(10.dp))
                        var open by remember { mutableStateOf(false) }
                        Text(
                            about,
                            style = MaterialTheme.typography.bodyMedium,
                            color = hidara.fg1,
                            maxLines = if (open) Int.MAX_VALUE else 5,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(horizontal = PageGutter)
                                .clip(MaterialTheme.shapes.large)
                                .background(hidara.bg1)
                                .bounceClick(scale = 0.99f) { open = !open }
                                .padding(16.dp),
                        )
                    }
                }
            }
        }
    }
}
