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

    @Volatile
    var lastAction: String = "HOLD"
        private set

    fun pauseForUserAction(durationMs: Long = 2000L) {
        pausedUntilMs = System.currentTimeMillis() + durationMs
        lastAction = "PAUSED"
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun stepAgent(metrics: FrameMetrics): Int {
        if (System.currentTimeMillis() < pausedUntilMs) {
            lastAction = "PAUSED"
            return currentEvIndex
        }

        val evRange = camera.cameraInfo.exposureState.exposureCompensationRange
        // Keep autonomous EV nudges within a balanced range so the camera
        // doesn't swing to extreme dark/bright stops on high-contrast scenes.
        val minEv = evRange.lower.coerceAtLeast(-4)
        val maxEv = evRange.upper.coerceAtMost(4)

        // Balanced metering with hysteresis: avoids pinning EV at min when small
        // specular highlights (e.g., screen text) coexist with a dark scene.
        val (targetDelta, reason) = when {
            metrics.clippedWhitesPct > 4.0f -> -1 to "PROTECT"
            metrics.meanBrightness > 170f -> -1 to "DIM"
            metrics.meanBrightness < 65f && metrics.clippedWhitesPct < 3.5f -> 1 to "BOOST"
            metrics.meanBrightness < 95f && metrics.clippedWhitesPct < 1.5f -> 1 to "BOOST"
            else -> 0 to "HOLD"
        }

        if (targetDelta != 0) {
            val nextEv = (currentEvIndex + targetDelta).coerceIn(minEv, maxEv)
            if (nextEv != currentEvIndex) {
                currentEvIndex = nextEv
                camera.cameraControl.setExposureCompensationIndex(currentEvIndex)
                lastAction = reason
            } else {
                lastAction = if (currentEvIndex == maxEv) "MAX EV" else "MIN EV"
            }
        } else {
            lastAction = "HOLD"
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
