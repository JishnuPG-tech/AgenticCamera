package com.jishnupg.agenticcamera.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import android.util.Size

/**
 * Step 2: Probes back-camera Camera2 capabilities (RAW_SENSOR, max JPEG/YUV/RAW
 * resolutions, hardware level, and manual ISO range) for flagship burst planning.
 */
object CameraCapabilityProbe {
    private const val TAG = "CameraCapabilityProbe"

    data class Report(
        val cameraId: String,
        val hardwareLevel: String,
        val supportsRaw: Boolean,
        val maxJpeg: Size?,
        val maxYuv: Size?,
        val maxRaw: Size?,
        val isoRange: String,
        val summary: String
    )

    fun probeBackCamera(context: Context): Report {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        for (id in manager.cameraIdList) {
            val chars = manager.getCameraCharacteristics(id)
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing != CameraCharacteristics.LENS_FACING_BACK) continue

            val hwLevel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                else -> "UNKNOWN"
            }

            val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
            val supportsRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)

            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val maxJpeg = map?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width * it.height }
            val maxYuv = map?.getOutputSizes(ImageFormat.YUV_420_888)?.maxByOrNull { it.width * it.height }
            val maxRaw = if (supportsRaw) {
                map?.getOutputSizes(ImageFormat.RAW_SENSOR)?.maxByOrNull { it.width * it.height }
            } else {
                null
            }

            val iso = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val isoText = iso?.let { "${it.lower}-${it.upper}" } ?: "N/A"

            val summary = "id=$id HW=$hwLevel RAW=$supportsRaw | JPEG=${fmt(maxJpeg)} YUV=${fmt(maxYuv)} RAW=${fmt(maxRaw)} | ISO=$isoText"
            Log.i(TAG, summary)
            return Report(id, hwLevel, supportsRaw, maxJpeg, maxYuv, maxRaw, isoText, summary)
        }
        return Report("none", "N/A", false, null, null, null, "N/A", "No back camera found")
    }

    private fun fmt(size: Size?): String = size?.let { "${it.width}x${it.height}" } ?: "N/A"
}
