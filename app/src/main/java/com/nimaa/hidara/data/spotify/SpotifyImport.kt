package com.nimaa.hidara.data.spotify

import com.nimaa.hidara.data.innertube.YouTubeMusic
import com.nimaa.hidara.data.model.SearchFilter
import com.nimaa.hidara.data.model.Song
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** A Spotify playlist or album, as its public page lists it. */
class SpotifyList(val kind: String, val id: String, val name: String, val owner: String?, val cover: String?, val tracks: List<SpotifyTrack>)

class SpotifyTrack(val title: String, val artists: List<String>, val durationMs: Long?)

/** What came of matching a Spotify list against YouTube Music. */
class SpotifyMatch(val list: SpotifyList, val songs: List<Song>, val missed: List<SpotifyTrack>)

/**
 * Brings a Spotify playlist or album into hidara. Spotify's public share page lists a
 * playlist's songs without signing in, so there's nothing to log in to and no key
 * to hold; each song is then looked up on YouTube Music by title and artist, keeping
 * only a close match (a wrong song is worse than a missing one). The share page lists
 * up to about a hundred songs of a playlist.
 */
class SpotifyImport(http: OkHttpClient, private val music: YouTubeMusic) {
    private val client = http.newBuilder().callTimeout(30, TimeUnit.SECONDS).followRedirects(true).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** True for a link that needs following first: spotify.link and spoti.fi short links from the Share button. */
    fun isShort(text: String) = Regex("""https?://(spotify\.link|spoti\.fi)/\S+""").containsMatchIn(text)

    suspend fun resolve(text: String): Pair<String, String>? {
        parse(text)?.let { return it }
        val short = Regex("""https?://(?:spotify\.link|spoti\.fi)/\S+""").find(text)?.value ?: return null
        val landed = withContext(Dispatchers.IO) {
            runCatching {
                client.newCall(Request.Builder().url(short).header("User-Agent", BROWSER).build()).execute().use { it.request.url.toString() }
            }.getOrNull()
        } ?: return null
        return parse(landed)
    }

