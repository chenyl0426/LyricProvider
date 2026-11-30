/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.cloudprovider.settings

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.Switch
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.highcapable.yukihookapi.YukiHook
import com.highcapable.yukihookapi.hook.factory.preferences
import com.highcapable.yukihookapi.runtime.bridge.FrameworkServiceBridge
import io.github.proify.cloudlyric.CloudLyricSource
import io.github.proify.lyricon.cloudprovider.R

class SourceSettingsActivity : Activity() {
    private val sourcePreferences by lazy { preferences(SourceSettings.GROUP) }
    private var serviceObserver: FrameworkServiceBridge? = null
    private lateinit var sourceSwitches: Map<CloudLyricSource, Switch>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)
        setContentView(R.layout.activity_source_settings)
        val content = requireViewById<View>(R.id.source_settings_scroll)
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(content)

        sourceSwitches = mapOf(
            CloudLyricSource.NETEASE to requireViewById(R.id.source_netease),
            CloudLyricSource.QQ_MUSIC to requireViewById(R.id.source_qq_music),
            CloudLyricSource.LRCLIB to requireViewById(R.id.source_lrclib)
        )
        serviceObserver = YukiHook.Status.observeFrameworkService { refreshSettings() }
    }

    override fun onResume() {
        super.onResume()
        refreshSettings()
    }

    override fun onDestroy() {
        serviceObserver?.unregister()
        super.onDestroy()
    }

    private fun refreshSettings() {
        val writable = sourcePreferences.isWritable
        val enabledSources = if (writable) SourceSettings.read(sourcePreferences) else null
        requireViewById<View>(R.id.source_settings_status).visibility =
            if (writable) View.GONE else View.VISIBLE

        sourceSwitches.forEach { (source, switch) ->
            switch.setOnCheckedChangeListener(null)
            switch.isEnabled = writable
            if (enabledSources != null) switch.isChecked = source in enabledSources
            switch.setOnCheckedChangeListener { _, checked -> saveSource(source, checked) }
        }
    }

    private fun saveSource(source: CloudLyricSource, checked: Boolean) {
        val saved = sourcePreferences.isWritable && SourceSettings.write(sourcePreferences, source, checked)
        if (!saved) {
            refreshSettings()
            Toast.makeText(this, R.string.source_settings_save_failed, Toast.LENGTH_SHORT).show()
        }
    }
}
