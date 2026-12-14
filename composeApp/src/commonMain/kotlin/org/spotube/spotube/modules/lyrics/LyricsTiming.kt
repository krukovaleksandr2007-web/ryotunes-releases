package org.spotube.spotube.modules.lyrics

import kotlinx.serialization.Serializable
import kotlin.math.roundToLong

@Serializable
data class LyricsTiming(val speedPercent: Int = 100, val offsetMs: Int = 0) {
    private val rate: Double get() = speedPercent.coerceIn(50, 150) / 100.0

    fun textPosition(audioMs: Long): Long =
        (audioMs * rate).roundToLong() + offsetMs.coerceIn(-5000, 5000)

    fun audioPosition(textMs: Long): Long =
        ((textMs - offsetMs.coerceIn(-5000, 5000)) / rate).roundToLong().coerceAtLeast(0L)

    fun adjusted(speedDelta: Int, offsetDelta: Int) = LyricsTiming(
        (speedPercent + speedDelta).coerceIn(50, 150),
        (offsetMs + offsetDelta).coerceIn(-5000, 5000),
    )
}
