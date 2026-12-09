package com.nimaa.hidara.data.intelligence

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Exact song IDs, not artists or titles. Kept outside the evictable model cache. */
internal class RecommendationFeedback(context: Context) {
    private val prefs = context.getSharedPreferences("harmon_recommendation_feedback", Context.MODE_PRIVATE)
    data class State(val removed: Set<String>, val skipped: Set<String>, val completed: Set<String>, val sessionSkips: Set<String> = emptySet()) {
        val blockedSkips = skipped + sessionSkips
    }
    private val mutable = MutableStateFlow(State(prefs.getStringSet("removed", emptySet()).orEmpty().toSet(),
        prefs.getStringSet("skipped", emptySet()).orEmpty().toSet(), prefs.getStringSet("completed", emptySet()).orEmpty().toSet()))
    val state = mutable.asStateFlow()
    @Synchronized fun beginSession() = update(mutable.value.copy(sessionSkips = emptySet()))
    @Synchronized fun holdForSession(id: String) = update(mutable.value.copy(sessionSkips = mutable.value.sessionSkips + id))
    @Synchronized fun holdForSession(ids: Set<String>) =
        update(mutable.value.copy(sessionSkips = mutable.value.sessionSkips + ids))

    @Synchronized fun resolveRemoval(ids: Set<String>, liked: Set<String>) {
        val old = mutable.value
        update(old.copy(removed = old.removed + ids, skipped = old.skipped - liked))
    }
    @Synchronized fun resolveSkip(id: String, liked: Boolean) {
        val old = mutable.value
        update(old.copy(skipped = if (liked) old.skipped - id else old.skipped + id))
    }
    @Synchronized fun complete(id: String) = update(mutable.value.copy(completed = (mutable.value.completed - id + id).takeLastBounded()))
    private fun Set<String>.takeLastBounded() = toList().takeLast(200).toSet()
    private fun update(value: State) {
        val old = mutable.value
        if (value == old) return
        mutable.value = value
        if (old.skipped == value.skipped && old.removed == value.removed && old.completed == value.completed) return
        prefs.edit().putStringSet("removed", value.removed).putStringSet("skipped", value.skipped)
            .putStringSet("completed", value.completed).apply()
    }
}
