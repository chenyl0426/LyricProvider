/*
 * Copyright 2026 Proify, Tomakino
 * Modified in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.cloudlyric.provider.lrclib

import io.github.proify.cloudlyric.LyricsProvider
import io.github.proify.cloudlyric.LyricsResult
import io.github.proify.cloudlyric.YouTubeMusicTrack
import io.github.proify.cloudlyric.toRichLines
import io.github.proify.lrckit.LrcParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.math.roundToLong

/**
 * [LrcLibProvider] 是基于 LRCLIB API 实现的歌词提供者。
 */
class LrcLibProvider : LyricsProvider {
    companion object {
        const val ID = "LrcLib"

        private const val USER_AGENT: String =
            "CloudLyric (https://github.com/proify/LyricProvider)"

        private const val BASE_URL = "https://lrclib.net/api"

        private const val TIMEOUT = 6000
    }

    override val id: String = ID

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    override suspend fun search(
        query: String?,
        trackName: String?,
        artistName: String?,
        albumName: String?,
        limit: Int
    ): List<LyricsResult> = withContext(Dispatchers.IO) {
        val queryParams = mutableMapOf<String, String>()
        query?.let { queryParams["q"] = it }
        trackName?.let { queryParams["track_name"] = it }
        artistName?.let { queryParams["artist_name"] = it }
        albumName?.let { queryParams["album_name"] = it }

        if (queryParams["q"] == null && queryParams["track_name"] == null) return@withContext emptyList()

        searchTracks(queryParams).sortedByDescending { calculateIntegrityScore(it) }
            .take(limit)
            .map { it.toLyricsResult() }
    }

    internal suspend fun searchForYouTubeMusic(track: YouTubeMusicTrack): List<LyricsResult> {
        val params = buildMap {
            put("track_name", track.searchTitle)
            track.artist?.takeIf { it.isNotBlank() }?.let { put("artist_name", it) }
        }
        fun matches(searchParams: Map<String, String>) = searchTracks(searchParams).filter {
            it.hasSyncedLyrics() && !it.instrumental &&
                track.matchScore(it.trackName, it.artistName, it.albumName, it.durationMs) != null
        }
        val broad = matches(params)
        if (broad.isNotEmpty()) return broad.map { it.toLyricsResult(track.durationMs) }

        // A broad search can fill the result limit with other releases of popular songs.
        val album = track.album?.takeIf { it.isNotBlank() } ?: return emptyList()
        currentCoroutineContext().ensureActive()
        return matches(params + ("album_name" to album)).map { it.toLyricsResult(track.durationMs) }
    }

    private fun searchTracks(params: Map<String, String>): List<LrcLibResponse> {
        val fullUrl = "$BASE_URL/search?${encodeParams(params)}"
        val responseBody = sendRawRequest(fullUrl) ?: return emptyList()
        return try {
            json.decodeFromString<List<LrcLibResponse>>(responseBody)
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    private fun LrcLibResponse.toLyricsResult(playbackDurationMs: Long = 0) = LyricsResult(
        trackName = trackName,
        artistName = artistName,
        albumName = albumName,
        rich = LrcParser.parse(syncedLyrics, playbackDurationMs).lines.toRichLines(),
        instrumental = instrumental,
        durationMs = durationMs,
    )

    private val LrcLibResponse.durationMs: Long?
        get() = duration?.takeIf { it.isFinite() && it > 0 }?.let { (it * 1000).roundToLong() }

    private fun sendRawRequest(urlString: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            @Suppress("DEPRECATION") val url = URL(urlString)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT
                readTimeout = TIMEOUT
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
                doInput = true
            }

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun encodeParams(params: Map<String, String>): String {
        return params.map { (key, value) ->
            val encodedKey = URLEncoder.encode(key, StandardCharsets.UTF_8.name())
            val encodedValue = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
            "$encodedKey=$encodedValue"
        }.joinToString("&")
    }

    private fun calculateIntegrityScore(response: LrcLibResponse): Int {
        var score = 0
        if (!response.trackName.isNullOrBlank()) score += 20
        if (!response.artistName.isNullOrBlank()) score += 20
        if (!response.albumName.isNullOrBlank()) score += 10
        if (!response.syncedLyrics.isNullOrBlank()) score += 50
        return score
    }
}
