package com.example.data.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.example.domain.model.SlideshowConfig
import com.example.domain.model.SlideshowExportState
import com.example.domain.model.SlideshowTransition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Hardware-accelerated on-device MP4 Slideshow Video Exporter.
 * Renders HD photos with ambient blurred backdrops, Ken Burns motion, smooth transitions,
 * and editorial title cards via MediaCodec (H.264) + Surface Canvas, then muxes the
 * downloaded online AAC (.m4a) audio track cleanly via MediaExtractor + MediaMuxer
 * and saves the finished MP4 to Movies/SmartPhoto Movies/.
 */
object SlideshowVideoExporter {

    private const val FPS = 24
    private const val FRAME_DURATION_US = 1_000_000L / FPS
    private const val TRANSITION_SEC = 0.45f
    private const val BIT_RATE = 3_600_000

    private data class PreparedSlide(
        val foreground: Bitmap,
        val blurredBg: Bitmap
    )

    suspend fun exportSlideshow(
        context: Context,
        photoUris: List<String>,
        config: SlideshowConfig,
        onProgress: (Float, String) -> Unit
    ): SlideshowExportState = withContext(Dispatchers.Default) {
        if (photoUris.isEmpty()) {
            return@withContext SlideshowExportState.Error("Add at least 1 photo to create a slideshow")
        }

        val width = (config.aspectRatio.width / 16) * 16
        val height = (config.aspectRatio.height / 16) * 16
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeTitle = config.title.trim()
            .replace(Regex("[^A-Za-z0-9]+"), "_")
            .trim('_')
            .take(28)
            .ifEmpty { "SmartPhoto_Slideshow" }
        val fileName = "${safeTitle}_$stamp.mp4"
        val rawVideoFile = File(exportDir, "raw_$fileName")
        val finalCacheFile = File(exportDir, fileName)

        try {
            // 1. Download/resolve selected online or local audio track first
            val audioFile: File? = if (config.selectedAudio != null) {
                onProgress(0.05f, "Downloading audio track…")
                OnlineAudioSearchService.resolveAudioFile(context, config.selectedAudio)
            } else {
                null
            }

            // 2. Decode slides safely with EXIF rotation & ambient blurred backdrop
            val cappedUris = photoUris.take(30)
            onProgress(0.10f, "Preparing ${cappedUris.size} photos…")
            val slides = ArrayList<PreparedSlide>(cappedUris.size)
            for ((idx, uriStr) in cappedUris.withIndex()) {
                coroutineContext.ensureActive()
                val bmp = decodeOrientedBitmap(context, Uri.parse(uriStr), maxDim = max(width, height))
                if (bmp != null) {
                    val blur = createFastBlurredBackdrop(bmp)
                    slides.add(PreparedSlide(bmp, blur))
                }
                onProgress(0.10f + 0.14f * ((idx + 1).toFloat() / cappedUris.size), "Loading photo ${idx + 1}/${cappedUris.size}…")
            }

            if (slides.isEmpty()) {
                return@withContext SlideshowExportState.Error("Could not decode the selected photos")
            }

            val framesPerSlide = (config.secondsPerSlide.coerceIn(1.2f, 6.0f) * FPS).toInt().coerceAtLeast(24)
            val transitionFrames = if (slides.size > 1) {
                (TRANSITION_SEC * FPS).toInt().coerceIn(6, framesPerSlide / 3)
            } else {
                0
            }
            val totalFrames = slides.size * framesPerSlide
            val totalDurationUs = totalFrames * FRAME_DURATION_US

            try {
                // 3. Encode H.264 video stream onto MediaCodec Surface
                encodeSlidesToVideoOnlyMp4(
                    slides = slides,
                    outputFile = rawVideoFile,
                    width = width,
                    height = height,
                    framesPerSlide = framesPerSlide,
                    transitionFrames = transitionFrames,
                    config = config,
                    onFrameProgress = { doneFrames ->
                        val frac = doneFrames.toFloat() / totalFrames.toFloat()
                        val currentSlide = ((doneFrames / framesPerSlide) + 1).coerceIn(1, slides.size)
                        onProgress(0.24f + frac * 0.60f, "Rendering slide $currentSlide of ${slides.size}…")
                    }
                )
            } finally {
                slides.forEach {
                    runCatching { it.foreground.recycle() }
                    runCatching { it.blurredBg.recycle() }
                }
            }

            // 4. Mux audio track (looped/trimmed to match exact video duration) into final MP4
            var muxedWithAudio = false
            if (audioFile != null && audioFile.exists() && audioFile.length() > 1024L) {
                onProgress(0.86f, "Mixing audio track into video…")
                muxedWithAudio = runCatching {
                    muxVideoAndLoopedAudio(
                        videoFile = rawVideoFile,
                        audioFile = audioFile,
                        outputFile = finalCacheFile,
                        targetDurationUs = totalDurationUs
                    )
                }.getOrDefault(false)
            }

            if (!muxedWithAudio) {
                if (finalCacheFile.exists()) finalCacheFile.delete()
                if (!rawVideoFile.renameTo(finalCacheFile)) {
                    rawVideoFile.copyTo(finalCacheFile, overwrite = true)
                    rawVideoFile.delete()
                }
            } else {
                rawVideoFile.delete()
            }

            if (!finalCacheFile.exists() || finalCacheFile.length() < 1024L) {
                return@withContext SlideshowExportState.Error("Failed to generate MP4 file")
            }

            // 5. Save copy to MediaStore Movies/SmartPhoto Movies so it appears immediately in phone Gallery
            onProgress(0.95f, "Saving HD video to Movies…")
            val mediaStoreUri = saveToMediaStoreMovies(context, finalCacheFile, fileName)
            val shareUri = mediaStoreUri?.toString()
                ?: FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    finalCacheFile
                ).toString()

            onProgress(1.0f, "Video ready!")
            SlideshowExportState.Completed(
                filePath = finalCacheFile.absolutePath,
                contentUri = shareUri,
                fileName = fileName,
                durationSeconds = (totalDurationUs / 1_000_000L).toInt().coerceAtLeast(1),
                fileSizeBytes = finalCacheFile.length()
            )
        } catch (t: Throwable) {
            rawVideoFile.delete()
            SlideshowExportState.Error(t.message ?: "Slideshow export failed")
        }
    }

    private suspend fun encodeSlidesToVideoOnlyMp4(
        slides: List<PreparedSlide>,
        outputFile: File,
        width: Int,
        height: Int,
        framesPerSlide: Int,
        transitionFrames: Int,
        config: SlideshowConfig,
        onFrameProgress: (Int) -> Unit
    ) {
        if (outputFile.exists()) outputFile.delete()

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = encoder.createInputSurface()
        encoder.start()

        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val bufferInfo = MediaCodec.BufferInfo()
        var videoTrackIndex = -1
        var muxerStarted = false
        var outputFrameIndex = 0L

        fun drainEncoder(endOfStream: Boolean) {
            if (endOfStream) {
                encoder.signalEndOfInputStream()
            }
            while (true) {
                val outIndex = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream) break
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIndex >= 0 -> {
                        val encodedData = encoder.getOutputBuffer(outIndex)
                        if (encodedData != null) {
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                bufferInfo.size = 0
                            }
                            if (bufferInfo.size > 0 && muxerStarted) {
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                // Rewrite PTS deterministically so exact FPS & slide durations are guaranteed
                                val fixedInfo = MediaCodec.BufferInfo().apply {
                                    offset = bufferInfo.offset
                                    size = bufferInfo.size
                                    flags = bufferInfo.flags
                                    presentationTimeUs = outputFrameIndex * FRAME_DURATION_US
                                }
                                muxer.writeSampleData(videoTrackIndex, encodedData, fixedInfo)
                                outputFrameIndex++
                            }
                        }
                        encoder.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            break
                        }
                    }
                }
            }
        }

        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val scrimPaint = Paint()
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = min(width, height) * 0.068f
            setShadowLayer(12f, 0f, 3f, Color.argb(180, 0, 0, 0))
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 240, 240, 248)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textSize = min(width, height) * 0.036f
            setShadowLayer(8f, 0f, 2f, Color.argb(160, 0, 0, 0))
        }

        var renderedCount = 0
        try {
            for (slideIdx in slides.indices) {
                val curSlide = slides[slideIdx]
                val nextSlide = if (slideIdx + 1 < slides.size) slides[slideIdx + 1] else null

                for (f in 0 until framesPerSlide) {
                    coroutineContext.ensureActive()
                    val t = f.toFloat() / (framesPerSlide - 1).coerceAtLeast(1).toFloat()
                    val inTransition = nextSlide != null && transitionFrames > 0 && f >= framesPerSlide - transitionFrames
                    val transProgress = if (inTransition) {
                        (f - (framesPerSlide - transitionFrames)).toFloat() / transitionFrames.toFloat()
                    } else {
                        0f
                    }

                    val canvas: Canvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        inputSurface.lockHardwareCanvas()
                    } else {
                        inputSurface.lockCanvas(null)
                    }
                    try {
                        canvas.drawColor(Color.BLACK)
                        when (config.transition) {
                            SlideshowTransition.SLIDE_LEFT -> {
                                if (inTransition && nextSlide != null) {
                                    val eased = smoothStep(transProgress)
                                    val dx = -eased * width
                                    canvas.save()
                                    canvas.translate(dx, 0f)
                                    drawSlideFrame(canvas, curSlide, width, height, t, slideIdx, config.transition, 255, bitmapPaint, scrimPaint)
                                    canvas.restore()

                                    canvas.save()
                                    canvas.translate(dx + width, 0f)
                                    drawSlideFrame(canvas, nextSlide, width, height, 0f, slideIdx + 1, config.transition, 255, bitmapPaint, scrimPaint)
                                    canvas.restore()
                                } else {
                                    drawSlideFrame(canvas, curSlide, width, height, t, slideIdx, config.transition, 255, bitmapPaint, scrimPaint)
                                }
                            }
                            else -> {
                                drawSlideFrame(canvas, curSlide, width, height, t, slideIdx, config.transition, 255, bitmapPaint, scrimPaint)
                                if (inTransition && nextSlide != null) {
                                    val alpha = (smoothStep(transProgress) * 255f).toInt().coerceIn(0, 255)
                                    drawSlideFrame(canvas, nextSlide, width, height, 0f, slideIdx + 1, config.transition, alpha, bitmapPaint, scrimPaint)
                                }
                            }
                        }

                        // Editorial Title Intro Card on Slide 0
                        if (slideIdx == 0 && config.showTitleCard && config.title.isNotBlank()) {
                            val titleAlpha = when {
                                t < 0.16f -> (t / 0.16f)
                                t > 0.78f -> ((1f - t) / 0.22f).coerceIn(0f, 1f)
                                else -> 1f
                            }
                            drawTitleOverlay(canvas, width, height, config.title, config.subtitle, titleAlpha, titlePaint, subtitlePaint)
                        }
                    } finally {
                        inputSurface.unlockCanvasAndPost(canvas)
                    }

                    drainEncoder(endOfStream = false)
                    renderedCount++
                    if (renderedCount % 6 == 0) {
                        onFrameProgress(renderedCount)
                    }
                }
            }
            drainEncoder(endOfStream = true)
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { inputSurface.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }

    private fun drawSlideFrame(
        canvas: Canvas,
        slide: PreparedSlide,
        width: Int,
        height: Int,
        progress: Float,
        slideIndex: Int,
        transition: SlideshowTransition,
        alpha: Int,
        paint: Paint,
        scrimPaint: Paint
    ) {
        if (alpha <= 0) return
        val saveLayer = alpha < 255
        if (saveLayer) {
            canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), alpha)
        }
        try {
            // 1. Ambient blurred full-bleed backdrop so portrait/landscape photos never have ugly black bars
            paint.alpha = 255
            val bgRect = centerCropRect(slide.blurredBg.width, slide.blurredBg.height, width, height)
            canvas.drawBitmap(slide.blurredBg, bgRect, Rect(0, 0, width, height), paint)
            scrimPaint.color = Color.argb(115, 10, 12, 18)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)

            // 2. Sharp foreground photo with motion effect
            val fg = slide.foreground
            val baseScale = min(width.toFloat() / fg.width.toFloat(), height.toFloat() / fg.height.toFloat())
            val aspectDiff = kotlin.math.abs((fg.width.toFloat() / fg.height.toFloat()) - (width.toFloat() / height.toFloat()))
            // Fill frame cleanly when orientation closely matches; otherwise fit nicely with ambient blur behind
            val fillScale = max(width.toFloat() / fg.width.toFloat(), height.toFloat() / fg.height.toFloat())
            val effectiveBaseScale = if (aspectDiff < 0.35f) fillScale else baseScale

            val motionScale: Float
            val panX: Float
            val panY: Float
            val dir = if (slideIndex % 2 == 0) 1f else -1f

            when (transition) {
                SlideshowTransition.KEN_BURNS -> {
                    motionScale = effectiveBaseScale * (1.02f + 0.11f * progress)
                    panX = dir * width * 0.032f * (progress - 0.5f)
                    panY = -dir * height * 0.018f * (progress - 0.5f)
                }
                SlideshowTransition.ZOOM_PULSE -> {
                    val zoom = 1.0f + 0.15f * sin(progress * Math.PI).toFloat()
                    motionScale = effectiveBaseScale * zoom
                    panX = 0f
                    panY = 0f
                }
                SlideshowTransition.SLIDE_LEFT -> {
                    motionScale = effectiveBaseScale * (1.0f + 0.04f * progress)
                    panX = 0f
                    panY = 0f
                }
                SlideshowTransition.CROSSFADE -> {
                    motionScale = effectiveBaseScale * (1.0f + 0.05f * progress)
                    panX = 0f
                    panY = 0f
                }
            }

            val drawW = fg.width * motionScale
            val drawH = fg.height * motionScale
            val left = (width - drawW) / 2f + panX
            val top = (height - drawH) / 2f + panY
            canvas.drawBitmap(fg, null, RectF(left, top, left + drawW, top + drawH), paint)
        } finally {
            if (saveLayer) canvas.restore()
        }
    }

    private fun drawTitleOverlay(
        canvas: Canvas,
        width: Int,
        height: Int,
        title: String,
        subtitle: String,
        alphaFraction: Float,
        titlePaint: Paint,
        subtitlePaint: Paint
    ) {
        val alphaInt = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt()
        if (alphaInt <= 2) return

        val gradTop = height * 0.56f
        val gradPaint = Paint().apply {
            shader = LinearGradient(
                0f, gradTop, 0f, height.toFloat(),
                Color.TRANSPARENT, Color.argb((alphaInt * 0.82f).toInt(), 8, 10, 16),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, gradTop, width.toFloat(), height.toFloat(), gradPaint)

        titlePaint.alpha = alphaInt
        subtitlePaint.alpha = (alphaInt * 0.9f).toInt()

        val displayTitle = if (title.length > 34) title.take(33) + "…" else title
        val baseY = height * 0.84f
        canvas.drawText(displayTitle, width / 2f, baseY, titlePaint)
        if (subtitle.isNotBlank()) {
            val displaySub = if (subtitle.length > 46) subtitle.take(45) + "…" else subtitle
            canvas.drawText(displaySub, width / 2f, baseY + titlePaint.textSize * 0.95f, subtitlePaint)
        }
    }

    /**
     * Muxes the rendered H.264 MP4 video track with an AAC/MP4A audio track from the downloaded
     * online song (.m4a), seamlessly looping audio if the video is longer than 30 seconds.
     */
    private fun muxVideoAndLoopedAudio(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        targetDurationUs: Long
    ): Boolean {
        if (outputFile.exists()) outputFile.delete()

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            var vSrcIdx = -1
            var vFormat: MediaFormat? = null
            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    vSrcIdx = i
                    vFormat = fmt
                    break
                }
            }
            if (vSrcIdx < 0 || vFormat == null) return false

            audioExtractor.setDataSource(audioFile.absolutePath)
            var aSrcIdx = -1
            var aFormat: MediaFormat? = null
            for (i in 0 until audioExtractor.trackCount) {
                val fmt = audioExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime == MediaFormat.MIMETYPE_AUDIO_AAC || mime.startsWith("audio/mp4")) {
                    aSrcIdx = i
                    aFormat = fmt
                    break
                }
            }
            if (aSrcIdx < 0 || aFormat == null) return false

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val vDstIdx = muxer.addTrack(vFormat)
            val aDstIdx = muxer.addTrack(aFormat)
            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocate(512 * 1024)
            val info = MediaCodec.BufferInfo()

            // Copy video samples
            videoExtractor.selectTrack(vSrcIdx)
            var maxVideoPts = targetDurationUs
            while (true) {
                buffer.clear()
                val size = videoExtractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = videoExtractor.sampleTime
                info.flags = mapExtractorFlags(videoExtractor.sampleFlags)
                muxer.writeSampleData(vDstIdx, buffer, info)
                if (info.presentationTimeUs > maxVideoPts) maxVideoPts = info.presentationTimeUs
                videoExtractor.advance()
            }

            // Copy audio samples (loop cleanly if audio is shorter than video!)
            audioExtractor.selectTrack(aSrcIdx)
            var audioOffsetUs = 0L
            var lastWrittenAudioPts = -1L
            val safetyLoopCap = 12
            var loopCount = 0

            while (loopCount < safetyLoopCap) {
                var lastRawPtsInPass = 0L
                var wroteAnyInPass = false
                while (true) {
                    buffer.clear()
                    val size = audioExtractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val rawPts = audioExtractor.sampleTime.coerceAtLeast(0L)
                    val pts = audioOffsetUs + rawPts
                    if (pts > maxVideoPts) {
                        audioOffsetUs = maxVideoPts + 1L
                        break
                    }
                    if (pts > lastWrittenAudioPts) {
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = pts
                        info.flags = mapExtractorFlags(audioExtractor.sampleFlags)
                        muxer.writeSampleData(aDstIdx, buffer, info)
                        lastWrittenAudioPts = pts
                        lastRawPtsInPass = rawPts
                        wroteAnyInPass = true
                    }
                    audioExtractor.advance()
                }
                if (!wroteAnyInPass || lastWrittenAudioPts >= maxVideoPts - 50_000L) break
                audioOffsetUs = lastWrittenAudioPts + 23_220L // ~1 AAC frame gap
                audioExtractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                loopCount++
            }
            return true
        } catch (_: Throwable) {
            runCatching { outputFile.delete() }
            return false
        } finally {
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            if (muxer != null) {
                if (muxerStarted) runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
        }
    }

    private fun mapExtractorFlags(sampleFlags: Int): Int {
        var out = 0
        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            out = out or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        return out
    }

    private fun saveToMediaStoreMovies(context: Context, sourceFile: File, fileName: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/SmartPhoto Movies")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        }.getOrNull()
    }

    private fun decodeOrientedBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

            var sample = 1
            while (boundsOpts.outWidth / sample > maxDim * 1.5f || boundsOpts.outHeight / sample > maxDim * 1.5f) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            val orientation = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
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
            rotated
        }.getOrNull()
    }

    private fun createFastBlurredBackdrop(source: Bitmap): Bitmap {
        val tinyW = 28
        val tinyH = ((source.height.toFloat() / source.width.toFloat()) * tinyW).toInt().coerceIn(16, 48)
        return Bitmap.createScaledBitmap(source, tinyW, tinyH, true)
    }

    private fun centerCropRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
        val srcAspect = srcW.toFloat() / srcH.toFloat()
        val dstAspect = dstW.toFloat() / dstH.toFloat()
        return if (srcAspect > dstAspect) {
            val cropW = (srcH * dstAspect).toInt().coerceIn(1, srcW)
            val left = (srcW - cropW) / 2
            Rect(left, 0, left + cropW, srcH)
        } else {
            val cropH = (srcW / dstAspect).toInt().coerceIn(1, srcH)
            val top = (srcH - cropH) / 2
            Rect(0, top, srcW, top + cropH)
        }
    }

    private fun smoothStep(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    fun buildShareVideoIntent(context: Context, completed: SlideshowExportState.Completed): Intent {
        val uri = runCatching {
            val parsed = Uri.parse(completed.contentUri)
            if (parsed.scheme == "content") parsed
            else FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(completed.filePath))
        }.getOrElse {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(completed.filePath))
        }
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, completed.fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun buildWatchVideoIntent(context: Context, completed: SlideshowExportState.Completed): Intent {
        val uri = runCatching {
            val parsed = Uri.parse(completed.contentUri)
            if (parsed.scheme == "content") parsed
            else FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(completed.filePath))
        }.getOrElse {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(completed.filePath))
        }
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
