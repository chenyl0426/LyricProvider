/*
 * Copyright 2026 Proify, Tomakino
 * Modified in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.cloudlyric.provider.qq

import io.github.proify.cloudlyric.CloudLyricCandidate
import io.github.proify.cloudlyric.CloudTrack
import io.github.proify.cloudlyric.LyricsProvider
import io.github.proify.cloudlyric.LyricsResult
import io.github.proify.qrckit.parser.QrcDownloader
import io.github.proify.qrckit.parser.model.ParsedLyric
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import java.util.Base64

class QQMusicProvider : LyricsProvider {
    companion object {
        const val ID = "QQMusicProvider"
        private const val CANDIDATE_LIMIT = 10
    }

    override val id: String = ID

    override suspend fun search(
        query: String?,
        trackName: String?,
        artistName: String?,
        albumName: String?,
        limit: Int
    ): List<LyricsResult> = withContext(Dispatchers.IO) {
        val key = listOfNotNull(query, trackName, artistName, albumName)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (key.isBlank() || limit <= 0) return@withContext emptyList()

        searchSongs(key, limit).orEmpty().take(limit).mapNotNull { downloadLyrics(it) }
    }

    internal suspend fun searchCandidates(track: CloudTrack): List<CloudLyricCandidate> {
        val primary = searchSongs(track.searchQuery, CANDIDATE_LIMIT) ?: return emptyList()
        val needsBroaderSearch = track.searchTitle != track.searchQuery && primary.none { song ->
            track.matchScore(song.trackName, song.artists, song.album?.name, song.durationMs) != null
        }
        val songs = if (needsBroaderSearch) {
            primary + searchSongs(track.searchTitle, CANDIDATE_LIMIT).orEmpty()
        } else {
            primary
        }
        return songs.distinctBy { it.id }.map { song ->
            CloudLyricCandidate(song.metadata()) { downloadLyrics(song) }
        }
    }

    private suspend fun searchSongs(query: String, limit: Int): List<QQSongItem>? {
        currentCoroutineContext().ensureActive()
        val songs = MusicApiService.searchSongs(query, limit)
        currentCoroutineContext().ensureActive()
        return songs?.mapNotNull { item ->
            try {
                jsonParser.decodeFromJsonElement<QQSongItem>(item)
                    .takeIf { it.id > 0 && it.trackName.isNotBlank() }
            } catch (_: SerializationException) {
                null
            }
        }
    }

    private suspend fun downloadLyrics(song: QQSongItem): LyricsResult? {
        currentCoroutineContext().ensureActive()
        val qrc = try {
            QrcDownloader.download(song.id.toString()).parsedLyric.richLyricLines
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        currentCoroutineContext().ensureActive()
        if (qrc.any { !it.text.isNullOrBlank() }) return song.metadata().copy(rich = qrc)

        val mid = song.mid?.takeIf { it.isNotBlank() } ?: return null
        val response = MusicApiService.downloadLrc(mid) ?: return null
        currentCoroutineContext().ensureActive()
        val lrc = ParsedLyric(
            lyricsRaw = (response["lyric"] as? JsonPrimitive)?.contentOrNull.decodeLrc(),
            translationRaw = (response["trans"] as? JsonPrimitive)?.contentOrNull.decodeLrc(),
            romaRaw = (response["roma"] as? JsonPrimitive)?.contentOrNull.decodeLrc(),
        ).richLyricLines
        return lrc.takeIf { lines -> lines.any { !it.text.isNullOrBlank() } }
            ?.let { song.metadata().copy(rich = it) }
    }

    private fun String?.decodeLrc(): String? {
        if (isNullOrBlank()) return null
        if ('[' in this) return this
        return try {
            String(Base64.getMimeDecoder().decode(this), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    @Serializable
    private data class QQSongItem(
        val id: Long,
        val mid: String? = null,
        val name: String = "",
        val title: String = "",
        val album: QQAlbum? = null,
        val singer: List<QQSinger> = emptyList(),
        val interval: Long? = null,
    ) {
        val trackName: String get() = name.ifBlank { title }
        val artists: String get() = singer.map { it.name }.filter { it.isNotBlank() }.joinToString(", ")
        val durationMs: Long? get() = interval?.takeIf { it > 0 }?.times(1000)

        fun metadata() = LyricsResult(
            trackName = trackName,
            albumName = album?.name.orEmpty(),
            artistName = artists,
            durationMs = durationMs,
        )
    }

    @Serializable
    private data class QQAlbum(val name: String = "")

    @Serializable
    private data class QQSinger(val name: String = "")
}
