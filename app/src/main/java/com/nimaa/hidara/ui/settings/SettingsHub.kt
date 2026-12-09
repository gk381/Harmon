package com.nimaa.hidara.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nimaa.hidara.R
import com.nimaa.hidara.data.Prefs
import com.nimaa.hidara.ui.components.bounceClick
import com.nimaa.hidara.ui.theme.hidara

internal data class SettingsTile(val id: String, val title: String, val glyph: Int, val tint: Color, val state: String? = null)

@Composable
internal fun settingsTiles(prefs: Prefs, signedIn: Boolean, updates: Boolean): List<SettingsTile> = buildList {
    add(SettingsTile("playback", stringResource(R.string.set_playback), R.drawable.ph_waveform_fill, Color(0xFF87B6FF), if (prefs.musicOnly) stringResource(R.string.set_music_only) else null))
    add(SettingsTile("sound", stringResource(R.string.set_sound), R.drawable.ph_equalizer_fill, Color(0xFFEFC68F)))
    add(SettingsTile("appearance", stringResource(R.string.set_appearance), R.drawable.ph_palette_fill, Color(0xFFCBADFF), stringResource(when (prefs.appearance) { "light" -> R.string.set_appearance_light; "system" -> R.string.set_appearance_system; else -> R.string.set_appearance_dark })))
    add(SettingsTile("look", stringResource(R.string.settings_hub_lyrics), R.drawable.ph_quotes_fill, Color(0xFFF8A9CA)))
    add(SettingsTile("performance", stringResource(R.string.set_performance), R.drawable.ph_lightning_fill, Color(0xFFF9CC83), if (prefs.lowEnd) stringResource(R.string.set_lite) else null))
    add(SettingsTile("storage", stringResource(R.string.set_storage), R.drawable.ph_hard_drives_fill, Color(0xFF9DC5F2)))
    add(SettingsTile("account", "YouTube Music", R.drawable.ph_user_circle_fill, Color(0xFFFFA59B), if (signedIn) stringResource(R.string.settings_hub_connected) else null))
    add(SettingsTile("spotify", "Spotify", R.drawable.ph_music_notes_fill, Color(0xFF7EE0A7)))
    if (updates) add(SettingsTile("updates", stringResource(R.string.set_updates), R.drawable.ph_arrows_clockwise_fill, Color(0xFF8FC8FC), com.nimaa.hidara.data.update.currentVersionLabel))
    add(SettingsTile("about", stringResource(R.string.about), R.drawable.ph_info_fill, Color(0xFFC9D0DB)))
}

/** Static frosted-glass backdrop: no recursive blur capture or per-tile RenderEffect. */
@Composable
internal fun settingsBackdrop(): Brush = Brush.verticalGradient(listOf(hidara.bg0, hidara.bg0, hidara.bg2.copy(alpha = 0.65f), hidara.bg0))

/** A modular control centre: large feature, stacked pills, and asymmetric rows. */
@Composable
internal fun SettingsHub(tiles: List<SettingsTile>, enabled: Boolean, onOpen: (String, Rect?) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val groups = listOf(listOf("playback", "sound", "appearance", "look"), listOf("performance", "storage"), listOf("account", "spotify"), listOf("updates", "about"))
        groups.forEach { ids ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(hidara.bg1)
                .border(1.dp, hidara.line, RoundedCornerShape(22.dp)), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                ids.forEach { id -> tiles.firstOrNull { it.id == id }?.let { tile ->
                    HubTile(tile, Modifier.fillMaxWidth(), TileKind.Pill, enabled, onOpen)
                } }
            }
        }
    }
}

private enum class TileKind { Feature, Compact, Wide, Pill }

@Composable
private fun HubTile(tile: SettingsTile, modifier: Modifier, kind: TileKind, enabled: Boolean, onOpen: (String, Rect?) -> Unit, replica: Boolean = false) {
    val light = hidara.isLight
    val shape = RoundedCornerShape(18.dp)
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val minHeight = when (kind) { TileKind.Feature -> 181.dp; TileKind.Compact, TileKind.Wide -> 112.dp; TileKind.Pill -> 58.dp }
    val iconSize = when (kind) { TileKind.Feature -> 54.dp; TileKind.Compact -> 36.dp; TileKind.Wide -> 42.dp; TileKind.Pill -> 38.dp }
    val base = modifier.heightIn(min = minHeight)
        .then(if (replica) Modifier else Modifier.onGloballyPositioned { bounds = it.boundsInRoot() })
        .clip(shape)
        .background(hidara.bg1)
        .then(if (replica) Modifier else Modifier.bounceClick(enabled = enabled, scale = .97f) { onOpen(tile.id, bounds) })
        .padding(horizontal = 14.dp, vertical = 9.dp)
    val icon: @Composable () -> Unit = {
        Box(Modifier.size(iconSize).clip(CircleShape).background((if (hidara.isPink) hidara.accent else tile.tint).copy(alpha = if (light) .22f else .15f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(tile.glyph), null, tint = if (hidara.isPink) hidara.accent else if (light) hidara.fg0 else tile.tint, modifier = Modifier.size(iconSize * .58f))
        }
    }
    val label: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(tile.title, color = hidara.fg0, style = MaterialTheme.typography.titleSmall.copy(
                
                fontWeight = FontWeight.SemiBold,
            ))

        }
    }
    if (kind == TileKind.Pill || kind == TileKind.Wide) {
        Row(base, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            icon()
            Box(Modifier.weight(1f)) { label() }
            Icon(painterResource(R.drawable.ph_caret_right), null, tint = hidara.fg2, modifier = Modifier.size(13.dp))
        }
    } else {
        Column(base, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                icon()
                Spacer(Modifier.weight(1f))
                Icon(painterResource(R.drawable.ph_caret_right), null, tint = hidara.fg2, modifier = Modifier.size(15.dp))
            }
            Spacer(Modifier.weight(1f))
            label()
        }
    }
}

/** The actual tile face rides the expanding surface until the destination fades in. */
@Composable
internal fun SettingsZoomFace(tile: SettingsTile, origin: Rect, progress: () -> Float) {
    BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight().clearAndSetSemantics { }) {
        HubTile(tile, Modifier.size(maxWidth * origin.width, maxHeight * origin.height).graphicsLayer {
            val p = progress().coerceIn(0f, 1f)
            translationX = origin.left * (size.width / origin.width) * (1f - p)
            translationY = origin.top * (size.height / origin.height) * (1f - p)
            alpha = 1f - settingsFade(p, .12f, .52f)
        }, TileKind.Pill, enabled = false, onOpen = { _, _ -> }, replica = true)
    }
}
