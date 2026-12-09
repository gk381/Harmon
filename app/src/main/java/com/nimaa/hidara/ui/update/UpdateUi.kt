package com.nimaa.hidara.ui.update

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.nimaa.hidara.BuildConfig
import com.nimaa.hidara.R
import com.nimaa.hidara.data.update.Change
import com.nimaa.hidara.data.update.ChangeKind
import com.nimaa.hidara.data.update.Notes
import com.nimaa.hidara.data.update.Release
import com.nimaa.hidara.data.update.UpdateState
import com.nimaa.hidara.graph
import com.nimaa.hidara.ui.components.Mark
import com.nimaa.hidara.ui.components.PageGutter
import com.nimaa.hidara.ui.components.PrimaryPill
import com.nimaa.hidara.ui.theme.Figtree
import com.nimaa.hidara.ui.theme.hidara
import kotlinx.coroutines.launch

/** One line saying where the update stands. */
@Composable
fun updateStatus(state: UpdateState, checkedAt: Long?): String = when (state) {
    UpdateState.Idle -> checkedAt?.let { stringResource(R.string.update_up_to_date_when, ago(it)) }
        ?: stringResource(R.string.update_not_checked)
    UpdateState.Checking -> stringResource(R.string.update_checking)
    UpdateState.UpToDate -> checkedAt?.let { stringResource(R.string.update_up_to_date_when, ago(it)) }
        ?: stringResource(R.string.update_up_to_date)
    is UpdateState.Available -> stringResource(R.string.update_available, state.release.label)
    is UpdateState.Downloading -> stringResource(R.string.update_downloading, state.release.label, (state.progress * 100).toInt())
    is UpdateState.Ready -> stringResource(R.string.update_ready, state.release.label)
    is UpdateState.Installing -> stringResource(R.string.update_installing)
    is UpdateState.Failed -> state.message
}

private fun ago(time: Long): String =
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().lowercase()

private val UpdateState.release: Release?
    get() = when (this) {
        is UpdateState.Available -> release
        is UpdateState.Downloading -> release
        is UpdateState.Ready -> release
        is UpdateState.Installing -> release
        is UpdateState.Failed -> release
        else -> null
    }

/** The main button for where the update stands, or null when there's nothing to press. */
@Composable
private fun updateAction(state: UpdateState): Pair<String, () -> Unit>? {
    val graph = LocalContext.current.graph
    val updater = graph.updater
    // The download outlives the screen it was started from
    val app = graph.scope
    return when (state) {
        is UpdateState.Available -> stringResource(R.string.update_download) to { app.launch { updater.download(state.release) }; Unit }
        is UpdateState.Ready -> stringResource(R.string.update_install) to { updater.install(state.release) }
        is UpdateState.Failed -> state.release?.let { release ->
            stringResource(R.string.update_download) to { app.launch { if (updater.download(release)) updater.install(release) }; Unit }
        }
        else -> null
    }
}

/** Settings › Updates: this version, what's newer, and the button for it. */
@Composable
fun UpdateCard() {
    val graph = LocalContext.current.graph
    val updater = graph.updater
    val scope = rememberCoroutineScope()
    val state by updater.state.collectAsState()
    val checkedAt by updater.checkedAt.collectAsState()
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(hidara.bg1).padding(16.dp),
    ) {
        Text(stringResource(R.string.whats_new_version, com.nimaa.hidara.data.update.currentVersionLabel), style = MaterialTheme.typography.titleMedium, color = hidara.fg0)
        Text(
            updateStatus(state, checkedAt),
            style = MaterialTheme.typography.bodySmall,
            color = if (state is UpdateState.Failed) hidara.danger else hidara.fg2,
        )
        (state as? UpdateState.Downloading)?.let {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { it.progress },
                modifier = Modifier.fillMaxWidth(),
                color = hidara.fg0,
                trackColor = hidara.bg3,
                drawStopIndicator = {},
            )
        }
        state.release?.notes?.takeIf { it.isNotEmpty() && state !is UpdateState.Installing }?.let { notes ->
            Spacer(Modifier.height(12.dp))
            notes.take(4).forEach { ChangeLine(it, compact = true) }
        }
        Spacer(Modifier.height(12.dp))
        val action = updateAction(state)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (action != null) PrimaryPill(action.first, action.second)
            if (state !is UpdateState.Checking && state !is UpdateState.Downloading && state !is UpdateState.Installing) {
                TextButton(onClick = { scope.launch { updater.check() } }) {
                    Text(stringResource(R.string.update_check), color = hidara.fg0)
                }
            }
        }
        if (!updater.canInstallQuietly()) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.update_quiet_note), style = MaterialTheme.typography.bodySmall, color = hidara.fg2)
        }
    }
}

