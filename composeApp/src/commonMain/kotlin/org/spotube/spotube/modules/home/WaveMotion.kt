package org.spotube.spotube.modules.home

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private const val TURN = (2 * PI).toFloat()

internal class WaveMotion {
    var phase = 0f
        private set
    var energy = 0f
        private set
    private var speed = 0f

    val settled: Boolean get() = energy < .001f && speed < .001f

    fun step(elapsedMs: Float, playing: Boolean, bass: Float) {
        val dt = elapsedMs.coerceIn(0f, 50f)
        val level = if (playing) bass.coerceIn(0f, 1f) else 0f
        speed = approach(speed, if (playing) 1f else 0f, dt, if (playing) 160f else 245f)
        energy = approach(energy, level, dt, if (level > energy) 64f else 240f)
        phase = (phase + dt * speed / 8200f) % 1f
    }

    private fun approach(from: Float, to: Float, dt: Float, time: Float): Float =
        to + (from - to) * exp(-dt / time)
}

/** All oscillators complete a whole number of turns so the repeating phase never jumps. */
internal fun waveShape(at: Float, phase: Float): Float {
    val turn = phase * TURN
    return sin(at * 7.3f - turn + .8f) + .24f * sin(at * 13f + turn * 2f + .4f)
}

internal fun waveRibbonThickness(at: Float, phase: Float): Float =
    .065f + .035f * sin(at * 6f + phase * TURN)
