package com.nimaa.hidara.data.innertube

import com.nimaa.hidara.data.model.AlbumItem
import com.nimaa.hidara.data.model.AlbumPage
import com.nimaa.hidara.data.model.ArtistItem
import com.nimaa.hidara.data.model.ArtistPage
import com.nimaa.hidara.data.model.ArtistRef
import com.nimaa.hidara.data.model.MusicItem
import com.nimaa.hidara.data.model.MusicOnly
import com.nimaa.hidara.data.model.NextPage
import com.nimaa.hidara.data.model.PlaylistItem
import com.nimaa.hidara.data.model.PlaylistPage
import com.nimaa.hidara.data.model.SearchFilter
import com.nimaa.hidara.data.model.SearchPage
import com.nimaa.hidara.data.model.Shelf
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.data.model.Suggestions
import com.nimaa.hidara.data.model.Tuner
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.serialization.json.JsonElement

/** YouTube Music's pages as hidara's models. */
class YouTubeMusic(val api: InnerTube, private val musicOnly: () -> Boolean = { false }) {
    val strictMusic: Boolean get() = musicOnly()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Searches already made or under way, so a search started while typing is ready on Enter. */
    private val searches = ConcurrentHashMap<Pair<String, SearchFilter>, Pair<Long, Deferred<SearchPage>>>()

