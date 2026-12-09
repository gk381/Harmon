package com.nimaa.hidara.data.lyrics

/*
 * The lyric sources beyond LRCLIB and YouTube Music:
 *
 *  - BetterLyrics: word-timed TTML for a song's name and length.
 *  - LyricsPlus: syllable-timed lyrics, served from several mirrors that come
 *    and go, so every mirror is asked at once.
 *  - KuGou: line timed, a big catalogue with many tracks the others lack.
 *  - Unison: contributed by listeners; thin, but sometimes the only one.
 *  - SimpMusic: matched on the YouTube video id, so never the wrong edit.
 *
 * Every answer is turned into LRC text (with <mm:ss.xx> word stamps when the
 * source has word timing), so the cache and Lrc.parse work the same whichever
 * source it came from.
 */

import java.io.StringReader
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

/** What a song is called, cleaned for a lyrics search. */
data class LyricsQuery(val title: String, val artist: String, val album: String?, val durationMs: Long?, val videoId: String?)

/** A provider's answer: LRC text when it was timed, plain text when not. */
data class Found(val text: String, val synced: Boolean)

/** Shared plumbing: a short deadline, since a lyric that arrives after the chorus is no use. */
class LyricsHttp(base: OkHttpClient, private val agent: String) {
    private val client = base.newBuilder()
        .callTimeout(7, TimeUnit.SECONDS)
        .connectTimeout(4, TimeUnit.SECONDS)
        .build()

    fun get(url: String): String? = runCatching {
        val request = Request.Builder().url(url).header("User-Agent", agent).header("Accept", "application/json").build()
        client.newCall(request).execute().use { if (it.isSuccessful) it.body.string() else null }
    }.getOrNull()
}

private val json = Json { ignoreUnknownKeys = true; isLenient = true }

private fun parseJson(body: String?): JsonElement? = body?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }

private operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
private val JsonElement?.string: String? get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
private val JsonElement?.long: Long? get() = (this as? JsonPrimitive)?.longOrNull ?: (this as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong()

/** A timed word, before it's written out as LRC. */
data class TimedWord(val text: String, val start: Long, val end: Long)

/** A timed line: its words when the source had them, or just its text. */
data class TimedLine(val start: Long, val text: String, val words: List<TimedWord> = emptyList())

object LrcWriter {
    fun stamp(ms: Long): String {
        val t = ms.coerceAtLeast(0)
        return "%02d:%02d.%02d".format(t / 60_000, (t / 1000) % 60, (t % 1000) / 10)
    }

    /** Lines as LRC: "[mm:ss.xx]<mm:ss.xx>word <mm:ss.xx>word", or plain line stamps when untimed. */
    fun write(lines: List<TimedLine>): String = lines.sortedBy { it.start }.joinToString("\n") { line ->
        if (line.words.isEmpty()) "[${stamp(line.start)}]${line.text}"
        else "[${stamp(line.start)}]" + line.words.joinToString(" ") { "<${stamp(it.start)}>${it.text}" }
    }
}

/**
 * Word-timed TTML as timed lines. Each <p> is a line; the timed <span>s in it
 * are syllables, and a word is a run of them with no space in between ("e" +
 * "nough"). Translations, romanisations and backing vocals are left out.
 */
object Ttml {
    private val SKIPPED = setOf("x-translation", "x-roman", "x-bg")

    fun parse(ttml: String): List<TimedLine> {
        val doc = runCatching { builder().parse(InputSource(StringReader(ttml))) }.getOrNull() ?: return emptyList()
        val paragraphs = doc.getElementsByTagName("p")
        val lines = ArrayList<TimedLine>(paragraphs.length)
        for (i in 0 until paragraphs.length) {
            val p = paragraphs.item(i) as? Element ?: continue
            readLine(p)?.let(lines::add)
        }
        return lines.sortedBy { it.start }
    }

    /** A parser that fetches nothing a document points at; each setting is tried on its own, as parsers differ. */
    private fun builder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        for ((feature, on) in listOf(
            XMLConstants.FEATURE_SECURE_PROCESSING to true,
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
        )) runCatching { setFeature(feature, on) }
        runCatching { isExpandEntityReferences = false }
    }.newDocumentBuilder()

    /** An attribute by its name without a prefix ("role" finds ttm:role), however the parser stored it. */
    private fun Element.named(local: String): String? {
        val all = attributes ?: return null
        for (i in 0 until all.length) {
            val attribute = all.item(i) ?: continue
            if (attribute.nodeName.substringAfter(':') == local) return attribute.nodeValue
        }
        return null
    }

    /** Collects syllables into words as the line is read. */
    private class Words {
        val done = ArrayList<TimedWord>()
        private val text = StringBuilder()
        private var start = -1L
        private var end = -1L

        fun close() {
            val word = text.toString().trim()
            if (word.isNotEmpty() && start >= 0) done += TimedWord(word, start, end)
            text.setLength(0)
            start = -1
        }

        fun syllable(piece: String, from: Long, to: Long) {
            if (piece.first().isWhitespace()) close()
            if (start < 0) start = from
            text.append(piece.trim())
            end = to
            if (piece.last().isWhitespace()) close()
        }

        /** Text between spans: a space ends the word, anything else (a comma) sticks to it. */
        fun between(piece: String) {
            if (piece.isBlank()) close() else if (start >= 0) text.append(piece.trim())
        }
    }

    private fun readLine(p: Element): TimedLine? {
        val words = Words()
        walk(p, words)
        words.close()
        val begin = p.named("begin")?.let(::time)
        if (words.done.isEmpty()) {
            // Timed by the line only
            val text = p.textContent?.trim().orEmpty()
            return if (text.isEmpty() || begin == null) null else TimedLine(begin, text)
        }
        val first = words.done.first().start
        return TimedLine(minOf(begin ?: first, first), words.done.joinToString(" ") { it.text }, words.done)
    }

    private fun walk(node: Node, words: Words) {
        var child = node.firstChild
        while (child != null) {
            if (child is Element) {
                if (child.named("role") !in SKIPPED) {
                    val from = child.named("begin")?.let(::time)
                    val to = child.named("end")?.let(::time)
                    if (from != null && to != null && !hasTimedInside(child)) {
                        child.textContent?.takeIf { it.isNotBlank() }?.let { words.syllable(it, from, to) }
                    } else {
                        walk(child, words)
                    }
                }
            } else if (child.nodeType == Node.TEXT_NODE) {
                words.between(child.nodeValue.orEmpty())
            }
            child = child.nextSibling
        }
    }

    private fun hasTimedInside(element: Element): Boolean {
        val inside = element.getElementsByTagName("*")
        return (0 until inside.length).any { (inside.item(it) as? Element)?.named("begin") != null }
    }

    /** Clock values in milliseconds: 27.395, 1:05.20, 1:02:03.4, 500ms or 2.5s. */
    fun time(value: String?): Long? {
        val raw = value?.trim()?.ifEmpty { null } ?: return null
        if (raw.endsWith("ms")) return raw.removeSuffix("ms").toDoubleOrNull()?.toLong()
        var seconds = 0.0
        for (part in raw.removeSuffix("s").split(':')) seconds = seconds * 60 + (part.toDoubleOrNull() ?: return null)
        return (seconds * 1000).toLong()
    }
}

/** Glues timed syllables into words, the source's own spaces marking where words end. */
private fun syllablesToWords(syllables: List<TimedWord>): List<TimedWord> {
    val out = mutableListOf<TimedWord>()
    val current = StringBuilder()
    var start = 0L
    var end = 0L
    fun flush() {
        val text = current.toString().trim()
        if (text.isNotEmpty()) out += TimedWord(text, start, end)
        current.setLength(0)
    }
    for (s in syllables) {
        if (s.text.isBlank()) { flush(); continue }
        if (s.text.first().isWhitespace()) flush()
        if (current.isEmpty()) start = s.start
        current.append(s.text.trim())
        end = s.end
        if (s.text.last().isWhitespace()) flush()
    }
    flush()
    return out
}

