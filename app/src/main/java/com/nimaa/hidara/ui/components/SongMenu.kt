package com.nimaa.hidara.ui.components

import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.nimaa.hidara.R
import com.nimaa.hidara.data.moving
import com.nimaa.hidara.data.db.DownloadState
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.graph
import com.nimaa.hidara.ui.LocalNav
import com.nimaa.hidara.ui.theme.hidara
import kotlinx.coroutines.launch

/** Short confirmations ("Added to the queue") at the bottom of the screen. */
val LocalToast = staticCompositionLocalOf<SnackbarHostState> { SnackbarHostState() }

/** Liking a song here and, when signed in, on YouTube Music. */
suspend fun setLiked(context: Context, song: Song, liked: Boolean) {
    context.graph.library.setLiked(song, liked)
    context.graph.ytm.rate(song, liked)
}

fun shareSong(context: Context, song: Song) {
    if (song.isLocalFile) return
    val text = "${song.title} – ${song.artistLine}\nhttps://music.youtube.com/watch?v=${song.id}"
    context.startActivity(
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null),
    )
}

/** One thing a menu can do. */
data class MenuAction(val label: String, val icon: Int, val destructive: Boolean = false, val active: Boolean = false, val onClick: () -> Unit)

/**
 * A menu as iOS draws one over a held item: everything behind blurs and dims,
 * the item itself lifts out on its own card (springing up a touch past its
 * size, its shadow deepening as it rises), a row of big quick actions follows
 * it a beat later, then the list of everything else on frosted grey, label
 * left and glyph right. A tap outside, or back, sinks it all away again.
 */
@Composable
fun IosMenu(
    onDismiss: () -> Unit,
    header: (@Composable () -> Unit)? = null,
    quick: List<MenuAction> = emptyList(),
    groups: List<List<MenuAction>> = emptyList(),
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    // One rise per part, started a beat apart: the item, its quick actions, the rest
    val parts = remember { List(3) { Animatable(0f) } }
    var leaving by remember { mutableStateOf(false) }
    fun leave() {
        if (leaving) return
        leaving = true
        scope.launch {
            parts.map { part -> launch { part.animateTo(0f, tween(170, easing = FastOutLinearInEasing)) } }.joinAll()
            onDismiss()
        }
    }
    Dialog(onDismissRequest = ::leave, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        com.nimaa.hidara.display.DialogHighRefresh()
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.let { w ->
                w.setDimAmount(0.42f)
                if (Build.VERSION.SDK_INT >= 31 && !com.nimaa.hidara.ui.theme.Lite.on) {
                    w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    w.attributes = w.attributes.apply { blurBehindRadius = 64 }
                }
            }
        }
        val haptics = LocalHapticFeedback.current
        LaunchedEffect(Unit) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            parts.forEachIndexed { i, part ->
                launch {
                    delay(i * 45L)
                    part.animateTo(1f, spring(dampingRatio = if (i == 0) 0.62f else 0.8f, stiffness = Spring.StiffnessMediumLow))
                }
            }
        }
        val density = LocalDensity.current
        fun Modifier.rising(part: Int, lift: Boolean = false) = graphicsLayer {
            val p = parts[part].value
            alpha = p.coerceIn(0f, 1f)
            translationY = (1f - p) * with(density) { 28.dp.toPx() }
            val s = (if (lift) 0.9f else 0.96f) + (if (lift) 0.1f else 0.04f) * p
            scaleX = s
            scaleY = s
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
            if (lift) {
                shadowElevation = with(density) { (22.dp * p.coerceIn(0f, 1f)).toPx() }
                shape = RoundedCornerShape(20.dp)
                clip = true
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .clickable(remember { MutableInteractionSource() }, null, onClick = ::leave)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .clickable(remember { MutableInteractionSource() }, null) {},
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                header?.let {
                    Box(Modifier.fillMaxWidth().rising(0, lift = true).background(MenuFill)) { it() }
                }
                if (quick.isNotEmpty()) {
                    Row(Modifier.rising(1), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        quick.forEach { action -> QuickAction(action, Modifier.weight(1f)) }
                    }
                }
                if (groups.any { it.isNotEmpty() } || extra != null) {
                    Column(Modifier.fillMaxWidth().rising(2).clip(RoundedCornerShape(16.dp)).background(MenuFill)) {
                        val visible = groups.filter { it.isNotEmpty() }
                        visible.forEachIndexed { g, group ->
                            group.forEachIndexed { i, action ->
                                MenuItem(action, divider = i < group.lastIndex)
                            }
                            if (g < visible.lastIndex || extra != null) Box(Modifier.fillMaxWidth().height(7.dp).background(Color.Black.copy(alpha = 0.35f)))
                        }
                        extra?.invoke(this)
                    }
                }
            }
        }
    }
}

