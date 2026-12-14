package org.spotube.spotube.core.audioplayer

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLongArray
import org.spotube.spotube.core.audioplayer.analysis.WaveBassEnvelope

/** Keeps a short history keyed by media time so buffering ahead doesn't drive the UI early. */
internal class WaveBassMeter {
    @Volatile
    var enabled = false
    private val slots = AtomicLongArray(128)
    private val filter = WaveBassEnvelope()
    private var lastRate = 0
    private var lastBucket = -1L
    private var nextFrame = 0L

    fun reset() {
        for (i in 0 until slots.length()) slots.set(i, 0)
        lastRate = 0
        lastBucket = -1L
        nextFrame = 0L
    }

    fun capture(pcm: ByteBuffer, floating: Boolean, rate: Int, channels: Int, firstFrame: Long, startUs: Long) {
        if (!enabled || rate <= 0 || channels <= 0) return
        val sampleBytes = if (floating) 4 else 2
        val frameBytes = sampleBytes * channels
        val frames = pcm.remaining() / frameBytes
        val stride = (rate / 4000).coerceAtLeast(1)
        if (rate != lastRate || nextFrame < firstFrame) {
            filter.reset(rate.toFloat() / stride)
            lastRate = rate
            nextFrame = firstFrame
            lastBucket = -1L
        }
        val origin = pcm.position()
        while (nextFrame < firstFrame + frames) {
            val index = origin + (nextFrame - firstFrame).toInt() * frameBytes
            // Use one channel to avoid losing out-of-phase bass when downmixing.
            val sample = if (floating) pcm.getFloat(index) else pcm.getShort(index) / 32768f
            val bucket = (startUs + nextFrame * 1_000_000L / rate) / WINDOW_US
            if (lastBucket >= 0 && lastBucket != bucket) {
                val value = (filter.level() * 1023).toLong().coerceIn(0L, 1023L)
                slots.set(slot(lastBucket), ((lastBucket + 1) shl 10) or value)
            }
            lastBucket = bucket
            filter.add(sample)
            nextFrame += stride
        }
    }

    fun levelAt(positionMs: Long): Float {
        if (!enabled || positionMs < 0) return 0f
        val bucket = positionMs * 1000 / WINDOW_US
        for (lag in 0L..2L) {
            val target = bucket - lag
            if (target < 0) break
            val packed = slots.get(slot(target))
            if ((packed ushr 10) == target + 1) return (packed and 1023).toFloat() / 1023f
        }
        return 0f
    }

    private fun slot(bucket: Long) = (bucket % slots.length()).toInt()

    private companion object {
        const val WINDOW_US = 32_000L
    }
}
