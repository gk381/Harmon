package com.nimaa.hidara.ui.pages

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nimaa.hidara.R
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.graph
import com.nimaa.hidara.ui.Load
import com.nimaa.hidara.ui.LocalNav
import com.nimaa.hidara.ui.components.DetailPage
import com.nimaa.hidara.ui.components.ErrorState
import com.nimaa.hidara.ui.components.GlassButton
import com.nimaa.hidara.ui.components.LocalToast
import com.nimaa.hidara.ui.components.MenuAction
import com.nimaa.hidara.ui.components.MenuRow
import com.nimaa.hidara.ui.components.NameDialog
import com.nimaa.hidara.ui.components.PageGutter
import com.nimaa.hidara.ui.components.RowGap
import com.nimaa.hidara.ui.components.SectionHeader
import com.nimaa.hidara.ui.components.SkeletonRows
import com.nimaa.hidara.ui.components.SongMenu
import com.nimaa.hidara.ui.components.SongRow
import com.nimaa.hidara.ui.components.StatusBarSpace
import com.nimaa.hidara.ui.components.bounceClick
import com.nimaa.hidara.ui.library.FindAndSort
import com.nimaa.hidara.ui.rememberLoad
import com.nimaa.hidara.ui.theme.hidara
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** A YouTube Music playlist (or a mix, or the account's own). */
@Composable
fun PlaylistScreen(id: String) {
    val graph = LocalContext.current.graph
    val toast = LocalToast.current
    val modePrefs by graph.settings.prefs.collectAsState()
    val page = rememberLoad(id to modePrefs.musicOnly) { graph.music.playlist(id) }
    val current by graph.player.current.collectAsState()
    val playing by graph.player.isPlaying.collectAsState()
    var menuFor by remember { mutableStateOf<Song?>(null) }
    var menu by remember { mutableStateOf(false) }
    menuFor?.let { SongMenu(it, onDismiss = { menuFor = null }) }
    val ready = (page.state as? Load.Ready)?.value
    val saved = stringResource(R.string.saved_playlist)

    fun keep() {
        val list = ready ?: return
        graph.scope.launch {
            graph.library.createPlaylist(list.playlist.title, list.songs, ytmId = id, thumbnail = list.playlist.thumbnail)
            toast.showSnackbar(saved)
        }
    }

    if (menu && ready != null) {
        CollectionMenu(
            ready.playlist.title, ready.author ?: ready.playlist.subtitle.orEmpty(), ready.playlist.thumbnail, ready.songs,
            "https://music.youtube.com/playlist?list=$id", onDismiss = { menu = false },
            more = listOf(MenuAction(stringResource(R.string.save_playlist), R.drawable.ph_plus_circle) { keep(); menu = false }),
        )
    }

    DetailPage(
        title = ready?.playlist?.title.orEmpty(),
        actions = { backdrop ->
            if (ready != null) {
                GlassButton(R.drawable.ph_plus, stringResource(R.string.save_playlist), { keep() }, backdrop = backdrop)
                RowGap()
                GlassButton(R.drawable.ph_dots_three_fill, stringResource(R.string.more), { menu = true }, backdrop = backdrop)
            }
        },
    ) {
        when (val state = page.state) {
            is Load.Loading -> item { StatusBarSpace(); Spacer(Modifier.height(64.dp)); SkeletonRows(10) }
            is Load.Failed -> item { StatusBarSpace(); Spacer(Modifier.height(64.dp)); ErrorState(state.message, page.retry) }
            is Load.Ready -> {
                val playlist = state.value
                val songs = playlist.songs
                val source = playlist.playlist.title
                item(key = "header") {
                    CollectionHeader(
                        title = playlist.playlist.title,
                        cover = playlist.playlist.thumbnail,
                        lines = listOfNotNull(
                            playlist.author ?: playlist.playlist.subtitle,
                            playlist.count,
                        ),
                        onPlay = if (songs.isEmpty()) null else { { graph.player.play(songs, source = source) } },
                        onShuffle = if (songs.isEmpty()) null else { { graph.player.play(songs, source = source, shuffle = true) } },
                    )
                }
                itemsIndexed(songs, key = { i, s -> "$i${s.id}" }) { i, song ->
                    SongRow(
                        song, onClick = { graph.player.play(songs, i, source) },
                        isCurrent = current?.id == song.id, isPlaying = playing, onMore = { menuFor = song },
                    )
                }
                item(key = "footer") {
                    ListFooter(
                        listOf(
                            pluralStringResource(R.plurals.songs_count, songs.size, songs.size),
                            stringResource(R.string.minutes_short, totalMinutes(songs.map { it.durationMs })),
                        ).joinToString(", "),
                    )
                }
            }
        }
    }
}

/** A playlist kept on this phone: reorder by dragging the handle, rename, delete, songs to add. */
@Composable
fun LocalPlaylistScreen(id: Long) {
    val graph = LocalContext.current.graph
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val playlist by graph.db.playlists().observe(id).collectAsState(null)
    val stored by graph.library.playlistSongs(id).collectAsState(null)
    var songs by remember { mutableStateOf(emptyList<Song>()) }
    LaunchedEffect(stored) { stored?.let { songs = it } }
    val current by graph.player.current.collectAsState()
    val playing by graph.player.isPlaying.collectAsState()
    var menuFor by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var find by rememberSaveable { mutableStateOf("") }
    val name = playlist?.name.orEmpty()
    val filtering = find.isNotBlank()
    val shown = if (!filtering) songs else songs.filter {
        it.title.contains(find.trim(), ignoreCase = true) || it.artistLine.contains(find.trim(), ignoreCase = true)
    }
    // Songs to add: a radio from one of the playlist's songs, a different one each time it's refreshed
    var suggestSeed by remember { mutableIntStateOf(0) }
    var suggestions by remember { mutableStateOf(emptyList<Song>()) }
    val mode by graph.settings.prefs.collectAsState()
    LaunchedEffect(id, suggestSeed, songs.isEmpty(), mode.musicOnly) {
        suggestions = emptyList()
        val pool = songs.filterNot { it.isLocalFile }
        if (pool.isEmpty()) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        val seed = pool[(suggestSeed + pool.size - 1) % pool.size]
        val have = songs.map { it.id }.toSet()
        suggestions = runCatching { graph.music.next(seed.id).songs }.getOrDefault(emptyList())
            .filter { it.id !in have && !it.isVideo }.distinctBy { it.id }.take(8)
    }

    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        // The header is item 0 in the list
        val a = from.index - 1
        val b = to.index - 1
        if (a in songs.indices && b in songs.indices) songs = songs.toMutableList().apply { add(b, removeAt(a)) }
    }

    menuFor?.let { index ->
        songs.getOrNull(index)?.let { song ->
            SongMenu(song, onDismiss = { menuFor = null }) { close ->
                MenuRow(R.drawable.ph_trash, stringResource(R.string.remove_from_playlist), destructive = true, divider = false) {
                    val next = songs.toMutableList().apply { removeAt(index) }
                    songs = next
                    scope.launch { graph.library.setPlaylistOrder(id, next.map { it.id }) }
                    close()
                }
            }
        }
    }
    if (menu) {
        CollectionMenu(
            name, pluralStringResource(R.plurals.songs_count, songs.size, songs.size), playlist?.thumbnail ?: songs.firstOrNull()?.thumbnail, songs,
            link = playlist?.ytmId?.let { "https://music.youtube.com/playlist?list=$it" }, onDismiss = { menu = false },
            more = listOf(
                MenuAction(stringResource(R.string.pl_add_songs), R.drawable.ph_plus_circle) { adding = true; menu = false },
                MenuAction(stringResource(R.string.pl_edit), R.drawable.ph_pencil_simple) { editing = true; menu = false },
                MenuAction(stringResource(R.string.delete_playlist), R.drawable.ph_trash, destructive = true) { deleting = true; menu = false },
            ),
        )
    }
    if (editing) playlist?.let { EditPlaylistDialog(it, songs.firstOrNull()?.thumbnail, onDismiss = { editing = false }) }
    if (adding) AddSongsDialog(id, songs.map { it.id }.toSet(), onDismiss = { adding = false })
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = hidara.bg1,
            text = { com.nimaa.hidara.display.DialogHighRefresh(); Text(stringResource(R.string.delete_playlist_confirm, name), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    scope.launch {
                        graph.library.deletePlaylist(id)
                        nav.back()
                    }
                }) { Text(stringResource(R.string.delete), color = hidara.danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel), color = hidara.fg1) } },
        )
    }

    DetailPage(
        title = name,
        state = listState,
        actions = { backdrop -> GlassButton(R.drawable.ph_dots_three_fill, stringResource(R.string.more), { menu = true }, backdrop = backdrop) },
    ) {
        item(key = "header") {
            CollectionHeader(
                title = name,
                cover = playlist?.thumbnail ?: songs.firstOrNull()?.thumbnail,
                lines = listOf(
                    stringResource(
                        when (playlist?.origin) {
                            "spotify" -> R.string.playlist_from_spotify
                            "ytmusic" -> R.string.playlist_from_ytm
                            else -> R.string.playlist_on_phone
                        },
                    ),
                ),
                description = playlist?.description?.takeIf { it.isNotBlank() && !it.startsWith("From Spotify") },
                onPlay = if (songs.isEmpty()) null else { { graph.player.play(songs, source = name) } },
                onShuffle = if (songs.isEmpty()) null else { { graph.player.play(songs, source = name, shuffle = true) } },
            )
            Row(Modifier.padding(horizontal = PageGutter, vertical = 6.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                com.nimaa.hidara.ui.components.TintPill(R.drawable.ph_plus_circle, stringResource(R.string.pl_add_songs), { adding = true }, Modifier.weight(1f))
                com.nimaa.hidara.ui.components.TintPill(R.drawable.ph_pencil_simple, stringResource(R.string.pl_edit), { editing = true }, Modifier.weight(1f))
            }
            if (songs.size > 8) FindAndSort(find, { find = it }, emptyList(), 0, {})
            if (stored != null && songs.isEmpty()) {
                Text(
                    stringResource(R.string.empty_playlist), style = MaterialTheme.typography.bodyMedium, color = hidara.fg1,
                    modifier = Modifier.padding(horizontal = PageGutter, vertical = 16.dp),
                )
            }
        }
        if (filtering) {
            // Found songs only; reordering waits until the search is cleared
            itemsIndexed(shown, key = { i, s -> "f$i${s.id}" }) { i, song ->
                SongRow(
                    song, onClick = { graph.player.play(shown, i, name) },
                    isCurrent = current?.id == song.id, isPlaying = playing, onMore = { menuFor = songs.indexOf(song) },
                )
            }
        } else {
            itemsIndexed(songs, key = { i, s -> s.id + "#" + songs.subList(0, i).count { it.id == s.id } }) { i, song ->
                ReorderableItem(reorder, key = song.id + "#" + songs.subList(0, i).count { it.id == song.id }) {
                    SongRow(
                        song, onClick = { graph.player.play(songs, i, name) },
                        isCurrent = current?.id == song.id, isPlaying = playing, onMore = { menuFor = i },
                        trailing = {
                            Box(
                                Modifier.draggableHandle(onDragStopped = {
                                    scope.launch { graph.library.setPlaylistOrder(id, songs.map { it.id }) }
                                }).padding(8.dp),
                            ) {
                                Icon(painterResource(R.drawable.ph_dots_six_vertical), stringResource(R.string.reorder), tint = hidara.fg2)
                            }
                        },
                    )
                }
            }
            item(key = "footer") {
                if (songs.isNotEmpty()) {
                    ListFooter(
                        listOf(
                            pluralStringResource(R.plurals.songs_count, songs.size, songs.size),
                            stringResource(R.string.minutes_short, totalMinutes(songs.map { it.durationMs })),
                        ).joinToString(", "),
                    )
                }
            }
        }
        val allowedSuggestions = com.nimaa.hidara.data.model.MusicOnly.songs(suggestions, mode.musicOnly)
        if (!filtering && allowedSuggestions.isNotEmpty()) {
            item(key = "suggest") {
                Row(Modifier.fillMaxWidth().padding(end = PageGutter, top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SectionHeader(stringResource(R.string.playlist_suggest), subtitle = stringResource(R.string.playlist_suggest_body))
                    }
                    Text(
                        stringResource(R.string.refresh), style = MaterialTheme.typography.bodyLarge, color = hidara.accent,
                        modifier = Modifier.bounceClick { suggestSeed++ },
                    )
                }
            }
            itemsIndexed(allowedSuggestions, key = { _, s -> "s" + s.id }) { _, song ->
                SongRow(
                    song, onClick = { graph.player.play(listOf(song)) },
                    trailing = {
                        Box(
                            Modifier.size(40.dp).bounceClick {
                                suggestions = suggestions - song
                                graph.scope.launch {
                                    graph.library.addToPlaylist(id, listOf(song))
                                    playlist?.ytmId?.let { runCatching { graph.ytm.addToPlaylist(it, listOf(song)) } }
                                }
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(R.drawable.ph_plus_circle_fill), stringResource(R.string.add_to_this_playlist), tint = hidara.accent, modifier = Modifier.size(24.dp))
                        }
                    },
                )
            }
        }
    }
}
