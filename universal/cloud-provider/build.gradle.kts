/*
 * Copyright 2026 Proify, Tomakino
 * Modified in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

plugins {
    id("lyricon.android.application")
    id("lyricon.yukihook")
}

android {
    namespace = "io.github.proify.lyricon.cloudprovider"

    defaultConfig {
        applicationId = "io.github.proify.lyricon.cloudprovider.youtubemusic"
        versionCode = 2
        versionName = "1.0.1"
    }
}

dependencies {
    implementation(project(":common:base:cloud-lyric-engine"))
    implementation(libs.kotlinx.coroutines.core)
}
