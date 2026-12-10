package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.data.local.IndexedPhotoEntity
import com.example.data.local.SmartPhotoDao
import com.example.domain.model.PhotoCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt

data class SimilarSearchResult(
    val matchedPhotoIds: List<Long>,
    val summaryLabel: String,
    val detectedTopic: String? = null
)

/**
 * 100% On-Device Hybrid Similarity Engine for Screenshots, Documents, and Photos.
 *
 * Combines:
 * 1) Smart Document/Screenshot Template Detection (Marksheets, UPI Payments, Receipts, Tickets,
 *    ID Cards, Admit Cards, Chats, Study Notes)
 * 2) OCR Keyword TF-IDF Cosine Similarity (ignores boilerplate stopwords & random digits so
 *    different semesters/dates of the same document type still rank together)
 * 3) Compact 64-bit structural dHash + 6-channel color/brightness layout signature (lazily cached
 *    in Room so repeated lookups are instant, and works even on text-light screenshots & photos)
 */
object SimilarPhotoEngine {

    private enum class DocTopic(
        val label: String,
        val strongTerms: Set<String>,
        val supportingTerms: Set<String>
    ) {
        MARKSHEET(
            label = "Marksheets & Results",
            strongTerms = setOf(
                "marksheet", "marks", "grade", "grades", "cgpa", "sgpa", "gpa", "semester",
                "transcript", "examination", "result", "division", "percentage", "cbse", "icse",
                "university", "board", "roll", "enrollment", "enrolment", "subject", "subjects",
                "obtained", "practical", "theory", "credits", "credit", "passed", "pass", "distinction",
                "matriculation", "intermediate", "bachelor", "degree", "diploma", "college", "school"
            ),
            supportingTerms = setOf(
                "total", "max", "min", "code", "name", "student", "father", "mother", "year",
                "internal", "external", "status", "remark", "remarks", "certificate", "statement"
            )
        ),
        ADMIT_CARD(
            label = "Admit Cards & Hall Tickets",
            strongTerms = setOf(
                "admit", "hall", "ticket", "invigilator", "reporting", "examination", "centre",
                "center", "candidate", "roll", "shift", "timing", "gate", "instructions", "entrance"
            ),
            supportingTerms = setOf("date", "time", "venue", "signature", "photo", "id")
        ),
        UPI_PAYMENT(
            label = "UPI & Bank Payments",
            strongTerms = setOf(
                "upi", "utr", "paid", "payment", "successful", "phonepe", "paytm", "gpay",
                "bhim", "debited", "credited", "transaction", "imps", "neft", "rtgs", "ifsc",
                "banking", "transfer", "rupees", "inr", "wallet", "cashback", "ref", "reference"
            ),
            supportingTerms = setOf("bank", "account", "completed", "sent", "received", "balance", "via")
        ),
        RECEIPT_BILL(
            label = "Receipts & Bills",
            strongTerms = setOf(
                "invoice", "receipt", "gst", "gstin", "cgst", "sgst", "subtotal", "tax",
                "bill", "billing", "mrp", "discount", "order", "delivered", "shipment", "qty",
                "quantity", "amount", "payable", "cash", "memo", "amazon", "flipkart", "swiggy", "zomato"
            ),
            supportingTerms = setOf("total", "price", "item", "items", "store", "date", "paid", "summary")
        ),
        TICKET_BOOKING(
            label = "Tickets & Travel",
            strongTerms = setOf(
                "pnr", "boarding", "flight", "train", "irctc", "coach", "berth", "seat",
                "departure", "arrival", "airline", "indigo", "vistara", "express", "passenger",
                "ticket", "booking", "check", "terminal", "baggage", "itinerary", "hotel", "checkin"
            ),
            supportingTerms = setOf("confirmed", "cnf", "rac", "date", "time", "from", "gate")
        ),
        ID_CARD(
            label = "ID Cards",
            strongTerms = setOf(
                "aadhaar", "aadhar", "uidai", "permanent", "pan", "passport", "driving", "licence",
                "license", "voter", "election", "government", "republic", "dob", "identity",
                "nationality", "citizenship", "employee", "card"
            ),
            supportingTerms = setOf("birth", "male", "female", "address", "number", "valid", "issue")
        ),
        STUDY_NOTES(
            label = "Notes & Study",
            strongTerms = setOf(
                "chapter", "theorem", "formula", "definition", "lecture", "syllabus", "assignment",
                "exercise", "solution", "question", "answer", "diagram", "equation", "proof",
                "example", "notes", "summary", "unit", "module", "topic", "algorithm"
            ),
            supportingTerms = setOf("page", "part", "step", "steps", "given", "find", "hence")
        ),
        CHAT_SCREEN(
            label = "Chats & Messages",
            strongTerms = setOf(
                "typing", "online", "forwarded", "whatsapp", "telegram", "instagram", "messages",
                "unread", "replied", "status", "last", "seen", "message", "chat", "chats", "group"
            ),
            supportingTerms = setOf("today", "yesterday", "delivered", "sent", "call", "voice")
        )
    }

