/*
 * Copyright 2026 Proify, Tomakino
 * Modified in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.cloudlyric.provider.qq

import io.github.proify.cloudlyric.LyricsProvider
import io.github.proify.cloudlyric.LyricsResult
import io.github.proify.cloudlyric.YouTubeMusicTrack
import io.github.proify.cloudlyric.hasChineseTranslation
import io.github.proify.qrckit.parser.QrcDownloader
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement

class QQMusicProvider : LyricsProvider {
    companion object {
        const val ID = "QQMusicProvider"
    }

    override val id: String = ID

    override suspend fun search(
        query: String?,
        trackName: String?,
        artistName: String?,
        albumName: String?,
        limit: Int
    ): List<LyricsResult> {
        val key = listOfNotNull(query, trackName, artistName, albumName)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (key.isBlank()) return emptyList()

        return searchSongs(key, limit).take(limit).mapNotNull(::downloadLyrics)
    }

    internal suspend fun searchForYouTubeMusic(track: YouTubeMusicTrack): List<LyricsResult> {
        val candidates = searchSongs(track.searchQuery, 10).mapNotNull { song ->
            track.matchScore(song.name, song.artists, song.album?.name, song.durationMs)?.let { song to it }
        }.sortedByDescending { it.second }.take(2)
        val results = mutableListOf<LyricsResult>()
        for ((song, _) in candidates) {
            currentCoroutineContext().ensureActive()
            val result = downloadLyrics(song) ?: continue
            results.add(result)
            if (result.hasChineseTranslation()) break
        }
        return results
    }

    private fun searchSongs(query: String, limit: Int): List<QQSongItem> {
        val element = MusicApiService.searchWithKeyword(query, resultNum = limit) ?: return emptyList()
        return try {
            jsonParser.decodeFromJsonElement<QQSearchResponse>(element).list
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    private fun downloadLyrics(song: QQSongItem): LyricsResult? = try {
        val response = QrcDownloader.download(song.id.toString())
        LyricsResult(
            trackName = song.name,
            albumName = song.album?.name.orEmpty(),
            artistName = song.artists,
            rich = response.parsedLyric.richLyricLines,
            durationMs = song.durationMs,
        )
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    @Serializable
    private data class QQSearchResponse(
        val list: List<QQSongItem> = emptyList()
    )

    @Serializable
    private data class QQSongItem(
        val id: Long,
        val name: String,
        val album: QQAlbum? = null,
        val singer: List<QQSinger> = emptyList(),
        val interval: Long? = null,
    ) {
        val artists: String get() = singer.joinToString(", ") { it.name }
        val durationMs: Long? get() = interval?.takeIf { it > 0 }?.times(1000)
    }

    @Serializable
    private data class QQAlbum(val name: String)

    @Serializable
    private data class QQSinger(val name: String)
}
