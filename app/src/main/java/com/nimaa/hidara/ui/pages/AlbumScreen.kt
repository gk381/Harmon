package com.nimaa.hidara.ui.pages

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nimaa.hidara.R
import com.nimaa.hidara.data.moving
import com.nimaa.hidara.data.model.Shelf
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.graph
import com.nimaa.hidara.ui.Load
import com.nimaa.hidara.ui.LocalNav
import com.nimaa.hidara.ui.components.DetailPage
import com.nimaa.hidara.ui.components.ErrorState
import com.nimaa.hidara.ui.components.GlassButton
import com.nimaa.hidara.ui.components.IosMenu
import com.nimaa.hidara.ui.components.LocalToast
import com.nimaa.hidara.ui.components.MenuAction
import com.nimaa.hidara.ui.components.MenuHeader
import com.nimaa.hidara.ui.components.RowGap
import com.nimaa.hidara.ui.components.ShelfRow
import com.nimaa.hidara.ui.components.SkeletonRows
import com.nimaa.hidara.ui.components.SongMenu
import com.nimaa.hidara.ui.components.SongRow
import com.nimaa.hidara.ui.components.StatusBarSpace
import com.nimaa.hidara.ui.rememberLoad
import com.nimaa.hidara.ui.theme.hidara
import kotlinx.coroutines.launch

/** Share a link to an album or playlist. */
fun shareLink(context: Context, title: String, url: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$title\n$url"), null))
}

/**
 * What can be done with a whole album or playlist: queue it, download it,
 * share it, and whatever [more] adds.
 */
@Composable
fun CollectionMenu(
    title: String,
    subtitle: String,
    cover: String?,
    songs: List<Song>,
    link: String?,
    onDismiss: () -> Unit,
    more: List<MenuAction> = emptyList(),
) {
    val context = LocalContext.current
    val graph = context.graph
    val toast = LocalToast.current
    val queued = stringResource(R.string.added_all_to_queue)
    val next = stringResource(R.string.playing_next)
    val downloading = stringResource(R.string.download_started)
    IosMenu(
        onDismiss = onDismiss,
        header = { MenuHeader(cover, title, subtitle) },
        quick = buildList {
            add(MenuAction(stringResource(R.string.play_next), R.drawable.ph_queue) { graph.player.playNext(songs); graph.scope.launch { toast.showSnackbar(next) }; onDismiss() })
            add(MenuAction(stringResource(R.string.add_to_queue), R.drawable.ph_list_plus) { graph.player.addToQueue(songs); graph.scope.launch { toast.showSnackbar(queued) }; onDismiss() })
            add(MenuAction(stringResource(R.string.download), R.drawable.ph_download_simple) { graph.scope.launch { graph.downloads.add(songs) }; graph.scope.launch { toast.showSnackbar(downloading) }; onDismiss() })
            if (link != null) add(MenuAction(stringResource(R.string.share), R.drawable.ph_export) { shareLink(context, title, link); onDismiss() })
        },
        groups = listOf(more),
    )
}

@Composable
fun AlbumScreen(id: String) {
    val graph = LocalContext.current.graph
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val modePrefs by graph.settings.prefs.collectAsState()
    val page = rememberLoad(id to modePrefs.musicOnly) { graph.music.album(id) }
    val saved by graph.library.isAlbumSaved(id).collectAsState(false)
    val current by graph.player.current.collectAsState()
    val playing by graph.player.isPlaying.collectAsState()
    var menuFor by remember { mutableStateOf<Song?>(null) }
    var menu by remember { mutableStateOf(false) }
    menuFor?.let { SongMenu(it, onDismiss = { menuFor = null }) }
    val ready = (page.state as? Load.Ready)?.value

    if (menu && ready != null) {
        CollectionMenu(
            ready.album.title, ready.album.artistLine, ready.album.thumbnail, ready.songs,
            "https://music.youtube.com/browse/$id", onDismiss = { menu = false },
            more = listOf(
                MenuAction(stringResource(if (saved) R.string.saved_album else R.string.save_album), if (saved) R.drawable.ph_check_circle_fill else R.drawable.ph_plus_circle) {
                    scope.launch { graph.library.setAlbumSaved(ready.album, !saved) }
                    menu = false
                },
            ),
        )
    }

    DetailPage(
        title = ready?.album?.title.orEmpty(),
        actions = { backdrop ->
            if (ready != null) {
                GlassButton(
                    if (saved) R.drawable.ph_check else R.drawable.ph_plus,
                    stringResource(if (saved) R.string.saved_album else R.string.save_album),
                    { scope.launch { graph.library.setAlbumSaved(ready.album, !saved) } },
                    backdrop = backdrop, tint = if (saved) hidara.accent else androidx.compose.ui.graphics.Color.White,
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
                val album = state.value
                val songs = album.songs
                val source = album.album.title
                item(key = "header") {
                    val prefs by graph.settings.prefs.collectAsState()
                    var motion by remember(album.album.id) { mutableStateOf<String?>(null) }
                    LaunchedEffect(album.album.id, prefs.moving) {
                        motion = if (prefs.moving) graph.motion.forAlbum(album.album.title, album.album.artists.firstOrNull()?.name)?.square else null
                    }
                    CollectionHeader(
                        title = album.album.title,
                        cover = album.album.thumbnail,
                        motion = motion,
                        lines = listOfNotNull(
                            album.album.artistLine.ifBlank { null },
                            listOfNotNull(
                                stringResource(if (album.album.isSingle) R.string.kind_single else R.string.kind_album),
                                album.album.year,
                            ).joinToString(" · "),
                        ),
                        onPlay = { graph.player.play(songs, source = source) },
                        onShuffle = { graph.player.play(songs, source = source, shuffle = true) },
                        onSubtitle = album.album.artists.firstOrNull { it.id != null }?.let { a -> { nav.artist(a.id!!) } },
                        description = album.description,
                    )
                }
                itemsIndexed(songs, key = { i, s -> "$i${s.id}" }) { i, song ->
                    SongRow(
                        song,
                        onClick = { graph.player.play(songs, i, source) },
                        isCurrent = current?.id == song.id,
                        isPlaying = playing,
                        leading = "${i + 1}",
                        onMore = { menuFor = song },
                    )
                }
                item(key = "footer") {
                    ListFooter(
                        listOfNotNull(
                            pluralStringResource(R.plurals.songs_count, songs.size, songs.size),
                            stringResource(R.string.minutes_short, totalMinutes(songs.map { it.durationMs })),
                        ).joinToString(", "),
                    )
                }
                if (album.otherVersions.isNotEmpty()) {
                    item(key = "versions") {
                        Spacer(Modifier.height(12.dp))
                        ShelfRow(Shelf(stringResource(R.string.other_versions), album.otherVersions), onItem = { nav.album(it.id) })
                    }
                }
            }
        }
    }
}
