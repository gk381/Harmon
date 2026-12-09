package com.nimaa.hidara

import androidx.media3.common.C
import com.nimaa.hidara.player.BeatTap
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class BeatTapTest {
    private fun pcm(float: Boolean, stereoOpposite: Boolean = false, silent: Boolean = false): ByteBuffer {
        val b = ByteBuffer.allocate(960 * 2 * if (float) 4 else 2).order(ByteOrder.nativeOrder())
        repeat(960) { frame ->
            val value = if (silent) 0.0 else 0.5 * sin(2 * PI * 80 * frame / 48000)
            repeat(2) { channel ->
                val v = if (stereoOpposite && channel == 1) -value else value
                if (float) b.putFloat(v.toFloat()) else b.putShort((v * 32767).toInt().toShort())
            }
        }
        return b.flip() as ByteBuffer
    }

    @Test fun beatWaitsForPresentationClockAndDoesNotAlterBuffer() {
        var now = 1000L
        val tap = BeatTap { now }
        tap.configure(48000, 2, C.ENCODING_PCM_16BIT)
        val b = pcm(false, stereoOpposite = true)
        tap.analyze(b, 1_000_000)
        assertEquals(0, b.position())
        tap.onPosition(1_019_999)
        assertEquals(0L, tap.lastHitAt)
        tap.onPosition(1_020_000)
        assertEquals(1000L, tap.lastHitAt)
        now = 1100
        tap.onPosition(1_100_000)
        assertEquals(1000L, tap.lastHitAt)
    }

    @Test fun floatPcmAndFlush() {
        val tap = BeatTap { 2000L }
        tap.configure(48000, 2, C.ENCODING_PCM_FLOAT)
        tap.analyze(pcm(true), 0)
        tap.onPosition(20_000)
        assertEquals(2000L, tap.lastHitAt)
        tap.reset()
        tap.onPosition(100_000)
        assertEquals(0L, tap.lastHitAt)
    }

    @Test fun silenceDoesNotInventBeat() {
        val tap = BeatTap { 3000L }
        tap.configure(48000, 2, C.ENCODING_PCM_16BIT)
        tap.analyze(pcm(false, silent = true), 0)
        tap.onPosition(20_000)
        assertEquals(0L, tap.lastHitAt)
    }
}
