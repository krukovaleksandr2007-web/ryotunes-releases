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

package org.spotube.spotube.core.audioplayer

import co.touchlab.kermit.Logger
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Log-only timeline of the latest user-started play (queue load or jump): where the time between
 * the tap and the first sound goes. Filter logcat by the tag `PlaybackTimings`. It records
 * milliseconds and the stage name only: no track URLs, tokens or titles.
 *
 * Stages written by the app: the queue call ([userStarted]), the stream proxy getting the
 * player's request, the stream being resolved (source match + stream URL), the first upstream
 * response, and the player reaching READY while playing ([firstSound]). A local file skips the
 * proxy stages, which shows plainly that it plays without the network.
 */
object PlaybackTimings {
    private class Start(val label: String, val mark: TimeMark, val target: String)

    @Volatile
    private var pending: Start? = null
    private val log = Logger.withTag("PlaybackTimings")
    private val STALE_AFTER = 60.seconds

    fun userStarted(label: String, target: String, mark: TimeMark = TimeSource.Monotonic.markNow()) {
        pending = Start(label, mark, target)
    }

    /** Records [stage] if a user-started play is waiting for its first sound. */
    fun stage(trackId: String, stage: String) {
        val start = pending ?: return
        if (!start.target.startsWith("http://127.0.0.1:") || start.target.substringAfterLast('/') != trackId) return
        if (start.mark.elapsedNow() > STALE_AFTER) return
        log.i { "[Timing] ${start.label}: +${start.mark.elapsedNow().inWholeMilliseconds} ms $stage" }
    }

    /** Ends the timeline; the first call after [userStarted] logs the total. */
    fun firstSound(target: String) {
        val start = pending ?: return
        if (start.target != target) return
        pending = null
        // A mark that never saw a state change (same track restarted) must not report a later resume.
        if (start.mark.elapsedNow() > STALE_AFTER) return
        log.i { "[Timing] ${start.label}: playback position advancing ${start.mark.elapsedNow().inWholeMilliseconds} ms" }
    }
}
