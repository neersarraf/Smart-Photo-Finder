package com.example.data.local

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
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
        ftsMatchedIds: List<Long> = emptyList()
    ): SupportSQLiteQuery = buildQuery(criteria, ftsMatchedIds, countOnly = false)

    fun buildCountQuery(
        criteria: PhotoFilterCriteria,
        ftsMatchedIds: List<Long> = emptyList()
    ): SupportSQLiteQuery = buildQuery(criteria, ftsMatchedIds, countOnly = true)

    private fun buildQuery(
        criteria: PhotoFilterCriteria,
        ftsMatchedIds: List<Long>,
        countOnly: Boolean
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

        // 2. Unified Google Photos-Style Search Query
        // Supports single names ("Rahul"), multiple people ("Rahul Priya"), or person + place/expression ("Rahul Delhi", "Rahul smiling")
        val trimmedQuery = criteria.searchQuery.trim()
        if (trimmedQuery.isNotEmpty()) {
            val tokens = trimmedQuery
                .split(Regex("\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            if (tokens.size <= 1) {
                val likeArg = "%$trimmedQuery%"
                val searchParts = mutableListOf<String>()
                appendSingleTokenConditions(trimmedQuery, likeArg, searchParts, args)
                if (ftsMatchedIds.isNotEmpty()) {
                    val ftsPlaceholders = ftsMatchedIds.joinToString(",") { "?" }
                    searchParts.add("p.id IN ($ftsPlaceholders)")
                    args.addAll(ftsMatchedIds)
                }
                whereClauses.add("(${searchParts.joinToString(" OR ")})")
            } else {
                // Full-phrase match OR every individual word matches across person names, places, OCR, folders, or face keywords
                val fullPhraseParts = mutableListOf<String>()
                val fullLike = "%$trimmedQuery%"
                appendSingleTokenConditions(trimmedQuery, fullLike, fullPhraseParts, args)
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

        // 10. Advanced Faces & People Filters (Exact Count + Include AND/OR + Exclude NOT + Expression/Quality)
        when (criteria.faceFilterMode) {
            FaceFilterMode.ANY_FACE -> whereClauses.add("p.faceCount > 0")
            FaceFilterMode.SINGLE_PERSON -> whereClauses.add("p.faceCount = 1")
            FaceFilterMode.COUPLE_2 -> whereClauses.add("p.faceCount = 2")
            FaceFilterMode.GROUP_3_TO_5 -> whereClauses.add("p.faceCount BETWEEN 3 AND 5")
            FaceFilterMode.CROWD_6_PLUS -> whereClauses.add("p.faceCount >= 6")
            FaceFilterMode.NO_FACES -> whereClauses.add("p.faceCount = 0")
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
        if (criteria.onlyLargeOrDuplicates) {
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

        return SimpleSQLiteQuery("SELECT p.* FROM indexed_photos p$whereSql$orderSql", args.toTypedArray())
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

        when (rawToken.lowercase()) {
            "smiling", "smile", "happy" -> {
                outParts.add("EXISTS (SELECT 1 FROM photo_faces pf_s WHERE pf_s.photoId = p.id AND pf_s.smilingProb >= 0.60)")
            }
            "solo", "selfie", "portrait" -> {
                outParts.add("p.faceCount = 1")
            }
            "couple", "pair" -> {
                outParts.add("p.faceCount = 2")
            }
            "group", "family", "friends" -> {
                outParts.add("p.faceCount >= 3")
            }
            "crowd" -> {
                outParts.add("p.faceCount >= 6")
            }
        }
    }
}
