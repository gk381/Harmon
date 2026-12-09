package com.nimaa.hidara.data.account

import java.util.Calendar

/*
 * Counting plays from YouTube Music's own history (the phone app, the website,
 * hidara on a computer) without counting anything twice. The same rules as the
 * desktop app (src/main/ytmusic/history.ts), so both devices agree.
 *
 * The history page is a list, newest first, grouped by day ("Today",
 * "Yesterday", "Monday", "November 2026"). A song played again moves to the
 * top of today's group; a song from an earlier day keeps its old entry too. So
 * between two looks at the list, the new plays are the entries at the top that
 * come before the part of the list that is the old list again (the old list
 * with the replayed songs taken out).
 */
object PlayHistory {
    const val DAY = 86_400_000L

    /**
     * How many entries at the top of [now] are new since [before]: the smallest
     * k where now[k..] is the old list in order with some entries missing.
     */
    fun newPlayCount(before: List<String>, now: List<String>): Int {
        for (k in 0..now.size) {
            if (isSubsequence(now.subList(k, now.size), before)) return k
        }
        return now.size
    }

    private fun isSubsequence(part: List<String>, whole: List<String>): Boolean {
        var i = 0
        for (id in whole) if (i < part.size && part[i] == id) i++
        return i == part.size
    }

    private val WEEKDAYS = listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")

    /** When a play under a history group label happened, as well as the label says: noon that day, never in the future. */
    fun playedAt(label: String, now: Long): Long {
        val at = Calendar.getInstance().apply { timeInMillis = now }
        fun noon(daysAgo: Int): Long {
            val day = Calendar.getInstance().apply {
                timeInMillis = now
                add(Calendar.DAY_OF_YEAR, -daysAgo)
                set(Calendar.HOUR_OF_DAY, 12)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return minOf(day.timeInMillis, now)
        }
        val today = at.get(Calendar.DAY_OF_WEEK) - 1 // 0 = Sunday, as in JavaScript
        val l = label.trim().lowercase()
        if (l == "today" || l.isEmpty()) return now
        if (l == "yesterday") return noon(1)
        val weekday = WEEKDAYS.indexOf(l)
        if (weekday >= 0) return noon(((today - weekday + 7) % 7).takeIf { it != 0 } ?: 7)
        if (l == "this week") return noon(minOf(3, today))
        if (l == "last week") return noon(today + 4)
        return now - DAY
    }

    /** A play hidara itself sent to YouTube Music, waiting to be recognised in its history. */
    data class OwnPlay(val id: String, val at: Long)

    /**
     * Takes out the new entries hidara put there itself, oldest report first,
     * and returns what's left: plays from somewhere else. Reports older than
     * two days are forgotten.
     */
    fun withoutOwn(fresh: List<String>, own: List<OwnPlay>, now: Long): Pair<List<String>, List<OwnPlay>> {
        val waiting = own.filter { now - it.at < 2 * DAY }.toMutableList()
        val elsewhere = mutableListOf<String>()
        for (id in fresh) {
            val i = waiting.indexOfFirst { it.id == id }
            if (i >= 0) waiting.removeAt(i) else elsewhere += id
        }
        return elsewhere to waiting
    }
}
