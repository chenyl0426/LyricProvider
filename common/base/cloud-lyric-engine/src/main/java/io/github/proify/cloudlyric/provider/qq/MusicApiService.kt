/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.cloudlyric.provider.qq

import io.github.proify.qrckit.parser.QrcDownloader
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

internal object MusicApiService {
    private const val SEARCH_URL = "https://u6.y.qq.com/cgi-bin/musicu.fcg"
    private const val LYRIC_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
    private const val SEARCH_MODULE = "music.search.SearchCgiService"
    private const val SEARCH_METHOD = "DoSearchForQQMusicMobile"
    private const val SEARCH_KEY = "$SEARCH_MODULE.$SEARCH_METHOD"
    private const val MOBILE_VERSION = "20080508"
    private const val TIMEOUT_MS = 6000

    // The old desktop search may return code 2001 to an anonymous client. Use the Android
    // request documented by Lyricify Lyrics Helper, including the matching comm and user agent.
    fun searchSongs(keyword: String, limit: Int): JsonArray? {
        val request = buildJsonObject {
            putJsonObject("comm") {
                put("ct", "11")
                put("v", MOBILE_VERSION)
                put("tmeLoginType", "0")
                put("tmeLoginMethod", "0")
            }
            putJsonObject(SEARCH_KEY) {
                put("module", SEARCH_MODULE)
                put("method", SEARCH_METHOD)
                putJsonObject("param") {
                    put("query", keyword)
                    put("search_type", 0)
                    put("num_per_page", limit)
                    put("page_num", 1)
                    put("highlight", 0)
                    put("grp", 0)
                }
            }
        }
        val data = post(
            SEARCH_URL, request, SEARCH_KEY, "application/x-www-form-urlencoded",
            "QQMusic $MOBILE_VERSION(android)",
        ) ?: return null
        val body = data["body"] as? JsonObject ?: return null
        return body["item_song"] as? JsonArray ?: JsonArray(emptyList())
    }

    // This endpoint returns line-synced lyrics when the QRC download has no usable text.
    fun downloadLrc(songMid: String): JsonObject? {
        val request = buildJsonObject {
            putJsonObject("comm") {
                put("ct", 19)
                put("cv", 1845)
                put("uin", "0")
                put("format", "json")
                put("inCharset", "utf-8")
                put("outCharset", "utf-8")
            }
            putJsonObject("req") {
                put("module", "music.musichallSong.PlayLyricInfo")
                put("method", "GetPlayLyricInfo")
                putJsonObject("param") {
                    put("songmid", songMid)
                    put("songtype", 0)
                    put("format", "json")
                    put("nobase64", 1)
                    put("trans", 1)
                    put("trans_t", 0)
                }
            }
        }
        return post(LYRIC_URL, request, "req", "application/json", QrcDownloader.DEFAULT_USER_AGENT)
    }

    private fun post(
        url: String,
        request: JsonObject,
        responseKey: String,
        contentType: String,
        userAgent: String,
    ): JsonObject? {
        val connection = try {
            URI.create(url).toURL().openConnection() as HttpURLConnection
        } catch (_: IOException) {
            return null
        }
        return try {
            connection.apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", contentType)
                setRequestProperty("Accept", "*/*")
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Referer", "https://y.qq.com/")
            }
            connection.outputStream.use { it.write(request.toString().toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null

            val response = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = Json.parseToJsonElement(response) as? JsonObject ?: return null
            val module = root[responseKey] as? JsonObject ?: return null
            if ((module["code"] as? JsonPrimitive)?.intOrNull != 0) return null
            module["data"] as? JsonObject
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
