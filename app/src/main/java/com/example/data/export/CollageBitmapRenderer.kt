package com.example.data.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.example.domain.model.CollageConfig
import com.example.domain.model.CollageExportState
import com.example.domain.model.CollageLayout
import com.example.domain.model.SlideshowColorFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Pure Kotlin/Android Canvas HD Collage Renderer.
 * Renders 2–6 photos into high-resolution (1440p/1920p) JPEGs with 6 layouts,
 * custom aspect ratios, rounded tiles, gradient mats, film color grading, and captions.
 */
object CollageBitmapRenderer {

    /**
     * Normalized 0f..1f slot rectangle inside the collage content area.
     * Shared between the live Compose preview and the HD Bitmap renderer for 1:1 parity.
     */
    data class NormalizedSlot(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    fun computeNormalizedSlots(layout: CollageLayout): List<NormalizedSlot> {
        return when (layout) {
            CollageLayout.SPLIT_VERTICAL -> listOf(
                NormalizedSlot(0f, 0f, 0.5f, 1f),
                NormalizedSlot(0.5f, 0f, 1f, 1f)
            )
            CollageLayout.SPLIT_HORIZONTAL -> listOf(
                NormalizedSlot(0f, 0f, 1f, 0.5f),
                NormalizedSlot(0f, 0.5f, 1f, 1f)
            )
            CollageLayout.HERO_THREE -> listOf(
                NormalizedSlot(0f, 0f, 1f, 0.58f),
                NormalizedSlot(0f, 0.58f, 0.5f, 1f),
                NormalizedSlot(0.5f, 0.58f, 1f, 1f)
            )
            CollageLayout.GRID_FOUR -> listOf(
                NormalizedSlot(0f, 0f, 0.5f, 0.5f),
                NormalizedSlot(0.5f, 0f, 1f, 0.5f),
                NormalizedSlot(0f, 0.5f, 0.5f, 1f),
                NormalizedSlot(0.5f, 0.5f, 1f, 1f)
            )
            CollageLayout.POLAROID_STRIP -> listOf(
                NormalizedSlot(0.05f, 0f, 0.95f, 0.333f),
                NormalizedSlot(0.05f, 0.333f, 0.95f, 0.666f),
                NormalizedSlot(0.05f, 0.666f, 0.95f, 1f)
            )
            CollageLayout.BENTO_SIX -> listOf(
                NormalizedSlot(0f, 0f, 0.62f, 0.52f),
                NormalizedSlot(0.62f, 0f, 1f, 0.26f),
                NormalizedSlot(0.62f, 0.26f, 1f, 0.52f),
                NormalizedSlot(0f, 0.52f, 0.333f, 1f),
                NormalizedSlot(0.333f, 0.52f, 0.666f, 1f),
                NormalizedSlot(0.666f, 0.52f, 1f, 1f)
            )
        }
    }

    suspend fun renderAndSaveCollage(
        context: Context,
        photoUris: List<String>,
        config: CollageConfig
    ): CollageExportState = withContext(Dispatchers.IO) {
        if (photoUris.isEmpty()) {
            return@withContext CollageExportState.Error("Select at least 2 photos to create a collage.")
        }

        val width = config.aspectRatio.width
        val height = config.aspectRatio.height
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        try {
            // 1. Draw gradient mat background
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    width.toFloat(),
                    height.toFloat(),
                    config.background.startHex.toInt(),
                    config.background.endHex.toInt(),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            // 2. Compute padding, gap, and optional footer caption height
            val scaleFactor = width / 360f
            val outerPad = (config.spacingDp * scaleFactor).coerceIn(0f, width * 0.08f)
            val halfGap = (config.spacingDp * 0.5f * scaleFactor).coerceIn(0f, width * 0.04f)
            val cornerRadiusPx = (config.cornerRadiusDp * scaleFactor).coerceIn(0f, width * 0.09f)

            val trimmedCaption = config.caption.trim()
            val footerHeight = when {
                trimmedCaption.isNotEmpty() -> (height * 0.095f).coerceIn(92f, 175f)
                config.layout == CollageLayout.POLAROID_STRIP -> (height * 0.06f).coerceIn(64f, 110f)
                else -> 0f
            }

            val areaLeft = outerPad
            val areaTop = outerPad
            val areaWidth = (width - outerPad * 2f).coerceAtLeast(100f)
            val areaHeight = (height - outerPad * 2f - footerHeight).coerceAtLeast(100f)

            val slots = computeNormalizedSlots(config.layout)

            // Prepare filter paint
            val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            config.colorFilter.colorMatrix?.let { mat ->
                imagePaint.colorFilter = ColorMatrixColorFilter(ColorMatrix(mat))
            }

            // 3. Render each photo slot with center-crop + rounded clip + subtle border
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1.5f, scaleFactor * 0.6f)
                color = if (config.background.isDark) {
                    android.graphics.Color.argb(46, 255, 255, 255)
                } else {
                    android.graphics.Color.argb(32, 0, 0, 0)
                }
            }

            slots.forEachIndexed { index, norm ->
                val uriStr = photoUris[index % photoUris.size]
                val rawLeft = areaLeft + norm.left * areaWidth
                val rawTop = areaTop + norm.top * areaHeight
                val rawRight = areaLeft + norm.right * areaWidth
                val rawBottom = areaTop + norm.bottom * areaHeight

                val rect = RectF(
                    rawLeft + if (norm.left > 0.001f) halfGap else 0f,
                    rawTop + if (norm.top > 0.001f) halfGap else 0f,
                    rawRight - if (norm.right < 0.999f) halfGap else 0f,
                    rawBottom - if (norm.bottom < 0.999f) halfGap else 0f
                )

                if (rect.width() <= 4f || rect.height() <= 4f) return@forEachIndexed

                val decoded = decodeOrientedBitmap(
                    context = context,
                    uri = Uri.parse(uriStr),
                    reqWidth = rect.width().toInt().coerceAtLeast(256),
                    reqHeight = rect.height().toInt().coerceAtLeast(256)
                )

                val clipPath = Path().apply {
                    addRoundRect(rect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
                }

                canvas.save()
                canvas.clipPath(clipPath)
                if (decoded != null) {
                    drawCenterCropped(canvas, decoded, rect, imagePaint)
                    decoded.recycle()
                } else {
                    val fallbackPaint = Paint().apply {
                        color = if (config.background.isDark) 0xFF222838.toInt() else 0xFFE2E6F0.toInt()
                    }
                    canvas.drawRect(rect, fallbackPaint)
                }
                canvas.restore()

                if (cornerRadiusPx > 2f) {
                    canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, borderPaint)
                }
            }

            // 4. Optional editorial caption in bottom margin
            if (trimmedCaption.isNotEmpty()) {
                val textColor = if (config.background.isDark) {
                    android.graphics.Color.argb(242, 245, 247, 252)
                } else {
                    android.graphics.Color.argb(235, 22, 24, 34)
                }
                val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = textColor
                    textAlign = Paint.Align.CENTER
                    textSize = (width * 0.036f).coerceIn(34f, 56f)
                    typeface = if (config.layout == CollageLayout.POLAROID_STRIP) {
                        Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                    } else {
                        Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    }
                    letterSpacing = 0.05f
                }
                val textY = height - footerHeight * 0.44f + captionPaint.textSize * 0.25f
                canvas.drawText(trimmedCaption.take(48), width / 2f, textY, captionPaint)
            }

