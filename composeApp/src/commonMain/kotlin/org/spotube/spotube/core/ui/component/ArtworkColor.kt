package org.spotube.spotube.core.ui.component

import androidx.compose.ui.graphics.Color

// Prefer the most common chromatic family. Neutral art (B&W, grey) stays neutral.
internal fun representativeArtworkColor(pixels: IntArray): Int? {
    val count = IntArray(512)
    val red = IntArray(512)
    val green = IntArray(512)
    val blue = IntArray(512)
    var valid = 0
    var grey = 0
    for (p in pixels) {
        if (p ushr 24 < 224) continue
        val r = p ushr 16 and 255
        val g = p ushr 8 and 255
        val b = p and 255
        valid++
        grey += (r + g + b) / 3
        val max = maxOf(r, g, b)
        if (max < 29 || max - minOf(r, g, b) < 22) continue
        val key = (r shr 5) * 64 + (g shr 5) * 8 + (b shr 5)
        count[key]++
        red[key] += r
        green[key] += g
        blue[key] += b
    }
    if (valid == 0) return null
    val best = count.indices.maxBy { count[it] }
    val n = count[best]
    if (n < maxOf(2, valid / 19)) {
        val tone = grey / valid
        return 0xFF000000.toInt() or (tone shl 16) or (tone shl 8) or tone
    }
    return 0xFF000000.toInt() or ((red[best] / n) shl 16) or
        ((green[best] / n) shl 8) or (blue[best] / n)
}

internal fun softArtworkTint(seed: Color, base: Color, amount: Float): Color {
    val grey = .2126f * seed.red + .7152f * seed.green + .0722f * seed.blue
    fun channel(value: Float, neutral: Float): Float =
        neutral * (1f - amount) + (grey * .35f + value * .65f) * amount
    return Color(channel(seed.red, base.red), channel(seed.green, base.green), channel(seed.blue, base.blue))
}
