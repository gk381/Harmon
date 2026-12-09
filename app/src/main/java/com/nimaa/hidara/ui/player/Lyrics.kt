package com.nimaa.hidara.ui.player

import androidx.compose.runtime.Composable

/** A lyrics source's name as shown ("BetterLyrics", "LRCLIB"), from how it's stored. */
@Composable
fun sourceName(source: String): String = com.nimaa.hidara.data.LyricsSource.byKey(source)?.label ?: source