            // 5. Save HD JPEG to MediaStore Pictures/SmartPhoto Collages
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "SmartPhoto_Collage_$stamp.jpg"
            saveJpegToGallery(context, bitmap, fileName)
        } catch (t: Throwable) {
            CollageExportState.Error(t.message ?: "Failed to render collage.")
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun drawCenterCropped(canvas: Canvas, src: Bitmap, dst: RectF, paint: Paint) {
        val srcW = src.width.toFloat().coerceAtLeast(1f)
        val srcH = src.height.toFloat().coerceAtLeast(1f)
        val scale = max(dst.width() / srcW, dst.height() / srcH)
        val dx = dst.left + (dst.width() - srcW * scale) * 0.5f
        val dy = dst.top + (dst.height() - srcH * scale) * 0.5f
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(src, matrix, paint)
    }

    private fun decodeOrientedBitmap(
        context: Context,
        uri: Uri,
        reqWidth: Int,
        reqHeight: Int
    ): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while ((bounds.outWidth / sample) > reqWidth * 2 && (bounds.outHeight / sample) > reqHeight * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null

            val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL

            val rot = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (rot == 0f) {
                raw
            } else {
                val m = Matrix().apply { postRotate(rot) }
                val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                if (rotated !== raw) raw.recycle()
                rotated
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun saveJpegToGallery(
        context: Context,
        bitmap: Bitmap,
        fileName: String
    ): CollageExportState {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/SmartPhoto Collages")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return saveFallbackCache(context, bitmap, fileName)

            var bytesWritten = 0L
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
                out.flush()
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)

            resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                bytesWritten = afd.length.coerceAtLeast(0L)
            }
            CollageExportState.Completed(
                contentUri = uri.toString(),
                fileName = fileName,
                fileSizeBytes = bytesWritten
            )
        } else {
            saveFallbackCache(context, bitmap, fileName)
        }
    }

    private fun saveFallbackCache(
        context: Context,
        bitmap: Bitmap,
        fileName: String
    ): CollageExportState {
        val dir = File(context.cacheDir, "collages").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
            out.flush()
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return CollageExportState.Completed(
            contentUri = uri.toString(),
            fileName = fileName,
            fileSizeBytes = file.length()
        )
    }

    fun buildShareCollageIntent(context: Context, contentUri: String): Intent {
        val parsed = Uri.parse(contentUri)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, parsed)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(shareIntent, "Share Collage")
    }
}