/** What a body of text turned out to be: TTML, LRC (word stamped or not), or plain words. */
internal fun classify(text: String): Found? {
    val content = text.replace("﻿", "").trim().let {
        if (it.contains("&lt;tt", ignoreCase = true)) it.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&") else it
    }
    if (content.isBlank()) return null
    if (Regex("""<tt[\s>]""", RegexOption.IGNORE_CASE).containsMatchIn(content)) {
        val lines = Ttml.parse(content)
        return if (lines.isEmpty()) null else Found(LrcWriter.write(lines), true)
    }
    if (Regex("""^\[\d{1,3}:\d{1,2}""", RegexOption.MULTILINE).containsMatchIn(content)) {
        return Found(decodeEntities(content), true)
    }
    if (content.trimStart().startsWith("<")) return null
    return Found(content, false)
}

internal fun decodeEntities(text: String): String = text
    .replace(Regex("&#x([0-9a-fA-F]+);")) { String(Character.toChars(it.groupValues[1].toInt(16))) }
    .replace(Regex("&#(\\d+);")) { String(Character.toChars(it.groupValues[1].toInt())) }
    .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
    .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

/** BetterLyrics: Apple Music TTML for a name and length, no key or login. */
class BetterLyrics(private val http: LyricsHttp) {
    suspend fun find(q: LyricsQuery): Found? = withContext(Dispatchers.IO) {
        val url = "https://lyrics-api.boidu.dev/getLyrics".toHttpUrl().newBuilder()
            .addQueryParameter("s", q.title)
            .addQueryParameter("a", q.artist)
            .apply {
                q.durationMs?.div(1000)?.takeIf { it > 0 }?.let { addQueryParameter("d", it.toString()) }
                q.album?.takeIf { it.isNotBlank() }?.let { addQueryParameter("al", it) }
            }.build()
        val body = http.get(url.toString()) ?: return@withContext null
        val root = parseJson(body)
        val ttml = root["ttml"].string ?: root["lyrics"].string ?: if (root == null) body else null
        ttml?.let { classify(it) }?.takeIf { it.synced }
    }
}

/** LyricsPlus: every mirror at once, the first real answer wins, and the winner is asked first next time. */
class LyricsPlus(private val http: LyricsHttp) {
    private val mirrors = listOf(
        "https://lyricsplus.prjktla.my.id",
        "https://lyricsplus.atomix.one",
        "https://lyricsplus.binimum.org",
        "https://lyricsplus.prjktla.workers.dev",
        "https://lyricsplus-seven.vercel.app",
        "https://lyrics-plus-backend.vercel.app",
    )
    private val lastGood = AtomicReference<String?>(null)

    suspend fun find(q: LyricsQuery): Found? = coroutineScope {
        val hosts = lastGood.get()?.let { good -> listOf(good) + mirrors.filter { it != good } } ?: mirrors
        val pending = hosts.map { host -> host to async(Dispatchers.IO) { fetch(host, q) } }.toMutableList()
        try {
            while (pending.isNotEmpty()) {
                val (host, found) = select { pending.forEach { (host, job) -> job.onAwait { host to it } } }
                pending.removeAll { it.first == host }
                if (found != null) {
                    lastGood.set(host)
                    return@coroutineScope found
                }
            }
            null
        } finally {
            pending.forEach { it.second.cancel() }
        }
    }

