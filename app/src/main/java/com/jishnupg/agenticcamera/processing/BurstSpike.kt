package com.jishnupg.agenticcamera.processing

import android.util.Log
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

/**
 * Phase 0 Spike 1: Measures 4-frame in-memory burst capture speed & inter-frame gaps.
 */
object BurstSpike {
    private const val TAG = "Phase0BurstSpike"

    fun run(
        imageCapture: ImageCapture,
        executor: Executor,
        frameCount: Int = 4,
        onComplete: (totalMs: Long, gapsMs: List<Long>, info: String) -> Unit
    ) {
        val startNs = System.nanoTime()
        var lastFrameNs = startNs
        val gapsMs = mutableListOf<Long>()
        val captured = AtomicInteger(0)
        var resInfo = ""

        fun captureNext() {
            imageCapture.takePicture(
                executor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val nowNs = System.nanoTime()
                        val gapMs = (nowNs - lastFrameNs) / 1_000_000
                        lastFrameNs = nowNs
                        gapsMs.add(gapMs)
                        if (resInfo.isEmpty()) {
                            resInfo = "${image.width}x${image.height} fmt=${image.format}"
                        }

                        val idx = captured.incrementAndGet()
                        Log.d(TAG, "Frame $idx/$frameCount: $resInfo gap=${gapMs}ms")
                        image.close()

                        if (idx < frameCount) {
                            captureNext()
                        } else {
                            val totalMs = (nowNs - startNs) / 1_000_000
                            Log.i(TAG, "Burst complete: ${totalMs}ms, gaps=$gapsMs")
                            onComplete(totalMs, gapsMs, resInfo)
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Log.e(TAG, "Burst failed at frame ${captured.get()}: ${exception.message}", exception)
                    }
                }
            )
        }

        captureNext()
    }
}
