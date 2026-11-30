/*
 * Copyright 2026 Proify, Tomakino
 * Modified in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.cloudlyric.provider.lrclib

import io.github.proify.cloudlyric.CloudLyricCandidate
import io.github.proify.cloudlyric.CloudTrack
import io.github.proify.cloudlyric.LyricsProvider
import io.github.proify.cloudlyric.LyricsResult
import io.github.proify.cloudlyric.toRichLines
import io.github.proify.lrckit.LrcParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds

/**
 * [LrcLibProvider] 是基于 LRCLIB API 实现的歌词提供者。
 */
class LrcLibProvider : LyricsProvider {
    companion object {
        const val ID = "LrcLib"

        private const val USER_AGENT =
            "LyricProvider/1.1.0 (https://github.com/chenyl0426/LyricProvider)"

        private const val BASE_URL = "https://lrclib.net/api"
        private const val TIMEOUT = 6000
        private const val MAX_SEARCH_RESULTS = 20
    }

    override val id: String = ID

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val requestMutex = Mutex()
    private var retryAfterNanos: Long? = null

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

        searchTracks(queryParams).orEmpty().sortedByDescending { calculateIntegrityScore(it) }
            .take(limit)
            .map { it.toLyricsResult() }
    }

    internal suspend fun searchCandidates(track: CloudTrack): List<CloudLyricCandidate> =
        withContext(Dispatchers.IO) {
            if (track.searchTitle.isBlank()) return@withContext emptyList()

            val titleParams = mapOf("track_name" to track.searchTitle)
            val artist = track.artist?.trim()?.takeIf { it.isNotEmpty() }
            val album = track.album?.trim()?.takeIf { it.isNotEmpty() }
            val params = artist?.let { titleParams + ("artist_name" to it) } ?: titleParams
            val initial = searchTracks(params) ?: return@withContext emptyList()
            val hasExactMatch = initial.any {
                it.hasSyncedLyrics() && !it.instrumental &&
                    track.matchScore(it.trackName, it.artistName, it.albumName, it.durationMs) != null
            }

            val extra = when {
                hasExactMatch -> emptyList()
                // Popular tracks can fill the result window before the requested release appears.
                album != null && (initial.size >= MAX_SEARCH_RESULTS || artist == null) ->
                    searchTracks(params + ("album_name" to album)).orEmpty()
                // Relax the artist filter to find releases with different collaborator credits.
                artist != null -> searchTracks(titleParams).orEmpty()
                else -> emptyList()
            }

            (initial + extra).asSequence()
                .filter { it.hasSyncedLyrics() && !it.instrumental }
                .distinctBy { it.id }
                .map { record ->
                    val metadata = record.toMetadata()
                    CloudLyricCandidate(metadata) {
                        val duration = track.durationMs.takeIf { it > 0 } ?: metadata.durationMs ?: 0L
                        val lines = LrcParser.parse(record.syncedLyrics, duration).lines
                        metadata.copy(rich = lines.toRichLines())
                    }
                }
                .toList()
        }

    private suspend fun searchTracks(params: Map<String, String>): List<LrcLibResponse>? {
        val fullUrl = "$BASE_URL/search?${encodeParams(params)}"
        val responseBody = sendRawRequest(fullUrl) ?: return null
        return try {
            json.decodeFromString<List<LrcLibResponse>>(responseBody)
        } catch (_: SerializationException) {
            null
        }
    }

    private fun LrcLibResponse.toLyricsResult() = toMetadata().copy(
        rich = LrcParser.parse(syncedLyrics).lines.toRichLines()
    )

    private fun LrcLibResponse.toMetadata() = LyricsResult(
        trackName = trackName,
        artistName = artistName,
        albumName = albumName,
        instrumental = instrumental,
        durationMs = durationMs,
    )

    private val LrcLibResponse.durationMs: Long?
        get() = duration?.takeIf { it.isFinite() && it > 0 }?.let { (it * 1000).roundToLong() }

    private suspend fun sendRawRequest(urlString: String): String? = requestMutex.withLock {
        if (retryAfterNanos?.let { it - System.nanoTime() > 0 } == true) return@withLock null

        var connection: HttpURLConnection? = null
        try {
            @Suppress("DEPRECATION") val url = URL(urlString)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT
                readTimeout = TIMEOUT
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
                doInput = true
            }

            when (val status = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> connection.inputStream.bufferedReader().use { it.readText() }
                429, HttpURLConnection.HTTP_UNAVAILABLE -> {
                    val seconds = connection.getHeaderField("Retry-After")?.toLongOrNull()
                        ?.takeIf { it >= 0 } ?: if (status == 429) 60L else 1L
                    val delay = seconds.seconds * (1.0 + Random.nextDouble(0.30))
                    retryAfterNanos = System.nanoTime() + delay.inWholeNanoseconds
                    null
                }
                else -> null
            }
        } catch (_: IOException) {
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
