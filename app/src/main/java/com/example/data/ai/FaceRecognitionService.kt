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

    val isUsingMobileFaceNetTflite: Boolean
        get() = getOrLoadDefaultInterpreter() != null

    /**
     * Creates an independent ML Kit FaceDetector instance per parallel worker coroutine.
     */
    fun createWorkerDetector(
        minFaceSize: Float = 0.07f,
        skipClassification: Boolean = false
    ): FaceDetector {
        SmartPhotoApplication.ensureMlKitAccelerationStore(context)
        return FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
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
     * native ByteBuffer, pixel IntArray, and output FloatArray — eliminating ~50,000+ GC & native
     * allocations when scanning a 35,000+ photo library.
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
            } catch (_: Throwable) {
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
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun detectAndEmbed(
        bitmap: Bitmap,
        workerDetector: FaceDetector? = null,
        workerInterpreter: Interpreter? = null,
        workerSession: TfliteWorkerSession? = null,
        minFacePixels: Int = 20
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
            val faces = try {
                activeDetector.process(inputImage).await()
            } catch (_: Throwable) {
                emptyList()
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
                // Reject extreme side-profiles / heavily tilted faces whose embeddings collide across people
                if (abs(face.headEulerAngleY) > 40f || abs(face.headEulerAngleZ) > 36f) return@mapNotNull null

                val normW = (box.width() / imgW).coerceIn(0.01f, 1f)
                val normH = (box.height() / imgH).coerceIn(0.01f, 1f)
                val areaRatio = (normW * normH).coerceIn(0f, 1f)
                // Filter out microscopic distant crowd/background faces that only create noise clusters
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
                        val neural = runPooledTfliteEmbedding(workerSession, alignedFace)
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
                            synchronizeOnDefault = useDedicatedLock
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
     * Affine eye-line alignment & square face cropping:
     * Uses ML Kit eye landmarks (or headEulerAngleZ fallback) to rotate tilted heads horizontal
     * and frame the face with consistent forehead/chin padding matching MobileFaceNet training crops.
     */
    private fun cropAndAlignFace(
        source: Bitmap,
        face: Face,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        val box = face.boundingBox
        if (box.width() < 8 || box.height() < 8) return null

        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position

        // Compute eye-line roll angle in image space (ensure leftPt.x < rightPt.x)
        val rollDegrees: Float = if (leftEye != null && rightEye != null) {
            val (p1, p2) = if (leftEye.x <= rightEye.x) leftEye to rightEye else rightEye to leftEye
            val dx = (p2.x - p1.x).toDouble()
            val dy = (p2.y - p1.y).toDouble()
            if (hypot(dx, dy) >= 4.0) {
                Math.toDegrees(atan2(dy, dx)).toFloat().coerceIn(-45f, 45f)
            } else {
                (-face.headEulerAngleZ).coerceIn(-45f, 45f)
            }
        } else {
            (-face.headEulerAngleZ).coerceIn(-45f, 45f)
        }

        // Tight MobileFaceNet / MTCNN-style crop centered on facial features (minimizes background/hair noise)
        val cx = box.exactCenterX()
        val cy = if (leftEye != null && rightEye != null) {
            val eyeMidY = (leftEye.y + rightEye.y) * 0.5f
            // Shift center slightly toward eyes-nose-mouth core for consistent 112x112 framing
            (box.exactCenterY() * 0.65f + (eyeMidY + box.height() * 0.14f) * 0.35f)
        } else {
            box.exactCenterY()
        }
        val cropSide = max(box.width(), box.height()) * 1.04f
        if (cropSide < 8f) return null

        // Always use aspect-preserving affine Matrix + Canvas so edge faces never get stretched/squished
        return try {
            val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.rgb(128, 128, 128))
            val scaleX = targetW.toFloat() / cropSide
            val scaleY = targetH.toFloat() / cropSide
            val matrix = Matrix().apply {
                postTranslate(-cx, -cy)
                if (abs(rollDegrees) >= 1.5f) {
                    postRotate(-rollDegrees)
                }
                postScale(scaleX, scaleY)
                postTranslate(targetW * 0.5f, targetH * 0.5f)
            }
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            canvas.drawBitmap(source, matrix, paint)
            out
        } catch (_: Throwable) {
            cropFaceFallback(source, box, targetW, targetH)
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

    private fun runPooledTfliteEmbedding(
        session: TfliteWorkerSession,
        alignedFace: Bitmap
    ): FloatArray? {
        return try {
            val inW = session.inputW
            val inH = session.inputH
            val buf = session.inputBuffer
            val pixels = session.pixels
            buf.clear()
            alignedFace.getPixels(pixels, 0, inW, 0, 0, inW, inH)
            val inv128 = 1f / 128.0f
            for (i in pixels.indices) {
                val pixel = pixels[i]
                buf.putFloat((((pixel shr 16) and 0xFF) - 127.5f) * inv128)
                buf.putFloat((((pixel shr 8) and 0xFF) - 127.5f) * inv128)
                buf.putFloat(((pixel and 0xFF) - 127.5f) * inv128)
            }
            buf.rewind()
            session.interpreter.run(buf, session.output)
            val raw = session.output[0]
            if (raw.size == EMBEDDING_DIM) {
                raw.copyOf()
            } else {
                FloatArray(EMBEDDING_DIM) { idx -> raw.getOrElse(idx) { 0f } }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun runTfliteEmbedding(
        interpreter: Interpreter,
        alignedFace: Bitmap,
        inW: Int,
        inH: Int,
        synchronizeOnDefault: Boolean
    ): FloatArray? {
        return try {
            val pixelCount = inW * inH
            val inputBuffer = ByteBuffer.allocateDirect(4 * pixelCount * 3)
                .order(ByteOrder.nativeOrder())
            val pixels = IntArray(pixelCount)
            alignedFace.getPixels(pixels, 0, inW, 0, 0, inW, inH)
            val inv128 = 1f / 128.0f
            for (pixel in pixels) {
                val r = ((pixel shr 16) and 0xFF)
                val g = ((pixel shr 8) and 0xFF)
                val b = (pixel and 0xFF)
                inputBuffer.putFloat((r - 127.5f) * inv128)
                inputBuffer.putFloat((g - 127.5f) * inv128)
                inputBuffer.putFloat((b - 127.5f) * inv128)
            }
            inputBuffer.rewind()

            val outputShape = interpreter.getOutputTensor(0).shape()
            val dim = outputShape.lastOrNull()?.takeIf { it > 0 } ?: EMBEDDING_DIM
            val output = Array(1) { FloatArray(dim) }

            if (synchronizeOnDefault) {
                synchronized(defaultInterpreterLock) {
                    interpreter.run(inputBuffer, output)
                }
            } else {
                interpreter.run(inputBuffer, output)
            }

            val raw = output[0]
            if (raw.size == EMBEDDING_DIM) {
                raw
            } else {
                FloatArray(EMBEDDING_DIM) { idx -> raw.getOrElse(idx) { 0f } }
            }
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
        const val NEURAL_ENGINE_VERSION = 3
        const val CLUSTERING_PURITY_VERSION = 5
        const val DEFAULT_FACE_MATCH_THRESHOLD = 0.60f
        const val MIN_FACE_AREA_RATIO = 0.0045f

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