/** On Home while a new version is out, downloading or ready: one tap to update. */
@Composable
fun UpdateBanner(modifier: Modifier = Modifier) {
    val updater = LocalContext.current.graph.updater
    val state by updater.state.collectAsState()
    var hidden by rememberSaveable { mutableStateOf<Int?>(null) }
    val release = state.release
    val show = updater.enabled && release != null && hidden != release.versionCode &&
        (state is UpdateState.Available || state is UpdateState.Downloading || state is UpdateState.Ready || state is UpdateState.Installing)
    AnimatedVisibility(
        visible = show,
        enter = expandVertically(tween(300)) + fadeIn(tween(300)),
        exit = shrinkVertically(tween(200)) + fadeOut(tween(200)),
        modifier = modifier,
    ) {
        if (release == null) return@AnimatedVisibility
        Column(
            Modifier
                .padding(horizontal = PageGutter)
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(hidara.bg1)
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(hidara.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ph_arrow_circle_up_fill), null, tint = hidara.accent, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(updateStatus(state, null), style = MaterialTheme.typography.titleMedium, color = hidara.fg0)
                    val line = when (state) {
                        is UpdateState.Ready -> stringResource(R.string.update_banner_ready)
                        else -> release.notes.firstOrNull()?.title
                    }
                    line?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = hidara.fg2, maxLines = 2) }
                }
            }
            (state as? UpdateState.Downloading)?.let {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { it.progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = hidara.fg0,
                    trackColor = hidara.bg3,
                    drawStopIndicator = {},
                )
            }
            val action = updateAction(state)
            if (action != null) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PrimaryPill(action.first, action.second)
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = { hidden = release.versionCode }) { Text(stringResource(R.string.update_hide), color = hidara.fg1) }
                }
            }
        }
    }
}

private val Big = TextStyle(fontFamily = Figtree, fontWeight = FontWeight(800), fontSize = 40.sp, lineHeight = 42.sp, letterSpacing = (-0.035).em)

/** After an update: what changed since the last version this person saw. */
@Composable
fun WhatsNew(notes: List<Notes>, onDone: () -> Unit) {
    val groups = listOf(
        Triple(ChangeKind.New, R.string.whats_new, R.drawable.ph_sparkle),
        Triple(ChangeKind.Better, R.string.whats_better, R.drawable.ph_rocket_launch),
        Triple(ChangeKind.Fixed, R.string.whats_fixed, R.drawable.ph_wrench),
    ).map { (kind, title, icon) -> Triple(title, icon, notes.flatMap { n -> n.items.filter { it.kind == kind } }) }
        .filter { it.third.isNotEmpty() }
    Column(
        Modifier
            .fillMaxSize()
            .background(hidara.bg0)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = PageGutter, vertical = 24.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Mark(size = 28.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.whats_new_version, com.nimaa.hidara.data.update.currentVersionLabel).uppercase(),
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.16.em, fontWeight = FontWeight.SemiBold),
                        color = hidara.accent,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.whats_new_title), style = Big, color = hidara.fg0)
                Spacer(Modifier.height(8.dp))
            }
            groups.forEach { (title, icon, items) ->
                item {
                    Spacer(Modifier.height(24.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(icon), null, tint = hidara.accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = hidara.fg1)
                    }
                    Spacer(Modifier.height(10.dp))
                }
                items(items, key = { title.toString() + it.title }) { ChangeLine(it, compact = false) }
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 16.dp)) {
            PrimaryPill(stringResource(R.string.whats_new_done), onDone, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ChangeLine(change: Change, compact: Boolean) {
    Row(Modifier.padding(vertical = if (compact) 3.dp else 8.dp)) {
        Box(Modifier.padding(top = 8.dp).size(5.dp).clip(CircleShape).background(hidara.accent))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                change.title,
                style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                color = hidara.fg0,
            )
            if (!compact && change.text.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(change.text, style = MaterialTheme.typography.bodyMedium, color = hidara.fg1)
            }
        }
    }
}
