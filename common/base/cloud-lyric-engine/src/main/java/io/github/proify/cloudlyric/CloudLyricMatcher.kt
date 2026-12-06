/*
 * Added in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.cloudlyric

import io.github.proify.cloudlyric.provider.lrclib.LrcLibProvider
import io.github.proify.cloudlyric.provider.netease.NetEaseBilingualCatalog
import io.github.proify.cloudlyric.provider.qq.QQMusicProvider
import io.github.proify.lyricon.lyric.model.RichLyricLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.text.Normalizer
import kotlin.math.abs

/** Declaration order is the search priority and also breaks ties between equally close matches. */
enum class CloudLyricSource { NETEASE, QQ_MUSIC, LRCLIB }

internal data class CloudLyricCandidate(val metadata: LyricsResult, val load: suspend () -> LyricsResult?)

/** Finds synchronized lyrics for the currently playing recording. */
class CloudLyricMatcher internal constructor(
    private val catalogs: Map<CloudLyricSource, suspend (CloudTrack) -> List<CloudLyricCandidate>>,
) {
    constructor() : this(mapOf(
        CloudLyricSource.NETEASE to NetEaseBilingualCatalog()::searchCandidates,
        CloudLyricSource.QQ_MUSIC to QQMusicProvider()::searchCandidates,
        CloudLyricSource.LRCLIB to LrcLibProvider()::searchCandidates,
    ))

    suspend fun search(
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long,
        enabledSources: Set<CloudLyricSource>,
        preferChineseTranslation: Boolean,
    ): LyricsResult? = withContext(Dispatchers.IO) {
        val track = CloudTrack(title.trim(), artist, album, durationMs)
        if (track.searchTitle.isBlank()) return@withContext null

        val approximate = mutableListOf<CloudLyricCandidate>()
        for (source in CloudLyricSource.entries) {
            val catalog = catalogs[source] ?: continue
            if (source !in enabledSources) continue
            val candidates = catalogCall { catalog(track) }.orEmpty()
            val exact = mutableListOf<Pair<Int, CloudLyricCandidate>>()
            for (candidate in candidates) {
                val score = track.matchScore(candidate.metadata)
                if (score == null) approximate += candidate else exact += score to candidate
            }
            var best: LyricsResult? = null
            for ((_, candidate) in exact.sortedByDescending { it.first }) {
                val lyrics = candidate.usableLyrics(preferChineseTranslation) ?: continue
                if (!preferChineseTranslation || lyrics.hasChineseTranslation()) return@withContext lyrics
                // Give a second usable recording from the same source a chance to supply translation.
                if (best != null) break
                best = lyrics
            }
            if (best != null) return@withContext best
        }

        val closest = approximate.map { track.similarity(it.metadata) to it }.sortedByDescending { it.first }
        for ((_, candidate) in closest) {
            val lyrics = candidate.usableLyrics(preferChineseTranslation)
            if (lyrics != null) return@withContext lyrics
        }
        null
    }

    private suspend fun CloudLyricCandidate.usableLyrics(chineseOnly: Boolean): LyricsResult? {
        val lyrics = catalogCall(load) ?: return null
        if (lyrics.instrumental || lyrics.rich.none { it.text.isLyricText() }) return null
        if (!chineseOnly) return lyrics
        return lyrics.copy(rich = lyrics.rich.map { line ->
            val chinese = line.chineseTranslation()
            if (line.translation == chinese) line else line.copy(translation = chinese)
        })
    }

    private suspend fun <T> catalogCall(block: suspend () -> T): T? {
        currentCoroutineContext().ensureActive()
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}

internal data class CloudTrack(
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
) {
    private val titleKey = title.titleKey()
    private val artistKeys = artist.artistKeys()
    private val albumKey = album?.catalogKey().orEmpty()

    val searchTitle: String = title.withoutVideoDecoration()
    val searchQuery: String = listOfNotNull(searchTitle, artist?.takeIf { it.isNotBlank() }).joinToString(" ")

    fun matchesArtist(name: String): Boolean = name.artistKeys().any { it in artistKeys }

    fun matchScore(result: LyricsResult): Int? =
        matchScore(result.trackName, result.artistName, result.albumName, result.durationMs)

    fun matchScore(name: String?, artist: String?, album: String?, durationMs: Long?): Int? {
        if (titleKey.isEmpty() || name?.titleKey() != titleKey) return null

        val candidateArtists = artist.artistKeys()
        val matchedArtist = artistKeys.any { it in candidateArtists }
        if (artistKeys.isNotEmpty() && !matchedArtist) return null

        val albumMatches = albumKey.isNotEmpty() && album?.catalogKey() == albumKey
        val durationDifference = durationDifference(durationMs)
        if (durationDifference != null && durationDifference > 5_000) return null
        if (!matchedArtist && !albumMatches && durationDifference == null) return null

        val artistScore = if (artistKeys == candidateArtists && matchedArtist) 30 else 0
        val albumScore = if (albumMatches) 15 else 0
        val durationScore = durationDifference?.let { 30 - (it / 200).toInt() } ?: 0
        return artistScore + albumScore + durationScore
    }

    fun similarity(result: LyricsResult): Double {
        val candidateArtist = result.artistName.artistKeys()
        val artistSimilarity = artistKeys.maxOfOrNull { name ->
            candidateArtist.maxOfOrNull { name.similarityTo(it) } ?: 0.0
        } ?: 0.0
        val durationSimilarity = durationDifference(result.durationMs)?.let { difference ->
            (1.0 - difference / maxOf(30_000.0, durationMs * 0.2)).coerceAtLeast(0.0)
        } ?: 0.0
        return 60 * titleKey.similarityTo(result.trackName?.titleKey().orEmpty()) +
            25 * artistSimilarity + 10 * durationSimilarity +
            5 * albumKey.similarityTo(result.albumName?.catalogKey().orEmpty())
    }

    private fun durationDifference(candidateDurationMs: Long?): Long? =
        candidateDurationMs?.takeIf { it > 0 && durationMs > 0 }?.let { abs(durationMs - it) }
}

private fun String.similarityTo(other: String): Double {
    if (isEmpty() || other.isEmpty()) return 0.0
    if (this == other) return 1.0

    // Each row is the edit distance from the current prefix to every prefix of the candidate.
    var previous = IntArray(other.length + 1) { it }
    var current = IntArray(other.length + 1)
    for ((index, character) in withIndex()) {
        current[0] = index + 1
        for ((candidateIndex, candidateCharacter) in other.withIndex()) {
            val replacement = previous[candidateIndex] + if (character == candidateCharacter) 0 else 1
            current[candidateIndex + 1] = minOf(
                previous[candidateIndex + 1] + 1,
                current[candidateIndex] + 1,
                replacement,
            )
        }
        val next = previous
        previous = current
        current = next
    }
    return 1.0 - previous[other.length].toDouble() / maxOf(length, other.length)
}

private fun LyricsResult.hasChineseTranslation(): Boolean {
    if (instrumental) return false
    val contentLines = rich.count { it.text.isLyricText() }
    if (contentLines == 0) return false
    val minimumTranslated = if (contentLines == 1) 1 else maxOf(2, (contentLines + 2) / 3)
    return rich.count { it.chineseTranslation() != null } >= minimumTranslated
}

internal fun RichLyricLine.chineseTranslation(): String? = translation
    ?.trim()
    ?.takeIf { translated ->
        text.isLyricText() && translated.isLyricText() && translated != text?.trim() &&
            translated.any { it in '\u3400'..'\u4dbf' || it in '\u4e00'..'\u9fff' } &&
            translated.none { it in '\u3041'..'\u30fa' || it in '\uac00'..'\ud7a3' }
    }

private fun String?.isLyricText(): Boolean = this != null && any { it.isLetterOrDigit() } &&
    !lyricCredit.containsMatchIn(trimStart()) && !instrumentalText.matches(trim())

private val lyricCredit = Regex(
    """^(?:作词|作曲|编曲|制作人|监制|录音|混音|母带|词|曲|翻译|译者|歌词贡献者|Lyric(?:s|ist)?|Composer|Produced\s+by|Written\s+by|Arranged\s+by|Translated\s+by)\s*[:：]""",
    RegexOption.IGNORE_CASE,
)
private val instrumentalText = Regex("""(?:instrumental|纯音乐(?:[，,、\s]*请欣赏)?)[。.!！]?""", RegexOption.IGNORE_CASE)

private val titleDecoration = Regex(
    """\s*(?:\((?:official\s+)?(?:music\s+video|audio|lyric(?:s)?\s+video)\)|\[(?:official\s+)?(?:music\s+video|audio|lyric(?:s)?\s+video)]|[-–—]\s*(?:official\s+)?(?:music\s+video|audio|lyric(?:s)?\s+video))\s*$""",
    RegexOption.IGNORE_CASE,
)
private val artistSeparator = Regex("""\s*(?:[,、/;，]+|\s+(?:&|and|feat\.?|ft\.?)\s+)\s*""", RegexOption.IGNORE_CASE)
private val artistAlias = Regex("""\s*[(（]([^()（）]+)[)）]\s*$""")
private val latinMarks = Regex("""([a-z])\p{M}+""")

private fun String.withoutVideoDecoration(): String = trim().replace(titleDecoration, "")

private fun String.titleKey(): String = withoutVideoDecoration().catalogKey()

private fun String?.artistKeys(): Set<String> = this?.takeIf { it.isNotBlank() }?.let { credit ->
    credit.split(artistSeparator).flatMap { name ->
        val alias = artistAlias.find(name)
        if (alias == null) listOf(name.catalogKey())
        else listOf(name.substring(0, alias.range.first).catalogKey(), alias.groupValues[1].catalogKey())
    }.filter { it.isNotEmpty() }.toSet()
}.orEmpty()

private fun String.catalogKey(): String {
    val decomposed = Normalizer.normalize(lowercase(), Normalizer.Form.NFKD)
    val normalized = Normalizer.normalize(decomposed.replace(latinMarks, "$1"), Normalizer.Form.NFC)
    return normalized.filter { it.isLetterOrDigit() }.ifEmpty { normalized.trim() }
}