private val MenuFill = Color(0xF2252527)

@Composable
private fun QuickAction(action: MenuAction, modifier: Modifier) {
    Column(
        modifier
            .height(70.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MenuFill)
            .clickable(onClick = action.onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(action.icon), null, tint = if (action.active) hidara.accent else hidara.fg0, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(6.dp))
        Text(action.label, style = MaterialTheme.typography.labelMedium, color = hidara.fg0, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MenuItem(action: MenuAction, divider: Boolean) {
    MenuRow(action.icon, action.label, destructive = action.destructive, divider = divider, onClick = action.onClick)
}

/** A row of a menu: what it does on the left, its glyph on the right. */
@Composable
fun MenuRow(icon: Int, label: String, destructive: Boolean = false, divider: Boolean = true, onClick: () -> Unit) {
    val color = if (destructive) hidara.danger else hidara.fg0
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = color, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            // 0: no glyph (a choice that isn't the chosen one)
            if (icon != 0) Icon(painterResource(icon), null, tint = color, modifier = Modifier.size(20.dp))
        }
        if (divider) HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.1f))
    }
}

/** The held item at the top of a menu, lifted out: its art large, the title and who under it. */
@Composable
fun MenuHeader(cover: String?, title: String, subtitle: String, round: Boolean = false, motion: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 16.dp, start = 16.dp, end = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val shape = if (round) CircleShape else RoundedCornerShape(12.dp)
        Box(Modifier.size(164.dp).shadow(18.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)) {
            Cover(cover, Modifier.fillMaxSize(), shape = shape)
            if (motion != null) {
                Box(Modifier.fillMaxSize().clip(shape)) { com.nimaa.hidara.ui.player.MotionVideo(motion, playing = true, maxPixels = 540) }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = hidara.fg0, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        if (subtitle.isNotBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = hidara.fg1, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/** Everything that can be done with one song. [extra] adds context actions (remove from playlist). */
@Composable
fun SongMenu(song: Song, onDismiss: () -> Unit, extra: (@Composable (close: () -> Unit) -> Unit)? = null) {
    val context = LocalContext.current
    val graph = context.graph
    val nav = LocalNav.current
    val toast = LocalToast.current
    val liked by graph.library.likedIds.collectAsState(emptySet())
    val download by graph.downloads.observe(song.id).collectAsState(null)
    var picking by remember { mutableStateOf(false) }
    val isLiked = song.id in liked
    // The album's moving cover on the lifted card, when it has one (usually already looked up)
    val prefs by graph.settings.prefs.collectAsState()
    var motion by remember(song.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(song.id, prefs.moving) { if (prefs.moving) motion = graph.motion.forSong(song)?.square }

    fun close() = onDismiss()
    // Work started from the menu outlives it: the menu's own scope ends the moment it closes
    val app = graph.scope
    fun say(text: String) = app.launch { toast.showSnackbar(text) }

    if (picking) {
        AddToPlaylistSheet(listOf(song), onDismiss = { picking = false; close() })
        return
    }
    val downloading = stringResource(R.string.download_started)
    val saved = download?.state == DownloadState.Done || download?.state == DownloadState.Running
    val playNext = stringResource(R.string.playing_next)
    val queued = stringResource(R.string.added_to_queue)
    val quick = buildList {
        add(
            MenuAction(stringResource(if (isLiked) R.string.unlike else R.string.like), if (isLiked) R.drawable.ph_heart_fill else R.drawable.ph_heart, active = isLiked) {
                app.launch { setLiked(context, song, !isLiked) }; close()
            },
        )
        if (!song.isLocalFile) {
            add(
                MenuAction(stringResource(if (saved) R.string.remove_download else R.string.download), if (saved) R.drawable.ph_check_circle_fill else R.drawable.ph_download_simple, active = saved) {
                    if (saved) app.launch { graph.downloads.remove(song.id) } else {
                        app.launch { graph.downloads.add(listOf(song)) }
                        say(downloading)
                    }
                    close()
                },
            )
        }
        add(MenuAction(stringResource(R.string.playlist_short), R.drawable.ph_plus_circle) { picking = true })
        if (!song.isLocalFile) add(MenuAction(stringResource(R.string.share), R.drawable.ph_export) { shareSong(context, song); close() })
    }
    val queue = listOf(
        MenuAction(stringResource(R.string.play_next), R.drawable.ph_queue) { graph.player.playNext(listOf(song)); say(playNext); close() },
        MenuAction(stringResource(R.string.add_to_queue), R.drawable.ph_list_plus) { graph.player.addToQueue(listOf(song)); say(queued); close() },
    )
    val go = buildList {
        if (!song.isLocalFile) add(MenuAction(stringResource(R.string.start_radio), R.drawable.ph_radio) { graph.player.radio(song); close() })
        song.album?.takeIf { !it.id.startsWith("localalbum") }?.let { album ->
            add(MenuAction(stringResource(R.string.go_to_album), R.drawable.ph_vinyl_record) { nav.album(album.id); close() })
        }
        song.artists.firstOrNull { it.id != null }?.let { artist ->
            add(MenuAction(stringResource(R.string.go_to_artist, artist.name), R.drawable.ph_microphone_stage) { nav.artist(artist.id!!); close() })
        }
    }
    IosMenu(
        onDismiss = onDismiss,
        header = { MenuHeader(song.thumbnail, song.title, song.artistLine, motion = motion) },
        quick = quick,
        groups = listOf(queue, go),
        extra = extra?.let { e -> { e { close() } } },
    )
}

/** Pick a playlist (or make one) for [songs]. YouTube Music playlists show too when signed in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(songs: List<Song>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val toast = LocalToast.current
    val playlists by graph.library.playlists.collectAsState(emptyList())
    var naming by remember { mutableStateOf(false) }
    // Saved on the app's scope: this sheet closes straight away, and its own scope would cancel the save
    val app = graph.scope
    // Which playlists already hold these songs (all of them), marked with a tick
    var holding by remember { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(playlists, songs) {
        holding = playlists.filter { p -> graph.library.playlistSongIds(p.id).containsAll(songs.map { it.id }) }.map { it.id }.toSet()
    }

    if (naming) {
        NameDialog(
            title = stringResource(R.string.new_playlist),
            initial = "",
            onDismiss = { naming = false },
            onSave = { name ->
                app.launch {
                    graph.library.createPlaylist(name, songs)
                    toast.showSnackbar(context.getString(R.string.added_to, name))
                }
                naming = false
                onDismiss()
            },
        )
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = hidara.bg1, dragHandle = { SheetGrabber() }) {
        com.nimaa.hidara.display.DialogHighRefresh()
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(
                stringResource(R.string.add_to_playlist), style = MaterialTheme.typography.titleLarge, color = hidara.fg0,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            )
            Row(
                Modifier.fillMaxWidth().clickable { naming = true }.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(hidara.bg2), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ph_plus), null, tint = hidara.accent)
                }
                Spacer(Modifier.width(14.dp))
                Text(stringResource(R.string.new_playlist), style = MaterialTheme.typography.titleMedium, color = hidara.accent)
            }
            for (playlist in playlists) {
                val has = playlist.id in holding
                Row(
                    Modifier.fillMaxWidth().clickable {
                        app.launch {
                            val added = graph.library.addToPlaylist(playlist.id, songs)
                            if (added.isNotEmpty()) playlist.ytmId?.let { runCatching { graph.ytm.addToPlaylist(it, added) } }
                            toast.showSnackbar(
                                if (added.isEmpty()) context.getString(R.string.already_in, playlist.name)
                                else context.getString(R.string.added_to, playlist.name),
                            )
                        }
                        onDismiss()
                    }.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(playlist.thumbnail, Modifier.size(48.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(playlist.name, style = MaterialTheme.typography.titleMedium, color = hidara.fg0, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (has) Icon(painterResource(R.drawable.ph_check_circle_fill), null, tint = hidara.accent, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

/** The little pill at the top of a sheet. */
@Composable
fun SheetGrabber() {
    Box(Modifier.padding(top = 8.dp, bottom = 10.dp).size(36.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(hidara.bg3))
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = hidara.bg1,
        shape = RoundedCornerShape(16.dp),
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            com.nimaa.hidara.display.DialogHighRefresh()
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.playlist_name)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = hidara.accent, unfocusedBorderColor = hidara.bg3,
                    focusedLabelColor = hidara.accent, cursorColor = hidara.accent,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save), color = hidara.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = hidara.fg1) } },
    )
}
