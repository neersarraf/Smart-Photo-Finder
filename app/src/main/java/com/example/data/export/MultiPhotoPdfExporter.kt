package com.example.data.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.example.data.local.IndexedPhotoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/**
 * Exports 1 or more selected photos (bills, notes, IDs, or family photos) into a crisp A4 multi-page PDF
 * using Android's native PdfDocument API (zero external dependencies) and shares via FileProvider.
 */
object MultiPhotoPdfExporter {

    // Crisp A4 @ ~150 DPI (fast, sharp text on bills/notes, low RAM even for 30+ pages)
    private const val PAGE_WIDTH = 1240
    private const val PAGE_HEIGHT = 1754
    private const val PAGE_MARGIN = 48

    data class PdfExportResult(
        val file: File,
        val shareUri: Uri,
        val pageCount: Int
    )

    suspend fun exportPhotosToPdf(
        context: Context,
        photos: List<IndexedPhotoEntity>,
        titlePrefix: String = "SmartPhoto"
    ): Result<PdfExportResult> = withContext(Dispatchers.IO) {
        if (photos.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No photos selected"))
        }
        val pdfDocument = PdfDocument()
        val bgPaint = Paint().apply { color = Color.WHITE }
        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        var pageIndex = 0

        try {
            for (photo in photos.take(40)) {
                val bitmap = decodeOrientedBitmap(context, Uri.parse(photo.contentUri)) ?: continue
                try {
                    pageIndex++
                    val isLandscape = bitmap.width > bitmap.height * 1.15f
                    val pageW = if (isLandscape) PAGE_HEIGHT else PAGE_WIDTH
                    val pageH = if (isLandscape) PAGE_WIDTH else PAGE_HEIGHT
                    val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, pageIndex).create()
                    val page = pdfDocument.startPage(pageInfo)
                    val canvas: Canvas = page.canvas
                    canvas.drawRect(0f, 0f, pageW.toFloat(), pageH.toFloat(), bgPaint)

                    val availW = (pageW - PAGE_MARGIN * 2).toFloat()
                    val availH = (pageH - PAGE_MARGIN * 2).toFloat()
                    val scale = min(availW / bitmap.width.toFloat(), availH / bitmap.height.toFloat())
                    val drawW = bitmap.width * scale
                    val drawH = bitmap.height * scale
                    val left = (pageW - drawW) / 2f
                    val top = (pageH - drawH) / 2f

                    canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawW, top + drawH), imgPaint)
                    pdfDocument.finishPage(page)
                } finally {
                    bitmap.recycle()
                }
            }

            if (pageIndex == 0) {
                return@withContext Result.failure(IllegalStateException("Could not read selected photos"))
            }

            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            // Keep cache tidy by removing older temporary PDFs
            exportsDir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.drop(4)
                ?.forEach { runCatching { it.delete() } }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val safePrefix = titlePrefix.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24).ifBlank { "SmartPhoto" }
            val outFile = File(exportsDir, "${safePrefix}_${pageIndex}p_$stamp.pdf")

            FileOutputStream(outFile).use { fos ->
                pdfDocument.writeTo(fos)
            }

            val shareUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            Result.success(PdfExportResult(file = outFile, shareUri = shareUri, pageCount = pageIndex))
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { pdfDocument.close() }
        }
    }

    fun launchSharePdfChooser(context: Context, pdfUri: Uri, pageCount: Int) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, pdfUri)
            putExtra(Intent.EXTRA_SUBJECT, "SmartPhoto Export ($pageCount page${if (pageCount == 1) "" else "s"})")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share PDF ($pageCount page${if (pageCount == 1) "" else "s"})").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    private fun decodeOrientedBitmap(context: Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        val maxSide = 1650
        var sampleSize = 1
        while ((boundsOpts.outWidth / sampleSize) > maxSide * 2 || (boundsOpts.outHeight / sampleSize) > maxSide * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
            ?: return null

        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return raw
        }

        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }
}
