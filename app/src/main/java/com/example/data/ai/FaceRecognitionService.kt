package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import com.example.SmartPhotoApplication
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlinx.coroutines.tasks.await
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class DetectedFaceEmbedding(
    val boxLeft: Float,
    val boxTop: Float,
    val boxWidth: Float,
    val boxHeight: Float,
    val embedding: FloatArray,
    val smilingProb: Float = -1f,
    val leftEyeOpenProb: Float = -1f,
    val rightEyeOpenProb: Float = -1f,
    val headYaw: Float = 0f,
    val headRoll: Float = 0f,
    val faceAreaRatio: Float = 0f,
    val isNeuralEmbedding: Boolean = false
)

/**
 * Offline Deep-Learning Face Recognition Engine:
 * - Step A: Google ML Kit Face Detection (LANDMARK_MODE_ALL + CLASSIFICATION_MODE_ALL)
 *           for eyes, nose, mouth landmarks, head pose angles, smiling, and eyes-open cues.
 * - Step B: Affine Eye-Line Alignment — rotates tilted faces upright around the eye midpoint
 *           before cropping to the neural model's exact input dimensions (112x112 RGB).
 * - Step C: Bundled MobileFaceNet TensorFlow Lite neural network (`assets/models/mobilefacenet.tflite`)
 *           with a per-worker Interpreter pool sharing one read-only memory-mapped model buffer
 *           so parallel indexing cores run lock-free and fast with true 192-D identity embeddings.
 */
class FaceRecognitionService(private val context: Context) {

    private val detectorDelegate = lazy { createWorkerDetector() }
    private val detector by detectorDelegate

    private val modelLock = Any()
    @Volatile
    private var modelBufferLoaded: Boolean = false
    private var modelByteBuffer: ByteBuffer? = null

    private val defaultInterpreterLock = Any()
    @Volatile
    private var defaultInterpreterLoaded: Boolean = false
    private var defaultInterpreter: Interpreter? = null

    @Volatile
    private var lastInitError: String? = null

    val isUsingMobileFaceNetTflite: Boolean
        get() = getOrLoadDefaultInterpreter() != null

    fun getEngineDiagnostics(): String {
        return if (isUsingMobileFaceNetTflite) {
            "MobileFaceNet 192-D Neural AI (112×112)"
        } else {
            "Fallback (${lastInitError ?: "TFLite unavailable"})"
        }
    }

