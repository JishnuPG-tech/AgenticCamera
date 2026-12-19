package com.jishnupg.agenticcamera.processing

import android.graphics.Bitmap
import android.graphics.Matrix
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Stage 3: Tile-based multi-frame YUV alignment with motion/ghosting rejection
 * and local tone mapping (shadow lift + highlight roll-off LUT).
 */
object MultiFrameMerger {

    data class MergeResult(
        val bitmap: Bitmap,
        val framesMerged: Int,
        val tilesRejected: Int,
        val totalTiles: Int,
        val mergeMs: Long
    )

    private const val TILE_SIZE = 16
    private const val SEARCH_RADIUS = 4
    private const val EARLY_EXIT_SAD = 4f
    private const val GHOST_SAD_THRESHOLD = 10f

    // Identity-leaning contrast LUT: avoids adding whiteness while keeping blacks deep.
    private val toneLut = IntArray(256) { i ->
        val x = i / 255.0
        val contrasted = x * x * (3.0 - 2.0 * x)
        val blended = 0.85 * x + 0.15 * contrasted
        (blended * 255.0).toInt().coerceIn(0, 255)
    }

    fun mergeAndToneMap(frames: List<YuvFrame>): MergeResult {
        require(frames.isNotEmpty()) { "At least one frame is required for merging" }
        val startNs = System.nanoTime()

        // Pick the sharpest frame as reference to prevent soft/blurry merges.
        val ref = frames.maxByOrNull { estimateSharpness(it) } ?: frames.first()
        val ordered = listOf(ref) + frames.filter { it !== ref }
        val width = ref.width
        val height = ref.height
        val yMerged = ByteArray(width * height)

        var totalTiles = 0
        var tilesRejected = 0

        val numTilesY = (height + TILE_SIZE - 1) / TILE_SIZE
        val numTilesX = (width + TILE_SIZE - 1) / TILE_SIZE

        for (ty in 0 until numTilesY) {
            val y0 = ty * TILE_SIZE
            val y1 = min(y0 + TILE_SIZE, height)
            for (tx in 0 until numTilesX) {
                val x0 = tx * TILE_SIZE
                val x1 = min(x0 + TILE_SIZE, width)
                totalTiles++

                // Find best translation offset per frame for this tile.
                val offsets = IntArray(frames.size * 2)
                val accepted = BooleanArray(frames.size)
                accepted[0] = true

                for (f in 1 until ordered.size) {
                    val alt = ordered[f]
                    var bestSad = tileSad(ref, alt, x0, y0, x1, y1, 0, 0)
                    var bestDx = 0
                    var bestDy = 0

                    // Early exit when the frame is already tightly aligned at (0, 0).
                    if (bestSad > EARLY_EXIT_SAD) {
                        // Coarse step-2 search across [-SEARCH_RADIUS..SEARCH_RADIUS].
                        for (dy in -SEARCH_RADIUS..SEARCH_RADIUS step 2) {
                            for (dx in -SEARCH_RADIUS..SEARCH_RADIUS step 2) {
                                if (dx == 0 && dy == 0) continue
                                val sad = tileSad(ref, alt, x0, y0, x1, y1, dx, dy)
                                if (sad < bestSad) {
                                    bestSad = sad
                                    bestDx = dx
                                    bestDy = dy
                                }
                            }
                        }

                        // Fine 1px refinement around best coarse offset.
                        val cx = bestDx
                        val cy = bestDy
                        for (dy in -1..1) {
                            for (dx in -1..1) {
                                if (dx == 0 && dy == 0) continue
                                val nx = (cx + dx).coerceIn(-SEARCH_RADIUS, SEARCH_RADIUS)
                                val ny = (cy + dy).coerceIn(-SEARCH_RADIUS, SEARCH_RADIUS)
                                val sad = tileSad(ref, alt, x0, y0, x1, y1, nx, ny)
                                if (sad < bestSad) {
                                    bestSad = sad
                                    bestDx = nx
                                    bestDy = ny
                                }
                            }
                        }
                    }

                    if (bestSad <= GHOST_SAD_THRESHOLD) {
                        accepted[f] = true
                        offsets[f * 2] = bestDx
                        offsets[f * 2 + 1] = bestDy
                    } else {
                        tilesRejected++
                    }
                }

                // Merge accepted frames with reference weighting (wRef=2) so edges stay crisp.
                for (y in y0 until y1) {
                    val outRow = y * width
                    for (x in x0 until x1) {
                        var sum = refY(ref, x, y) * 2
                        var wSum = 2
                        for (f in 1 until ordered.size) {
                            if (!accepted[f]) continue
                            val alt = ordered[f]
                            val sx = (x + offsets[f * 2]).coerceIn(0, width - 1)
                            val sy = (y + offsets[f * 2 + 1]).coerceIn(0, height - 1)
                            sum += refY(alt, sx, sy)
                            wSum++
                        }
                        val mergedY = (sum / wSum).coerceIn(0, 255)
                        yMerged[outRow + x] = toneLut[mergedY].toByte()
                    }
                }
            }
        }

        // Light unsharp-mask pass on Y to recover crisp text/edge detail after averaging.
        val yOut = sharpenY(yMerged, width, height)

        val argb = yuvToArgb(ref, yOut)
        val rawBitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
        val finalBitmap = if (ref.rotationDegrees != 0) {
            val matrix = Matrix().apply { postRotate(ref.rotationDegrees.toFloat()) }
            Bitmap.createBitmap(rawBitmap, 0, 0, width, height, matrix, true).also {
                if (it != rawBitmap) rawBitmap.recycle()
            }
        } else {
            rawBitmap
        }

        val mergeMs = (System.nanoTime() - startNs) / 1_000_000L
        return MergeResult(
            bitmap = finalBitmap,
            framesMerged = frames.size,
            tilesRejected = tilesRejected,
            totalTiles = totalTiles,
            mergeMs = mergeMs
        )
    }

