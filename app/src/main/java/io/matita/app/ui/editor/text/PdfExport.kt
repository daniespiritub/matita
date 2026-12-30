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
 * Lays out a text document on pages of its own size and margins (A4 when unknown) with Android's
 * own text engine, paragraph by paragraph. The result follows this app's layout, not Microsoft
 * Word's: line breaks and pagination can differ from the original (the UI says so).
 */
object PdfExport {
    /** Page size and margins in points: width, height, top, right, bottom, left. */
    class Page(val w: Int, val h: Int, val top: Float, val right: Float, val bottom: Float, val left: Float,
               /** Text columns and the space between them (points). */
               val columns: Int = 1, val gap: Float = 36f)
    private val A4 = Page(595, 842, 56f, 56f, 56f, 56f)

    /** Where an index goes: drawn with the headings that follow and the pages they land on. */
    class TocArea(val title: String, val levels: Int = 3)

    /** A heading as laid out: level, text and page. */
    private class Placed(val level: Int, val text: String, val page: Int)

    /** The document's page (twips from the file), within sensible limits; A4 with 2 cm margins otherwise. */
    fun page(size: IntArray?, margins: IntArray?, columns: Int = 1, gapTwips: Int = 720): Page {
        val w = size?.getOrNull(0)?.div(20)?.takeIf { it in 144..2000 } ?: A4.w
        val h = size?.getOrNull(1)?.div(20)?.takeIf { it in 144..2000 } ?: A4.h
        fun m(i: Int, max: Int) = margins?.getOrNull(i)?.let { kotlin.math.abs(it) / 20f }?.coerceIn(18f, max / 3f) ?: 56f
        return Page(w, h, m(0, h), m(1, w), m(2, h), m(3, w), columns.coerceIn(1, 4), (gapTwips / 20f).coerceIn(0f, 120f))
    }

    /** Areas for a document that is not open in the editor (conversion to PDF), pictures included. */
    fun fromContent(c: WordContent, density: Float = 2.75f, tocTitle: String = "Contents"): List<Any> = c.blocks.mapNotNull { b ->
        when (b) {
            is WordBlock.Text -> RichText.toSpannable(b.paragraphs).also { sb -> addPictures(sb, b, c, density) }
            is WordBlock.Table -> b.cells
            is WordBlock.Opaque -> if (b.isToc) TocArea(b.tocTitle ?: tocTitle) else null
        }
    }.also { areas -> RichText.renumber(areas.filterIsInstance<Spanned>()) } // numbered lists show their numbers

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
        if (a is CharSequence) android.text.SpannableStringBuilder(a).also { sb -> sb.getSpans(0, sb.length, FindMark::class.java).forEach { sb.removeSpan(it) }; sb.getSpans(0, sb.length, ReadInkSpan::class.java).forEach { sb.removeSpan(it) }
            // Printed as the final text: no comment or change marks.
            sb.getSpans(0, sb.length, CommentMarkSpan::class.java).forEach { sb.removeSpan(it) }
            sb.getSpans(0, sb.length, RevisionMarkSpan::class.java).forEach { sb.removeSpan(it) } } else a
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

    fun write(areas: List<Any>, header: String, footer: String, pageNumbers: Boolean, out: OutputStream, density: Float = 2.75f, page: Page? = null) {
        val savedMargin = ParaSpan.BULLET_MARGIN; val savedPx = ParaSpan.PX_PER_PT; val savedInk = ParaSpan.INK
        ParaSpan.INK = null
        // Paragraph spacing is laid out here, paragraph by paragraph, not by the spans.
        ParaSpan.BULLET_MARGIN = 16; ParaSpan.PX_PER_PT = 0f
        try {
            // An index needs the pages its headings land on: laid out once to find them (the index
            // already in its place, so it takes the same room), then for real.
            val placed = if (areas.any { it is TocArea }) writePages(areas, header, footer, pageNumbers, null, density, page ?: A4, null) else null
            writePages(areas, header, footer, pageNumbers, out, density, page ?: A4, placed)
        } finally { ParaSpan.BULLET_MARGIN = savedMargin; ParaSpan.PX_PER_PT = savedPx; ParaSpan.INK = savedInk }
    }

    /** Space after a paragraph, in points: headings and text breathe, list items stay together. */
    private fun spaceAfter(p: ParaSpan?): Float = when {
        p?.spaceAfter != null -> p.spaceAfter.coerceAtMost(36f)
        p == null -> 6f
        p.heading > 0 -> 6f
        p.list -> 2f
        else -> 6f
    }
    private fun spaceBefore(p: ParaSpan?): Float = p?.spaceBefore?.coerceAtMost(36f) ?: if (p != null && p.heading > 0) 10f else 0f

