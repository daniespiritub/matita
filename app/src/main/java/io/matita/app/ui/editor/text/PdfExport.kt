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

    /** Areas for a document that is not open in the editor (conversion to PDF), pictures included. */
    fun fromContent(c: WordContent, density: Float = 2.75f): List<Any> = c.blocks.mapNotNull { b ->
        when (b) {
            is WordBlock.Text -> RichText.toSpannable(b.paragraphs).also { sb -> addPictures(sb, b, c, density) }
            is WordBlock.Table -> b.cells
            else -> null
        }
    }

    private fun addPictures(sb: android.text.SpannableStringBuilder, b: WordBlock.Text, c: WordContent, density: Float) {
        var offset = 0
        for (p in b.paragraphs) {
            val pics = c.pictures[p.sourceIndex].orEmpty()
            var k = 0
            p.text.forEachIndexed { i, ch ->
                if (ch == io.matita.engine.word.WordSession.PICTURE) {
                    val bytes = pics.getOrNull(k++)
                    val bmp = bytes?.let { decodeSmall(it) }
                    if (bmp != null) {
                        // Shown at 96 dpi like Word's default; fitPictures() shrinks it to the page.
                        val d = android.graphics.drawable.BitmapDrawable(null, bmp).apply {
                            setBounds(0, 0, (bmp.width / 0.75f * density * 0.75f).toInt(), (bmp.height / 0.75f * density * 0.75f).toInt())
                        }
                        sb.setSpan(android.text.style.ImageSpan(d, android.text.style.ImageSpan.ALIGN_BOTTOM), offset + i, offset + i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
            }
            offset += p.text.length + 1
        }
    }

    private fun decodeSmall(bytes: ByteArray): android.graphics.Bitmap? = runCatching {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > 1600) sample *= 2
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    /**
     * Copies the editor's text on the main thread (views must not be read from another
     * thread); the copy is then laid out in the background.
     */
    fun snapshot(areas: List<Any>): List<Any> = areas.map { a ->
        if (a is CharSequence) android.text.SpannableStringBuilder(a).also { sb -> sb.getSpans(0, sb.length, FindMark::class.java).forEach { sb.removeSpan(it) } } else a
    }

    /**
     * Pictures in the editor are sized in screen pixels; on the page they must be in
     * points and never taller than the page, or a picture could never fit and pages
     * would be added forever.
     */
    private fun fitPictures(text: CharSequence, density: Float, maxW: Float, maxH: Float): CharSequence {
        if (text !is android.text.Spannable) return text
        val sb = android.text.SpannableStringBuilder(text)
        for (span in sb.getSpans(0, sb.length, android.text.style.ImageSpan::class.java)) {
            val d0 = span.drawable
            val b = d0.bounds
            if (b.width() <= 0 || b.height() <= 0) continue
            var w = b.width() / density * 0.75f // px → dp → pt
            var h = b.height() / density * 0.75f
            val k = minOf(1f, maxW / w, maxH / h)
            w *= k; h *= k
            val d = (d0.constantState?.newDrawable()?.mutate() ?: d0).apply { setBounds(0, 0, w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1)) }
            val s = sb.getSpanStart(span); val e = sb.getSpanEnd(span); val f = sb.getSpanFlags(span)
            sb.removeSpan(span)
            sb.setSpan(android.text.style.ImageSpan(d, android.text.style.ImageSpan.ALIGN_BOTTOM), s, e, f)
        }
        return sb
    }

    fun write(areas: List<Any>, header: String, footer: String, pageNumbers: Boolean, out: OutputStream, density: Float = 2.75f) {
        val savedMargin = ParaSpan.BULLET_MARGIN
        ParaSpan.BULLET_MARGIN = 16
        try { writePages(areas, header, footer, pageNumbers, out, density) } finally { ParaSpan.BULLET_MARGIN = savedMargin }
    }

    private fun writePages(areas: List<Any>, header: String, footer: String, pageNumbers: Boolean, out: OutputStream, density: Float) {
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
                    val text = fitPictures(area, density, width.toFloat(), (bottom - M) * 0.95f)
                    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                        .setLineSpacing(0f, 1.15f).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
                    var line = 0
                    while (line < layout.lineCount) {
                        val avail = bottom - y
                        // how many lines fit on this page
                        var last = line
                        while (last < layout.lineCount && layout.getLineBottom(last) - layout.getLineTop(line) <= avail) last++
                        if (last == line) {
                            // On a fresh page a line that still does not fit is drawn anyway (clipped): never loop.
                            if (y <= M) last = line + 1 else { canvas = newPage(); continue }
                        }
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
        try { doc.writeTo(out) } finally { doc.close() }
    }

    private fun drawCentered(c: Canvas, text: String, p: TextPaint, baseline: Float) {
        val t = text.replace('\n', ' ')
        c.drawText(t, (W - p.measureText(t)) / 2, baseline, p)
    }

}
