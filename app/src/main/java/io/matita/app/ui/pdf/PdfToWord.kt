// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.pdf

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import io.matita.engine.word.Align
import io.matita.engine.word.ListKind
import io.matita.engine.word.RunStyle
import io.matita.engine.word.TextRun
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordParagraph
import io.matita.engine.word.WordSession
import io.matita.pdf.PdfLayoutLine
import io.matita.pdf.PdfLayoutPage
import io.matita.pdf.PdfTextEdit
import java.io.File
import java.io.OutputStream

/**
 * A PDF turned into a document that can be written in: lines become paragraphs again, large
 * lines become headings, bullets and numbers become lists, bold, italics and colours stay.
 * Pages that are only a picture (scans) are read with the offline text recognition.
 */
object PdfToWord {
    class Result(val pages: Int, val readByOcr: Int)

    fun convert(pdf: File, password: String?, out: OutputStream, ocr: ((Bitmap) -> String)?, onPage: (Int, Int) -> Unit = { _, _ -> }): Result {
        val count = pdf.inputStream().use { io.matita.pdf.PdfTools.pageCount(it, password) }
        val paras = ArrayList<WordParagraph>()
        var scanned = 0
        var listNo = -1000
        for (p in 0 until count) {
            onPage(p, count)
            val layout = pdf.inputStream().use { PdfTextEdit.layout(it, password, p) }
            val before = paras.size
            if (layout.lines.sumOf { it.text.length } >= 8) paras += fromLayout(layout, first = p == 0) { listNo-- }
            else if (ocr != null) {
                val text = renderPage(pdf, p)?.let { b -> try { ocr(b) } finally { b.recycle() } }.orEmpty()
                if (text.isNotBlank()) {
                    scanned++
                    text.split(Regex("\\n\\s*\\n")).map { it.replace('\n', ' ').replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }
                        .forEach { paras += WordParagraph(-1, listOf(TextRun(it)), Align.JUSTIFY) }
                }
            }
            // Each PDF page starts a new page in the document too.
            if (p < count - 1 && paras.size > before) paras += WordParagraph(-1, listOf(TextRun(WordSession.PAGE_BREAK.toString())))
        }
        if (paras.isEmpty()) paras += WordParagraph(-1, listOf(TextRun("")))
        WordSession.createNew().use { s ->
            val c = s.read()
            s.apply(c.copy(blocks = listOf(WordBlock.Text(paras))))
            s.save(out)
        }
        return Result(count, scanned)
    }

    private val BULLET = Regex("^\\s*([•·▪●◦■□➢►\\-–*])\\s+")
    private val NUMBER = Regex("^\\s*(\\d{1,3}|[a-zA-Z])[.)]\\s+")