    /**
     * Creates an independent ML Kit FaceDetector instance per parallel worker coroutine.
     * Uses PERFORMANCE_MODE_ACCURATE so angled, glasses, low-light, and group-photo faces are
     * detected with crisp 5-point eye/nose/mouth landmarks for MobileFaceNet alignment.
     */
    fun createWorkerDetector(
        minFaceSize: Float = 0.03f,
        skipClassification: Boolean = false
    ): FaceDetector {
        SmartPhotoApplication.ensureMlKitAccelerationStore(context)
        return FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setClassificationMode(
                    if (skipClassification) {
                        FaceDetectorOptions.CLASSIFICATION_MODE_NONE
                    } else {
                        FaceDetectorOptions.CLASSIFICATION_MODE_ALL
                    }
                )
                .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
                .setMinFaceSize(minFaceSize)
                .build()
        )
    }

    private val interpreterInitLock = Any()

    @Volatile
    private var xnnpackUnsupportedOnDevice: Boolean = false

    /**
     * Per-worker TFLite session combining an independent Interpreter with pre-allocated reusable
     * native ByteBuffer, pixel IntArray, output FloatArray, and Flip-TTA accumulator —
     * eliminating GC & native allocations when scanning 35,000+ photos with Flip-TTA.
     */
    class TfliteWorkerSession(
        val interpreter: Interpreter,
        val inputW: Int,
        val inputH: Int,
        val outputDim: Int
    ) : AutoCloseable {
        val inputBuffer: ByteBuffer = ByteBuffer.allocateDirect(4 * inputW * inputH * 3)
            .order(ByteOrder.nativeOrder())
        val pixels: IntArray = IntArray(inputW * inputH)
        val output: Array<FloatArray> = Array(1) { FloatArray(outputDim) }
        val flipAccum: FloatArray = FloatArray(EMBEDDING_DIM)

        override fun close() {
            runCatching { interpreter.close() }
        }
    }

    /**
     * Creates a zero-allocation per-worker TFLite session with XNNPACK acceleration enabled
     * and automatic CPU fallback if an OEM device rejects XNNPACK.
     */
    fun createWorkerSession(numThreads: Int = 2): TfliteWorkerSession? {
        val interp = createWorkerInterpreter(numThreads = numThreads) ?: return null
        val dims = resolveInputDimensions(interp)
        val outDim = runCatching {
            interp.getOutputTensor(0).shape().lastOrNull()?.takeIf { it > 0 } ?: EMBEDDING_DIM
        }.getOrDefault(EMBEDDING_DIM)
        return TfliteWorkerSession(
            interpreter = interp,
            inputW = dims.first,
            inputH = dims.second,
            outputDim = outDim
        )
    }

    /**
     * Creates an independent TFLite Interpreter backed by the shared read-only model MappedByteBuffer.
     * Uses XNNPACK SIMD acceleration (3x-5x faster on ARM64) with automatic safe CPU fallback.
     */
    fun createWorkerInterpreter(numThreads: Int = 2): Interpreter? {
        val buffer = getOrLoadModelBuffer() ?: return null
        val threads = numThreads.coerceIn(1, 2)
        return synchronized(interpreterInitLock) {
            if (!xnnpackUnsupportedOnDevice) {
                try {
                    return@synchronized Interpreter(
                        buffer.duplicate(),
                        Interpreter.Options().apply {
                            setNumThreads(threads)
                            setUseXNNPACK(true)
                        }
                    )
                } catch (_: Throwable) {
                    xnnpackUnsupportedOnDevice = true
                }
            }
            try {
                Interpreter(
                    buffer.duplicate(),
                    Interpreter.Options().apply {
                        setNumThreads(threads)
                        setUseXNNPACK(false)
                    }
                )
            } catch (t: Throwable) {
                lastInitError = t.message ?: t::class.java.simpleName
                null
            }
        }
    }

    private fun getOrLoadModelBuffer(): ByteBuffer? {
        if (modelBufferLoaded) return modelByteBuffer
        return synchronized(modelLock) {
            if (!modelBufferLoaded) {
                modelByteBuffer = loadModelAssetBuffer()
                modelBufferLoaded = true
            }
            modelByteBuffer
        }
    }

    private fun getOrLoadDefaultInterpreter(): Interpreter? {
        if (defaultInterpreterLoaded) return defaultInterpreter
        return synchronized(defaultInterpreterLock) {
            if (!defaultInterpreterLoaded) {
                defaultInterpreter = createWorkerInterpreter(numThreads = 2)
                defaultInterpreterLoaded = true
            }
            defaultInterpreter
        }
    }

    private fun loadModelAssetBuffer(): ByteBuffer? {
        // Fast path: zero-copy memory-mapped asset descriptor (when uncompressed in APK)
        try {
            return context.assets.openFd(MODEL_ASSET_PATH).use { afd ->
                FileInputStream(afd.fileDescriptor).use { fis ->
                    fis.channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
                }
            }
        } catch (_: Throwable) {
            // Fallback path for compressed/split APKs: read into a Direct ByteBuffer
        }
        return try {
            context.assets.open(MODEL_ASSET_PATH).use { input ->
                val bytes = input.readBytes()
                if (bytes.size < 100_000) return null
                ByteBuffer.allocateDirect(bytes.size)
                    .order(ByteOrder.nativeOrder())
                    .apply {
                        put(bytes)
                        rewind()
                    }
            }
        } catch (t: Throwable) {
            lastInitError = "Asset load failed: ${t.message ?: t::class.java.simpleName}"
            null
        }
    }

    suspend fun detectAndEmbed(
        bitmap: Bitmap,
        workerDetector: FaceDetector? = null,
        workerInterpreter: Interpreter? = null,
        workerSession: TfliteWorkerSession? = null,
        minFacePixels: Int = 16,
        retryLowLightBoost: Boolean = false,
        highAccuracyTta: Boolean = false
    ): List<DetectedFaceEmbedding> {
        // Defensively guarantee software ARGB_8888 bitmap so ML Kit, Canvas alignment, and getPixels never fail
        val isHardware = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        val softwareBitmap = if (isHardware || bitmap.config != Bitmap.Config.ARGB_8888) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return emptyList()
        } else {
            bitmap
        }
        val shouldRecycleSoftwareCopy = softwareBitmap !== bitmap

        return try {
            val activeDetector = workerDetector ?: detector
            val inputImage = InputImage.fromBitmap(softwareBitmap, 0)
            var faces = try {
                activeDetector.process(inputImage).await()
            } catch (_: Throwable) {
                emptyList()
            }

            // If dark/backlit photo yielded 0 faces and low-light retry is enabled, enhance shadows and retry
            if (faces.isEmpty() && retryLowLightBoost) {
                val boosted = createLowLightBoostedBitmap(softwareBitmap)
                if (boosted != null) {
                    try {
                        faces = try {
                            activeDetector.process(InputImage.fromBitmap(boosted, 0)).await()
                        } catch (_: Throwable) {
                            emptyList()
                        }
                    } finally {
                        if (boosted !== softwareBitmap) boosted.recycle()
                    }
                }
            }
            if (faces.isEmpty()) return emptyList()

            val imgW = softwareBitmap.width.toFloat().coerceAtLeast(1f)
            val imgH = softwareBitmap.height.toFloat().coerceAtLeast(1f)
            val activeInterpreter = workerSession?.interpreter ?: workerInterpreter ?: getOrLoadDefaultInterpreter()
            val useDedicatedLock = workerSession == null && workerInterpreter == null
            val inputDims = if (workerSession != null) {
                workerSession.inputW to workerSession.inputH
            } else {
                resolveInputDimensions(activeInterpreter)
            }

            faces.mapNotNull { face ->
                val box = face.boundingBox
                if (box.width() < minFacePixels || box.height() < minFacePixels) return@mapNotNull null
                // Allow natural candid 3/4 poses up to 58 deg yaw so candid & side-angle shots are captured
                // (clustering still restricts centroid drift to crisp frontal faces <= 24 deg)
                if (abs(face.headEulerAngleY) > 58f || abs(face.headEulerAngleZ) > 48f) return@mapNotNull null

                val normW = (box.width() / imgW).coerceIn(0.01f, 1f)
                val normH = (box.height() / imgH).coerceIn(0.01f, 1f)
                val areaRatio = (normW * normH).coerceIn(0f, 1f)
                // Capture group photos & full-body portraits while rejecting tiny distant crowd specks
                if (areaRatio < MIN_FACE_AREA_RATIO) return@mapNotNull null

                val alignedFace = cropAndAlignFace(
                    source = softwareBitmap,
                    face = face,
                    targetW = inputDims.first,
                    targetH = inputDims.second
                ) ?: return@mapNotNull null

                var isNeural = false
                val rawEmbedding = try {
                    if (workerSession != null) {
                        val neural = runPooledTfliteEmbedding(
                            session = workerSession,
                            alignedFace = alignedFace,
                            includeTightCropTta = highAccuracyTta
                        )
                        if (neural != null) {
                            isNeural = true
                            neural
                        } else {
                            null
                        }
                    } else if (activeInterpreter != null) {
                        val neural = runTfliteEmbedding(
                            interpreter = activeInterpreter,
                            alignedFace = alignedFace,
                            inW = inputDims.first,
                            inH = inputDims.second,
                            synchronizeOnDefault = useDedicatedLock,
                            includeTightCropTta = highAccuracyTta
                        )
                        if (neural != null) {
                            isNeural = true
                            neural
                        } else {
                            // Never poison neural clusters with a fake fallback vector on a transient failure
                            null
                        }
                    } else {
                        computeLandmarkAppearanceEmbedding(face, alignedFace)
                    }
                } finally {
                    if (alignedFace !== softwareBitmap) alignedFace.recycle()
                } ?: return@mapNotNull null

                DetectedFaceEmbedding(
                    boxLeft = (box.left / imgW).coerceIn(0f, 1f),
                    boxTop = (box.top / imgH).coerceIn(0f, 1f),
                    boxWidth = normW,
                    boxHeight = normH,
                    embedding = normalizeL2(rawEmbedding),
                    smilingProb = face.smilingProbability ?: -1f,
                    leftEyeOpenProb = face.leftEyeOpenProbability ?: -1f,
                    rightEyeOpenProb = face.rightEyeOpenProbability ?: -1f,
                    headYaw = face.headEulerAngleY,
                    headRoll = face.headEulerAngleZ,
                    faceAreaRatio = areaRatio,
                    isNeuralEmbedding = isNeural
                )
            }
        } finally {
            if (shouldRecycleSoftwareCopy) {
                softwareBitmap.recycle()
            }
        }
    }

    /**
     * Lifts shadows and boosts local contrast for dark/backlit photos so ML Kit can detect faces
     * that were hidden in low light. Uses a fast 256-entry gamma LUT (0.58) + gentle contrast curve.
     */
    private fun createLowLightBoostedBitmap(source: Bitmap): Bitmap? {
        return try {
            val w = source.width
            val h = source.height
            if (w <= 0 || h <= 0) return null
            val total = w * h
            val pixels = IntArray(total)
            source.getPixels(pixels, 0, w, 0, 0, w, h)
            val lut = IntArray(256) { v ->
                val norm = v / 255.0
                val lifted = Math.pow(norm, 0.56) * 255.0
                lifted.roundToInt().coerceIn(0, 255)
            }
            for (i in 0 until total) {
                val c = pixels[i]
                val r = lut[(c shr 16) and 0xFF]
                val g = lut[(c shr 8) and 0xFF]
                val b = lut[c and 0xFF]
                pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveInputDimensions(interpreter: Interpreter?): Pair<Int, Int> {
        if (interpreter == null) return INPUT_SIZE to INPUT_SIZE
        return try {
            val shape = interpreter.getInputTensor(0).shape()
            // Expected NHWC: [1, height, width, 3]
            if (shape.size >= 4 && shape[1] > 0 && shape[2] > 0) {
                shape[2] to shape[1]
            } else {
                INPUT_SIZE to INPUT_SIZE
            }
        } catch (_: Throwable) {
            INPUT_SIZE to INPUT_SIZE
        }
    }

    /**
     * Canonical 5-Point InsightFace / ArcFace Similarity Alignment (Umeyama closed-form least-squares):
     * Maps ML Kit's detected eye, nose, and mouth landmarks directly onto MobileFaceNet's exact
     * 112x112 training template so the 7x7 Global Depthwise Conv (GDConv) layer receives pixel-aligned
     * facial geometry across selfies, group shots, tilted heads, glasses, and beards.
     */
    private fun cropAndAlignFace(
        source: Bitmap,
        face: Face,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        val box = face.boundingBox
        if (box.width() < 8 || box.height() < 8) return null

        val sxScale = targetW / 112f
        val syScale = targetH / 112f

        val rawLeftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rawRightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val rawMouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val rawMouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position

        // Build landmark correspondences sorted in image X-space (immune to mirrored front-camera selfies)
        val srcPts = ArrayList<Pair<Float, Float>>(5)
        val dstPts = ArrayList<Pair<Float, Float>>(5)

        if (rawLeftEye != null && rawRightEye != null) {
            val (imgLEye, imgREye) = if (rawLeftEye.x <= rawRightEye.x) rawLeftEye to rawRightEye else rawRightEye to rawLeftEye
            val eyeDist = hypot((imgREye.x - imgLEye.x).toDouble(), (imgREye.y - imgLEye.y).toDouble()).toFloat()
            if (eyeDist >= 4f) {
                srcPts.add(imgLEye.x to imgLEye.y)
                dstPts.add(38.2946f * sxScale to 51.6963f * syScale)
                srcPts.add(imgREye.x to imgREye.y)
                dstPts.add(73.5318f * sxScale to 51.5014f * syScale)

                if (nose != null) {
                    srcPts.add(nose.x to nose.y)
                    dstPts.add(56.0252f * sxScale to 71.7366f * syScale)
                }
                if (rawMouthLeft != null && rawMouthRight != null) {
                    val (imgLMouth, imgRMouth) = if (rawMouthLeft.x <= rawMouthRight.x) {
                        rawMouthLeft to rawMouthRight
                    } else {
                        rawMouthRight to rawMouthLeft
                    }
                    srcPts.add(imgLMouth.x to imgLMouth.y)
                    dstPts.add(41.5493f * sxScale to 92.3655f * syScale)
                    srcPts.add(imgRMouth.x to imgRMouth.y)
                    dstPts.add(70.7299f * sxScale to 92.2041f * syScale)
                }
            }
        }

        val matrix: Matrix? = if (srcPts.size >= 2) {
            estimateSimilarityMatrix(
                src = srcPts,
                dst = dstPts,
                expectedScale = targetW.toFloat() / max(box.width(), box.height()).toFloat().coerceAtLeast(8f)
            )
        } else {
            null
        }

        val finalMatrix = matrix ?: run {
            val rollDegrees = (-face.headEulerAngleZ).coerceIn(-45f, 45f)
            val cx = box.exactCenterX()
            val cy = box.exactCenterY()
            val cropSide = max(box.width(), box.height()) * 1.12f
            if (cropSide < 8f) return null
            val scale = targetW.toFloat() / cropSide
            Matrix().apply {
                postTranslate(-cx, -cy)
                if (abs(rollDegrees) >= 1.5f) postRotate(-rollDegrees)
                postScale(scale, scale)
                postTranslate(targetW * 0.5f, targetH * 0.5f)
            }
        }

        return try {
            val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.rgb(128, 128, 128))
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            canvas.drawBitmap(source, finalMatrix, paint)
            out
        } catch (_: Throwable) {
            cropFaceFallback(source, box, targetW, targetH)
        }
    }

    /**
     * Exact closed-form 2D Umeyama / Procrustes similarity transform (isotropic scale + rotation + translation)
     * minimizing sum || s*R*src_i + t - dst_i ||^2 with zero skew or aspect distortion.
     */
    private fun estimateSimilarityMatrix(
        src: List<Pair<Float, Float>>,
        dst: List<Pair<Float, Float>>,
        expectedScale: Float
    ): Matrix? {
        val n = minOf(src.size, dst.size)
        if (n < 2) return null

        var meanSx = 0.0
        var meanSy = 0.0
        var meanDx = 0.0
        var meanDy = 0.0
        for (i in 0 until n) {
            meanSx += src[i].first
            meanSy += src[i].second
            meanDx += dst[i].first
            meanDy += dst[i].second
        }
        meanSx /= n
        meanSy /= n
        meanDx /= n
        meanDy /= n

        var srcVar = 0.0
        var sumA = 0.0
        var sumB = 0.0
        for (i in 0 until n) {
            val sx = src[i].first - meanSx
            val sy = src[i].second - meanSy
            val dx = dst[i].first - meanDx
            val dy = dst[i].second - meanDy
            srcVar += sx * sx + sy * sy
            sumA += sx * dx + sy * dy
            sumB += sx * dy - sy * dx
        }
        if (srcVar < 1e-3) return null

        val a = (sumA / srcVar).toFloat()
        val b = (sumB / srcVar).toFloat()
        val scale = hypot(a.toDouble(), b.toDouble()).toFloat()
        if (!scale.isFinite() || scale <= 0.05f || scale < expectedScale * 0.42f || scale > expectedScale * 2.25f) {
            return null
        }

        val tx = (meanDx - (a * meanSx - b * meanSy)).toFloat()
        val ty = (meanDy - (b * meanSx + a * meanSy)).toFloat()
        if (!tx.isFinite() || !ty.isFinite()) return null

        return Matrix().apply {
            setValues(
                floatArrayOf(
                    a, -b, tx,
                    b, a, ty,
                    0f, 0f, 1f
                )
            )
        }
    }

    private fun cropFaceFallback(source: Bitmap, box: Rect, targetW: Int, targetH: Int): Bitmap? {
        val left = box.left.coerceIn(0, source.width - 1)
        val top = box.top.coerceIn(0, source.height - 1)
        val right = box.right.coerceIn(left + 1, source.width)
        val bottom = box.bottom.coerceIn(top + 1, source.height)
        val w = right - left
        val h = bottom - top
        if (w < 8 || h < 8) return null
        return try {
            val crop = Bitmap.createBitmap(source, left, top, w, h)
            val resized = Bitmap.createScaledBitmap(crop, targetW, targetH, true)
            if (resized !== crop) crop.recycle()
            resized
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Gentle photometric illumination & white-balance normalization on the 112x112 aligned face.
     * Blends 35% Gray-World color constancy + soft luminance stretch with 65% original RGB so
     * harsh yellow indoor bulbs, dark backlit rooms, and bright outdoor sun produce tightly aligned
     * MobileFaceNet identity vectors for the same person without distorting skin tone or features.
     */
    private fun normalizeFaceIllumination(pixels: IntArray, w: Int, h: Int) {
        val marginX = (w / 8).coerceAtLeast(4)
        val marginY = (h / 8).coerceAtLeast(4)
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var sumLum = 0.0
        var sumLumSq = 0.0
        var count = 0

        for (y in marginY until (h - marginY)) {
            val rowOff = y * w
            for (x in marginX until (w - marginX)) {
                val c = pixels[rowOff + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val lum = 0.299 * r + 0.587 * g + 0.114 * b
                sumR += r
                sumG += g
                sumB += b
                sumLum += lum
                sumLumSq += lum * lum
                count++
            }
        }
        if (count < 64) return

        val meanR = (sumR / count).toFloat().coerceAtLeast(16f)
        val meanG = (sumG / count).toFloat().coerceAtLeast(16f)
        val meanB = (sumB / count).toFloat().coerceAtLeast(16f)
        val meanGray = (meanR + meanG + meanB) / 3f

        // Gentle per-channel white-balance gains clamped tightly to avoid color artifacts
        val gainR = (meanGray / meanR).coerceIn(0.80f, 1.25f)
        val gainG = (meanGray / meanG).coerceIn(0.80f, 1.25f)
        val gainB = (meanGray / meanB).coerceIn(0.80f, 1.25f)

        val meanLum = (sumLum / count).toFloat()
        val varLum = ((sumLumSq / count) - (meanLum * meanLum)).toFloat().coerceAtLeast(1f)
        val stdLum = sqrt(varLum).coerceAtLeast(18f)

        // Only apply noticeable stretch when the face is dark, overexposed, or flat-contrast
        val contrastGain = (48f / stdLum).coerceIn(0.80f, 1.45f)
        val targetMean = 128f
        val blend = 0.35f
        val keep = 1f - blend

        for (i in pixels.indices) {
            val c = pixels[i]
            val r0 = ((c shr 16) and 0xFF).toFloat()
            val g0 = ((c shr 8) and 0xFF).toFloat()
            val b0 = (c and 0xFF).toFloat()

            val rBal = (r0 * gainR - meanLum) * contrastGain + targetMean
            val gBal = (g0 * gainG - meanLum) * contrastGain + targetMean
            val bBal = (b0 * gainB - meanLum) * contrastGain + targetMean

            val rOut = (r0 * keep + rBal * blend).roundToInt().coerceIn(0, 255)
            val gOut = (g0 * keep + gBal * blend).roundToInt().coerceIn(0, 255)
            val bOut = (b0 * keep + bBal * blend).roundToInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (rOut shl 16) or (gOut shl 8) or bOut
        }
    }

    /**
     * Runs MobileFaceNet with zero-allocation Horizontal-Flip Test-Time Augmentation (Flip-TTA)
     * plus optional 3rd tight-crop TTA pass for interactive photo search queries.
     */
    private fun runPooledTfliteEmbedding(
        session: TfliteWorkerSession,
        alignedFace: Bitmap,
        includeTightCropTta: Boolean = false
    ): FloatArray? {
        return try {
            val inW = session.inputW
            val inH = session.inputH
            val buf = session.inputBuffer
            val pixels = session.pixels
            val accum = session.flipAccum
            alignedFace.getPixels(pixels, 0, inW, 0, 0, inW, inH)
            normalizeFaceIllumination(pixels, inW, inH)
            val inv128 = 1f / 128.0f

            // Pass 1: Original aligned face
            buf.clear()
            for (i in pixels.indices) {
                val pixel = pixels[i]
                buf.putFloat((((pixel shr 16) and 0xFF) - 127.5f) * inv128)
                buf.putFloat((((pixel shr 8) and 0xFF) - 127.5f) * inv128)
                buf.putFloat(((pixel and 0xFF) - 127.5f) * inv128)
            }
            buf.rewind()
            session.interpreter.run(buf, session.output)
            val raw1 = session.output[0]
            var normSq1 = 0f
            for (k in 0 until minOf(raw1.size, EMBEDDING_DIM)) {
                normSq1 += raw1[k] * raw1[k]
            }
            val invNorm1 = if (normSq1 > 1e-8f) 1f / sqrt(normSq1) else 1f
            for (k in 0 until EMBEDDING_DIM) {
                accum[k] = if (k < raw1.size) raw1[k] * invNorm1 else 0f
            }

            // Pass 2: Horizontally flipped face (zero bitmap allocation — reversed column read)
            buf.clear()
            for (row in 0 until inH) {
                val rowOff = row * inW
                for (col in inW - 1 downTo 0) {
                    val pixel = pixels[rowOff + col]
                    buf.putFloat((((pixel shr 16) and 0xFF) - 127.5f) * inv128)
                    buf.putFloat((((pixel shr 8) and 0xFF) - 127.5f) * inv128)
                    buf.putFloat(((pixel and 0xFF) - 127.5f) * inv128)
                }
            }
            buf.rewind()
            session.interpreter.run(buf, session.output)
            val raw2 = session.output[0]
            var normSq2 = 0f
            for (k in 0 until minOf(raw2.size, EMBEDDING_DIM)) {
                normSq2 += raw2[k] * raw2[k]
            }
            val invNorm2 = if (normSq2 > 1e-8f) 1f / sqrt(normSq2) else 1f
            val merged = FloatArray(EMBEDDING_DIM)
            for (k in 0 until EMBEDDING_DIM) {
                val v2 = if (k < raw2.size) raw2[k] * invNorm2 else 0f
                merged[k] = accum[k] + v2
            }

            // Optional Pass 3: 0.94x tight inner crop focusing on eyes/nose/mouth (for query photos)
            if (includeTightCropTta) {
                buf.clear()
                val scale = 0.94f
                val halfW = inW * 0.5f
                val halfH = inH * 0.5f
                for (row in 0 until inH) {
                    val srcY = ((row - halfH) * scale + halfH).roundToInt().coerceIn(0, inH - 1)
                    val rowOff = srcY * inW
                    for (col in 0 until inW) {
                        val srcX = ((col - halfW) * scale + halfW).roundToInt().coerceIn(0, inW - 1)
                        val pixel = pixels[rowOff + srcX]
                        buf.putFloat((((pixel shr 16) and 0xFF) - 127.5f) * inv128)
                        buf.putFloat((((pixel shr 8) and 0xFF) - 127.5f) * inv128)
                        buf.putFloat(((pixel and 0xFF) - 127.5f) * inv128)
                    }
                }
                buf.rewind()
                session.interpreter.run(buf, session.output)
                val raw3 = session.output[0]
                var normSq3 = 0f
                for (k in 0 until minOf(raw3.size, EMBEDDING_DIM)) {
                    normSq3 += raw3[k] * raw3[k]
                }
                val invNorm3 = if (normSq3 > 1e-8f) 1f / sqrt(normSq3) else 1f
                for (k in 0 until EMBEDDING_DIM) {
                    val v3 = if (k < raw3.size) raw3[k] * invNorm3 else 0f
                    merged[k] += v3 * 0.75f
                }
            }
            normalizeL2(merged)
        } catch (_: Throwable) {
            null
        }
    }

    private fun runTfliteEmbedding(
        interpreter: Interpreter,
        alignedFace: Bitmap,
        inW: Int,
        inH: Int,
        synchronizeOnDefault: Boolean,
        includeTightCropTta: Boolean = false
    ): FloatArray? {
        return try {
            val pixelCount = inW * inH
            val inputBuffer = ByteBuffer.allocateDirect(4 * pixelCount * 3)
                .order(ByteOrder.nativeOrder())
            val pixels = IntArray(pixelCount)
            alignedFace.getPixels(pixels, 0, inW, 0, 0, inW, inH)
            normalizeFaceIllumination(pixels, inW, inH)
            val inv128 = 1f / 128.0f

            val outputShape = interpreter.getOutputTensor(0).shape()
            val dim = outputShape.lastOrNull()?.takeIf { it > 0 } ?: EMBEDDING_DIM
            val output = Array(1) { FloatArray(dim) }

            fun runOnce(mode: Int): FloatArray {
                inputBuffer.clear()
                when (mode) {
                    0 -> {
                        for (pixel in pixels) {
                            inputBuffer.putFloat((((pixel shr 16) and 0xFF) - 127.5f) * inv128)
                            inputBuffer.putFloat((((pixel shr 8) and 0xFF) - 127.5f) * inv128)
                            inputBuffer.putFloat(((pixel and 0xFF) - 127.5f) * inv128)
                        }
                    }
                    1 -> {
                        for (row in 0 until inH) {
                            val rowOff = row * inW
                            for (col in inW - 1 downTo 0) {
                                val pixel = pixels[rowOff + col]
                                inputBuffer.putFloat((((pixel shr 16) and 0xFF) - 127.5f) * inv128)
                                inputBuffer.putFloat((((pixel shr 8) and 0xFF) - 127.5f) * inv128)
                                inputBuffer.putFloat(((pixel and 0xFF) - 127.5f) * inv128)
                            }
                        }
                    }
                    else -> {
                        val scale = 0.94f
                        val halfW = inW * 0.5f
                        val halfH = inH * 0.5f
                        for (row in 0 until inH) {
                            val srcY = ((row - halfH) * scale + halfH).roundToInt().coerceIn(0, inH - 1)
                            val rowOff = srcY * inW
                            for (col in 0 until inW) {
                                val srcX = ((col - halfW) * scale + halfW).roundToInt().coerceIn(0, inW - 1)
                                val pixel = pixels[rowOff + srcX]
                                inputBuffer.putFloat((((pixel shr 16) and 0xFF) - 127.5f) * inv128)
                                inputBuffer.putFloat((((pixel shr 8) and 0xFF) - 127.5f) * inv128)
                                inputBuffer.putFloat(((pixel and 0xFF) - 127.5f) * inv128)
                            }
                        }
                    }
                }
                inputBuffer.rewind()
                if (synchronizeOnDefault) {
                    synchronized(defaultInterpreterLock) {
                        interpreter.run(inputBuffer, output)
                    }
                } else {
                    interpreter.run(inputBuffer, output)
                }
                val raw = output[0]
                return normalizeL2(FloatArray(EMBEDDING_DIM) { idx -> raw.getOrElse(idx) { 0f } })
            }

            val emb1 = runOnce(0)
            val emb2 = runOnce(1)
            val merged = FloatArray(EMBEDDING_DIM) { idx -> emb1[idx] + emb2[idx] }
            if (includeTightCropTta) {
                val emb3 = runOnce(2)
                for (idx in 0 until EMBEDDING_DIM) {
                    merged[idx] += emb3[idx] * 0.75f
                }
            }
            normalizeL2(merged)
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Emergency fallback descriptor used only if the bundled TFLite model cannot be initialized.
     */
    private fun computeLandmarkAppearanceEmbedding(face: Face, faceBitmap: Bitmap): FloatArray {
        val vec = FloatArray(EMBEDDING_DIM)
        val box = face.boundingBox
        val bw = box.width().toFloat().coerceAtLeast(1f)
        val bh = box.height().toFloat().coerceAtLeast(1f)
        val cx = box.exactCenterX()
        val cy = box.exactCenterY()

        val landmarkTypes = intArrayOf(
            FaceLandmark.LEFT_EYE,
            FaceLandmark.RIGHT_EYE,
            FaceLandmark.NOSE_BASE,
            FaceLandmark.MOUTH_LEFT,
            FaceLandmark.MOUTH_RIGHT,
            FaceLandmark.MOUTH_BOTTOM,
            FaceLandmark.LEFT_CHEEK,
            FaceLandmark.RIGHT_CHEEK,
            FaceLandmark.LEFT_EAR,
            FaceLandmark.RIGHT_EAR
        )
        val points = landmarkTypes.map { face.getLandmark(it)?.position }
        val leftEye = points[0]
        val rightEye = points[1]
        val eyeDist = if (leftEye != null && rightEye != null) {
            hypot((rightEye.x - leftEye.x).toDouble(), (rightEye.y - leftEye.y).toDouble()).toFloat().coerceAtLeast(1f)
        } else {
            bw * 0.4f
        }

        var cursor = 0
        for (pt in points) {
            if (cursor + 2 <= 64) {
                vec[cursor++] = if (pt != null) ((pt.x - cx) / eyeDist) * 1.15f else 0f
                vec[cursor++] = if (pt != null) ((pt.y - cy) / eyeDist) * 1.15f else 0f
            }
        }
        val keyIndices = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7)
        for (i in keyIndices.indices) {
            for (j in i + 1 until keyIndices.size) {
                if (cursor >= 56) break
                val a = points[keyIndices[i]]
                val b = points[keyIndices[j]]
                vec[cursor++] = if (a != null && b != null) {
                    (hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat() / eyeDist) * 1.1f
                } else {
                    0f
                }
            }
        }
        vec[56] = bw / bh
        vec[57] = eyeDist / bw
        val oval = face.getContour(FaceContour.FACE)?.points.orEmpty()
        if (oval.size >= 4) {
            val topY = oval.minOf { it.y }
            val botY = oval.maxOf { it.y }
            val leftX = oval.minOf { it.x }
            val rightX = oval.maxOf { it.x }
            vec[58] = (rightX - leftX) / (botY - topY).coerceAtLeast(1f)
            vec[59] = (botY - cy) / bh
        }

        val w = faceBitmap.width
        val h = faceBitmap.height
        val totalPx = w * h
        if (totalPx <= 0) return vec
        val pixels = IntArray(totalPx)
        faceBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val gray = FloatArray(totalPx)
        var sumLum = 0.0
        for (i in 0 until totalPx) {
            val c = pixels[i]
            val lum = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
            gray[i] = lum
            sumLum += lum
        }
        val meanLum = (sumLum / totalPx).toFloat()
        var varLum = 0.0
        for (i in 0 until totalPx) {
            val d = gray[i] - meanLum
            varLum += (d * d).toDouble()
        }
        val stdLum = sqrt(varLum / totalPx).toFloat().coerceAtLeast(12f)
        for (i in 0 until totalPx) {
            gray[i] = ((gray[i] - meanLum) / stdLum).coerceIn(-3f, 3f)
        }

        val grid = 4
        val cellW = (w / grid).coerceAtLeast(4)
        val cellH = (h / grid).coerceAtLeast(4)
        var outIdx = 64
        for (gr in 0 until grid) {
            for (gc in 0 until grid) {
                val yStart = (gr * cellH).coerceAtLeast(2)
                val yEnd = ((gr + 1) * cellH).coerceAtMost(h - 2)
                val xStart = (gc * cellW).coerceAtLeast(2)
                val xEnd = ((gc + 1) * cellW).coerceAtMost(w - 2)

                var lbpTop = 0f
                var lbpRight = 0f
                var lbpDiagA = 0f
                var lbpDiagB = 0f
                var sumGx = 0f
                var sumGy = 0f
                var sumNormLum = 0f
                var sumChromaDiff = 0f
                var count = 0

                for (py in yStart until yEnd step 2) {
                    val rowOffset = py * w
                    val prevRow = (py - 2) * w
                    val nextRow = (py + 2) * w
                    for (px in xStart until xEnd step 2) {
                        val center = gray[rowOffset + px]
                        val top = gray[prevRow + px]
                        val bottom = gray[nextRow + px]
                        val left = gray[rowOffset + px - 2]
                        val right = gray[rowOffset + px + 2]
                        val topLeft = gray[prevRow + px - 2]
                        val topRight = gray[prevRow + px + 2]
                        val botLeft = gray[nextRow + px - 2]
                        val botRight = gray[nextRow + px + 2]

                        if (top >= center) lbpTop += 1f
                        if (bottom >= center) lbpTop -= 0.5f
                        if (right >= center) lbpRight += 1f
                        if (left >= center) lbpRight -= 0.5f
                        if (topLeft >= center && botRight >= center) lbpDiagA += 1f
                        if (topRight >= center && botLeft >= center) lbpDiagB += 1f

                        sumGx += abs(right - left)
                        sumGy += abs(bottom - top)
                        sumNormLum += center

                        val color = pixels[rowOffset + px]
                        sumChromaDiff += (Color.red(color) - Color.blue(color)) / 255f
                        count++
                    }
                }
                val inv = if (count > 0) 1f / count else 0f
                if (outIdx + 8 <= EMBEDDING_DIM) {
                    vec[outIdx++] = lbpTop * inv
                    vec[outIdx++] = lbpRight * inv
                    vec[outIdx++] = lbpDiagA * inv
                    vec[outIdx++] = lbpDiagB * inv
                    vec[outIdx++] = (sumGx * inv) * 0.7f
                    vec[outIdx++] = (sumGy * inv) * 0.7f
                    vec[outIdx++] = (sumNormLum * inv) * 0.5f
                    vec[outIdx++] = (sumChromaDiff * inv) * 0.45f
                }
            }
        }
        return vec
    }

    fun close() {
        if (detectorDelegate.isInitialized()) {
            detector.close()
        }
        synchronized(defaultInterpreterLock) {
            defaultInterpreter?.close()
            defaultInterpreter = null
            defaultInterpreterLoaded = false
        }
    }

    companion object {
        const val MODEL_ASSET_PATH = "models/mobilefacenet.tflite"
        const val INPUT_SIZE = 112
        const val EMBEDDING_DIM = 192
        const val NEURAL_ENGINE_VERSION = 5
        const val CLUSTERING_PURITY_VERSION = 8
        const val DEFAULT_FACE_MATCH_THRESHOLD = 0.50f
        const val MIN_FACE_AREA_RATIO = 0.0008f

        /**
         * Computes multi-prototype similarity between two clusters using both centroid similarity
         * and the average of their strongest prototype pairs (handles lighting/glasses/beard shifts
         * without chaining unrelated people together).
         */
        fun multiPrototypeSimilarity(
            centroidA: FloatArray,
            anchorsA: List<FloatArray>,
            centroidB: FloatArray,
            anchorsB: List<FloatArray>
        ): Float {
            val centroidSim = dotProductNormalized(centroidA, centroidB)
            if (anchorsA.isEmpty() || anchorsB.isEmpty()) return centroidSim
            var maxPair = centroidSim
            var secondPair = centroidSim
            for (va in anchorsA) {
                for (vb in anchorsB) {
                    val s = dotProductNormalized(va, vb)
                    if (s > maxPair) {
                        secondPair = maxPair
                        maxPair = s
                    } else if (s > secondPair) {
                        secondPair = s
                    }
                }
            }
            val topProtoAvg = (maxPair + secondPair) * 0.5f
            return maxOf(centroidSim, centroidSim * 0.45f + topProtoAvg * 0.55f)
        }

        /**
         * Mathematically detects whether a stored 192-D embedding came from the legacy geometric
         * landmark fallback instead of real MobileFaceNet TFLite inference.
         * Because CONTOUR_MODE_NONE leaves indices 58..63 permanently 0.0f in the fallback,
         * 6 consecutive exact zeros at [58..63] uniquely identify fallback vectors.
         */
        fun isLegacyFallbackEmbedding(vector: FloatArray): Boolean {
            if (vector.size != EMBEDDING_DIM) return true
            var normSq = 0f
            for (v in vector) normSq += v * v
            if (normSq < 1e-4f) return true
            var zeroTail = 0
            for (i in 58..63) {
                if (vector[i] == 0f) zeroTail++
            }
            return zeroTail == 6
        }

        fun normalizeL2(vector: FloatArray): FloatArray {
            var sumSq = 0.0
            for (v in vector) sumSq += (v * v).toDouble()
            val norm = sqrt(sumSq).toFloat()
            if (norm <= 1e-8f) return vector
            return FloatArray(vector.size) { i -> vector[i] / norm }
        }

        /**
         * Ultra-fast inner product for already L2-normalized vectors (zero sqrt, zero Double casts).
         * Roughly 5x faster than full cosineSimilarity when scanning thousands of face clusters.
         */
        fun dotProductNormalized(a: FloatArray, b: FloatArray): Float {
            val len = minOf(a.size, b.size)
            var dot = 0f
            var i = 0
            while (i < len) {
                dot += a[i] * b[i]
                i++
            }
            return dot.coerceIn(-1f, 1f)
        }

        fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
            val len = minOf(a.size, b.size)
            if (len == 0) return 0f
            var dot = 0.0
            var normA = 0.0
            var normB = 0.0
            for (i in 0 until len) {
                val va = a[i].toDouble()
                val vb = b[i].toDouble()
                dot += va * vb
                normA += va * va
                normB += vb * vb
            }
            val denom = sqrt(normA) * sqrt(normB)
            return if (denom <= 1e-8) 0f else (dot / denom).toFloat().coerceIn(-1f, 1f)
        }

        fun toByteArray(vector: FloatArray): ByteArray {
            val buffer = ByteBuffer.allocate(vector.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (v in vector) buffer.putFloat(v)
            return buffer.array()
        }

        fun fromByteArray(bytes: ByteArray): FloatArray {
            if (bytes.isEmpty()) return FloatArray(EMBEDDING_DIM)
            val count = bytes.size / 4
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            return FloatArray(count) { buffer.float }
        }

        fun blendCentroid(existing: FloatArray, incoming: FloatArray, existingWeight: Int): FloatArray {
            val w = existingWeight.coerceAtLeast(1).toFloat()
            val blended = FloatArray(minOf(existing.size, incoming.size)) { i ->
                (existing[i] * w + incoming[i]) / (w + 1f)
            }
            return normalizeL2(blended)
        }

        /**
         * Computes a weighted L2-normalized centroid from a cluster's faces, giving
         * user-confirmed faces double weight so confirmed identities stay rock-solid.
         */
        fun computeWeightedCentroid(vectorsWithWeights: List<Pair<FloatArray, Float>>): FloatArray? {
            if (vectorsWithWeights.isEmpty()) return null
            val dim = vectorsWithWeights.first().first.size
            if (dim == 0) return null
            val acc = DoubleArray(dim)
            var totalW = 0.0
            for ((vec, weight) in vectorsWithWeights) {
                val w = weight.coerceAtLeast(0.1f).toDouble()
                val limit = minOf(dim, vec.size)
                for (i in 0 until limit) {
                    acc[i] += vec[i] * w
                }
                totalW += w
            }
            if (totalW <= 0.0) return null
            val avg = FloatArray(dim) { i -> (acc[i] / totalW).toFloat() }
            return normalizeL2(avg)
        }
    }
}
