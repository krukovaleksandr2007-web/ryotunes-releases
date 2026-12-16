package org.spotube.spotube.core.ui.component

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FavoriteHeartMotionTest {
    @Test
    fun addPopsTo133PercentThenSettlesWithSmallRebound() {
        assertEquals(400, FavoriteMotionMillis)
        assertEquals(1f, favoriteAddScale(0f))
        assertEquals(1.33f, favoriteAddScale(.36f), .0001f)
        assertTrue(favoriteAddScale(.64f) in .90f..1f)
        assertEquals(1f, favoriteAddScale(1f))
        assertTrue((0..400).all { favoriteAddScale(it / 400f) <= 1.331f })
    }

    @Test
    fun unlikeSeparatesThenRejoinsWhileFillOnlyDissipates() {
        assertEquals(0f, favoriteSplit(0f))
        assertEquals(1f, favoriteSplit(.38f))
        assertEquals(0f, favoriteSplit(1f))
        assertEquals(1f, favoriteFill(0f))
        assertEquals(0f, favoriteFill(1f))
        for (frame in 0 until 400) {
            assertTrue(favoriteFill((frame + 1) / 400f) <= favoriteFill(frame / 400f))
        }
    }

    @Test
    fun segmentClampsForEarlyAndLateFrames() {
        assertEquals(0f, heartSegment(0f, .1f, .8f))
        assertEquals(1f, heartSegment(1f, .1f, .8f))
    }
}
