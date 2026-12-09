package com.nimaa.hidara.player

import com.nimaa.hidara.data.model.AlbumRef
import com.nimaa.hidara.data.model.ArtistRef
import com.nimaa.hidara.data.model.Song
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** The queue as it was when hidara last stopped, so it comes back on the next launch. */
data class SavedQueue(val songs: List<Pair<Song, Boolean>>, val index: Int, val positionMs: Long, val source: String?)

object QueueStore {
    fun encode(queue: SavedQueue): String = buildJsonObject {
        put("index", queue.index)
        put("position", queue.positionMs)
        queue.source?.let { put("source", it) }
        putJsonArray("songs") {
            for ((song, autoplay) in queue.songs) addJsonObject {
                put("id", song.id)
                put("title", song.title)
                putJsonArray("artists") {
                    song.artists.forEach { a -> addJsonObject { put("name", a.name); a.id?.let { put("id", it) } } }
                }
                song.album?.let { put("album", it.title); put("albumId", it.id) }
                song.durationMs?.let { put("duration", it) }
                song.thumbnail?.let { put("thumb", it) }
                song.localUri?.let { put("local", it) }
                put("video", song.isVideo)
                song.audioTrack?.let { put("audioTrack", it) }
                put("autoplay", autoplay)
            }
        }
    }.toString()

    fun decode(text: String): SavedQueue? = runCatching {
        val root = Json.parseToJsonElement(text).jsonObject
        val songs = root["songs"]!!.jsonArray.map { element ->
            val o = element.jsonObject
            fun s(key: String) = o[key]?.jsonPrimitive?.contentOrNull
            val albumId = s("albumId")
            Song(
                id = s("id")!!,
                title = s("title").orEmpty(),
                artists = o["artists"]?.jsonArray?.map { a ->
                    val ao = a as JsonObject
                    ArtistRef(ao["name"]?.jsonPrimitive?.contentOrNull.orEmpty(), ao["id"]?.jsonPrimitive?.contentOrNull)
                }.orEmpty(),
                album = if (albumId != null) AlbumRef(s("album").orEmpty(), albumId) else null,
                durationMs = o["duration"]?.jsonPrimitive?.longOrNull,
                thumbnail = s("thumb"),
                localUri = s("local"),
                isVideo = o["video"]?.jsonPrimitive?.booleanOrNull == true,
                audioTrack = o["audioTrack"]?.jsonPrimitive?.booleanOrNull,
            ) to (o["autoplay"]?.jsonPrimitive?.booleanOrNull == true)
        }
        SavedQueue(
            songs = songs,
            index = root["index"]!!.jsonPrimitive.contentOrNull!!.toInt(),
            positionMs = root["position"]?.jsonPrimitive?.longOrNull ?: 0,
            source = root["source"]?.jsonPrimitive?.contentOrNull,
        )
    }.getOrNull()
}
