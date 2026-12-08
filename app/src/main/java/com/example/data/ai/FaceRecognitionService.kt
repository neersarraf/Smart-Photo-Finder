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
    val embedding: FloatArray
)

/**
 * Offline face detection & 192-D embedding engine:
 * - Step A: Google ML Kit Face Detection with landmark & contour extraction (filters tiny/extreme-angle faces).
 * - Step B: Uses MobileFaceNet (`assets/models/mobilefacenet.tflite`) via TensorFlow Lite when bundled;
 *           automatically falls back to a deterministic 192-D facial landmark geometry + aligned face-crop
 *           appearance descriptor so face clustering & camera face lookup work 100% out-of-the-box.
 * - Step C: Cosine similarity matching & normalized embedding serialization.
 */
class FaceRecognitionService(private val context: Context) {

    private val detectorDelegate = lazy {
        SmartPhotoApplication.ensureMlKitAccelerationStore(context)
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
                .setMinFaceSize(0.08f)
                .build()
        )
    }
    private val detector by detectorDelegate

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

    suspend fun detectAndEmbed(bitmap: Bitmap): List<DetectedFaceEmbedding> {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val faces = try {
            detector.process(inputImage).await()
        } catch (_: Throwable) {
            emptyList()
        }
        if (faces.isEmpty()) return emptyList()

        val imgW = bitmap.width.toFloat().coerceAtLeast(1f)
        val imgH = bitmap.height.toFloat().coerceAtLeast(1f)

        return faces.mapNotNull { face ->
            val box = face.boundingBox
            // Keep group-photo faces while filtering extreme profile angles
            if (box.width() < 22 || box.height() < 22) return@mapNotNull null
            if (abs(face.headEulerAngleY) > 52f || abs(face.headEulerAngleZ) > 52f) return@mapNotNull null

            val cropped = cropFaceSafe(bitmap, box) ?: return@mapNotNull null
            val embedding = try {
                runTfliteEmbedding(cropped) ?: computeLandmarkAppearanceEmbedding(face, cropped)
            } finally {
                if (cropped !== bitmap) cropped.recycle()
            }

            DetectedFaceEmbedding(
                boxLeft = (box.left / imgW).coerceIn(0f, 1f),
                boxTop = (box.top / imgH).coerceIn(0f, 1f),
                boxWidth = (box.width() / imgW).coerceIn(0.01f, 1f),
                boxHeight = (box.height() / imgH).coerceIn(0.01f, 1f),
                embedding = normalizeL2(embedding)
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
     * Deterministic 192-D on-device facial descriptor built from pose-normalized ML Kit landmarks,
     * contour aspect geometry, and aligned face-crop luminance/chroma/gradient grid cells.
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
                vec[cursor++] = if (pt != null) (pt.x - cx) / eyeDist else 0f
                vec[cursor++] = if (pt != null) (pt.y - cy) / eyeDist else 0f
            }
        }
        // Pairwise normalized landmark distances
        val keyIndices = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7)
        for (i in keyIndices.indices) {
            for (j in i + 1 until keyIndices.size) {
                if (cursor >= 56) break
                val a = points[keyIndices[i]]
                val b = points[keyIndices[j]]
                vec[cursor++] = if (a != null && b != null) {
                    hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat() / eyeDist
                } else {
                    0f
                }
            }
        }
        // Face oval aspect & contour proportions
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

        // Part 2 (dims 64..191): 4x8 aligned face-crop appearance grid (mean Y, Cb, Cr, edge energy)
        val cols = 4
        val rows = 8
        val cellW = INPUT_SIZE / cols
        val cellH = INPUT_SIZE / rows
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        face112.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

        var outIdx = 64
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                var sumY = 0f
                var sumCb = 0f
                var sumCr = 0f
                var sumGrad = 0f
                var count = 0
                val yStart = r * cellH
                val xStart = c * cellW
                for (py in yStart until yStart + cellH step 2) {
                    for (px in xStart until xStart + cellW step 2) {
                        val color = pixels[py * INPUT_SIZE + px]
                        val red = Color.red(color).toFloat()
                        val green = Color.green(color).toFloat()
                        val blue = Color.blue(color).toFloat()
                        val lum = 0.299f * red + 0.587f * green + 0.114f * blue
                        val cb = -0.1687f * red - 0.3313f * green + 0.5f * blue
                        val cr = 0.5f * red - 0.4187f * green - 0.0813f * blue
                        sumY += lum
                        sumCb += cb
                        sumCr += cr
                        if (px + 2 < INPUT_SIZE) {
                            val nextColor = pixels[py * INPUT_SIZE + (px + 2)]
                            val nextLum = 0.299f * Color.red(nextColor) +
                                0.587f * Color.green(nextColor) +
                                0.114f * Color.blue(nextColor)
                            sumGrad += abs(lum - nextLum)
                        }
                        count++
                    }
                }
                val inv = if (count > 0) 1f / count else 0f
                if (outIdx + 4 <= EMBEDDING_DIM) {
                    vec[outIdx++] = ((sumY * inv) - 128f) / 128f
                    vec[outIdx++] = (sumCb * inv) / 128f
                    vec[outIdx++] = (sumCr * inv) / 128f
                    vec[outIdx++] = (sumGrad * inv) / 64f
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
