/*
 * Added in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.cloudlyric.provider.netease

import io.github.proify.cloudlyric.LyricsResult
import io.github.proify.cloudlyric.YouTubeMusicTrack
import io.github.proify.cloudlyric.hasChineseTranslation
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

    suspend fun search(track: YouTubeMusicTrack): List<LyricsResult> {
        val hits = requestJson<CatalogSearch>(
            "/api/search/get/web",
            mapOf("s" to track.searchQuery, "type" to "1", "limit" to "15"),
        )?.result?.songs.orEmpty()
        val candidates = candidates(track, hits).sortedByDescending { it.score }.take(2)
        val results = mutableListOf<LyricsResult>()
        for ((song, artist) in candidates) {
            currentCoroutineContext().ensureActive()
            val lyric = requestJson<CatalogLyric>(
                "/api/song/lyric",
                mapOf("id" to song.id.toString(), "lv" to "-1", "tv" to "-1"),
            ) ?: continue
            if (lyric.code != 200 || lyric.nolyric || lyric.pureMusic) continue

            val original = LrcParser.parse(lyric.lrc?.lyric, track.durationMs)
            if (original.lines.isEmpty()) continue
            val result = LyricsResult(
                trackName = song.name,
                artistName = artist,
                albumName = song.album?.name,
                rich = original.lines.toRichLines(transLrc = lyric.tlyric?.lyric, threshold = 120),
                durationMs = song.duration,
            )
            results.add(result)
            if (result.hasChineseTranslation()) break
        }
        return results
    }

    private suspend fun candidates(track: YouTubeMusicTrack, hits: List<CatalogSong>): List<Candidate> {
        val matching = hits.mapNotNull { it.match(track, it.artistNames) }
        if (matching.isNotEmpty()) return matching

        val localizedName = track.artist?.takeIf { it.isNotBlank() } ?: return emptyList()
        val matchingTracks = hits.filter { it.match(track, localizedName) != null }
        if (matchingTracks.isEmpty()) return emptyList()

        // Song results can omit translated artist names. Resolve those names to catalog artist IDs.
        currentCoroutineContext().ensureActive()
        val artistIds = requestJson<CatalogSearch>(
            "/api/search/get/web",
            mapOf("s" to localizedName, "type" to "100", "limit" to "5"),
        )?.result?.artists.orEmpty()
            .filter { artist -> artist.id > 0 && artist.names.any(track::matchesArtist) }
            .map { it.id }
            .toSet()
        return matchingTracks.filter { song -> song.artists.any { it.id in artistIds } }
            .mapNotNull { it.match(track, localizedName) }
    }

    private fun CatalogSong.match(track: YouTubeMusicTrack, artist: String): Candidate? =
        track.matchScore(name, artist, album?.name, duration)?.let { Candidate(this, artist, it) }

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

private data class Candidate(val song: CatalogSong, val artist: String, val score: Int)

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
