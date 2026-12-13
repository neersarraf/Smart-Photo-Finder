package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import com.example.SmartPhotoApplication
import com.example.domain.model.PhotoCategory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.tasks.await
import java.util.Locale

/**
 * 100% Offline Pro Photo Recognition & Semantic Tagging Engine:
 * - Uses per-worker Google ML Kit Image Labeling (400+ real-world objects & scenes) directly on
 *   the single-pass bitmap with zero extra disk decodes.
 * - Combines visual object/scene recognition with Face semantics (Selfie, Portrait, Couple,
 *   Group Photo, Smiling), Document/OCR intelligence (Marksheet, UPI Payment, Receipt, ID Card,
 *   Aadhaar, PAN, Admit Card, Ticket, Notes), and bilingual English + Hinglish search synonyms.
 */
class PhotoSceneTagService(private val context: Context) {

    private val defaultLabelerDelegate = lazy { createWorkerLabeler() }
    private val defaultLabeler by defaultLabelerDelegate

    fun createWorkerLabeler(confidenceThreshold: Float = 0.50f): ImageLabeler {
        SmartPhotoApplication.ensureMlKitAccelerationStore(context)
        return ImageLabeling.getClient(
            ImageLabelerOptions.Builder()
                .setConfidenceThreshold(confidenceThreshold)
                .build()
        )
    }

