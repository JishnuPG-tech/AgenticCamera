package com.jishnupg.agenticcamera.processing

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Phase 0 Spike 2: LiteRT (TFLite) GPU Delegate + Thermal Status benchmark
 * targeting Snapdragon 695 / Adreno 619.
 */
object LiteRtBenchmark {
    private const val TAG = "Phase0LiteRtSpike"

    data class BenchmarkResult(
        val gpuAvailable: Boolean,
        val gpuInitMs: Long,
        val thermalBefore: String,
        val thermalAfter: String,
        val inferenceMs: Long?,
        val heapDeltaKb: Long,
        val message: String
    )

    fun thermalStatusLabel(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "N/A (API < 29)"
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return "UNAVAILABLE"
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "NONE"
            PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT"
            PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE"
            PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"
            PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"
            else -> "UNKNOWN(${pm.currentThermalStatus})"
        }
    }

    /**
     * Probes GPU Delegate initialization, measures thermal state and heap delta,
     * and optionally runs a warmup + timed inference pass if [assetModelName] exists in assets/.
     */
    fun run(
        context: Context,
        assetModelName: String = "enhancer.tflite",
        iterations: Int = 5
    ): BenchmarkResult {
        val thermalBefore = thermalStatusLabel(context)
        val runtime = Runtime.getRuntime()
        val heapBefore = runtime.totalMemory() - runtime.freeMemory()

        var gpuDelegate: GpuDelegate? = null
        var gpuAvailable = false
        var gpuInitMs = -1L
        var inferenceMs: Long? = null
        var note = ""

        try {
            val t0 = System.nanoTime()
            gpuDelegate = GpuDelegate()
            gpuInitMs = (System.nanoTime() - t0) / 1_000_000
            gpuAvailable = true
            note = "GPU Delegate ready (${gpuInitMs}ms)"
        } catch (t: Throwable) {
            gpuAvailable = false
            note = "GPU Delegate unavailable: ${t.javaClass.simpleName}: ${t.message}"
            Log.w(TAG, note)
        }

        try {
            val modelBuffer = tryLoadModel(context, assetModelName)
            if (modelBuffer != null) {
                val options = Interpreter.Options().apply {
                    numThreads = 4
                    if (gpuDelegate != null) {
                        addDelegate(gpuDelegate)
                    }
                }
                Interpreter(modelBuffer, options).use { interpreter ->
                    val inputTensor = interpreter.getInputTensor(0)
                    val outputTensor = interpreter.getOutputTensor(0)
                    val input = Array(1) { ByteArray(inputTensor.numBytes()) }
                    val output = Array(1) { ByteArray(outputTensor.numBytes()) }

                    // Warmup
                    interpreter.run(input[0], output[0])

                    val start = System.nanoTime()
                    repeat(iterations) {
                        interpreter.run(input[0], output[0])
                    }
                    inferenceMs = ((System.nanoTime() - start) / 1_000_000) / iterations
                    note = "GPU=${gpuAvailable} avg=${inferenceMs}ms/frame ($iterations runs)"
                }
            } else {
                note = "GPU=${gpuAvailable} init=${gpuInitMs}ms (no $assetModelName in assets/)"
            }
        } catch (t: Throwable) {
            note = "Benchmark error: ${t.javaClass.simpleName}: ${t.message}"
            Log.e(TAG, note, t)
        } finally {
            try {
                gpuDelegate?.close()
            } catch (_: Throwable) {
            }
        }

        val thermalAfter = thermalStatusLabel(context)
        val heapAfter = runtime.totalMemory() - runtime.freeMemory()
        val heapDeltaKb = (heapAfter - heapBefore) / 1024L

        val result = BenchmarkResult(
            gpuAvailable = gpuAvailable,
            gpuInitMs = gpuInitMs,
            thermalBefore = thermalBefore,
            thermalAfter = thermalAfter,
            inferenceMs = inferenceMs,
            heapDeltaKb = heapDeltaKb,
            message = "$note | Thermal: $thermalBefore->$thermalAfter | Heap: ${heapDeltaKb}KB"
        )
        Log.i(TAG, result.message)
        return result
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
}
