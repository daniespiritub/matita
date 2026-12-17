// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.sheet

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import io.matita.engine.sheet.CellAlign
import io.matita.engine.sheet.CellView
import java.io.OutputStream

/**
 * A sheet as printed paper: column widths as in the file (shrunk to fit the page, never
 * below a readable size), landscape when the table is wide, the cells' bold, colours and
 * alignment, the first row repeated on every page when it is a header, and page numbers.
 */
object SheetPdf {
    private const val A4_W = 595; private const val A4_H = 842; private const val M = 36f

    fun write(title: String, cells: List<List<CellView>>, widthsChars: List<Int>, headerRow: Boolean, out: OutputStream) {
        val rows = cells.size
        val cols = widthsChars.size
        val natural = widthsChars.map { (it.coerceIn(4, 60) * 5.6f) }
        val totalNatural = natural.sum()
        val landscape = totalNatural > A4_W - 2 * M
        val pw = if (landscape) A4_H else A4_W; val ph = if (landscape) A4_W else A4_H
        val avail = pw - 2 * M
        val scale = (avail / totalNatural).coerceAtMost(1f).coerceAtLeast(0.55f)
        val widths = natural.map { it * scale }
        val fontSize = (9.5f * scale).coerceAtLeast(6f)
        val rowH = fontSize * 2f
        val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = fontSize; color = 0xFF1B1D1B.toInt() }
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = 0xFF666666.toInt() }
        val grid = Paint().apply { color = 0xFFBDBDBD.toInt(); strokeWidth = 0.5f; style = Paint.Style.STROKE }
        val fill = Paint().apply { style = Paint.Style.FILL }

        // Columns that do not fit across one page continue on further pages (like Excel's "down, then over").
        val bands = mutableListOf<IntRange>()
        var start = 0; var acc = 0f
        for (c in 0 until cols) {
            if (acc + widths[c] > avail && c > start) { bands += start until c; start = c; acc = 0f }
            acc += widths[c]
        }
        bands += start until cols

        val doc = PdfDocument()
        var pageNo = 0
        try {
            for (band in bands) {
                var r = 0
                while (r < rows) {
                    pageNo++
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, pageNo).create())
                    val c = page.canvas
                    c.drawText(title, M, M - 12, small)
                    c.drawText(pageNo.toString(), pw - M - small.measureText(pageNo.toString()), ph - M + 18, small)
                    var y = M
                    fun drawRow(row: Int) {
                        var x = M
                        for (col in band) {
                            val v = cells[row].getOrNull(col) ?: CellView("", "")
                            val w = widths[col]
                            v.fill?.let { fill.color = 0xFF000000.toInt() or it; c.drawRect(x, y, x + w, y + rowH, fill) }
                            c.drawRect(x, y, x + w, y + rowH, grid)
                            if (v.display.isNotEmpty()) {
                                text.typeface = Typeface.create(Typeface.DEFAULT, when { v.bold && v.italic -> Typeface.BOLD_ITALIC; v.bold -> Typeface.BOLD; v.italic -> Typeface.ITALIC; else -> Typeface.NORMAL })
                                text.color = if (v.isError) 0xFFB3261E.toInt() else v.textColor?.let { 0xFF000000.toInt() or it } ?: 0xFF1B1D1B.toInt()
                                val shown = TextUtils.ellipsize(v.display, text, w - 6, TextUtils.TruncateAt.END).toString()
                                val tw = text.measureText(shown)
                                val tx = when (v.align) {
                                    CellAlign.CENTER -> x + (w - tw) / 2
                                    CellAlign.RIGHT -> x + w - tw - 3
                                    CellAlign.LEFT -> x + 3
                                    CellAlign.GENERAL -> if (v.isNumber) x + w - tw - 3 else x + 3
                                }
                                c.drawText(shown, tx, y + rowH / 2 + fontSize / 3, text)
                            }
                            x += w
                        }
                        y += rowH
                    }
                    // The header row is repeated at the top of every page.
                    if (headerRow && r > 0) drawRow(0)
                    while (r < rows && y + rowH <= ph - M) { drawRow(r); r++ }
                    doc.finishPage(page)
                }
            }
            doc.writeTo(out)
        } finally { doc.close() }
    }
}
