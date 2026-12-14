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

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.modules.saved_tracks.favoriteKey
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.Duration.Companion.seconds
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

internal enum class TrackSwipeDirection { Next, Previous }

internal fun trackSwipeDirection(distancePx: Float, thresholdPx: Float): TrackSwipeDirection? =
    when {
        distancePx <= -thresholdPx -> TrackSwipeDirection.Next
        distancePx >= thresholdPx -> TrackSwipeDirection.Previous
        else -> null
    }

internal fun trackSwipeIncomingOffset(direction: TrackSwipeDirection, width: Float): Float =
    if (direction == TrackSwipeDirection.Next) width else -width

/** Playback is not gated by motion. Content slides in only once the player confirms a new entry. */
internal class TrackSwipeMotion(
    private val scope: CoroutineScope,
    private val travelPx: Float,
) {
    private val settling = Animatable(0f)
    private var drag by mutableFloatStateOf(0f)
    private var isDragging by mutableStateOf(false)
    private var job: Job? = null
    private var pending: Pair<TrackSwipeDirection, TimeMark>? = null
    private var lastKey: String? = null

    fun start() {
        job?.cancel()
        drag = 0f
        isDragging = true
    }

    fun move(distancePx: Float) {
        // Resist the drag so the controls and surrounding layout don't move with it.
        drag = (distancePx * 0.30f).coerceIn(-travelPx, travelPx)
    }

    fun finish() {
        isDragging = false
        val offset = drag
        job?.cancel()
        job = scope.launch {
            settling.snapTo(offset)
            drag = 0f
            settling.animateTo(0f, tween(150))
        }
    }

    fun expect(direction: TrackSwipeDirection) {
        pending = direction to TimeSource.Monotonic.markNow()
    }

    fun updateTrack(key: String?) {
        val old = lastKey
        lastKey = key
        if (key == old || old == null || key == null) return
        val direction = pending?.takeIf { it.second.elapsedNow() <= 2.seconds }?.first
        pending = null
        if (direction == null || isDragging) return
        job?.cancel()
        job = scope.launch {
            settling.snapTo(trackSwipeIncomingOffset(direction, travelPx))
            drag = 0f
            settling.animateTo(0f, tween(220))
        }
    }

    fun layer(): Modifier = Modifier.graphicsLayer {
        translationX = if (isDragging || drag != 0f) drag else settling.value
        alpha = (1f - 0.28f * kotlin.math.abs(translationX / travelPx)).coerceIn(0.72f, 1f)
    }
}

@Composable
internal fun rememberTrackSwipeMotion(entry: QueueEntry?, travelDp: Int): TrackSwipeMotion {
    val scope = rememberCoroutineScope()
    val travel = with(LocalDensity.current) { travelDp.dp.toPx() }.coerceAtLeast(1f)
    val motion = remember(scope, travel) { TrackSwipeMotion(scope, travel) }
    val key = remember(entry) { entry?.favoriteKey()?.takeIf { it.isNotBlank() } ?: entry?.url }
    LaunchedEffect(motion, key) { motion.updateTrack(key) }
    return motion
}

@Composable
internal fun trackSwipeModifier(
    enabled: Boolean,
    motion: TrackSwipeMotion,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
): Modifier {
    if (!enabled) return Modifier
    val next = rememberUpdatedState(onNext)
    val previous = rememberUpdatedState(onPrevious)
    return Modifier.pointerInput(motion) {
        val threshold = 40.dp.toPx()
        var distance = 0f
        // Compose arbitrates horizontal dragging against taps and vertical scrolling.
        // Commit once on release; a cancelled gesture must never skip a track.
        var ownsDrag = false
        try {
            detectHorizontalDragGestures(
                onDragStart = {
                    distance = 0f
                    ownsDrag = true
                    motion.start()
                },
                onHorizontalDrag = { _, delta ->
                    distance += delta
                    motion.move(distance)
                },
                onDragCancel = {
                    ownsDrag = false
                    motion.finish()
                },
                onDragEnd = {
                    ownsDrag = false
                    motion.finish()
                    when (trackSwipeDirection(distance, threshold)) {
                        TrackSwipeDirection.Next -> next.value()
                        TrackSwipeDirection.Previous -> previous.value()
                        null -> Unit
                    }
                },
            )
        } finally {
            if (ownsDrag) motion.finish()
        }
    }
}
