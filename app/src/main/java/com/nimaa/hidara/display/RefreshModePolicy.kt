package com.nimaa.hidara.display

import kotlin.math.abs

internal const val HARMON_TARGET_HZ = 144f
internal data class RefreshMode(val id: Int, val width: Int, val height: Int, val hz: Float)

/** Preserve resolution and choose 144 Hz (including fractional hardware timings).
 * On other panels prefer the fastest mode not exceeding 144 Hz. */
internal fun preferredMode(current: RefreshMode, supported: List<RefreshMode>): RefreshMode {
    val modes = (supported + current).filter {
        it.width == current.width && it.height == current.height && it.hz.isFinite() && it.hz > 0f
    }.distinctBy { it.id }
    fun closest(options: List<RefreshMode>): RefreshMode? = options.minWithOrNull(
        compareBy<RefreshMode> { abs(it.hz - HARMON_TARGET_HZ) }.thenBy { it.id != current.id }.thenBy { it.id }
    )
    return closest(modes.filter { abs(it.hz - HARMON_TARGET_HZ) < 0.75f })
        ?: closest(modes.filter { it.hz <= HARMON_TARGET_HZ })
        ?: closest(modes) ?: current
}
