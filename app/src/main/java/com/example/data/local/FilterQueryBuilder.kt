package com.example.data.local

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.example.data.ai.PhotoSceneTagService
import com.example.domain.model.DatePreset
import com.example.domain.model.FaceFilterMode
import com.example.domain.model.LocationFilterMode
import com.example.domain.model.PhotoFilterCriteria
import com.example.domain.model.PhotoSortOption
import com.example.domain.model.ResolutionFilter
import java.util.Calendar
import kotlin.math.cos

object FilterQueryBuilder {

    fun buildPhotosQuery(
        criteria: PhotoFilterCriteria,
        ftsMatchedIds: List<Long> = emptyList(),
        limit: Int? = null
    ): SupportSQLiteQuery = buildQuery(criteria, ftsMatchedIds, countOnly = false, limit = limit)

    fun buildCountQuery(
        criteria: PhotoFilterCriteria,
        ftsMatchedIds: List<Long> = emptyList()
    ): SupportSQLiteQuery = buildQuery(criteria, ftsMatchedIds, countOnly = true, limit = null)

    private fun buildQuery(
        criteria: PhotoFilterCriteria,
        ftsMatchedIds: List<Long>,
        countOnly: Boolean,
        limit: Int?
    ): SupportSQLiteQuery {
        val whereClauses = mutableListOf<String>()
        val args = mutableListOf<Any>()

        // 1. Visual Search (Camera Reference ranked match IDs)
        criteria.visualMatchedPhotoIds?.let { matchedIds ->
            if (matchedIds.isEmpty()) {
                whereClauses.add("1 = 0")
            } else {
                val placeholders = matchedIds.joinToString(",") { "?" }
                whereClauses.add("p.id IN ($placeholders)")
                args.addAll(matchedIds)
            }
        }

        // 2. Unified Natural-Language & Multi-Token Offline Search Query
        // Automatically parses smart phrases like "bills last month", "Rahul in Delhi", "yesterday screenshots", "favorites"
        val parsedNatural = parseNaturalSearchQuery(criteria.searchQuery)
        val effectiveQuery = parsedNatural.remainingQuery
        if (parsedNatural.dateFromMillis != null) {
            whereClauses.add("p.createdAt >= ?")
            args.add(parsedNatural.dateFromMillis)
        }
        if (parsedNatural.dateToMillis != null) {
            whereClauses.add("p.createdAt <= ?")
            args.add(parsedNatural.dateToMillis)
        }
        if (parsedNatural.categories.isNotEmpty()) {
            val catPlaceholders = parsedNatural.categories.joinToString(",") { "?" }
            whereClauses.add("COALESCE(p.userOverrideCategory, p.category) IN ($catPlaceholders)")
            parsedNatural.categories.forEach { args.add(it.dbValue) }
        }
        if (parsedNatural.favoritesOnly) {
            whereClauses.add("p.isFavorite = 1")
        }

        if (effectiveQuery.isNotEmpty()) {
            val tokens = effectiveQuery
                .split(Regex("\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            if (tokens.size <= 1) {
                val likeArg = "%$effectiveQuery%"
                val searchParts = mutableListOf<String>()
                appendSingleTokenConditions(effectiveQuery, likeArg, searchParts, args)
                if (ftsMatchedIds.isNotEmpty()) {
                    val ftsPlaceholders = ftsMatchedIds.joinToString(",") { "?" }
                    searchParts.add("p.id IN ($ftsPlaceholders)")
                    args.addAll(ftsMatchedIds)
                }
                whereClauses.add("(${searchParts.joinToString(" OR ")})")
            } else {
                val fullPhraseParts = mutableListOf<String>()
                val fullLike = "%$effectiveQuery%"
                appendSingleTokenConditions(effectiveQuery, fullLike, fullPhraseParts, args)
                if (ftsMatchedIds.isNotEmpty()) {
                    val ftsPlaceholders = ftsMatchedIds.joinToString(",") { "?" }
                    fullPhraseParts.add("p.id IN ($ftsPlaceholders)")
                    args.addAll(ftsMatchedIds)
                }

                val perTokenClauses = mutableListOf<String>()
                for (token in tokens.take(4)) {
                    val tokenParts = mutableListOf<String>()
                    appendSingleTokenConditions(token, "%$token%", tokenParts, args)
                    perTokenClauses.add("(${tokenParts.joinToString(" OR ")})")
                }
                val allTokensMatchSql = perTokenClauses.joinToString(" AND ")
                whereClauses.add("((${fullPhraseParts.joinToString(" OR ")}) OR ($allTokensMatchSql))")
            }
        }

        // 3. Document / Category multi-select (respects manual user override)
        if (criteria.categories.isNotEmpty()) {
            val placeholders = criteria.categories.joinToString(",") { "?" }
            whereClauses.add("COALESCE(p.userOverrideCategory, p.category) IN ($placeholders)")
            criteria.categories.forEach { args.add(it.dbValue) }
        }

        // 4. File Size min/max
        criteria.effectiveMinSizeBytes()?.let { minBytes ->
            whereClauses.add("p.fileSizeBytes >= ?")
            args.add(minBytes)
        }
        criteria.effectiveMaxSizeBytes()?.let { maxBytes ->
            whereClauses.add("p.fileSizeBytes <= ?")
            args.add(maxBytes)
        }

        // 5. Resolution filter
        when (criteria.resolutionFilter) {
            ResolutionFilter.LOW_RES -> {
                whereClauses.add("MAX(p.width, p.height) < 1280")
            }
            ResolutionFilter.HD -> {
                whereClauses.add("MAX(p.width, p.height) >= 1280 AND MAX(p.width, p.height) < 1920")
            }
            ResolutionFilter.FULL_HD -> {
                whereClauses.add("MAX(p.width, p.height) >= 1920 AND (CAST(p.width AS INTEGER) * CAST(p.height AS INTEGER)) < 8000000")
            }
            ResolutionFilter.FOUR_K_PLUS -> {
                whereClauses.add("(CAST(p.width AS INTEGER) * CAST(p.height AS INTEGER)) >= 8000000")
            }
            null -> Unit
        }

        // 6. Orientation filter
        criteria.orientationFilter?.let { orient ->
            whereClauses.add("p.orientation = ?")
            args.add(orient.dbValue)
        }

        // 7. File Format filter (JPG, PNG, WEBP, HEIC)
        if (criteria.formats.isNotEmpty()) {
            val placeholders = criteria.formats.joinToString(",") { "?" }
            whereClauses.add("p.formatTag IN ($placeholders)")
            criteria.formats.forEach { args.add(it.uppercase()) }
        }

        // 8. Date Range / Presets
        val (fromMillis, toMillis) = resolveDateRange(criteria)
        fromMillis?.let {
            whereClauses.add("p.createdAt >= ?")
            args.add(it)
        }
        toMillis?.let {
            whereClauses.add("p.createdAt <= ?")
            args.add(it)
        }

        // 9. Source Folders
        if (criteria.folders.isNotEmpty()) {
            val folderParts = mutableListOf<String>()
            criteria.folders.forEach { folder ->
                folderParts.add("p.folderName LIKE ?")
                args.add("%$folder%")
            }
            whereClauses.add("(${folderParts.joinToString(" OR ")})")
        }

        // 10. People Identity Filters (Recognized People Include AND/OR + Exclude NOT + Expression)
        when (criteria.faceFilterMode) {
            FaceFilterMode.ANY_FACE -> whereClauses.add("p.faceCount > 0")
            FaceFilterMode.SPECIFIC_PEOPLE, null -> Unit
        }
        if (criteria.selectedClusterIds.isNotEmpty()) {
            val placeholders = criteria.selectedClusterIds.joinToString(",") { "?" }
            if (criteria.peopleMatchAll && criteria.selectedClusterIds.size > 1) {
                whereClauses.add(
                    """
                    (
                        SELECT COUNT(DISTINCT pf.clusterId)
                        FROM photo_faces pf
                        WHERE pf.photoId = p.id AND pf.clusterId IN ($placeholders)
                    ) = ?
                    """.trimIndent()
                )
                args.addAll(criteria.selectedClusterIds)
                args.add(criteria.selectedClusterIds.size)
            } else {
                whereClauses.add(
                    """
                    EXISTS (
                        SELECT 1 FROM photo_faces pf
                        WHERE pf.photoId = p.id AND pf.clusterId IN ($placeholders)
                    )
                    """.trimIndent()
                )
                args.addAll(criteria.selectedClusterIds)
            }
        }
        if (criteria.excludedClusterIds.isNotEmpty()) {
            val exPlaceholders = criteria.excludedClusterIds.joinToString(",") { "?" }
            whereClauses.add(
                """
                NOT EXISTS (
                    SELECT 1 FROM photo_faces pf_ex
                    WHERE pf_ex.photoId = p.id AND pf_ex.clusterId IN ($exPlaceholders)
                )
                """.trimIndent()
            )
            args.addAll(criteria.excludedClusterIds)
        }
        if (criteria.hasFaceQualityFilters()) {
            val qConditions = mutableListOf("pf_q.photoId = p.id")
            val qArgs = mutableListOf<Any>()
            if (criteria.selectedClusterIds.isNotEmpty()) {
                val incPlaceholders = criteria.selectedClusterIds.joinToString(",") { "?" }
                qConditions.add("pf_q.clusterId IN ($incPlaceholders)")
                qArgs.addAll(criteria.selectedClusterIds)
            }
            if (criteria.smilingOnly) {
                qConditions.add("pf_q.smilingProb >= ?")
                qArgs.add(0.60f)
            }
            if (criteria.eyesOpenOnly) {
                qConditions.add("pf_q.leftEyeOpenProb >= ? AND pf_q.rightEyeOpenProb >= ?")
                qArgs.add(0.55f)
                qArgs.add(0.55f)
            }
            if (criteria.frontFacingOnly) {
                qConditions.add("ABS(pf_q.headYaw) <= ? AND ABS(pf_q.headRoll) <= ?")
                qArgs.add(20f)
                qArgs.add(20f)
            }
            if (criteria.closeUpOnly) {
                qConditions.add("pf_q.faceAreaRatio >= ?")
                qArgs.add(0.055f)
            }
            whereClauses.add(
                "EXISTS (SELECT 1 FROM photo_faces pf_q WHERE ${qConditions.joinToString(" AND ")})"
            )
            args.addAll(qArgs)
        }

        // 11. Places & Geolocation
        when (criteria.locationFilterMode) {
            LocationFilterMode.HAS_LOCATION -> {
                whereClauses.add("p.latitude IS NOT NULL AND p.longitude IS NOT NULL")
            }
            LocationFilterMode.NO_LOCATION -> {
                whereClauses.add("(p.latitude IS NULL OR p.longitude IS NULL)")
            }
            LocationFilterMode.NEAR_ME -> {
                val lat = criteria.nearLatitude
                val lng = criteria.nearLongitude
                if (lat != null && lng != null) {
                    val latDelta = criteria.nearRadiusKm / 111.0
                    val lngDelta = criteria.nearRadiusKm / (111.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.1))
                    whereClauses.add("p.latitude BETWEEN ? AND ? AND p.longitude BETWEEN ? AND ?")
                    args.add(lat - latDelta)
                    args.add(lat + latDelta)
                    args.add(lng - lngDelta)
                    args.add(lng + lngDelta)
                } else {
                    whereClauses.add("p.latitude IS NOT NULL AND p.longitude IS NOT NULL")
                }
            }
            null -> Unit
        }
        if (criteria.selectedCities.isNotEmpty()) {
            val placeholders = criteria.selectedCities.joinToString(",") { "?" }
            whereClauses.add("p.city IN ($placeholders)")
            args.addAll(criteria.selectedCities)
        }
        if (criteria.selectedCountries.isNotEmpty()) {
            val placeholders = criteria.selectedCountries.joinToString(",") { "?" }
            whereClauses.add("p.country IN ($placeholders)")
            args.addAll(criteria.selectedCountries)
        }

        // 12. Duplicate or Very Large Files (> 5 MB or matching size+dimensions signature)
        if (criteria.onlyExactDuplicates) {
            whereClauses.add(
                """
                (
                    p.sizeHash != '' AND (
                        SELECT COUNT(*) FROM indexed_photos p2 WHERE p2.sizeHash = p.sizeHash
                    ) > 1
                )
                """.trimIndent()
            )
        } else if (criteria.onlyLargeOrDuplicates) {
            whereClauses.add(
                """
                (
                    p.fileSizeBytes >= 5242880
                    OR (
                        p.sizeHash != '' AND (
                            SELECT COUNT(*) FROM indexed_photos p2 WHERE p2.sizeHash = p.sizeHash
                        ) > 1
                    )
                )
                """.trimIndent()
            )
        }

        // 13. Favorites & Exclude Screenshots
        if (criteria.favoritesOnly) {
            whereClauses.add("p.isFavorite = 1")
        }
        if (criteria.excludeScreenshots) {
            whereClauses.add("COALESCE(p.userOverrideCategory, p.category) != 'SCREENSHOT'")
        }

        val whereSql = if (whereClauses.isEmpty()) "" else " WHERE " + whereClauses.joinToString(" AND ")

        if (countOnly) {
            return SimpleSQLiteQuery("SELECT COUNT(*) FROM indexed_photos p$whereSql", args.toTypedArray())
        }

        val orderSql = when (criteria.sortBy) {
            PhotoSortOption.DATE_DESC -> " ORDER BY p.createdAt DESC"
            PhotoSortOption.DATE_ASC -> " ORDER BY p.createdAt ASC"
            PhotoSortOption.SIZE_DESC -> " ORDER BY p.fileSizeBytes DESC"
            PhotoSortOption.SIZE_ASC -> " ORDER BY p.fileSizeBytes ASC"
            PhotoSortOption.NAME_ASC -> " ORDER BY p.fileName COLLATE NOCASE ASC"
            PhotoSortOption.RELEVANCE -> {
                if (!criteria.visualMatchedPhotoIds.isNullOrEmpty()) {
                    val caseBuilder = StringBuilder(" ORDER BY CASE p.id ")
                    criteria.visualMatchedPhotoIds.forEachIndexed { idx, id ->
                        caseBuilder.append("WHEN ").append(id).append(" THEN ").append(idx).append(" ")
                    }
                    caseBuilder.append("ELSE 999999 END, p.createdAt DESC")
                    caseBuilder.toString()
                } else if (ftsMatchedIds.isNotEmpty()) {
                    val caseBuilder = StringBuilder(" ORDER BY CASE p.id ")
                    ftsMatchedIds.take(40).forEachIndexed { idx, id ->
                        caseBuilder.append("WHEN ").append(id).append(" THEN ").append(idx).append(" ")
                    }
                    caseBuilder.append("ELSE 999999 END, p.createdAt DESC")
                    caseBuilder.toString()
                } else {
                    " ORDER BY p.createdAt DESC"
                }
            }
        }

        val limitSql = if (limit != null && limit > 0) {
            args.add(limit)
            " LIMIT ?"
        } else {
            ""
        }

        // Lightweight gallery projection: omits heavy multi-KB ocrText & visualSignature blobs from
        // grid queries (PhotoDetailScreen fetches full row via observePhotoById) — cuts RAM ~80% on 35k+ libraries!
        val lightweightCols = """
            p.id, p.assetId, p.contentUri, p.filePath, p.fileName, p.folderName,
            p.fileSizeBytes, p.width, p.height, p.mimeType, p.formatTag, p.orientation,
            p.createdAt, p.modifiedAt, p.latitude, p.longitude, p.city, p.state, p.country,
            p.category, p.categoryConfidence, p.userOverrideCategory, p.faceCount,
            '' AS ocrText, p.hasExifCamera, p.cameraMakeModel, p.sizeHash,
            p.isIndexed, p.faceIndexed, p.ocrIndexed, p.isFavorite, '' AS visualSignature,
            p.aiTags
        """.trimIndent()

        return SimpleSQLiteQuery("SELECT $lightweightCols FROM indexed_photos p$whereSql$orderSql$limitSql", args.toTypedArray())
    }

