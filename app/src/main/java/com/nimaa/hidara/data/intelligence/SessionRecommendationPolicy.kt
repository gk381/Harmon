package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.model.Song

/** Strict when metadata identifies the language. Unknown is not assumed English. */
internal object SessionRecommendationPolicy {
    fun eligible(song: Song, seed: Song?, radio: Set<String>): Boolean {
        if (!song.isYouTube) return false
        if (seed == null) return true
        val language = AdaptiveRanker.language(seed)
        val candidateLanguage = AdaptiveRanker.language(song)
        if (language != null && candidateLanguage != language) return false
        val sameArtist = AdaptiveRanker.artists(song).any { it in AdaptiveRanker.artists(seed) }
        val sameMood = AdaptiveRanker.moods(song).any { it in AdaptiveRanker.moods(seed) }
        // For unclassified seeds, only the provider's seed radio or a same-artist match.
        if (language == null && (candidateLanguage != null || (song.id !in radio && !sameArtist))) return false
        val seedMood = AdaptiveRanker.moods(seed)
        val mood = AdaptiveRanker.moods(song)
        if (seedMood.isNotEmpty() && mood.isNotEmpty() && !sameMood) return false
        return true
    }
    /** Recheck known session conflicts in already admitted auto entries. */
    fun compatibleQueued(song: Song, seed: Song): Boolean {
        if (!song.isYouTube || AdaptiveRanker.language(song) != AdaptiveRanker.language(seed)) return false
        val seedMood = AdaptiveRanker.moods(seed)
        val candidateMood = AdaptiveRanker.moods(song)
        return seedMood.isEmpty() || candidateMood.isEmpty() || candidateMood.any { it in seedMood }
    }
    fun isCompletion(heard: Long, duration: Long): Boolean = duration > 0 && heard >= (duration - 14000).coerceAtLeast(0) && heard >= duration * .90
}
