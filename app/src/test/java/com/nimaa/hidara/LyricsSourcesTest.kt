package com.nimaa.hidara

import com.nimaa.hidara.data.lyrics.BetterLyrics
import com.nimaa.hidara.data.lyrics.KuGou
import com.nimaa.hidara.data.lyrics.Lrc
import com.nimaa.hidara.data.lyrics.LrcWriter
import com.nimaa.hidara.data.lyrics.LyricsHttp
import com.nimaa.hidara.data.lyrics.LyricsPlus
import com.nimaa.hidara.data.lyrics.LyricsQuery
import com.nimaa.hidara.data.lyrics.SimpMusic
import com.nimaa.hidara.data.lyrics.Ttml
import com.nimaa.hidara.data.lyrics.Unison
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class LyricsSourcesTest {
    private val ttml = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
          <body><div>
            <p begin="27.395" end="28.960" ttm:agent="v1"><span begin="27.395" end="27.549">I</span> <span begin="27.549" end="27.740">been</span> <span begin="27.8" end="28.0">e</span><span begin="28.0" end="28.4">nough</span><span ttm:role="x-bg"><span begin="28.5" end="28.9">(oh)</span></span></p>
            <p begin="1:02.5" end="1:04">Plain line</p>
          </div></body>
        </tt>
    """.trimIndent()

    @Test
    fun ttmlGluesSyllablesIntoWordsAndDropsBackingVocals() {
        val lines = Ttml.parse(ttml)
        assertEquals(2, lines.size)
        assertEquals(listOf("I", "been", "enough"), lines[0].words.map { it.text })
        assertEquals(27_800L, lines[0].words[2].start)
        assertEquals("Plain line", lines[1].text)
        assertEquals(62_500L, lines[1].start)
    }

    @Test
    fun writtenLrcParsesBackWithWordTiming() {
        val lrc = LrcWriter.write(Ttml.parse(ttml))
        val (lines, wordLevel) = Lrc.parse(lrc, 200_000)
        assertTrue(wordLevel)
        assertEquals("I been enough", lines[0].text)
        assertEquals(27_390L, lines[0].start)
        assertEquals(27_540L, lines[0].words[1].start)
    }

    @Test
    fun kugouCreditsAndInstrumentalNoticeAreDropped() {
        val lrc = "[00:00.10]Song - Artist\n[00:01.00]作词：Someone\n[00:12.00]First line\n[00:15.00]Second line\n[03:00.00]Mixed by: X"
        assertEquals("[00:12.00]First line\n[00:15.00]Second line", KuGou.stripCredits(lrc))
        assertTrue(KuGou.isInstrumentalNotice("[00:00.00]纯音乐，请欣赏"))
    }

    // Against the real services (-Plive): which of them answer for a well-known song
    @Test
    fun liveProvidersAnswer() = runBlocking {
        assumeTrue("set -Plive to run", System.getProperty("hidara.live") == "true")
        val net = LyricsHttp(OkHttpClient.Builder().readTimeout(20, TimeUnit.SECONDS).build(), "hidara-test")
        val q = LyricsQuery("Blinding Lights", "The Weeknd", "After Hours", 200_000, "4NRXx6U8ABQ")
        val answers = mapOf(
            "BetterLyrics" to runCatching { BetterLyrics(net).find(q) }.getOrNull(),
            "LyricsPlus" to runCatching { LyricsPlus(net).find(q) }.getOrNull(),
            "KuGou" to runCatching { KuGou(net).find(q) }.getOrNull(),
            "Unison" to runCatching { Unison(net).find(q) }.getOrNull(),
            "SimpMusic" to runCatching { SimpMusic(net).find(q) }.getOrNull(),
        )
        answers.forEach { (name, found) ->
            val words = found?.text?.contains('<') == true
            println("$name: ${if (found == null) "nothing" else "${if (found.synced) "timed" else "plain"}${if (words) ", word timed" else ""}, ${found.text.lines().size} lines: ${found.text.lines().getOrNull(3)}"}")
        }
        assertTrue(answers.values.count { it?.synced == true } >= 2)
    }
}
