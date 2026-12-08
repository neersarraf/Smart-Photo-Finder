package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import com.example.SmartPhotoApplication
import com.example.domain.model.PhotoCategory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class DocumentAnalysisResult(
    val category: PhotoCategory,
    val confidence: Float,
    val extractedText: String,
    val labels: List<String>
)

/**
 * Multi-signal offline document classifier combining Google ML Kit Text Recognition v2,
 * ML Kit Image Labeling, EXIF/aspect-ratio heuristics, OCR line geometry variance,
 * and receipt/ID keyword rules.
 */
class OcrDocumentClassifierService(private val context: Context) {

    private val textRecognizerDelegate = lazy { createWorkerTextRecognizer() }
    private val textRecognizer by textRecognizerDelegate

    fun createWorkerTextRecognizer(): TextRecognizer {
        SmartPhotoApplication.ensureMlKitAccelerationStore(context)
        return TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val imageLabelerDelegate = lazy {
        SmartPhotoApplication.ensureMlKitAccelerationStore(context)
        ImageLabeling.getClient(
            ImageLabelerOptions.Builder()
                .setConfidenceThreshold(0.55f)
                .build()
        )
    }
    private val imageLabeler by imageLabelerDelegate

    private val receiptKeywords = Regex(
        "\\b(total|subtotal|invoice|receipt|tax|vat|gst|amount due|balance due|cashier|change due|payment|qty|bill no|order #)\\b|[\\$€£₹]\\s?\\d+[.,]\\d{2}",
        RegexOption.IGNORE_CASE
    )

    private val idCardKeywords = Regex(
        "\\b(passport|driver'?s?\\s*licen[cs]e|identity\\s*card|national\\s*id|date\\s*of\\s*birth|dob|expires|expiry|id\\s*no|identification|aadhaar|pan\\s*card|social\\s*security|citizen)\\b",
        RegexOption.IGNORE_CASE
    )

    private val screenshotPathRegex = Regex(
        "(screenshot|screen_shot|screen\\s*capture|screencap|capture)",
        RegexOption.IGNORE_CASE
    )

    private val handwrittenLabelHints = setOf(
        "handwriting", "writing", "calligraphy", "notebook", "sketch", "drawing", "doodle", "pen", "pencil", "paper"
    )

    private val typedDocLabelHints = setOf(
        "document", "receipt", "invoice", "book", "magazine", "newspaper", "publication", "text", "font", "flyer", "poster", "menu"
    )

    private val whiteboardLabelHints = setOf(
        "whiteboard", "blackboard", "chalkboard", "presentation", "projector"
    )

    fun isObviousScreenshot(fileName: String, folderName: String): Boolean {
        return screenshotPathRegex.containsMatchIn(fileName) ||
            screenshotPathRegex.containsMatchIn(folderName)
    }

    suspend fun analyze(
        bitmap: Bitmap,
        fileName: String,
        folderName: String,
        formatTag: String,
        width: Int,
        height: Int,
        hasExifCamera: Boolean,
        faceCount: Int = 0,
        workerTextRecognizer: TextRecognizer? = null,
        skipImageLabeling: Boolean = false
    ): DocumentAnalysisResult {
        val activeRecognizer = workerTextRecognizer ?: textRecognizer
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val ocrResult: Text? = try {
            activeRecognizer.process(inputImage).await()
        } catch (_: Throwable) {
            null
        }

        val fullText = ocrResult?.text?.trim().orEmpty()
        val blocks = ocrResult?.textBlocks.orEmpty()
        val lines = blocks.flatMap { it.lines }

        // 1. Screenshot detection (zero image-labeler overhead for obvious screenshots)
        val pathMatchesScreenshot = isObviousScreenshot(fileName, folderName)
        val phoneAspectRatio = isPhoneScreenAspectRatio(width, height)
        val uiFormat = formatTag.equals("PNG", ignoreCase = true) || formatTag.equals("WEBP", ignoreCase = true)
        if (pathMatchesScreenshot) {
            return DocumentAnalysisResult(PhotoCategory.SCREENSHOT, 0.96f, fullText, emptyList())
        }
        if (!hasExifCamera && phoneAspectRatio && (uiFormat || fullText.length >= 40)) {
            return DocumentAnalysisResult(PhotoCategory.SCREENSHOT, 0.84f, fullText, emptyList())
        }

        // Fast-path: plain people/portrait photos or high-throughput budget mode skip Image Labeling
        val shouldRunImageLabeler = !skipImageLabeling &&
            (fullText.length >= 16 || (faceCount == 0 && blocks.size >= 2))
        val labels: List<String> = if (shouldRunImageLabeler) {
            try {
                imageLabeler.process(inputImage).await().map { it.text.lowercase() }
            } catch (_: Throwable) {
                emptyList()
            }
        } else {
            emptyList()
        }

        // 2. ID Card & Receipt sub-classification via OCR regex
        val idMatches = idCardKeywords.findAll(fullText).count()
        if (idMatches >= 2 || (idMatches >= 1 && fullText.length in 25..600 && !hasPaperNotebookHint(labels))) {
            return DocumentAnalysisResult(PhotoCategory.ID_CARD, 0.88f, fullText, labels)
        }

        val receiptMatches = receiptKeywords.findAll(fullText).count()
        if (receiptMatches >= 2 || (labels.any { it.contains("receipt") || it.contains("invoice") } && fullText.length >= 20)) {
            return DocumentAnalysisResult(PhotoCategory.RECEIPT_BILL, 0.90f, fullText, labels)
        }

        // 3. Whiteboard detection
        if (labels.any { label -> whiteboardLabelHints.any { label.contains(it) } }) {
            return DocumentAnalysisResult(PhotoCategory.WHITEBOARD, 0.85f, fullText, labels)
        }

        // 4. OCR Line Geometry Analysis (Handwritten vs. Typed Document)
        val lineGeometry = measureLineGeometry(lines)
        val hasHandwrittenLabel = labels.any { l -> handwrittenLabelHints.any { l.contains(it) } }
        val hasTypedLabel = labels.any { l -> typedDocLabelHints.any { l.contains(it) } }
        val hasPaperLabel = labels.any { it.contains("paper") || it.contains("notebook") || it.contains("page") }

        val significantText = fullText.length >= 25 || blocks.size >= 3

        if (significantText) {
            val looksHandwritten =
                (lineGeometry.heightVarianceRatio > 0.34f || lineGeometry.meanAbsAngle > 4.5f) &&
                    (hasHandwrittenLabel || hasPaperLabel || lineGeometry.meanLineConfidence < 0.78f)

            if (looksHandwritten || (labels.any { it.contains("handwriting") || it.contains("calligraphy") })) {
                return DocumentAnalysisResult(
                    category = PhotoCategory.HANDWRITTEN_PAPER,
                    confidence = if (hasHandwrittenLabel) 0.86f else 0.74f,
                    extractedText = fullText,
                    labels = labels
                )
            }

            val looksTyped = lineGeometry.heightVarianceRatio <= 0.30f &&
                lineGeometry.meanAbsAngle <= 4.5f &&
                (hasTypedLabel || hasPaperLabel || fullText.length >= 60 || blocks.size >= 4)

            if (looksTyped) {
                return DocumentAnalysisResult(
                    category = PhotoCategory.TYPED_DOCUMENT,
                    confidence = if (hasTypedLabel) 0.91f else 0.80f,
                    extractedText = fullText,
                    labels = labels
                )
            }
        } else if (hasPaperLabel && (hasHandwrittenLabel || lines.isNotEmpty())) {
            return DocumentAnalysisResult(PhotoCategory.HANDWRITTEN_PAPER, 0.72f, fullText, labels)
        }

        return DocumentAnalysisResult(PhotoCategory.PHOTO, 0.70f, fullText, labels)
    }

    /**
     * Runs OCR on a live camera snapshot and extracts top keywords for FTS5 visual document lookup.
     */
    suspend fun extractSearchKeywords(bitmap: Bitmap): Pair<String, List<String>> {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val text = try {
            textRecognizer.process(inputImage).await().text.trim()
        } catch (_: Throwable) {
            ""
        }
        val stopWords = setOf(
            "the", "and", "for", "with", "that", "this", "from", "have", "your", "are", "was", "were", "will", "not"
        )
        val keywords = text.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 && it !in stopWords }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value * 10 + it.key.length }
            .take(6)
            .map { it.key }
        return text to keywords
    }

    fun close() {
        if (textRecognizerDelegate.isInitialized()) {
            textRecognizer.close()
        }
        if (imageLabelerDelegate.isInitialized()) {
            imageLabeler.close()
        }
    }

    private fun hasPaperNotebookHint(labels: List<String>): Boolean =
        labels.any { it.contains("notebook") || it.contains("handwriting") }

    private fun isPhoneScreenAspectRatio(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val longSide = max(width, height).toFloat()
        val shortSide = min(width, height).toFloat()
        val ratio = longSide / shortSide
        // Common smartphone ratios: 16:9 (1.77), 18:9 (2.0), 19.5:9 (2.16), 20:9 (2.22), 21:9 (2.33)
        return ratio in 1.72f..2.38f
    }

    private data class LineGeometryMetrics(
        val heightVarianceRatio: Float,
        val meanAbsAngle: Float,
        val meanLineConfidence: Float
    )

    private fun measureLineGeometry(lines: List<Text.Line>): LineGeometryMetrics {
        if (lines.isEmpty()) return LineGeometryMetrics(0f, 0f, 1f)
        val heights = lines.mapNotNull { it.boundingBox?.height()?.takeIf { h -> h > 0 }?.toFloat() }
        val heightCv = if (heights.size >= 2) {
            val mean = heights.average().toFloat()
            val variance = heights.map { (it - mean) * (it - mean) }.average().toFloat()
            if (mean > 0f) sqrt(variance) / mean else 0f
        } else {
            0f
        }
        val angles = lines.map { abs(it.angle) }
        val meanAngle = if (angles.isNotEmpty()) angles.average().toFloat() else 0f
        val confidences = lines.mapNotNull { it.confidence }
        val meanConf = if (confidences.isNotEmpty()) confidences.average().toFloat() else 0.85f
        return LineGeometryMetrics(heightCv, meanAngle, meanConf)
    }
}