    /**
     * Extracts clean, deduplicated visual object/scene tags from an in-memory bitmap.
     */
    suspend fun recognizeVisualTags(
        bitmap: Bitmap,
        workerLabeler: ImageLabeler? = null,
        maxTags: Int = 8
    ): List<String> {
        val activeLabeler = workerLabeler ?: defaultLabeler
        return try {
            val input = InputImage.fromBitmap(bitmap, 0)
            val labels = activeLabeler.process(input).await()
            val out = ArrayList<String>(maxTags)
            val seen = HashSet<String>(maxTags * 2)
            for (label in labels) {
                val clean = label.text.trim()
                if (clean.length < 2) continue
                val lower = clean.lowercase(Locale.US)
                if (lower in noisyGenericLabels) continue
                val normalized = prettyLabelMap[lower] ?: clean
                val key = normalized.lowercase(Locale.US)
                if (seen.add(key)) {
                    out.add(normalized)
                    if (out.size >= maxTags) break
                }
            }
            out
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Synthesizes a compact comma-separated AI tags string from visual labels + face cues +
     * document/OCR signals + resolution traits. Stored in `indexed_photos.aiTags` and FTS5.
     */
    fun composePhotoTags(
        visualLabels: List<String>,
        category: PhotoCategory,
        ocrText: String,
        faces: List<DetectedFaceEmbedding>,
        width: Int,
        height: Int
    ): String {
        val tags = LinkedHashSet<String>(14)

        // 1. Face & portrait semantics
        val faceCount = faces.size
        if (faceCount == 1) {
            val f = faces[0]
            if (f.faceAreaRatio >= 0.065f) {
                tags.add("Selfie")
            }
            tags.add("Portrait")
        } else if (faceCount == 2) {
            tags.add("Couple")
            tags.add("Two People")
        } else if (faceCount >= 3) {
            tags.add("Group Photo")
            tags.add("People")
        }
        if (faces.any { it.smilingProb >= 0.60f }) {
            tags.add("Smiling")
        }

        // 2. Document / screenshot / topic semantics
        when (category) {
            PhotoCategory.SCREENSHOT -> tags.add("Screenshot")
            PhotoCategory.RECEIPT_BILL -> {
                tags.add("Receipt")
                tags.add("Bill")
            }
            PhotoCategory.ID_CARD -> tags.add("ID Card")
            PhotoCategory.HANDWRITTEN_PAPER -> {
                tags.add("Handwritten")
                tags.add("Notes")
            }
            PhotoCategory.TYPED_DOCUMENT -> tags.add("Document")
            PhotoCategory.WHITEBOARD -> tags.add("Whiteboard")
            PhotoCategory.PHOTO -> Unit
        }

        if (ocrText.length >= 15) {
            val lowerOcr = ocrText.lowercase(Locale.US)
            if (marksheetRegex.containsMatchIn(lowerOcr)) {
                tags.add("Marksheet")
                tags.add("Result")
            }
            if (admitCardRegex.containsMatchIn(lowerOcr)) {
                tags.add("Admit Card")
            }
            if (upiRegex.containsMatchIn(lowerOcr)) {
                tags.add("UPI Payment")
            }
            if (aadhaarRegex.containsMatchIn(lowerOcr)) {
                tags.add("Aadhaar")
                tags.add("ID Card")
            }
            if (panRegex.containsMatchIn(lowerOcr)) {
                tags.add("PAN Card")
                tags.add("ID Card")
            }
            if (ticketRegex.containsMatchIn(lowerOcr)) {
                tags.add("Ticket")
            }
        }

        // 3. ML Kit visual object & scene tags
        for (lbl in visualLabels) {
            if (tags.size >= 12) break
            tags.add(lbl)
        }

        // 4. Resolution / panorama cues
        if (width > 0 && height > 0) {
            val longSide = maxOf(width, height).toFloat()
            val shortSide = minOf(width, height).toFloat()
            if (shortSide > 0f && longSide / shortSide >= 2.45f && category == PhotoCategory.PHOTO) {
                tags.add("Panorama")
            }
            if (width.toLong() * height.toLong() >= 8_000_000L && category == PhotoCategory.PHOTO && tags.size < 12) {
                tags.add("4K HD")
            }
        }

        return tags.take(12).joinToString(", ")
    }

    fun close() {
        if (defaultLabelerDelegate.isInitialized()) {
            runCatching { defaultLabeler.close() }
        }
    }

    companion object {
        private val noisyGenericLabels = setOf(
            "fun", "flesh", "eyelash", "cheek", "chin", "forehead", "jaw", "eyebrow",
            "skin", "throat", "neck", "shoulder", "wrist", "thumb", "finger", "nail",
            "trunk", "abdomen", "chest", "pattern", "material property", "brand",
            "tints and shades", "rectangle", "square", "circle", "font", "graphics",
            "electric blue", "magenta", "peach", "turquoise", "darkness", "light"
        )

        private val prettyLabelMap = mapOf(
            "canidae" to "Dog",
            "carnivore" to "Pet",
            "felidae" to "Cat",
            "motor vehicle" to "Vehicle",
            "automotive design" to "Car",
            "land vehicle" to "Vehicle",
            "two-wheeler" to "Motorcycle",
            "cuisine" to "Food",
            "baked goods" to "Bakery",
            "fast food" to "Fast Food",
            "tableware" to "Dining",
            "flowering plant" to "Flower",
            "houseplant" to "Plant",
            "natural landscape" to "Nature",
            "atmospheric phenomenon" to "Sky",
            "cumulus" to "Clouds",
            "outerwear" to "Clothing",
            "formal wear" to "Formal Wear",
            "bridal clothing" to "Wedding",
            "electronic device" to "Electronics",
            "mobile phone" to "Phone",
            "personal computer" to "Laptop",
            "body of water" to "Water",
            "coastal and oceanic landforms" to "Beach"
        )

        private val marksheetRegex = Regex("\\b(marksheet|cgpa|sgpa|semester|grade\\s*card|statement\\s*of\\s*marks|scorecard|transcript|division|cbse|icse|bseb|university|roll\\s*no)\\b")
        private val admitCardRegex = Regex("\\b(admit\\s*card|hall\\s*ticket|examination\\s*centre|reporting\\s*time|invigilator)\\b")
        private val upiRegex = Regex("\\b(upi|utr|phonepe|paytm|gpay|google\\s*pay|bhim|payment\\s*successful|transaction\\s*id|imps|neft)\\b")
        private val aadhaarRegex = Regex("\\b(aadhaar|aadhar|uidai|unique\\s*identification)\\b")
        private val panRegex = Regex("\\b(income\\s*tax\\s*department|permanent\\s*account\\s*number|pan\\s*card)\\b")
        private val ticketRegex = Regex("\\b(pnr|boarding\\s*pass|irctc|flight|departure|arrival|seat\\s*no|coach)\\b")

        /**
         * Bilingual English + Hinglish/Hindi Romanized visual search synonym dictionary.
         * Allows users to search naturally in English or Hinglish ("kutta", "khana", "gadi",
         * "shaadi", "pahad", "phool", "bacha", "mandir", "bike", "marksheet", "bill", etc.)
         * and hit ML Kit Image Labeling + OCR + Face tags seamlessly.
         */
        private val searchSynonyms: Map<String, List<String>> = mapOf(
            // Animals & Pets
            "kutta" to listOf("dog", "pet", "puppy", "animal"),
            "dog" to listOf("dog", "puppy", "pet", "animal"),
            "puppy" to listOf("dog", "puppy", "pet"),
            "billi" to listOf("cat", "kitten", "pet", "animal"),
            "cat" to listOf("cat", "kitten", "pet"),
            "pet" to listOf("dog", "cat", "pet", "animal"),
            "chidiya" to listOf("bird", "animal"),
            "bird" to listOf("bird", "duck", "owl", "pigeon"),
            "gaay" to listOf("cow", "cattle", "animal"),
            "ghoda" to listOf("horse", "animal"),

            // Vehicles & Travel
            "gadi" to listOf("car", "vehicle", "motorcycle", "auto"),
            "gaadi" to listOf("car", "vehicle", "motorcycle", "auto"),
            "car" to listOf("car", "vehicle", "sedan", "suv", "wheel"),
            "bike" to listOf("motorcycle", "bicycle", "scooter", "vehicle"),
            "scooty" to listOf("scooter", "motorcycle", "vehicle"),
            "train" to listOf("train", "railway", "ticket"),
            "plane" to listOf("airplane", "aircraft", "flight", "aviation"),
            "flight" to listOf("airplane", "airport", "ticket", "boarding"),
            "safar" to listOf("travel", "mountain", "beach", "road", "train", "airplane"),
            "trip" to listOf("travel", "mountain", "beach", "nature", "road"),

            // Food & Drinks
            "khana" to listOf("food", "dish", "meal", "dining", "fast food", "rice"),
            "food" to listOf("food", "dish", "meal", "snack", "bakery", "dining"),
            "nashta" to listOf("food", "breakfast", "snack", "tea", "coffee"),
            "mithai" to listOf("dessert", "sweet", "cake", "food"),
            "cake" to listOf("cake", "dessert", "bakery", "birthday"),
            "chai" to listOf("tea", "coffee", "cup", "mug", "drink"),
            "coffee" to listOf("coffee", "tea", "cup", "cafe"),
            "pizza" to listOf("pizza", "fast food", "food"),
            "fruit" to listOf("fruit", "apple", "banana", "mango", "food"),
            "phal" to listOf("fruit", "food"),

            // Nature & Outdoors
            "phool" to listOf("flower", "petal", "rose", "plant", "bouquet"),
            "flower" to listOf("flower", "petal", "rose", "plant", "garden"),
            "ped" to listOf("tree", "plant", "forest", "nature"),
            "pahad" to listOf("mountain", "hill", "peak", "nature", "landscape"),
            "mountain" to listOf("mountain", "hill", "highland", "nature", "sky"),
            "samundar" to listOf("beach", "ocean", "sea", "water"),
            "beach" to listOf("beach", "ocean", "sea", "sand", "water"),
            "nadi" to listOf("river", "water", "lake"),
            "barish" to listOf("rain", "umbrella", "clouds", "weather"),
            "suraj" to listOf("sunset", "sunrise", "sun", "sky"),
            "sunset" to listOf("sunset", "sunrise", "sky", "dusk"),
            "raat" to listOf("night", "sky", "city", "light"),
            "night" to listOf("night", "evening", "cityscape"),

            // People, Family & Events
            "shaadi" to listOf("wedding", "bride", "groom", "dress", "ceremony", "event"),
            "shadi" to listOf("wedding", "bride", "groom", "dress", "ceremony"),
            "wedding" to listOf("wedding", "bride", "groom", "formal wear", "ceremony"),
            "party" to listOf("party", "celebration", "event", "cake", "group photo"),
            "birthday" to listOf("cake", "birthday", "party", "celebration"),
            "bacha" to listOf("baby", "child", "toddler", "kid"),
            "baccha" to listOf("baby", "child", "toddler", "kid"),
            "baby" to listOf("baby", "toddler", "child", "infant"),
            "dost" to listOf("group photo", "people", "smiling"),
            "friends" to listOf("group photo", "people", "smiling"),
            "family" to listOf("group photo", "people", "couple"),
            "parivar" to listOf("group photo", "people", "couple"),
            "group" to listOf("group photo", "people"),
            "couple" to listOf("couple", "two people"),
            "portrait" to listOf("portrait", "selfie"),

            // Places, Objects & Daily Life
            "mandir" to listOf("temple", "shrine", "worship", "architecture", "statue"),
            "temple" to listOf("temple", "shrine", "place of worship", "architecture"),
            "ghar" to listOf("house", "home", "room", "building", "furniture"),
            "room" to listOf("room", "bedroom", "furniture", "interior", "couch"),
            "kapde" to listOf("clothing", "dress", "shirt", "jacket", "fashion"),
            "clothes" to listOf("clothing", "dress", "shirt", "jeans", "formal wear"),
            "dress" to listOf("dress", "gown", "clothing", "wedding"),
            "shoes" to listOf("shoe", "footwear", "sneakers", "boot"),
            "juta" to listOf("shoe", "footwear", "sneakers"),
            "ghadi" to listOf("watch", "clock", "jewelry"),
            "watch" to listOf("watch", "clock"),
            "chashma" to listOf("glasses", "sunglasses", "eyewear"),
            "glasses" to listOf("glasses", "sunglasses", "eyewear"),
            "kitaab" to listOf("book", "notebook", "reading", "notes", "document"),
            "kitab" to listOf("book", "notebook", "reading", "notes"),
            "book" to listOf("book", "notebook", "library", "publication"),
            "laptop" to listOf("laptop", "computer", "desk", "electronics", "keyboard"),
            "computer" to listOf("laptop", "computer", "monitor", "desk"),
            "phone" to listOf("phone", "smartphone", "electronics"),
            "cricket" to listOf("sport", "ball", "stadium", "player"),
            "sports" to listOf("sport", "ball", "stadium", "athlete", "bicycle"),

            // Documents & Finance
            "marksheet" to listOf("marksheet", "result", "cgpa", "grade", "transcript"),
            "result" to listOf("marksheet", "result", "scorecard", "grade"),
            "rasid" to listOf("receipt", "bill", "invoice", "upi payment"),
            "paisa" to listOf("upi payment", "receipt", "bill", "cash", "bank"),
            "payment" to listOf("upi payment", "receipt", "bill", "paid", "transaction"),
            "aadhar" to listOf("aadhaar", "aadhar", "id card", "uidai"),
            "aadhaar" to listOf("aadhaar", "aadhar", "id card", "uidai"),
            "pan" to listOf("pan card", "id card", "permanent account"),
            "id" to listOf("id card", "aadhaar", "pan card", "passport", "licence"),
            "ticket" to listOf("ticket", "boarding", "pnr", "train", "flight")
        )

        fun expandSearchSynonyms(rawToken: String): List<String> {
            val lower = rawToken.trim().lowercase(Locale.US)
            if (lower.length < 2) return emptyList()
            return searchSynonyms[lower].orEmpty()
        }

        fun parseTags(rawTags: String): List<String> {
            if (rawTags.isBlank()) return emptyList()
            return rawTags.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        }
    }
}
