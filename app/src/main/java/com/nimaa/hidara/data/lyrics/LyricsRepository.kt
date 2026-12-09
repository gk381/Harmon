package com.nimaa.hidara.data.lyrics

import com.nimaa.hidara.BuildConfig
import com.nimaa.hidara.data.LyricsSource
import com.nimaa.hidara.data.db.LyricsDao
import com.nimaa.hidara.data.db.LyricsEntity
import com.nimaa.hidara.data.innertube.YouTubeMusic
import com.nimaa.hidara.data.model.Song
import kotlin.math.abs
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Lyrics from seven places, cached in the database so they work offline:
 * BetterLyrics and LyricsPlus (Apple-style word timing), SimpMusic (matched on
 * the video), LRCLIB and KuGou (line timing), Unison (contributed by
 * listeners) and YouTube Music (plain words).
 *
 * Auto asks every source at the same time but takes their answers in that
 * order, so a quick answer from a lower source never beats a better one still
 * on its way; the first timed answer wins, plain words only when nobody had
 * timing. A miss is remembered for a week so a song without lyrics isn't
 * asked about each time.
 */
class LyricsRepository(
    http: OkHttpClient,
    private val music: YouTubeMusic,
    private val dao: LyricsDao,
) {
    data class Result(val lyrics: Lyrics, val offsetMs: Long)

    private val net = LyricsHttp(http, "Harmon/${BuildConfig.VERSION_NAME} (Android)")
    private val betterLyrics = BetterLyrics(net)
    private val lyricsPlus = LyricsPlus(net)
    private val kuGou = KuGou(net)
    private val unison = Unison(net)
    private val simpMusic = SimpMusic(net)

    suspend fun get(song: Song, preference: LyricsSource, refresh: Boolean = false): Result {
        val cached = dao.get(song.id)
        if (!refresh && cached != null && (cached.source != "none" || System.currentTimeMillis() - cached.fetchedAt < WEEK)) {
            return Result(toLyrics(cached, song), cached.offsetMs)
        }
        val found = fetch(song, preference)
        store(song.id, found, cached?.offsetMs ?: 0)
        return Result(found, cached?.offsetMs ?: 0)
    }

    /** Fetch from one named source, for the source picker; kept only when it found something. */
    suspend fun from(song: Song, source: LyricsSource): Lyrics =
        (if (source == LyricsSource.Auto) fetch(song, source) else ask(source, song)).also { found ->
            if (found !is Lyrics.None) store(song.id, found, dao.get(song.id)?.offsetMs ?: 0)
        }

    private suspend fun store(songId: String, found: Lyrics, offsetMs: Long) = dao.put(
        LyricsEntity(
            songId = songId,
            source = found.source,
            text = when (found) {
                is Lyrics.Synced -> found.raw
                is Lyrics.Plain -> found.text
                is Lyrics.None -> null
            },
            synced = found is Lyrics.Synced,
            fetchedAt = System.currentTimeMillis(),
            offsetMs = offsetMs,
        ),
    )

    suspend fun setOffset(songId: String, offsetMs: Long) = dao.setOffset(songId, offsetMs)

    /** Everyone at once, answers taken in order: a preferred source first, then the rest. */
    private suspend fun fetch(song: Song, preference: LyricsSource): Lyrics = coroutineScope {
        val order = buildList {
            if (preference != LyricsSource.Auto) add(preference)
            addAll(ORDER.filter { it != preference })
        }
        val asked: List<Pair<LyricsSource, Deferred<Lyrics>>> = order.map { source -> source to async { ask(source, song) } }
        var plain: Lyrics.Plain? = null
        try {
            for ((source, answer) in asked) {
                val found = runCatching { answer.await() }.getOrNull()
                // A source picked by name wins with whatever it has, timed or not
                if (source == preference && found != null && found !is Lyrics.None) return@coroutineScope found
                when (found) {
                    is Lyrics.Synced -> return@coroutineScope found
                    is Lyrics.Plain -> if (plain == null) plain = found
                    else -> Unit
                }
            }
            plain ?: Lyrics.None()
        } finally {
            asked.forEach { it.second.cancel() }
        }
    }

    /** One source's answer, as hidara lyrics. */
    private suspend fun ask(source: LyricsSource, song: Song): Lyrics {
        if (song.isLocalFile && source == LyricsSource.SimpMusic) return Lyrics.None()
        val query = query(song) ?: return Lyrics.None()
        val found: Found? = runCatching {
            when (source) {
                LyricsSource.Auto -> null
                LyricsSource.BetterLyrics -> betterLyrics.find(query)
                LyricsSource.LyricsPlus -> lyricsPlus.find(query)
                LyricsSource.SimpMusic -> simpMusic.find(query)
                LyricsSource.Lrclib -> lrclib(song, query)
                LyricsSource.KuGou -> kuGou.find(query)
                LyricsSource.Unison -> unison.find(query)
                LyricsSource.YouTube -> youtube(song)
            }
        }.getOrNull()
        return toLyrics(found ?: return Lyrics.None(), source.key, song)
    }

    private fun toLyrics(found: Found, source: String, song: Song): Lyrics {
        if (!found.synced) return Lyrics.Plain(found.text.trim(), source)
        val (lines, wordLevel) = Lrc.parse(found.text, song.durationMs)
        if (lines.none { it.text.isNotBlank() }) return Lyrics.None()
        // Plain words stamped all at zero aren't timed at all
        if (lines.all { it.start == 0L }) return Lyrics.Plain(lines.joinToString("\n") { it.text }, source)
        return Lyrics.Synced(lines, wordLevel, source, found.text)
    }

    private fun toLyrics(entity: LyricsEntity, song: Song): Lyrics {
        val text = entity.text ?: return Lyrics.None()
        return if (entity.synced) {
            val (lines, wordLevel) = Lrc.parse(text, song.durationMs)
            Lyrics.Synced(lines, wordLevel, entity.source, text)
        } else {
            Lyrics.Plain(text, entity.source)
        }
    }

    private fun query(song: Song): LyricsQuery? {
        val artist = song.artists.firstOrNull()?.name?.removeSuffix(" - Topic")?.trim()?.ifBlank { null } ?: return null
        return LyricsQuery(
            title = Lrc.cleanTitle(song.title).ifBlank { song.title },
            artist = artist,
            album = song.album?.title,
            durationMs = song.durationMs,
            videoId = song.id.takeIf { !song.isLocalFile },
        )
    }

    private suspend fun lrclib(song: Song, q: LyricsQuery): Found? = withContext(Dispatchers.IO) {
        val seconds = q.durationMs?.div(1000)
        val exact = "$LRCLIB/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", q.title)
            .addQueryParameter("artist_name", q.artist)
            .apply {
                q.album?.let { addQueryParameter("album_name", it) }
                seconds?.let { addQueryParameter("duration", it.toString()) }
            }.build()
        json(exact.toString())?.let { record(it as? JsonObject)?.let { found -> return@withContext found } }
        val search = "$LRCLIB/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", q.title)
            .addQueryParameter("artist_name", q.artist)
            .build()
        val results = (json(search.toString()) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        results
            .filter { r ->
                val d = r["duration"]?.jsonPrimitive?.doubleOrNull
                seconds == null || d == null || abs(d - seconds) <= 5
            }
            .sortedByDescending { it["syncedLyrics"]?.jsonPrimitive?.contentOrNull != null }
            .firstNotNullOfOrNull { record(it) }
    }

    private fun record(record: JsonObject?): Found? {
        record ?: return null
        if (record["instrumental"]?.jsonPrimitive?.contentOrNull == "true") return null
        record["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { return Found(it, true) }
        return record["plainLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { Found(it, false) }
    }

    private suspend fun youtube(song: Song): Found? {
        if (song.isLocalFile) return null
        val id = music.next(song.id).lyricsBrowseId ?: return null
        val (text, _) = music.lyrics(id) ?: return null
        return Found(text, false)
    }

    private fun json(url: String): JsonElement? = net.get(url)?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }

    companion object {
        private const val LRCLIB = "https://lrclib.net/api"
        private const val WEEK = 7 * 24 * 3600_000L

        /** Auto's order: word timing first, then line timing, plain words last. */
        val ORDER = listOf(
            LyricsSource.BetterLyrics,
            LyricsSource.LyricsPlus,
            LyricsSource.Unison,
            LyricsSource.Lrclib,
            LyricsSource.KuGou,
            LyricsSource.SimpMusic,
            LyricsSource.YouTube,
        )
    }
}
