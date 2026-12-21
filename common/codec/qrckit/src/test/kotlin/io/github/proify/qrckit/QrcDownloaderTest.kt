/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.qrckit

import io.github.proify.qrckit.parser.QrcDownloader
import io.github.proify.qrckit.parser.QrcLyricResponse
import io.github.proify.qrckit.parser.model.ParsedLyric
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class QrcDownloaderTest {
    @Test
    fun musicuFallbackRequestsTranslationAndWordTiming() {
        val body = QrcDownloader.buildMusicuRequest(123L)
        val request = Json.parseToJsonElement(body).jsonObject.getValue("req").jsonObject
        val params = request.getValue("param").jsonObject

        assertEquals(JsonPrimitive(123L), params["songID"])
        for (flag in listOf("trans", "roma", "qrc", "crypt")) {
            assertEquals(JsonPrimitive(1), params[flag], flag)
        }
    }

    @Test
    fun testDownload() {
        val response: QrcLyricResponse = QrcDownloader.download("105603406")
        val data: ParsedLyric = response.parsedLyric

        //println(response.rawXml)

        data.richLyricLines.forEach {
            println(it)
        }
    }
}
