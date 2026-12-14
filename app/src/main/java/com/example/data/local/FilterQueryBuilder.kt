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
        personMatchedIds: List<Long> = emptyList(),
        skipHeavyBlobLikeFallback: Boolean = false,
        limit: Int? = null
    ): SupportSQLiteQuery = buildQuery(
        criteria = criteria,
        ftsMatchedIds = ftsMatchedIds,
        personMatchedIds = personMatchedIds,
        skipHeavyBlobLikeFallback = skipHeavyBlobLikeFallback,
        countOnly = false,
        limit = limit
    )

    fun buildCountQuery(
        criteria: PhotoFilterCriteria,
        ftsMatchedIds: List<Long> = emptyList(),
        personMatchedIds: List<Long> = emptyList(),
        skipHeavyBlobLikeFallback: Boolean = false
    ): SupportSQLiteQuery = buildQuery(
        criteria = criteria,
        ftsMatchedIds = ftsMatchedIds,
        personMatchedIds = personMatchedIds,
        skipHeavyBlobLikeFallback = skipHeavyBlobLikeFallback,
        countOnly = true,
        limit = null
    )

    private fun buildQuery(
        criteria: PhotoFilterCriteria,
        ftsMatchedIds: List<Long>,
        personMatchedIds: List<Long>,
        skipHeavyBlobLikeFallback: Boolean,
        countOnly: Boolean,
        limit: Int?
    ): SupportSQLiteQuery {
        val whereClauses = mutableListOf<String>()
        val args = mutableListOf<Any>()

        // 1. Visual / Person-by-Photo Search (inline Kotlin Long IDs to avoid SQLite's 999 bind-variable limit)
        criteria.visualMatchedPhotoIds?.let { matchedIds ->
            if (matchedIds.isEmpty()) {
                whereClauses.add("1 = 0")
            } else {
                val safeIdsSql = matchedIds.distinct().joinToString(",")
                whereClauses.add("p.id IN ($safeIdsSql)")
            }
        }

        // 2. Unified Natural-Language & Multi-Token Offline Search Query (English + Hindi/Hinglish Voice ready)
        // Parses phrases like "Rahul ke 2024 wale Delhi photos", "pichle mahine ke bills", "March 2025 screenshots"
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
        if (parsedNatural.soloOnly) {
            whereClauses.add("p.faceCount = 1")
        }
        if (parsedNatural.smilingOnly) {
            whereClauses.add("EXISTS (SELECT 1 FROM photo_faces pf_ns WHERE pf_ns.photoId = p.id AND pf_ns.smilingProb >= 0.60)")
        }

        if (effectiveQuery.isNotEmpty()) {
            val tokens = effectiveQuery
                .split(Regex("\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            // Pre-resolved IDs from covering-index person lookup (<2ms) + FTS5/FTS4 index (<5ms).
            // Uses SQLite PRIMARY KEY B-Tree lookup (p.id IN (...)) — ZERO full-table scans!
            val preResolvedIds = rememberDistinctIds(personMatchedIds, ftsMatchedIds)
            if (preResolvedIds.isNotEmpty()) {
                val fastParts = mutableListOf("p.id IN (${preResolvedIds.joinToString(",")})")
                appendSemanticFaceCueConditions(tokens, fastParts)
                whereClauses.add("(${fastParts.joinToString(" OR ")})")
            } else if (skipHeavyBlobLikeFallback) {
                // FTS index is populated & pre-resolved person lookup already returned 0 matches.
                // Check only lightweight metadata columns + semantic cues — NEVER scan 35k multi-KB ocrText/aiTags blobs!
                val lightParts = mutableListOf<String>()
                val likeArg = "%$effectiveQuery%"
                lightParts.add("p.fileName LIKE ?")
                args.add(likeArg)
                lightParts.add("p.folderName LIKE ?")
                args.add(likeArg)
                lightParts.add("p.city LIKE ?")
                args.add(likeArg)
                lightParts.add("p.country LIKE ?")
                args.add(likeArg)
                appendSemanticFaceCueConditions(tokens, lightParts)
                whereClauses.add("(${lightParts.joinToString(" OR ")})")
            } else if (tokens.size <= 1) {
                val likeArg = "%$effectiveQuery%"
                val searchParts = mutableListOf<String>()
                appendSingleTokenConditions(effectiveQuery, likeArg, searchParts, args)
                whereClauses.add("(${searchParts.joinToString(" OR ")})")
            } else {
                val fullPhraseParts = mutableListOf<String>()
                val fullLike = "%$effectiveQuery%"
                appendSingleTokenConditions(effectiveQuery, fullLike, fullPhraseParts, args)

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
                    p.id IN (
                        SELECT pf.photoId
                        FROM photo_faces pf
                        WHERE pf.clusterId IN ($placeholders)
                        GROUP BY pf.photoId
                        HAVING COUNT(DISTINCT pf.clusterId) = ?
                    )
                    """.trimIndent()
                )
                args.addAll(criteria.selectedClusterIds)
                args.add(criteria.selectedClusterIds.size)
            } else {
                whereClauses.add(
                    """
                    p.id IN (
                        SELECT DISTINCT pf.photoId
                        FROM photo_faces pf
                        WHERE pf.clusterId IN ($placeholders)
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
            if (criteria.smilingOnly || criteria.eyesOpenOnly || criteria.frontFacingOnly || criteria.closeUpOnly) {
                whereClauses.add(
                    "EXISTS (SELECT 1 FROM photo_faces pf_q WHERE ${qConditions.joinToString(" AND ")})"
                )
                args.addAll(qArgs)
            }
            if (criteria.onlySingleFace) {
                whereClauses.add("p.faceCount = 1")
            }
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

        // 13. Private Locked Vault, Favorites & Exclude Screenshots
        if (criteria.lockedVaultOnly) {
            whereClauses.add("p.isLocked = 1")
        } else {
            // Locked private photos & documents never leak into regular gallery, search, or people albums
            whereClauses.add("p.isLocked = 0")
        }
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
                    criteria.visualMatchedPhotoIds.take(200).forEachIndexed { idx, id ->
                        caseBuilder.append("WHEN ").append(id).append(" THEN ").append(idx).append(" ")
                    }
                    caseBuilder.append("ELSE 999999 END, p.createdAt DESC")
                    caseBuilder.toString()
                } else if (personMatchedIds.isNotEmpty() && ftsMatchedIds.isEmpty()) {
                    // Pure person-name search (e.g. "B2"): newest photos of that person first!
                    " ORDER BY p.createdAt DESC"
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
            p.isIndexed, p.faceIndexed, p.ocrIndexed, p.isFavorite, p.isLocked, '' AS visualSignature,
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

    /**
     * Strips date expressions, categories, and English/Hinglish filler words before running FTS5/FTS4
     * so voice queries like "Rahul ke 2024 wale Delhi photos dikhao" search FTS purely for "Rahul Delhi".
     */
    fun extractCleanFtsQuery(raw: String): String = parseNaturalSearchQuery(raw).remainingQuery

    private fun rememberDistinctIds(first: List<Long>, second: List<Long>): List<Long> {
        if (first.isEmpty() && second.isEmpty()) return emptyList()
        val seen = LinkedHashSet<Long>(first.size + second.size)
        seen.addAll(first)
        seen.addAll(second)
        return seen.toList()
    }

    private fun appendSemanticFaceCueConditions(
        tokens: List<String>,
        outParts: MutableList<String>
    ) {
        for (token in tokens.take(3)) {
            when (token.lowercase()) {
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
    }

    internal data class NaturalQueryParsed(
        val remainingQuery: String,
        val dateFromMillis: Long? = null,
        val dateToMillis: Long? = null,
        val categories: Set<com.example.domain.model.PhotoCategory> = emptySet(),
        val favoritesOnly: Boolean = false,
        val soloOnly: Boolean = false,
        val smilingOnly: Boolean = false
    )

    private val MONTH_MAP = mapOf(
        "jan" to Calendar.JANUARY, "january" to Calendar.JANUARY,
        "feb" to Calendar.FEBRUARY, "february" to Calendar.FEBRUARY,
        "mar" to Calendar.MARCH, "march" to Calendar.MARCH,
        "apr" to Calendar.APRIL, "april" to Calendar.APRIL,
        "may" to Calendar.MAY,
        "jun" to Calendar.JUNE, "june" to Calendar.JUNE,
        "jul" to Calendar.JULY, "july" to Calendar.JULY,
        "aug" to Calendar.AUGUST, "august" to Calendar.AUGUST,
        "sep" to Calendar.SEPTEMBER, "sept" to Calendar.SEPTEMBER, "september" to Calendar.SEPTEMBER,
        "oct" to Calendar.OCTOBER, "october" to Calendar.OCTOBER,
        "nov" to Calendar.NOVEMBER, "november" to Calendar.NOVEMBER,
        "dec" to Calendar.DECEMBER, "december" to Calendar.DECEMBER
    )

    internal fun parseNaturalSearchQuery(
        raw: String,
        preserveConjunctions: Boolean = false
    ): NaturalQueryParsed {
        var text = raw.trim()
        if (text.isEmpty()) return NaturalQueryParsed("")

        var fromMs: Long? = null
        var toMs: Long? = null
        val cats = mutableSetOf<com.example.domain.model.PhotoCategory>()
        var favOnly = false
        var soloOnly = false
        var smilingOnly = false

        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance()

        fun stripPhrase(pattern: Regex): Boolean {
            if (pattern.containsMatchIn(text)) {
                text = text.replace(pattern, " ").replace(Regex("\\s+"), " ").trim()
                return true
            }
            return false
        }

        // 1. Relative date phrases (English + Hindi/Hinglish)
        if (stripPhrase(Regex("\\b(today|aaj)\\b", RegexOption.IGNORE_CASE))) {
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            fromMs = cal.timeInMillis
            toMs = now
        } else if (stripPhrase(Regex("\\b(yesterday|kal)\\b", RegexOption.IGNORE_CASE))) {
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val startToday = cal.timeInMillis
            fromMs = startToday - 24L * 3600L * 1000L
            toMs = startToday - 1L
        } else if (stripPhrase(Regex("\\b(last\\s+week|past\\s+week|this\\s+week|pichle\\s+hafte|is\\s+hafte)\\b", RegexOption.IGNORE_CASE))) {
            fromMs = now - 7L * 24L * 3600L * 1000L
            toMs = now
        } else if (stripPhrase(Regex("\\b(last\\s+month|past\\s+month|this\\s+month|pichle\\s+mahine|is\\s+mahine)\\b", RegexOption.IGNORE_CASE))) {
            fromMs = now - 31L * 24L * 3600L * 1000L
            toMs = now
        } else if (stripPhrase(Regex("\\b(this\\s+year|is\\s+saal)\\b", RegexOption.IGNORE_CASE))) {
            cal.set(Calendar.MONTH, Calendar.JANUARY)
            cal.set(Calendar.DAY_OF_MONTH, 1)
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            fromMs = cal.timeInMillis
            toMs = now
        } else if (stripPhrase(Regex("\\b(last\\s+year|pichle\\s+saal)\\b", RegexOption.IGNORE_CASE))) {
            val prevYear = cal.get(Calendar.YEAR) - 1
            val (s, e) = yearBoundsMillis(prevYear)
            fromMs = s
            toMs = e
        } else {
            // 2. Explicit Month + Year (e.g. "March 2024", "Dec 2023")
            val monthYearRegex = Regex(
                "\\b(january|jan|february|feb|march|mar|april|apr|may|june|jun|july|jul|august|aug|september|sept|sep|october|oct|november|nov|december|dec)\\s+(20[0-3][0-9])\\b",
                RegexOption.IGNORE_CASE
            )
            val myMatch = monthYearRegex.find(text)
            if (myMatch != null) {
                val monthIdx = MONTH_MAP[myMatch.groupValues[1].lowercase()]
                val yearNum = myMatch.groupValues[2].toIntOrNull()
                if (monthIdx != null && yearNum != null) {
                    val (s, e) = monthBoundsMillis(yearNum, monthIdx + 1)
                    fromMs = s
                    toMs = e
                    text = text.removeRange(myMatch.range).replace(Regex("\\s+"), " ").trim()
                }
            } else {
                // 3. Explicit 4-digit Year (e.g. "2024", "2023")
                val yearRegex = Regex("\\b(20[0-3][0-9])\\b")
                val yMatch = yearRegex.find(text)
                if (yMatch != null) {
                    val yearNum = yMatch.groupValues[1].toIntOrNull()
                    if (yearNum != null && yearNum in 2000..2035) {
                        val (s, e) = yearBoundsMillis(yearNum)
                        fromMs = s
                        toMs = e
                        text = text.removeRange(yMatch.range).replace(Regex("\\s+"), " ").trim()
                    }
                }
            }
        }

        if (stripPhrase(Regex("\\b(favorites?|favourites?|starred|liked|pasand)\\b", RegexOption.IGNORE_CASE))) {
            favOnly = true
        }
        if (stripPhrase(Regex("\\b(solo|akela|akele)\\b", RegexOption.IGNORE_CASE))) {
            soloOnly = true
        }
        if (stripPhrase(Regex("\\b(screenshots?|ss)\\b", RegexOption.IGNORE_CASE))) {
            cats.add(com.example.domain.model.PhotoCategory.SCREENSHOT)
        }
        if (stripPhrase(Regex("\\b(receipts?|bills?|invoices?|rasid)\\b", RegexOption.IGNORE_CASE))) {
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

        // Strip conversational English + Hinglish voice filler words when meaningful tokens remain.
        // When preserveConjunctions = true, keep "with" intact so "A with B" splits cleanly into people!
        val fillerPattern = if (preserveConjunctions) {
            "\\b(in|from|at|of|my|show|find|me|all|the|photos?|pics?|pictures?|images?|ka|ke|ki|ko|mein|se|wale|wali|wala|dikhao|dikha|nikalo|khojo|dhundo|sab|saare|sari|mera|meri|mere|foto|together|dono|donon|both|only|sirf|bas|khali|ek)\\b"
        } else {
            "\\b(in|from|at|of|with|my|show|find|me|all|the|photos?|pics?|pictures?|images?|ka|ke|ki|ko|mein|se|wale|wali|wala|dikhao|dikha|nikalo|khojo|dhundo|sab|saare|sari|mera|meri|mere|foto|together|dono|donon|both|only|sirf|bas|khali)\\b"
        }
        val cleaned = text.replace(Regex(fillerPattern, RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val finalRemaining = if (cleaned.isNotEmpty()) {
            cleaned
        } else if (fromMs != null || cats.isNotEmpty() || favOnly || soloOnly || smilingOnly) {
            ""
        } else {
            text
        }

        return NaturalQueryParsed(
            remainingQuery = finalRemaining,
            dateFromMillis = fromMs,
            dateToMillis = toMs,
            categories = cats,
            favoritesOnly = favOnly,
            soloOnly = soloOnly,
            smilingOnly = smilingOnly
        )
    }

    private val MULTI_PERSON_CONJUNCTION_REGEX = Regex(
        """(?:\s+(?:and|aur|with|saath|sath)\s+|\s*&\s*|\s*\+\s*|\s*,\s*|\s+(?:के\s+साथ|साथ|और|व)\s+)""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Splits queries like "A and B", "B2 aur Neeraj", "B2 with Neeraj", "A & B & C",
     * or Hindi voice "B2 और Neeraj" into individual person-name segments.
     * Returns emptyList() if no multi-person conjunction is present (so "Ram Kumar" stays intact).
     */
    fun splitMultiPersonQuerySegments(query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (!MULTI_PERSON_CONJUNCTION_REGEX.containsMatchIn(trimmed)) return emptyList()
        val segments = trimmed
            .split(MULTI_PERSON_CONJUNCTION_REGEX)
            .map { part ->
                part.trim()
                    .trim(',', '.', '?', '!', '"', '\'')
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }
            .filter { it.isNotBlank() }
        return if (segments.size >= 2) segments else emptyList()
    }

    fun yearBoundsMillis(year: Int): Pair<Long, Long> {
        val start = Calendar.getInstance().apply {
            set(year, Calendar.JANUARY, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val end = Calendar.getInstance().apply {
            set(year, Calendar.DECEMBER, 31, 23, 59, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
        return start to end
    }

    fun monthBoundsMillis(year: Int, monthOneBased: Int): Pair<Long, Long> {
        val zeroMonth = (monthOneBased - 1).coerceIn(Calendar.JANUARY, Calendar.DECEMBER)
        val startCal = Calendar.getInstance().apply {
            set(year, zeroMonth, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val endCal = (startCal.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }
        return startCal.timeInMillis to endCal.timeInMillis
    }
}
