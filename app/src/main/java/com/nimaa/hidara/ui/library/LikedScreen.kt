package com.nimaa.hidara.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nimaa.hidara.R
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.graph
import com.nimaa.hidara.ui.components.DetailPage
import com.nimaa.hidara.ui.components.GlassButton
import com.nimaa.hidara.ui.components.PageGutter
import com.nimaa.hidara.ui.components.SegmentPills
import com.nimaa.hidara.ui.components.SongMenu
import com.nimaa.hidara.ui.components.SongRow
import com.nimaa.hidara.ui.components.bounceClick
import com.nimaa.hidara.ui.pages.CollectionHeader
import com.nimaa.hidara.ui.pages.CollectionMenu
import com.nimaa.hidara.ui.pages.ListFooter
import com.nimaa.hidara.ui.pages.totalMinutes
import com.nimaa.hidara.ui.theme.hidara

/** How Liked songs is ordered. */
enum class LikedSort(val label: Int) { Recent(R.string.sort_recent), Title(R.string.sort_title), Artist(R.string.sort_artist) }

/** Liked songs as a page of its own: play, shuffle, find, sort, queue, download. */
@Composable
fun LikedScreen() {
    val graph = LocalContext.current.graph
    val liked by graph.library.liked.collectAsState(null)
    val current by graph.player.current.collectAsState()
    val playing by graph.player.isPlaying.collectAsState()
    var find by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(LikedSort.Recent) }
    var menuFor by remember { mutableStateOf<Song?>(null) }
    var menu by remember { mutableStateOf(false) }
    menuFor?.let { SongMenu(it, onDismiss = { menuFor = null }) }
    val all = liked.orEmpty()
    val songs = remember(all, find, sort) {
        val words = find.trim()
        val matched = if (words.isEmpty()) all else all.filter {
            it.title.contains(words, ignoreCase = true) || it.artistLine.contains(words, ignoreCase = true) ||
                it.album?.title?.contains(words, ignoreCase = true) == true
        }
        when (sort) {
            LikedSort.Recent -> matched
            LikedSort.Title -> matched.sortedBy { it.title.lowercase() }
            LikedSort.Artist -> matched.sortedBy { it.artistLine.lowercase() }
        }
    }
    val title = stringResource(R.string.liked_songs)
    if (menu) {
        CollectionMenu(title, pluralStringResource(R.plurals.songs_count, all.size, all.size), null, songs, null, onDismiss = { menu = false })
    }

    DetailPage(
        title = title,
        actions = { backdrop -> if (all.isNotEmpty()) GlassButton(R.drawable.ph_dots_three_fill, stringResource(R.string.more), { menu = true }, backdrop = backdrop) },
    ) {
        item(key = "header") {
            CollectionHeader(
                title = title,
                cover = null,
                lines = listOf(stringResource(R.string.liked_by_you)),
                onPlay = if (songs.isEmpty()) null else { { graph.player.play(songs, source = null) } },
                onShuffle = if (songs.isEmpty()) null else { { graph.player.play(songs, source = null, shuffle = true) } },
                art = { LikedArt(Modifier.size(250.dp), 96.dp) },
            )
            if (all.size > 6) {
                FindAndSort(find, { find = it }, LikedSort.entries.map { it.label }, sort.ordinal, { sort = LikedSort.entries[it] })
            }
            if (liked != null && all.isEmpty()) {
                Text(
                    stringResource(R.string.liked_empty), style = MaterialTheme.typography.bodyMedium, color = hidara.fg1,
                    modifier = Modifier.padding(horizontal = PageGutter, vertical = 16.dp),
                )
            }
        }
        itemsIndexed(songs, key = { _, s -> s.id }) { i, song ->
            SongRow(
                song, onClick = { graph.player.play(songs, i, null) },
                isCurrent = current?.id == song.id, isPlaying = playing, onMore = { menuFor = song },
            )
        }
        item(key = "footer") {
            if (all.isNotEmpty()) {
                ListFooter(
                    listOf(
                        pluralStringResource(R.plurals.songs_count, all.size, all.size),
                        stringResource(R.string.minutes_short, totalMinutes(all.map { it.durationMs })),
                    ).joinToString(", "),
                )
            }
        }
    }
}

/** A find box for a long list, with sort pills under it (labels in order). Used by Liked songs and playlists. */
@Composable
fun FindAndSort(find: String, onFind: (String) -> Unit, sorts: List<Int>, sorted: Int, onSort: (Int) -> Unit) {
    Row(
        Modifier.padding(horizontal = PageGutter, vertical = 8.dp).fillMaxWidth().height(38.dp).clip(RoundedCornerShape(10.dp)).background(hidara.bg1).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ph_magnifying_glass), null, tint = hidara.fg2, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (find.isEmpty()) Text(stringResource(R.string.find_in_list), style = MaterialTheme.typography.bodyLarge, color = hidara.fg2)
            BasicTextField(
                value = find,
                onValueChange = onFind,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = hidara.fg0),
                cursorBrush = SolidColor(hidara.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (find.isNotEmpty()) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(hidara.fg2).bounceClick { onFind("") }, contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ph_x), stringResource(R.string.clear_search), tint = hidara.bg1, modifier = Modifier.size(10.dp))
            }
        }
    }
    if (sorts.isNotEmpty()) {
        SegmentPills(sorts.indices.toList(), sorted, label = { stringResource(sorts[it]) }, onSelect = onSort, modifier = Modifier.padding(bottom = 8.dp))
    }
}
