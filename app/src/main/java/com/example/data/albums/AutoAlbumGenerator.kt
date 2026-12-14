package com.example.data.albums

import com.example.data.local.AutoAlbumPhotoRow
import com.example.domain.model.AutoAlbum
import com.example.domain.model.AutoAlbumType
import com.example.domain.model.OnThisDayMemory
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Offline Auto-Album Generator that analyzes photo timestamps, GPS coordinates,
 * cities, face counts, and AI scene tags to automatically organize photos into:
 * 1. Trips (GPS clusters >= 45 km away from detected Home Base across multi-day spans)
 * 2. Holidays & Festivals (fixed global + Indian lunar/solar holiday windows 2018–2028)
 * 3. Detected Events & Gatherings (dense date-range bursts & local GPS outings)
 */
object AutoAlbumGenerator {

    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 86_400_000L
    private const val TRIP_HOME_DISTANCE_KM = 45.0
    private const val TRIP_MAX_GAP_MS = 4L * DAY_MS
    private const val TRIP_LEG_MAX_KM = 220.0
    private const val EVENT_MAX_GAP_MS = 6L * HOUR_MS
    private const val EVENT_GPS_SPLIT_KM = 15.0

    private data class HomeBase(
        val latitude: Double,
        val longitude: Double,
        val city: String?
    )

    private data class HolidayWindow(
        val name: String,
        val year: Int,
        val startMillis: Long,
        val endMillis: Long
    )

    fun generateAlbums(rows: List<AutoAlbumPhotoRow>): List<AutoAlbum> {
        if (rows.size < 3) return emptyList()

        val sorted = rows.sortedBy { it.createdAt }
        val homeBase = detectHomeBase(sorted)
        val albums = mutableListOf<AutoAlbum>()
        val claimedIds = HashSet<Long>()

        // 1. Detect Trips using GPS clusters far from Home Base + temporal spans
        val trips = detectTripAlbums(sorted, homeBase)
        for (trip in trips) {
            albums.add(trip)
            claimedIds.addAll(trip.photoIds)
        }

        // 2. Detect Holidays & Festivals across remaining photos
        val remainingAfterTrips = sorted.filter { it.id !in claimedIds }
        val holidays = detectHolidayAlbums(remainingAfterTrips)
        for (holiday in holidays) {
            albums.add(holiday)
            claimedIds.addAll(holiday.photoIds)
        }

        // 3. Detect Local Events, Celebrations & Outings via date-range bursts + GPS clusters
        val remainingAfterHolidays = sorted.filter { it.id !in claimedIds }
        val events = detectEventAlbums(remainingAfterHolidays, homeBase)
        albums.addAll(events)

        return albums
            .sortedByDescending { it.endMillis }
            .take(80)
    }

