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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.text.Normalizer
import kotlin.math.abs

/** Searches synchronized lyric catalogs for the audio version playing in YouTube Music. */
class YouTubeMusicLyrics internal constructor(
    private val netEase: suspend (YouTubeMusicTrack) -> List<LyricsResult>,
    private val qqMusic: suspend (YouTubeMusicTrack) -> List<LyricsResult>,
    private val lrcLib: suspend (YouTubeMusicTrack) -> List<LyricsResult>,
) {
    constructor() : this(
        NetEaseBilingualCatalog()::search,
        QQMusicProvider()::searchForYouTubeMusic,
        LrcLibProvider()::searchForYouTubeMusic,
    )

    /** The matched catalog's original text and timestamps are retained for both display lines. */
    suspend fun search(title: String, artist: String?, album: String?, durationMs: Long): LyricsResult? {
        val track = YouTubeMusicTrack(title.trim(), artist, album, durationMs)
        if (track.searchTitle.isBlank()) return null

        val netEaseMatches = withContext(Dispatchers.IO) { netEase.findMatches(track) }
        val bilingual = netEaseMatches.filter { it.hasChineseTranslation }.bestMatch()
        if (bilingual != null) return bilingual

        return coroutineScope {
            val qqCatalog = async(Dispatchers.IO) { qqMusic.findMatches(track) }
            val openCatalog = async(Dispatchers.IO) { lrcLib.findMatches(track) }
            (netEaseMatches + qqCatalog.await() + openCatalog.await()).bestMatch()
        }
    }

    private suspend fun (suspend (YouTubeMusicTrack) -> List<LyricsResult>).findMatches(
        track: YouTubeMusicTrack,
    ): List<RankedLyrics> = try {
        invoke(track).mapNotNull(track::rank)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.printStackTrace()
        emptyList()
    }

    private fun List<RankedLyrics>.bestMatch(): LyricsResult? = maxWithOrNull(
        compareBy<RankedLyrics> { it.hasChineseTranslation }
            .thenBy { it.matchScore }
            .thenBy { it.translatedLines },
    )?.lyrics
}

internal data class YouTubeMusicTrack(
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

    fun matchScore(name: String?, artist: String?, album: String?, durationMs: Long?): Int? {
        if (titleKey.isEmpty() || name?.titleKey() != titleKey) return null

        val candidateArtists = artist.artistKeys()
        val matchedArtist = artistKeys.any { it in candidateArtists }
        if (artistKeys.isNotEmpty() && !matchedArtist) return null

        val albumMatches = albumKey.isNotEmpty() && album?.catalogKey() == albumKey
        val durationDifference = durationMs?.takeIf { it > 0 && this.durationMs > 0 }
            ?.let { abs(this.durationMs - it) }
        if (durationDifference != null && durationDifference > 5_000) return null
        if (!matchedArtist && !albumMatches && durationDifference == null) return null

        val artistScore = if (artistKeys == candidateArtists && matchedArtist) 30 else 0
        val albumScore = if (albumMatches) 15 else 0
        val durationScore = durationDifference?.let { 30 - (it / 200).toInt() } ?: 0
        return artistScore + albumScore + durationScore
    }

    fun rank(lyrics: LyricsResult): RankedLyrics? {
        if (lyrics.instrumental || lyrics.rich.none { it.text.isLyricText() }) return null
        val score = matchScore(lyrics.trackName, lyrics.artistName, lyrics.albumName, lyrics.durationMs)
            ?: return null
        val chineseLines = lyrics.rich.map { line ->
            val chinese = line.chineseTranslation()
            if (line.translation == chinese) line else line.copy(translation = chinese)
        }
        return RankedLyrics(score, chineseLines.count { it.translation != null }, lyrics.copy(rich = chineseLines))
    }
}

internal data class RankedLyrics(
    val matchScore: Int,
    val translatedLines: Int,
    val lyrics: LyricsResult,
) {
    val hasChineseTranslation: Boolean get() = lyrics.hasChineseTranslation()
}

internal fun LyricsResult.hasChineseTranslation(): Boolean {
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