    private fun fetch(host: String, q: LyricsQuery): Found? {
        val url = "$host/v2/lyrics/get".toHttpUrl().newBuilder()
            .addQueryParameter("title", q.title)
            .addQueryParameter("artist", q.artist)
            .apply {
                q.durationMs?.div(1000)?.takeIf { it > 0 }?.let { addQueryParameter("duration", it.toString()) }
                q.album?.takeIf { it.isNotBlank() }?.let { addQueryParameter("album", it) }
            }.build()
        val root = parseJson(http.get(url.toString())) ?: return null
        val lines = (root["lyrics"] as? JsonArray).orEmpty().mapNotNull { line ->
            val start = line["time"].long ?: return@mapNotNull null
            val syllables = (line["syllabus"] as? JsonArray).orEmpty().mapNotNull { s ->
                val text = s["text"].string ?: return@mapNotNull null
                val t = s["time"].long ?: return@mapNotNull null
                TimedWord(text, t, t + (s["duration"].long ?: 0))
            }
            val words = syllablesToWords(syllables)
            when {
                words.isNotEmpty() -> TimedLine(minOf(start, words.first().start), words.joinToString(" ") { it.text }, words)
                !line["text"].string.isNullOrBlank() -> TimedLine(start, line["text"].string!!.trim())
                else -> null
            }
        }
        if (lines.none { it.text.isNotBlank() }) return null
        // Line-synced answers come back stamped zero when the source has no timing at all
        if (lines.all { it.start == 0L }) return Found(lines.joinToString("\n") { it.text }, false)
        return Found(LrcWriter.write(lines), true)
    }
}

/** KuGou: find the recording's hash, find lyrics for it, download them (base64 LRC). */
class KuGou(private val http: LyricsHttp) {
    suspend fun find(q: LyricsQuery): Found? = withContext(Dispatchers.IO) {
        val keyword = "${q.title.stripBrackets()} - ${q.artist.stripBrackets()}"
        val seconds = ((q.durationMs ?: 0) / 1000).toInt()
        val candidate = songHashes(keyword, seconds).firstNotNullOfOrNull { candidates(hash = it).firstOrNull() }
            ?: candidates(keyword = keyword, seconds = seconds).firstOrNull()
            ?: return@withContext null
        download(candidate.first, candidate.second)?.let { Found(it, true) }
    }

    private fun songHashes(keyword: String, seconds: Int): List<String> {
        val url = "https://mobileservice.kugou.com/api/v3/search/song".toHttpUrl().newBuilder()
            .addQueryParameter("version", "9108").addQueryParameter("plat", "0")
            .addQueryParameter("pagesize", "8").addQueryParameter("showtype", "0")
            .addQueryParameter("keyword", keyword).build()
        val info = (parseJson(http.get(url.toString()))["data"]["info"] as? JsonArray).orEmpty()
        return info.mapNotNull { item ->
            val hash = item["hash"].string ?: return@mapNotNull null
            val duration = (item["duration"] as? JsonPrimitive)?.intOrNull ?: -1
            if (seconds > 0 && abs(duration - seconds) > 8) null else hash to abs(duration - seconds)
        }.sortedBy { it.second }.map { it.first }
    }

    private fun candidates(hash: String? = null, keyword: String? = null, seconds: Int = 0): List<Pair<String, String>> {
        val builder = "https://lyrics.kugou.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("ver", "1").addQueryParameter("man", "yes").addQueryParameter("client", "pc")
        if (hash != null) builder.addQueryParameter("hash", hash)
        else if (keyword != null) {
            builder.addQueryParameter("keyword", keyword)
            if (seconds > 0) builder.addQueryParameter("duration", (seconds * 1000).toString())
        } else return emptyList()
        return (parseJson(http.get(builder.build().toString()))["candidates"] as? JsonArray).orEmpty().mapNotNull {
            val id = it["id"].string ?: return@mapNotNull null
            val key = it["accesskey"].string ?: return@mapNotNull null
            id to key
        }
    }

    private fun download(id: String, key: String): String? {
        val url = "https://lyrics.kugou.com/download".toHttpUrl().newBuilder()
            .addQueryParameter("fmt", "lrc").addQueryParameter("charset", "utf8").addQueryParameter("client", "pc")
            .addQueryParameter("ver", "1").addQueryParameter("id", id).addQueryParameter("accesskey", key).build()
        val content = parseJson(http.get(url.toString()))["content"].string ?: return null
        val lrc = runCatching { Base64.getDecoder().decode(content).toString(Charsets.UTF_8) }.getOrNull() ?: return null
        return stripCredits(lrc).takeIf { it.isNotBlank() && !isInstrumentalNotice(it) }
    }

    private fun String.stripBrackets() = replace(Regex("""[(（].*?[)）]"""), "").trim().ifBlank { this }

