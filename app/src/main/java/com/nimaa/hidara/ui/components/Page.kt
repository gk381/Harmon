package com.nimaa.hidara.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nimaa.hidara.R
import com.nimaa.hidara.ui.LocalNav
import com.nimaa.hidara.ui.theme.WordmarkStyle
import com.nimaa.hidara.ui.theme.hidara

/** Left edge shared by titles and content on every page. */
val PageGutter = 20.dp

/** How much of the bottom the tab bar and mini player cover; pages pad their lists by it. */
val LocalBottomInset = staticCompositionLocalOf { 0.dp }

/** Lets a row (chips, shelves) run past the page gutter to the screen edges. */
fun Modifier.bleedGutter(): Modifier = layout { measurable, constraints ->
    val gutter = PageGutter.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(maxWidth = constraints.maxWidth + gutter * 2, minWidth = constraints.minWidth + gutter * 2),
    )
    layout(placeable.width - gutter * 2, placeable.height) { placeable.place(-gutter, 0) }
}

/** A plain page: status bar clearance, the gutter, then the content. */
@Composable
fun Page(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = PageGutter),
        content = content,
    )
}

/** A large page title on its own (sub-pages laid out by hand). */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) {
    Text(text = text, style = MaterialTheme.typography.displayLarge, color = hidara.fg0, modifier = modifier)
}

@Composable
fun Wordmark(modifier: Modifier = Modifier) {
    Text(text = "Harmon", style = WordmarkStyle, color = hidara.fg0, modifier = modifier)
}

/**
 * A tab's page, as iOS lays one out: a large bold title at the top of the list
 * that scrolls away with it, and a glass bar that frosts in over the status
 * bar with the title small in the middle once it has. [above] sits over the
 * title (the wordmark on Home).
 */
@Composable
fun TabPage(
    title: String,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    above: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
    /** A page under a tab (Playlists, a mood): a back button over the title instead of the account. */
    onBack: (() -> Unit)? = null,
    /** Pull down to refresh, when set. */
    onRefresh: (() -> Unit)? = null,
    refreshing: Boolean = false,
    pageBrush: androidx.compose.ui.graphics.Brush? = null,
    content: LazyListScope.() -> Unit,
) {
    val backdrop = rememberGlassBackdrop()
    val density = LocalDensity.current
    val collapse = remember(state, density) {
        derivedStateOf {
            if (state.firstVisibleItemIndex > 0) 1f
            else (state.firstVisibleItemScrollOffset / with(density) { 56.dp.toPx() }).coerceIn(0f, 1f)
        }
    }
    val bottom = LocalBottomInset.current
    Box(modifier.fillMaxSize().background(hidara.bg0)) {
        val list = @Composable {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().glassSource(backdrop).then(
                if (pageBrush != null) Modifier.background(pageBrush) else Modifier.background(hidara.bg0)
            ),
            contentPadding = PaddingValues(bottom = bottom + 24.dp),
        ) {
            item(key = "large-title") {
                Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(top = if (onBack != null) 54.dp else 10.dp, bottom = 8.dp)) {
                    above?.invoke()
                    Row(Modifier.fillMaxWidth().padding(start = PageGutter, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            title,
                            style = MaterialTheme.typography.displayLarge,
                            color = hidara.fg0,
                            maxLines = if (com.nimaa.hidara.ui.theme.LocalReadableSettings.current) Int.MAX_VALUE else 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        actions()
                    }
                }
            }
            content()
        }
        }
        if (onRefresh != null) {
            androidx.compose.material3.pulltorefresh.PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) { list() }
        } else {
            list()
        }
        TopBar(title, backdrop, collapse = { collapse.value }, onBack = onBack)
        overlay()
    }
}

/** The small title bar over the status bar, frosting in as [collapse] goes to 1. */
@Composable
private fun TopBar(title: String, backdrop: GlassBackdrop, collapse: () -> Float, onBack: (() -> Unit)?) {
    Box(
        Modifier
            .fillMaxWidth()
            .glass(backdrop, RectangleShape, GlassStyle.TopBar, alpha = { ((collapse() - 0.6f) * 2.5f) })
            .windowInsetsPadding(WindowInsets.statusBars)
            .height(if (onBack != null) 56.dp else 44.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (onBack != null) {
            GlassButton(
                R.drawable.ph_caret_left, stringResource(R.string.back), onClick = onBack,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp), backdrop = backdrop,
            )
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize * 1.06f),
            color = hidara.fg0,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 64.dp).graphicsLayer { alpha = ((collapse() - 0.75f) * 4f).coerceIn(0f, 1f) },
        )
    }
}

/**
 * A page you go into (album, artist, playlist): its header scrolls with the
 * list while round glass buttons stay over it, back on the left and [actions]
 * on the right. Past [solidAfter] the bar frosts in with the [title].
 */
@Composable
fun DetailPage(
    title: String,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    solidAfter: Dp = 240.dp,
    actions: @Composable RowScope.(GlassBackdrop) -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val backdrop = rememberGlassBackdrop()
    val nav = LocalNav.current
    val density = LocalDensity.current
    val solid by remember(state) {
        derivedStateOf {
            val limit = with(density) { solidAfter.toPx() }
            if (state.firstVisibleItemIndex > 0) 1f else ((state.firstVisibleItemScrollOffset - limit * 0.7f) / (limit * 0.3f)).coerceIn(0f, 1f)
        }
    }
    val bottom = LocalBottomInset.current
    Box(modifier.fillMaxSize().background(hidara.bg0)) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().glassSource(backdrop).background(hidara.bg0),
            contentPadding = PaddingValues(bottom = bottom + 24.dp),
            content = content,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .glass(backdrop, RectangleShape, GlassStyle.TopBar, alpha = { solid })
                .windowInsetsPadding(WindowInsets.statusBars)
                .height(56.dp)
                .padding(horizontal = 12.dp),
        ) {
            GlassButton(
                R.drawable.ph_caret_left, stringResource(R.string.back), onClick = { nav.back() },
                modifier = Modifier.align(Alignment.CenterStart), backdrop = backdrop,
            )
            Text(
                title,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize * 1.06f),
                color = hidara.fg0,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 104.dp).graphicsLayer { alpha = solid },
            )
            Row(Modifier.align(Alignment.CenterEnd)) { actions(backdrop) }
        }
        overlay()
    }
}

/** Space for the status bar when a page draws its own header under it. */
@Composable
fun StatusBarSpace() = Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars))

/** Gap between items in a row of glass buttons. */
val ButtonGap = 10.dp

@Composable
fun RowGap() = Spacer(Modifier.width(ButtonGap))
