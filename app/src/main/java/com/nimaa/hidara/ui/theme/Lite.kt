package com.nimaa.hidara.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Lite mode, as the drawing code sees it: read where blur, glass, glow and the extra
 * animations are drawn, so they can be left out on phones that can't keep up. Set from
 * the setting by the shell.
 */
object Lite {
    var on by mutableStateOf(false)
}
