package com.nimaa.hidara.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs

/**
 * The playhead the lyrics are drawn against: a clock of its own that runs
 * every frame and is steered toward the player's position rather than set to
 * it.
 *
 * The player's position arrives in small irregular steps, and a highlight set
 * straight from it jitters and now and then slips backwards. Here the shown
 * time always moves forward at the playback rate, a little faster when it has
 * fallen behind and a little slower when it has run ahead, so the gap closes
 * without anything ever visibly stopping or reversing. Only a real jump (a seek,
 * a skip, a restart) or a gap too wide to be drift moves it at once.
 */
class LyricClock {
    private var shown = 0.0
    private var lastNs = 0L
    private var started = false
    private var lastJump = Int.MIN_VALUE

    /** Advance one frame. [reading] is the player's position now; returns the time to draw. */
    fun frame(nowNs: Long, reading: Long, playing: Boolean, speed: Float, jump: Int): Long {
        val dt = if (!started) 0.0 else ((nowNs - lastNs) / 1_000_000.0).coerceIn(0.0, 100.0)
        started = true
        lastNs = nowNs
        val error = reading - shown
        when {
            jump != lastJump || abs(error) > SNAP_MS -> {
                shown = reading.toDouble()
                lastJump = jump
            }
            !playing -> shown += error * (dt / SETTLE_MS).coerceAtMost(1.0)
            else -> {
                // Closes the gap with a time constant of CORRECTION_MS, never slower than half speed
                val rate = (1.0 + error / CORRECTION_MS).coerceIn(MIN_RATE, MAX_RATE)
                shown += dt * rate * speed
            }
        }
        return shown.toLong()
    }

    private companion object {
        const val SNAP_MS = 1_200.0
        const val SETTLE_MS = 120.0
        const val CORRECTION_MS = 220.0
        const val MIN_RATE = 0.5
        const val MAX_RATE = 1.6
    }
}

/**
 * The song position for lyrics, updated every frame by a [LyricClock]. Read the
 * returned state inside draw or layout lambdas so a tick redraws rather than
 * recomposes.
 */
@Composable
fun rememberLyricTime(
    position: () -> Long,
    playing: () -> Boolean,
    speed: () -> Float,
    jumps: () -> Int,
    offsetMs: Long,
): State<Long> {
    val time = remember { mutableLongStateOf(position() + offsetMs) }
    val clock = remember { LyricClock() }
    LaunchedEffect(offsetMs) {
        while (true) {
            withFrameNanos { now ->
                time.longValue = clock.frame(now, position() + offsetMs, playing(), speed(), jumps())
            }
        }
    }
    return time
}
