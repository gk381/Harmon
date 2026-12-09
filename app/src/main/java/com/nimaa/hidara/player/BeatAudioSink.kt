package com.nimaa.hidara.player

import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

/** Observe PCM before the float/16-bit sink paths split; do not modify audio or DSP output. */
@UnstableApi
class BeatAudioSink(delegate: AudioSink, private val tap: BeatTap) : ForwardingAudioSink(delegate) {
    private var pcm = false
    private var pending: ByteBuffer? = null

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        super.configure(audioSinkConfig)
        val format = audioSinkConfig.format
        pcm = format.sampleMimeType == MimeTypes.AUDIO_RAW
        tap.configure(format.sampleRate, format.channelCount, format.pcmEncoding)
        pending = null
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // The same partially consumed buffer is retried; analyze it only once.
        if (pcm && pending !== buffer && buffer.hasRemaining()) {
            tap.analyze(buffer, presentationTimeUs)
            pending = buffer
        }
        val consumed = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        if (consumed) pending = null
        return consumed
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long =
        super.getCurrentPositionUs(sourceEnded).also(tap::onPosition)

    override fun flush() {
        pending = null
        tap.reset()
        super.flush()
    }

    override fun reset() {
        pending = null
        tap.reset()
        super.reset()
    }
}
