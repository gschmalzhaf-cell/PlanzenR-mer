package com.roemerplant.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import com.roemerplant.app.data.ai.PlantBoundingBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

import kotlin.math.abs

data class PhotoQualityMetrics(
    val width: Int,
    val height: Int,
    val sharpness: Float,
    val exposureBalance: Float
)

data class PhotoQualityComparison(
    val shouldReplace: Boolean,
    val newScore: Float,
    val existingScore: Float,
    val reason: String
)

fun computePhotoQualityScore(metrics: PhotoQualityMetrics): Float {
    if (metrics.width <= 0 || metrics.height <= 0) return 0f

    val pixels = metrics.width.toLong() * metrics.height.toLong()
    val megapixels = pixels.toFloat() / 1_000_000f
    val areaScore = (megapixels / (megapixels + 0.25f)).coerceIn(0f, 1f)
    val minDimFactor = (minOf(metrics.width, metrics.height).toFloat() / 240f).coerceIn(0f, 1f)
    val resolutionScore = (areaScore * (0.4f + 0.6f * minDimFactor)).coerceIn(0f, 1f)

    val sharpnessScore = metrics.sharpness.coerceIn(0f, 1f)
    val exposureScore = metrics.exposureBalance.coerceIn(0f, 1f)

    val baseScore = 0.45f * sharpnessScore + 0.35f * resolutionScore + 0.20f * exposureScore
    val exposureGate = 0.35f + 0.65f * exposureScore
    return (baseScore * exposureGate).coerceIn(0f, 1f)
}

fun comparePhotoQualityMetrics(
    existing: PhotoQualityMetrics?,
    candidate: PhotoQualityMetrics?
): PhotoQualityComparison {
    if (candidate == null) {
        return PhotoQualityComparison(
            shouldReplace = false,
            newScore = 0f,
            existingScore = existing?.let(::computePhotoQualityScore) ?: 0f,
            reason = "Neues Foto nicht lesbar"
        )
    }

    val newScore = computePhotoQualityScore(candidate)
    if (existing == null) {
        return PhotoQualityComparison(
            shouldReplace = true,
            newScore = newScore,
            existingScore = 0f,
            reason = "Noch kein Foto vorhanden"
        )
    }

    val existingScore = computePhotoQualityScore(existing)
    return if (newScore >= existingScore * 0.92f) {
        val reason = if (newScore > existingScore * 1.08f) {
            "Neues Foto schärfer & detailreicher"
        } else {
            "Aktuelles Foto gleichwertig"
        }
        PhotoQualityComparison(
            shouldReplace = true,
            newScore = newScore,
            existingScore = existingScore,
            reason = reason
        )
    } else {
        PhotoQualityComparison(
            shouldReplace = false,
            newScore = newScore,
            existingScore = existingScore,
            reason = "Bisheriges Foto hat bessere Qualität"
        )
    }
}

internal fun analyzeLumaQuality(
    luma: FloatArray,
    width: Int,
    height: Int
): Pair<Float, Float> {
    if (width <= 0 || height <= 0 || luma.size < width * height) {
        return 0f to 0f
    }

    val totalPixels = width * height
    var lumaSum = 0.0
    var clippedCount = 0
    for (i in 0 until totalPixels) {
        val value = luma[i].coerceIn(0f, 255f)
        lumaSum += value
        if (value < 12f || value > 243f) {
            clippedCount++
        }
    }

    val meanLuma = (lumaSum / totalPixels).toFloat() / 255f
    val meanDistance = abs(meanLuma - 0.5f)
    val meanScore = (1f - ((meanDistance - 0.22f).coerceAtLeast(0f) / 0.28f)).coerceIn(0f, 1f)

    val clippedFraction = clippedCount.toFloat() / totalPixels.toFloat()
    val clipScore = (1f - ((clippedFraction - 0.05f).coerceAtLeast(0f) / 0.55f)).coerceIn(0f, 1f)

    val exposureBalance = (meanScore * 0.55f + clipScore * 0.45f).coerceIn(0f, 1f)

    val sharpness = if (width >= 3 && height >= 3) {
        var lapSum = 0.0
        var lapSqSum = 0.0
        var interiorCount = 0
        for (y in 1 until height - 1) {
            val row = y * width
            val rowUp = (y - 1) * width
            val rowDown = (y + 1) * width
            for (x in 1 until width - 1) {
                val center = luma[row + x]
                val lap = 4.0 * center -
                    luma[row + x - 1] -
                    luma[row + x + 1] -
                    luma[rowUp + x] -
                    luma[rowDown + x]
                lapSum += lap
                lapSqSum += lap * lap
                interiorCount++
            }
        }
        if (interiorCount > 0) {
            val meanLap = lapSum / interiorCount
            val variance = ((lapSqSum / interiorCount) - meanLap * meanLap).coerceAtLeast(0.0)
            (variance / (variance + 400.0)).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
    } else {
        0f
    }

    return sharpness to exposureBalance
}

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

    suspend fun measurePhotoQuality(photoUri: String?): PhotoQualityMetrics? = withContext(Dispatchers.IO) {
        if (photoUri.isNullOrBlank()) return@withContext null
        runCatching {
            val parsed = Uri.parse(photoUri)
            val uri = if (parsed.scheme.isNullOrBlank()) {
                Uri.fromFile(File(photoUri))
            } else {
                parsed
            }

            val orientation = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                }
            }.onFailure {
                if (it is CancellationException) throw it
            }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            } ?: return@runCatching null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val swapDimensions = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                orientation == ExifInterface.ORIENTATION_TRANSVERSE
            val uprightWidth = if (swapDimensions) bounds.outHeight else bounds.outWidth
            val uprightHeight = if (swapDimensions) bounds.outWidth else bounds.outHeight

            val maxSampleDimension = 256
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > maxSampleDimension) {
                sampleSize *= 2
            }
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val sampleBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return@runCatching null

            val (sharpness, exposureBalance) = try {
                val w = sampleBitmap.width
                val h = sampleBitmap.height
                if (w <= 0 || h <= 0) return@runCatching null
                val pixels = IntArray(w * h)
                sampleBitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                val luma = FloatArray(pixels.size) { i ->
                    val argb = pixels[i]
                    val r = (argb ushr 16) and 0xFF
                    val g = (argb ushr 8) and 0xFF
                    val b = argb and 0xFF
                    0.299f * r + 0.587f * g + 0.114f * b
                }
                analyzeLumaQuality(luma, w, h)
            } finally {
                sampleBitmap.recycle()
            }

            PhotoQualityMetrics(
                width = uprightWidth,
                height = uprightHeight,
                sharpness = sharpness,
                exposureBalance = exposureBalance
            )
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrNull()
    }

    suspend fun comparePhotoQuality(
        existingPhotoUri: String?,
        newPhotoUri: String?
    ): PhotoQualityComparison {
        val existingMetrics = measurePhotoQuality(existingPhotoUri)
        val candidateMetrics = measurePhotoQuality(newPhotoUri)
        return comparePhotoQualityMetrics(existingMetrics, candidateMetrics)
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
