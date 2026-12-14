package org.spotube.spotube.modules.home

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class WaveMotionTest {
    @Test fun loopEndsAtTheSameShape() {
        for (i in 0..60) {
            val x = i / 60f
            assertTrue(abs(waveShape(x, 0f) - waveShape(x, 1f)) < .00001f)
            assertTrue(abs(waveRibbonThickness(x, 0f) - waveRibbonThickness(x, 1f)) < .00001f)
        }
    }

    @Test fun bufferingDoesNotZeroTheEnvelopeOrResetThePhase() {
        val wave = WaveMotion()
        repeat(75) { wave.step(16f, true, .9f) }
        val before = wave.phase
        val peak = wave.energy
        wave.step(16f, false, 1f)
        assertTrue(wave.energy in peak * .90f..<peak)
        assertTrue(wave.phase > before)
        repeat(14) { wave.step(16f, false, 1f) }
        val between = wave.phase
        val afterPause = wave.energy
        wave.step(16f, true, .9f)
        assertTrue(wave.energy > afterPause && wave.energy < peak)
        assertTrue(wave.phase > between && wave.phase - between < .006f)
    }

    @Test fun prolongedPauseSettlesAndFrameHitchesDoNotResetMotion() {
        val wave = WaveMotion()
        repeat(30) { wave.step(16f, true, .85f) }
        val before = wave.phase
        wave.step(2_000f, false, 0f)
        assertTrue(wave.phase > before && wave.phase - before < .008f)
        repeat(110) { wave.step(16f, false, 0f) }
        assertTrue(wave.settled)
    }
}
