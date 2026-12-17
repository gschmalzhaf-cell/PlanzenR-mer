package com.roemerplant.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import com.roemerplant.app.data.ai.PlantBoundingBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ImageHandler @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) {
    fun createCameraCaptureUri(): Uri {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun copyToInternalStorage(uri: Uri): String? = runCatching {
        val dir = File(context.filesDir, "plant_photos").apply { mkdirs() }
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        Uri.fromFile(target).toString()
    }.getOrNull()

    fun toBase64Jpeg(uri: Uri, maxDimension: Int = 1024): String? = runCatching {
        val bitmap = decodeUprightBitmap(uri, maxDimension) ?: return null
        try {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
            android.util.Base64.encodeToString(stream.toByteArray(), android.util.Base64.NO_WRAP)
        } finally {
            bitmap.recycle()
        }
    }.getOrNull()

    /**
     * Crops [sourceUri] using normalized [box] coordinates (with optional [paddingFraction])
     * after normalizing EXIF orientation, and saves the cropped JPEG into internal storage.
     * Falls back to returning/copying [sourceUri] when [box] is null, invalid, or covers nearly the entire frame.
     */
    suspend fun cropAndSave(
        sourceUri: Uri,
        box: PlantBoundingBox?,
        paddingFraction: Float = 0.05f,
        maxDimension: Int = 2048
    ): String? = withContext(Dispatchers.IO) {
        if (box == null || !box.isValid() || box.isNearlyFullFrame()) {
            return@withContext if (sourceUri.scheme == "file") {
                sourceUri.toString()
            } else {
                copyToInternalStorage(sourceUri) ?: sourceUri.toString()
            }
        }
        runCatching {
            val source = decodeUprightBitmap(sourceUri, maxDimension)
                ?: return@runCatching if (sourceUri.scheme == "file") sourceUri.toString() else copyToInternalStorage(sourceUri)
            var cropped: Bitmap? = null
            try {
                val clamped = box.clamped(paddingFraction)
                val left = (clamped.xMin * source.width).toInt().coerceIn(0, source.width - 1)
                val top = (clamped.yMin * source.height).toInt().coerceIn(0, source.height - 1)
                val cropWidth = ((clamped.xMax - clamped.xMin) * source.width)
                    .toInt()
                    .coerceIn(1, source.width - left)
                val cropHeight = ((clamped.yMax - clamped.yMin) * source.height)
                    .toInt()
                    .coerceIn(1, source.height - top)

                cropped = Bitmap.createBitmap(source, left, top, cropWidth, cropHeight)
                val dir = File(context.filesDir, "plant_photos").apply { mkdirs() }
                val target = File(dir, "${UUID.randomUUID()}.jpg")
                target.outputStream().use { output ->
                    cropped.compress(Bitmap.CompressFormat.JPEG, 90, output)
                }
                Uri.fromFile(target).toString()
            } finally {
                if (cropped != null && cropped !== source) {
                    cropped.recycle()
                }
                source.recycle()
            }
        }.getOrElse {
            if (sourceUri.scheme == "file") sourceUri.toString() else copyToInternalStorage(sourceUri)
        }
    }

    private fun decodeUprightBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return decoded
        }

        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) {
            decoded.recycle()
        }
        return rotated
    }
}