    private val stopWords = setOf(
        "the", "and", "for", "with", "this", "that", "from", "have", "your", "you", "are",
        "was", "were", "will", "not", "but", "can", "all", "any", "one", "two", "out", "new",
        "use", "get", "set", "see", "now", "way", "may", "day", "per", "has", "had", "its",
        "img", "jpg", "jpeg", "png", "webp", "screenshot", "screenshots", "photo", "image",
        "dcim", "camera", "pictures", "android", "com", "www", "http", "https"
    )

    suspend fun findSimilarToPhoto(
        context: Context,
        reference: IndexedPhotoEntity,
        allPhotos: List<IndexedPhotoEntity>,
        dao: SmartPhotoDao,
        ocrClassifier: OcrDocumentClassifierService
    ): SimilarSearchResult = withContext(Dispatchers.Default) {
        if (allPhotos.size <= 1) {
            return@withContext SimilarSearchResult(
                matchedPhotoIds = listOf(reference.id),
                summaryLabel = "Similar to ${reference.fileName}"
            )
        }

        // Ensure reference has OCR text if it wasn't OCR-indexed yet
        var refText = reference.ocrText
        if (refText.isBlank() && !reference.ocrIndexed) {
            val bmp = BitmapSafeDecoder.decodeFastThumbnail(context, Uri.parse(reference.contentUri), maxDimension = 960)
            if (bmp != null) {
                try {
                    refText = ocrClassifier.analyze(
                        bitmap = bmp,
                        fileName = reference.fileName,
                        folderName = reference.folderName,
                        formatTag = reference.formatTag,
                        width = reference.width,
                        height = reference.height,
                        hasExifCamera = reference.hasExifCamera,
                        skipImageLabeling = true
                    ).extractedText
                } finally {
                    bmp.recycle()
                }
            }
        }

        val refSig = ensureVisualSignature(context, reference, dao)
        rankSimilarPhotos(
            context = context,
            refPhotoId = reference.id,
            refText = refText,
            refCategory = reference.effectiveCategory,
            refWidth = reference.width,
            refHeight = reference.height,
            refFolder = reference.folderName,
            refSig = refSig,
            refDisplayLabel = reference.fileName,
            allPhotos = allPhotos,
            dao = dao
        )
    }

