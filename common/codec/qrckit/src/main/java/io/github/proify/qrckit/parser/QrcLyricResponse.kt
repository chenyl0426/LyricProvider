/*
 * Copyright 2026 Proify, Tomakino
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

@file:Suppress("SpellCheckingInspection")

package io.github.proify.qrckit.parser

import io.github.proify.qrckit.decrypt.QrcDecrypter
import io.github.proify.qrckit.parser.model.ParsedLyric
import java.util.regex.Pattern

/**
 * QQ 音乐歌词响应。
 * @property musicId 歌曲 ID。
 * @property rawXml 原始响应 XML。
 */
data class QrcLyricResponse(
    val musicId: String,
    val rawXml: String
) {

    /** 主歌词、翻译与罗马音可分别使用十六进制密文或明文 LRC。 */
    val parsedLyric: ParsedLyric by lazy {
        ParsedLyric(
            readLyrics("content"),
            readLyrics("contentts"),
            readLyrics("contentroma")
        )
    }

    private fun readLyrics(tagName: String): String? {
        val payload = extractCData(rawXml, tagName) ?: return null
        return if (payload.startsWith('[')) payload else QrcDecrypter.decrypt(payload)
    }

    /**
     * 提取指定标签的 CDATA 内容。
     * @param xml 响应 XML。
     * @param tagName 标签名。
     * @return 去首尾空白的 CDATA 内容；缺失返回 null。
     */
    private fun extractCData(xml: String, tagName: String): String? {
        try {
            val pattern = "<$tagName(?:\\s[^>]*)?>\\s*<!\\[CDATA\\[(.*?)]]>"
            val regex = Pattern.compile(pattern, Pattern.DOTALL)
            val matcher = regex.matcher(xml)

            return if (matcher.find()) matcher.group(1).trim() else null
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }
}
