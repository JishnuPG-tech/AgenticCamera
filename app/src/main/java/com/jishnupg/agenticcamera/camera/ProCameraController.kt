package com.jishnupg.agenticcamera.camera

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import com.jishnupg.agenticcamera.agent.FrameMetrics

/**
 * Step 1: Closed-loop AI Agent controller with:
 * - Deadband (85..165) & 3-tick hysteresis before stepping EV
 * - Night-lights rule (2-6% clip in dark scenes < 70 does NOT drop EV)
 * - Real CaptureResult readback (EV, ISO, exposureTimeNs)
 * - Direct AE_MODE_OFF control with handheld shutter & ISO caps + resetToAuto()
 */
class ProCameraController(private val camera: Camera) {
    private var currentEvIndex = 0
    private var pausedUntilMs = 0L

    private var pendingDirection = 0
    private var consecutiveTicks = 0

    @Volatile
    var lastAction: String = "HOLD"
        private set

    @Volatile
    var actualIso: Int = 0
        private set

    @Volatile
    var actualExposureNs: Long = 0L
        private set

    @Volatile
    var actualEvIndex: Int = 0
        private set

    /**
     * Attach via Camera2Interop.Extender.setSessionCaptureCallback() so EV, ISO,
     * and shutter values are read back from real hardware CaptureResults.
     */
    val captureCallback: CameraCaptureSession.CaptureCallback =
        object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult
            ) {
                updateFromCaptureResult(result)
            }
        }

    fun pauseForUserAction(durationMs: Long = 2000L) {
        pausedUntilMs = System.currentTimeMillis() + durationMs
        pendingDirection = 0
        consecutiveTicks = 0
        lastAction = "PAUSED"
    }

    /**
     * Reads real exposure telemetry back from Camera2 CaptureResult.
     */
    fun updateFromCaptureResult(result: CaptureResult) {
        result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { actualIso = it }
        result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { actualExposureNs = it }
        result.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION)?.let {
            actualEvIndex = it
            currentEvIndex = it
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun stepAgent(metrics: FrameMetrics, useNewRules: Boolean = true): Int {
        if (System.currentTimeMillis() < pausedUntilMs) {
            lastAction = "PAUSED"
            return currentEvIndex
        }

        val evState = camera.cameraInfo.exposureState
        val evRange = evState.exposureCompensationRange
        val step = evState.exposureCompensationStep.toFloat().coerceAtLeast(0.1f)
        val maxSteps = (2.0f / step).toInt().coerceAtLeast(4)
        val minEv = evRange.lower.coerceAtLeast(-maxSteps)
        val maxEv = evRange.upper.coerceAtMost(maxSteps)

        val (targetDelta, reason) = if (useNewRules) {
            val isNightLights = metrics.meanBrightness < 70f && metrics.clippedWhitesPct in 2.0f..6.0f
            val severeClip = metrics.clippedWhitesPct > 6.0f || metrics.centerClippedPct > 6.0f
            when {
                severeClip -> -1 to "PROTECT"
                metrics.meanBrightness > 165f -> -1 to "DIM"
                isNightLights -> 0 to "NIGHT_HOLD"
                metrics.meanBrightness < 85f -> 1 to "BOOST"
                else -> 0 to "HOLD"
            }
        } else {
            when {
                metrics.clippedWhitesPct > 2.0f -> -1 to "PROTECT"
                metrics.meanBrightness < 85f && metrics.clippedWhitesPct < 1.0f -> 1 to "BOOST"
                metrics.meanBrightness > 165f -> -1 to "DIM"
                else -> 0 to "HOLD"
            }
        }

        if (useNewRules) {
            if (targetDelta == 0) {
                pendingDirection = 0
                consecutiveTicks = 0
                lastAction = reason
                return currentEvIndex
            }
            if (targetDelta == pendingDirection) {
                consecutiveTicks++
            } else {
                pendingDirection = targetDelta
                consecutiveTicks = 1
            }
            if (consecutiveTicks < HYSTERESIS_TICKS) {
                lastAction = "WAIT($consecutiveTicks/$HYSTERESIS_TICKS)"
                return currentEvIndex
            }
            consecutiveTicks = 0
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
            lastAction = reason
        }
        return currentEvIndex
    }

    /**
     * Direct manual AE control with handheld shutter limits (1/30s normal, 1/60s zoom > 2x)
     * and ISO capped at 1200.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    fun applyManualIsoAndShutter(iso: Int, exposureNs: Long, zoomRatio: Float = 1f) {
        val safeIso = iso.coerceIn(100, MAX_ISO)
        val maxShutterNs = if (zoomRatio > 2.0f) MAX_SHUTTER_ZOOM_NS else MAX_SHUTTER_NORMAL_NS
        val safeExposureNs = exposureNs.coerceIn(100_000L, maxShutterNs)

        val c2Control = Camera2CameraControl.from(camera.cameraControl)
        val options = CaptureRequestOptions.Builder()
            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, safeIso)
            .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, safeExposureNs)
            .build()
        c2Control.setCaptureRequestOptions(options)
        lastAction = "MANUAL"
    }

    /**
     * Restores standard automatic exposure control.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    fun resetToAuto() {
        val c2Control = Camera2CameraControl.from(camera.cameraControl)
        val options = CaptureRequestOptions.Builder()
            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            .build()
        c2Control.setCaptureRequestOptions(options)
        lastAction = "AUTO"
    }

    companion object {
        const val HYSTERESIS_TICKS = 3
        const val MAX_ISO = 1200
        const val MAX_SHUTTER_NORMAL_NS = 1_000_000_000L / 30L
        const val MAX_SHUTTER_ZOOM_NS = 1_000_000_000L / 60L
    }
}
