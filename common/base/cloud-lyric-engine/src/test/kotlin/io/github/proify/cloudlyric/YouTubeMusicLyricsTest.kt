/*
 * Added in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.cloudlyric

import io.github.proify.cloudlyric.provider.netease.NetEaseBilingualCatalog
import io.github.proify.lyricon.lyric.model.RichLyricLine
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class YouTubeMusicLyricsTest {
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
        val engine = YouTubeMusicLyrics(
            netEase = netEase::search,
            qqMusic = { error("NetEase matched") },
            lrcLib = { error("NetEase matched") },
        )
        val result = assertNotNull(engine.search("Ocean Road (Official Music Video)", "艺术家·一", null, 212_000))

        assertEquals(listOf("5"), downloaded)
        assertEquals(listOf(5_100L, 12_000L, 15_000L), result.rich.map { it.begin })
        assertEquals(listOf("Beyond the harbor", "A light remains", "A quiet room"), result.rich.map { it.text })
        assertEquals(listOf("在港湾之外", "灯火依旧", null), result.rich.map { it.translation })
    }

    @Test
    fun usesTimedOriginalIfOnlyChineseCreditsOrWrongVersionExist() = runBlocking {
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
            rich = original.map { it.copy(translation = "译者：某某") },
        )
        val engine = YouTubeMusicLyrics(
            netEase = { listOf(wrongVersion, creditOnly) },
            qqMusic = { throw IOException("Catalog unavailable") },
            lrcLib = { listOf(song) },
        )
        val result = assertNotNull(engine.search("Ocean Road", "Artist One", "First Album", 212_000))
        assertEquals(original, result.rich)
    }

    @Test
    fun distinguishesJapaneseVoicingAndRejectsUnrelatedArtists() {
        val japanese = YouTubeMusicTrack("がく", "Artist One", null, 212_000)
        assertNull(japanese.matchScore("かく", "Artist One", null, 212_000))
        assertNull(japanese.matchScore("がく", "Other singer", null, 212_000))
        assertNotNull(japanese.matchScore("がく", "Artist One", null, 212_000))
    }
}
