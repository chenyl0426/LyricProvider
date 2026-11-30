/*
 * Added in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.cloudlyric.provider.netease

import io.github.proify.cloudlyric.CloudLyricCandidate
import io.github.proify.cloudlyric.CloudTrack
import io.github.proify.cloudlyric.LyricsResult
import io.github.proify.cloudlyric.toRichLines
import io.github.proify.lrckit.LrcParser
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

internal class NetEaseBilingualCatalog(
    private val request: (String, Map<String, String>) -> String? = ::requestCatalog,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun searchCandidates(track: CloudTrack): List<CloudLyricCandidate> {
        val hits = searchSongs(track.searchQuery)
        val resolvedArtists = resolveArtists(track, hits)
        val candidates = hits.map { it.toCandidate(track, resolvedArtists) }
        if (candidates.any { track.matchScore(it.metadata) != null } || track.searchTitle == track.searchQuery) {
            return candidates
        }

        currentCoroutineContext().ensureActive()
        val seen = hits.mapTo(mutableSetOf()) { it.id }
        return candidates + searchSongs(track.searchTitle)
            .filter { seen.add(it.id) }
            .map { it.toCandidate(track, resolvedArtists) }
    }

    private fun searchSongs(query: String): List<CatalogSong> = requestJson<CatalogSearch>(
        "/api/search/get/web",
        mapOf("s" to query, "type" to "1", "limit" to "15"),
    )?.result?.songs.orEmpty().filter { it.id > 0 }.distinctBy { it.id }

    private fun CatalogSong.toCandidate(track: CloudTrack, resolvedArtists: Set<Long>): CloudLyricCandidate {
        val metadata = LyricsResult(
            trackName = name,
            artistName = track.artist?.takeIf { artists.any { it.id in resolvedArtists } } ?: artistNames,
            albumName = album?.name,
            durationMs = duration,
        )
        return CloudLyricCandidate(metadata) {
            downloadLyrics(id, track.durationMs.takeIf { it > 0 } ?: duration ?: 0, metadata)
        }
    }

    private fun downloadLyrics(id: Long, playbackDuration: Long, metadata: LyricsResult): LyricsResult? {
        val lyric = requestJson<CatalogLyric>(
            "/api/song/lyric",
            mapOf("id" to id.toString(), "lv" to "-1", "tv" to "-1"),
        ) ?: return null
        if (lyric.code != 200 || lyric.nolyric || lyric.pureMusic) return null
        val original = LrcParser.parse(lyric.lrc?.lyric, playbackDuration)
        if (original.lines.isEmpty()) return null
        return metadata.copy(rich = original.lines.toRichLines(transLrc = lyric.tlyric?.lyric, threshold = 120))
    }

    private suspend fun resolveArtists(track: CloudTrack, hits: List<CatalogSong>): Set<Long> {
        val localizedName = track.artist?.takeIf { it.isNotBlank() } ?: return emptySet()
        if (hits.any { track.matchScore(it.name, it.artistNames, it.album?.name, it.duration) != null } ||
            hits.none { track.matchScore(it.name, localizedName, it.album?.name, it.duration) != null }) {
            return emptySet()
        }

        // Song results can omit translated artist names. Resolve those names to catalog artist IDs.
        currentCoroutineContext().ensureActive()
        return requestJson<CatalogSearch>(
            "/api/search/get/web",
            mapOf("s" to localizedName, "type" to "100", "limit" to "5"),
        )?.result?.artists.orEmpty()
            .filter { artist -> artist.id > 0 && artist.names.any(track::matchesArtist) }
            .map { it.id }
            .toSet()
    }

    private inline fun <reified T> requestJson(path: String, query: Map<String, String>): T? = try {
        request(path, query)?.let { json.decodeFromString<T>(it) }
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    }
}

private fun requestCatalog(path: String, query: Map<String, String>): String? {
    val queryString = query.entries.joinToString("&") { (key, value) ->
        key + "=" + URLEncoder.encode(value, "UTF-8")
    }
    val url = URI.create("https://music.163.com$path?$queryString").toURL()
    val connection = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 5_000
        readTimeout = 5_000
        setRequestProperty("Accept", "application/json")
        setRequestProperty("Referer", "https://music.163.com/")
        setRequestProperty("User-Agent", "Mozilla/5.0")
    }
    return try {
        if (connection.responseCode == HttpURLConnection.HTTP_OK) {
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } else null
    } finally {
        connection.disconnect()
    }
}

@Serializable
private data class CatalogSearch(val result: CatalogSongs? = null)

@Serializable
private data class CatalogSongs(
    val songs: List<CatalogSong> = emptyList(),
    val artists: List<CatalogArtist> = emptyList(),
)

@Serializable
private data class CatalogSong(
    val id: Long,
    val name: String,
    val artists: List<CatalogArtist> = emptyList(),
    val album: CatalogAlbum? = null,
    val duration: Long? = null,
) {
    val artistNames: String get() = artists.joinToString(", ") { it.name }
}

@Serializable
private data class CatalogArtist(
    val name: String,
    val id: Long = 0,
    val alias: List<String>? = null,
    val transNames: List<String>? = null,
    val trans: String? = null,
) {
    val names: List<String> get() = listOfNotNull(name, trans) + alias.orEmpty() + transNames.orEmpty()
}

@Serializable
private data class CatalogAlbum(val name: String)

@Serializable
private data class CatalogLyric(
    val code: Int = 0,
    val nolyric: Boolean = false,
    val pureMusic: Boolean = false,
    val lrc: LyricText? = null,
    val tlyric: LyricText? = null,
)

@Serializable
private data class LyricText(val lyric: String? = null)