    suspend fun search(query: String, filter: SearchFilter = SearchFilter.All): SearchPage {
        val effective = MusicOnly.filter(filter, strictMusic)
        val key = query.trim().lowercase() to effective
        val now = System.currentTimeMillis()
        val kept = searches[key]?.takeIf { now - it.first < SEARCH_TTL_MS && !it.second.isCancelled }
        val job = kept?.second ?: background.async { fetchSearch(query.trim(), effective) }.also {
            if (searches.size > 40) searches.clear()
            searches[key] = now to it
        }
        return try {
            val page = MusicOnly.search(job.await(), strictMusic)
            if (strictMusic && effective == SearchFilter.All && page.top !is Song && page.shelves.none { shelf -> shelf.items.any { it is Song } }) {
                val audio = try { search(query, SearchFilter.Songs) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { SearchPage() }
                val songs = (listOfNotNull(audio.top) + audio.shelves.flatMap { it.items }).filterIsInstance<Song>().distinctBy { it.id }
                if (songs.isEmpty()) page else page.copy(shelves = listOf(Shelf("Songs", songs)) + page.shelves)
            } else page
        } catch (e: Exception) {
            searches.remove(key)
            throw e
        }
    }

    /** A search that has already finished, or null. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun cached(query: String, filter: SearchFilter = SearchFilter.All): SearchPage? {
        val (at, job) = searches[query.trim().lowercase() to MusicOnly.filter(filter, strictMusic)] ?: return null
        if (System.currentTimeMillis() - at > SEARCH_TTL_MS || !job.isCompleted || job.isCancelled) return null
        return runCatching { MusicOnly.search(job.getCompleted(), strictMusic) }.getOrNull()
    }

    /** Starts a search without waiting for it (while the person is still typing). */
    fun prefetch(query: String, filter: SearchFilter = SearchFilter.All) {
        if (query.isBlank()) return
        background.async { runCatching { search(query, filter) } }
    }

    private suspend fun fetchSearch(query: String, filter: SearchFilter): SearchPage {
        val response = api.search(query, filter.params)
        val sections = response.at("contents", "tabbedSearchResultsRenderer", "tabs", 0, "tabRenderer", "content",
            "sectionListRenderer", "contents").arr.orEmpty()
        var top: MusicItem? = null
        val shelves = mutableListOf<Shelf>()
        // Since late 2026 the unfiltered search is one card plus a flat list of mixed rows
        val loose = mutableListOf<MusicItem>()
        for (section in sections) {
            if (top == null) {
                top = Parse.cardShelfItem(section)
                section.at("musicCardShelfRenderer", "contents").arr?.mapNotNullTo(loose) { Parse.item(it) }
            }
            Parse.shelf(section)?.let { shelves += it }
            section.at("itemSectionRenderer", "contents").arr?.mapNotNullTo(loose) { Parse.item(it) }
        }
        if (loose.isNotEmpty()) shelves += groupByKind(loose.distinctBy { it.id }.filter { it.id != top?.id })
        // The provider's Songs-only endpoint is positive evidence for otherwise unlabelled tracks.
        fun confirmed(item: MusicItem): MusicItem = if (filter == SearchFilter.Songs && item is Song && !item.isVideo && item.audioTrack == null) item.copy(audioTrack = true) else item
        return SearchPage(top?.let(::confirmed), shelves.map { it.copy(items = it.items.map(::confirmed)) })
    }

    private fun groupByKind(items: List<MusicItem>): List<Shelf> {
        val kinds = linkedMapOf<String, MutableList<MusicItem>>()
        for (item in items) {
            val kind = when (item) {
                is Song -> if (item.isVideo) "Videos" else "Songs"
                is AlbumItem -> "Albums"
                is ArtistItem -> "Artists"
                is PlaylistItem -> "Playlists"
            }
            kinds.getOrPut(kind) { mutableListOf() } += item
        }
        val order = listOf("Songs", "Artists", "Albums", "Videos", "Playlists")
        return kinds.entries.sortedBy { order.indexOf(it.key) }.map { (title, list) -> Shelf(title, list) }
    }

    /** Words to search for, plus the songs, artists and albums YouTube Music already matches (about 0.1 s). */
    suspend fun suggestions(input: String): Suggestions {
        if (input.isBlank()) return Suggestions()
        val response = api.suggestions(input)
        return MusicOnly.suggestions(Suggestions(
            texts = response.findAll("searchSuggestionRenderer").mapNotNull { it.at("suggestion").text }.distinct(),
            items = response.findAll("musicResponsiveListItemRenderer")
                .mapNotNull { Parse.responsiveItem(buildJsonObjectOf("musicResponsiveListItemRenderer", it)) }
                .distinctBy { it.id },
        ), strictMusic)
    }

    private fun buildJsonObjectOf(key: String, value: JsonElement): JsonElement =
        kotlinx.serialization.json.JsonObject(mapOf(key to value))

    /** Home: YouTube Music's own shelves, a few pages deep. Personal when signed in. */
    suspend fun home(pages: Int = 3): List<Shelf> {
        val first = api.browse("FEmusic_home")
        val list = first.at("contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content",
            "sectionListRenderer")
        val shelves = list.at("contents").arr.orEmpty().mapNotNull { Parse.shelf(it) }.toMutableList()
        var token = Parse.continuationToken(list)
        repeat(pages - 1) {
            val next = token ?: return MusicOnly.shelves(shelves, strictMusic)
            val more = runCatching { api.continuation("browse", next) }.getOrNull() ?: return MusicOnly.shelves(shelves, strictMusic)
            val cont = more.at("continuationContents", "sectionListContinuation")
            shelves += cont.at("contents").arr.orEmpty().mapNotNull { Parse.shelf(it) }
            token = Parse.continuationToken(cont)
        }
        return MusicOnly.shelves(shelves, strictMusic)
    }

    private fun category(node: JsonElement?): com.nimaa.hidara.data.model.Category? {
        val b = node.at("musicNavigationButtonRenderer") ?: return null
        val title = b.at("buttonText").text ?: return null
        val endpoint = b.at("clickCommand", "browseEndpoint") ?: return null
        val id = endpoint.at("browseId").str ?: return null
        val color = b.at("solid", "leftStripeColor").str?.toLongOrNull()
        return com.nimaa.hidara.data.model.Category(title, id, endpoint.at("params").str, color)
    }

    private fun sections(response: JsonElement?): List<JsonElement> =
        response.at("contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content",
            "sectionListRenderer", "contents").arr.orEmpty()

    /** Explore: New releases, Charts and Moods as shortcuts, the moods themselves, then shelves. */
    suspend fun explore(): com.nimaa.hidara.data.model.ExplorePage {
        val all = sections(api.browse("FEmusic_explore"))
        val shortcuts = all.firstOrNull { it.at("gridRenderer") != null }
            .at("gridRenderer", "items").arr.orEmpty().mapNotNull { category(it) }
        val moods = all.flatMap { s -> s.at("musicCarouselShelfRenderer", "contents").arr.orEmpty().mapNotNull { category(it) } }
        return com.nimaa.hidara.data.model.ExplorePage(shortcuts, moods, MusicOnly.shelves(all.mapNotNull { Parse.shelf(it) }, strictMusic))
    }

    /** Every mood and genre, in YouTube Music's groups ("Moods & moments", "Genres"). */
    suspend fun moodsAndGenres(): List<Pair<String, List<com.nimaa.hidara.data.model.Category>>> =
        sections(api.browse("FEmusic_moods_and_genres")).mapNotNull { s ->
            val grid = s.at("gridRenderer") ?: return@mapNotNull null
            val title = grid.at("header", "gridHeaderRenderer", "title").text.orEmpty()
            val tiles = grid.at("items").arr.orEmpty().mapNotNull { category(it) }
            if (tiles.isEmpty()) null else title to tiles
        }

    /** The shelves on a category page: a mood, a genre, New releases, Charts. */
    suspend fun categoryPage(browseId: String, params: String?): List<Shelf> =
        MusicOnly.shelves(sections(api.browse(browseId, params)).mapNotNull { Parse.shelf(it) }, strictMusic)

    suspend fun album(browseId: String): AlbumPage {
        val response = api.browse(browseId)
        val header = response.find("musicResponsiveHeaderRenderer") ?: response.find("musicDetailHeaderRenderer")
        val title = header.at("title").text.orEmpty()
        val artists = header.at("straplineTextOne", "runs").arr.orEmpty().mapNotNull { run ->
            val name = run.at("text").str?.trim()
            if (name.isNullOrEmpty() || name == "&" || name == "," || name == "•") null
            else ArtistRef(name, run.at("navigationEndpoint", "browseEndpoint", "browseId").str)
        }
        val subtitle = header.at("subtitle").text.orEmpty()
        val year = Regex("""\b(19|20)\d{2}\b""").find(subtitle)?.value
        val cover = Parse.thumbnail(
            header.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")
                ?: header.find("thumbnails"),
        )
        val album = AlbumItem(browseId, title, artists, year, cover, isSingle = subtitle.startsWith("Single"))
        val shelf = response.find("musicShelfRenderer")
        val songs = shelf.at("contents").arr.orEmpty().mapNotNull { Parse.responsiveItem(it) as? Song }.map { song ->
            song.copy(
                artists = song.artists.ifEmpty { artists },
                album = song.album ?: com.nimaa.hidara.data.model.AlbumRef(title, browseId),
                thumbnail = song.thumbnail ?: cover,
            )
        }
        val description = header.find("musicDescriptionShelfRenderer").at("description").text
        val others = response.findAll("musicCarouselShelfRenderer").flatMap { carousel ->
            carousel.at("contents").arr.orEmpty().mapNotNull { Parse.twoRowItem(it) as? AlbumItem }
        }
        return AlbumPage(album, MusicOnly.songs(songs, strictMusic), description, others)
    }

    suspend fun artist(browseId: String): ArtistPage {
        val response = api.browse(browseId)
        val header = response.find("musicImmersiveHeaderRenderer") ?: response.find("musicVisualHeaderRenderer")
        val name = header.at("title").text.orEmpty()
        val picture = Parse.thumbnail(
            header.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")
                ?: header.at("foregroundThumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails"),
            size = 1080,
        )
        val sections = response.at("contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content",
            "sectionListRenderer", "contents").arr.orEmpty()
        val shelves = sections.mapNotNull { Parse.shelf(it) }
        val radio = header.at("startRadioButton", "buttonRenderer", "navigationEndpoint", "watchEndpoint", "playlistId").str
            ?: header.at("startRadioButton", "buttonRenderer", "navigationEndpoint", "watchPlaylistEndpoint", "playlistId").str
            ?: header.at("playButton", "buttonRenderer", "navigationEndpoint", "watchEndpoint", "playlistId").str
        return ArtistPage(
            artist = ArtistItem(browseId, name, null, picture),
            description = header.at("description").text,
            subscribers = header.at("subscriptionButton", "subscribeButtonRenderer", "subscriberCountText").text,
            shelves = MusicOnly.shelves(shelves, strictMusic),
            radioId = radio,
        )
    }

    suspend fun playlist(id: String, maxSongs: Int = 500, unfiltered: Boolean = false): PlaylistPage {
        val browseId = if (id.startsWith("VL")) id else "VL$id"
        val response = api.browse(browseId)
        val header = response.find("musicResponsiveHeaderRenderer")
            ?: response.find("musicDetailHeaderRenderer")
            ?: response.find("musicEditablePlaylistDetailHeaderRenderer").find("musicResponsiveHeaderRenderer")
        val title = header.at("title").text.orEmpty()
        val cover = Parse.thumbnail(
            header.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails") ?: header.find("thumbnails"),
        )
        val shelf = response.find("musicPlaylistShelfRenderer") ?: response.find("musicShelfRenderer")
        val songs = shelf.at("contents").arr.orEmpty().mapNotNull { Parse.responsiveItem(it) as? Song }.toMutableList()
        var token = Parse.continuationToken(shelf)
        while (token != null && songs.size < maxSongs) {
            val more = runCatching { api.continuation("browse", token) }.getOrNull() ?: break
            val items: List<JsonElement> = more.at("onResponseReceivedActions", 0, "appendContinuationItemsAction",
                "continuationItems").arr
                ?: more.at("continuationContents", "musicPlaylistShelfContinuation", "contents").arr
                ?: break
            val page = items.mapNotNull { Parse.responsiveItem(it) as? Song }
            if (page.isEmpty()) break
            songs += page
            token = items.lastOrNull().at("continuationItemRenderer", "continuationEndpoint", "continuationCommand", "token").str
                ?: more.at("continuationContents", "musicPlaylistShelfContinuation", "continuations", 0,
                    "nextContinuationData", "continuation").str
        }
        val second = header.at("secondSubtitle").text ?: header.at("secondSubtitle", "runs").text
        return PlaylistPage(
            playlist = PlaylistItem(browseId.removePrefix("VL"), title, header.at("subtitle").text, cover),
            songs = MusicOnly.songs(songs, strictMusic && !unfiltered),
            author = header.at("facepile", "avatarStackViewModel", "text", "content").str
                ?: header.at("straplineTextOne").text,
            count = second,
        )
    }

    /** Up next for a song (a radio when [playlistId] is null), plus where its lyrics and related live. */
    suspend fun next(videoId: String?, playlistId: String? = null, params: String? = null, unfiltered: Boolean = false): NextPage {
        val response = api.next(videoId, playlistId, params)
        val tabs = response.at("contents", "singleColumnMusicWatchNextResultsRenderer", "tabbedRenderer",
            "watchNextTabbedResultsRenderer", "tabs").arr.orEmpty()
        val panel = tabs.getOrNull(0).find("playlistPanelRenderer")
        val songs = panel.at("contents").arr.orEmpty().mapNotNull { Parse.queueItem(it) }
        fun tabBrowse(index: Int) = tabs.getOrNull(index).at("tabRenderer", "endpoint", "browseEndpoint", "browseId").str
        val tuners = response.findAll("chipCloudChipRenderer").mapNotNull { chip ->
            val label = chip.at("text").text ?: return@mapNotNull null
            val endpoint = chip.find("watchEndpoint") ?: chip.find("watchPlaylistEndpoint") ?: return@mapNotNull null
            val list = endpoint.at("playlistId").str ?: return@mapNotNull null
            Tuner(label, list, endpoint.at("params").str)
        }.filter { it.label != "All" }
        return NextPage(MusicOnly.songs(songs, strictMusic && !unfiltered), lyricsBrowseId = tabBrowse(1), relatedBrowseId = tabBrowse(2), tuners = tuners)
    }

    /** Plain lyrics as YouTube Music shows them, with their source line. */
    suspend fun lyrics(lyricsBrowseId: String): Pair<String, String?>? {
        val response = api.browse(lyricsBrowseId)
        val shelf = response.find("musicDescriptionShelfRenderer") ?: return null
        val text = shelf.at("description").text ?: return null
        return text to shelf.at("footer").text
    }

    suspend fun related(relatedBrowseId: String): List<Shelf> {
        val response = api.browse(relatedBrowseId)
        return MusicOnly.shelves(response.at("contents", "sectionListRenderer", "contents").arr.orEmpty().mapNotNull { Parse.shelf(it) }, strictMusic)
    }

    companion object {
        private const val SEARCH_TTL_MS = 10 * 60_000L
    }

    /** The full metadata for one song, for links opened from outside the app. */
    suspend fun song(videoId: String): Song? = next(videoId, unfiltered = true).songs.firstOrNull { it.id == videoId }
}