    private fun resolveDateRange(criteria: PhotoFilterCriteria): Pair<Long?, Long?> {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance()
        return when (criteria.datePreset) {
            DatePreset.TODAY -> {
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis to now
            }
            DatePreset.LAST_7_DAYS -> (now - 7L * 24L * 3600L * 1000L) to now
            DatePreset.LAST_30_DAYS -> (now - 30L * 24L * 3600L * 1000L) to now
            DatePreset.THIS_YEAR -> {
                cal.set(Calendar.MONTH, Calendar.JANUARY)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis to now
            }
            DatePreset.CUSTOM, null -> criteria.dateFromMillis to criteria.dateToMillis
        }
    }

    private fun appendSingleTokenConditions(
        rawToken: String,
        likeArg: String,
        outParts: MutableList<String>,
        args: MutableList<Any>
    ) {
        outParts.add("p.fileName LIKE ?")
        args.add(likeArg)
        outParts.add("p.folderName LIKE ?")
        args.add(likeArg)
        outParts.add("p.ocrText LIKE ?")
        args.add(likeArg)
        outParts.add("p.aiTags LIKE ?")
        args.add(likeArg)
        outParts.add("p.city LIKE ?")
        args.add(likeArg)
        outParts.add("p.country LIKE ?")
        args.add(likeArg)
        outParts.add(
            """
            EXISTS (
                SELECT 1 FROM photo_faces pf
                INNER JOIN face_clusters fc ON pf.clusterId = fc.id
                WHERE pf.photoId = p.id
                  AND (fc.displayName LIKE ? OR fc.contactName LIKE ?)
            )
            """.trimIndent()
        )
        args.add(likeArg)
        args.add(likeArg)

        // Bilingual English + Hinglish visual/scene synonym expansion (e.g. "kutta" -> Dog, "khana" -> Food)
        val rawLower = rawToken.lowercase()
        val expandedSynonyms = PhotoSceneTagService.expandSearchSynonyms(rawLower)
        for (syn in expandedSynonyms) {
            if (syn == rawLower) continue
            val synLike = "%$syn%"
            outParts.add("p.aiTags LIKE ?")
            args.add(synLike)
            outParts.add("p.ocrText LIKE ?")
            args.add(synLike)
        }

        when (rawLower) {
            "smiling", "smile", "happy", "hasi", "muskaan" -> {
                outParts.add("EXISTS (SELECT 1 FROM photo_faces pf_s WHERE pf_s.photoId = p.id AND pf_s.smilingProb >= 0.60)")
            }
            "selfie", "selfies" -> {
                outParts.add("(p.faceCount >= 1 AND EXISTS (SELECT 1 FROM photo_faces pf_c WHERE pf_c.photoId = p.id AND pf_c.faceAreaRatio >= 0.055))")
            }
            "group", "family", "parivar", "dost", "friends" -> {
                outParts.add("p.faceCount >= 3")
            }
            "couple", "jodi" -> {
                outParts.add("p.faceCount = 2")
            }
        }
    }

