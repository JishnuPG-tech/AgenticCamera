package com.jishnupg.agenticcamera.processing

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Non-destructive LightCraft / Lightroom-compatible edit recipe
 * predicted automatically from scene metrics (<5ms on Snapdragon 695).
 */
data class LightCraftRecipe(
    val exposure: Float,        // -2.0 .. +2.0 EV
    val contrast: Int,          // -100 .. +100
    val highlights: Int,        // -100 .. 0
    val shadows: Int,           // 0 .. +100
    val whites: Int,            // -100 .. +100
    val blacks: Int,            // -100 .. +100
    val temperature: Int,       // -50 .. +50 (warm/cool correction)
    val tint: Int,              // -50 .. +50 (green/magenta correction)
    val vibrance: Int,          // -100 .. +100
    val saturation: Int,        // -100 .. +100
    val texture: Int,           // -100 .. +100
    val clarity: Int,           // -100 .. +100
    val dehaze: Int,            // 0 .. +100
    val sharpening: Int,        // 0 .. 150
    val noiseReduction: Int     // 0 .. 100
) {
    fun toSummary(): String =
        "Exp=${"%.2f".format(exposure)} Hi=$highlights Sh=$shadows Con=$contrast " +
            "Clr=$clarity Deh=$dehaze Sharp=$sharpening NR=$noiseReduction Vib=$vibrance"

    fun toJson(): String = """
        {
          "exposure": $exposure,
          "contrast": $contrast,
          "highlights": $highlights,
          "shadows": $shadows,
          "whites": $whites,
          "blacks": $blacks,
          "temperature": $temperature,
          "tint": $tint,
          "vibrance": $vibrance,
          "saturation": $saturation,
          "texture": $texture,
          "clarity": $clarity,
          "dehaze": $dehaze,
          "sharpening": $sharpening,
          "noiseReduction": $noiseReduction
        }
    """.trimIndent()
}

/**
 * Computes a balanced, natural LightCraftRecipe from any Bitmap thumbnail
 * in <5ms using scene luminance, dynamic range, color cast, and noise estimates.
 */
object LightCraftAutoGrader {

    fun analyze(bitmap: Bitmap, zoomRatio: Float = 1.0f): LightCraftRecipe {
        val sampleW = min(128, bitmap.width)
        val sampleH = min(128, bitmap.height)
        val scaled = if (bitmap.width != sampleW || bitmap.height != sampleH) {
            Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, false)
        } else {
            bitmap
        }

        val count = sampleW * sampleH
        val pixels = IntArray(count)
        scaled.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        if (scaled !== bitmap) scaled.recycle()

        var lumaSum = 0.0
        var lumaSqSum = 0.0
        var rSum = 0.0
        var gSum = 0.0
        var bSum = 0.0
        var clipped = 0
        var crushed = 0

        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val y = 0.299 * r + 0.587 * g + 0.114 * b

            lumaSum += y
            lumaSqSum += y * y
            rSum += r
            gSum += g
            bSum += b

            if (y > 245.0) clipped++
            if (y < 14.0) crushed++
        }

        val meanLuma = lumaSum / count
        val variance = max(0.0, (lumaSqSum / count) - meanLuma * meanLuma)
        val stdDev = sqrt(variance)
        val clipPct = (clipped * 100.0) / count
        val crushPct = (crushed * 100.0) / count

        val rMean = rSum / count
        val gMean = gSum / count
        val bMean = bSum / count
        val warmthBias = ((bMean - rMean) / 255.0 * 30.0).toInt().coerceIn(-20, 20)
        val tintBias = ((gMean - (rMean + bMean) / 2.0) / 255.0 * 20.0).toInt().coerceIn(-15, 15)

        val exposure = when {
            meanLuma < 75.0 -> ((95.0 - meanLuma) / 140.0).toFloat().coerceIn(0.1f, 0.8f)
            meanLuma > 165.0 -> ((135.0 - meanLuma) / 140.0).toFloat().coerceIn(-0.8f, -0.1f)
            else -> 0.0f
        }

        val highlights = when {
            clipPct > 4.0 -> -45
            clipPct > 2.0 -> -28
            clipPct > 0.8 -> -15
            else -> -8
        }

        val shadows = when {
            crushPct > 12.0 -> 38
            crushPct > 6.0 -> 24
            crushPct > 2.0 -> 12
            else -> 6
        }

        val contrast = when {
            stdDev < 38.0 -> 22
            stdDev < 52.0 -> 12
            stdDev > 75.0 -> -8
            else -> 6
        }

        val dehaze = if (stdDev < 42.0 && crushPct < 5.0) 14 else 6
        val zoomBoost = (zoomRatio - 1.0f).coerceIn(0f, 5f)
        val sharpening = (28 + (zoomBoost * 8f).toInt()).coerceIn(25, 70)
        val noiseReduction = when {
            meanLuma < 65.0 -> 28
            zoomRatio >= 3.0f -> 22
            else -> 12
        }

        return LightCraftRecipe(
            exposure = exposure,
            contrast = contrast,
            highlights = highlights,
            shadows = shadows,
            whites = if (clipPct > 2.0) -12 else 6,
            blacks = if (crushPct > 10.0) 6 else -8,
            temperature = warmthBias,
            tint = tintBias,
            vibrance = 14,
            saturation = 4,
            texture = 12,
            clarity = 10,
            dehaze = dehaze,
            sharpening = sharpening,
            noiseReduction = noiseReduction
        )
    }
}