    /**
     * Finds "On This Day" memories from previous years captured on today's calendar day (±1 day).
     * Groups chronologically by year so users can relive past anniversaries with 1 tap.
     */
    fun generateOnThisDayMemories(
        rows: List<AutoAlbumPhotoRow>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<OnThisDayMemory> {
        if (rows.isEmpty()) return emptyList()
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val currentYear = nowCal.get(Calendar.YEAR)
        val currentDayOfYear = nowCal.get(Calendar.DAY_OF_YEAR)

        val photoCal = Calendar.getInstance()
        val byYear = LinkedHashMap<Int, MutableList<AutoAlbumPhotoRow>>()
        for (row in rows) {
            if (row.createdAt <= 0L) continue
            photoCal.timeInMillis = row.createdAt
            val year = photoCal.get(Calendar.YEAR)
            if (year >= currentYear || year < 1995) continue
            val dayOfYear = photoCal.get(Calendar.DAY_OF_YEAR)
            val diff = abs(dayOfYear - currentDayOfYear)
            if (diff <= 1 || diff >= 364) {
                byYear.getOrPut(year) { mutableListOf() }.add(row)
            }
        }

        if (byYear.isEmpty()) return emptyList()
        return byYear.entries
            .sortedByDescending { it.key }
            .mapNotNull { (year, list) ->
                if (list.size < 2) return@mapNotNull null
                val sortedList = list.sortedBy { it.createdAt }
                val yearsAgo = (currentYear - year).coerceAtLeast(1)
                val title = if (yearsAgo == 1) "1 Year Ago Today" else "$yearsAgo Years Ago Today"
                val dateLabel = formatDateRange(sortedList.first().createdAt, sortedList.last().createdAt)
                OnThisDayMemory(
                    year = year,
                    yearsAgo = yearsAgo,
                    title = title,
                    dateLabel = dateLabel,
                    photoIds = sortedList.map { it.id },
                    highlightPhotoIds = selectHighlightIds(sortedList, maxSlides = 18),
                    coverUris = selectCoverUris(sortedList)
                )
            }
            .take(10)
    }

    private fun detectHomeBase(rows: List<AutoAlbumPhotoRow>): HomeBase? {
        val gpsRows = rows.filter { it.latitude != null && it.longitude != null }
        if (gpsRows.size < 8) return null

        // Quantize coordinates into ~15 km grid cells and count DISTINCT active days
        // so a single 3-day vacation with 400 photos never beats the user's actual home city.
        val cellDays = HashMap<Pair<Int, Int>, HashSet<Long>>()
        val cellPhotos = HashMap<Pair<Int, Int>, MutableList<AutoAlbumPhotoRow>>()

        for (r in gpsRows) {
            val lat = r.latitude ?: continue
            val lng = r.longitude ?: continue
            val cell = floor(lat / 0.14).toInt() to floor(lng / 0.14).toInt()
            val dayKey = r.createdAt / DAY_MS
            cellDays.getOrPut(cell) { HashSet() }.add(dayKey)
            cellPhotos.getOrPut(cell) { mutableListOf() }.add(r)
        }

        val bestCell = cellDays.entries
            .maxWithOrNull(
                compareBy<Map.Entry<Pair<Int, Int>, HashSet<Long>>> { it.value.size }
                    .thenBy { cellPhotos[it.key]?.size ?: 0 }
            ) ?: return null

        // Require at least 3 distinct days in the densest cell to establish a home base
        if (bestCell.value.size < 3) return null

        val homePhotos = cellPhotos[bestCell.key].orEmpty()
        val avgLat = homePhotos.mapNotNull { it.latitude }.average()
        val avgLng = homePhotos.mapNotNull { it.longitude }.average()
        val topCity = mostCommonCity(homePhotos)
        return HomeBase(avgLat, avgLng, topCity)
    }

    private fun detectTripAlbums(
        sorted: List<AutoAlbumPhotoRow>,
        homeBase: HomeBase?
    ): List<AutoAlbum> {
        if (homeBase == null) return emptyList()

        // Find all GPS-tagged photos clearly away from home base
        val awayGps = sorted.filter { row ->
            val lat = row.latitude
            val lng = row.longitude
            if (lat != null && lng != null) {
                haversineKm(homeBase.latitude, homeBase.longitude, lat, lng) >= TRIP_HOME_DISTANCE_KM
            } else {
                false
            }
        }
        if (awayGps.size < 4) return emptyList()

        // Group consecutive away photos into Trip clusters by time gap & geographic continuity
        val rawTrips = mutableListOf<MutableList<AutoAlbumPhotoRow>>()
        var current = mutableListOf(awayGps.first())
        var curLatSum = awayGps.first().latitude!!
        var curLngSum = awayGps.first().longitude!!

        for (i in 1 until awayGps.size) {
            val prev = awayGps[i - 1]
            val item = awayGps[i]
            val timeGap = item.createdAt - prev.createdAt
            val centroidLat = curLatSum / current.size
            val centroidLng = curLngSum / current.size
            val legKm = haversineKm(centroidLat, centroidLng, item.latitude!!, item.longitude!!)

            if (timeGap <= TRIP_MAX_GAP_MS && legKm <= TRIP_LEG_MAX_KM) {
                current.add(item)
                curLatSum += item.latitude
                curLngSum += item.longitude
            } else {
                if (current.size >= 4) rawTrips.add(current)
                current = mutableListOf(item)
                curLatSum = item.latitude
                curLngSum = item.longitude
            }
        }
        if (current.size >= 4) rawTrips.add(current)

        val result = mutableListOf<AutoAlbum>()
        for (gpsCluster in rawTrips) {
            val startMs = gpsCluster.first().createdAt
            val endMs = gpsCluster.last().createdAt

            // Bridge indoor/GPS-less photos taken within the exact same trip window (start..end)
            val fullTripPhotos = sorted.filter { p ->
                p.createdAt in startMs..endMs && (
                    p.latitude == null || p.longitude == null ||
                        haversineKm(homeBase.latitude, homeBase.longitude, p.latitude, p.longitude) >= TRIP_HOME_DISTANCE_KM * 0.7
                    )
            }
            if (fullTripPhotos.size < 4) continue

            val avgLat = gpsCluster.mapNotNull { it.latitude }.average()
            val avgLng = gpsCluster.mapNotNull { it.longitude }.average()
            val distKm = haversineKm(homeBase.latitude, homeBase.longitude, avgLat, avgLng).roundToInt()

            val cities = gpsCluster.mapNotNull { it.city?.trim()?.takeIf(String::isNotEmpty) }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .map { it.key }
            val primaryCity = cities.firstOrNull()
            val primaryCountry = gpsCluster.mapNotNull { it.country?.trim()?.takeIf(String::isNotEmpty) }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key

            val spanDays = (((endMs - startMs) / DAY_MS) + 1L).toInt().coerceAtLeast(1)
            val title = when {
                cities.size >= 2 -> "${cities[0]} & ${cities[1]} Trip"
                primaryCity != null && spanDays >= 3 -> "$spanDays-Day Trip to $primaryCity"
                primaryCity != null -> "Trip to $primaryCity"
                primaryCountry != null -> "Trip to $primaryCountry"
                spanDays >= 2 -> "$spanDays-Day Getaway"
                else -> "Road Trip · ${formatMonthYear(startMs)}"
            }
            val locationLabel = when {
                primaryCity != null && primaryCountry != null -> "$primaryCity, $primaryCountry"
                primaryCity != null -> primaryCity
                primaryCountry != null -> primaryCountry
                else -> "${distKm} km away"
            }
            val dateRange = formatDateRange(startMs, endMs)
            val subtitle = "${fullTripPhotos.size} photos · $locationLabel"
            val covers = selectCoverUris(fullTripPhotos)
            val highlights = selectHighlightIds(fullTripPhotos)

            result.add(
                AutoAlbum(
                    id = "trip_${startMs}_${endMs}_${primaryCity ?: distKm}",
                    title = title,
                    subtitle = subtitle,
                    type = AutoAlbumType.TRIP,
                    startMillis = startMs,
                    endMillis = endMs,
                    dateRangeLabel = dateRange,
                    locationLabel = locationLabel,
                    distanceFromHomeKm = distKm,
                    centerLatitude = avgLat,
                    centerLongitude = avgLng,
                    photoIds = fullTripPhotos.map { it.id },
                    coverUris = covers,
                    highlightPhotoIds = highlights
                )
            )
        }
        return result
    }

    private fun detectHolidayAlbums(rows: List<AutoAlbumPhotoRow>): List<AutoAlbum> {
        if (rows.size < 3) return emptyList()

        val years = rows.map { yearOf(it.createdAt) }.distinct()
        val holidayWindows = years.flatMap { buildHolidayWindowsForYear(it) }
        val albums = mutableListOf<AutoAlbum>()
        val usedIds = HashSet<Long>()

        for (window in holidayWindows) {
            val matched = rows.filter { it.id !in usedIds && it.createdAt in window.startMillis..window.endMillis }
            if (matched.size < 3) continue
            usedIds.addAll(matched.map { it.id })

            val startMs = matched.first().createdAt
            val endMs = matched.last().createdAt
            val topCity = mostCommonCity(matched)
            val dateRange = formatDateRange(startMs, endMs)
            val title = "${window.name} ${window.year}"
            val subtitle = buildString {
                append("${matched.size} photos")
                if (!topCity.isNullOrBlank()) append(" · $topCity")
            }
            val gpsOnly = matched.filter { it.latitude != null && it.longitude != null }
            val avgLat = gpsOnly.takeIf { it.isNotEmpty() }?.mapNotNull { it.latitude }?.average()
            val avgLng = gpsOnly.takeIf { it.isNotEmpty() }?.mapNotNull { it.longitude }?.average()

            albums.add(
                AutoAlbum(
                    id = "holiday_${window.name.lowercase().replace(" ", "_")}_${window.year}",
                    title = title,
                    subtitle = subtitle,
                    type = AutoAlbumType.HOLIDAY,
                    startMillis = startMs,
                    endMillis = endMs,
                    dateRangeLabel = dateRange,
                    locationLabel = topCity,
                    centerLatitude = avgLat,
                    centerLongitude = avgLng,
                    photoIds = matched.map { it.id },
                    coverUris = selectCoverUris(matched),
                    highlightPhotoIds = selectHighlightIds(matched)
                )
            )
        }
        return albums
    }

    private fun detectEventAlbums(
        rows: List<AutoAlbumPhotoRow>,
        homeBase: HomeBase?
    ): List<AutoAlbum> {
        if (rows.size < 4) return emptyList()

        // Segment photos into contiguous spatio-temporal clusters (gap > 6h or GPS jump > 15km splits cluster)
        val clusters = mutableListOf<MutableList<AutoAlbumPhotoRow>>()
        var current = mutableListOf(rows.first())

        for (i in 1 until rows.size) {
            val prev = rows[i - 1]
            val item = rows[i]
            val timeGap = item.createdAt - prev.createdAt
            val gpsSplit = if (
                prev.latitude != null && prev.longitude != null &&
                item.latitude != null && item.longitude != null
            ) {
                haversineKm(prev.latitude, prev.longitude, item.latitude, item.longitude) > EVENT_GPS_SPLIT_KM
            } else {
                false
            }

            if (timeGap <= EVENT_MAX_GAP_MS && !gpsSplit) {
                current.add(item)
            } else {
                clusters.add(current)
                current = mutableListOf(item)
            }
        }
        clusters.add(current)

        val albums = mutableListOf<AutoAlbum>()
        for (cluster in clusters) {
            val facePhotoCount = cluster.count { it.faceCount >= 1 }
            val groupPhotoCount = cluster.count { it.faceCount >= 2 }
            val hasEnoughForEvent = cluster.size >= 5 || (cluster.size >= 4 && groupPhotoCount >= 2)
            if (!hasEnoughForEvent) continue

            val startMs = cluster.first().createdAt
            val endMs = cluster.last().createdAt
            val topCity = mostCommonCity(cluster)
            val gpsOnly = cluster.filter { it.latitude != null && it.longitude != null }
            val avgLat = gpsOnly.takeIf { it.isNotEmpty() }?.mapNotNull { it.latitude }?.average()
            val avgLng = gpsOnly.takeIf { it.isNotEmpty() }?.mapNotNull { it.longitude }?.average()
            val distKm = if (homeBase != null && avgLat != null && avgLng != null) {
                haversineKm(homeBase.latitude, homeBase.longitude, avgLat, avgLng).roundToInt()
            } else {
                null
            }

            val title = inferEventTitle(cluster, topCity, startMs, groupPhotoCount, facePhotoCount)
            val dateRange = formatDateRange(startMs, endMs)
            val subtitle = buildString {
                append("${cluster.size} photos")
                if (!topCity.isNullOrBlank()) append(" · $topCity")
            }

            albums.add(
                AutoAlbum(
                    id = "event_${startMs}_${cluster.size}",
                    title = title,
                    subtitle = subtitle,
                    type = AutoAlbumType.EVENT,
                    startMillis = startMs,
                    endMillis = endMs,
                    dateRangeLabel = dateRange,
                    locationLabel = topCity,
                    distanceFromHomeKm = distKm?.takeIf { it >= 5 },
                    centerLatitude = avgLat,
                    centerLongitude = avgLng,
                    photoIds = cluster.map { it.id },
                    coverUris = selectCoverUris(cluster),
                    highlightPhotoIds = selectHighlightIds(cluster)
                )
            )
        }
        return albums
    }

    private fun inferEventTitle(
        cluster: List<AutoAlbumPhotoRow>,
        city: String?,
        startMs: Long,
        groupPhotoCount: Int,
        facePhotoCount: Int
    ): String {
        val tagCounts = HashMap<String, Int>()
        for (r in cluster) {
            if (r.aiTags.isBlank()) continue
            r.aiTags.split(',', '|', ';')
                .map { it.trim().lowercase() }
                .filter { it.length >= 3 }
                .forEach { t -> tagCounts[t] = (tagCounts[t] ?: 0) + 1 }
        }
        fun hasTag(vararg keywords: String): Boolean =
            keywords.any { kw -> tagCounts.entries.any { (k, c) -> c >= 2 && k.contains(kw) } }

        val cal = Calendar.getInstance().apply { timeInMillis = startMs }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val isWeekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY

        val base = when {
            hasTag("cake", "candle", "balloon", "birthday") -> "Birthday Celebration"
            hasTag("wedding", "bride", "groom", "ceremony") -> "Wedding Moments"
            hasTag("beach", "ocean", "sea", "coast") -> "Beach Day"
            hasTag("mountain", "hill", "trek", "forest", "nature") -> "Nature Outing"
            hasTag("concert", "stage", "party", "nightlife") -> "Night Out & Music"
            hasTag("restaurant", "food", "dinner", "cuisine", "dish") && hour >= 18 -> "Dinner Outing"
            hasTag("food", "cafe", "coffee", "restaurant") -> "Food & Hangout"
            hasTag("temple", "shrine", "church", "mosque") -> "Temple Visit"
            groupPhotoCount >= 3 && hour >= 18 -> "Evening Gathering"
            groupPhotoCount >= 3 -> "Family & Friends Gathering"
            isWeekend && city != null -> "Weekend in $city"
            isWeekend -> "Weekend Memories"
            facePhotoCount >= cluster.size / 2 && hour >= 18 -> "Evening Memories"
            city != null -> "Day in $city"
            else -> "${formatDayMonth(startMs)} Highlights"
        }

        return if (city != null && !base.contains(city, ignoreCase = true) && base.length <= 20) {
            "$base · $city"
        } else {
            base
        }
    }

    private fun selectCoverUris(photos: List<AutoAlbumPhotoRow>): List<String> {
        if (photos.isEmpty()) return emptyList()
        val ranked = photos.sortedWith(
            compareByDescending<AutoAlbumPhotoRow> { it.isFavorite }
                .thenByDescending { it.faceCount in 1..4 }
                .thenByDescending { it.width * it.height }
        )
        val picks = mutableListOf<String>()
        val usedIds = HashSet<Long>()
        // Pick top-ranked cover first, then spread across the album timeline for visual diversity
        ranked.firstOrNull()?.let {
            picks.add(it.contentUri)
            usedIds.add(it.id)
        }
        val step = (photos.size / 4).coerceAtLeast(1)
        var idx = 0
        while (picks.size < 4 && idx < photos.size) {
            val candidate = photos[idx]
            if (candidate.id !in usedIds) {
                picks.add(candidate.contentUri)
                usedIds.add(candidate.id)
            }
            idx += step
        }
        for (p in ranked) {
            if (picks.size >= 4) break
            if (p.id !in usedIds) {
                picks.add(p.contentUri)
                usedIds.add(p.id)
            }
        }
        return picks
    }

    /**
     * Curates up to 24 evenly distributed best photos for instant slideshow creation
     * while preserving chronological story order.
     */
    private fun selectHighlightIds(photos: List<AutoAlbumPhotoRow>, maxSlides: Int = 20): List<Long> {
        if (photos.size <= maxSlides) return photos.map { it.id }
        val bucketSize = photos.size.toDouble() / maxSlides.toDouble()
        val selected = mutableListOf<Long>()
        for (b in 0 until maxSlides) {
            val start = (b * bucketSize).toInt().coerceIn(0, photos.lastIndex)
            val end = (((b + 1) * bucketSize).toInt()).coerceIn(start + 1, photos.size)
            val bestInBucket = photos.subList(start, end).maxWithOrNull(
                compareBy<AutoAlbumPhotoRow> { it.isFavorite }
                    .thenBy { it.faceCount in 1..5 }
                    .thenBy { it.width * it.height }
            )
            if (bestInBucket != null) selected.add(bestInBucket.id)
        }
        return selected.distinct()
    }

    private fun mostCommonCity(rows: List<AutoAlbumPhotoRow>): String? =
        rows.mapNotNull { it.city?.trim()?.takeIf(String::isNotEmpty) }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key

    private fun yearOf(millis: Long): Int =
        Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.YEAR)

