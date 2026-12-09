package com.nimaa.hidara.data.intelligence

internal const val LIKED_SKIP_SOURCE = "phone_liked_skip"

/** Service lifetime is one session unless playback has been idle for half an hour. */
internal class RadioSession {
    private var stoppedAt: Long? = null

    fun playbackChanged(playing: Boolean, elapsed: Long): Boolean {
        if (!playing) {
            if (stoppedAt == null) stoppedAt = elapsed
            return false
        }
        val since = stoppedAt
        stoppedAt = null
        return since != null && elapsed - since >= 30 * 60_000L
    }
}
