package com.nimaa.hidara

import com.nimaa.hidara.data.innertube.InnerTube
import com.nimaa.hidara.data.innertube.YouTubeMusic
import com.nimaa.hidara.data.model.SearchFilter
import com.nimaa.hidara.data.model.Song
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** What mixes and fast search stand on, against the real YouTube Music (-Plive). */
class LiveMixesTest {
    private val http = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
    private val music = YouTubeMusic(InnerTube(http, locale = Locale.US))

    private fun live() = assumeTrue("set -Plive to run", System.getProperty("hidara.live") == "true")

    @Test
    fun radiosOfferMoodAndEraTunersThatPlay() = runBlocking {
        live()
        val seed = music.search("Kannalane Bombay", SearchFilter.Songs).shelves.flatMap { it.items }.filterIsInstance<Song>().first()
        val radio = music.next(seed.id)
        println("tuners: " + radio.tuners.joinToString { it.label })
        assertTrue(radio.songs.size > 20)
        val tuned = radio.tuners.first { it.label.endsWith("0s") || it.label in listOf("Chill", "Upbeat", "Romance", "Party") }
        val songs = music.next(null, tuned.playlistId, tuned.params).songs
        println("${tuned.label}: ${songs.size} songs, " + songs.take(4).joinToString { it.title })
        assertTrue(songs.size > 15)
        // A tuned radio is a different list, not the same radio again
        assertTrue(songs.map { it.id }.toSet() != radio.songs.map { it.id }.toSet())
    }

    @Test
    fun suggestionsCarryInstantResults() = runBlocking {
        live()
        val start = System.currentTimeMillis()
        val s = music.suggestions("linkin park numb")
        println("suggestions in ${System.currentTimeMillis() - start} ms: ${s.texts.size} texts, " +
            s.items.joinToString { "${it.title} (${it::class.simpleName})" })
        assertTrue(s.texts.isNotEmpty())
        assertTrue(s.items.any { it is Song && it.artists.isNotEmpty() })
    }

    @Test
    fun aPrefetchedSearchIsInstant() = runBlocking {
        live()
        music.prefetch("arijit singh")
        Thread.sleep(3000)
        val start = System.currentTimeMillis()
        val page = music.search("Arijit Singh ")
        val ms = System.currentTimeMillis() - start
        println("search after prefetch: $ms ms")
        assertTrue(page.shelves.isNotEmpty() || page.top != null)
        assertTrue(ms < 50)
    }
}
