package com.nimaa.hidara

import com.nimaa.hidara.ui.player.LyricClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricClockTest {
    private val frame = 16_666_667L

    @Test
    fun runsSmoothlyBetweenSteppedReadings() {
        val clock = LyricClock()
        var shown = clock.frame(0, 10_000, playing = true, speed = 1f, jump = 0)
        // The player only reports in 250 ms steps; the clock moves every frame and never backwards
        for (i in 1..120) {
            val elapsedMs = i * frame / 1_000_000
            val reading = 10_000 + elapsedMs / 250 * 250
            val next = clock.frame(i * frame, reading, true, 1f, 0)
            assertTrue("went backwards at frame $i: $next < $shown", next >= shown)
            shown = next
        }
        // Two seconds on, within a step of where the song is
        assertTrue("ended at $shown", shown in 11_750..12_250)
    }

    @Test
    fun aSeekMovesItAtOnce() {
        val clock = LyricClock()
        clock.frame(0, 30_000, true, 1f, jump = 0)
        assertEquals(5_000L, clock.frame(frame, 5_000, true, 1f, jump = 1))
    }

    @Test
    fun aDriftIsAbsorbedNotJumped() {
        val clock = LyricClock()
        clock.frame(0, 10_000, true, 1f, 0)
        // The player says 200 ms further on than the clock has got to: the clock speeds up, it doesn't leap
        val after = clock.frame(frame, 10_216, true, 1f, 0)
        assertTrue(after in 10_017..10_100)
    }
}
