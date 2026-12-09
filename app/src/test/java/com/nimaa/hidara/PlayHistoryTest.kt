package com.nimaa.hidara

import com.nimaa.hidara.data.account.PlayHistory
import com.nimaa.hidara.data.account.PlayHistory.OwnPlay
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test

/** The same cases as the desktop's history tests, so both apps count alike. */
class PlayHistoryTest {
    @Test
    fun newSongsOnTopAreCounted() {
        assertEquals(2, PlayHistory.newPlayCount(listOf("a", "b", "c"), listOf("x", "y", "a", "b", "c")))
    }

    @Test
    fun aReplayMovesToTheTopAndCountsOnce() {
        // b was played again today: it leaves its old place and appears on top
        assertEquals(1, PlayHistory.newPlayCount(listOf("a", "b", "c"), listOf("b", "a", "c")))
    }

    @Test
    fun nothingNewCountsNothing() {
        assertEquals(0, PlayHistory.newPlayCount(listOf("a", "b"), listOf("a", "b")))
    }

    @Test
    fun ownReportsAreTakenOutOldestFirst() {
        val (elsewhere, waiting) = PlayHistory.withoutOwn(
            fresh = listOf("x", "a", "a"),
            own = listOf(OwnPlay("a", 1000), OwnPlay("z", 2000)),
            now = 3000,
        )
        assertEquals(listOf("x", "a"), elsewhere)
        assertEquals(listOf(OwnPlay("z", 2000)), waiting)
    }

    @Test
    fun weekdayLabelsLandOnTheRightDay() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 29, 18, 0) }.timeInMillis // a Sunday
        val friday = Calendar.getInstance().apply { timeInMillis = PlayHistory.playedAt("Friday", now) }
        assertEquals(27, friday.get(Calendar.DAY_OF_MONTH))
        assertEquals(12, friday.get(Calendar.HOUR_OF_DAY))
        assertEquals(now, PlayHistory.playedAt("Today", now))
    }
}
