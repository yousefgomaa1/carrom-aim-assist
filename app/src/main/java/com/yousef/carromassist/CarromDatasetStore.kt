package com.yousef.carromassist

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves a local capture, its annotated image, and machine-readable JSON without network access. */
class CarromDatasetStore(private val context: Context) {
    data class SavedSample(
        val originalImage: String,
        val annotatedImage: String,
        val analysisJson: String
    )

    fun saveSample(
        original: Bitmap,
        annotated: Bitmap,
        json: String,
        timestampMillis: Long = System.currentTimeMillis()
    ): SavedSample {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(timestampMillis))
        val originalName = "carrom_$stamp.png"
        val annotatedName = "carrom_${stamp}_analysis.png"
        val jsonName = "carrom_$stamp.json"
        return SavedSample(
            saveImage(original, originalName, "Captures"),
            saveImage(annotated, annotatedName, "Analysis"),
            saveJson(json, jsonName)
        )
    }

    private fun saveImage(bitmap: Bitmap, name: String, folder: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CarromAssist/$folder")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("تعذر إنشاء ملف الصورة في المعرض")
            try {
                context.contentResolver.openOutputStream(uri)?.use {
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) {
                        throw IllegalStateException("تعذر ضغط الصورة")
                    }
                } ?: throw IllegalStateException("تعذر فتح ملف الصورة")
                val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                context.contentResolver.update(uri, ready, null, null)
                return uri.toString()
            } catch (error: Exception) {
                context.contentResolver.delete(uri, null, null)
                throw error
            }
        }

        val directory = File(
            context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir,
            "CarromAssist/$folder"
        )
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("تعذر إنشاء مجلد حفظ الصور")
        }
        val file = File(directory, name)
        file.outputStream().use {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) {
                throw IllegalStateException("تعذر حفظ الصورة")
            }
        }
        return Uri.fromFile(file).toString()
    }

    private fun saveJson(json: String, name: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/CarromAssist/Dataset")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("تعذر إنشاء ملف بيانات JSON")
            try {
                context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    ?: throw IllegalStateException("تعذر فتح ملف JSON")
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                context.contentResolver.update(uri, ready, null, null)
                return uri.toString()
            } catch (error: Exception) {
                context.contentResolver.delete(uri, null, null)
                throw error
            }
        }

        val directory = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir,
            "CarromAssist/Dataset"
        )
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("تعذر إنشاء مجلد بيانات JSON")
        }
        val file = File(directory, name)
        file.writeText(json, Charsets.UTF_8)
        return Uri.fromFile(file).toString()
    }
}
