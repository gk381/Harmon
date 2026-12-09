package com.nimaa.hidara

import com.nimaa.hidara.data.stream.BotCheckException
import com.nimaa.hidara.data.stream.ResolvedStream
import com.nimaa.hidara.data.stream.StreamResolver
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException

/**
 * The bot-check ladder, against the real YouTube (run with -Plive). A real
 * bot check needs a VPN, so the usual route is made to throw NewPipe's own
 * bot-check exception and the fallbacks have to come up with audio that
 * actually plays.
 */
class BotCheckLadderTest {
    private val http = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
    private val song = "4NRXx6U8ABQ"

    private fun live() = assumeTrue("set -Plive to run", System.getProperty("hidara.live") == "true")

    private fun fetch(stream: ResolvedStream): Pair<Int, String> {
        val request = Request.Builder().url(stream.url).header("Range", "bytes=0-65535")
            .apply { stream.headers.forEach { (k, v) -> header(k, v) } }
            .build()
        return http.newCall(request).execute().use { r ->
            val bytes = r.body.bytes().size
            println("  ${stream.via}: ${r.code} ${r.header("Content-Type")} $bytes bytes, ${stream.mimeType} ${stream.bitrate} kbps")
            r.code to r.header("Content-Type").orEmpty()
        }
    }

    @Test
    fun everyFallbackRouteServesAudioOrSaysWhy() {
        live()
        val resolver = StreamResolver(http)
        var working = 0
        for (route in StreamResolver.Route.entries - StreamResolver.Route.NewPipe - StreamResolver.Route.Account) {
            val result = runCatching { resolver.viaRoute(route, song) }
            result.onSuccess { stream ->
                val (code, type) = fetch(stream)
                if (code == 206 && (type.startsWith("audio/") || type.startsWith("video/"))) working++
            }
            result.onFailure { println("  $route: failed: ${it.message}") }
        }
        assertTrue("at least two fallback routes play from here", working >= 2)
    }

    @Test
    fun aBotCheckOnTheUsualRouteFallsBackToPlayableAudio() {
        live()
        val resolver = StreamResolver(http)
        resolver.newPipeRoute = { _, _ -> throw SignInConfirmNotBotException("Sign in to confirm you're not a bot") }
        val stream = resolver.resolveBlocking(song)
        assertNotEquals("newpipe", stream.via)
        val (code, _) = fetch(stream)
        assertEquals(206, code)

        // The winner goes first for the next song too
        val next = resolver.resolveBlocking("mzB1VGEGcSU")
        assertEquals(stream.via, next.via)
    }

    @Test
    fun whenEveryRouteIsWalledItFailsFastAfterwards() {
        live()
        val players = AtomicInteger()
        // Every client's player request gets YouTube's bot answer
        val walled = http.newBuilder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            if (url.contains("/youtubei/v1/player")) {
                players.incrementAndGet()
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in to confirm you're not a bot"}}"""
                            .toResponseBody("application/json".toMediaType()),
                    )
                    .build()
            } else {
                chain.proceed(chain.request())
            }
        }.build()
        val resolver = StreamResolver(walled)
        resolver.newPipeRoute = { _, _ -> throw SignInConfirmNotBotException("Sign in to confirm you're not a bot") }
        val first = runCatching { resolver.resolveBlocking(song) }.exceptionOrNull()
        assertTrue(first is BotCheckException)
        assertTrue(first!!.message!!.contains("connect your YouTube Music account"))
        val asked = players.get()
        val started = System.nanoTime()
        val second = runCatching { resolver.resolveBlocking("mzB1VGEGcSU") }.exceptionOrNull()
        val tookMs = (System.nanoTime() - started) / 1_000_000
        println("  walled: first try asked $asked clients; second failed in $tookMs ms")
        assertTrue(second is BotCheckException)
        assertEquals("no route is asked again for five minutes", asked, players.get())
        assertTrue(tookMs < 50)

        // Retry (or the VPN switching off) clears that, and the ladder is walked again at once
        resolver.reset()
        runCatching { resolver.resolveBlocking("mzB1VGEGcSU") }
        assertTrue("asked again after reset", players.get() > asked)
    }

    @Test
    fun theVisitorIdRoutesServeOpus() {
        live()
        val resolver = StreamResolver(http)
        for (route in listOf(StreamResolver.Route.VisionOs, StreamResolver.Route.AndroidVr)) {
            val stream = resolver.viaRoute(route, song)
            val (code, type) = fetch(stream)
            println("  $route: ${stream.mimeType} ${stream.bitrate} kbps, $code $type")
            assertEquals(206, code)
            assertTrue(type.startsWith("audio/"))
        }
    }

    @Test
    fun aBotCheckFallsBackToTheBestAudioFirst() {
        live()
        val resolver = StreamResolver(http)
        resolver.newPipeRoute = { _, _ -> throw SignInConfirmNotBotException("Sign in to confirm you're not a bot") }
        val stream = resolver.resolveBlocking(song)
        println("  fell back to ${stream.via}: ${stream.mimeType} ${stream.bitrate} kbps")
        assertEquals("visionos", stream.via)
    }

    @Test
    fun onAVpnTheMessageSaysToSwitchServerAndRetry() {
        val message = BotCheckException(signedIn = false, onVpn = true).message!!
        assertTrue(message.contains("VPN server") && message.contains("Retry"))
    }
}
