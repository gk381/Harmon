package com.nimaa.hidara.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nimaa.hidara.R
import com.nimaa.hidara.graph
import com.nimaa.hidara.ui.components.Mark
import com.nimaa.hidara.ui.components.PageGutter
import com.nimaa.hidara.ui.components.PrimaryPill
import com.nimaa.hidara.ui.theme.Figtree
import com.nimaa.hidara.ui.theme.Motion
import com.nimaa.hidara.ui.theme.Unbounded
import com.nimaa.hidara.ui.theme.hidara
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Big = TextStyle(fontFamily = Figtree, fontWeight = FontWeight(800), fontSize = 40.sp, lineHeight = 42.sp, letterSpacing = (-0.035).em)

/** First run: what hidara is, who made it, and the two permissions it asks for. */
@Composable
fun Welcome(onDone: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    Box(
        Modifier
            .fillMaxSize()
            .background(hidara.bg0)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        AnimatedContent(
            targetState = step,
            transitionSpec = { (slideInHorizontally { it / 4 } + fadeIn(tween(Motion.LONG))) togetherWith fadeOut(tween(Motion.SHORT)) },
            label = "step",
        ) { s ->
            when (s) {
                0 -> Intro { step = 1 }
                1 -> Maker { step = 2 }
                else -> Permissions(onDone)
            }
        }
    }
}

@Composable
private fun Intro(onNext: () -> Unit) {
    // The name rises letter by letter, as in the desktop's title sequence
    val name = "Harmon"
    val rise = remember { name.map { Animatable(1f) } }
    LaunchedEffect(Unit) {
        rise.forEachIndexed { i, a ->
            delay(if (i == 0) 250L else 70L)
            launch { a.animateTo(0f, tween(Motion.LONG, easing = Motion.easeOut)) }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = PageGutter), verticalArrangement = Arrangement.Bottom) {
        Mark(size = 64.dp)
        Spacer(Modifier.height(24.dp))
        Row {
            name.forEachIndexed { i, c ->
                Text(
                    c.toString(),
                    style = TextStyle(fontFamily = Unbounded, fontWeight = FontWeight(600), fontSize = 56.sp, letterSpacing = (-0.02).em),
                    color = hidara.fg0,
                    modifier = Modifier.graphicsLayer {
                        translationY = rise[i].value * 60.dp.toPx()
                        alpha = 1f - rise[i].value
                    },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.welcome_line), style = Big, color = hidara.fg0)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.welcome_body), style = MaterialTheme.typography.bodyMedium, color = hidara.fg1)
        Spacer(Modifier.height(32.dp))
        PrimaryPill(stringResource(R.string.welcome_next), onNext)
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun Maker(onNext: () -> Unit) {
    val turn by rememberInfiniteTransition(label = "ring").animateFloat(
        0f, 360f, infiniteRepeatable(tween(14_000, easing = LinearEasing)), label = "turn",
    )
    val ping by rememberInfiniteTransition(label = "ping").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2_400, easing = LinearEasing), RepeatMode.Restart), label = "ping",
    )
    val accent = hidara.accent
    val accent2 = hidara.accent2
    Column(Modifier.fillMaxSize().padding(horizontal = PageGutter), verticalArrangement = Arrangement.Bottom) {
        Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
            // Sonar pings around a turning ring, then the portrait
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2
                drawCircle(accent.copy(alpha = (1f - ping) * 0.35f), radius = r * (0.62f + 0.38f * ping), style = Stroke(2.dp.toPx()))
                val sweep = androidx.compose.ui.graphics.Brush.sweepGradient(listOf(accent, accent2, accent.copy(alpha = 0f), accent))
                drawArc(
                    sweep, startAngle = turn, sweepAngle = 300f, useCenter = false,
                    topLeft = Offset(r * 0.32f, r * 0.32f),
                    size = androidx.compose.ui.geometry.Size(r * 1.36f, r * 1.36f),
                    style = Stroke(3.dp.toPx()),
                )
            }
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(R.drawable.developer_portrait),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                contentDescription = stringResource(R.string.developer_name),
                modifier = Modifier.size(118.dp).clip(CircleShape).background(hidara.bg2),
            )
        }
        Spacer(Modifier.height(28.dp))
        Text(stringResource(R.string.welcome_maker), style = Big, color = hidara.fg0)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.welcome_maker_body), style = MaterialTheme.typography.bodyMedium, color = hidara.fg1)
        Spacer(Modifier.height(32.dp))
        PrimaryPill(stringResource(R.string.welcome_next), onNext)
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun Permissions(onDone: () -> Unit) {
    val graph = LocalContext.current.graph
    var notifications by remember { mutableStateOf(Build.VERSION.SDK_INT < 33) }
    var files by remember { mutableStateOf(graph.device.allowed()) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifications = it }
    val askFiles = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { files = it }
    Column(Modifier.fillMaxSize().padding(horizontal = PageGutter), verticalArrangement = Arrangement.Bottom) {
        Text(stringResource(R.string.welcome_permissions), style = Big, color = hidara.fg0)
        Spacer(Modifier.height(24.dp))
        if (Build.VERSION.SDK_INT >= 33) {
            Ask(stringResource(R.string.welcome_notifications), stringResource(R.string.welcome_notifications_body), notifications) {
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            Spacer(Modifier.height(12.dp))
        }
        Ask(stringResource(R.string.welcome_files), stringResource(R.string.welcome_files_body), files) {
            askFiles.launch(graph.device.permission)
        }
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.welcome_ytm), style = MaterialTheme.typography.bodySmall, color = hidara.fg2)
        Spacer(Modifier.height(28.dp))
        PrimaryPill(stringResource(R.string.welcome_start), {
            graph.settings.update { copy(onboarded = true) }
            onDone()
        })
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun Ask(title: String, body: String, granted: Boolean, onAsk: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(hidara.bg1).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = hidara.fg0)
            Text(body, style = MaterialTheme.typography.bodySmall, color = hidara.fg2)
        }
        Spacer(Modifier.width(12.dp))
        TextButton(onClick = onAsk, enabled = !granted) {
            Text(
                stringResource(if (granted) R.string.welcome_allowed else R.string.welcome_allow),
                color = if (granted) hidara.accent else hidara.fg0,
            )
        }
    }
}