    private data class NaturalQueryParsed(
        val remainingQuery: String,
        val dateFromMillis: Long? = null,
        val dateToMillis: Long? = null,
        val categories: Set<com.example.domain.model.PhotoCategory> = emptySet(),
        val favoritesOnly: Boolean = false
    )

    private fun parseNaturalSearchQuery(raw: String): NaturalQueryParsed {
        var text = raw.trim()
        if (text.isEmpty()) return NaturalQueryParsed("")

        var fromMs: Long? = null
        var toMs: Long? = null
        val cats = mutableSetOf<com.example.domain.model.PhotoCategory>()
        var favOnly = false

        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance()

        fun stripPhrase(pattern: Regex): Boolean {
            if (pattern.containsMatchIn(text)) {
                text = text.replace(pattern, " ").replace(Regex("\\s+"), " ").trim()
                return true
            }
            return false
        }

        if (stripPhrase(Regex("\\b(today)\\b", RegexOption.IGNORE_CASE))) {
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            fromMs = cal.timeInMillis
            toMs = now
        } else if (stripPhrase(Regex("\\b(yesterday)\\b", RegexOption.IGNORE_CASE))) {
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val startToday = cal.timeInMillis
            fromMs = startToday - 24L * 3600L * 1000L
            toMs = startToday - 1L
        } else if (stripPhrase(Regex("\\b(last\\s+week|past\\s+week|this\\s+week)\\b", RegexOption.IGNORE_CASE))) {
            fromMs = now - 7L * 24L * 3600L * 1000L
            toMs = now
        } else if (stripPhrase(Regex("\\b(last\\s+month|past\\s+month|this\\s+month)\\b", RegexOption.IGNORE_CASE))) {
            fromMs = now - 31L * 24L * 3600L * 1000L
            toMs = now
        } else if (stripPhrase(Regex("\\b(this\\s+year)\\b", RegexOption.IGNORE_CASE))) {
            cal.set(Calendar.MONTH, Calendar.JANUARY)
            cal.set(Calendar.DAY_OF_MONTH, 1)
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            fromMs = cal.timeInMillis
            toMs = now
        }

        if (stripPhrase(Regex("\\b(favorites?|favourites?|starred|liked)\\b", RegexOption.IGNORE_CASE))) {
            favOnly = true
        }
        if (stripPhrase(Regex("\\b(screenshots?|ss)\\b", RegexOption.IGNORE_CASE))) {
            cats.add(com.example.domain.model.PhotoCategory.SCREENSHOT)
        }
        if (stripPhrase(Regex("\\b(receipts?|bills?|invoices?)\\b", RegexOption.IGNORE_CASE))) {
            cats.add(com.example.domain.model.PhotoCategory.RECEIPT_BILL)
        }
        if (stripPhrase(Regex("\\b(handwritten|notes?)\\b", RegexOption.IGNORE_CASE))) {
            cats.add(com.example.domain.model.PhotoCategory.HANDWRITTEN_PAPER)
        }
        if (stripPhrase(Regex("\\b(whiteboards?)\\b", RegexOption.IGNORE_CASE))) {
            cats.add(com.example.domain.model.PhotoCategory.WHITEBOARD)
        }
        if (stripPhrase(Regex("\\b(id\\s+cards?)\\b", RegexOption.IGNORE_CASE))) {
            cats.add(com.example.domain.model.PhotoCategory.ID_CARD)
        }

        // Strip common filler prepositions only when other words remain (e.g. "Rahul in Delhi" -> "Rahul Delhi")
        val cleaned = text.replace(Regex("\\b(in|from|at|of|with|my|show|find)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        return NaturalQueryParsed(
            remainingQuery = if (cleaned.isNotEmpty()) cleaned else text,
            dateFromMillis = fromMs,
            dateToMillis = toMs,
            categories = cats,
            favoritesOnly = favOnly
        )
    }
}
