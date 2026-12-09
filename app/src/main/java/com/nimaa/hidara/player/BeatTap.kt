package com.nimaa.hidara.player

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import kotlin.math.PI
import kotlin.math.sqrt

/** PCM analysis on the audio renderer thread; hits are released against the sink's audible clock. */
@UnstableApi
class BeatTap(private val clock: () -> Long = SystemClock::elapsedRealtime) {
    private var sampleRate = 44_100
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT
    private var lows = DoubleArray(2)
    private var average = 0.0
    private var peak = 0.0
    private var sum = 0.0
    private var all = 0.0
    private var windowFrames = 0
    private var lastDecodedHitUs = Long.MIN_VALUE
    private var loud = 0.0
    private var songLoud = 0.0
    private var heardFrames = 0L
    private val hits = ArrayDeque<Long>()
    @Volatile var lastHitAt = 0L
        private set
    @Volatile var quietSince = 0L
        private set

    fun configure(rate: Int, count: Int, pcmEncoding: Int) {
        sampleRate = rate.coerceAtLeast(1)
        channels = count.coerceIn(1, 32)
        encoding = pcmEncoding
        lows = DoubleArray(channels)
        reset()
    }

    fun reset() {
        hits.clear()
        lows.fill(0.0)
        average = 0.0
        peak = 0.0
        sum = 0.0
        all = 0.0
        windowFrames = 0
        lastDecodedHitUs = Long.MIN_VALUE
        lastHitAt = 0L
        quietSince = 0L
        loud = 0.0
        songLoud = 0.0
        heardFrames = 0L
    }

    fun analyze(buffer: ByteBuffer, presentationUs: Long) {
        val bytes = when (encoding) {
            C.ENCODING_PCM_8BIT -> 1
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 3
            C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> 4
            else -> return
        }
        val data = buffer.duplicate().order(ByteOrder.nativeOrder())
        val alpha = (2 * PI * 150.0 / sampleRate).coerceAtMost(1.0)
        val window = (sampleRate / 50).coerceAtLeast(1) // 20 ms, regardless of decoder buffer size
        var at = data.position()
        var frame = 0L
        while (at + channels * bytes <= data.limit()) {
            var bass = 0.0
            var wide = 0.0
            for (ch in 0 until channels) {
                val v = when (encoding) {
                    C.ENCODING_PCM_16BIT -> data.getShort(at) / 32768.0
                    C.ENCODING_PCM_FLOAT -> data.getFloat(at).takeIf { it.isFinite() }?.toDouble() ?: 0.0
                    else -> HiResInput.sample(data, at, encoding).toDouble()
                }
                at += bytes
                lows[ch] += alpha * (v - lows[ch])
                bass += lows[ch] * lows[ch]
                wide += v * v
            }
            // Energy per channel avoids losing out-of-phase stereo bass.
            sum += bass / channels
            all += wide / channels
            windowFrames++
            frame++
            if (windowFrames >= window) {
                val timeUs = presentationUs + frame * 1_000_000L / sampleRate
                val energy = sqrt(sum / windowFrames)
                val rms = sqrt(all / windowFrames)
                val threshold = maxOf(0.009, average * 1.30, peak * 0.34)
                if (energy > threshold && (lastDecodedHitUs == Long.MIN_VALUE || timeUs - lastDecodedHitUs >= 170_000)) {
                    lastDecodedHitUs = timeUs
                    hits.addLast(timeUs)
                    if (hits.size > 512) hits.removeFirst()
                }
                average += (energy - average) * 0.055
                peak = maxOf(energy, peak * 0.975)
                measure(rms, windowFrames)
                sum = 0.0
                all = 0.0
                windowFrames = 0
            }
        }
    }

    /** The renderer asks for this clock as playback advances; never use decoder wall time for pulses. */
    fun onPosition(positionUs: Long) {
        if (positionUs == Long.MIN_VALUE) return
        var due = false
        while (hits.isNotEmpty() && hits.first <= positionUs) {
            val hit = hits.removeFirst()
            if (positionUs - hit <= 250_000L) due = true
        }
        if (due) lastHitAt = clock()
    }

    private fun measure(rms: Double, frames: Int) {
        val seconds = frames.toDouble() / sampleRate
        loud += (rms - loud) * minOf(1.0, seconds / 0.3)
        heardFrames += frames
        val settled = heardFrames > sampleRate * 10L
        songLoud += (loud - songLoud) * minOf(1.0, seconds / if (settled) 20.0 else 3.0)
        val quiet = settled && (loud < songLoud * 0.2 || loud < 0.002)
        quietSince = if (!quiet) 0L else if (quietSince == 0L) clock() else quietSince
    }
}
