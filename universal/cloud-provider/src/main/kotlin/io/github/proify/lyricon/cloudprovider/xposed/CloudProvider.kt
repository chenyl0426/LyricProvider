/*
 * Copyright 2026 Proify, Tomakino
 * Modified in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.cloudprovider.xposed

import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import com.highcapable.kavaref.KavaRef.Companion.resolve
import com.highcapable.yukihookapi.extension.kavaref.hook
import com.highcapable.yukihookapi.extension.kavaref.toClass
import com.highcapable.yukihookapi.hook.entity.YukiBaseHooker
import com.highcapable.yukihookapi.hook.log.YLog
import io.github.proify.cloudlyric.CloudLyricSource
import io.github.proify.cloudlyric.LyricsResult
import io.github.proify.lyricon.cloudprovider.BuildConfig
import io.github.proify.lyricon.cloudprovider.settings.SourceSettings
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.provider.LyriconFactory
import io.github.proify.lyricon.provider.LyriconProvider
import io.github.proify.lyricon.provider.ProviderLogo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Requests synchronized lyrics using the scoped player's media session and network permission. */
object CloudProvider : YukiBaseHooker() {
    private const val TAG = "CloudProvider"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val downloadScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // All session state and bridge calls are confined to the main thread.
    private var provider: LyriconProvider? = null
    private var activeSession: MediaSession? = null
    private var currentTrack: Track? = null
    private var currentSong: Song? = null
    private var playbackState: PlaybackState? = null
    private var download: Job? = null
    private var enabledSources = CloudLyricSource.entries.toSet()
    private var lyricRequestId = 0L

    override fun onHook() {
        val isYouTubeMusic = packageName == Constants.YOUTUBE_MUSIC_PACKAGE_NAME
        if (isYouTubeMusic && processName != packageName) return

        registerAppLifecycle(false) {
            onCreate {
                initProvider()
                SourceSettings.observeHostChanges {
                    mainHandler.post { refreshSources() }
                }
                refreshSources()
            }
        }
        hookMediaSession(isYouTubeMusic)
    }

    private fun initProvider() {
        val context = hostApplication ?: return
        provider = LyriconFactory.createProvider(
            context = context,
            providerPackageName = BuildConfig.APPLICATION_ID,
            playerPackageName = context.packageName,
            logo = ProviderLogo.fromBase64(Constants.ICON),
            processName = processName
        ).apply {
            player.setDisplayTranslation(true)
            currentSong?.let { player.setSong(it) }
            playbackState?.let { player.setPlaybackState(it) }
            register()
        }
    }

    private fun hookMediaSession(isYouTubeMusic: Boolean) {
        "android.media.session.MediaSession".toClass().resolve().apply {
            firstMethod {
                name = "setPlaybackState"
                parameters(PlaybackState::class.java)
            }.hook {
                after {
                    val session = instance as? MediaSession ?: return@after
                    val state = args[0] as? PlaybackState
                    mainHandler.post {
                        if (!isYouTubeMusic || session === activeSession) publishPlaybackState(state)
                    }
                }
            }

            firstMethod {
                name = "setMetadata"
                parameters(MediaMetadata::class.java)
            }.hook {
                after {
                    val session = instance as? MediaSession ?: return@after
                    val metadata = args[0] as? MediaMetadata
                    mainHandler.post {
                        val track = metadata?.toTrack()
                        if (isYouTubeMusic) onYouTubeMusicMetadata(session, track)
                        else if (metadata != null) onTrackChanged(track)
                    }
                }
            }
        }
    }

    private fun onYouTubeMusicMetadata(session: MediaSession, track: Track?) {
        if (track == null) {
            if (session !== activeSession) return
            activeSession = null
            onTrackChanged(null)
            publishPlaybackState(null)
            return
        }

        val sessionChanged = session !== activeSession
        if (sessionChanged && activeSession?.isActive == true && !session.isActive) return
        activeSession = session
        onTrackChanged(track)
        if (sessionChanged) {
            val state = try {
                session.controller.playbackState
            } catch (e: RuntimeException) {
                YLog.debug(tag = TAG, msg = "Playback state is unavailable: ${e.javaClass.simpleName}")
                null
            }
            publishPlaybackState(state?.takeUnless { it.state == PlaybackState.STATE_BUFFERING })
        }
    }

    private fun refreshSources() {
        val sources = SourceSettings.readHost() ?: return
        if (enabledSources == sources) return
        enabledSources = sources
        updateLyrics(currentTrack)
    }

    private fun onTrackChanged(track: Track?) {
        if (currentTrack == track) {
            if (track != null) refreshSources()
            return
        }
        SourceSettings.readHost()?.let { enabledSources = it }
        currentTrack = track
        updateLyrics(track)
    }

    private fun updateLyrics(track: Track?) {
        download?.cancel()
        download = null
        val requestId = ++lyricRequestId
        publish(track?.toSong())
        val sources = enabledSources
        if (track == null || sources.isEmpty()) return
        val isYouTubeMusic = packageName == Constants.YOUTUBE_MUSIC_PACKAGE_NAME

        download = downloadScope.launch {
            try {
                val result = DownloadManager.search(
                    isYouTubeMusic, track.title, track.artist, track.album, track.durationMs, sources
                ) ?: return@launch
                mainHandler.post {
                    if (lyricRequestId == requestId) publish(track.toSong(result))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                YLog.error(tag = TAG, msg = "Lyric search failed: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun publish(song: Song?) {
        currentSong = song
        provider?.player?.setSong(song)
    }

    private fun publishPlaybackState(state: PlaybackState?) {
        playbackState = state
        provider?.player?.let { player ->
            if (state == null) player.setPlaybackState(false) else player.setPlaybackState(state)
        }
    }

    private fun MediaMetadata.toTrack(): Track? {
        val title = text(MediaMetadata.METADATA_KEY_TITLE)
            ?: text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: return null
        return Track(
            id = text(MediaMetadata.METADATA_KEY_MEDIA_ID),
            title = title,
            artist = text(MediaMetadata.METADATA_KEY_ARTIST)
                ?: text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
            album = text(MediaMetadata.METADATA_KEY_ALBUM),
            durationMs = getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
        )
    }

    private fun MediaMetadata.text(key: String): String? =
        getString(key)?.trim()?.takeIf { it.isNotEmpty() }

    private data class Track(
        val id: String?,
        val title: String,
        val artist: String?,
        val album: String?,
        val durationMs: Long
    ) {
        fun toSong(result: LyricsResult? = null) = Song().apply {
            this.id = this@Track.id
            name = this@Track.title
            this.artist = this@Track.artist ?: result?.artistName
            duration = durationMs.takeIf { it > 0 } ?: result?.rich?.lastOrNull()?.end ?: 0L
            lyrics = result?.rich.orEmpty()
        }
    }
}
