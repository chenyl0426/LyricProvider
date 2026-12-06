/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.cloudprovider.settings

import android.content.SharedPreferences
import com.highcapable.yukihookapi.hook.xposed.preference.YukiHookPreferences
import io.github.proify.cloudlyric.CloudLyricSource

internal object SourceSettings {
    const val GROUP = "cloud_lyric_sources"

    private val sourcePreferences = mapOf(
        CloudLyricSource.NETEASE to "source_netease_enabled",
        CloudLyricSource.QQ_MUSIC to "source_qq_music_enabled",
        CloudLyricSource.LRCLIB to "source_lrclib_enabled"
    )

    @Volatile
    private var openHostPreferences: (() -> SharedPreferences?)? = null
    private var hostPreferences: SharedPreferences? = null
    private var hostListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun read(preferences: YukiHookPreferences): Set<CloudLyricSource> = readValues(preferences.all())

    fun write(
        preferences: YukiHookPreferences,
        source: CloudLyricSource,
        enabled: Boolean
    ): Boolean = preferences.edit().putBoolean(sourcePreferences.getValue(source), enabled).commit()

    fun bindHostPreferences(open: () -> SharedPreferences?) {
        openHostPreferences = open
    }

    // The hook calls these on the main thread. LSPosed invokes the listener after updating its cache.
    fun observeHostChanges(onChanged: () -> Unit) {
        hostListener?.let { hostPreferences?.unregisterOnSharedPreferenceChangeListener(it) }
        hostListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> onChanged() }
            .also { hostPreferences?.registerOnSharedPreferenceChangeListener(it) }
    }

    fun readHost(): Set<CloudLyricSource>? {
        val preferences = hostPreferences ?: openHostPreferences?.invoke()?.also { opened ->
            hostListener?.let(opened::registerOnSharedPreferenceChangeListener)
            hostPreferences = opened
        } ?: return null
        return readValues(preferences.all)
    }

    private fun readValues(values: Map<String, *>): Set<CloudLyricSource> =
        sourcePreferences.mapNotNullTo(linkedSetOf()) { (source, key) ->
            source.takeIf { values[key] as? Boolean ?: true }
        }
}
