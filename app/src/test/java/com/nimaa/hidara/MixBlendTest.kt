package com.nimaa.hidara

import com.nimaa.hidara.data.mix.blend
import com.nimaa.hidara.data.model.ArtistRef
import com.nimaa.hidara.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A daily mix should be mostly new each day (a listener said it barely changed). */
class MixBlendTest {
    private fun song(i: Int, artist: String = "a$i") = Song("s$i", "Song $i", listOf(ArtistRef(artist)))

    @Test
    fun yesterdaysSongsAreLeftOutWhileThereAreOthers() {
        val radio = (1..60).map { song(it) }
        val yesterday = blend(emptyList(), radio, emptySet())
        val today = blend(emptyList(), radio, yesterday.map { it.id }.toSet())
        val repeated = today.count { s -> yesterday.any { it.id == s.id } }
        assertEquals(30, today.size)
        assertEquals(0, repeated)
    }

    @Test
    fun aShortRadioStillFillsTheMixWithSomeRepeats() {
        val radio = (1..35).map { song(it) }
        val yesterday = blend(emptyList(), radio, emptySet())
        val today = blend(emptyList(), radio, yesterday.map { it.id }.toSet())
        assertEquals(30, today.size)
        // The 5 not played yesterday come first
        assertTrue(today.take(5).none { s -> yesterday.any { it.id == s.id } })
    }

    @Test
    fun knownSongsAreSpreadAndNoArtistTakesOver() {
        val known = (100..105).map { song(it) }
        val radio = (1..40).map { song(it, artist = if (it <= 20) "same" else "a$it") }
        val mix = blend(known, radio, emptySet())
        assertEquals(known.first().id, mix.first().id)
        assertTrue(mix.indexOfFirst { it.id == known[1].id } >= 5)
        assertTrue(mix.count { it.artists.first().name == "same" } <= 3)
    }
}
