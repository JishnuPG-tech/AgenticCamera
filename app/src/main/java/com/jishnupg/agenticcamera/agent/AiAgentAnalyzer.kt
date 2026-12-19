package com.jishnupg.agenticcamera.agent

import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.jishnupg.agenticcamera.util.AgentPerf

/**
 * Step 1: Lightweight Y-plane CV analyzer computing global & center-weighted
 * clipping, shadow mean, Laplacian sharpness, scene profile, and tick duration.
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
        val tickStartNs = System.nanoTime()

        val yPlane = image.planes[0]
        val buffer = yPlane.buffer
        val rowStride = yPlane.rowStride
        val width = image.width
        val height = image.height

        val cxMin = width / 4
        val cxMax = (width * 3) / 4
        val cyMin = height / 4
        val cyMax = (height * 3) / 4

        var sum = 0L
        var clipped = 0
        var centerClipped = 0
        var centerCount = 0
        var crushed = 0
        var shadowSum = 0L
        var shadowCount = 0
        var laplacianSum = 0.0
        var count = 0

        for (y in 2 until height - 2 step 2) {
            val rowOffset = y * rowStride
            val prevRow = (y - 1) * rowStride
            val nextRow = (y + 1) * rowStride
            val inCenterY = y in cyMin..cyMax
            for (x in 2 until width - 2 step 2) {
                val c = buffer.get(rowOffset + x).toInt() and 0xFF
                sum += c
                if (c > 245) clipped++
                if (c < 15) crushed++
                if (c < 64) {
                    shadowSum += c
                    shadowCount++
                }
                if (inCenterY && x in cxMin..cxMax) {
                    centerCount++
                    if (c > 245) centerClipped++
                }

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
            val meanBrightness = sum.toFloat() / count
            val clippedPct = (clipped * 100f) / count
            val crushedPct = (crushed * 100f) / count
            val centerClippedPct = if (centerCount > 0) (centerClipped * 100f) / centerCount else clippedPct
            val shadowMean = if (shadowCount > 0) shadowSum.toFloat() / shadowCount else 0f
            val sharpness = (laplacianSum / count).toFloat()
            val scene = SceneProfile.classify(meanBrightness, clippedPct, crushedPct, sharpness)
            val tickMs = (System.nanoTime() - tickStartNs) / 1_000_000L

            if (tickMs > 5L) {
                Log.d(AgentPerf.TAG, "[AgentTick] ${tickMs}ms > 5ms target (scene=${scene.label})")
            }

            onMetrics(
                FrameMetrics(
                    meanBrightness = meanBrightness,
                    clippedWhitesPct = clippedPct,
                    crushedBlacksPct = crushedPct,
                    sharpnessScore = sharpness,
                    centerClippedPct = centerClippedPct,
                    shadowMean = shadowMean,
                    scene = scene,
                    tickMs = tickMs
                )
            )
        }
        image.close()
    }
}
