/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.spotube.spotube.modules.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerTrackSwipeTest {
    @Test
    fun leftMovesToNextAndRightMovesToPrevious() {
        assertEquals(TrackSwipeDirection.Next, trackSwipeDirection(-40f, 40f))
        assertEquals(TrackSwipeDirection.Previous, trackSwipeDirection(52f, 40f))
    }

    @Test
    fun tapsAndShortDragsDoNotSkip() {
        listOf(-39f, 0f, 39f).forEach { assertNull(trackSwipeDirection(it, 40f)) }
    }

    @Test
    fun incomingArtworkEntersFromTheOppositeSide() {
        assertEquals(48f, trackSwipeIncomingOffset(TrackSwipeDirection.Next, 48f))
        assertEquals(-48f, trackSwipeIncomingOffset(TrackSwipeDirection.Previous, 48f))
    }
}