    private fun writePages(areas: List<Any>, header: String, footer: String, pageNumbers: Boolean, out: OutputStream?, density: Float, pg: Page,
                           placed: List<Placed>?): List<Placed> {
        val found = ArrayList<Placed>()
        val doc = PdfDocument()
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = BASE_PT }
        val small = TextPaint(paint).apply { textSize = 8.5f; color = Color.DKGRAY }
        val full = (pg.w - pg.left - pg.right).toInt().coerceAtLeast(72)
        // Columns: the text fills the first one down the page, then the next, as in Word.
        val cols = pg.columns.coerceIn(1, 4).let { n -> if ((full - pg.gap * (n - 1)) / n < 72) 1 else n }
        val width = if (cols == 1) full else ((full - pg.gap * (cols - 1)) / cols).toInt()
        var col = 0
        fun x0() = pg.left + col * (width + pg.gap)
        val top = pg.top
        val bottom = pg.h - pg.bottom
        // The header may take several lines: it is laid out once, above the text.
        val headerLayout = header.takeIf { it.isNotBlank() }?.let {
            StaticLayout.Builder.obtain(it, 0, it.length, small, full).setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(3)
                .setEllipsize(android.text.TextUtils.TruncateAt.END).setIncludePad(false).build()
        }
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f

        fun newPage(): Canvas {
            page?.let { doc.finishPage(it) }
            pageNo++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(pg.w, pg.h, pageNo).create())
            page = p
            val c = p.canvas
            headerLayout?.let { l ->
                c.save(); c.translate(pg.left, (top - 10 - l.height).coerceAtLeast(8f)); l.draw(c); c.restore()
            }
            val foot = listOfNotNull(footer.ifBlank { null }, if (pageNumbers) pageNo.toString() else null).joinToString("   ")
            if (foot.isNotEmpty()) drawCentered(c, foot, small, (bottom + 18).coerceAtMost(pg.h - 8f), pg.w)
            y = top
            col = 0
            return c
        }
        var canvas = newPage()
        /** The next column of this page, or a new page after the last one. */
        fun nextColumn(): Canvas {
            if (col < cols - 1) { col++; y = top; return canvas }
            return newPage()
        }

        /** Draws [layout] from the current position, continuing on new pages; returns nothing. */
        fun flow(layout: StaticLayout) {
            var line = 0
            while (line < layout.lineCount) {
                val avail = bottom - y
                var last = line
                while (last < layout.lineCount && layout.getLineBottom(last) - layout.getLineTop(line) <= avail) last++
                if (last == line) {
                    // On a fresh page a line that still does not fit is drawn anyway (clipped): never loop.
                    if (y <= top) last = line + 1 else { canvas = nextColumn(); continue }
                }
                val t = layout.getLineTop(line).toFloat()
                val h = layout.getLineBottom(last - 1) - t
                canvas.save()
                canvas.translate(x0(), y - t)
                canvas.clipRect(0f, t, width.toFloat(), t + h)
                layout.draw(canvas)
                canvas.restore()
                y += h
                line = last
                if (line < layout.lineCount) canvas = nextColumn()
            }
        }

        for (area in areas) {
            when (area) {
                is CharSequence -> {
                    val text = fitPictures(area, density, width.toFloat(), (bottom - top) * 0.95f)
                    // One paragraph at a time: its own alignment (justified too), space after it, and
                    // a heading never left alone at the bottom of a page.
                    var start = 0
                    while (start <= text.length) {
                        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
                        val para = text.subSequence(start, end)
                        val ps = (text as? Spanned)?.let { RichText.paraAt(it, start, end) }
                        if (y > top) y += spaceBefore(ps)
                        val builder = StaticLayout.Builder.obtain(para, 0, para.length, paint, width)
                            .setLineSpacing(0f, 1.15f).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false)
                        if (ps?.align == io.matita.engine.word.Align.JUSTIFY && android.os.Build.VERSION.SDK_INT >= 26)
                            builder.setJustificationMode(android.text.Layout.JUSTIFICATION_MODE_INTER_WORD)
                        val layout = builder.build()
                        if (ps != null && ps.heading > 0 && y > top && y + layout.height + BASE_PT * 2.5f > bottom) canvas = nextColumn()
                        if (ps != null && ps.heading in 1..3 && !ps.styleId.equals("title", ignoreCase = true)) {
                            val t = para.toString().replace(io.matita.engine.word.WordSession.PICTURE.toString(), "").trim()
                            if (t.isNotEmpty()) found += Placed(ps.heading, t, pageNo)
                        }
                        flow(layout)
                        y += spaceAfter(ps)
                        start = end + 1
                    }
                }
                is TocArea -> {
                    // The headings after this index, with the page each one is on (the second pass
                    // knows them; the first one leaves room for the same lines).
                    val list = (placed ?: estimateToc(areas, area)).filter { it.level <= area.levels }
                    val titlePaint = TextPaint(paint).apply { textSize = BASE_PT * 1.45f; isFakeBoldText = true; color = 0xFF202124.toInt() }
                    if (y > top) y += 10f
                    if (y + titlePaint.textSize * 2.2f > bottom) canvas = nextColumn()
                    y += titlePaint.textSize * 1.1f
                    canvas.drawText(area.title, x0(), y, titlePaint)
                    y += titlePaint.textSize * 0.7f
                    val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF80868B.toInt() }
                    for (e in list) {
                        val major = e.level <= 1
                        val p = TextPaint(paint).apply { textSize = BASE_PT * (if (major) 1f else 0.95f); isFakeBoldText = major; color = if (major) 0xFF202124.toInt() else 0xFF3C4043.toInt() }
                        val lineH = p.textSize * (if (major) 1.9f else 1.6f)
                        if (y + lineH > bottom) canvas = nextColumn()
                        val base = y + lineH * 0.68f
                        val indent = (e.level - 1).coerceIn(0, 5) * 14f
                        val num = e.page.toString()
                        val nw = p.measureText(num)
                        val shown = android.text.TextUtils.ellipsize(e.text, p, (width - indent - nw - 24f).coerceAtLeast(20f), android.text.TextUtils.TruncateAt.END).toString()
                        canvas.drawText(shown, x0() + indent, base, p)
                        canvas.drawText(num, x0() + width - nw, base, p)
                        var x = kotlin.math.ceil((indent + p.measureText(shown) + 6f) / 4f) * 4f
                        while (x <= width - nw - 6f) { canvas.drawCircle(x0() + x, base - 0.8f, 0.55f, dot); x += 4f }
                        y += lineH
                    }
                    y += 12f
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
                        val layouts = r.map { StaticLayout.Builder.obtain(it, 0, it.length, cellPaint, (cw - 8).coerceAtLeast(8)).setIncludePad(false).build() }
                        val rh = (layouts.maxOfOrNull { it.height } ?: 12) + 8f
                        if (y + rh > bottom && y > top && rh <= bottom - top) canvas = nextColumn()
                        // A row taller than a page continues on the next one instead of running off the bottom.
                        var done = 0f
                        while (done < rh) {
                            val slice = minOf(rh - done, bottom - y)
                            layouts.forEachIndexed { i, l ->
                                val x = x0() + i * cw
                                canvas.drawRect(x, y, x + cw, y + slice, line)
                                canvas.save(); canvas.clipRect(x, y, x + cw, y + slice); canvas.translate(x + 4, y + 4 - done); l.draw(canvas); canvas.restore()
                            }
                            y += slice; done += slice
                            if (done < rh) canvas = nextColumn()
                        }
                    }
                    y += 8
                }
            }
        }
        page?.let { doc.finishPage(it) }
        try { if (out != null) doc.writeTo(out) } finally { doc.close() }
        return found
    }

    /** Before the pages are known: the headings with a placeholder page, so the index takes its room. */
    private fun estimateToc(areas: List<Any>, toc: TocArea): List<Placed> = areas.filterIsInstance<Spanned>().flatMap { t ->
        val out = ArrayList<Placed>()
        var start = 0
        while (start <= t.length) {
            val end = t.indexOf('\n', start).let { if (it < 0) t.length else it }
            val ps = RichText.paraAt(t, start, end)
            if (ps != null && ps.heading in 1..toc.levels && !ps.styleId.equals("title", ignoreCase = true)) {
                val s = t.subSequence(start, end).toString().trim()
                if (s.isNotEmpty()) out += Placed(ps.heading, s, 99)
            }
            if (end >= t.length) break
            start = end + 1
        }
        out
    }

    private fun drawCentered(c: Canvas, text: String, p: TextPaint, baseline: Float, pageW: Int) {
        val t = android.text.TextUtils.ellipsize(text.replace('\n', ' '), p, pageW - 40f, android.text.TextUtils.TruncateAt.END).toString()
        c.drawText(t, (pageW - p.measureText(t)) / 2, baseline, p)
    }

}