    private fun dayBounds(year: Int, monthOneBased: Int, day: Int, padBeforeDays: Int = 0, padAfterDays: Int = 0): Pair<Long, Long> {
        val start = Calendar.getInstance().apply {
            set(year, monthOneBased - 1, day, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
            if (padBeforeDays != 0) add(Calendar.DAY_OF_YEAR, -padBeforeDays)
        }.timeInMillis
        val end = Calendar.getInstance().apply {
            set(year, monthOneBased - 1, day, 23, 59, 59)
            set(Calendar.MILLISECOND, 999)
            if (padAfterDays != 0) add(Calendar.DAY_OF_YEAR, padAfterDays)
        }.timeInMillis
        return start to end
    }

    private fun buildHolidayWindowsForYear(year: Int): List<HolidayWindow> {
        val list = mutableListOf<HolidayWindow>()
        fun addWindow(name: String, month: Int, day: Int, padBefore: Int = 0, padAfter: Int = 0) {
            val (s, e) = dayBounds(year, month, day, padBefore, padAfter)
            list.add(HolidayWindow(name, year, s, e))
        }

        // Fixed Global & Indian Holidays
        addWindow("New Year", 1, 1, padBefore = 1, padAfter = 0)
        addWindow("Makar Sankranti", 1, 14, padBefore = 0, padAfter = 1)
        addWindow("Republic Day", 1, 26)
        addWindow("Valentine's Day", 2, 14)
        addWindow("Independence Day", 8, 15)
        addWindow("Halloween", 10, 31)
        addWindow("Christmas", 12, 25, padBefore = 1, padAfter = 1)

        // Multi-Year Indian Festivals Calendar (2018–2028)
        HOLI_DATES[year]?.let { (m, d) -> addWindow("Holi", m, d, padBefore = 1, padAfter = 0) }
        EID_DATES[year]?.let { (m, d) -> addWindow("Eid Celebration", m, d, padBefore = 0, padAfter = 1) }
        RAKHI_DATES[year]?.let { (m, d) -> addWindow("Raksha Bandhan", m, d) }
        GANESH_DATES[year]?.let { (m, d) -> addWindow("Ganesh Chaturthi", m, d, padBefore = 0, padAfter = 1) }
        DUSSEHRA_DATES[year]?.let { (m, d) -> addWindow("Dussehra", m, d, padBefore = 1, padAfter = 0) }
        DIWALI_DATES[year]?.let { (m, d) -> addWindow("Diwali", m, d, padBefore = 2, padAfter = 2) }
        CHHATH_DATES[year]?.let { (m, d) -> addWindow("Chhath Puja", m, d, padBefore = 1, padAfter = 1) }

        return list
    }

    private val HOLI_DATES = mapOf(
        2018 to (3 to 2), 2019 to (3 to 21), 2020 to (3 to 10), 2021 to (3 to 29),
        2022 to (3 to 18), 2023 to (3 to 8), 2024 to (3 to 25), 2025 to (3 to 14),
        2026 to (3 to 4), 2027 to (3 to 22), 2028 to (3 to 11)
    )
    private val EID_DATES = mapOf(
        2018 to (6 to 16), 2019 to (6 to 5), 2020 to (5 to 25), 2021 to (5 to 14),
        2022 to (5 to 3), 2023 to (4 to 22), 2024 to (4 to 11), 2025 to (3 to 31),
        2026 to (3 to 20), 2027 to (3 to 10), 2028 to (2 to 27)
    )
    private val RAKHI_DATES = mapOf(
        2018 to (8 to 26), 2019 to (8 to 15), 2020 to (8 to 3), 2021 to (8 to 22),
        2022 to (8 to 11), 2023 to (8 to 30), 2024 to (8 to 19), 2025 to (8 to 9),
        2026 to (8 to 28), 2027 to (8 to 17), 2028 to (8 to 5)
    )
    private val GANESH_DATES = mapOf(
        2018 to (9 to 13), 2019 to (9 to 2), 2020 to (8 to 22), 2021 to (9 to 10),
        2022 to (8 to 31), 2023 to (9 to 19), 2024 to (9 to 7), 2025 to (8 to 27),
        2026 to (9 to 14), 2027 to (9 to 4), 2028 to (8 to 23)
    )
    private val DUSSEHRA_DATES = mapOf(
        2018 to (10 to 19), 2019 to (10 to 8), 2020 to (10 to 25), 2021 to (10 to 15),
        2022 to (10 to 5), 2023 to (10 to 24), 2024 to (10 to 12), 2025 to (10 to 2),
        2026 to (10 to 20), 2027 to (10 to 10), 2028 to (9 to 28)
    )
    private val DIWALI_DATES = mapOf(
        2018 to (11 to 7), 2019 to (10 to 27), 2020 to (11 to 14), 2021 to (11 to 4),
        2022 to (10 to 24), 2023 to (11 to 12), 2024 to (11 to 1), 2025 to (10 to 20),
        2026 to (11 to 8), 2027 to (10 to 29), 2028 to (10 to 17)
    )
    private val CHHATH_DATES = mapOf(
        2018 to (11 to 13), 2019 to (11 to 2), 2020 to (11 to 20), 2021 to (11 to 10),
        2022 to (10 to 30), 2023 to (11 to 19), 2024 to (11 to 7), 2025 to (10 to 27),
        2026 to (11 to 15), 2027 to (11 to 4), 2028 to (10 to 23)
    )

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    private fun formatMonthYear(ms: Long): String =
        SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(Date(ms))

    private fun formatDayMonth(ms: Long): String =
        SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(ms))

    private fun formatDateRange(startMs: Long, endMs: Long): String {
        val startCal = Calendar.getInstance().apply { timeInMillis = startMs }
        val endCal = Calendar.getInstance().apply { timeInMillis = endMs }
        val sameYear = startCal.get(Calendar.YEAR) == endCal.get(Calendar.YEAR)
        val sameMonth = sameYear && startCal.get(Calendar.MONTH) == endCal.get(Calendar.MONTH)
        val sameDay = sameMonth && startCal.get(Calendar.DAY_OF_MONTH) == endCal.get(Calendar.DAY_OF_MONTH)

        return when {
            sameDay -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(startMs))
            sameMonth -> {
                val d1 = startCal.get(Calendar.DAY_OF_MONTH)
                val endFmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(endMs))
                "$d1–$endFmt"
            }
            sameYear -> {
                val sFmt = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(startMs))
                val eFmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(endMs))
                "$sFmt – $eFmt"
            }
            else -> {
                val sFmt = SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(Date(startMs))
                val eFmt = SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(Date(endMs))
                "$sFmt – $eFmt"
            }
        }
    }
}