    private fun fromLayout(page: PdfLayoutPage, first: Boolean, newList: () -> Int): List<WordParagraph> {
        val lines = page.lines.filter { it.text.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        // The size most of the text is written in: the body of the page.
        val body = lines.flatMap { l -> List(l.text.length.coerceAtMost(200)) { l.sizePt } }.sorted().let { it[it.size / 2] }
        // The text column: from the left margin to the same margin on the right (short lines don't narrow it).
        val left = lines.minOf { it.x0 }; val right = maxOf(lines.maxOf { it.x1 }, page.width - left)
        val column = (right - left).coerceAtLeast(1f)
        val out = ArrayList<WordParagraph>()
        var cur = ArrayList<PdfLayoutLine>()
        var curList: Int? = null
        var titleUsed = !first

        fun level(l: PdfLayoutLine): Int {
            val r = l.sizePt / body
            val allBold = l.runs.all { it.bold || it.text.isBlank() }
            return when {
                r >= 1.6f -> 1
                r >= 1.3f -> 2
                r >= 1.12f && allBold -> 3
                allBold && l.text.length < 70 && !l.text.trimEnd().endsWith('.') -> 3
                else -> 0
            }
        }

        fun flush() {
            if (cur.isEmpty()) return
            val lv = level(cur.first())
            val firstText = cur.first().text
            val bullet = BULLET.find(firstText); val number = NUMBER.find(firstText)
            // Lines joined into one paragraph; a word split at the end of a line is joined again.
            val runs = ArrayList<TextRun>()
            cur.forEachIndexed { i, l ->
                l.runs.forEachIndexed { j, r ->
                    var t = r.text
                    if (i == 0 && j == 0) { bullet?.let { t = t.removePrefix(it.value) }; number?.let { t = t.removePrefix(it.value) } }
                    val last = runs.lastOrNull()
                    if (j == 0 && i > 0 && last != null) {
                        if (last.text.endsWith("-") && t.firstOrNull()?.isLowerCase() == true) runs[runs.lastIndex] = last.copy(text = last.text.dropLast(1))
                        else if (!last.text.endsWith(" ")) t = " " + t.trimStart()
                    }
                    val style = RunStyle(bold = r.bold && lv == 0, italic = r.italic, color = r.rgb.takeIf { it != 0 && lv == 0 },
                        sizePt = if (lv == 0 && kotlin.math.abs(r.sizePt - body) > 1.2f) kotlin.math.round(r.sizePt * 2) / 2f else null)
                    val prev = runs.lastOrNull()
                    if (prev != null && prev.style == style) runs[runs.lastIndex] = prev.copy(text = prev.text + t) else runs += TextRun(t, style)
                }
            }
            val l0 = cur.first()
            val center = (l0.x0 + l0.x1) / 2f
            val centred = cur.size <= 2 && kotlin.math.abs(center - (left + right) / 2f) < column * 0.05f && l0.x0 - left > column * 0.12f
            val align = when { centred -> Align.CENTER; lv == 0 && cur.size > 2 -> Align.JUSTIFY; else -> Align.START }
            val para = when {
                lv == 1 && !titleUsed -> { titleUsed = true; WordParagraph(-1, runs, align, styleId = "Title", headingLevel = 1) }
                lv > 0 -> WordParagraph(-1, runs, align, styleId = "Heading$lv", headingLevel = lv)
                bullet != null || number != null -> {
                    val kind = if (number != null) (if (number.groupValues[1].first().isDigit()) ListKind.DECIMAL else ListKind.LOWER_LETTER) else ListKind.BULLET
                    if (curList == null) curList = newList()
                    WordParagraph(-1, runs, isList = true, listKind = kind, listId = curList!!)
                }
                else -> WordParagraph(-1, runs, align)
            }
            if (!para.isList) curList = null
            out += para
            cur = ArrayList()
        }

        for (i in lines.indices) {
            val l = lines[i]
            val prev = cur.lastOrNull()
            if (prev != null) {
                val gap = l.top - prev.top
                val lineH = maxOf(prev.sizePt, l.sizePt) * 1.2f
                val newBlock = gap > lineH * 1.45f || gap < 0f ||
                    level(l) != level(prev) ||
                    BULLET.containsMatchIn(l.text) || NUMBER.containsMatchIn(l.text) ||
                    // The previous line stopped well before the edge: its paragraph ended there.
                    (prev.x1 < left + column * 0.8f && level(prev) == 0) ||
                    kotlin.math.abs(l.sizePt - prev.sizePt) > 1.5f
                if (newBlock) flush()
            }
            cur += l
        }
        flush()
        return out
    }

    /** A page as a picture good enough to read (about 200 dpi). */
    private fun renderPage(pdf: File, page: Int): Bitmap? = runCatching {
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                r.openPage(page).use { p ->
                    val k = 200f / 72f
                    val w = (p.width * k).toInt().coerceIn(200, 2400); val h = (w * p.height / p.width.toFloat()).toInt()
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(android.graphics.Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }
                }
            }
        }
    }.getOrNull()
}
