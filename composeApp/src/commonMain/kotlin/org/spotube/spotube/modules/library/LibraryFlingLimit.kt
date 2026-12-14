package org.spotube.spotube.modules.library

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import org.spotube.spotube.PlatformType
import org.spotube.spotube.getPlatform

internal fun limitLibraryFling(velocity: Float, maxSpeed: Float): Float =
    if (velocity.isNaN()) 0f else velocity.coerceIn(-maxSpeed, maxSpeed)

/** Limit only the release velocity. Finger dragging and the normal deceleration are unchanged. */
@Composable
internal fun rememberLibraryFlingBehavior(): FlingBehavior {
    val upstream = ScrollableDefaults.flingBehavior()
    if (getPlatform().type != PlatformType.Android) return upstream
    val maxSpeed = with(LocalDensity.current) { 2_500.dp.toPx() }
    return remember(upstream, maxSpeed) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float =
                with(upstream) { performFling(limitLibraryFling(initialVelocity, maxSpeed)) }
        }
    }
}
