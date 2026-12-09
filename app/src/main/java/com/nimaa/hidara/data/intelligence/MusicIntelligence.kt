package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.db.HidaraDb
import com.nimaa.hidara.data.model.Shelf
import com.nimaa.hidara.data.model.MusicOnly
import com.nimaa.hidara.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One shared, short-lived taste snapshot; all history IO and ranking off the UI/audio thread. */
internal class MusicIntelligence(private val db: HidaraDb, private val modelFile: java.io.File? = null, private val constrained: () -> Boolean = { false }, private val feedback: RecommendationFeedback? = null, private val musicOnly: () -> Boolean = { false }) {
    private val lock = Mutex()
    private val compute = Dispatchers.Default.limitedParallelism(1)
    private var cached: AdaptiveRanker.Profile? = null
    private val historyRevision = java.util.concurrent.atomic.AtomicLong()
    private var cachedRevision = -1L
    fun listeningChanged() { historyRevision.incrementAndGet() }

    private var cachedAt = 0L
    private var cachedLikes: List<Song> = emptyList()
    private var cachedMusicOnly = false
    private var trainedOn: List<Listen>? = null
    private var learnedModel: HyperLearner.Model? = null
    suspend fun snapshot(): AdaptiveRanker.Profile = withContext(Dispatchers.IO) {
        lock.withLock {
            val revision = historyRevision.get()
            val now = System.currentTimeMillis()
            // Read explicit preferences before using the TTL: a new Like/Unlike trains the next ranking.
            val allLiked = db.songs().liked().first()
            val liked = allLiked.take(1000).map { it.toSong() }
            val strict = musicOnly()
            val onlineLikes = sequence {
                yieldAll(liked.asSequence().filterNot { !it.isYouTube })
                yieldAll(allLiked.asSequence().drop(liked.size).map { it.toSong() }.filter { it.isYouTube })
            }.filter { MusicOnly.allows(it, strict) }.take(1000).toList()
            val likeKey = liked + onlineLikes
            cached?.takeIf { cachedRevision == revision && now-cachedAt in 0..30_000L && cachedLikes == likeKey && cachedMusicOnly == strict }?.let { return@withLock it }
            val events = db.plays().recentPlays(2400).first()
            val entities = events.map { it.songId }.distinct().chunked(400).flatMap { db.songs().getAll(it) }.associateBy { it.id }
            val listens = events.filterNot { it.source == LIKED_SKIP_SOURCE }.mapNotNull { e -> entities[e.songId]?.toSong()?.let { Listen(it,e.playedAt,e.msPlayed,e.skipped,e.source != "phone" && e.source != "phone_radio", e.source == "phone_radio") } }
            val zone=java.time.ZoneId.systemDefault()
            val ordered=withContext(compute) { HyperLearner.Model.ordered(listens,now) }
            val restored=if(learnedModel==null) modelFile?.let { HyperLearner.Model.load(it,ordered,now,zone) } else null
            val old=learnedModel ?: restored
            val model=withContext(compute) {
                HyperLearner.Model.refresh(old, if(restored!=null) ordered else trainedOn,listens,now,zone)
            }
            if(model!==old) modelFile?.let { runCatching { model.save(it,ordered) } }
            learnedModel=model;trainedOn=ordered
            withContext(compute) { AdaptiveRanker.profile(listens,liked,now,zone,model).copy(likedPriority = LikedPriority.build(onlineLikes)) }.also { cached=it; cachedAt=now; cachedRevision=revision; cachedLikes=likeKey; cachedMusicOnly=strict }
        }
    }
    fun currentFeedback(p: AdaptiveRanker.Profile): AdaptiveRanker.Profile = feedback?.state?.value?.let {
        p.copy(removed = it.removed, skippedRadio = it.blockedSkips, completed = it.completed)
    } ?: p
    suspend fun safeSnapshot(): AdaptiveRanker.Profile = try { currentFeedback(snapshot()) }
    catch(e: CancellationException) { throw e }
    catch(_: Exception) { withContext(compute) { currentFeedback(AdaptiveRanker.profile(emptyList(),emptyList())) } }

    suspend fun rank(candidates: List<Song>, mode: Mode, seed: Song? = null, queued: List<Song> = emptyList(), limit: Int = 30): List<Song> {
        val p = safeSnapshot()
        return rankProfile(p,candidates,mode,seed,queued,limit=limit)
    }
    suspend fun rankProfile(p: AdaptiveRanker.Profile, candidates: List<Song>, mode: Mode, seed: Song? = null,
        queued: List<Song> = emptyList(), previous: Set<String> = emptySet(), limit: Int = 30,
        familiar: List<Song> = emptyList(), likedRelated: Set<String> = emptySet(), sessionRadio: Set<String>? = null): List<Song> = withContext(compute) {
        val allowed = MusicOnly.songs(candidates, musicOnly())
        val known = MusicOnly.songs(familiar, musicOnly())
        MusicOnly.songs(AdaptiveRanker.rank(currentFeedback(p),allowed,mode,seed,queued,previous,limit,known, candidateBudget = if(constrained()) 150 else 300, likedRelated = likedRelated, sessionRadio = sessionRadio), musicOnly())
    }
    suspend fun fuse(sources:List<List<Song>>, weights:List<Double> = List(sources.size){1.0}):List<Song> = withContext(compute) { CandidateFusion.fuse(sources,weights) }
    /** Only song-only shelves are personalized. Other editorial shelves and manual order stay intact. */
    suspend fun home(shelves: List<Shelf>): List<Shelf> {
        val p=safeSnapshot()
        if(p.confidence < .10 && !p.likedPriority.active && p.removed.isEmpty()) return shelves
        return withContext(compute) {
            shelves.map { shelf ->
                val cleaned = shelf.copy(items = shelf.items.filter { it !is Song || it.id !in p.removed })
                val songs=cleaned.items.filterIsInstance<Song>()
                if(songs.size != cleaned.items.size || songs.size < 4) cleaned
                else {
                    val ranked = AdaptiveRanker.rank(p,songs.take(60),Mode.Home,limit=60)
                    shelf.copy(items=(ranked + songs.drop(60)).distinctBy { it.id })
                }
            }
        }
    }
}
