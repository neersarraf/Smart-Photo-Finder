package com.example.data.export

import android.content.Context
import android.net.Uri
import com.example.domain.model.OnlineAudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Searches real online music & instrumental tracks via Apple's public keyless iTunes Search API
 * (returning crisp 30-second AAC .m4a previews ideal for live playback & lossless MP4 muxing)
 * and caches selected audio files locally for slideshow video export.
 */
object OnlineAudioSearchService {

    val QuickMoodQueries: List<Pair<String, String>> = listOf(
        "Travel" to "travel acoustic instrumental",
        "Bollywood" to "bollywood romantic soft",
        "Lo-Fi Chill" to "lofi chill beats instrumental",
        "Celebration" to "happy celebration upbeat",
        "Road Trip" to "road trip indie acoustic",
        "Piano" to "cinematic piano emotional",
        "Wedding" to "indian wedding instrumental",
        "Festival" to "diwali festive music"
    )

    suspend fun searchAudioTracks(
        query: String,
        limit: Int = 24
    ): Result<List<OnlineAudioTrack>> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext Result.success(emptyList())

        runCatching {
            val indiaTracks = fetchItunesTracks(clean, country = "IN", limit = limit)
            if (indiaTracks.size >= 6) {
                indiaTracks
            } else {
                val globalTracks = fetchItunesTracks(clean, country = "US", limit = limit)
                (indiaTracks + globalTracks).distinctBy { it.id }.take(limit)
            }
        }
    }

    private fun fetchItunesTracks(
        query: String,
        country: String,
        limit: Int
    ): List<OnlineAudioTrack> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val endpoint =
            "https://itunes.apple.com/search?term=$encoded&media=music&entity=song&country=$country&limit=$limit"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 9_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "SmartPhotoFinder/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Audio search failed (HTTP $code)")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            val results = root.optJSONArray("results") ?: return emptyList()
            val list = ArrayList<OnlineAudioTrack>(results.length())
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val previewUrl = obj.optString("previewUrl", "").trim()
                if (previewUrl.isEmpty() || !previewUrl.startsWith("http")) continue
                val trackId = obj.optLong("trackId", i.toLong()).toString()
                val title = obj.optString("trackName", "").trim().ifEmpty { "Untitled Track" }
                val artist = obj.optString("artistName", "").trim().ifEmpty { "Unknown Artist" }
                val album = obj.optString("collectionName", "").trim()
                val genre = obj.optString("primaryGenreName", "").trim()
                val rawArt = obj.optString("artworkUrl100", "").trim()
                val artUrl = rawArt.takeIf { it.isNotEmpty() }?.replace("100x100bb", "300x300bb")
                val duration = obj.optLong("trackTimeMillis", 30_000L).coerceAtMost(30_000L).coerceAtLeast(10_000L)
                list.add(
                    OnlineAudioTrack(
                        id = trackId,
                        title = title,
                        artist = artist,
                        albumName = album,
                        genre = genre,
                        previewUrl = previewUrl,
                        artworkUrl = artUrl,
                        durationMillis = duration,
                        isLocalFile = false
                    )
                )
            }
            return list
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Downloads an online track preview (.m4a) or copies a local content:// audio URI
     * to a cached file ready for MediaExtractor muxing.
     */
    suspend fun resolveAudioFile(
        context: Context,
        track: OnlineAudioTrack
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "slideshow_audio").apply { mkdirs() }
        // Keep cache compact (prune old files > 12)
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(12)?.forEach { runCatching { it.delete() } }

        val safeId = track.id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
        if (track.isLocalFile) {
            val outFile = File(dir, "local_$safeId.m4a")
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(track.previewUrl))?.use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                }
                outFile.takeIf { it.exists() && it.length() > 1024L }
            }.getOrNull()
        } else {
            val cached = File(dir, "online_$safeId.m4a")
            if (cached.exists() && cached.length() > 4096L) {
                return@withContext cached
            }
            runCatching {
                val conn = (URL(track.previewUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    instanceFollowRedirects = true
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val tmp = File(dir, "online_${safeId}.tmp")
                    BufferedInputStream(conn.inputStream).use { input ->
                        FileOutputStream(tmp).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                            }
                        }
                    }
                    if (tmp.exists() && tmp.length() > 4096L) {
                        if (cached.exists()) cached.delete()
                        tmp.renameTo(cached)
                        cached
                    } else {
                        tmp.delete()
                        null
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }
    }
}
