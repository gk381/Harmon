package com.nimaa.hidara.ui.pages

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nimaa.hidara.R
import com.nimaa.hidara.data.db.PlaylistEntity
import com.nimaa.hidara.data.model.SearchFilter
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.graph
import com.nimaa.hidara.ui.components.Field
import com.nimaa.hidara.ui.components.Cover
import com.nimaa.hidara.ui.components.bounceClick
import com.nimaa.hidara.ui.theme.Motion
import com.nimaa.hidara.ui.theme.hidara
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything about a playlist that's the person's to set: its name, a few words about it, and its picture. */
@Composable
fun EditPlaylistDialog(playlist: PlaylistEntity, firstCover: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(playlist.name) }
    var about by remember { mutableStateOf(playlist.description) }
    var cover by remember { mutableStateOf(playlist.thumbnail) }
    var working by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        working = true
        scope.launch {
            cover = withContext(Dispatchers.IO) { saveCover(context, uri, playlist.uid) } ?: cover
            working = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = hidara.bg1,
        title = { Text(stringResource(R.string.pl_edit), style = MaterialTheme.typography.headlineSmall) },
        text = {
            com.nimaa.hidara.display.DialogHighRefresh()
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)).background(hidara.bg2), contentAlignment = Alignment.Center) {
                        Cover(cover ?: firstCover, Modifier.size(84.dp), shape = RoundedCornerShape(12.dp))
                        if (working) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(
                            stringResource(R.string.pl_cover_change), style = MaterialTheme.typography.labelLarge, color = hidara.accent,
                            modifier = Modifier.bounceClick(scale = 0.96f) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.padding(vertical = 6.dp),
                        )
                        if (cover != null) {
                            Text(
                                stringResource(R.string.pl_cover_reset), style = MaterialTheme.typography.labelLarge, color = hidara.fg1,
                                modifier = Modifier.bounceClick(scale = 0.96f) { cover = null }.padding(vertical = 6.dp),
                            )
                        }
                    }
                }
                Field(name, { name = it.take(120) }, stringResource(R.string.field_name), R.drawable.ph_playlist, capitalize = true)
                Field(about, { about = it.take(500) }, stringResource(R.string.pl_about), R.drawable.ph_pencil_simple, imeAction = ImeAction.Done, singleLine = false)
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !working,
                onClick = {
                    scope.launch {
                        if (name.trim() != playlist.name) graph.library.renamePlaylist(playlist.id, name.trim())
                        if (about.trim() != playlist.description) graph.library.describePlaylist(playlist.id, about)
                        if (cover != playlist.thumbnail) graph.library.setPlaylistCover(playlist.id, cover)
                        onDismiss()
                    }
                },
            ) { Text(stringResource(R.string.save_changes), color = hidara.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = hidara.fg1) } },
    )
}

/** Search YouTube Music and add songs straight into the playlist; ticks show what's in already. */
@Composable
fun AddSongsDialog(playlistId: Long, have: Set<String>, onDismiss: () -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val added = remember { mutableStateListOf<String>() }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            results = null
            return@LaunchedEffect
        }
        delay(350)
        failed = false
        results = runCatching { graph.music.search(query, SearchFilter.Songs).shelves.flatMap { it.items }.filterIsInstance<Song>().filter { !it.isVideo }.take(20) }
            .onFailure { failed = true }.getOrNull()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = hidara.bg1,
        title = { Text(stringResource(R.string.pl_add_songs), style = MaterialTheme.typography.headlineSmall) },
        text = {
            com.nimaa.hidara.display.DialogHighRefresh()
            Column {
                Field(query, { query = it }, stringResource(R.string.pl_search), R.drawable.ph_magnifying_glass, imeAction = ImeAction.Search)
                Spacer(Modifier.height(10.dp))
                AnimatedContent(results to failed, transitionSpec = { fadeIn(tween(Motion.MEDIUM)) togetherWith fadeOut(tween(Motion.SHORT)) }, label = "add results") { (list, bad) ->
                    when {
                        bad -> Text(stringResource(R.string.network_unavailable), style = MaterialTheme.typography.bodySmall, color = hidara.fg2)
                        list == null -> Text(stringResource(R.string.pl_search_hint), style = MaterialTheme.typography.bodySmall, color = hidara.fg2)
                        list.isEmpty() -> Text(stringResource(R.string.pl_none), style = MaterialTheme.typography.bodySmall, color = hidara.fg2)
                        else -> LazyColumn(Modifier.heightIn(max = 340.dp)) {
                            items(list, key = { it.id }) { song ->
                                val inside = song.id in have || song.id in added
                                Row(
                                    Modifier.fillMaxWidth().bounceClick(scale = 0.98f, enabled = !inside) {
                                        added += song.id
                                        scope.launch { graph.library.addToPlaylist(playlistId, listOf(song)) }
                                    }.padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Cover(song.thumbnail, Modifier.size(44.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(song.title, style = MaterialTheme.typography.titleSmall, color = hidara.fg0, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(song.artistLine, style = MaterialTheme.typography.bodySmall, color = hidara.fg2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Icon(
                                        painterResource(if (inside) R.drawable.ph_check_circle_fill else R.drawable.ph_plus_circle),
                                        null, tint = if (inside) hidara.accent else hidara.fg1, modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.pl_done), color = hidara.accent) } },
    )
}

/** A picture for a playlist, centred and squared at 600 px, kept in the app's own files. */
private fun saveCover(context: android.content.Context, uri: Uri, uid: String): String? = runCatching {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > 1800 || bounds.outHeight / sample > 1800) sample *= 2
    val source = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
    val side = minOf(source.width, source.height)
    val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
    val scaled = Bitmap.createScaledBitmap(square, 600, 600, true)
    val dir = File(context.filesDir, "playlist-covers").apply { mkdirs() }
    // A new name each time, so the picture shown changes at once instead of staying cached
    dir.listFiles()?.filter { it.name.startsWith(uid) }?.forEach { it.delete() }
    val file = File(dir, "$uid-${System.currentTimeMillis()}.jpg")
    file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    Uri.fromFile(file).toString()
}.getOrNull()
