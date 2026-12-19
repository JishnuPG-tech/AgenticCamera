package com.jishnupg.agenticcamera.processing

import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer

/**
 * Immutable snapshot of a single YUV_420_888 camera frame.
 * Owns its backing arrays so the source ImageProxy can be closed immediately.
 */
data class YuvFrame(
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val timestampNs: Long,
    val yData: ByteArray,
    val yRowStride: Int,
    val uData: ByteArray,
    val vData: ByteArray,
    val uvRowStride: Int,
    val uvPixelStride: Int
)

/**
 * Stage 2: Thread-safe fixed-capacity YUV ring buffer for zero-shutter-lag
 * handheld multi-frame bursts. Replaces sequential ImageCapture (~550ms/frame).
 */
class YuvRingBuffer(private val capacity: Int = 4) {
    private val lock = Any()
    private val buffer = Array<YuvFrame?>(capacity) { null }
    private var writeIndex = 0
    private var count = 0

    fun offer(image: ImageProxy) {
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val frame = YuvFrame(
            width = image.width,
            height = image.height,
            rotationDegrees = image.imageInfo.rotationDegrees,
            timestampNs = image.imageInfo.timestamp,
            yData = copyPlane(yPlane.buffer),
            yRowStride = yPlane.rowStride,
            uData = copyPlane(uPlane.buffer),
            vData = copyPlane(vPlane.buffer),
            uvRowStride = uPlane.rowStride,
            uvPixelStride = uPlane.pixelStride
        )

        synchronized(lock) {
            buffer[writeIndex] = frame
            writeIndex = (writeIndex + 1) % capacity
            if (count < capacity) count++
        }
    }

    /**
     * Returns a snapshot of buffered frames ordered oldest -> newest.
     */
    fun snapshotBurst(): List<YuvFrame> = synchronized(lock) {
        if (count == 0) return emptyList()
        val start = if (count < capacity) 0 else writeIndex
        buildList(count) {
            for (i in 0 until count) {
                val frame = buffer[(start + i) % capacity]
                if (frame != null) add(frame)
            }
        }
    }

    /**
     * Computes inter-frame gaps (ms) between consecutive frames in a burst snapshot.
     */
    fun computeGapsMs(frames: List<YuvFrame>): List<Long> {
        if (frames.size < 2) return emptyList()
        return buildList(frames.size - 1) {
            for (i in 1 until frames.size) {
                add((frames[i].timestampNs - frames[i - 1].timestampNs) / 1_000_000L)
            }
        }
    }

    fun clear() = synchronized(lock) {
        buffer.fill(null)
        writeIndex = 0
        count = 0
    }

    private fun copyPlane(src: ByteBuffer): ByteArray {
        val dup = src.duplicate()
        dup.rewind()
        val bytes = ByteArray(dup.remaining())
        dup.get(bytes)
        return bytes
    }
}
