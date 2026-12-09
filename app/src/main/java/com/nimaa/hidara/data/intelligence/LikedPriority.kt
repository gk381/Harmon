package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.data.model.MusicOnly
import kotlin.math.sqrt

/** Explicit likes are independent of implicit history. Indexed once per taste snapshot. */
internal class LikedPriority private constructor(
    private val ids: Set<String>, private val artists: Map<String, Int>,
    private val albums: Set<String>, private val moodLanguages: Set<Pair<String, String>>,
    private val seeds: List<Song>,
    private val artistIds: Map<String, Int>, private val styles: Set<String>, private val languages: Set<String>,
) {
    val active: Boolean get() = ids.isNotEmpty()
    /** High-level explicit preference, independent of the implicit model's numeric score. */
    fun tier(song: Song, mode: Mode, rejection: Double, recentDays: Double,
             related: Boolean = false, previous: Boolean = false): Int {
        if (!active || mode !in ONLINE_MODES || !song.isYouTube || rejection >= .55) return 0
        val m = AdaptiveRanker.meta(song)
        val artistMatch = artistCount(song) > 0
        val albumMatch = song.album?.id?.let { it in albums } == true
        val styleMatch = styleTags(song).any { it in styles }
        val moodMatch = m.lang != null && m.moods.any { (m.lang to it) in moodLanguages }
        val languageMatch = m.lang != null && m.lang in languages
        val raw = when {
            artistMatch || song.id in ids -> 4
            related || albumMatch -> 3
            styleMatch || moodMatch -> 2
            languageMatch -> 1
            else -> 0
        }
        // Do not pin fresh repeats or strongly rejected tracks to the top.
        return when {
            recentDays < .08 -> 0
            recentDays < 1 || previous -> (raw - 1).coerceAtLeast(0)
            else -> raw
        }
    }
    fun isLiked(song: Song): Boolean = song.isYouTube && song.id in ids
    fun preferredSeeds(): List<Song> = seeds
    private fun artistCount(song: Song): Int = maxOf(
        AdaptiveRanker.meta(song).artists.maxOfOrNull { artists[it] ?: 0 } ?: 0,
        song.artists.maxOfOrNull { it.id?.let(artistIds::get) ?: 0 } ?: 0)
    fun affinity(song: Song): Double {
        if (!active || !song.isYouTube) return 0.0
        val meta = AdaptiveRanker.meta(song)
        val count = artistCount(song)
        val artistBonus = if (count > 0) 1.55 + .15 * sqrt((count - 1).coerceAtMost(9).toDouble()) else 0.0
        val albumBonus = if (song.album?.id?.let { it in albums } == true) .65 else 0.0
        val similar = if (meta.lang != null && meta.moods.any { (meta.lang to it) in moodLanguages }) .55 else 0.0
        val style = if (styleTags(song).any { it in styles }) .65 else 0.0
        return (artistBonus + albumBonus + similar + style + if (song.id in ids) .65 else 0.0).coerceAtMost(3.0)
    }
    fun bonus(song: Song, mode: Mode, rejection: Double, recentDays: Double): Double {
        // Explicit custom/mood requests keep their original ranking intent.
        if (mode !in ONLINE_MODES || !song.isYouTube || rejection >= .55) return 0.0
        val freshness = when { recentDays < .08 -> .15; recentDays < 1 -> .60; else -> 1.0 }
        return affinity(song) * freshness * (1.0 - rejection.coerceIn(0.0, 1.0))
    }
    /** One rotating, eligible online like; never sends local file IDs to the provider. */
    fun radioSeed(current: Song, queued: List<Song>, now: Long, musicOnly: Boolean, excluded: Set<String> = emptySet()): Song? {
        if (!current.isYouTube) return null
        val blocked = queued.mapTo(hashSetOf()) { it.id }.apply { add(current.id) }
        val allowed = seeds.filter { it.isYouTube && it.id !in excluded && MusicOnly.allows(it, musicOnly) }
        val eligible = allowed.filter { it.id !in blocked }.ifEmpty { allowed }
        if (eligible.isEmpty()) return null
        val index = Math.floorMod(now / 86_400_000L + current.id.hashCode().toLong(), eligible.size.toLong()).toInt()
        return eligible[index]
    }
    companion object {
        // Only explicit metadata tags; no invented acoustic genre or audio features.
        private val styleVocabulary = mapOf(
            "acoustic" to setOf("acoustic", "unplugged"), "lofi" to setOf("lofi", "lo fi"),
            "rock" to setOf("rock"), "pop" to setOf("pop"), "hiphop" to setOf("hip hop", "hiphop", "rap"),
            "edm" to setOf("edm", "electronic", "house", "techno", "trance"),
            "jazz" to setOf("jazz"), "classical" to setOf("classical"), "rnb" to setOf("rnb", "r b", "soul"),
            "folk" to setOf("folk"), "baila" to setOf("baila", "බයිලා"), "reggae" to setOf("reggae"),
            "metal" to setOf("metal"), "instrumental" to setOf("instrumental"),
            "remix" to setOf("remix"), "live" to setOf("live"), "ballad" to setOf("ballad"),
            "devotional" to setOf("devotional", "gospel"))
        private val styleCache = object : ThreadLocal<LinkedHashMap<Pair<String, String>, Set<String>>>() {
            override fun initialValue() = object : LinkedHashMap<Pair<String, String>, Set<String>>(128, .75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, Set<String>>?) = size > 768
            }
        }
        private fun styleTags(song: Song): Set<String> = styleCache.get()!!.getOrPut(song.title to song.album?.title.orEmpty()) {
            val text = " " + AdaptiveRanker.norm(song.title + " " + song.album?.title.orEmpty()) + " "
            styleVocabulary.filterValues { terms -> terms.any { " $it " in text } }.keys
        }
        private val ONLINE_MODES = setOf(Mode.Radio, Mode.Home, Mode.Daily)
        val EMPTY = build(emptyList())
        fun build(liked: List<Song>): LikedPriority {
            val songs = liked.asSequence().filterNot { !it.isYouTube }.distinctBy { it.id }.take(1000).toList()
            val counts = mutableMapOf<String, Int>()
            val albums = hashSetOf<String>()
            val ids = mutableMapOf<String, Int>()
            val styles = hashSetOf<String>()
            val languages = hashSetOf<String>()
            val pairs = hashSetOf<Pair<String, String>>()
            for (song in songs) {
                val m = AdaptiveRanker.meta(song)
                for (a in m.artists) counts[a] = (counts[a] ?: 0) + 1
                for (id in song.artists.mapNotNull { it.id?.takeIf(String::isNotBlank) }.distinct()) ids[id] = (ids[id] ?: 0) + 1
                styles.addAll(styleTags(song))
                m.lang?.let(languages::add)
                song.album?.id?.takeIf { it.isNotBlank() }?.let(albums::add)
                m.lang?.let { l -> m.moods.forEach { pairs.add(l to it) } }
            }
            return LikedPriority(songs.mapTo(hashSetOf()) { it.id }, counts, albums, pairs, songs, ids, styles, languages)
        }
    }
}
