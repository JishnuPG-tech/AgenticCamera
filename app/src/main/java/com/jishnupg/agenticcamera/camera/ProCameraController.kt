package com.jishnupg.agenticcamera.camera

import android.hardware.camera2.CaptureRequest
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import com.jishnupg.agenticcamera.agent.FrameMetrics

/**
 * Milestone 2: Closed-loop AI Agent controller using Camera2Interop.
 * Adjusts Exposure Compensation (with smoothing & hysteresis) to protect highlights
 * and boost low-light scenes, and pauses briefly when the user taps to focus.
 */
class ProCameraController(private val camera: Camera) {
    private var currentEvIndex = 0
    private var pausedUntilMs = 0L

    fun pauseForUserAction(durationMs: Long = 2000L) {
        pausedUntilMs = System.currentTimeMillis() + durationMs
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun stepAgent(metrics: FrameMetrics): Int {
        if (System.currentTimeMillis() < pausedUntilMs) return currentEvIndex

        val evRange = camera.cameraInfo.exposureState.exposureCompensationRange
        val minEv = evRange.lower
        val maxEv = evRange.upper

        // Highlight-protecting metering + hysteresis
        val targetDelta = when {
            metrics.clippedWhitesPct > 2.0f -> -1
            metrics.meanBrightness < 85f && metrics.clippedWhitesPct < 1.0f -> 1
            metrics.meanBrightness > 165f -> -1
            else -> 0
        }

        if (targetDelta != 0) {
            val nextEv = (currentEvIndex + targetDelta).coerceIn(minEv, maxEv)
            if (nextEv != currentEvIndex) {
                currentEvIndex = nextEv
                camera.cameraControl.setExposureCompensationIndex(currentEvIndex)
            }
        }
        return currentEvIndex
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun applyManualIsoAndShutter(iso: Int, exposureNs: Long) {
        val c2Control = Camera2CameraControl.from(camera.cameraControl)
        val options = CaptureRequestOptions.Builder()
            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
            .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposureNs)
            .build()
        c2Control.setCaptureRequestOptions(options)
    }
}
