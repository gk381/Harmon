package com.nimaa.hidara.ui.mix

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nimaa.hidara.R
import com.nimaa.hidara.data.mix.Mix
import com.nimaa.hidara.data.mix.MixKind
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.graph
import com.nimaa.hidara.ui.LocalNav
import com.nimaa.hidara.ui.components.Cover
import com.nimaa.hidara.ui.components.LocalToast
import com.nimaa.hidara.ui.components.PageGutter
import com.nimaa.hidara.ui.components.SectionTitle
import com.nimaa.hidara.ui.components.SongMenu
import com.nimaa.hidara.ui.components.SongRow
import com.nimaa.hidara.ui.pages.CollectionHeader
import com.nimaa.hidara.ui.pages.totalMinutes
import com.nimaa.hidara.ui.theme.hidara
import kotlinx.coroutines.launch

/** Four covers in a grid with the mix's name over them. */
@Composable
fun MixCover(
    mix: Mix,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    titled: Boolean = true,
    shape: androidx.compose.ui.graphics.Shape = MaterialTheme.shapes.medium,
) {
    val covers = mix.songs.mapNotNull { it.thumbnail }.distinct()
    Box(modifier.aspectRatio(1f).clip(shape).background(hidara.bg2)) {
        if (covers.size >= 4) {
            Column(Modifier.fillMaxSize()) {
                for (row in 0..1) {
                    Row(Modifier.weight(1f)) {
                        for (col in 0..1) Cover(covers[row * 2 + col], Modifier.weight(1f).fillMaxSize(), shape = androidx.compose.ui.graphics.RectangleShape)
                    }
                }
            }
        } else {
            Cover(covers.firstOrNull(), Modifier.fillMaxSize(), shape = androidx.compose.ui.graphics.RectangleShape)
        }
        if (!titled) return@Box
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.35f to Color.Transparent, 1f to hidara.bg0.copy(alpha = 0.92f)),
            ),
        )
        Text(
            mix.title,
            style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            color = hidara.fg0,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
        )
    }
}

