package com.nimaa.hidara.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.nimaa.hidara.R
import com.nimaa.hidara.data.LyricsSource
import com.nimaa.hidara.data.lyrics.Lyrics
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.graph
import com.nimaa.hidara.player.PlayerHub
import com.nimaa.hidara.player.QueueEntry
import com.nimaa.hidara.ui.components.Cover
import com.nimaa.hidara.ui.components.GroupRow
import com.nimaa.hidara.ui.components.GroupedSection
import com.nimaa.hidara.ui.components.LocalToast
import com.nimaa.hidara.ui.components.MenuRow
import com.nimaa.hidara.ui.components.NameDialog
import com.nimaa.hidara.ui.components.PlayingBars
import com.nimaa.hidara.ui.components.SheetGrabber
import com.nimaa.hidara.ui.components.SongMenu
import com.nimaa.hidara.ui.components.bounceClick
import com.nimaa.hidara.ui.theme.hidara
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Up next, inside Now Playing: shuffle, repeat and autoplay as round toggles,
 * then what's coming. Drag the handle to reorder, swipe a song away to
 * remove it, hold it for its menu. Autoplay's songs come last, under their
 * own heading.
 */
@Composable
fun QueuePanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val graph = context.graph
    val player = graph.player
    val toast = LocalToast.current
    val queue by player.queue.collectAsState()
    val index by player.index.collectAsState()
    val playing by player.isPlaying.collectAsState()
    val shuffle by player.shuffle.collectAsState()
    val repeat by player.repeat.collectAsState()
    val source by PlayerHub.source.collectAsState()
    val prefs by graph.settings.prefs.collectAsState()
    var rows by remember { mutableStateOf(emptyList<QueueEntry>()) }
    LaunchedEffect(queue) { rows = queue }
    var menuFor by remember { mutableStateOf<QueueEntry?>(null) }
    var saving by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val a = rows.indexOfFirst { it.uid == from.key }
        val b = rows.indexOfFirst { it.uid == to.key }
        if (a > index && b > index) {
            rows = rows.toMutableList().apply { add(b, removeAt(a)) }
            player.move(a, b)
        }
    }
    val upNext = rows.drop(index + 1)
    val minutes = (upNext.sumOf { it.song.durationMs ?: 0L } / 60_000).toInt()

    menuFor?.let { entry ->
        SongMenu(entry.song, onDismiss = { menuFor = null }) { close ->
            MenuRow(R.drawable.ph_x, stringResource(R.string.remove_from_queue), destructive = true, divider = false) {
                player.remove(entry.index)
                close()
            }
        }
    }
    if (saving) {
        val saved = stringResource(R.string.saved_playlist)
        NameDialog(stringResource(R.string.queue_save), "", onDismiss = { saving = false }) { name ->
            saving = false
            graph.scope.launch {
                graph.library.createPlaylist(name, rows.map { it.song }.distinctBy { it.id })
                toast.showSnackbar(saved)
            }
        }
    }

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QueueToggle(R.drawable.ph_shuffle, stringResource(R.string.shuffle), shuffle, Modifier.weight(1f)) { player.toggleShuffle() }
            QueueToggle(
                if (repeat == Player.REPEAT_MODE_ONE) R.drawable.ph_repeat_once else R.drawable.ph_repeat,
                stringResource(R.string.repeat), repeat != Player.REPEAT_MODE_OFF, Modifier.weight(1f),
            ) { player.cycleRepeat() }
            QueueToggle(R.drawable.ph_infinity, stringResource(R.string.queue_autoplay), prefs.autoplay, Modifier.weight(1f)) {
                graph.settings.update { copy(autoplay = !autoplay) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.queue_playing_next), style = MaterialTheme.typography.titleLarge, color = Ink.full)
                val line = listOfNotNull(
                    source?.let { stringResource(R.string.queue_from, it) },
                    if (upNext.isNotEmpty()) pluralStringResource(R.plurals.queue_count, upNext.size, upNext.size, minutes) else null,
                ).joinToString(" · ")
                if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = Ink.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (rows.isNotEmpty()) {
                Box(Modifier.size(36.dp).bounceClick { saving = true }, contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ph_plus_circle), stringResource(R.string.queue_save), tint = Ink.full, modifier = Modifier.size(22.dp))
                }
            }
            if (upNext.isNotEmpty()) {
                Text(
                    stringResource(R.string.queue_clear), style = MaterialTheme.typography.labelLarge, color = Ink.soft,
                    modifier = Modifier.padding(start = 6.dp).bounceClick { player.clearUpNext() }.padding(6.dp),
                )
            }
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            items(rows, key = { it.uid }) { entry ->
                val isCurrent = entry.index == index
                if (entry.index < index) return@items
                ReorderableItem(reorder, key = entry.uid, enabled = !isCurrent) {
                    Column {
                        val previous = rows.getOrNull(entry.index - 1)
                        if (entry.autoplay && previous != null && !previous.autoplay) {
                            Text(
                                stringResource(R.string.queue_autoplay_heading), style = MaterialTheme.typography.titleSmall, color = Ink.soft,
                                modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 4.dp),
                            )
                        }
                        val row = @Composable {
                            QueueRow(
                                entry.song, isCurrent = isCurrent, playing = playing,
                                onClick = { player.skipTo(entry.index) },
                                onMore = { menuFor = entry },
                                handle = if (isCurrent) null else Modifier.draggableHandle(),
                            )
                        }
                        if (isCurrent) {
                            row()
                        } else {
                            // Swipe a song away to take it out of the queue
                            val swipe = rememberSwipeToDismissBoxState()
                            LaunchedEffect(swipe.currentValue) {
                                if (swipe.currentValue != SwipeToDismissBoxValue.Settled) player.remove(entry.index)
                            }
                            SwipeToDismissBox(
                                state = swipe,
                                backgroundContent = {
                                    // Only while a swipe is under way: the rows themselves are see-through
                                    if (swipe.dismissDirection != SwipeToDismissBoxValue.Settled) {
                                        Box(
                                            Modifier.fillMaxSize().background(hidara.danger.copy(alpha = 0.75f)).padding(horizontal = 24.dp),
                                            contentAlignment = if (swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd,
                                        ) { Icon(painterResource(R.drawable.ph_trash), stringResource(R.string.remove), tint = Color.White) }
                                    }
                                },
                            ) { row() }
                        }
                    }
                }
            }
            if (rows.size <= index + 1) {
                item {
                    Text(
                        stringResource(R.string.queue_empty), style = MaterialTheme.typography.bodyMedium, color = Ink.soft,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueToggle(icon: Int, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(if (on) Color.White.copy(alpha = 0.92f) else Ink.ghost)
            .bounceClick(scale = 0.94f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), label, tint = if (on) Color.Black else Ink.full, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun QueueRow(song: Song, isCurrent: Boolean, playing: Boolean, onClick: () -> Unit, onMore: () -> Unit, handle: Modifier?) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 24.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Cover(song.thumbnail, Modifier.size(46.dp))
            if (isCurrent) {
                Box(Modifier.size(46.dp).clip(MaterialTheme.shapes.small).background(Color.Black.copy(alpha = 0.45f)))
                PlayingBars(playing, color = Color.White)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.titleMedium, color = Ink.full, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artistLine, style = MaterialTheme.typography.bodySmall, color = Ink.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(36.dp).bounceClick(onClick = onMore), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ph_dots_three_fill), stringResource(R.string.more), tint = Ink.soft, modifier = Modifier.size(18.dp))
        }
        if (handle != null) {
            Box(handle.size(36.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ph_list), stringResource(R.string.reorder), tint = Ink.soft, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Stop playing after a while, or at the end of this song. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepSheet(onDismiss: () -> Unit) {
    val sleepAt by PlayerHub.sleepAt.collectAsState()
    val atEnd by PlayerHub.sleepAtSongEnd.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = hidara.bg0, dragHandle = { SheetGrabber() }) {
        com.nimaa.hidara.display.DialogHighRefresh()
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.sleep_title), style = MaterialTheme.typography.titleLarge, color = hidara.fg0,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
            )
            GroupedSection {
                val options = listOf(15, 30, 45, 60, 90)
                options.forEach { minutes ->
                    GroupRow(stringResource(R.string.minutes_short, minutes), icon = R.drawable.ph_moon_fill, iconColor = Color(0xFF5E5CE6), onClick = {
                        PlayerHub.sleepAtSongEnd.value = false
                        PlayerHub.sleepAt.value = System.currentTimeMillis() + minutes * 60_000L
                        onDismiss()
                    })
                }
                GroupRow(stringResource(R.string.sleep_end_of_song), icon = R.drawable.ph_music_note_fill, iconColor = Color(0xFFFF375F), divider = sleepAt != null || atEnd, onClick = {
                    PlayerHub.sleepAt.value = null
                    PlayerHub.sleepAtSongEnd.value = true
                    onDismiss()
                })
                if (sleepAt != null || atEnd) {
                    GroupRow(stringResource(R.string.sleep_off), titleColor = hidara.danger, divider = false, onClick = {
                        PlayerHub.sleepAt.value = null
                        PlayerHub.sleepAtSongEnd.value = false
                        onDismiss()
                    })
                }
            }
        }
    }
}

