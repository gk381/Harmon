package com.nimaa.hidara.data.update

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

enum class ChangeKind { New, Better, Fixed }

/** One change, written for listeners: what they'll notice, not how it was done. */
data class Change(val kind: ChangeKind, val title: String, val text: String)

data class Notes(val version: String, val date: String, val items: List<Change>)

/**
 * Every version's notes, newest first, from assets/changelog.json (the same shape as
 * the desktop's src/shared/changelog.json). Shown after an update, and copied into the
 * update feed by android/tools/release.cjs.
 */
object Changelog {
    fun load(context: Context): List<Notes> =
        runCatching { context.assets.open("changelog.json").bufferedReader().use { parse(it.readText()) } }.getOrDefault(emptyList())

    fun parse(text: String): List<Notes> = (Json.parseToJsonElement(text) as? JsonArray).orEmpty().mapNotNull { node ->
        val o = node as? JsonObject ?: return@mapNotNull null
        Notes(
            version = o.string("version") ?: return@mapNotNull null,
            date = o.string("date").orEmpty(),
            items = changes(o["items"]),
        )
    }

    fun changes(node: JsonElement?): List<Change> = (node as? JsonArray).orEmpty().mapNotNull { item ->
        val o = item as? JsonObject ?: return@mapNotNull null
        val kind = when (o.string("kind")) {
            "new" -> ChangeKind.New
            "better" -> ChangeKind.Better
            "fixed" -> ChangeKind.Fixed
            else -> return@mapNotNull null
        }
        Change(kind, o.string("title") ?: return@mapNotNull null, o.string("text").orEmpty())
    }

    /** True when version [a] comes after [b] ("0.10.0" after "0.9.3"). */
    fun isNewer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val diff = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (diff != 0) return diff > 0
        }
        return false
    }

    /**
     * The notes someone hasn't seen: every version after the last one they saw, up to
     * this one. Before the first tracked update only this version's notes count.
     */
    fun unseen(all: List<Notes>, lastSeen: String?, current: String): List<Notes> = all.filter {
        !isNewer(it.version, current) && (if (lastSeen != null) isNewer(it.version, lastSeen) else it.version == current)
    }

    private fun JsonObject.string(key: String): String? = (this[key])?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
}
