package com.jishnupg.agenticcamera.processing

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.MediaStore
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File

/**
 * Stage 4: Background WorkManager job for saving/archiving merged burst results
 * without blocking the camera shutter or UI thread.
 */
class BurstProcessWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val afterPath = inputData.getString(KEY_AFTER_PATH) ?: return Result.failure()
        val file = File(afterPath)
        if (!file.exists()) return Result.failure()

        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return Result.failure()
        return try {
            val savedUri = saveToMediaStore(applicationContext, bitmap, "MERGED_${System.currentTimeMillis()}")
            bitmap.recycle()
            if (savedUri != null) {
                Result.success(
                    Data.Builder()
                        .putString(KEY_SAVED_URI, savedUri)
                        .build()
                )
            } else {
                Result.retry()
            }
        } catch (_: Throwable) {
            bitmap.recycle()
            Result.failure()
        }
    }

    private fun saveToMediaStore(context: Context, bitmap: Bitmap, displayName: String): String? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AgenticCamera")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        resolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        return uri.toString()
    }

    companion object {
        const val KEY_AFTER_PATH = "after_path"
        const val KEY_SAVED_URI = "saved_uri"

        fun enqueue(context: Context, afterFile: File) {
            val data = Data.Builder()
                .putString(KEY_AFTER_PATH, afterFile.absolutePath)
                .build()
            val req = OneTimeWorkRequestBuilder<BurstProcessWorker>()
                .setInputData(data)
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
