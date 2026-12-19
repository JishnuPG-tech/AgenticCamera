package com.jishnupg.agenticcamera.camera

import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.media.Image
import android.net.Uri
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Saves an uncompressed 16 MP RAW_SENSOR (4624x3468) Image to Pictures/AgenticCamera
 * as a standard DNG file via DngCreator for Lightroom / LightCraft development.
 */
object RawDngCaptureHelper {

    fun saveDng(
        context: Context,
        characteristics: CameraCharacteristics,
        captureResult: CaptureResult,
        rawImage: Image
    ): Uri? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
            .format(System.currentTimeMillis())
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "RAW_$stamp.dng")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/x-adobe-dng")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AgenticCamera")
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null

        return try {
            DngCreator(characteristics, captureResult).use { creator ->
                resolver.openOutputStream(uri)?.use { out ->
                    creator.writeImage(out, rawImage)
                }
            }
            uri
        } catch (_: Throwable) {
            resolver.delete(uri, null, null)
            null
        } finally {
            rawImage.close()
        }
    }
}