    companion object {
        private val STAMP = Regex("""\[\d{1,3}:\d{2}[.:]\d{2,3}]""")
        /** "作词 : Name", "Composer: Name", "Mixed by: Name": a short label, a colon, a name. */
        private val LABEL = Regex("""^[^:：]{1,16}\s*[:：]\s*\S""")
        /** The title line some files open with: "Artist - Song". */
        private val TITLE = Regex("""^.+\s-\s.+$""")

        /** Credits and the title line at either end of a file aren't sung; they go. Never more than a dozen lines from each end. */
        fun stripCredits(lrc: String): String {
            val rows = lrc.lineSequence().map { it.trim() }.filter { STAMP.containsMatchIn(it) }.toList()
            fun sung(row: String) = row.replace(STAMP, "").trim()
            fun credit(row: String, opening: Boolean) = sung(row).let { it.isEmpty() || LABEL.containsMatchIn(it) || (opening && TITLE.matches(it)) }
            var from = 0
            while (from < rows.size && from < 12 && credit(rows[from], from == 0)) from++
            var to = rows.size
            while (to > from && rows.size - to < 12 && credit(rows[to - 1], false)) to--
            return rows.subList(from, to).joinToString("\n")
        }

        /** For a song without words KuGou sends a one-line "纯音乐，请欣赏" (instrumental, enjoy). */
        fun isInstrumentalNotice(lrc: String): Boolean {
            val said = lrc.lineSequence().map { it.replace(STAMP, "").trim() }.filter { it.isNotEmpty() }.toList()
            return said.isNotEmpty() && said.all { "纯音乐" in it }
        }
    }
}

/** Unison: listener-contributed lyrics, as TTML, LRC or plain text. */
class Unison(private val http: LyricsHttp) {
    suspend fun find(q: LyricsQuery): Found? = withContext(Dispatchers.IO) {
        val url = "https://unison.boidu.dev/lyrics".toHttpUrl().newBuilder()
            .addQueryParameter("song", q.title)
            .addQueryParameter("artist", q.artist)
            .apply {
                q.album?.takeIf { it.isNotBlank() }?.let { addQueryParameter("album", it) }
                q.durationMs?.div(1000)?.takeIf { it > 0 }?.let { addQueryParameter("duration", it.toString()) }
            }.build()
        val root = parseJson(http.get(url.toString())) ?: return@withContext null
        if (root["success"].string != "true") return@withContext null
        val data = root["data"]
        val text = data["lyrics"].string?.takeIf { it.isNotBlank() } ?: return@withContext null
        if (data["syncType"].string.equals("plain", ignoreCase = true)) Found(text, false) else classify(text)
    }
}

/** SimpMusic: keyed on the YouTube video, so it can't hand back another edit's words. */
class SimpMusic(private val http: LyricsHttp) {
    suspend fun find(q: LyricsQuery): Found? = withContext(Dispatchers.IO) {
        val video = q.videoId?.takeIf { it.isNotBlank() } ?: return@withContext null
        val root = parseJson(http.get("https://api-lyrics.simpmusic.org/v1/$video")) ?: return@withContext null
        if (root["success"].string != "true") return@withContext null
        val seconds = ((q.durationMs ?: 0) / 1000).toInt()
        val track = (root["data"] as? JsonArray).orEmpty()
            .filter { seconds <= 0 || abs(((it["duration"] as? JsonPrimitive)?.intOrNull ?: 0) - seconds) <= 10 }
            .minByOrNull { abs(((it["duration"] as? JsonPrimitive)?.intOrNull ?: 0) - seconds) }
            ?: return@withContext null
        track["richSyncLyrics"].string?.takeIf { it.isNotBlank() }?.let { classify(it) }?.takeIf { it.synced }
            ?: track["syncedLyrics"].string?.takeIf { it.isNotBlank() }?.let { Found(decodeEntities(it), true) }
            ?: track["plainLyrics"].string?.takeIf { it.isNotBlank() }?.let { Found(it, false) }
    }
}
