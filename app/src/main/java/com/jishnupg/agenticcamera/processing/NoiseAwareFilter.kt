package com.jishnupg.agenticcamera.processing

import kotlin.math.abs

/**
 * Step 2: Noise-aware edge-preserving filter + thresholded unsharp mask.
 * Smooths flat noisy regions without turning text or faces plastic.
 */
object NoiseAwareFilter {

    fun denoiseAndSharpen(
        yPlane: IntArray,
        width: Int,
        height: Int,
        iso: Int,
        sharpenStrength: Float = 0.45f
    ): IntArray {
        val sigma = ((iso / 400f) * 10f).coerceIn(4f, 24f)
        val denoised = edgePreservingSmooth(yPlane, width, height, sigma)
        val threshold = (sigma * 0.6f).toInt().coerceIn(3, 16)
        return thresholdedUnsharp(denoised, width, height, sharpenStrength, threshold)
    }

    private fun edgePreservingSmooth(src: IntArray, w: Int, h: Int, rangeThresh: Float): IntArray {
        val out = src.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            val prev = (y - 1) * w
            val next = (y + 1) * w
            for (x in 1 until w - 1) {
                val c = src[row + x]
                var sum = c * 2
                var weight = 2
                val n1 = src[prev + x]; if (abs(n1 - c) <= rangeThresh) { sum += n1; weight++ }
                val n2 = src[next + x]; if (abs(n2 - c) <= rangeThresh) { sum += n2; weight++ }
                val n3 = src[row + x - 1]; if (abs(n3 - c) <= rangeThresh) { sum += n3; weight++ }
                val n4 = src[row + x + 1]; if (abs(n4 - c) <= rangeThresh) { sum += n4; weight++ }
                out[row + x] = sum / weight
            }
        }
        return out
    }

    private fun thresholdedUnsharp(
        src: IntArray,
        w: Int,
        h: Int,
        strength: Float,
        threshold: Int
    ): IntArray {
        val out = src.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            val prev = (y - 1) * w
            val next = (y + 1) * w
            for (x in 1 until w - 1) {
                val c = src[row + x]
                val avg = (src[prev + x] + src[next + x] + src[row + x - 1] + src[row + x + 1]) / 4
                val detail = c - avg
                out[row + x] = if (abs(detail) >= threshold) {
                    (c + (detail * strength).toInt()).coerceIn(0, 255)
                } else {
                    c
                }
            }
        }
        return out
    }
}
