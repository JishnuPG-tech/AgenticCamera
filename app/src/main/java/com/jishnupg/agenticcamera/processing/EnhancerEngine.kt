package com.jishnupg.agenticcamera.processing

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Step 1: On-device LiteRT GPU enhancement engine.
 * Loads assets/enhancer.tflite on Adreno 619 GPU Delegate when present,
 * and falls back safely to a clean no-op / status report when absent.
 */
object EnhancerEngine {
    private const val TAG = "EnhancerEngine"
    private const val DEFAULT_MODEL = "enhancer.tflite"

    data class EnhanceResult(
        val bitmap: Bitmap,
        val usedGpu: Boolean,
        val modelLoaded: Boolean,
        val elapsedMs: Long,
        val note: String
    )

    fun enhanceIfModelPresent(
        context: Context,
        inputBitmap: Bitmap,
        assetModelName: String = DEFAULT_MODEL
    ): EnhanceResult {
        val startNs = System.nanoTime()
        val modelBuffer = tryLoadModel(context, assetModelName)
            ?: return EnhanceResult(
                bitmap = inputBitmap,
                usedGpu = false,
                modelLoaded = false,
                elapsedMs = 0L,
                note = "No $assetModelName in assets/ (ISP photo preserved)"
            )

        var gpuDelegate: GpuDelegate? = null
        var usedGpu = false

        return try {
            try {
                gpuDelegate = GpuDelegate()
                usedGpu = true
            } catch (t: Throwable) {
                Log.w(TAG, "GPU delegate unavailable, falling back to CPU: ${t.message}")
            }

            val options = Interpreter.Options().apply {
                numThreads = 4
                if (gpuDelegate != null) addDelegate(gpuDelegate)
            }

            Interpreter(modelBuffer, options).use { interpreter ->
                val inShape = interpreter.getInputTensor(0).shape() // [1, H, W, 3]
                val h = inShape[1]
                val w = inShape[2]

                val scaled = Bitmap.createScaledBitmap(inputBitmap, w, h, true)
                val inBuffer = bitmapToRgbFloatBuffer(scaled, w, h)
                val outBuffer = ByteBuffer.allocateDirect(w * h * 3 * 4).order(ByteOrder.nativeOrder())

                interpreter.run(inBuffer, outBuffer)
                val outBitmap = floatBufferToBitmap(outBuffer, w, h)
                if (scaled != inputBitmap) scaled.recycle()

                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                val note = "LiteRT ${if (usedGpu) "GPU" else "CPU"} enhanced (${w}x${h}) in ${elapsedMs}ms"
                Log.i(TAG, note)
                EnhanceResult(outBitmap, usedGpu, true, elapsedMs, note)
            }
        } catch (t: Throwable) {
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            Log.e(TAG, "LiteRT inference failed: ${t.message}", t)
            EnhanceResult(inputBitmap, usedGpu, true, elapsedMs, "LiteRT error: ${t.javaClass.simpleName}")
        } finally {
            try {
                gpuDelegate?.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun tryLoadModel(context: Context, assetName: String): MappedByteBuffer? {
        return try {
            val afd = context.assets.openFd(assetName)
            FileInputStream(afd.fileDescriptor).channel.use { channel ->
                channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun bitmapToRgbFloatBuffer(bitmap: Bitmap, w: Int, h: Int): ByteBuffer {
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val buf = ByteBuffer.allocateDirect(w * h * 3 * 4).order(ByteOrder.nativeOrder())
        for (p in pixels) {
            buf.putFloat(((p shr 16) and 0xFF) / 255.0f)
            buf.putFloat(((p shr 8) and 0xFF) / 255.0f)
            buf.putFloat((p and 0xFF) / 255.0f)
        }
        buf.rewind()
        return buf
    }

    private fun floatBufferToBitmap(buf: ByteBuffer, w: Int, h: Int): Bitmap {
        buf.rewind()
        val pixels = IntArray(w * h)
        for (i in pixels.indices) {
            val r = (buf.float.coerceIn(0f, 1f) * 255f).toInt()
            val g = (buf.float.coerceIn(0f, 1f) * 255f).toInt()
            val b = (buf.float.coerceIn(0f, 1f) * 255f).toInt()
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}