/** Home's "Made for you": the daily, mood and era mixes, the person's own, and a card to make one. */
@Composable
fun MadeForYou(modifier: Modifier = Modifier) {
    val graph = LocalContext.current.graph
    val nav = LocalNav.current
    val rawMixes by graph.mixes.mixes.collectAsState()
    val mode by graph.settings.prefs.collectAsState()
    val mixes = rawMixes.map { it.copy(songs = com.nimaa.hidara.data.model.MusicOnly.songs(it.songs, mode.musicOnly)) }.filter { it.songs.isNotEmpty() }
    val building by graph.mixes.building.collectAsState()
    var asking by remember { mutableStateOf(false) }
    val row = rememberLazyListState()
    LaunchedEffect(Unit) { graph.mixes.refreshIfStale() }
    // Mixes arriving after the "Make a mix" card would otherwise leave the row scrolled to it
    LaunchedEffect(mixes.isEmpty()) { if (mixes.isNotEmpty()) row.scrollToItem(0) }
    if (asking) NewMixDialog(onDismiss = { asking = false })

    Column(modifier) {
        Row(Modifier.padding(horizontal = PageGutter), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.mixes_title), Modifier.weight(1f))
            if (building) CircularProgressIndicator(Modifier.size(16.dp), color = hidara.fg2, strokeWidth = 2.dp)
        }
        Spacer(Modifier.height(12.dp))
        LazyRow(state = row, contentPadding = PaddingValues(horizontal = PageGutter), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(mixes, key = { it.id }) { mix -> MixCard(mix, onClick = { nav.mix(mix.id) }) }
            item(key = "new") { NewMixCard(onClick = { asking = true }) }
        }
        if (mixes.isEmpty() && !building) {
            Text(
                stringResource(R.string.mixes_empty), style = MaterialTheme.typography.bodySmall, color = hidara.fg2,
                modifier = Modifier.padding(horizontal = PageGutter, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun MixCard(mix: Mix, onClick: () -> Unit, width: Dp = 148.dp) {
    Column(Modifier.width(width).clip(MaterialTheme.shapes.small).clickable(onClick = onClick)) {
        MixCover(mix, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Text(mix.subtitle, style = MaterialTheme.typography.bodySmall, color = hidara.fg2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NewMixCard(onClick: () -> Unit, width: Dp = 148.dp) {
    Column(Modifier.width(width).clip(MaterialTheme.shapes.small).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium).background(hidara.bg1),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(hidara.bg2), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ph_plus), null, tint = hidara.fg0)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.mixes_new), style = MaterialTheme.typography.bodySmall, color = hidara.fg1)
    }
}

/** "What should it sound like?": a few words, with quick picks for moods and eras. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewMixDialog(onDismiss: () -> Unit) {
    val graph = LocalContext.current.graph
    val nav = LocalNav.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf("") }
    var making by remember { mutableStateOf(false) }
    val failed = stringResource(R.string.mixes_failed)
    val picks = listOf("Energetic", "Calm", "Focus", "Romance", "Party", "90s", "2000s", "2010s")
    AlertDialog(
        onDismissRequest = { if (!making) onDismiss() },
        containerColor = hidara.bg1,
        title = { Text(stringResource(R.string.mixes_new_title), style = MaterialTheme.typography.headlineSmall) },
        text = {
            com.nimaa.hidara.display.DialogHighRefresh()
            Column {
                OutlinedTextField(
                    value = ask,
                    onValueChange = { ask = it },
                    singleLine = true,
                    enabled = !making,
                    placeholder = { Text(stringResource(R.string.mixes_new_hint), color = hidara.fg2) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = hidara.fg1, unfocusedBorderColor = hidara.bg3,
                        focusedTextColor = hidara.fg0, unfocusedTextColor = hidara.fg0, cursorColor = hidara.fg0,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    picks.forEach { word ->
                        val on = ask.split(' ').any { it.equals(word, ignoreCase = true) }
                        Text(
                            word,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (on) hidara.bg0 else hidara.fg1,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (on) hidara.fg0 else hidara.bg2)
                                .clickable(enabled = !making) {
                                    ask = if (on) {
                                        ask.split(' ').filterNot { it.equals(word, ignoreCase = true) }.joinToString(" ")
                                    } else {
                                        "$ask $word".trim()
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
                if (making) {
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = hidara.fg1, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.mixes_making), style = MaterialTheme.typography.bodySmall, color = hidara.fg1)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = ask.isNotBlank() && !making,
                onClick = {
                    making = true
                    scope.launch {
                        val mix = graph.mixes.create(ask)
                        making = false
                        onDismiss()
                        if (mix != null) nav.mix(mix.id) else toast.showSnackbar(failed)
                    }
                },
            ) { Text(stringResource(R.string.mixes_make), color = hidara.fg0) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !making) { Text(stringResource(R.string.cancel), color = hidara.fg1) }
        },
    )
}

/** One mix: play it, shuffle it, keep it as a playlist, download it. */
@Composable
fun MixScreen(id: String) {
    val graph = LocalContext.current.graph
    val nav = LocalNav.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val mixes by graph.mixes.mixes.collectAsState()
    val settings by graph.settings.prefs.collectAsState()
    val mix = mixes.firstOrNull { it.id == id }?.let { it.copy(songs = com.nimaa.hidara.data.model.MusicOnly.songs(it.songs, settings.musicOnly)) }
    val current by graph.player.current.collectAsState()
    val playing by graph.player.isPlaying.collectAsState()
    var menuFor by remember { mutableStateOf<Song?>(null) }
    var menu by remember { mutableStateOf(false) }
    menuFor?.let { SongMenu(it, onDismiss = { menuFor = null }) }
    val saved = stringResource(R.string.saved_playlist)

    fun keep() {
        val m = mix ?: return
        scope.launch {
            graph.library.createPlaylist(m.title, m.songs, thumbnail = m.songs.firstOrNull()?.thumbnail)
            toast.showSnackbar(saved)
        }
    }
    if (menu && mix != null) {
        com.nimaa.hidara.ui.pages.CollectionMenu(
            mix.title, mix.subtitle, mix.songs.firstOrNull()?.thumbnail, mix.songs, null, onDismiss = { menu = false },
            more = buildList {
                add(com.nimaa.hidara.ui.components.MenuAction(stringResource(R.string.save_playlist), R.drawable.ph_plus_circle) { keep(); menu = false })
                if (mix.kind == MixKind.Custom) {
                    add(com.nimaa.hidara.ui.components.MenuAction(stringResource(R.string.mixes_delete), R.drawable.ph_trash, destructive = true) {
                        menu = false
                        scope.launch {
                            graph.mixes.delete(id)
                            nav.back()
                        }
                    })
                }
            },
        )
    }

    com.nimaa.hidara.ui.components.DetailPage(
        title = mix?.title.orEmpty(),
        actions = { backdrop ->
            if (mix != null) {
                com.nimaa.hidara.ui.components.GlassButton(R.drawable.ph_plus, stringResource(R.string.save_playlist), { keep() }, backdrop = backdrop)
                com.nimaa.hidara.ui.components.RowGap()
                com.nimaa.hidara.ui.components.GlassButton(R.drawable.ph_dots_three_fill, stringResource(R.string.more), { menu = true }, backdrop = backdrop)
            }
        },
    ) {
        if (mix == null) return@DetailPage
        val songs = mix.songs
        item(key = "header") {
            CollectionHeader(
                title = mix.title,
                cover = null,
                lines = listOf(
                    stringResource(if (mix.kind == MixKind.Custom) R.string.mixes_yours else R.string.mixes_daily_note),
                    mix.subtitle,
                ),
                onPlay = { graph.player.play(songs, source = mix.title) },
                onShuffle = { graph.player.play(songs, source = mix.title, shuffle = true) },
                art = { MixCover(mix, Modifier.size(250.dp), big = true, shape = MaterialTheme.shapes.large) },
                backdrop = songs.firstOrNull { it.thumbnail != null }?.thumbnail,
            )
        }
        itemsIndexed(songs, key = { i, s -> "$i${s.id}" }) { i, song ->
            SongRow(
                song, onClick = { graph.player.play(songs, i, mix.title) },
                isCurrent = current?.id == song.id, isPlaying = playing, onMore = { menuFor = song },
            )
        }
        item(key = "footer") {
            com.nimaa.hidara.ui.pages.ListFooter(
                listOf(
                    pluralStringResource(R.plurals.songs_count, songs.size, songs.size),
                    stringResource(R.string.minutes_short, totalMinutes(songs.map { it.durationMs })),
                ).joinToString(", "),
            )
        }
    }
}