    suspend fun findSimilarToUri(
        context: Context,
        referenceUri: Uri,
        allPhotos: List<IndexedPhotoEntity>,
        dao: SmartPhotoDao,
        ocrClassifier: OcrDocumentClassifierService
    ): SimilarSearchResult = withContext(Dispatchers.Default) {
        if (allPhotos.isEmpty()) {
            return@withContext SimilarSearchResult(emptyList(), "No indexed photos to compare yet")
        }

        val bitmap = BitmapSafeDecoder.decodeFastThumbnail(context, referenceUri, maxDimension = 960)
            ?: return@withContext SimilarSearchResult(emptyList(), "Could not read selected image")

        val refWidth = bitmap.width
        val refHeight = bitmap.height
        val refSig = computeVisualSignatureFromBitmap(bitmap)
        val docAnalysis = try {
            ocrClassifier.analyze(
                bitmap = bitmap,
                fileName = "Reference",
                folderName = "Screenshots",
                formatTag = "PNG",
                width = refWidth,
                height = refHeight,
                hasExifCamera = false,
                skipImageLabeling = true
            )
        } finally {
            bitmap.recycle()
        }

        // Check if this URI already corresponds to an indexed photo so we put it first if present
        val uriStr = referenceUri.toString()
        val matchingIndexed = allPhotos.firstOrNull { it.contentUri == uriStr }

        rankSimilarPhotos(
            context = context,
            refPhotoId = matchingIndexed?.id,
            refText = docAnalysis.extractedText,
            refCategory = matchingIndexed?.effectiveCategory ?: docAnalysis.category,
            refWidth = matchingIndexed?.width ?: refWidth,
            refHeight = matchingIndexed?.height ?: refHeight,
            refFolder = matchingIndexed?.folderName ?: "",
            refSig = refSig,
            refDisplayLabel = matchingIndexed?.fileName ?: "Selected Photo",
            allPhotos = allPhotos,
            dao = dao
        )
    }

