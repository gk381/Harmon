package com.nimaa.hidara.data.motion

import android.util.LruCache
import com.nimaa.hidara.data.model.Song
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Moving covers: the short looping clips some albums have in place of a still
 * cover, as Apple Music's catalog lists them. Found by asking the catalog for
 * the song by name and artist, keeping only a close match (a wrong clip is
 * worse than none), then reading the album's square clip, an HLS stream.
 *
 * The catalog answers to the same anonymous read-only token Apple's web player
 * gives every visitor; it's read from the player's script and kept for half a
 * day, or until the catalog turns it down. Unofficial, so it can stop working:
 * then there's simply no clip and the still cover shows.
 */
class MotionCovers(http: OkHttpClient) {
    private val client = http.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val found = LruCache<String, Clip>(96)
    private val lock = Mutex()
    private var token: String? = null
    private var tokenAt = 0L
    // The US catalog: it has the clips, and isn't missing in countries Apple Music doesn't serve
    private val storefront = "us"

    /** A looping clip for a cover: [square] fills a square, [tall] a 3:4 frame (either may be missing). */
    data class Clip(val square: String?, val tall: String?) {
        val none get() = square == null && tall == null
    }

    /** The clip for [song]'s album, or null when it has none (remembered either way). */
    suspend fun forSong(song: Song): Clip? {
        if (song.isLocalFile || song.isVideo) return null
        val artist = song.artists.firstOrNull()?.name?.removeSuffix(" - Topic") ?: return null
        val key = song.album?.id ?: "$artist|${song.title}"
        found.get(key)?.let { return it.takeUnless { c -> c.none } }
        val clip = runCatching { lookup(song.title, artist, song.album?.title) }.getOrNull() ?: Clip(null, null)
        found.put(key, clip)
        return clip.takeUnless { it.none }
    }

    /** The clip for an album by name, for its page (remembered either way). */
    suspend fun forAlbum(name: String, artist: String?): Clip? {
        val who = artist?.removeSuffix(" - Topic") ?: return null
        val key = "album|$who|$name"
        found.get(key)?.let { return it.takeUnless { c -> c.none } }
        val clip = runCatching { lookupAlbum(name, who) }.getOrNull() ?: Clip(null, null)
        found.put(key, clip)
        return clip.takeUnless { it.none }
    }

