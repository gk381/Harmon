package com.nimaa.hidara.ui.search

import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nimaa.hidara.R
import com.nimaa.hidara.data.model.AlbumItem
import com.nimaa.hidara.data.model.ArtistItem
import com.nimaa.hidara.data.model.MusicItem
import com.nimaa.hidara.data.model.PlaylistItem
import com.nimaa.hidara.data.model.SearchFilter
import com.nimaa.hidara.data.model.SearchPage
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.data.model.Suggestions
import com.nimaa.hidara.graph
import com.nimaa.hidara.ui.Load
import com.nimaa.hidara.ui.LocalNav
import com.nimaa.hidara.ui.components.Cover
import com.nimaa.hidara.ui.components.ErrorState
import com.nimaa.hidara.ui.components.PageGutter
import com.nimaa.hidara.ui.components.SectionHeader
import com.nimaa.hidara.ui.components.SegmentPills
import com.nimaa.hidara.ui.components.ShelfRow
import com.nimaa.hidara.ui.components.SkeletonRows
import com.nimaa.hidara.ui.components.SongMenu
import com.nimaa.hidara.ui.components.SongRow
import com.nimaa.hidara.ui.components.TabPage
import com.nimaa.hidara.ui.components.bounceClick
import com.nimaa.hidara.ui.explore.CategoryTile
import com.nimaa.hidara.ui.home.openItem
import com.nimaa.hidara.ui.rememberLoad
import com.nimaa.hidara.ui.theme.hidara
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val FILTERS = listOf(
    SearchFilter.All to R.string.filter_all,
    SearchFilter.Songs to R.string.filter_songs,
    SearchFilter.Albums to R.string.filter_albums,
    SearchFilter.Artists to R.string.filter_artists,
    SearchFilter.Playlists to R.string.filter_playlists,
    SearchFilter.Videos to R.string.filter_videos,
)

/**
 * Search: the field under the big title. Empty, it shows what was searched
 * lately and every mood and genre to browse; typing brings songs and artists
 * that already match; Search shows the results, with pills to narrow them.
 */