/** Where the lyrics come from (any of the sources, or a fresh search of them all), and their timing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSourceSheet(
    song: Song,
    current: String?,
    offsetMs: Long,
    onLyrics: (Lyrics) -> Unit,
    onOffset: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val none = stringResource(R.string.lyrics_source_none)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = hidara.bg0, dragHandle = { SheetGrabber() }) {
        com.nimaa.hidara.display.DialogHighRefresh()
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.lyrics_sources), style = MaterialTheme.typography.titleLarge, color = hidara.fg0,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
            )
            GroupedSection(header = stringResource(R.string.lyrics_timing)) {
                GroupRow(stringResource(R.string.lyrics_offset, "%+.2f".format(offsetMs / 1000f)), divider = false) {
                    Text(stringResource(R.string.lyrics_earlier), style = MaterialTheme.typography.bodyLarge, color = hidara.accent, modifier = Modifier.bounceClick { onOffset(offsetMs - 250) }.padding(8.dp))
                    Text(stringResource(R.string.lyrics_later), style = MaterialTheme.typography.bodyLarge, color = hidara.accent, modifier = Modifier.bounceClick { onOffset(offsetMs + 250) }.padding(8.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
            GroupedSection(header = stringResource(R.string.lyrics_from), footer = stringResource(R.string.lyrics_sources_footer)) {
                GroupRow(stringResource(R.string.lyrics_search_again), icon = R.drawable.ph_arrow_clockwise, iconColor = Color(0xFF0A84FF), onClick = {
                    scope.launch { onLyrics(graph.lyrics.get(song, graph.settings.prefs.value.lyricsSource, refresh = true).lyrics) }
                    onDismiss()
                })
                val sources = LyricsSource.entries.filter { it != LyricsSource.Auto }
                sources.forEachIndexed { i, source ->
                    GroupRow(
                        source.label,
                        subtitle = stringResource(if (source.wordTimed) R.string.lyrics_word_timed else if (source == LyricsSource.YouTube) R.string.lyrics_plain else R.string.lyrics_line_timed),
                        divider = i < sources.lastIndex,
                        onClick = {
                            scope.launch {
                                val found = graph.lyrics.from(song, source)
                                if (found is Lyrics.None) toast.showSnackbar(none.format(source.label)) else onLyrics(found)
                            }
                            onDismiss()
                        },
                    ) {
                        if (current == source.key) Icon(painterResource(R.drawable.ph_check), null, tint = hidara.accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}
