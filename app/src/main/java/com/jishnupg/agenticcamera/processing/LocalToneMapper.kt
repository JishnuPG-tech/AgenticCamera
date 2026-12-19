package com.jishnupg.agenticcamera.processing

import kotlin.math.max
import kotlin.math.min

/**
 * Step 2: Gain-map local tone mapping.
 * Builds a blurred luminance map via separable box blur, lifts shadows and
 * compresses highlights per pixel without losing local contrast or clipping.
 */
object LocalToneMapper {

    fun applyGainMap(
        yPlane: IntArray,
        width: Int,
        height: Int,
        shadowLiftStrength: Float = 0.55f,
        radius: Int = 12
    ): IntArray {
        val blur = separableBoxBlur(yPlane, width, height, radius)
        val out = IntArray(width * height)
        val strength = shadowLiftStrength.coerceIn(0f, 1f)

        for (i in yPlane.indices) {
            val orig = yPlane[i].coerceIn(0, 255).toFloat()
            val local = blur[i].coerceIn(1, 255).toFloat()
            val gain = when {
                local < 96f -> 1f + strength * ((96f - local) / 96f) * 0.65f
                local > 190f -> 1f - strength * ((local - 190f) / 65f) * 0.25f
                else -> 1f
            }
            out[i] = (orig * gain).toInt().coerceIn(0, 255)
        }
        return out
    }

    fun clippedPercent(yPlane: IntArray, threshold: Int = 245): Float {
        if (yPlane.isEmpty()) return 0f
        var clipped = 0
        for (v in yPlane) if (v > threshold) clipped++
        return (clipped * 100f) / yPlane.size
    }

    private fun separableBoxBlur(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        val tmp = IntArray(w * h)
        val dst = IntArray(w * h)
        val win = r * 2 + 1

        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            var sum = 0
            for (dx in -r..r) sum += src[row + dx.coerceIn(0, w - 1)]
            tmp[row] = sum / win
            for (x in 1 until w) {
                val addIdx = row + min(w - 1, x + r)
                val remIdx = row + max(0, x - r - 1)
                sum += src[addIdx] - src[remIdx]
                tmp[row + x] = sum / win
            }
        }

        // Vertical pass
        for (x in 0 until w) {
            var sum = 0
            for (dy in -r..r) sum += tmp[dy.coerceIn(0, h - 1) * w + x]
            dst[x] = sum / win
            for (y in 1 until h) {
                val addIdx = min(h - 1, y + r) * w + x
                val remIdx = max(0, y - r - 1) * w + x
                sum += tmp[addIdx] - tmp[remIdx]
                dst[y * w + x] = sum / win
            }
        }
        return dst
    }
}
