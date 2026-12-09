package com.nimaa.hidara.ui.settings

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsZoomTest {
    @Test fun originUsesViewportCoordinates() {
        val root = Rect(10f, 20f, 410f, 820f)
        val tile = Rect(110f, 220f, 310f, 420f)
        assertEquals(Rect(.25f, .25f, .75f, .5f), settingsOrigin(tile, root))
    }
    @Test fun zoomStartsAtTileAndEndsAtFullScreen() {
        val origin = Rect(.25f, .30f, .75f, .50f)
        assertEquals(origin, zoomBounds(origin, 0f))
        assertEquals(Rect(0f, 0f, 1f, 1f), zoomBounds(origin, 1f))
        val mid = zoomBounds(origin, .5f)
        assertTrue(mid.width > origin.width && mid.height > origin.height)
        assertTrue(mid.left < origin.left && mid.top < origin.top)
    }
    @Test fun clippedAndMissingTilesStaySafe() {
        val root = Rect(0f, 0f, 100f, 100f)
        assertEquals(Rect(0f, .25f, .4f, 1f), settingsOrigin(Rect(-5f, 25f, 40f, 120f), root))
        assertEquals(settingsOrigin(null, null), settingsOrigin(Rect(0f, 0f, 0f, 0f), root))
    }
}
