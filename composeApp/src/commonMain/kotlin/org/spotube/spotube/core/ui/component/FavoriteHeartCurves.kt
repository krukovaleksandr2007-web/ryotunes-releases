package org.spotube.spotube.core.ui.component

import kotlin.math.cos

internal const val FavoriteMotionMillis = 400

internal fun heartSegment(t: Float, begin: Float, end: Float) = ((t - begin) / (end - begin)).coerceIn(0f, 1f)
internal fun smooth(t: Float) = t * t * (3f - 2f * t)
internal fun easeOut(t: Float): Float { val x = 1f - t; return 1f - x * x * x }

internal fun favoriteAddScale(t: Float): Float = if (t <= .36f) {
    1f + .33f * easeOut(t / .36f)
} else {
    val settle = heartSegment(t, .36f, 1f)
    val left = 1f - settle
    1f + .33f * left * left * left * cos(settle * 7.5f)
}
internal fun favoriteSplit(t: Float): Float = if (t <= .38f) {
    smooth(heartSegment(t, 0f, .38f))
} else {
    val settle = heartSegment(t, .38f, 1f)
    val left = 1f - settle
    if (settle == 1f) 0f else left * left * (cos(settle * 6.8f).coerceAtLeast(0f))
}
internal fun favoriteFill(t: Float) = 1f - smooth(heartSegment(t, .05f, .7f))