    private suspend fun rankSimilarPhotos(
        context: Context,
        refPhotoId: Long?,
        refText: String,
        refCategory: PhotoCategory,
        refWidth: Int,
        refHeight: Int,
        refFolder: String,
        refSig: String,
        refDisplayLabel: String,
        allPhotos: List<IndexedPhotoEntity>,
        dao: SmartPhotoDao
    ): SimilarSearchResult {
        val refTokens = tokenizeForSimilarity(refText)
        val refTopicPair = detectDominantTopic(refTokens)
        val refTopic = refTopicPair?.first
        val refTopicStrength = refTopicPair?.second ?: 0f
        val refHasRichText = refTokens.size >= 4
        val refIsDocOrScreen = refCategory.isDocumentType || refCategory == PhotoCategory.SCREENSHOT
        val refAspect = if (refHeight > 0) refWidth.toFloat() / refHeight.toFloat() else 0f

        // Compute inverse document frequency across library so rare domain words (e.g., "marksheet", "sgpa", "cbse") weigh more
        val docFreq = HashMap<String, Int>(256)
        val candidateTokensMap = HashMap<Long, Map<String, Int>>(allPhotos.size)
        for (p in allPhotos) {
            if (p.ocrText.isNotBlank()) {
                val tMap = tokenizeForSimilarity(p.ocrText)
                if (tMap.isNotEmpty()) {
                    candidateTokensMap[p.id] = tMap
                    for (term in tMap.keys) {
                        docFreq[term] = (docFreq[term] ?: 0) + 1
                    }
                }
            }
        }
        val totalDocs = (candidateTokensMap.size + 1).toFloat()

        // First pass: fast metadata + text + cached visual scoring
        val preliminary = mutableListOf<Pair<IndexedPhotoEntity, Float>>()
        val needVisualCompute = mutableListOf<IndexedPhotoEntity>()

        for (candidate in allPhotos) {
            if (candidate.id == refPhotoId) continue

            val candTokens = candidateTokensMap[candidate.id].orEmpty()
            val candIsDocOrScreen = candidate.effectiveCategory.isDocumentType ||
                candidate.effectiveCategory == PhotoCategory.SCREENSHOT

            val textSim = if (refHasRichText && candTokens.isNotEmpty()) {
                computeWeightedCosine(refTokens, candTokens, docFreq, totalDocs)
            } else {
                0f
            }

            val topicSim = if (refTopic != null && candTokens.isNotEmpty()) {
                scoreTopicMatch(refTopic, candTokens)
            } else {
                0f
            }

            // Visual similarity if signature already cached
            val cachedVisualSim = if (refSig.isNotEmpty() && candidate.visualSignature.isNotEmpty()) {
                compareVisualSignatures(refSig, candidate.visualSignature)
            } else {
                -1f
            }

            // If we don't have a cached signature yet and either text is sparse or candidate is plausibly related, schedule lazy visual signature
            if (cachedVisualSim < 0f && refSig.isNotEmpty()) {
                val sameBucket = (refIsDocOrScreen == candIsDocOrScreen) ||
                    (refCategory == candidate.effectiveCategory) ||
                    (refFolder.isNotBlank() && refFolder.equals(candidate.folderName, ignoreCase = true))
                if (sameBucket && needVisualCompute.size < 90) {
                    needVisualCompute.add(candidate)
                }
            }

            val visualSim = if (cachedVisualSim >= 0f) cachedVisualSim else 0f
            val combined = combineSimilarityScore(
                refHasRichText = refHasRichText,
                refTopicStrength = refTopicStrength,
                textSim = textSim,
                topicSim = topicSim,
                visualSim = visualSim,
                sameCategory = candidate.effectiveCategory == refCategory,
                bothDocOrScreen = refIsDocOrScreen && candIsDocOrScreen,
                aspectClose = isAspectClose(refAspect, candidate.width, candidate.height)
            )
            preliminary.add(candidate to combined)
        }

        // Compute visual signatures lazily for up to 90 un-cached photos in the same bucket (takes ~250ms total)
        val freshlyComputedSigs = HashMap<Long, String>(needVisualCompute.size)
        for (cand in needVisualCompute) {
            val sig = ensureVisualSignature(context, cand, dao)
            if (sig.isNotEmpty()) {
                freshlyComputedSigs[cand.id] = sig
            }
        }

        // Final pass incorporating freshly computed visual signatures
        val scored = mutableListOf<Pair<Long, Float>>()
        for ((cand, _) in preliminary) {
            val candTokens = candidateTokensMap[cand.id].orEmpty()
            val candIsDocOrScreen = cand.effectiveCategory.isDocumentType ||
                cand.effectiveCategory == PhotoCategory.SCREENSHOT

            val textSim = if (refHasRichText && candTokens.isNotEmpty()) {
                computeWeightedCosine(refTokens, candTokens, docFreq, totalDocs)
            } else {
                0f
            }
            val topicSim = if (refTopic != null && candTokens.isNotEmpty()) {
                scoreTopicMatch(refTopic, candTokens)
            } else {
                0f
            }
            val candSig = cand.visualSignature.ifEmpty { freshlyComputedSigs[cand.id].orEmpty() }
            val visualSim = if (refSig.isNotEmpty() && candSig.isNotEmpty()) {
                compareVisualSignatures(refSig, candSig)
            } else {
                0f
            }

            val score = combineSimilarityScore(
                refHasRichText = refHasRichText,
                refTopicStrength = refTopicStrength,
                textSim = textSim,
                topicSim = topicSim,
                visualSim = visualSim,
                sameCategory = cand.effectiveCategory == refCategory,
                bothDocOrScreen = refIsDocOrScreen && candIsDocOrScreen,
                aspectClose = isAspectClose(refAspect, cand.width, cand.height)
            )

            // Precision gate: prevent unrelated photos from creeping in
            val minThreshold = when {
                refTopic != null && refTopicStrength >= 0.45f -> 0.30f
                refHasRichText -> 0.28f
                else -> 0.56f
            }

            if (score >= minThreshold) {
                scored.add(cand.id to score)
            }
        }

        val rankedIds = buildList {
            if (refPhotoId != null) add(refPhotoId)
            scored.sortedByDescending { it.second }
                .take(80)
                .forEach { add(it.first) }
        }

        val label = when {
            refTopic != null && rankedIds.size > 1 -> "Similar · ${refTopic.label} (${rankedIds.size})"
            rankedIds.size > 1 -> "Similar to ${refDisplayLabel.take(18)} (${rankedIds.size})"
            else -> "No closely similar photos found"
        }

        return SimilarSearchResult(
            matchedPhotoIds = if (rankedIds.size > 1 || refPhotoId == null) rankedIds else emptyList(),
            summaryLabel = label,
            detectedTopic = refTopic?.label
        )
    }

