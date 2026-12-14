// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.text

import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Plain-text files: detects the encoding instead of assuming one, and writes back the same encoding. */
object PlainText {

    data class Decoded(val text: String, val charset: Charset, val bom: Boolean, val crlf: Boolean)

    fun read(input: InputStream, maxBytes: Int = 32 * 1024 * 1024): Decoded {
        val bytes = input.readNBytesCompat(maxBytes)
        val (charset, bomLen) = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> Charsets.UTF_8 to 3
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE to 2
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE to 2
            isValidUtf8(bytes) -> Charsets.UTF_8 to 0
            else -> Charset.forName("windows-1252") to 0 // most common legacy encoding for es/it/en text
        }
        val text = String(bytes, bomLen, bytes.size - bomLen, charset)
        return Decoded(text.replace("\r\n", "\n"), charset, bomLen > 0, text.contains("\r\n"))
    }

    fun write(out: OutputStream, text: String, like: Decoded?) {
        val cs = like?.charset ?: Charsets.UTF_8
        val body = if (like?.crlf == true) text.replace("\n", "\r\n") else text
        if (like?.bom == true) when (cs) {
            Charsets.UTF_8 -> out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
            Charsets.UTF_16LE -> out.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
            Charsets.UTF_16BE -> out.write(byteArrayOf(0xFE.toByte(), 0xFF.toByte()))
        }
        out.write(body.toByteArray(cs))
        out.flush()
    }

    private fun isValidUtf8(b: ByteArray): Boolean = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b))
        true
    } catch (e: CharacterCodingException) {
        false
    }

    private fun InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (total < max) {
            val n = read(buf, 0, minOf(buf.size, max - total))
            if (n < 0) break
            out.write(buf, 0, n); total += n
        }
        if (total >= max) throw FileTooLargeException(max)
        return out.toByteArray()
    }

    class FileTooLargeException(val limit: Int) : Exception("Text file larger than $limit bytes")
}
