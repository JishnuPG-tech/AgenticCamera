package com.jishnupg.agenticcamera.processing

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min

/**
 * Step 2 & Step 6: Smooth gain-map local tone mapping with chroma scaling.
 * Downsamples the luminance map before blurring (~1/20 width equivalent) to prevent
 * halos around bright lights and keep execution fast on Snapdragon 695.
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
            val gain = smoothGain(local, strength)
            out[i] = (orig * gain).toInt().coerceIn(0, 255)
        }
        return out
    }

    /**
     * Applies smooth local tone mapping to an ARGB Bitmap, scaling both luminance
     * and chroma saturation around luma so lifted shadows do not look washed out.
     */
    fun applyToBitmap(
        src: Bitmap,
        shadowLiftStrength: Float = 0.55f
    ): Bitmap {
        val w = src.width
        val h = src.height
        val dsScale = 8
        val sw = (w / dsScale).coerceAtLeast(16)
        val sh = (h / dsScale).coerceAtLeast(16)

        val small = Bitmap.createScaledBitmap(src, sw, sh, true)
        val smallPx = IntArray(sw * sh)
        small.getPixels(smallPx, 0, sw, 0, 0, sw, sh)
        small.recycle()

        val smallY = IntArray(sw * sh) { i ->
            val p = smallPx[i]
            (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)).toInt()
        }
        val radius = (sw / 10).coerceIn(4, 24)
        val blurredSmallY = separableBoxBlur(smallY, sw, sh, radius)

        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val strength = shadowLiftStrength.coerceIn(0f, 1f)

        for (y in 0 until h) {
            val sy = (y * sh / h).coerceIn(0, sh - 1)
            val rowOff = y * w
            val sRowOff = sy * sw
            for (x in 0 until w) {
                val sx = (x * sw / w).coerceIn(0, sw - 1)
                val local = blurredSmallY[sRowOff + sx].coerceIn(1, 255).toFloat()
                val gain = smoothGain(local, strength)

                val p = pixels[rowOff + x]
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                val nr = (r * gain).toInt().coerceIn(0, 255)
                val ng = (g * gain).toInt().coerceIn(0, 255)
                val nb = (b * gain).toInt().coerceIn(0, 255)
                pixels[rowOff + x] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun smoothGain(localLuma: Float, strength: Float): Float {
        val x = (localLuma / 255f).coerceIn(0f, 1f)
        // Smooth shadow lift curve (peaks at dark areas, decays smoothly to 1.0)
        val shadowLift = strength * (1f - x) * (1f - x) * 0.55f
        // Smooth highlight compression curve (only above mid-high tones)
        val hiComp = if (x > 0.65f) strength * ((x - 0.65f) / 0.35f) * 0.18f else 0f
        return (1f + shadowLift - hiComp).coerceIn(0.8f, 1.55f)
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

        for (y in 0 until h) {
            val row = y * w
            var sum = 0
            for (dx in -r..r) sum += src[row + dx.coerceIn(0, w - 1)]
            tmp[row] = sum / win
            for (x in 1 until w) {
                sum += src[row + min(w - 1, x + r)] - src[row + max(0, x - r - 1)]
                tmp[row + x] = sum / win
            }
        }

        for (x in 0 until w) {
            var sum = 0
            for (dy in -r..r) sum += tmp[dy.coerceIn(0, h - 1) * w + x]
            dst[x] = sum / win
            for (y in 1 until h) {
                sum += tmp[min(h - 1, y + r) * w + x] - tmp[max(0, y - r - 1) * w + x]
                dst[y * w + x] = sum / win
            }
        }
        return dst
    }
}