    private suspend fun lookupAlbum(name: String, artist: String): Clip? = withContext(Dispatchers.IO) {
        val bearer = bearer() ?: return@withContext null
        val url = "$API/$storefront/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", "$artist ${clean(name)}")
            .addQueryParameter("types", "albums")
            .addQueryParameter("limit", "8")
            .build()
        val albums = (get(url.toString(), bearer)?.obj("results")?.obj("albums")?.get("data") as? JsonArray).orEmpty()
        val wanted = norm(clean(name))
        val who = norm(artist)
        val id = albums.firstOrNull { hit ->
            val attrs = hit.obj("attributes") ?: return@firstOrNull false
            val title = norm(clean(attrs.text("name").orEmpty()))
            val by = norm(attrs.text("artistName").orEmpty())
            // Deluxe and anniversary editions count, an album that merely shares a word doesn't
            (title == wanted || title.startsWith("$wanted ")) && (by == who || by.contains(who) || who.contains(by))
        }?.let { (it as? JsonObject)?.text("id") } ?: return@withContext null
        clipOf(id, bearer)
    }

    private suspend fun lookup(title: String, artist: String, album: String?): Clip? = withContext(Dispatchers.IO) {
        val bearer = bearer() ?: return@withContext null
        val term = "$artist ${clean(title)}"
        val url = "$API/$storefront/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .addQueryParameter("types", "songs")
            .addQueryParameter("limit", "8")
            .build()
        val songs = (get(url.toString(), bearer)?.obj("results")?.obj("songs")?.get("data") as? JsonArray).orEmpty()
        val best = songs.mapNotNull { hit ->
            val attrs = hit.obj("attributes") ?: return@mapNotNull null
            val score = score(attrs, title, artist, album)
            if (score < MATCH) null else score to attrs
        }.maxByOrNull { it.first }?.second ?: return@withContext null
        // The album's id is in the song's own link: .../album/<name>/<id>?i=<song>
        val albumId = Regex("""/album/[^/]+/(\d+)""").find(best.text("url").orEmpty())?.groupValues?.get(1) ?: return@withContext null
        clipOf(albumId, bearer)
    }

    /** The album's clips, read from its catalog entry. */
    private fun clipOf(albumId: String, bearer: String): Clip {
        val albumUrl = "$API/$storefront/albums/$albumId?extend=editorialVideo"
        val video = (get(albumUrl, bearer)?.get("data") as? JsonArray)?.firstOrNull()?.obj("attributes")?.obj("editorialVideo")
            ?: return Clip(null, null)
        return Clip(
            square = video.obj("motionSquareVideo1x1")?.text("video") ?: video.obj("motionDetailSquare")?.text("video"),
            tall = video.obj("motionTallVideo3x4")?.text("video") ?: video.obj("motionDetailTall")?.text("video"),
        )
    }

    /** How well a catalog song matches: the title and the artist both have to agree; the album helps. */
    private fun score(attrs: JsonObject, title: String, artist: String, album: String?): Int {
        val name = norm(attrs.text("name").orEmpty())
        val by = norm(attrs.text("artistName").orEmpty())
        val wanted = norm(clean(title))
        val who = norm(artist)
        var score = 0
        score += when {
            name == wanted -> 50
            name.startsWith(wanted) || wanted.startsWith(name) -> 30
            else -> return 0
        }
        score += when {
            by == who -> 40
            by.contains(who) || who.contains(by) -> 25
            else -> return 0
        }
        if (album != null && norm(attrs.text("albumName").orEmpty()).contains(norm(album))) score += 10
        return score
    }

    private suspend fun bearer(): String? = lock.withLock {
        val now = System.currentTimeMillis()
        token?.let { if (now - tokenAt < TOKEN_LIFE_MS) return it }
        val page = fetch("https://music.apple.com/us/new") ?: return null
        val script = Regex("""/assets/index[^"' ]*\.js""").find(page)?.value ?: return null
        val code = fetch("https://music.apple.com$script") ?: return null
        token = Regex("""eyJ[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{20,}""").find(code)?.value
        tokenAt = now
        token
    }

    private fun fetch(url: String): String? = runCatching {
        client.newCall(Request.Builder().url(url).header("User-Agent", BROWSER).build()).execute().use { if (it.isSuccessful) it.body.string() else null }
    }.getOrNull()

    private fun get(url: String, bearer: String): JsonObject? = runCatching {
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer $bearer")
            .header("Origin", "https://music.apple.com")
            .header("User-Agent", BROWSER)
            .build()
        client.newCall(request).execute().use { response ->
            // Turned down: the token has gone stale, take a fresh one next time
            if (response.code == 401) token = null
            if (!response.isSuccessful) null else json.parseToJsonElement(response.body.string()) as? JsonObject
        }
    }.getOrNull()

    private fun JsonElement?.obj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject
    private fun JsonObject.text(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()

    private companion object {
        const val API = "https://amp-api.music.apple.com/v1/catalog"
        const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val TOKEN_LIFE_MS = 12 * 3600_000L
        const val MATCH = 70

        /** Credits and packaging off a YouTube title: (feat. X), (Official Video) and the like. */
        fun clean(title: String): String = title
            .replace(Regex("""\s*[(\[]\s*(feat\.?|ft\.?|featuring|with)\s[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[(\[][^)\]]*(official|video|audio|lyrics?|visuali[sz]er)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
            .trim()

        fun norm(text: String): String = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{M}"""), "")
            .replace("&", "and")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
    }
}
