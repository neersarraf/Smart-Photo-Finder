package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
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
import kotlin.math.hypot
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
    val faceAreaRatio: Float = 0f
)

/**
 * Offline face detection, facial attribute extraction & 192-D embedding engine:
 * - Step A: Google ML Kit Face Detection (FAST + LANDMARK_MODE_ALL + CLASSIFICATION_MODE_ALL)
 *           for smiling, eyes open, head pose angles, and face scale ratio.
 * - Step B: Uses MobileFaceNet (`assets/models/mobilefacenet.tflite`) via TensorFlow Lite when bundled;
 *           automatically falls back to an illumination-normalized 192-D facial landmark geometry +
 *           4x4 LBP/Sobel gradient appearance descriptor so clustering resists lighting changes.
 * - Step C: Cosine similarity matching & normalized embedding serialization.
 */
class FaceRecognitionService(private val context: Context) {

    private val detectorDelegate = lazy { createWorkerDetector() }
    private val detector by detectorDelegate

    /**
     * Creates an independent ML Kit FaceDetector instance so parallel indexing worker
     * coroutines run across multiple CPU cores without contending on one native queue.
     */
    fun createWorkerDetector(minFaceSize: Float = 0.08f): FaceDetector {
        SmartPhotoApplication.ensureMlKitAccelerationStore(context)
        return FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
                .setMinFaceSize(minFaceSize)
                .build()
        )
    }

    private val tfliteLock = Any()
    @Volatile
    private var tfliteLoaded: Boolean = false
    private var tfliteInterpreter: Interpreter? = null

    val isUsingMobileFaceNetTflite: Boolean
        get() = getOrLoadTfliteInterpreter() != null

    private fun getOrLoadTfliteInterpreter(): Interpreter? {
        if (tfliteLoaded) return tfliteInterpreter
        return synchronized(tfliteLock) {
            if (!tfliteLoaded) {
                tfliteInterpreter = loadMobileFaceNetIfPresent()
                tfliteLoaded = true
            }
            tfliteInterpreter
        }
    }

    private fun loadMobileFaceNetIfPresent(): Interpreter? {
        return try {
            val afd = context.assets.openFd(MODEL_ASSET_PATH)
            val buffer: MappedByteBuffer = FileInputStream(afd.fileDescriptor).use { fis ->
                fis.channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
            }
            afd.close()
            Interpreter(buffer, Interpreter.Options().apply { setNumThreads(2) })
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun detectAndEmbed(
        bitmap: Bitmap,
        workerDetector: FaceDetector? = null
    ): List<DetectedFaceEmbedding> {
        val activeDetector = workerDetector ?: detector
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val faces = try {
            activeDetector.process(inputImage).await()
        } catch (_: Throwable) {
            emptyList()
        }
        if (faces.isEmpty()) return emptyList()

        val imgW = bitmap.width.toFloat().coerceAtLeast(1f)
        val imgH = bitmap.height.toFloat().coerceAtLeast(1f)

        return faces.mapNotNull { face ->
            val box = face.boundingBox
            // Keep group-photo faces while filtering extreme profile angles
            if (box.width() < 20 || box.height() < 20) return@mapNotNull null
            if (abs(face.headEulerAngleY) > 54f || abs(face.headEulerAngleZ) > 54f) return@mapNotNull null

            val cropped = cropFaceSafe(bitmap, box) ?: return@mapNotNull null
            val embedding = try {
                runTfliteEmbedding(cropped) ?: computeLandmarkAppearanceEmbedding(face, cropped)
            } finally {
                if (cropped !== bitmap) cropped.recycle()
            }

            val normW = (box.width() / imgW).coerceIn(0.01f, 1f)
            val normH = (box.height() / imgH).coerceIn(0.01f, 1f)

            DetectedFaceEmbedding(
                boxLeft = (box.left / imgW).coerceIn(0f, 1f),
                boxTop = (box.top / imgH).coerceIn(0f, 1f),
                boxWidth = normW,
                boxHeight = normH,
                embedding = normalizeL2(embedding),
                smilingProb = face.smilingProbability ?: -1f,
                leftEyeOpenProb = face.leftEyeOpenProbability ?: -1f,
                rightEyeOpenProb = face.rightEyeOpenProbability ?: -1f,
                headYaw = face.headEulerAngleY,
                headRoll = face.headEulerAngleZ,
                faceAreaRatio = (normW * normH).coerceIn(0f, 1f)
            )
        }
    }

    private fun cropFaceSafe(source: Bitmap, box: Rect): Bitmap? {
        val left = box.left.coerceIn(0, source.width - 1)
        val top = box.top.coerceIn(0, source.height - 1)
        val right = box.right.coerceIn(left + 1, source.width)
        val bottom = box.bottom.coerceIn(top + 1, source.height)
        val w = right - left
        val h = bottom - top
        if (w < 8 || h < 8) return null
        return try {
            val crop = Bitmap.createBitmap(source, left, top, w, h)
            val resized = Bitmap.createScaledBitmap(crop, INPUT_SIZE, INPUT_SIZE, true)
            if (resized !== crop) crop.recycle()
            resized
        } catch (_: Throwable) {
            null
        }
    }

    private fun runTfliteEmbedding(face112: Bitmap): FloatArray? {
        val interpreter = getOrLoadTfliteInterpreter() ?: return null
        return try {
            val inputBuffer = ByteBuffer.allocateDirect(4 * INPUT_SIZE * INPUT_SIZE * 3)
                .order(ByteOrder.nativeOrder())
            val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
            face112.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
            for (pixel in pixels) {
                val r = ((pixel shr 16) and 0xFF)
                val g = ((pixel shr 8) and 0xFF)
                val b = (pixel and 0xFF)
                inputBuffer.putFloat((r - 127.5f) / 128.0f)
                inputBuffer.putFloat((g - 127.5f) / 128.0f)
                inputBuffer.putFloat((b - 127.5f) / 128.0f)
            }
            val outputShape = interpreter.getOutputTensor(0).shape()
            val dim = outputShape.lastOrNull()?.takeIf { it > 0 } ?: EMBEDDING_DIM
            val output = Array(1) { FloatArray(dim) }
            synchronized(tfliteLock) {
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
     * Deterministic 192-D on-device facial descriptor built from:
     * - Part 1 (dims 0..63): Pose-normalized ML Kit landmark positions & pairwise geometric ratios.
     * - Part 2 (dims 64..191): Illumination-normalized (zero-mean/unit-std) 4x4 grid of
     *   Local Binary Pattern (LBP) micro-texture responses + oriented Sobel gradients + relative contrast,
     *   providing stronger stability across indoor/outdoor lighting shifts.
     */
    private fun computeLandmarkAppearanceEmbedding(face: Face, face112: Bitmap): FloatArray {
        val vec = FloatArray(EMBEDDING_DIM)
        val box = face.boundingBox
        val bw = box.width().toFloat().coerceAtLeast(1f)
        val bh = box.height().toFloat().coerceAtLeast(1f)
        val cx = box.exactCenterX()
        val cy = box.exactCenterY()

        // Part 1 (dims 0..63): Pose-normalized landmark positions & pairwise geometric ratios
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
        // Pairwise normalized landmark distances (strongest identity geometry cues)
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

        // Part 2 (dims 64..191): Illumination-normalized 4x4 grid of LBP + Sobel gradients + tone
        val totalPx = INPUT_SIZE * INPUT_SIZE
        val pixels = IntArray(totalPx)
        face112.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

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
        val cellSize = INPUT_SIZE / grid
        var outIdx = 64
        for (gr in 0 until grid) {
            for (gc in 0 until grid) {
                val yStart = (gr * cellSize).coerceAtLeast(2)
                val yEnd = ((gr + 1) * cellSize).coerceAtMost(INPUT_SIZE - 2)
                val xStart = (gc * cellSize).coerceAtLeast(2)
                val xEnd = ((gc + 1) * cellSize).coerceAtMost(INPUT_SIZE - 2)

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
                    val rowOffset = py * INPUT_SIZE
                    val prevRow = (py - 2) * INPUT_SIZE
                    val nextRow = (py + 2) * INPUT_SIZE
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

                        // Illumination-invariant LBP micro-structure comparisons
                        if (top >= center) lbpTop += 1f
                        if (bottom >= center) lbpTop -= 0.5f
                        if (right >= center) lbpRight += 1f
                        if (left >= center) lbpRight -= 0.5f
                        if (topLeft >= center && botRight >= center) lbpDiagA += 1f
                        if (topRight >= center && botLeft >= center) lbpDiagB += 1f

                        // Oriented Sobel-like gradient magnitudes
                        sumGx += abs(right - left)
                        sumGy += abs(bottom - top)
                        sumNormLum += center

                        val color = pixels[rowOffset + px]
                        val r = Color.red(color).toFloat()
                        val b = Color.blue(color).toFloat()
                        sumChromaDiff += (r - b) / 255f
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
        synchronized(tfliteLock) {
            tfliteInterpreter?.close()
            tfliteInterpreter = null
            tfliteLoaded = false
        }
    }

    companion object {
        const val MODEL_ASSET_PATH = "models/mobilefacenet.tflite"
        const val INPUT_SIZE = 112
        const val EMBEDDING_DIM = 192

        fun normalizeL2(vector: FloatArray): FloatArray {
            var sumSq = 0.0
            for (v in vector) sumSq += (v * v).toDouble()
            val norm = sqrt(sumSq).toFloat()
            if (norm <= 1e-8f) return vector
            return FloatArray(vector.size) { i -> vector[i] / norm }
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
    }
}
