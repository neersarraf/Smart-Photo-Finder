package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Memory-safe, high-speed bitmap decoder that uses Android's hardware MediaStore thumbnailer
 * on API 29+ (5x-10x faster than full-stream decoding) with EXIF-aware downscaled fallback,
 * plus crisp cropped square face portrait generation for iPhone-style People avatars.
 */
object BitmapSafeDecoder {

    fun decodeFastThumbnail(
        context: Context,
        uri: Uri,
        maxDimension: Int = 540
    ): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.authority == MediaStore.AUTHORITY) {
            try {
                val thumb = context.contentResolver.loadThumbnail(
                    uri,
                    Size(maxDimension, maxDimension),
                    null
                )
                if (thumb.width > 0 && thumb.height > 0) {
                    val isHardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                        thumb.config == Bitmap.Config.HARDWARE
                    if (isHardware || thumb.config != Bitmap.Config.ARGB_8888) {
                        val softwareCopy = thumb.copy(Bitmap.Config.ARGB_8888, false)
                        thumb.recycle()
                        if (softwareCopy != null) return softwareCopy
                    } else {
                        return thumb
                    }
                } else {
                    thumb.recycle()
                }
            } catch (_: Throwable) {
                // Fall through to downscaled stream decoder
            }
        }
        return decodeDownscaled(context, uri, maxDimension)
    }

    fun decodeDownscaled(
        context: Context,
        uri: Uri,
        maxDimension: Int
    ): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sampleSize = 1
            while ((srcW / sampleSize) > maxDimension * 2 || (srcH / sampleSize) > maxDimension * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = false
            }

            val sampled = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val rotationDegrees = readExifRotation(context, uri)
            val rotated = applyRotationIfNeeded(sampled, rotationDegrees)

            val longest = max(rotated.width, rotated.height)
            if (longest <= maxDimension) {
                rotated
            } else {
                val scale = maxDimension.toFloat() / longest.toFloat()
                val targetW = (rotated.width * scale).roundToInt().coerceAtLeast(1)
                val targetH = (rotated.height * scale).roundToInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(rotated, targetW, targetH, true)
                if (scaled !== rotated) rotated.recycle()
                scaled
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Crops a square portrait centered on the detected face with generous head/hair padding
     * (iPhone Photos style) and writes a lightweight 160x160 JPEG into app-private storage.
     */
    fun saveCroppedFaceThumbnail(
        context: Context,
        source: Bitmap,
        boxLeft: Float,
        boxTop: Float,
        boxWidth: Float,
        boxHeight: Float,
        fileName: String
    ): String? {
        return try {
            val imgW = source.width
            val imgH = source.height
            if (imgW < 16 || imgH < 16) return null

            val rawCx = (boxLeft + boxWidth * 0.5f) * imgW
            val rawCy = (boxTop + boxHeight * 0.45f) * imgH
            val baseSide = max(boxWidth * imgW, boxHeight * imgH) * 1.55f
            val side = baseSide.roundToInt().coerceIn(32, minOf(imgW, imgH))

            val left = (rawCx - side * 0.5f).roundToInt().coerceIn(0, (imgW - side).coerceAtLeast(0))
            val top = (rawCy - side * 0.5f).roundToInt().coerceIn(0, (imgH - side).coerceAtLeast(0))
            val actualW = side.coerceAtMost(imgW - left)
            val actualH = side.coerceAtMost(imgH - top)
            if (actualW < 16 || actualH < 16) return null

            val crop = Bitmap.createBitmap(source, left, top, actualW, actualH)
            val scaled = Bitmap.createScaledBitmap(crop, 160, 160, true)
            if (scaled !== crop) crop.recycle()

            val dir = File(context.filesDir, "face_thumbs").apply { mkdirs() }
            val outFile = File(dir, fileName)
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }
            scaled.recycle()
            outFile.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun clearFaceThumbnailCache(context: Context) {
        try {
            File(context.filesDir, "face_thumbs").deleteRecursively()
        } catch (_: Throwable) {
        }
    }

    private fun readExifRotation(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    private fun applyRotationIfNeeded(source: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return source
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (rotated !== source) source.recycle()
        return rotated
    }
}
