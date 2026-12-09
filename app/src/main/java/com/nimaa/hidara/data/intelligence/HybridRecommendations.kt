package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.innertube.YouTubeMusic
import com.nimaa.hidara.data.model.Song
import kotlinx.coroutines.*

/** Hidara provides the radio/tuner candidate sets; Virel supplies local feedback and ranking. */
internal class HybridRecommendations(
    private val music: YouTubeMusic,
    private val intelligence: MusicIntelligence,
    private val discovery: OnlineDiscovery,
    private val taste: OnlineTasteSources,
    private val feedback: RecommendationFeedback,
) {
    private suspend fun <T> attempt(block: suspend () -> T): T? = try { block() }
        catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    suspend fun radio(seed: Song, queued: List<Song>, limit: Int): List<Song> = coroutineScope {
        val profile = intelligence.safeSnapshot()
        val original = async { attempt { music.next(seed.id) }?.songs.orEmpty() }
        val related = async { attempt { withTimeoutOrNull(3500L) {
            val likes = profile.favouriteSongs.filter { it.id in profile.liked && it.id !in profile.removed }
            discovery.likedSuggestions(likes, music.strictMusic, excluded = profile.removed + profile.skippedRadio)
        } }.orEmpty() }
        val context = async { attempt { withTimeoutOrNull(3500L) { taste.candidates(music.strictMusic, seed) } } }
        val base = original.await()
        val likedRadio = related.await()
        val extra = context.await()
        val merged = intelligence.fuse(listOf(base, likedRadio, extra?.songs.orEmpty()), listOf(2.4, 1.35, .65))
        intelligence.rankProfile(profile.copy(extraArtists = extra?.artists.orEmpty()), merged, Mode.Radio,
            seed, queued, limit = limit, likedRelated = likedRadio.mapTo(hashSetOf()) { it.id },
            sessionRadio = base.mapTo(hashSetOf()) { it.id })
    }

    /** Preserve the tuner/search intent and Hidara's familiar/new interleave; personalize within each pool. */
    suspend fun mix(known: List<Song>, fresh: List<Song>, previous: Set<String>, mode: Mode): Pair<List<Song>, List<Song>> {
        val profile = intelligence.safeSnapshot()
        val knownRanked = intelligence.rankProfile(profile, known, mode, previous = previous, limit = 30)
        val freshRanked = intelligence.rankProfile(profile, fresh, mode, queued = knownRanked, previous = previous, limit = 60)
        return knownRanked to freshRanked
    }

    suspend fun discoveryMix(): List<Song> = coroutineScope {
        val profile = intelligence.safeSnapshot()
        val likes = profile.favouriteSongs.filter { it.id in profile.liked && it.id !in profile.removed }
        val latest = async { attempt { withTimeoutOrNull(6000L) { discovery.latest(DiscoveryPolicy.artists(likes, music.strictMusic), music.strictMusic) } }.orEmpty() }
        val trending = async { attempt { withTimeoutOrNull(6000L) { discovery.trending(music.strictMusic) } }.orEmpty() }
        val similar = async { attempt { withTimeoutOrNull(6000L) { discovery.likedSuggestions(likes, music.strictMusic, excluded = profile.removed + profile.skippedRadio) } }.orEmpty() }
        val merged = intelligence.fuse(listOf(latest.await(), similar.await(), trending.await()), listOf(1.6, 1.8, .7))
        intelligence.rankProfile(profile, merged.filterNot { it.id in profile.seen || it.id in profile.skippedRadio }, Mode.Home, limit = 30)
    }

    fun blocked(id: String): Boolean = feedback.state.value.let { id in it.removed || id in it.blockedSkips }
    fun removed(id: String): Boolean = id in feedback.state.value.removed
}