    private fun combineSimilarityScore(
        refHasRichText: Boolean,
        refTopicStrength: Float,
        textSim: Float,
        topicSim: Float,
        visualSim: Float,
        sameCategory: Boolean,
        bothDocOrScreen: Boolean,
        aspectClose: Boolean
    ): Float {
        val structuralBonus = (if (sameCategory) 0.06f else 0f) +
            (if (bothDocOrScreen) 0.04f else 0f) +
            (if (aspectClose) 0.04f else 0f)

        return when {
            refTopicStrength >= 0.45f -> {
                // Document/template screenshot (e.g., Marksheet, UPI, Receipt, Admit Card)
                // Template match + OCR similarity dominate so different semesters/merchants still match cleanly
                (topicSim * 0.52f + textSim * 0.30f + visualSim * 0.18f + structuralBonus).coerceIn(0f, 1f)
            }
            refHasRichText -> {
                // Text-rich screenshot or note without a specific predefined template
                (textSim * 0.58f + topicSim * 0.12f + visualSim * 0.26f + structuralBonus).coerceIn(0f, 1f)
            }
            else -> {
                // Text-light screenshot or normal photo: rely primarily on visual layout & color structure
                (visualSim * 0.84f + structuralBonus + textSim * 0.10f).coerceIn(0f, 1f)
            }
        }
    }

    private fun isAspectClose(refAspect: Float, w: Int, h: Int): Boolean {
        if (refAspect <= 0f || w <= 0 || h <= 0) return false
        val a = w.toFloat() / h.toFloat()
        return abs(refAspect - a) <= 0.18f
    }

    private fun tokenizeForSimilarity(raw: String): Map<String, Int> {
        if (raw.isBlank()) return emptyMap()
        val counts = HashMap<String, Int>()
        val parts = raw.lowercase().split(Regex("[^a-z]+"))
        for (p in parts) {
            if (p.length < 3 || p.length > 24) continue
            if (p in stopWords) continue
            counts[p] = (counts[p] ?: 0) + 1
        }
        return counts
    }

    private fun detectDominantTopic(tokens: Map<String, Int>): Pair<DocTopic, Float>? {
        if (tokens.isEmpty()) return null
        var bestTopic: DocTopic? = null
        var bestScore = 0f
        for (topic in DocTopic.entries) {
            val score = scoreTopicMatch(topic, tokens)
            if (score > bestScore) {
                bestScore = score
                bestTopic = topic
            }
        }
        return if (bestTopic != null && bestScore >= 0.35f) bestTopic to bestScore else null
    }

    private fun scoreTopicMatch(topic: DocTopic, tokens: Map<String, Int>): Float {
        if (tokens.isEmpty()) return 0f
        var strongHits = 0
        var supportHits = 0
        for (term in tokens.keys) {
            if (term in topic.strongTerms) {
                strongHits++
            } else if (term in topic.supportingTerms) {
                supportHits++
            }
        }
        if (strongHits == 0) return 0f
        // 2+ strong terms (e.g. "marksheet" + "grade" or "roll" + "semester") => high confidence!
        val raw = (strongHits * 0.28f) + (min(supportHits, 4) * 0.08f)
        return raw.coerceIn(0f, 1f)
    }

    private fun computeWeightedCosine(
        a: Map<String, Int>,
        b: Map<String, Int>,
        docFreq: Map<String, Int>,
        totalDocs: Float
    ): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        var dot = 0f
        var normA = 0f
        var normB = 0f

        for ((term, cntA) in a) {
            val idf = ln((totalDocs + 1f) / ((docFreq[term] ?: 1) + 1f)) + 1f
            val wA = (1f + ln(cntA.toFloat())) * idf
            normA += wA * wA
            val cntB = b[term]
            if (cntB != null) {
                val wB = (1f + ln(cntB.toFloat())) * idf
                dot += wA * wB
            }
        }
        if (dot <= 0f) return 0f

        for ((term, cntB) in b) {
            val idf = ln((totalDocs + 1f) / ((docFreq[term] ?: 1) + 1f)) + 1f
            val wB = (1f + ln(cntB.toFloat())) * idf
            normB += wB * wB
        }