    suspend fun fetch(kind: String, id: String): SpotifyList = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("https://open.spotify.com/embed/$kind/$id").header("User-Agent", BROWSER).header("Accept-Language", "en").build()
        val page = client.newCall(request).execute().use {
            if (it.code == 404) throw IOException("Spotify has no public $kind with that link.")
            if (!it.isSuccessful) throw IOException("Spotify didn't answer (${it.code}).")
            it.body.string()
        }
        val data = Regex("""<script id="__NEXT_DATA__" type="application/json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(page)?.groupValues?.get(1)
            ?: throw IOException("That page couldn't be read. Is the $kind public?")
        val entity = runCatching {
            ((json.parseToJsonElement(data) as JsonObject).path("props", "pageProps", "state", "data", "entity")) as JsonObject
        }.getOrNull() ?: throw IOException("That $kind couldn't be read. Is it public?")
        val tracks = (entity["trackList"] as? JsonArray).orEmpty().mapNotNull { node ->
            val track = node as? JsonObject ?: return@mapNotNull null
            val title = track.text("title") ?: return@mapNotNull null
            SpotifyTrack(
                title = title,
                artists = track.text("subtitle").orEmpty().split(Regex("""\s*,\s*|\s* \s*""")).filter { it.isNotBlank() },
                durationMs = track["duration"]?.jsonPrimitive?.longOrNull,
            )
        }
        if (tracks.isEmpty()) throw IOException("There are no songs to bring in from that $kind.")
        val cover = ((entity["coverArt"] as? JsonObject)?.get("sources") as? JsonArray)
            ?.mapNotNull { it as? JsonObject }?.maxByOrNull { it["width"]?.jsonPrimitive?.longOrNull ?: 0 }?.text("url")
        SpotifyList(kind, id, entity.text("name") ?: entity.text("title") ?: "Spotify $kind", entity.text("subtitle"), cover, tracks)
    }

    /** Finds each song on YouTube Music, a few at a time, reporting how far it has got. */
    suspend fun match(list: SpotifyList, onProgress: (done: Int, total: Int) -> Unit): SpotifyMatch = coroutineScope {
        val gate = Semaphore(4)
        var done = 0
        val found = list.tracks.map { track ->
            async(Dispatchers.IO) {
                val song = gate.withPermit { runCatching { find(track) }.getOrNull() }
                synchronized(this@coroutineScope) { onProgress(++done, list.tracks.size) }
                song
            }
        }.awaitAll()
        val songs = LinkedHashMap<String, Song>()
        val missed = mutableListOf<SpotifyTrack>()
        list.tracks.forEachIndexed { i, track ->
            val song = found[i]
            if (song == null) missed.add(track) else songs.putIfAbsent(song.id, song)
        }
        SpotifyMatch(list, songs.values.toList(), missed)
    }

    private suspend fun find(track: SpotifyTrack): Song? {
        val query = "${track.artists.firstOrNull().orEmpty()} ${track.title}".trim()
        val page = music.search(query, SearchFilter.Songs)
        val candidates = page.shelves.flatMap { it.items }.filterIsInstance<Song>().filter { !it.isVideo }.take(8)
        return candidates.map { it to score(track, it) }.filter { it.second >= MATCH }.maxByOrNull { it.second }?.first
    }

    private fun score(track: SpotifyTrack, song: Song): Int {
        val wanted = norm(clean(track.title))
        val got = norm(clean(song.title))
        var score = when {
            got == wanted -> 60
            got.startsWith(wanted) || wanted.startsWith(got) -> 40
            got.contains(wanted) || wanted.contains(got) -> 25
            else -> return 0
        }
        val artists = track.artists.map { norm(it) }
        val have = song.artists.map { norm(it.name.removeSuffix(" - Topic")) }
        score += when {
            artists.isEmpty() -> 10
            artists.any { a -> have.any { h -> h == a || h.contains(a) || a.contains(h) } } -> 30
            else -> return 0
        }
        val length = track.durationMs
        val ours = song.durationMs
        if (length != null && ours != null) {
            val gap = abs(length - ours)
            score += when {
                gap <= 4_000 -> 15
                gap <= 12_000 -> 5
                gap > 40_000 -> -25
                else -> 0
            }
        }
        return score
    }

    private fun JsonElement?.path(vararg keys: String): JsonElement? = keys.fold(this) { node, key -> (node as? JsonObject)?.get(key) }
    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    companion object {
        private const val MATCH = 70
        private const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        /** The kind and id in a Spotify link ("playlist" or "album"), or null if the text isn't one. */
        fun parse(text: String): Pair<String, String>? {
            val trimmed = text.trim()
            Regex("""spotify:(playlist|album):([A-Za-z0-9]{10,})""").find(trimmed)?.let { return it.groupValues[1] to it.groupValues[2] }
            Regex("""open\.spotify\.com/(?:intl-[a-z]{2,3}(?:-[a-z]+)?/)?(playlist|album)/([A-Za-z0-9]{10,})""").find(trimmed)?.let { return it.groupValues[1] to it.groupValues[2] }
            return null
        }

        /** Packaging that differs between services: (feat. X), - Remastered, (Official Video). */
        internal fun clean(title: String): String = title
            .replace(Regex("""\s*[(\[]\s*(feat\.?|ft\.?|featuring|with)\s[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[(\[][^)\]]*(official|video|audio|lyrics?|visuali[sz]er|remaster(ed)?)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+-\s+(\d{4}\s+)?(remaster(ed)?|single version|radio edit|mono|stereo).*$""", RegexOption.IGNORE_CASE), "")
            .trim()

        internal fun norm(text: String): String = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{M}"""), "")
            .replace("&", "and")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
    }
}
