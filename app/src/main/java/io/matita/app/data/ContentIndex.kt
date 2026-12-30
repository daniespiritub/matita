// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.data

import android.content.Context
import io.matita.core.files.LibEntry
import io.matita.engine.format.DocFormat
import io.matita.engine.sheet.SheetSession
import io.matita.engine.slides.SlidesSession
import io.matita.engine.word.WordSession
import java.io.File
import java.text.Normalizer

/**
 * Search inside documents: the words of every document in the library, read once and kept
 * in a private index on the phone (refreshed when a file changes). Nothing leaves the phone.
 */
object ContentIndex {
    private const val MAX_CHARS = 400_000

    private fun dir(ctx: Context) = File(ctx.filesDir, ".content-index").apply { mkdirs() }

    private fun keyOf(f: File): String {
        val raw = f.absolutePath + "|" + f.length() + "|" + f.lastModified()
        val md = java.security.MessageDigest.getInstance("SHA-1").digest(raw.toByteArray())
        return md.joinToString("") { "%02x".format(it) }
    }

    /** The document's words, from the index or read now (and remembered). Null when it has none we can read. */
    fun textOf(ctx: Context, f: File): String? {
        if (!f.isFile) return null
        val cached = File(dir(ctx), keyOf(f))
        if (cached.exists()) return cached.readText().ifEmpty { null }
        val text = runCatching { read(f) }.getOrNull().orEmpty().take(MAX_CHARS)
        runCatching { cached.writeText(text) }
        return text.ifEmpty { null }
    }

    private fun read(f: File): String = when (DocFormat.fromName(f.name)) {
        DocFormat.DOCX -> f.inputStream().use { WordSession.open(it) }.use { it.plainText() }
        DocFormat.DOC -> f.inputStream().use { WordSession.importDoc(it) }.use { it.plainText() }
        DocFormat.XLSX, DocFormat.XLS -> f.inputStream().use { SheetSession.open(it) }.use { s -> sheetText(s) }
        DocFormat.CSV -> f.inputStream().use { SheetSession.openCsv(it) }.use { s -> sheetText(s) }
        DocFormat.PPTX -> f.inputStream().use { SlidesSession.open(it) }.use { it.plainText() }
        DocFormat.PDF -> f.inputStream().use { io.matita.pdf.PdfTools.extractText(it, null) }
        DocFormat.TXT -> f.bufferedReader().use { r -> CharArray(MAX_CHARS).let { b -> val n = r.read(b); if (n > 0) String(b, 0, n) else "" } }
        else -> ""
    }

    private fun sheetText(s: SheetSession): String = buildString {
        for (i in s.sheetNames.indices) {
            append(s.sheetNames[i]).append('\n')
            val (rows, cols) = s.usedSize(i)
            for (r in 0 until minOf(rows, 5000)) {
                for (c in 0 until minOf(cols, 60)) { val v = s.cell(i, r, c).display; if (v.isNotEmpty()) append(v).append(' ') }
                append('\n')
                if (length > MAX_CHARS) return@buildString
            }
        }
    }

    /** Folds text for matching (no accents, lower case) and remembers where each folded letter came from. */
    private fun foldMapped(s: String): Pair<String, IntArray> {
        val out = StringBuilder(s.length); val map = IntArray(s.length + 1)
        var o = 0
        for (i in s.indices) {
            val f = Normalizer.normalize(s[i].toString(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
            for (ch in f) { out.append(ch); if (o < map.size) map[o] = i; o++ }
        }
        return out.toString() to map.copyOf(out.length + 1).also { if (out.isNotEmpty()) it[out.length] = s.length }
    }

    fun fold(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

    /** A short line of the document around the first place the words appear. */
    fun snippet(text: String, query: String): String? {
        val q = fold(query).trim()
        if (q.isEmpty()) return null
        val (folded, map) = foldMapped(text)
        val at = folded.indexOf(q).takeIf { it >= 0 } ?: return null
        val start = map[at]; val end = map.getOrElse(at + q.length) { text.length }.coerceAtMost(text.length)
        val from = (start - 40).coerceAtLeast(0).let { s -> text.lastIndexOf(' ', start - 1).takeIf { it in s until start } ?: s }
        val to = (end + 70).coerceAtMost(text.length)
        return (if (from > 0) "…" else "") + text.substring(from, to).replace(Regex("\\s+"), " ").trim() + (if (to < text.length) "…" else "")
    }

    /**
     * Documents whose words contain [query], each with the line where it appears.
     * Reading a document for the first time takes a moment; afterwards it is instant.
     */
    fun search(ctx: Context, files: List<LibEntry>, query: String, isActive: () -> Boolean = { true }): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (fold(query).trim().length < 2) return out
        for (e in files) {
            if (!isActive()) break
            if (e.isFolder) continue
            val text = textOf(ctx, e.file) ?: continue
            snippet(text, query)?.let { out[e.path] = it }
        }
        return out
    }

    /** Reads every document ahead of time (quietly, after start), so the first search is quick too. */
    fun warm(ctx: Context, files: List<LibEntry>) { for (e in files) if (!e.isFolder) runCatching { textOf(ctx, e.file) } }

    /** Forgets entries for files that no longer exist or changed (keeps the index small). */
    fun prune(ctx: Context, files: List<LibEntry>) {
        val keep = files.filter { !it.isFolder }.map { keyOf(it.file) }.toSet()
        dir(ctx).listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }
}
