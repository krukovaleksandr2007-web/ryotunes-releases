package org.spotube.spotube.core.audioplayer.analysis

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt

/** Envelope of the bass band; receives decimated PCM, not microphone audio. Audio thread only. */
internal class WaveBassEnvelope {
    private var upper = 0f
    private var lower = 0f
    private var upperAlpha = 0f
    private var lowerAlpha = 0f
    private var power = 0f
    private var count = 0

    fun reset(rate: Float) {
        upper = 0f
        lower = 0f
        upperAlpha = (1 - exp(-2 * PI * 145 / rate)).toFloat()
        lowerAlpha = (1 - exp(-2 * PI * 32 / rate)).toFloat()
        power = 0f
        count = 0
    }

    fun add(sample: Float) {
        upper += upperAlpha * (sample - upper)
        lower += lowerAlpha * (sample - lower)
        val bass = upper - lower
        power += bass * bass
        count++
    }

    fun level(): Float {
        val rms = sqrt(power / count.coerceAtLeast(1))
        power = 0f
        count = 0
        return sqrt((rms * 3f).coerceIn(0f, 1f))
    }
}