    private fun estimateSharpness(frame: YuvFrame): Double {
        var score = 0.0
        val step = 8
        for (y in step until frame.height - step step step) {
            for (x in step until frame.width - step step step) {
                val c = refY(frame, x, y)
                val lap = refY(frame, x - 1, y) + refY(frame, x + 1, y) +
                    refY(frame, x, y - 1) + refY(frame, x, y + 1) - 4 * c
                score += (lap * lap).toDouble()
            }
        }
        return score
    }

    private fun sharpenY(src: ByteArray, w: Int, h: Int): ByteArray {
        val out = src.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            val prev = (y - 1) * w
            val next = (y + 1) * w
            for (x in 1 until w - 1) {
                val c = src[row + x].toInt() and 0xFF
                val blur = (
                    (src[prev + x].toInt() and 0xFF) +
                    (src[next + x].toInt() and 0xFF) +
                    (src[row + x - 1].toInt() and 0xFF) +
                    (src[row + x + 1].toInt() and 0xFF)
                ) / 4
                val sharp = c + ((c - blur) * 0.45f).toInt()
                out[row + x] = sharp.coerceIn(0, 255).toByte()
            }
        }
        return out
    }

    private fun refY(frame: YuvFrame, x: Int, y: Int): Int {
        val idx = y * frame.yRowStride + x
        return if (idx in frame.yData.indices) frame.yData[idx].toInt() and 0xFF else 0
    }

    private fun tileSad(
        ref: YuvFrame,
        alt: YuvFrame,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        dx: Int,
        dy: Int
    ): Float {
        var sad = 0L
        var count = 0
        for (y in y0 until y1 step 2) {
            val ay = y + dy
            if (ay < 0 || ay >= alt.height) continue
            for (x in x0 until x1 step 2) {
                val ax = x + dx
                if (ax < 0 || ax >= alt.width) continue
                sad += abs(refY(ref, x, y) - refY(alt, ax, ay))
                count++
            }
        }
        return if (count == 0) Float.MAX_VALUE else sad.toFloat() / count
    }

    private fun yuvToArgb(ref: YuvFrame, mergedY: ByteArray): IntArray {
        val w = ref.width
        val h = ref.height
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val uvRow = (y / 2) * ref.uvRowStride
            val rowOut = y * w
            for (x in 0 until w) {
                val luma = mergedY[rowOut + x].toInt() and 0xFF
                val uvIdx = uvRow + (x / 2) * ref.uvPixelStride
                val u = if (uvIdx in ref.uData.indices) (ref.uData[uvIdx].toInt() and 0xFF) - 128 else 0
                val v = if (uvIdx in ref.vData.indices) (ref.vData[uvIdx].toInt() and 0xFF) - 128 else 0

                val r = (luma + 1.370705f * v).toInt().coerceIn(0, 255)
                val g = (luma - 0.337633f * u - 0.698001f * v).toInt().coerceIn(0, 255)
                val b = (luma + 1.732446f * u).toInt().coerceIn(0, 255)
                out[rowOut + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }
}
