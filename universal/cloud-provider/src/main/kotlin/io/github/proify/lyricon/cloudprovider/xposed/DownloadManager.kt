/*
 * Copyright 2026 Proify, Tomakino
 * Modified in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.cloudprovider.xposed

import io.github.proify.cloudlyric.CloudLyrics
import io.github.proify.cloudlyric.LyricsResult
import io.github.proify.cloudlyric.YouTubeMusicLyrics
import io.github.proify.cloudlyric.provider.qq.QQMusicProvider

object DownloadManager {
    private val cloudLyrics = CloudLyrics(listOf(QQMusicProvider()))
    private val youTubeMusicLyrics = YouTubeMusicLyrics()

    suspend fun search(
        isYouTubeMusic: Boolean,
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long
    ): LyricsResult? {
        if (isYouTubeMusic) return youTubeMusicLyrics.search(title, artist, album, durationMs)

        return cloudLyrics.search {
            trackName = title
            artistName = artist
            albumName = album
            perProviderLimit = 5
            maxTotalResults = 1
        }.firstOrNull()?.lyrics
    }
}
