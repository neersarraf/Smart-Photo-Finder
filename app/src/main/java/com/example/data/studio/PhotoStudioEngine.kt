package com.example.data.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import com.example.data.ai.BitmapSafeDecoder
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 100% On-Device Pro Photo Studio Engine (Galaxy S26 / iPhone 17 class):
 * - Bundled offline ML Kit Selfie Subject Segmentation + interactive Focus Tap
 * - Creamy multi-pass DSLR optical Portrait Bokeh (f/1.4 - f/16) with Studio Light & B&W Backdrop
 * - Histogram-driven One-Tap AI Remaster & Smart HDR tone mapping
 * - Flagship Photographic Styles + fused Pro Light/Color/Detail sliders
 * - Zero-permission MediaStore HD copy exporter (keeps original photo untouched)
 */
class PhotoStudioEngine {

    private val segmenter: Segmenter by lazy {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
        Segmentation.getClient(options)
    }

    suspend fun loadPreviewBitmap(
        context: Context,
        uri: Uri,
        maxDimension: Int = 1080
    ): Bitmap? = withContext(Dispatchers.IO) {
        BitmapSafeDecoder.decodeDownscaled(context, uri, maxDimension)
    }

    suspend fun computeSubjectMask(bitmap: Bitmap): SubjectMaskData? = withContext(Dispatchers.Default) {
        try {
            val input = InputImage.fromBitmap(bitmap, 0)
            val mask = Tasks.await(segmenter.process(input))
            val width = mask.width
            val height = mask.height
            if (width <= 0 || height <= 0) return@withContext null

            val buffer = mask.buffer
            buffer.rewind()
            val total = width * height
            val raw = FloatArray(total)
            var strongCount = 0
            for (i in 0 until total) {
                val conf = buffer.float.coerceIn(0f, 1f)
                raw[i] = conf
                if (conf >= 0.55f) strongCount++
            }

            // Gentle 1-pass separable smooth on mask confidences to eliminate jagged hair edges
            val smoothed = smoothMaskBuffer(raw, width, height, radius = 2)
            val coverage = strongCount.toFloat() / total.toFloat().coerceAtLeast(1f)
            val hasStrongSubject = coverage in 0.02f..0.95f

            SubjectMaskData(
                width = width,
                height = height,
                confidences = smoothed,
                hasStrongSubject = hasStrongSubject,
                subjectCoverageRatio = coverage
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun analyzeForRemaster(bitmap: Bitmap): AutoRemasterMetrics {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) {
            return AutoRemasterMetrics(0.08f, 0.24f, -0.18f, 0.18f, 0.03f, 0.22f, 0.22f, 0.16f)
        }

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val hist = IntArray(256)
        var rSum = 0.0
        var gSum = 0.0
        var bSum = 0.0
        var satSum = 0.0
        var samples = 0

        val step = max(1, (w * h) / 24_000)
        var idx = 0
        while (idx < pixels.size) {
            val c = pixels[idx]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = ((0.299f * r + 0.587f * g + 0.114f * b).roundToInt()).coerceIn(0, 255)
            hist[lum]++
            rSum += r
            gSum += g
            bSum += b
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            if (maxC > 0) satSum += (maxC - minC).toDouble() / maxC.toDouble()
            samples++
            idx += step
        }

        if (samples == 0) {
            return AutoRemasterMetrics(0.08f, 0.24f, -0.18f, 0.18f, 0.03f, 0.22f, 0.22f, 0.16f)
        }

        val p04 = percentileFromHistogram(hist, samples, 0.04f)
        val p50 = percentileFromHistogram(hist, samples, 0.50f)
        val p96 = percentileFromHistogram(hist, samples, 0.96f)
        val dynamicRange = (p96 - p04).coerceAtLeast(1)

        // Exposure correction toward bright flagship median (~124)
        val exposureBoost = ((122f - p50) / 145f).coerceIn(-0.18f, 0.34f)
        // Smart HDR shadow lift when shadows are crushed
        val shadowLift = when {
            p04 < 28 -> 0.44f
            p04 < 48 -> 0.30f
            else -> 0.18f
        }
        // Highlight recovery when bright regions clip
        val highlightRecover = when {
            p96 > 240 -> -0.34f
            p96 > 218 -> -0.22f
            else -> -0.12f
        }
        // Contrast punch for hazy / flat shots
        val contrastBoost = ((215f - dynamicRange) / 210f).coerceIn(0.14f, 0.36f)

        // Gentle white-balance neutralization (avoid over-correcting warm sunsets)
        val avgR = (rSum / samples).toFloat()
        val avgB = (bSum / samples).toFloat()
        val wbDiff = (avgB - avgR) / 180f
        val warmthShift = (wbDiff * 0.42f).coerceIn(-0.16f, 0.18f)

        val avgSat = (satSum / samples).toFloat()
        val vibranceBoost = ((0.44f - avgSat) * 0.85f).coerceIn(0.16f, 0.38f)

        return AutoRemasterMetrics(
            exposureBoost = exposureBoost,
            shadowLift = shadowLift,
            highlightRecover = highlightRecover,
            contrastBoost = contrastBoost,
            warmthShift = warmthShift,
            vibranceBoost = vibranceBoost,
            clarityBoost = 0.24f,
            sharpnessBoost = 0.20f
        )
    }

    /**
     * Generates fast small preview thumbnails for every Photographic Style preset on the current photo.
     */
    suspend fun generateStyleThumbnails(
        source: Bitmap
    ): Map<PhotographicStyle, Bitmap> = withContext(Dispatchers.Default) {
        val thumbDim = 136
        val longest = max(source.width, source.height).coerceAtLeast(1)
        val scale = thumbDim.toFloat() / longest.toFloat()
        val tw = (source.width * scale).roundToInt().coerceAtLeast(24)
        val th = (source.height * scale).roundToInt().coerceAtLeast(24)
        val tiny = Bitmap.createScaledBitmap(source, tw, th, true)
        val result = linkedMapOf<PhotographicStyle, Bitmap>()
        for (style in PhotographicStyle.entries) {
            result[style] = if (style == PhotographicStyle.ORIGINAL) {
                tiny.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                renderEditedBitmap(
                    source = tiny,
                    mask = null,
                    autoMetrics = null,
                    state = PhotoEditState(style = style, styleIntensity = 0.90f)
                )
            }
        }
        if (tiny !== source) tiny.recycle()
        result
    }

    /**
     * Renders the complete studio pipeline synchronously on a background thread.
     * Safe for both 1080px live interactive previews and 3072px full-HD exports.
     */
    fun renderEditedBitmap(
        source: Bitmap,
        mask: SubjectMaskData?,
        autoMetrics: AutoRemasterMetrics?,
        state: PhotoEditState
    ): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return source.copy(Bitmap.Config.ARGB_8888, false)

        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        // 1. Pro Portrait Bokeh Blur pass (f/1.4 - f/16) with AI Subject Mask + Focus Tap
        if (state.portraitBlurEnabled) {
            applyPortraitBokehPass(
                pixels = pixels,
                width = w,
                height = h,
                mask = mask,
                state = state
            )
        }

        // 2. Combine AI Remaster + Smart HDR + Photographic Style + Pro Sliders into fused params
        val remasterW = if (state.remasterEnabled) state.remasterIntensity.coerceIn(0f, 1f) else 0f
        val styleW = if (state.style != PhotographicStyle.ORIGINAL) state.styleIntensity.coerceIn(0f, 1f) else 0f
        val hdrW = state.smartHdr.coerceIn(0f, 1f)

        val effExposure = (
            state.exposure +
                (autoMetrics?.exposureBoost ?: 0f) * remasterW +
                state.style.exposure * styleW +
                hdrW * 0.05f
            ).coerceIn(-1.2f, 1.2f)

        val effShadows = (
            state.shadows +
                (autoMetrics?.shadowLift ?: 0f) * remasterW +
                state.style.shadows * styleW +
                hdrW * 0.52f
            ).coerceIn(-1.0f, 1.25f)

        val effHighlights = (
            state.highlights +
                (autoMetrics?.highlightRecover ?: 0f) * remasterW +
                state.style.highlights * styleW -
                hdrW * 0.46f
            ).coerceIn(-1.2f, 1.0f)

        val effContrast = (
            state.contrast +
                (autoMetrics?.contrastBoost ?: 0f) * remasterW +
                state.style.contrast * styleW +
                hdrW * 0.18f
            ).coerceIn(-0.85f, 1.15f)

        val effBlackPoint = (
            state.blackPoint +
                state.style.blackPoint * styleW
            ).coerceIn(-0.6f, 0.8f)

        val effVibrance = (
            state.vibrance +
                (autoMetrics?.vibranceBoost ?: 0f) * remasterW +
                state.style.vibrance * styleW +
                hdrW * 0.22f
            ).coerceIn(-1.0f, 1.25f)

        val effSaturation = (
            state.saturation +
                state.style.saturation * styleW
            ).coerceIn(-1.0f, 1.0f)

        val effWarmth = (
            state.warmth +
                (autoMetrics?.warmthShift ?: 0f) * remasterW +
                state.style.warmth * styleW
            ).coerceIn(-1.0f, 1.0f)

        val effTint = (
            state.tint +
                state.style.tint * styleW
            ).coerceIn(-1.0f, 1.0f)

        val effClarity = (
            state.clarity +
                (autoMetrics?.clarityBoost ?: 0f) * remasterW +
                state.style.clarity * styleW +
                hdrW * 0.18f
            ).coerceIn(0f, 1.15f)

        val effSharpness = (
            state.sharpness +
                (autoMetrics?.sharpnessBoost ?: 0f) * remasterW
            ).coerceIn(0f, 1.15f)

        val effVignette = (
            state.vignette +
                state.style.vignette * styleW
            ).coerceIn(0f, 1.0f)

        val monochromeBlend = if (state.style.monochrome) styleW else 0f

        val needsTonePass = abs(effExposure) > 0.005f ||
            abs(effShadows) > 0.005f ||
            abs(effHighlights) > 0.005f ||
            abs(effContrast) > 0.005f ||
            abs(effBlackPoint) > 0.005f ||
            abs(effVibrance) > 0.005f ||
            abs(effSaturation) > 0.005f ||
            abs(effWarmth) > 0.005f ||
            abs(effTint) > 0.005f ||
            effVignette > 0.005f ||
            monochromeBlend > 0.005f

        if (needsTonePass) {
            applyToneAndColorPass(
                pixels = pixels,
                width = w,
                height = h,
                exposure = effExposure,
                shadows = effShadows,
                highlights = effHighlights,
                contrast = effContrast,
                blackPoint = effBlackPoint,
                vibrance = effVibrance,
                saturation = effSaturation,
                warmth = effWarmth,
                tint = effTint,
                vignette = effVignette,
                monochromeBlend = monochromeBlend
            )
        }

        // 3. Flagship micro-contrast clarity + crisp unsharp mask pass
        if (effClarity > 0.02f || effSharpness > 0.02f) {
            applyClarityAndSharpnessPass(
                pixels = pixels,
                width = w,
                height = h,
                clarity = effClarity,
                sharpness = effSharpness
            )
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        val afterGeo = if (state.hasGeometryEdits()) applyGeometryTransform(out, state) else out
        if (!state.hasFrameOrStamp()) return afterGeo
        return applyFrameAndStamp(afterGeo, state)
    }

    private fun applyFrameAndStamp(input: Bitmap, state: PhotoEditState): Bitmap {
        val imgW = input.width
        val imgH = input.height
        val minSide = min(imgW, imgH).toFloat().coerceAtLeast(100f)

        val sidePad: Int
        val topPad: Int
        val bottomPad: Int
        val bgColor: Int
        val innerBorderColor: Int

        when (state.frameStyle) {
            PhotoFrameStyle.NONE -> {
                sidePad = 0
                topPad = 0
                bottomPad = 0
                bgColor = android.graphics.Color.TRANSPARENT
                innerBorderColor = android.graphics.Color.TRANSPARENT
            }
            PhotoFrameStyle.WHITE_MAT -> {
                val p = (minSide * 0.055f).roundToInt().coerceAtLeast(12)
                sidePad = p
                topPad = p
                bottomPad = p
                bgColor = android.graphics.Color.rgb(250, 250, 252)
                innerBorderColor = android.graphics.Color.argb(38, 20, 24, 34)
            }
            PhotoFrameStyle.CINEMA_DARK -> {
                val p = (minSide * 0.058f).roundToInt().coerceAtLeast(12)
                sidePad = p
                topPad = p
                bottomPad = p
                bgColor = android.graphics.Color.rgb(12, 14, 20)
                innerBorderColor = android.graphics.Color.argb(125, 233, 180, 90)
            }
            PhotoFrameStyle.POLAROID_INSTANT -> {
                val p = (minSide * 0.052f).roundToInt().coerceAtLeast(12)
                sidePad = p
                topPad = p
                bottomPad = (minSide * 0.165f).roundToInt().coerceAtLeast(36)
                bgColor = android.graphics.Color.rgb(249, 246, 239)
                innerBorderColor = android.graphics.Color.argb(42, 40, 34, 26)
            }
        }

        val finalW = imgW + sidePad * 2
        val finalH = imgH + topPad + bottomPad
        val framed = Bitmap.createBitmap(finalW, finalH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(framed)

        if (state.frameStyle != PhotoFrameStyle.NONE) {
            canvas.drawColor(bgColor)
        }
        canvas.drawBitmap(input, sidePad.toFloat(), topPad.toFloat(), null)
        if (framed !== input) {
            input.recycle()
        }

        if (state.frameStyle != PhotoFrameStyle.NONE) {
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1.5f, minSide * 0.0025f)
                color = innerBorderColor
            }
            canvas.drawRect(
                sidePad.toFloat(),
                topPad.toFloat(),
                (sidePad + imgW).toFloat(),
                (topPad + imgH).toFloat(),
                borderPaint
            )
        }

        val datePart = if (state.showDateStamp) state.dateStampText.trim() else ""
        val customPart = state.customWatermark.trim()
        val combinedStamp = listOf(customPart, datePart).filter { it.isNotEmpty() }.joinToString("  ·  ")
        if (combinedStamp.isEmpty()) return framed

        val isPolaroidChin = state.frameStyle == PhotoFrameStyle.POLAROID_INSTANT
        val textSizePx = (minSide * if (isPolaroidChin) 0.036f else 0.033f).coerceIn(18f, 96f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = textSizePx
            letterSpacing = if (state.stampWarmAmber && !isPolaroidChin) 0.10f else 0.04f
            typeface = when {
                isPolaroidChin -> android.graphics.Typeface.create(
                    android.graphics.Typeface.SERIF,
                    android.graphics.Typeface.ITALIC
                )
                state.stampWarmAmber -> android.graphics.Typeface.create(
                    android.graphics.Typeface.MONOSPACE,
                    android.graphics.Typeface.BOLD
                )
                else -> android.graphics.Typeface.create(
                    android.graphics.Typeface.SANS_SERIF,
                    android.graphics.Typeface.BOLD
                )
            }
            color = when {
                isPolaroidChin -> android.graphics.Color.rgb(34, 30, 26)
                state.stampWarmAmber -> android.graphics.Color.rgb(255, 166, 62)
                else -> android.graphics.Color.argb(238, 255, 255, 255)
            }
            if (!isPolaroidChin) {
                setShadowLayer(
                    max(4f, textSizePx * 0.28f),
                    0f,
                    max(2f, textSizePx * 0.08f),
                    if (state.stampWarmAmber) android.graphics.Color.argb(190, 255, 90, 10) else android.graphics.Color.argb(190, 0, 0, 0)
                )
            }
            textAlign = when (state.stampPosition) {
                StampPosition.BOTTOM_LEFT -> Paint.Align.LEFT
                StampPosition.BOTTOM_CENTER -> Paint.Align.CENTER
                StampPosition.BOTTOM_RIGHT -> Paint.Align.RIGHT
            }
        }

        val insetX = max(24f, minSide * 0.042f)
        val drawX = when (state.stampPosition) {
            StampPosition.BOTTOM_LEFT -> sidePad + insetX
            StampPosition.BOTTOM_CENTER -> finalW * 0.5f
            StampPosition.BOTTOM_RIGHT -> (sidePad + imgW) - insetX
        }
        val drawY = if (isPolaroidChin) {
            (topPad + imgH) + bottomPad * 0.56f + textSizePx * 0.24f
        } else {
            (topPad + imgH) - max(22f, minSide * 0.04f)
        }
        canvas.drawText(combinedStamp.take(44), drawX, drawY, paint)
        return framed
    }

    private fun applyGeometryTransform(input: Bitmap, state: PhotoEditState): Bitmap {
        var current = input

        // 1. Quarter-turn rotation (90° steps) + Horizontal / Vertical flip
        val turns = ((state.rotationQuarterTurns % 4) + 4) % 4
        if (turns != 0 || state.flipHorizontal || state.flipVertical) {
            val matrix = Matrix()
            if (turns != 0) {
                matrix.postRotate(turns * 90f)
            }
            val sx = if (state.flipHorizontal) -1f else 1f
            val sy = if (state.flipVertical) -1f else 1f
            if (sx != 1f || sy != 1f) {
                matrix.postScale(sx, sy)
            }
            val transformed = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
            if (transformed !== current) {
                current.recycle()
                current = transformed
            }
        }

        // 2. Fine Straighten (-45°..+45°) with exact inscribed auto-zoom (zero black corners)
        if (abs(state.straightenDegrees) > 0.2f) {
            val cw = current.width
            val ch = current.height
            val rad = Math.toRadians(abs(state.straightenDegrees).toDouble())
            val cosA = kotlin.math.cos(rad).toFloat()
            val sinA = kotlin.math.sin(rad).toFloat()
            val aspectMax = max(cw.toFloat() / ch.toFloat(), ch.toFloat() / cw.toFloat())
            val autoScale = (cosA + sinA * aspectMax).coerceAtLeast(1f)

            val straightened = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(straightened)
            val m = Matrix().apply {
                postTranslate(-cw * 0.5f, -ch * 0.5f)
                postRotate(state.straightenDegrees)
                postScale(autoScale, autoScale)
                postTranslate(cw * 0.5f, ch * 0.5f)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(current, m, paint)
            current.recycle()
            current = straightened
        }

        // 3. Aspect Ratio Center Crop
        val targetRatio = state.cropAspect.ratio
        if (targetRatio != null && current.width > 1 && current.height > 1) {
            val cw = current.width
            val ch = current.height
            val currentRatio = cw.toFloat() / ch.toFloat()
            if (abs(currentRatio - targetRatio) > 0.015f) {
                val cropW: Int
                val cropH: Int
                if (currentRatio > targetRatio) {
                    cropH = ch
                    cropW = (ch * targetRatio).roundToInt().coerceIn(1, cw)
                } else {
                    cropW = cw
                    cropH = (cw / targetRatio).roundToInt().coerceIn(1, ch)
                }
                val left = ((cw - cropW) / 2).coerceAtLeast(0)
                val top = ((ch - cropH) / 2).coerceAtLeast(0)
                val cropped = Bitmap.createBitmap(current, left, top, cropW, cropH)
                if (cropped !== current) {
                    current.recycle()
                    current = cropped
                }
            }
        }

        return current
    }

    /**
     * Re-renders edits on a full-HD decode (up to 3072px) and saves a brand-new JPEG copy
     * into Pictures/SmartPhoto Studio using zero-permission MediaStore APIs.
     * The original photo is never modified.
     */
    suspend fun saveEditedHdCopy(
        context: Context,
        sourceUri: Uri,
        originalFileName: String,
        state: PhotoEditState
    ): SavedStudioPhoto? = withContext(Dispatchers.IO) {
        val hdSource = BitmapSafeDecoder.decodeDownscaled(context, sourceUri, maxDimension = 3072)
            ?: return@withContext null

        var rendered: Bitmap? = null
        try {
            val mask = if (state.portraitBlurEnabled) {
                computeSubjectMask(hdSource)
            } else {
                null
            }
            val autoMetrics = if (state.remasterEnabled) {
                analyzeForRemaster(hdSource)
            } else {
                null
            }

            rendered = renderEditedBitmap(
                source = hdSource,
                mask = mask,
                autoMetrics = autoMetrics,
                state = state
            )

            val baseName = originalFileName
                .substringBeforeLast('.')
                .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                .take(40)
                .ifBlank { "Photo" }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val displayName = "${baseName}_Studio_${stamp}.jpg"

            val savedUri = writeJpegToGallery(context, rendered, displayName)
                ?: return@withContext null

            val fileSize = queryFileSize(context, savedUri)
            SavedStudioPhoto(
                uriString = savedUri.toString(),
                displayName = displayName,
                width = rendered.width,
                height = rendered.height,
                fileSizeBytes = fileSize
            )
        } catch (_: Throwable) {
            null
        } finally {
            if (rendered != null && rendered !== hdSource) {
                rendered.recycle()
            }
            hdSource.recycle()
        }
    }

    private fun applyPortraitBokehPass(
        pixels: IntArray,
        width: Int,
        height: Int,
        mask: SubjectMaskData?,
        state: PhotoEditState
    ) {
        // Map DSLR aperture (f/1.4 deepest blur -> f/16 sharpest) smoothly to blur radius
        val apertureNorm = ((16f - state.apertureFStop.coerceIn(1.4f, 16f)) / (16f - 1.4f))
            .coerceIn(0f, 1f)
            .pow(1.40f)

        val longest = max(width, height).toFloat()
        // Half-resolution bokeh buffer makes large optical blurs 4x faster and creamier
        val scaleDown = if (longest > 420f) 0.5f else 1f
        val bw = (width * scaleDown).roundToInt().coerceAtLeast(16)
        val bh = (height * scaleDown).roundToInt().coerceAtLeast(16)

        val blurRadius = (apertureNorm * (max(bw, bh) * 0.042f)).roundToInt().coerceIn(0, 44)
        if (blurRadius < 1 && state.bokehStyle == BokehStyle.NATURAL) return

        // Downsample source into bokeh buffer with subtle specular bokeh highlight bloom
        val bokehPixels = IntArray(bw * bh)
        val scaleX = width.toFloat() / bw.toFloat()
        val scaleY = height.toFloat() / bh.toFloat()
        val specularBoost = 0.14f * apertureNorm

        for (y in 0 until bh) {
            val sy = (y * scaleY).toInt().coerceIn(0, height - 1)
            val srcRow = sy * width
            val dstRow = y * bw
            for (x in 0 until bw) {
                val sx = (x * scaleX).toInt().coerceIn(0, width - 1)
                val c = pixels[srcRow + sx]
                var r = (c shr 16) and 0xFF
                var g = (c shr 8) and 0xFF
                var b = c and 0xFF
                val lum = (r * 77 + g * 150 + b * 29) shr 8
                if (lum > 215 && specularBoost > 0.01f) {
                    val lift = ((lum - 215) * specularBoost * 2.1f).toInt()
                    r = (r + lift).coerceAtMost(255)
                    g = (g + lift).coerceAtMost(255)
                    b = (b + lift).coerceAtMost(255)
                }
                bokehPixels[dstRow + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        if (blurRadius >= 1) {
            // 3-pass separable box blur approximates creamy Gaussian optical bokeh in O(N) time
            val passRadius1 = (blurRadius * 0.85f).roundToInt().coerceAtLeast(1)
            val passRadius2 = (blurRadius * 0.65f).roundToInt().coerceAtLeast(1)
            val passRadius3 = (blurRadius * 0.45f).roundToInt().coerceAtLeast(1)
            val temp = IntArray(bw * bh)
            separableBoxBlur(bokehPixels, temp, bw, bh, passRadius1)
            separableBoxBlur(bokehPixels, temp, bw, bh, passRadius2)
            separableBoxBlur(bokehPixels, temp, bw, bh, passRadius3)
        }

        // Determine whether tap focus targets the AI subject or shifts focus to another plane/object
        val focusPoint: Offset? = state.focusPoint
        val useAiMask = mask != null && mask.hasStrongSubject
        val tapOnAiSubject = if (focusPoint != null && useAiMask && mask != null) {
            sampleMaskBilinear(mask, focusPoint.x, focusPoint.y) >= 0.42f
        } else {
            false
        }

        // Feathering threshold curve controlled by edgeSoftness
        val softness = state.edgeSoftness.coerceIn(0f, 1f)
        val lowEdge = (0.42f - softness * 0.24f).coerceIn(0.10f, 0.45f)
        val highEdge = (0.62f + softness * 0.26f).coerceIn(0.55f, 0.94f)
        val edgeSpan = (highEdge - lowEdge).coerceAtLeast(0.05f)

        val invW = 1f / width.toFloat().coerceAtLeast(1f)
        val invH = 1f / height.toFloat().coerceAtLeast(1f)
        val aspect = width.toFloat() / height.toFloat().coerceAtLeast(1f)

        // For radial tap-to-focus on non-subject / background object
        val focusCx = focusPoint?.x ?: 0.5f
        val focusCy = focusPoint?.y ?: 0.46f
        val focusCoreRadius = 0.17f + (1f - apertureNorm) * 0.08f
        val focusFeatherSpan = 0.18f + softness * 0.16f

        val bokehStyle = state.bokehStyle
        val studioDimFactor = 1f - 0.25f * apertureNorm
        val subjectKeyLift = 1f + 0.06f * apertureNorm

        for (y in 0 until height) {
            val ny = y * invH
            val rowOffset = y * width
            val byFloat = ny * (bh - 1)
            val by0 = byFloat.toInt().coerceIn(0, bh - 1)
            val by1 = (by0 + 1).coerceAtMost(bh - 1)
            val fy = byFloat - by0
            val bRow0 = by0 * bw
            val bRow1 = by1 * bw

            for (x in 0 until width) {
                val nx = x * invW

                val sharpAlpha: Float = when {
                    useAiMask && mask != null && (focusPoint == null || tapOnAiSubject) -> {
                        val conf = sampleMaskBilinear(mask, nx, ny)
                        val t = ((conf - lowEdge) / edgeSpan).coerceIn(0f, 1f)
                        t * t * (3f - 2f * t) // smoothstep feathering
                    }
                    else -> {
                        // Radial optical depth-of-field zone centered on user's tapped point (or center)
                        val dx = (nx - focusCx) * aspect
                        val dy = (ny - focusCy)
                        val dist = hypot(dx, dy)
                        val t = (1f - ((dist - focusCoreRadius) / focusFeatherSpan)).coerceIn(0f, 1f)
                        val radialSharp = t * t * (3f - 2f * t)
                        if (useAiMask && mask != null && focusPoint != null) {
                            // If user explicitly tapped the background behind a person, blur the person softly too
                            radialSharp
                        } else {
                            radialSharp
                        }
                    }
                }

                val idx = rowOffset + x
                val fg = pixels[idx]
                var fgR = ((fg shr 16) and 0xFF).toFloat()
                var fgG = ((fg shr 8) and 0xFF).toFloat()
                var fgB = (fg and 0xFF).toFloat()

                if (sharpAlpha >= 0.995f && bokehStyle != BokehStyle.STUDIO_DIM) {
                    continue
                }

                // Bilinear sample from smooth bokeh buffer
                val bxFloat = nx * (bw - 1)
                val bx0 = bxFloat.toInt().coerceIn(0, bw - 1)
                val bx1 = (bx0 + 1).coerceAtMost(bw - 1)
                val fx = bxFloat - bx0

                val c00 = bokehPixels[bRow0 + bx0]
                val c10 = bokehPixels[bRow0 + bx1]
                val c01 = bokehPixels[bRow1 + bx0]
                val c11 = bokehPixels[bRow1 + bx1]

                val w00 = (1f - fx) * (1f - fy)
                val w10 = fx * (1f - fy)
                val w01 = (1f - fx) * fy
                val w11 = fx * fy

                var bgR = ((c00 shr 16) and 0xFF) * w00 +
                    ((c10 shr 16) and 0xFF) * w10 +
                    ((c01 shr 16) and 0xFF) * w01 +
                    ((c11 shr 16) and 0xFF) * w11
                var bgG = ((c00 shr 8) and 0xFF) * w00 +
                    ((c10 shr 8) and 0xFF) * w10 +
                    ((c01 shr 8) and 0xFF) * w01 +
                    ((c11 shr 8) and 0xFF) * w11
                var bgB = (c00 and 0xFF) * w00 +
                    (c10 and 0xFF) * w10 +
                    (c01 and 0xFF) * w01 +
                    (c11 and 0xFF) * w11

                when (bokehStyle) {
                    BokehStyle.NATURAL -> Unit
                    BokehStyle.STUDIO_DIM -> {
                        bgR *= studioDimFactor
                        bgG *= studioDimFactor
                        bgB *= studioDimFactor
                        fgR = (fgR * subjectKeyLift).coerceAtMost(255f)
                        fgG = (fgG * subjectKeyLift).coerceAtMost(255f)
                        fgB = (fgB * subjectKeyLift).coerceAtMost(255f)
                    }
                    BokehStyle.COLOR_POP -> {
                        val bgGray = 0.299f * bgR + 0.587f * bgG + 0.114f * bgB
                        bgR = bgGray
                        bgG = bgGray
                        bgB = bgGray
                    }
                }

                val invAlpha = 1f - sharpAlpha
                val outR = (fgR * sharpAlpha + bgR * invAlpha).roundToInt().coerceIn(0, 255)
                val outG = (fgG * sharpAlpha + bgG * invAlpha).roundToInt().coerceIn(0, 255)
                val outB = (fgB * sharpAlpha + bgB * invAlpha).roundToInt().coerceIn(0, 255)
                pixels[idx] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }
    }

    private fun applyToneAndColorPass(
        pixels: IntArray,
        width: Int,
        height: Int,
        exposure: Float,
        shadows: Float,
        highlights: Float,
        contrast: Float,
        blackPoint: Float,
        vibrance: Float,
        saturation: Float,
        warmth: Float,
        tint: Float,
        vignette: Float,
        monochromeBlend: Float
    ) {
        // Precompute 256-entry master tone curve LUT (exposure + shadows + highlights + contrast + blackPoint)
        val toneLut = FloatArray(256)
        val expGain = 2f.pow(exposure * 1.15f)
        val contrastSlope = 1f + contrast * 0.72f

        for (i in 0..255) {
            var v = (i / 255f) * expGain
            // Soft highlight roll-off to avoid harsh digital clipping
            if (v > 0.85f) {
                val excess = v - 0.85f
                v = 0.85f + excess / (1f + excess * 1.6f)
            }
            v = v.coerceIn(0f, 1f)

            // Shadow lift / crush weighted toward dark tones
            if (abs(shadows) > 0.005f) {
                val shadowWeight = (1f - v).pow(2.15f)
                v = (v + shadows * 0.34f * shadowWeight).coerceIn(0f, 1f)
            }

            // Highlight recovery / boost weighted toward bright tones
            if (abs(highlights) > 0.005f) {
                val hiWeight = v.pow(2.1f)
                v = (v + highlights * 0.32f * hiWeight).coerceIn(0f, 1f)
            }

            // Black point adjustment
            if (abs(blackPoint) > 0.005f) {
                val bp = blackPoint * 0.14f
                v = ((v - bp) / (1f - bp).coerceAtLeast(0.45f)).coerceIn(0f, 1f)
            }

            // Smooth S-curve contrast around mid-gray (0.5)
            if (abs(contrast) > 0.005f) {
                v = ((v - 0.5f) * contrastSlope + 0.5f).coerceIn(0f, 1f)
            }

            toneLut[i] = v * 255f
        }

        // White balance channel gains
        val rGain = (1f + warmth * 0.18f + tint * 0.07f).coerceIn(0.65f, 1.38f)
        val gGain = (1f - tint * 0.12f).coerceIn(0.70f, 1.30f)
        val bGain = (1f - warmth * 0.18f + tint * 0.07f).coerceIn(0.65f, 1.38f)

        val applyColor = abs(vibrance) > 0.005f ||
            abs(saturation) > 0.005f ||
            abs(warmth) > 0.005f ||
            abs(tint) > 0.005f ||
            monochromeBlend > 0.005f

        val applyVignette = vignette > 0.005f
        val halfW = width * 0.5f
        val halfH = height * 0.5f
        val invHalfW = 1f / halfW.coerceAtLeast(1f)
        val invHalfH = 1f / halfH.coerceAtLeast(1f)

        for (y in 0 until height) {
            val rowOffset = y * width
            val dy = if (applyVignette) (y - halfH) * invHalfH else 0f
            val dy2 = dy * dy

            for (x in 0 until width) {
                val idx = rowOffset + x
                val c = pixels[idx]
                var r = toneLut[(c shr 16) and 0xFF]
                var g = toneLut[(c shr 8) and 0xFF]
                var b = toneLut[c and 0xFF]

                if (applyColor) {
                    r *= rGain
                    g *= gGain
                    b *= bGain

                    val lum = 0.299f * r + 0.587f * g + 0.114f * b

                    // Skin-safe vibrance: boosts muted tones without oversaturating already-vivid skin
                    if (abs(vibrance) > 0.005f) {
                        val maxC = max(r, max(g, b))
                        val minC = min(r, min(g, b))
                        val curSat = if (maxC > 1f) (maxC - minC) / maxC else 0f
                        // Gently dampen vibrance on warm skin hues
                        val skinDamp = if (r > g && g > b && (r - b) > 18f) 0.62f else 1f
                        val vibFactor = 1f + vibrance * 0.72f * (1f - curSat) * skinDamp
                        r = lum + (r - lum) * vibFactor
                        g = lum + (g - lum) * vibFactor
                        b = lum + (b - lum) * vibFactor
                    }

                    if (abs(saturation) > 0.005f) {
                        val satFactor = (1f + saturation).coerceIn(0f, 2.2f)
                        r = lum + (r - lum) * satFactor
                        g = lum + (g - lum) * satFactor
                        b = lum + (b - lum) * satFactor
                    }

                    if (monochromeBlend > 0.005f) {
                        // Dramatic B&W channel mix (richer skies & glowing skin)
                        val bw = 0.34f * r + 0.52f * g + 0.14f * b
                        r = r + (bw - r) * monochromeBlend
                        g = g + (bw - g) * monochromeBlend
                        b = b + (bw - b) * monochromeBlend
                    }
                }

                if (applyVignette) {
                    val dx = (x - halfW) * invHalfW
                    val dist2 = dx * dx + dy2
                    val vigFactor = (1f - vignette * 0.58f * (dist2 * 0.65f)).coerceIn(0.32f, 1f)
                    r *= vigFactor
                    g *= vigFactor
                    b *= vigFactor
                }

                val outR = r.roundToInt().coerceIn(0, 255)
                val outG = g.roundToInt().coerceIn(0, 255)
                val outB = b.roundToInt().coerceIn(0, 255)
                pixels[idx] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }
    }

    /**
     * Fast separable Unsharp Mask + Midtone Clarity pass for flagship S26 / iPhone crispness.
     */
    private fun applyClarityAndSharpnessPass(
        pixels: IntArray,
        width: Int,
        height: Int,
        clarity: Float,
        sharpness: Float
    ) {
        val total = width * height
        val blurred = pixels.copyOf()
        val temp = IntArray(total)
        val radius = if (clarity > sharpness) 4 else 1
        separableBoxBlur(blurred, temp, width, height, radius)

        val amount = (clarity * 0.42f + sharpness * 0.58f).coerceIn(0f, 0.95f)
        for (i in 0 until total) {
            val orig = pixels[i]
            val blur = blurred[i]
            val or = (orig shr 16) and 0xFF
            val og = (orig shr 8) and 0xFF
            val ob = orig and 0xFF
            val br = (blur shr 16) and 0xFF
            val bg = (blur shr 8) and 0xFF
            val bb = blur and 0xFF

            val dr = or - br
            val dg = og - bg
            val db = ob - bb

            // Threshold tiny sensor noise so smooth skies stay clean
            val nr = if (abs(dr) > 3) (or + (dr * amount).toInt()).coerceIn(0, 255) else or
            val ng = if (abs(dg) > 3) (og + (dg * amount).toInt()).coerceIn(0, 255) else og
            val nb = if (abs(db) > 3) (ob + (db * amount).toInt()).coerceIn(0, 255) else ob
            pixels[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
    }

    /**
     * O(N) sliding-window separable box blur (horizontal + vertical) on packed ARGB_8888 pixels.
     */
    private fun separableBoxBlur(
        pixels: IntArray,
        temp: IntArray,
        width: Int,
        height: Int,
        radius: Int
    ) {
        if (radius <= 0 || width <= 1 || height <= 1) return
        val r = radius.coerceAtMost(min(width, height) - 1)
        val div = (r * 2 + 1)

        // Horizontal pass: pixels -> temp
        for (y in 0 until height) {
            val row = y * width
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (k in -r..r) {
                val c = pixels[row + k.coerceIn(0, width - 1)]
                rSum += (c shr 16) and 0xFF
                gSum += (c shr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (x in 0 until width) {
                temp[row + x] = (0xFF shl 24) or
                    ((rSum / div) shl 16) or
                    ((gSum / div) shl 8) or
                    (bSum / div)
                val outC = pixels[row + (x - r).coerceAtLeast(0)]
                val inC = pixels[row + (x + r + 1).coerceAtMost(width - 1)]
                rSum += ((inC shr 16) and 0xFF) - ((outC shr 16) and 0xFF)
                gSum += ((inC shr 8) and 0xFF) - ((outC shr 8) and 0xFF)
                bSum += (inC and 0xFF) - (outC and 0xFF)
            }
        }

        // Vertical pass: temp -> pixels
        for (x in 0 until width) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (k in -r..r) {
                val c = temp[k.coerceIn(0, height - 1) * width + x]
                rSum += (c shr 16) and 0xFF
                gSum += (c shr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (y in 0 until height) {
                pixels[y * width + x] = (0xFF shl 24) or
                    ((rSum / div) shl 16) or
                    ((gSum / div) shl 8) or
                    (bSum / div)
                val outC = temp[(y - r).coerceAtLeast(0) * width + x]
                val inC = temp[(y + r + 1).coerceAtMost(height - 1) * width + x]
                rSum += ((inC shr 16) and 0xFF) - ((outC shr 16) and 0xFF)
                gSum += ((inC shr 8) and 0xFF) - ((outC shr 8) and 0xFF)
                bSum += (inC and 0xFF) - (outC and 0xFF)
            }
        }
    }

    private fun smoothMaskBuffer(
        src: FloatArray,
        width: Int,
        height: Int,
        radius: Int
    ): FloatArray {
        val temp = FloatArray(src.size)
        val out = FloatArray(src.size)
        val div = (radius * 2 + 1).toFloat()

        for (y in 0 until height) {
            val row = y * width
            var sum = 0f
            for (k in -radius..radius) {
                sum += src[row + k.coerceIn(0, width - 1)]
            }
            for (x in 0 until width) {
                temp[row + x] = sum / div
                sum += src[row + (x + radius + 1).coerceAtMost(width - 1)] -
                    src[row + (x - radius).coerceAtLeast(0)]
            }
        }
        for (x in 0 until width) {
            var sum = 0f
            for (k in -radius..radius) {
                sum += temp[k.coerceIn(0, height - 1) * width + x]
            }
            for (y in 0 until height) {
                out[y * width + x] = (sum / div).coerceIn(0f, 1f)
                sum += temp[(y + radius + 1).coerceAtMost(height - 1) * width + x] -
                    temp[(y - radius).coerceAtLeast(0) * width + x]
            }
        }
        return out
    }

    private fun sampleMaskBilinear(mask: SubjectMaskData, nx: Float, ny: Float): Float {
        val mx = (nx.coerceIn(0f, 1f) * (mask.width - 1))
        val my = (ny.coerceIn(0f, 1f) * (mask.height - 1))
        val x0 = mx.toInt().coerceIn(0, mask.width - 1)
        val y0 = my.toInt().coerceIn(0, mask.height - 1)
        val x1 = (x0 + 1).coerceAtMost(mask.width - 1)
        val y1 = (y0 + 1).coerceAtMost(mask.height - 1)
        val fx = mx - x0
        val fy = my - y0

        val row0 = y0 * mask.width
        val row1 = y1 * mask.width
        val c00 = mask.confidences[row0 + x0]
        val c10 = mask.confidences[row0 + x1]
        val c01 = mask.confidences[row1 + x0]
        val c11 = mask.confidences[row1 + x1]

        return c00 * (1f - fx) * (1f - fy) +
            c10 * fx * (1f - fy) +
            c01 * (1f - fx) * fy +
            c11 * fx * fy
    }

    private fun percentileFromHistogram(hist: IntArray, total: Int, fraction: Float): Int {
        val target = (total * fraction).toInt()
        var acc = 0
        for (i in 0..255) {
            acc += hist[i]
            if (acc >= target) return i
        }
        return 255
    }

    private fun writeJpegToGallery(
        context: Context,
        bitmap: Bitmap,
        displayName: String
    ): Uri? {
        val resolver = context.contentResolver
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/SmartPhoto Studio"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 96, out)) {
                        throw IllegalStateException("JPEG compress failed")
                    }
                } ?: throw IllegalStateException("Unable to open output stream")

                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                uri
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                null
            }
        } else {
            val picturesDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "SmartPhoto Studio"
            ).apply { mkdirs() }
            val outFile = File(picturesDir, displayName)
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 96, fos)
            }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                @Suppress("DEPRECATION")
                put(MediaStore.Images.Media.DATA, outFile.absolutePath)
            }
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: Uri.fromFile(outFile)
        }
    }

    private fun queryFileSize(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                afd.length.coerceAtLeast(0L)
            } ?: 0L
        } catch (_: Throwable) {
            0L
        }
    }

    fun close() {
        try {
            segmenter.close()
        } catch (_: Throwable) {
        }
    }
}
