/*
 * Copyright 2026 Proify, Tomakino
 * Modified in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.cloudprovider.xposed

import io.github.proify.cloudlyric.CloudLyricMatcher
import io.github.proify.cloudlyric.CloudLyricSource
import io.github.proify.cloudlyric.LyricsResult

object DownloadManager {
    private val matcher = CloudLyricMatcher()

    suspend fun search(
        isYouTubeMusic: Boolean,
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long,
        enabledSources: Set<CloudLyricSource>,
    ): LyricsResult? = matcher.search(title, artist, album, durationMs, enabledSources, isYouTubeMusic)
}
