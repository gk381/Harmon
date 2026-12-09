package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.innertube.YouTubeMusic
import com.nimaa.hidara.data.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Independent, bounded discovery shelves. No changes to the existing Like-First ranker. */
internal class OnlineDiscovery(private val music: YouTubeMusic,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private data class Cached<T>(val at: Long, val value: T, val ttl: Long)
    private val releaseLock = Mutex()
    private val chartLock = Mutex()
    private val releases = LinkedHashMap<Pair<ArtistRef, Boolean>, Cached<List<Song>>>()
    private val charts = mutableMapOf<Boolean, Cached<List<Song>>>()
    private suspend fun <T> attempt(block: suspend () -> T): T? = try { block() }
        catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    private fun fresh(entry: Cached<*>) = clockMs() - entry.at in 0 until entry.ttl
    suspend fun latest(artists: List<ArtistRef>, strict: Boolean, force: Boolean = false): List<Song> = withContext(Dispatchers.IO) {
        releaseLock.withLock {
            val out = mutableListOf<List<Song>>()
            for (ref in artists.take(4)) {
                val key = ref to strict
                val old = releases[key]
                if (!force && old != null && fresh(old)) { out.add(old.value); continue }
                var incomplete = false
                val result = attempt {
                    val id = ref.id?.takeIf { it.startsWith("UC") } ?: music.search(ref.name, SearchFilter.Artists).let { page ->
                        (listOfNotNull(page.top) + page.shelves.flatMap { it.items }).filterIsInstance<ArtistItem>()
                            .firstOrNull { DiscoveryPolicy.nameKey(it.title) == DiscoveryPolicy.nameKey(ref.name) }?.id
                    }
                    if (id == null) emptyList() else {
                        val artist = ArtistRef(ref.name,id)
                        val page = music.artist(id)
                        val year = java.time.Year.now().value
                        val albums = DiscoveryPolicy.releases(page, artist, year)
                        val songs = mutableListOf<Song>()
                        // At most two release-page calls per artist, only when metadata is recent.
                        for (album in albums) {
                            val tracks = attempt { music.album(album.id).songs } ?: run { incomplete = true; emptyList() }
                            songs += DiscoveryPolicy.releaseSongs(tracks, artist, strict)
                        }
                        songs.distinctBy { it.id }.take(8)
                    }
                }
                // A failed or partial provider response must not suppress discovery for six hours.
                val failed = result == null || incomplete
                val songs = result.orEmpty().ifEmpty { if (failed) old?.value.orEmpty() else emptyList() }
                val ttl = if (failed || songs.isEmpty()) RETRY_TTL else RELEASE_TTL
                releases[key] = Cached(clockMs(), songs, ttl)
                while (releases.size > 24) releases.remove(releases.keys.first())
                out.add(songs)
            }
            // Round robin prevents the most-liked artist from consuming the entire shelf.
            (0 until 8).flatMap { i -> out.mapNotNull { it.getOrNull(i) } }.distinctBy { it.id }.take(24)
        }
    }
    suspend fun trending(strict: Boolean, force: Boolean = false): List<Song> = withContext(Dispatchers.IO) {
        chartLock.withLock {
            charts[strict]?.takeIf { !force && fresh(it) }?.let { return@withLock it.value }
            var incomplete = false
            val shelves = attempt { music.explore().let { explore ->
                val chart = explore.shortcuts.firstOrNull { it.browseId.contains("chart", true) || it.title.contains("chart", true) }
                if (chart != null) music.categoryPage(chart.browseId, chart.params) else explore.shelves
            } } ?: run {
                val previous = charts[strict]?.value.orEmpty()
                charts[strict] = Cached(clockMs(), previous, RETRY_TTL)
                return@withLock previous
            }
            val direct = shelves.filter { DiscoveryPolicy.chartTitle(it.title) }.flatMap { it.items.filterIsInstance<Song>() }
            val playlists = shelves.flatMap { it.items.filterIsInstance<PlaylistItem>() }.filter { DiscoveryPolicy.chartTitle(it.title) }
                .distinctBy { it.id }.sortedByDescending { it.title.contains("daily", true) }.take(2)
            val raw = direct.toMutableList()
            for (playlist in playlists) {
                val page = attempt { music.playlist(playlist.id, maxSongs = 30) }
                if (page == null) { incomplete = true; continue }
                raw += page.songs.take(30)
            }
            val items = mutableListOf<Song>()
            val seen = hashSetOf<String>()
            var searches = 0
            for (song in raw.distinctBy { it.id }) {
                if (items.size >= 24) break
                if (!song.isYouTube) continue
                if (MusicOnly.allows(song, strict)) { if (seen.add(song.id)) items.add(song) }
                else if (strict && searches < 6 && song.artists.isNotEmpty()) {
                    searches++
                    val page = attempt { music.search("${song.title} ${song.artists.first().name}", SearchFilter.Songs) }
                    if (page == null) incomplete = true
                    val audio = page?.let {
                        DiscoveryPolicy.matchingAudio(song, (listOfNotNull(it.top) + it.shelves.flatMap { shelf -> shelf.items }).filterIsInstance<Song>())
                    }
                    if (audio != null && seen.add(audio.id)) items.add(audio)
                }
            }
            DiscoveryPolicy.chartSongs(items,strict).ifEmpty {
                if (incomplete) charts[strict]?.value.orEmpty() else emptyList()
            }.also {
                charts[strict] = Cached(clockMs(), it, if (incomplete || it.isEmpty()) RETRY_TTL else CHART_TTL)
            }
        }
    }
    suspend fun likedSuggestions(likes: List<Song>, strict: Boolean, rotation: Int = 0, excluded: Set<String> = emptySet()): List<Song> = withContext(Dispatchers.IO) {
        val likedIds = likes.mapTo(HashSet()) { it.id }
        val recordings = likes.mapTo(HashSet(), DiscoveryPolicy::recording)
        val seen = hashSetOf<String>()
        val picks = mutableListOf<Song>()
        fun add(song: Song) {
            if (song.isYouTube && song.id !in likedIds && MusicOnly.allows(song, strict) &&
                song.id !in excluded && seen.add(song.id) && recordings.add(DiscoveryPolicy.recording(song))) {
                picks.add(song)
            }
        }
        val artists = likes.asSequence().filter { it.id !in excluded && MusicOnly.allows(it, strict) }
            .take(1000).distinctBy { DiscoveryPolicy.nameKey(it.artists.firstOrNull()?.name.orEmpty()).ifEmpty { it.id } }.toList()
        // Keep the newest artist and cycle through the rest on explicit refresh.
        val seeds = artists.take(1).toMutableList()
        val others = artists.size - 1
        if (others > 0) {
            val start = Math.floorMod(rotation.toLong() * 2L, others.toLong()).toInt()
            repeat(minOf(2, others)) { seeds += artists[1 + (start + it) % others] }
        }
        for (seed in seeds) {
            val before = picks.size
            if (seed.isYouTube) {
                val radio = attempt { music.next(seed.id, "RDAMVM" + seed.id) }
                radio?.songs?.take(24)?.forEach(::add)
                val seedArtists = AdaptiveRanker.artists(seed)
                val otherArtists = picks.subList(before, picks.size).count { candidate ->
                    val names = AdaptiveRanker.artists(candidate)
                    names.isNotEmpty() && names.none { it in seedArtists }
                }
                if (otherArtists < 3) radio?.relatedBrowseId?.let { browseId ->
                    attempt { music.related(browseId) }.orEmpty().asSequence()
                        .flatMap { it.items.asSequence().filterIsInstance<Song>() }
                        .filter { track -> AdaptiveRanker.artists(track).any { it !in seedArtists } }
                        .take(16).forEach(::add)
                }
            }
            if (picks.size == before) {
                val artist = seed.artists.firstOrNull { it.name.isNotBlank() } ?: continue
                val page = attempt { music.search(artist.name, SearchFilter.Songs) } ?: continue
                (listOfNotNull(page.top) + page.shelves.flatMap { it.items }).filterIsInstance<Song>()
                    .filter { song -> song.artists.any { DiscoveryPolicy.matches(it, artist) } }.take(24).forEach(::add)
            }
        }
        picks
    }

    private companion object {
        const val RETRY_TTL = 60_000L
        const val RELEASE_TTL = 6 * 60 * 60_000L
        const val CHART_TTL = 2 * 60 * 60_000L
    }
}
