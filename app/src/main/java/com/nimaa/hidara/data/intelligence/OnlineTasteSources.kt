package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.Library
import com.nimaa.hidara.data.innertube.YouTubeMusic
import com.nimaa.hidara.data.local.DeviceMusic
import com.nimaa.hidara.data.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Bounded provider discovery: explicit searches, completed tracks and device artist metadata. */
internal class OnlineTasteSources(private val music: YouTubeMusic, private val device: DeviceMusic,
    private val library: Library, private val feedback: RecommendationFeedback) {
    data class Result(val songs: List<Song>, val artists: Set<String>)
    private data class Cache(val at: Long, val result: List<Song>)
    private val lock = Mutex()
    private val cache = LinkedHashMap<Pair<String, Boolean>, Cache>()
    private var localAt = 0L
    private var localArtists = emptyList<ArtistRef>()
    private suspend fun search(query: String, strict: Boolean): List<Song> {
        val key = query to strict
        val now = System.currentTimeMillis()
        synchronized(cache) { cache[key]?.takeIf { now - it.at in 0..300_000L } }?.let { return it.result }
        val result = try { withTimeoutOrNull(3_000L) {
            val page = music.search(query, SearchFilter.Songs)
            MusicOnly.songs((listOfNotNull(page.top) + page.shelves.flatMap { it.items }).filterIsInstance<Song>(), strict).take(20)
        }.orEmpty() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        synchronized(cache) {
            if (result.isNotEmpty()) cache[key] = Cache(now, result)
            while (cache.size > 48) cache.remove(cache.keys.first())
        }
        return result
    }
    suspend fun candidates(strict: Boolean, seed: Song? = null): Result = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val local = lock.withLock {
            if (!device.allowed()) { localArtists = emptyList(); localAt = 0L }
            else if (now - localAt !in 0..300_000L) {
                localArtists = try { device.songs().flatMap { it.artists }.filter { it.name.isNotBlank() && it.name != "<unknown>" }
                    .groupBy { DiscoveryPolicy.nameKey(it.name) }.values.sortedByDescending { it.size }.map { it.first() }.take(40) }
                catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                localAt = now
            }
            localArtists
        }
        val complete = library.db.songs().getAll(feedback.state.value.completed.take(200)).map { it.toSong() }
        val queries = library.recentSearches.first().take(2)
        val hits = coroutineScope { queries.map { q -> async { search(q, strict).take(4) } }.awaitAll().flatten() }
        val refs = (seed?.artists.orEmpty() + hits.flatMap { it.artists } + complete.flatMap { it.artists } + local)
            .filter { AdaptiveRanker.norm(it.name) !in setOf("", "unknown", "various artists") }
            .distinctBy { DiscoveryPolicy.nameKey(it.name) }
        val out = hits.toMutableList()
        // Always include a rotating local/completed artist when present, not just the current seed.
        val rotating = (local + complete.flatMap { it.artists }).distinctBy { DiscoveryPolicy.nameKey(it.name) }
        val chosen = (refs.take(2) + listOfNotNull(rotating.getOrNull(if (rotating.isEmpty()) 0 else Math.floorMod(now / 300_000L, rotating.size.toLong()).toInt()))).distinctBy { DiscoveryPolicy.nameKey(it.name) }
        out += coroutineScope { chosen.map { artist -> async { search(artist.name, strict).filter { s -> s.artists.any { DiscoveryPolicy.matches(it, artist) } } } }.awaitAll().flatten() }
        Result(out.distinctBy { it.id }, refs.mapTo(hashSetOf()) { AdaptiveRanker.norm(it.name) })
    }
}
