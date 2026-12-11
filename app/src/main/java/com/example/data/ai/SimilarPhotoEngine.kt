package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.data.local.FtsRecord
import com.example.data.local.IndexedPhotoEntity
import com.example.data.local.SmartPhotoDao
import com.example.data.local.SmartPhotoDatabase
import com.example.domain.model.PhotoCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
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
 * 1) Smart Document/Screenshot Template Detection (Marksheets, Admit Cards, UPI Payments,
 *    Receipts, Tickets, ID Cards, Study Notes, Chats) with Cross-Topic Guard so unrelated
 *    document types never pollute results.
 * 2) Parallel On-Demand ML Kit OCR Turbo-Scan: if the user runs Find Similar on a screenshot
 *    (like a marksheet) before full background indexing finishes, scans up to 240 unindexed
 *    screenshots/docs in parallel (~2-4s) and caches OCR + FTS + visual signatures in Room.
 * 3) OCR Keyword TF-IDF Cosine Similarity + 64-bit structural dHash & 6-channel color layout.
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
                "marksheet", "marks", "grade", "grades", "cgpa", "sgpa", "gpa", "semester", "sem",
                "transcript", "examination", "exam", "result", "results", "division", "percentage",
                "percent", "cbse", "icse", "bseb", "upmsp", "rbse", "ncert", "university", "board",
                "roll", "enrollment", "enrolment", "registration", "subject", "subjects", "obtained",
                "practical", "theory", "credits", "credit", "passed", "pass", "distinction",
                "matriculation", "intermediate", "bachelor", "degree", "diploma", "college", "school",
                "ssc", "hsc", "scorecard", "percentile", "aggregate", "btech", "bsc", "bcom", "bca", "mca"
            ),
            supportingTerms = setOf(
                "total", "max", "min", "code", "name", "student", "father", "mother", "year",
                "internal", "external", "status", "remark", "remarks", "certificate", "statement",
                "fail", "seat", "paper", "session"
            )
        ),
        ADMIT_CARD(
            label = "Admit Cards & Hall Tickets",
            strongTerms = setOf(
                "admit", "hall", "invigilator", "reporting", "examination", "centre", "center",
                "candidate", "roll", "shift", "timing", "gate", "instructions", "entrance", "venue"
            ),
            supportingTerms = setOf("date", "time", "signature", "photo", "ticket", "exam")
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
                "ticket", "booking", "terminal", "baggage", "itinerary", "hotel", "checkin"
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

    private const val MAX_ON_DEMAND_OCR_CANDIDATES = 240
    private const val MAX_LAZY_VISUAL_CANDIDATES = 140

    suspend fun findSimilarToPhoto(
        context: Context,
        reference: IndexedPhotoEntity,
        allPhotos: List<IndexedPhotoEntity>,
        database: SmartPhotoDatabase,
        dao: SmartPhotoDao,
        ocrClassifier: OcrDocumentClassifierService
    ): SimilarSearchResult = withContext(Dispatchers.Default) {
        if (allPhotos.size <= 1) {
            return@withContext SimilarSearchResult(
                matchedPhotoIds = listOf(reference.id),
                summaryLabel = "Similar to ${reference.fileName}"
            )
        }

        // Ensure reference has OCR text if it wasn't OCR-indexed yet, and persist it
        var refText = reference.ocrText
        var refCategory = reference.effectiveCategory
        var refSig = reference.visualSignature
        if ((refText.isBlank() && !reference.ocrIndexed) || refSig.length != 28) {
            val bmp = BitmapSafeDecoder.decodeFastThumbnail(context, Uri.parse(reference.contentUri), maxDimension = 960)
            if (bmp != null) {
                try {
                    if (refSig.length != 28) {
                        refSig = computeVisualSignatureFromBitmap(bmp)
                    }
                    if (refText.isBlank() && !reference.ocrIndexed) {
                        val analyzed = ocrClassifier.analyze(
                            bitmap = bmp,
                            fileName = reference.fileName,
                            folderName = reference.folderName,
                            formatTag = reference.formatTag,
                            width = reference.width.takeIf { it > 0 } ?: bmp.width,
                            height = reference.height.takeIf { it > 0 } ?: bmp.height,
                            hasExifCamera = reference.hasExifCamera,
                            skipImageLabeling = true
                        )
                        refText = analyzed.extractedText
                        if (reference.userOverrideCategory == null) {
                            refCategory = analyzed.category
                        }
                        runCatching {
                            dao.updateOnDemandOcrAndVisual(
                                photoId = reference.id,
                                category = analyzed.category.dbValue,
                                categoryConfidence = analyzed.confidence,
                                ocrText = refText,
                                visualSignature = refSig
                            )
                            if (refText.isNotEmpty()) {
                                database.upsertFtsBatch(
                                    listOf(
                                        FtsRecord(
                                            photoId = reference.id,
                                            fileName = reference.fileName,
                                            folderName = reference.folderName,
                                            city = reference.city.orEmpty(),
                                            country = reference.country.orEmpty(),
                                            ocrText = refText
                                        )
                                    )
                                )
                            }
                        }
                    } else if (refSig.length == 28 && reference.visualSignature != refSig) {
                        runCatching { dao.updateVisualSignature(reference.id, refSig) }
                    }
                } finally {
                    bmp.recycle()
                }
            }
        }

        rankSimilarPhotos(
            context = context,
            refPhotoId = reference.id,
            refText = refText,
            refCategory = refCategory,
            refWidth = reference.width,
            refHeight = reference.height,
            refFolder = reference.folderName,
            refSig = refSig,
            refDisplayLabel = reference.fileName,
            allPhotos = allPhotos,
            database = database,
            dao = dao,
            ocrClassifier = ocrClassifier
        )
    }

    suspend fun findSimilarToUri(
        context: Context,
        referenceUri: Uri,
        allPhotos: List<IndexedPhotoEntity>,
        database: SmartPhotoDatabase,
        dao: SmartPhotoDao,
        ocrClassifier: OcrDocumentClassifierService
    ): SimilarSearchResult = withContext(Dispatchers.Default) {
        if (allPhotos.isEmpty()) {
            return@withContext SimilarSearchResult(emptyList(), "No indexed photos to compare yet")
        }

        // Read actual display name & size from Picker / Content URI
        var displayName = ""
        var fileSize = 0L
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.query(
                    referenceUri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nIdx >= 0) displayName = c.getString(nIdx).orEmpty()
                        if (sIdx >= 0) fileSize = c.getLong(sIdx)
                    }
                }
            }
        }

        val bitmap = BitmapSafeDecoder.decodeFastThumbnail(context, referenceUri, maxDimension = 960)
            ?: return@withContext SimilarSearchResult(emptyList(), "Could not read selected image")

        val refWidth = bitmap.width
        val refHeight = bitmap.height
        val refSig = computeVisualSignatureFromBitmap(bitmap)

        // Match picker URI back to indexed library photo (exact URI, MediaStore ID suffix, or name+size)
        val uriStr = referenceUri.toString()
        val trailingMediaId = referenceUri.lastPathSegment?.toLongOrNull()
        val matchingIndexed = allPhotos.firstOrNull { it.contentUri == uriStr }
            ?: trailingMediaId?.let { id -> allPhotos.firstOrNull { it.assetId == "ms:$id" } }
            ?: if (fileSize > 0L && displayName.isNotBlank()) {
                allPhotos.firstOrNull {
                    it.fileSizeBytes == fileSize && it.fileName.equals(displayName, ignoreCase = true)
                }
            } else {
                null
            }

        val effectiveName = matchingIndexed?.fileName ?: displayName.ifBlank { "Selected Photo" }
        val effectiveFolder = matchingIndexed?.folderName.orEmpty()
        val effectiveFormat = matchingIndexed?.formatTag
            ?: if (effectiveName.endsWith(".png", ignoreCase = true)) "PNG" else "JPG"

        val docAnalysis = try {
            ocrClassifier.analyze(
                bitmap = bitmap,
                fileName = effectiveName,
                folderName = effectiveFolder,
                formatTag = effectiveFormat,
                width = matchingIndexed?.width?.takeIf { it > 0 } ?: refWidth,
                height = matchingIndexed?.height?.takeIf { it > 0 } ?: refHeight,
                hasExifCamera = matchingIndexed?.hasExifCamera ?: false,
                skipImageLabeling = true
            )
        } finally {
            bitmap.recycle()
        }

        // Persist OCR & visual signature onto matched reference photo if it wasn't indexed yet
        if (matchingIndexed != null && (!matchingIndexed.ocrIndexed || matchingIndexed.visualSignature.length != 28)) {
            runCatching {
                dao.updateOnDemandOcrAndVisual(
                    photoId = matchingIndexed.id,
                    category = docAnalysis.category.dbValue,
                    categoryConfidence = docAnalysis.confidence,
                    ocrText = docAnalysis.extractedText,
                    visualSignature = refSig
                )
            }
        }

        val resolvedCategory = when {
            matchingIndexed != null && matchingIndexed.userOverrideCategory != null -> matchingIndexed.effectiveCategory
            docAnalysis.category != PhotoCategory.PHOTO -> docAnalysis.category
            matchingIndexed != null -> matchingIndexed.effectiveCategory
            else -> docAnalysis.category
        }

        rankSimilarPhotos(
            context = context,
            refPhotoId = matchingIndexed?.id,
            refText = docAnalysis.extractedText.ifBlank { matchingIndexed?.ocrText.orEmpty() },
            refCategory = resolvedCategory,
            refWidth = matchingIndexed?.width?.takeIf { it > 0 } ?: refWidth,
            refHeight = matchingIndexed?.height?.takeIf { it > 0 } ?: refHeight,
            refFolder = effectiveFolder,
            refSig = refSig,
            refDisplayLabel = effectiveName,
            allPhotos = allPhotos,
            database = database,
            dao = dao,
            ocrClassifier = ocrClassifier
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
        database: SmartPhotoDatabase,
        dao: SmartPhotoDao,
        ocrClassifier: OcrDocumentClassifierService
    ): SimilarSearchResult {
        val refTokens = tokenizeForSimilarity(refText)
        val refTopicPair = detectDominantTopic(refTokens)
        val refTopic = refTopicPair?.first
        val refTopicStrength = refTopicPair?.second ?: 0f
        val refHasRichText = refTokens.size >= 4
        val refIsDocOrScreen = refCategory.isDocumentType ||
            refCategory == PhotoCategory.SCREENSHOT ||
            refTopic != null ||
            refTokens.size >= 8
        val refAspect = if (refHeight > 0) refWidth.toFloat() / refHeight.toFloat() else 0f

        // On-demand parallel OCR turbo-scan: if user selects a screenshot/marksheet/doc while
        // other screenshots haven't finished Stage 2 OCR yet, scan them right now in parallel
        // and cache results into Room + FTS5 so Find Similar works immediately on 35k libraries!
        val freshlyOcredText = ConcurrentHashMap<Long, String>()
        val freshlyComputedSigs = ConcurrentHashMap<Long, String>()
        val freshlyUpdatedCategories = ConcurrentHashMap<Long, PhotoCategory>()

        if (refIsDocOrScreen || refHasRichText) {
            val unindexedPriority = allPhotos
                .asSequence()
                .filter { p -> p.id != refPhotoId && !p.ocrIndexed && p.ocrText.isBlank() }
                .mapNotNull { p ->
                    val folderLower = p.folderName.lowercase()
                    val nameLower = p.fileName.lowercase()
                    val isScreenshot = p.effectiveCategory == PhotoCategory.SCREENSHOT ||
                        folderLower.contains("screenshot") ||
                        nameLower.startsWith("screenshot") ||
                        nameLower.startsWith("screen_shot")
                    val isDocFolder = p.effectiveCategory.isDocumentType ||
                        folderLower.contains("whatsapp") ||
                        folderLower.contains("download") ||
                        folderLower.contains("doc") ||
                        folderLower.contains("scan") ||
                        folderLower.contains("note") ||
                        folderLower.contains("telegram")
                    val sameFolder = refFolder.isNotBlank() && refFolder.equals(p.folderName, ignoreCase = true)
                    val aspectClose = isAspectClose(refAspect, p.width, p.height)

                    val priority = when {
                        isScreenshot && (refCategory == PhotoCategory.SCREENSHOT || sameFolder) -> 0
                        isScreenshot -> 1
                        isDocFolder && aspectClose -> 2
                        sameFolder -> 3
                        isDocFolder -> 4
                        else -> -1
                    }
                    if (priority >= 0) p to priority else null
                }
                .sortedWith(compareBy<Pair<IndexedPhotoEntity, Int>> { it.second }.thenByDescending { it.first.createdAt })
                .take(MAX_ON_DEMAND_OCR_CANDIDATES)
                .map { it.first }
                .toList()

            if (unindexedPriority.isNotEmpty()) {
                val ftsBatch = java.util.Collections.synchronizedList(mutableListOf<FtsRecord>())
                val workerCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                val recognizers = List(workerCount) { ocrClassifier.createWorkerTextRecognizer() }
                try {
                    coroutineScope {
                        val channel = Channel<IndexedPhotoEntity>(capacity = 32)
                        val producer = launch(Dispatchers.IO) {
                            for (p in unindexedPriority) channel.send(p)
                            channel.close()
                        }
                        val workers = recognizers.map { recognizer ->
                            launch(Dispatchers.Default) {
                                for (cand in channel) {
                                    val bmp = withContext(Dispatchers.IO) {
                                        BitmapSafeDecoder.decodeFastThumbnail(
                                            context,
                                            Uri.parse(cand.contentUri),
                                            maxDimension = 512
                                        )
                                    } ?: continue
                                    try {
                                        val sig = if (cand.visualSignature.length == 28) {
                                            cand.visualSignature
                                        } else {
                                            computeVisualSignatureFromBitmap(bmp)
                                        }
                                        val analyzed = ocrClassifier.analyze(
                                            bitmap = bmp,
                                            fileName = cand.fileName,
                                            folderName = cand.folderName,
                                            formatTag = cand.formatTag,
                                            width = cand.width.takeIf { it > 0 } ?: bmp.width,
                                            height = cand.height.takeIf { it > 0 } ?: bmp.height,
                                            hasExifCamera = cand.hasExifCamera,
                                            faceCount = cand.faceCount,
                                            workerTextRecognizer = recognizer,
                                            skipImageLabeling = true
                                        )
                                        if (sig.isNotEmpty()) freshlyComputedSigs[cand.id] = sig
                                        if (analyzed.extractedText.isNotBlank()) {
                                            freshlyOcredText[cand.id] = analyzed.extractedText
                                        }
                                        if (cand.userOverrideCategory == null) {
                                            freshlyUpdatedCategories[cand.id] = analyzed.category
                                        }
                                        runCatching {
                                            dao.updateOnDemandOcrAndVisual(
                                                photoId = cand.id,
                                                category = analyzed.category.dbValue,
                                                categoryConfidence = analyzed.confidence,
                                                ocrText = analyzed.extractedText,
                                                visualSignature = sig
                                            )
                                        }
                                        if (analyzed.extractedText.isNotEmpty()) {
                                            ftsBatch.add(
                                                FtsRecord(
                                                    photoId = cand.id,
                                                    fileName = cand.fileName,
                                                    folderName = cand.folderName,
                                                    city = cand.city.orEmpty(),
                                                    country = cand.country.orEmpty(),
                                                    ocrText = analyzed.extractedText
                                                )
                                            )
                                        }
                                    } finally {
                                        bmp.recycle()
                                    }
                                }
                            }
                        }
                        producer.join()
                        workers.joinAll()
                    }
                } finally {
                    recognizers.forEach { runCatching { it.close() } }
                }
                if (ftsBatch.isNotEmpty()) {
                    runCatching { database.upsertFtsBatch(ftsBatch) }
                }
            }
        }

        // Compute inverse document frequency across all OCR'd photos (cached + freshly scanned)
        val docFreq = HashMap<String, Int>(256)
        val candidateTokensMap = HashMap<Long, Map<String, Int>>(allPhotos.size)
        for (p in allPhotos) {
            val text = p.ocrText.ifBlank { freshlyOcredText[p.id].orEmpty() }
            if (text.isNotBlank()) {
                val tMap = tokenizeForSimilarity(text)
                if (tMap.isNotEmpty()) {
                    candidateTokensMap[p.id] = tMap
                    for (term in tMap.keys) {
                        docFreq[term] = (docFreq[term] ?: 0) + 1
                    }
                }
            }
        }
        val totalDocs = (candidateTokensMap.size + 1).toFloat()

        // Schedule lazy visual signatures for same-bucket candidates still missing a signature
        val needVisualCompute = mutableListOf<IndexedPhotoEntity>()
        if (refSig.isNotEmpty()) {
            for (candidate in allPhotos) {
                if (candidate.id == refPhotoId) continue
                if (candidate.visualSignature.length == 28 || freshlyComputedSigs.containsKey(candidate.id)) continue
                val candCategory = freshlyUpdatedCategories[candidate.id] ?: candidate.effectiveCategory
                val candIsDocOrScreen = candCategory.isDocumentType || candCategory == PhotoCategory.SCREENSHOT
                val sameBucket = (refIsDocOrScreen == candIsDocOrScreen) ||
                    (refCategory == candCategory) ||
                    (refFolder.isNotBlank() && refFolder.equals(candidate.folderName, ignoreCase = true))
                if (sameBucket) {
                    needVisualCompute.add(candidate)
                    if (needVisualCompute.size >= MAX_LAZY_VISUAL_CANDIDATES) break
                }
            }
        }

        for (cand in needVisualCompute) {
            val sig = ensureVisualSignature(context, cand, dao)
            if (sig.isNotEmpty()) {
                freshlyComputedSigs[cand.id] = sig
            }
        }

        // Final ranking pass with Cross-Topic Guard
        val scored = mutableListOf<Pair<Long, Float>>()
        for (cand in allPhotos) {
            if (cand.id == refPhotoId) continue
            val candTokens = candidateTokensMap[cand.id].orEmpty()
            val candCategory = freshlyUpdatedCategories[cand.id] ?: cand.effectiveCategory
            val candIsDocOrScreen = candCategory.isDocumentType || candCategory == PhotoCategory.SCREENSHOT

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

            // Cross-Topic Guard: if reference is a Marksheet and candidate is clearly a UPI payment or Chat, reject!
            val candDominantTopic = if (refTopic != null && candTokens.size >= 4) {
                detectDominantTopic(candTokens)
            } else {
                null
            }
            val conflictingTopic = refTopic != null &&
                candDominantTopic != null &&
                candDominantTopic.first != refTopic &&
                candDominantTopic.second >= 0.48f &&
                topicSim < 0.25f

            if (conflictingTopic) continue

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
                sameCategory = candCategory == refCategory,
                bothDocOrScreen = refIsDocOrScreen && candIsDocOrScreen,
                aspectClose = isAspectClose(refAspect, cand.width, cand.height)
            )

            // Precision gate:
            // - For a detected topic (e.g. Marksheet), require either strong topic match OR strong text+visual match
            val passed = when {
                refTopic != null && refTopicStrength >= 0.42f -> {
                    topicSim >= 0.36f || (score >= 0.32f && (topicSim >= 0.20f || textSim >= 0.24f || visualSim >= 0.72f))
                }
                refHasRichText -> {
                    score >= 0.28f && (textSim >= 0.16f || visualSim >= 0.68f)
                }
                else -> {
                    score >= 0.56f
                }
            }

            if (passed) {
                scored.add(cand.id to score)
            }
        }

        val rankedIds = buildList {
            if (refPhotoId != null) add(refPhotoId)
            scored.sortedByDescending { it.second }
                .take(100)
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
            refTopicStrength >= 0.42f -> {
                // Document/template screenshot (e.g., Marksheet, UPI, Receipt, Admit Card)
                // Template match + OCR similarity dominate so different semesters/merchants still match cleanly
                (topicSim * 0.56f + textSim * 0.28f + visualSim * 0.16f + structuralBonus).coerceIn(0f, 1f)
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
        val isHardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        val softwareSource = if (isHardware || bitmap.config != Bitmap.Config.ARGB_8888) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return ""
        } else {
            bitmap
        }
        val recycleSource = softwareSource !== bitmap
        val scaled = try {
            Bitmap.createScaledBitmap(softwareSource, 9, 8, true)
        } catch (_: Throwable) {
            if (recycleSource) softwareSource.recycle()
            return ""
        }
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
            if (scaled !== softwareSource) scaled.recycle()
            if (recycleSource) softwareSource.recycle()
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