        val denom = sqrt(normA) * sqrt(normB)
        return if (denom > 0f) (dot / denom).coerceIn(0f, 1f) else 0f
    }

    private suspend fun ensureVisualSignature(
        context: Context,
        photo: IndexedPhotoEntity,
        dao: SmartPhotoDao
    ): String {
        if (photo.visualSignature.length == 28) return photo.visualSignature
        val bmp = BitmapSafeDecoder.decodeFastThumbnail(context, Uri.parse(photo.contentUri), maxDimension = 96)
            ?: return ""
        val sig = try {
            computeVisualSignatureFromBitmap(bmp)
        } finally {
            bmp.recycle()
        }
        if (sig.isNotEmpty()) {
            runCatching { dao.updateVisualSignature(photo.id, sig) }
        }
        return sig
    }

    /**
     * Produces a compact 28-hex-char fingerprint:
     * - 16 hex chars (64 bits): 9x8 horizontal gradient difference hash (layout/structure)
     * - 12 hex chars (6 bytes): avg R, avg G, avg B, avg Luma, avg Saturation, light-pixel ratio
     */
    fun computeVisualSignatureFromBitmap(bitmap: Bitmap): String {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        return try {
            val pixels = IntArray(9 * 8)
            scaled.getPixels(pixels, 0, 9, 0, 0, 9, 8)
            val luma = IntArray(9 * 8)

            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var lSum = 0L
            var sSum = 0L
            var brightCount = 0

            for (i in pixels.indices) {
                val c = pixels[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val y = (r * 299 + g * 587 + b * 114) / 1000
                luma[i] = y
                rSum += r
                gSum += g
                bSum += b
                lSum += y
                val mx = maxOf(r, g, b)
                val mn = minOf(r, g, b)
                val sat = if (mx > 0) ((mx - mn) * 255) / mx else 0
                sSum += sat
                if (y >= 205) brightCount++
            }

            var hashBits = 0L
            var bitIdx = 0
            for (row in 0 until 8) {
                val rowOff = row * 9
                for (col in 0 until 8) {
                    if (luma[rowOff + col] > luma[rowOff + col + 1]) {
                        hashBits = hashBits or (1L shl bitIdx)
                    }
                    bitIdx++
                }
            }

            val n = pixels.size.toLong()
            val avgR = ((rSum / n).toInt()).coerceIn(0, 255)
            val avgG = ((gSum / n).toInt()).coerceIn(0, 255)
            val avgB = ((bSum / n).toInt()).coerceIn(0, 255)
            val avgL = ((lSum / n).toInt()).coerceIn(0, 255)
            val avgS = ((sSum / n).toInt()).coerceIn(0, 255)
            val brightByte = ((brightCount * 255) / pixels.size).coerceIn(0, 255)

            String.format(
                java.util.Locale.US,
                "%016x%02x%02x%02x%02x%02x%02x",
                hashBits,
                avgR,
                avgG,
                avgB,
                avgL,
                avgS,
                brightByte
            )
        } catch (_: Throwable) {
            ""
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    private fun compareVisualSignatures(sigA: String, sigB: String): Float {
        if (sigA.length != 28 || sigB.length != 28) return 0f
        return try {
            val hashA = java.lang.Long.parseUnsignedLong(sigA.substring(0, 16), 16)
            val hashB = java.lang.Long.parseUnsignedLong(sigB.substring(0, 16), 16)
            val hamming = java.lang.Long.bitCount(hashA xor hashB)
            val dHashSim = 1f - (hamming / 64f)

            var colorDiffSum = 0
            for (i in 0 until 6) {
                val off = 16 + i * 2
                val aVal = sigA.substring(off, off + 2).toInt(16)
                val bVal = sigB.substring(off, off + 2).toInt(16)
                colorDiffSum += abs(aVal - bVal)
            }
            val colorSim = 1f - (colorDiffSum / (6f * 255f))
            (dHashSim * 0.62f + colorSim * 0.38f).coerceIn(0f, 1f)
        } catch (_: Throwable) {
            0f
        }
    }
}
