package com.jishnupg.agenticcamera.agent

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

/**
 * Milestone 2: Lightweight 160x120 CV analyzer running every ~150ms.
 * Computes brightness, highlight clipping, shadow crushing, and Laplacian sharpness.
 */
class AiAgentAnalyzer(
    private val intervalMs: Long = 150L,
    private val onMetrics: (FrameMetrics) -> Unit
) : ImageAnalysis.Analyzer {

    private var lastAnalyzedMs = 0L

    override fun analyze(image: ImageProxy) {
        val now = System.currentTimeMillis()
        if (now - lastAnalyzedMs < intervalMs) {
            image.close()
            return
        }
        lastAnalyzedMs = now

        val yPlane = image.planes[0]
        val buffer = yPlane.buffer
        val rowStride = yPlane.rowStride
        val width = image.width
        val height = image.height

        var sum = 0L
        var clipped = 0
        var crushed = 0
        var laplacianSum = 0.0
        var count = 0

        for (y in 2 until height - 2 step 2) {
            val rowOffset = y * rowStride
            val prevRow = (y - 1) * rowStride
            val nextRow = (y + 1) * rowStride
            for (x in 2 until width - 2 step 2) {
                val c = buffer.get(rowOffset + x).toInt() and 0xFF
                sum += c
                if (c > 245) clipped++
                if (c < 15) crushed++

                val up = buffer.get(prevRow + x).toInt() and 0xFF
                val down = buffer.get(nextRow + x).toInt() and 0xFF
                val left = buffer.get(rowOffset + x - 1).toInt() and 0xFF
                val right = buffer.get(rowOffset + x + 1).toInt() and 0xFF
                val lap = (up + down + left + right - 4 * c).toDouble()
                laplacianSum += lap * lap
                count++
            }
        }

        if (count > 0) {
            onMetrics(
                FrameMetrics(
                    meanBrightness = sum.toFloat() / count,
                    clippedWhitesPct = (clipped * 100f) / count,
                    crushedBlacksPct = (crushed * 100f) / count,
                    sharpnessScore = (laplacianSum / count).toFloat()
                )
            )
        }
        image.close()
    }
}
