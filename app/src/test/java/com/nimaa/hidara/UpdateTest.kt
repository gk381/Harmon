package com.nimaa.hidara

import com.nimaa.hidara.data.update.ChangeKind
import com.nimaa.hidara.data.update.Changelog
import com.nimaa.hidara.data.update.Notes
import com.nimaa.hidara.data.update.Updater
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The update feed and What's new: the same rules as the desktop's changelog.ts. */
class UpdateTest {
    private val feed = """
        {"versionCode": 5, "versionName": "0.5.0", "date": "2026-12-10",
         "apk": "Harmon-0.5.0.apk", "size": 5300000,
         "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "minSdk": 26,
         "notes": [{"kind": "new", "title": "A thing", "text": "More."}, {"kind": "odd", "title": "skipped"}]}
    """.trimIndent()

    @Test
    fun aRelativeApkIsFetchedFromTheFeedsOwnServer() {
        val release = Updater.parse(feed, "https://example.com/releases/android.json")
        assertEquals("https://example.com/releases/Harmon-0.5.0.apk", release.apk)
        val github = Updater.parse(feed, "https://github.com/example/Harmon/releases/latest/download/android.json")
        assertEquals("https://github.com/example/Harmon/releases/latest/download/Harmon-0.5.0.apk", github.apk)
    }

    @Test
    fun theFeedIsReadFully() {
        val release = Updater.parse(feed, "https://example.com/android.json")
        assertEquals(5, release.versionCode)
        assertEquals("0.5.0", release.versionName)
        assertEquals(5_300_000L, release.size)
        assertEquals(26, release.minSdk)
        // Unknown kinds of change are left out rather than shown wrong
        assertEquals(1, release.notes.size)
        assertEquals(ChangeKind.New, release.notes[0].kind)
    }

    @Test(expected = java.io.IOException::class)
    fun aFeedWithoutAChecksumIsRefused() {
        Updater.parse("""{"versionCode": 5, "versionName": "0.5.0", "apk": "a.apk", "size": 1}""", "https://example.com/android.json")
    }

    @Test
    fun checksumsAreSha256() {
        val file = File.createTempFile("hidara", ".apk").apply { writeText("hidara") }
        assertEquals("c0e59ef42ffa93ba914c69cf6823127e86c22ae498536c28cda2d1f537d27ef6", Updater.sha256(file))
        file.delete()
    }

    @Test
    fun versionsCompareByNumberNotText() {
        assertTrue(Changelog.isNewer("0.10.0", "0.9.3"))
        assertTrue(Changelog.isNewer("1.0", "0.99.99"))
        assertFalse(Changelog.isNewer("0.4.0", "0.4.0"))
        assertFalse(Changelog.isNewer("0.3.9", "0.4.0"))
    }

    private val all = listOf(
        Notes("0.6.0", "", emptyList()),
        Notes("0.5.0", "", emptyList()),
        Notes("0.4.0", "", emptyList()),
        Notes("0.3.0", "", emptyList()),
    )

    @Test
    fun skippedVersionsAreShownTogether() {
        assertEquals(listOf("0.5.0", "0.4.0"), Changelog.unseen(all, lastSeen = "0.3.0", current = "0.5.0").map { it.version })
    }

    @Test
    fun beforeTheFirstTrackedUpdateOnlyThisVersionCounts() {
        assertEquals(listOf("0.4.0"), Changelog.unseen(all, lastSeen = null, current = "0.4.0").map { it.version })
    }

    @Test
    fun theBundledChangelogReads() {
        val text = File("src/main/assets/changelog.json").readText()
        val notes = Changelog.parse(text)
        assertEquals(BuildConfig.VERSION_NAME, notes.first().version)
        assertTrue(notes.first().items.isNotEmpty())
    }
}
