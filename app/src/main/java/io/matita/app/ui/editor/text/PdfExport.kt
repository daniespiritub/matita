// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.text

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordContent
import java.io.OutputStream

/**
 * Lays out a text document on A4 pages with Android's own text engine.
 * The result follows this app's layout, not Microsoft Word's: line breaks
 * and pagination can differ from the original (the UI says so).
 */
object PdfExport {
    private const val W = 595; private const val H = 842; private const val M = 56f

    fun fromContent(c: WordContent): List<Any> = c.blocks.mapNotNull { b ->
        when (b) {
            is WordBlock.Text -> RichText.toSpannable(b.paragraphs)
            is WordBlock.Table -> b.cells
            else -> null
        }
    }

    fun write(areas: List<Any>, header: String, footer: String, pageNumbers: Boolean, out: OutputStream) {
        val savedMargin = ParaSpan.BULLET_MARGIN
        ParaSpan.BULLET_MARGIN = 16
        val doc = PdfDocument()
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = BASE_PT }
        val small = TextPaint(paint).apply { textSize = 8.5f; color = Color.DKGRAY }
        val width = (W - 2 * M).toInt()
        val bottom = H - M - 14
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f

        fun newPage(): Canvas {
            page?.let { doc.finishPage(it) }
            pageNo++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            page = p
            val c = p.canvas
            if (header.isNotBlank()) drawCentered(c, header, small, M - 24)
            val foot = listOfNotNull(footer.ifBlank { null }, if (pageNumbers) pageNo.toString() else null).joinToString("   ")
            if (foot.isNotEmpty()) drawCentered(c, foot, small, H - M + 18)
            y = M
            return c
        }
        var canvas = newPage()

        for (area in areas) {
            when (area) {
                is CharSequence -> {
                    val layout = StaticLayout.Builder.obtain(area, 0, area.length, paint, width)
                        .setLineSpacing(0f, 1.15f).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
                    var line = 0
                    while (line < layout.lineCount) {
                        val avail = bottom - y
                        // how many lines fit on this page
                        var last = line
                        while (last < layout.lineCount && layout.getLineBottom(last) - layout.getLineTop(line) <= avail) last++
                        if (last == line) { canvas = newPage(); continue }
                        val top = layout.getLineTop(line).toFloat()
                        val h = layout.getLineBottom(last - 1) - top
                        canvas.save()
                        canvas.translate(M, y - top)
                        canvas.clipRect(0f, top, width.toFloat(), top + h)
                        layout.draw(canvas)
                        canvas.restore()
                        y += h
                        line = last
                        if (line < layout.lineCount) canvas = newPage()
                    }
                    y += 6
                }
                is List<*> -> {
                    @Suppress("UNCHECKED_CAST") val rows = area as List<List<String>>
                    val cols = rows.maxOfOrNull { it.size } ?: 0
                    if (cols == 0) continue
                    val cw = width / cols
                    val cellPaint = TextPaint(paint).apply { textSize = BASE_PT * 0.95f }
                    val line = Paint().apply { color = Color.GRAY; style = Paint.Style.STROKE; strokeWidth = 0.6f }
                    y += 4
                    for (r in rows) {
                        val layouts = r.map { StaticLayout.Builder.obtain(it, 0, it.length, cellPaint, cw - 8).setIncludePad(false).build() }
                        val rh = (layouts.maxOfOrNull { it.height } ?: 12) + 8f
                        if (y + rh > bottom) canvas = newPage()
                        layouts.forEachIndexed { i, l ->
                            val x = M + i * cw
                            canvas.drawRect(x, y, x + cw, y + rh, line)
                            canvas.save(); canvas.translate(x + 4, y + 4); l.draw(canvas); canvas.restore()
                        }
                        y += rh
                    }
                    y += 8
                }
            }
        }
        page?.let { doc.finishPage(it) }
        doc.writeTo(out)
        doc.close()
        ParaSpan.BULLET_MARGIN = savedMargin
    }

    private fun drawCentered(c: Canvas, text: String, p: TextPaint, baseline: Float) {
        val t = text.replace('\n', ' ')
        c.drawText(t, (W - p.measureText(t)) / 2, baseline, p)
    }

}
