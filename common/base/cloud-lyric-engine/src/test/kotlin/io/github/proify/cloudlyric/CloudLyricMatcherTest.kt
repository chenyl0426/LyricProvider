/*
 * Added in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.cloudlyric

import io.github.proify.cloudlyric.CloudLyricSource.LRCLIB
import io.github.proify.cloudlyric.CloudLyricSource.NETEASE
import io.github.proify.cloudlyric.CloudLyricSource.QQ_MUSIC
import io.github.proify.cloudlyric.provider.netease.NetEaseBilingualCatalog
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.qrckit.parser.QrcLyricResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class CloudLyricMatcherTest {
    private val allSources = CloudLyricSource.entries.toSet()
    @Test
    fun resolvesLocalizedArtistAndAlignsOriginalWithChinese() = runBlocking {
        val downloaded = mutableListOf<String>()
        val netEase = NetEaseBilingualCatalog { path, params ->
            when {
                path == "/api/search/get/web" && params["type"] == "1" -> """
                    {"result":{"songs":[
                      {"id":3,"name":"Ocean Road","artists":[{"name":"Other singer","id":4}],"duration":212000},
                      {"id":5,"name":"Ocean Road","artists":[{"name":"Artist One","id":9}],"duration":211900},
                      {"id":6,"name":"Ocean Road (Live)","artists":[{"name":"Artist One","id":9}],"duration":211900}
                    ]}}
                """.trimIndent()

                path == "/api/search/get/web" && params["type"] == "100" -> """
                    {"result":{"artists":[{"id":9,"name":"Artist One","transNames":["艺术家 · 一"]}]}}
                """.trimIndent()

                path == "/api/song/lyric" -> {
                    downloaded += params.getValue("id")
                    """
                        {"code":200,"lrc":{"lyric":"[00:05.100]Beyond the harbor\n[00:12.000]A light remains\n[00:15.000]A quiet room"},
                         "tlyric":{"lyric":"[00:05.000]过早的一行\n[00:05.120]在港湾之外\n[00:12.000]灯火依旧\n[00:15.000]Shizuka na heya"}}
                    """.trimIndent()
                }

                else -> error("Unexpected catalog request")
            }
        }
        val engine = CloudLyricMatcher(mapOf(
            NETEASE to netEase::searchCandidates,
            QQ_MUSIC to { throw AssertionError("NetEase matched") },
            LRCLIB to { throw AssertionError("NetEase matched") },
        ))
        val result = assertNotNull(engine.search(
            "Ocean Road (Official Music Video)", "艺术家·一", null, 212_000, allSources, true,
        ))

        assertEquals(listOf("5"), downloaded)
        assertEquals(listOf(5_100L, 12_000L, 15_000L), result.rich.map { it.begin })
        assertEquals(listOf("Beyond the harbor", "A light remains", "A quiet room"), result.rich.map { it.text })
        assertEquals(listOf("在港湾之外", "灯火依旧", null), result.rich.map { it.translation })
    }

    @Test
    fun fallsThroughWhenExactCandidatesHaveOnlyCreditsOrSourceFails() = runBlocking {
        val original = listOf(
            RichLyricLine(begin = 4_000, end = 8_000, text = "The tide is rising"),
            RichLyricLine(begin = 8_000, end = 13_000, text = "Follow the waves"),
        )
        val song = LyricsResult("Ocean Road", "Artist One", "First Album", original, durationMs = 212_000)
        val wrongVersion = song.copy(
            durationMs = 228_000,
            rich = original.map { it.copy(translation = "潮水正在上涨") },
        )
        val creditOnly = song.copy(
            durationMs = 215_000,
            rich = original.map { it.copy(text = "译者：某某") },
        )
        val engine = CloudLyricMatcher(mapOf(
            NETEASE to { listOf(wrongVersion.candidate(), creditOnly.candidate()) },
            QQ_MUSIC to { throw IOException("Catalog unavailable") },
            LRCLIB to { listOf(song.candidate()) },
        ))
        val result = assertNotNull(engine.search("Ocean Road", "Artist One", "First Album", 212_000, allSources, true))
        assertEquals(original, result.rich)
    }

    @Test
    fun checksExactMatchesInPriorityOrderAndSkipsDisabledSources() = runBlocking {
        val calls = mutableListOf<CloudLyricSource>()
        val exact = song()
        val engine = CloudLyricMatcher(mapOf(
            NETEASE to {
                calls += NETEASE
                listOf(exact.copy(durationMs = 215_000).candidate())
            },
            QQ_MUSIC to {
                calls += QQ_MUSIC
                listOf(exact.copy(rich = exact.rich.map { it.copy(translation = "潮水正在上涨") }).candidate())
            },
            LRCLIB to {
                calls += LRCLIB
                listOf(exact.candidate())
            },
        ))

        val first = assertNotNull(engine.search("Ocean Road", "Artist One", "First Album", 212_000, allSources, true))
        assertEquals(215_000L, first.durationMs)
        assertEquals(listOf(NETEASE), calls)

        calls.clear()
        val second = assertNotNull(engine.search("Ocean Road", "Artist One", "First Album", 212_000, allSources - NETEASE, true))
        assertEquals("潮水正在上涨", second.rich.single().translation)
        assertEquals(listOf(QQ_MUSIC), calls)

        calls.clear()
        assertNull(engine.search("Ocean Road", "Artist One", "First Album", 212_000, emptySet(), false))
        assertEquals(emptyList(), calls)
    }

    @Test
    fun keepsQqWordTimingAndOffsetTranslationAfterNetEaseMiss() = runBlocking {
        val response = QrcLyricResponse("123", """
            <lyric>
              <content><![CDATA[[4000,2000]Quiet (4000,800)sea(4800,1200)]]></content>
              <contentts><![CDATA[[00:04.080]平静的海]]></contentts>
            </lyric>
        """.trimIndent())
        val engine = CloudLyricMatcher(mapOf(
            NETEASE to { emptyList() },
            QQ_MUSIC to { listOf(song().copy(rich = response.parsedLyric.richLyricLines).candidate()) },
            LRCLIB to { throw AssertionError("QQ Music matched") },
        ))

        val result = assertNotNull(engine.search("Ocean Road", "Artist One", null, 212_000, allSources, true))
        val line = result.rich.single()
        assertEquals("Quiet sea", line.text)
        assertEquals("平静的海", line.translation)
        assertEquals(listOf(4_000L, 4_800L), line.words.orEmpty().map { it.begin })
    }

    @Test
    fun choosesClosestUsableLyricsAcrossSourcesWhenNoExactMatchExists() = runBlocking {
        val song = song()
        val attempts = mutableListOf<String>()
        val nearest = song.copy(trackName = "Ocean Roads")
        val closestUnavailable = song.copy(durationMs = 218_000)
        val nearestUsable = CloudLyricCandidate(nearest) {
            attempts += "nearest"
            nearest
        }
        val unavailable = CloudLyricCandidate(closestUnavailable) {
            attempts += "unavailable"
            null
        }
        val farthest = CloudLyricCandidate(song.copy(trackName = "Sea Road", artistName = "Other singer")) {
            throw AssertionError("A closer candidate has usable lyrics")
        }
        val engine = CloudLyricMatcher(mapOf(
            NETEASE to { listOf(farthest) },
            QQ_MUSIC to { listOf(unavailable) },
            LRCLIB to { listOf(nearestUsable) },
        ))
        assertEquals(nearest, engine.search("Ocean Road", "Artist One", "First Album", 212_000, allSources, false))
        assertEquals(listOf("unavailable", "nearest"), attempts)
    }

    @Test
    fun cancellationStopsBeforeQueryingTheNextCatalog() = runBlocking {
        val engine = CloudLyricMatcher(mapOf(
            NETEASE to { throw CancellationException("Track changed") },
            QQ_MUSIC to { throw AssertionError("Search was cancelled") },
        ))
        assertFailsWith<CancellationException> {
            engine.search("Ocean Road", "Artist One", null, 212_000, allSources, false)
        }
        Unit
    }

    @Test
    fun distinguishesJapaneseVoicingAndRejectsUnrelatedArtists() {
        val japanese = CloudTrack("がく", "Artist One", null, 212_000)
        assertNull(japanese.matchScore("かく", "Artist One", null, 212_000))
        assertNull(japanese.matchScore("がく", "Other singer", null, 212_000))
        assertNotNull(japanese.matchScore("がく", "Artist One", null, 212_000))
    }

    private fun song() = LyricsResult(
        trackName = "Ocean Road",
        artistName = "Artist One",
        albumName = "First Album",
        rich = listOf(RichLyricLine(begin = 4_000, end = 8_000, text = "The tide is rising")),
        durationMs = 212_000,
    )

    private fun LyricsResult.candidate() = CloudLyricCandidate(copy(rich = emptyList())) { this }
}