@Composable
fun SearchScreen() {
    val graph = LocalContext.current.graph
    val nav = LocalNav.current
    val settings by graph.settings.prefs.collectAsState()
    val strict = settings.musicOnly
    val availableFilters = FILTERS.filter { !strict || it.first != SearchFilter.Videos }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf(SearchFilter.All) }
    val recent by graph.library.recentSearches.collectAsState(emptyList())
    var suggestions by remember { mutableStateOf(Suggestions()) }
    var menuFor by remember { mutableStateOf<Song?>(null) }
    menuFor?.let { SongMenu(it, onDismiss = { menuFor = null }) }
    val moods = rememberLoad("moods") { graph.music.moodsAndGenres() }

    fun hideKeyboard() {
        focus.clearFocus(force = true)
        keyboard?.hide()
        // Compose's controller doesn't always win against the keyboard; ask the system directly too
        view.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    fun submit(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        query = q
        submitted = q
        hideKeyboard()
        scope.launch { graph.library.rememberSearch(q) }
    }

    BackHandler(enabled = submitted != null || query.isNotEmpty()) {
        if (submitted != null) {
            submitted = null
            filter = SearchFilter.All
        } else {
            query = ""
        }
    }

    // Suggestions and instant results as you type; a longer pause starts the full search,
    // so it's usually there already when Search is pressed
    LaunchedEffect(query, submitted, strict) {
        suggestions = Suggestions()
        if (submitted != null || query.isBlank()) {
            suggestions = Suggestions()
            return@LaunchedEffect
        }
        delay(120)
        suggestions = runCatching { graph.music.suggestions(query) }.getOrDefault(Suggestions())
        delay(380)
        graph.music.prefetch(query)
    }
    // The Songs tab, ready before it's tapped
    LaunchedEffect(submitted, strict) { submitted?.let { graph.music.prefetch(it, SearchFilter.Songs) } }

    val onItem: (MusicItem) -> Unit = { item ->
        graph.scope.launch { graph.library.rememberSearch(query.trim()) }
        hideKeyboard()
        if (item is Song) graph.player.play(listOf(item)) else openItem(item, nav, graph.player)
    }

    TabPage(title = stringResource(R.string.title_search)) {
        item(key = "field") {
            SearchField(
                query,
                onChange = {
                    query = it
                    if (submitted != null && it != submitted) submitted = null
                },
                onSubmit = { submit(query) },
                onClear = { query = ""; submitted = null },
            )
            Spacer(Modifier.height(14.dp))
        }
        val q = submitted
        when {
            q != null -> {
                item(key = "filters") {
                    SegmentPills(availableFilters.map { it.first }, com.nimaa.hidara.data.model.MusicOnly.filter(filter, strict), label = { f -> stringResource(FILTERS.first { it.first == f }.second) }, onSelect = { filter = it })
                    Spacer(Modifier.height(8.dp))
                }
                item(key = "results-$q-$filter") {
                    Results(q, com.nimaa.hidara.data.model.MusicOnly.filter(filter, strict), onMore = { menuFor = it })
                }
            }
            query.isNotBlank() -> suggestionItems(query, com.nimaa.hidara.data.model.MusicOnly.suggestions(suggestions, strict), recent, onPick = ::submit, onItem = onItem)
            else -> {
                if (recent.isNotEmpty()) {
                    item(key = "recent-head") {
                        Row(Modifier.fillMaxWidth().padding(start = PageGutter, end = PageGutter, top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.search_recent), style = MaterialTheme.typography.headlineSmall, color = hidara.fg0, modifier = Modifier.weight(1f))
                            Text(
                                stringResource(R.string.search_clear_recent), style = MaterialTheme.typography.bodyLarge, color = hidara.accent,
                                modifier = Modifier.bounceClick { scope.launch { graph.library.clearSearches() } },
                            )
                        }
                    }
                    items(recent.take(6).size, key = { "r" + recent[it] }) { i ->
                        val text = recent[i]
                        SuggestionRow(text, R.drawable.ph_clock_counter_clockwise, onClick = { submit(text) }) {
                            Box(Modifier.size(36.dp).bounceClick { scope.launch { graph.library.forgetSearch(text) } }, contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ph_x), stringResource(R.string.search_forget, text), tint = hidara.fg2, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    item(key = "recent-gap") { Spacer(Modifier.height(22.dp)) }
                }
                val groups = (moods.state as? Load.Ready)?.value.orEmpty()
                if (groups.isNotEmpty()) {
                    item(key = "browse") {
                        SectionHeader(stringResource(R.string.search_browse))
                        Spacer(Modifier.height(12.dp))
                    }
                    val tiles = groups.flatMap { it.second }
                    items(tiles.chunked(2).size, key = { "t$it" }) { row ->
                        val pair = tiles.chunked(2)[row]
                        Row(Modifier.padding(horizontal = PageGutter, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { c -> CategoryTile(c, Modifier.weight(1f)) { nav.category(c.browseId, c.params, c.title) } }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** The search field: grey, rounded, the glass in it, a clear button once there's text. */
@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, onSubmit: () -> Unit, onClear: () -> Unit) {
    Row(
        Modifier.padding(horizontal = PageGutter).fillMaxWidth().height(42.dp).clip(RoundedCornerShape(12.dp)).background(hidara.bg1).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ph_magnifying_glass), null, tint = hidara.fg2, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(stringResource(R.string.search_hint), style = MaterialTheme.typography.bodyLarge, color = hidara.fg2, maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = hidara.fg0),
                cursorBrush = SolidColor(hidara.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(hidara.fg2).clickable(onClick = onClear), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ph_x), stringResource(R.string.clear_search), tint = hidara.bg1, modifier = Modifier.size(11.dp))
            }
        }
    }
}

private fun LazyListScope.suggestionItems(
    query: String,
    suggestions: Suggestions,
    recent: List<String>,
    onPick: (String) -> Unit,
    onItem: (MusicItem) -> Unit,
) {
    val matching = recent.filter { it.contains(query, ignoreCase = true) }.take(3)
    items(matching.size, key = { "m" + matching[it] }) { i -> SuggestionRow(matching[i], R.drawable.ph_clock_counter_clockwise, onClick = { onPick(matching[i]) }) }
    // Songs, artists and albums that already match, first (above the keyboard): one tap plays or opens them
    items(suggestions.items.size, key = { "i" + suggestions.items[it].id }) { i ->
        val item = suggestions.items[i]
        ItemRow(item, onClick = { onItem(item) })
    }
    val texts = suggestions.texts.filter { it !in matching }
    items(texts.size, key = { "s" + texts[it] }) { i -> SuggestionRow(texts[i], R.drawable.ph_magnifying_glass, onClick = { onPick(texts[i]) }) }
}

@Composable
private fun SuggestionRow(text: String, icon: Int, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(start = PageGutter, end = 8.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, tint = hidara.fg2, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(14.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge, color = hidara.fg0, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            trailing?.invoke()
        }
        HorizontalDivider(Modifier.padding(start = PageGutter + 32.dp), thickness = 0.5.dp, color = hidara.line)
    }
}

@Composable
private fun Results(query: String, filter: SearchFilter, onMore: (Song) -> Unit) {
    val graph = LocalContext.current.graph
    val nav = LocalNav.current
    val current by graph.player.current.collectAsState()
    val playing by graph.player.isPlaying.collectAsState()
    val prefs by graph.settings.prefs.collectAsState()
    val results = rememberLoad(Triple(query, filter, prefs.musicOnly), ready = { graph.music.cached(query, filter) }) { graph.music.search(query, filter) }

    when (val state = results.state) {
        is Load.Loading -> SkeletonRows(8)
        is Load.Failed -> ErrorState(state.message, results.retry, Modifier.padding(top = 16.dp))
        is Load.Ready -> {
            val page: SearchPage = com.nimaa.hidara.data.model.MusicOnly.search(state.value, prefs.musicOnly)
            val shelves = page.shelves
            if (page.top == null && shelves.all { it.items.isEmpty() }) {
                Text(
                    stringResource(R.string.search_nothing, query),
                    style = MaterialTheme.typography.bodyMedium, color = hidara.fg1,
                    modifier = Modifier.padding(horizontal = PageGutter, vertical = 24.dp),
                )
                return
            }
            Column {
                page.top?.let { top -> TopResult(top, onClick = { openItem(top, nav, graph.player) }) }
                if (filter == SearchFilter.All) {
                    for (shelf in shelves) {
                        val songs = shelf.items.filterIsInstance<Song>()
                        if (songs.size == shelf.items.size) {
                            Spacer(Modifier.height(18.dp))
                            SectionHeader(shelf.title)
                            Spacer(Modifier.height(4.dp))
                            songs.take(5).forEach { song ->
                                SongRow(song, onClick = { graph.player.play(listOf(song)) }, isCurrent = current?.id == song.id, isPlaying = playing, onMore = { onMore(song) })
                            }
                        } else {
                            Spacer(Modifier.height(22.dp))
                            ShelfRow(shelf, onItem = { openItem(it, nav, graph.player) })
                        }
                    }
                } else {
                    shelves.flatMap { it.items }.forEach { item ->
                        when (item) {
                            is Song -> SongRow(item, onClick = { graph.player.play(listOf(item)) }, isCurrent = current?.id == item.id, isPlaying = playing, onMore = { onMore(item) })
                            else -> ItemRow(item, onClick = { openItem(item, nav, graph.player) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopResult(item: MusicItem, onClick: () -> Unit) {
    Column(Modifier.padding(horizontal = PageGutter, vertical = 8.dp)) {
        Text(stringResource(R.string.search_top), style = MaterialTheme.typography.headlineSmall, color = hidara.fg0)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(hidara.bg1).bounceClick(scale = 0.98f, onClick = onClick).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(item.thumbnail, Modifier.size(84.dp), shape = if (item is ArtistItem) CircleShape else MaterialTheme.shapes.medium)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.headlineSmall, color = hidara.fg0, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(kindLine(item), style = MaterialTheme.typography.bodySmall, color = hidara.fg2, maxLines = 1)
            }
        }
    }
}

/** An album, artist or playlist in a list: art, name, what it is. */
@Composable
fun ItemRow(item: MusicItem, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = PageGutter, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(item.thumbnail, Modifier.size(56.dp), shape = if (item is ArtistItem) CircleShape else MaterialTheme.shapes.small)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, color = hidara.fg0, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(kindLine(item), style = MaterialTheme.typography.bodySmall, color = hidara.fg2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(painterResource(R.drawable.ph_caret_right), null, tint = hidara.fg3, modifier = Modifier.size(16.dp))
        }
        HorizontalDivider(Modifier.padding(start = PageGutter + 70.dp), thickness = 0.5.dp, color = hidara.line)
    }
}

@Composable
private fun kindLine(item: MusicItem): String = when (item) {
    is Song -> listOf(stringResource(if (item.isVideo) R.string.filter_videos else R.string.filter_songs).removeSuffix("s"), item.artistLine)
        .filter { it.isNotBlank() }.joinToString(" · ")
    is AlbumItem -> listOfNotNull(if (item.isSingle) "Single" else "Album", item.artistLine.ifBlank { null }, item.year).joinToString(" · ")
    is ArtistItem -> item.subtitle ?: "Artist"
    is PlaylistItem -> item.subtitle ?: "Playlist"
}
