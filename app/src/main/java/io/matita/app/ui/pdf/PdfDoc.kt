// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import io.matita.app.data.DocRef
import io.matita.app.data.DocumentIO
import io.matita.pdf.PdfGlyph
import io.matita.pdf.PdfMark
import io.matita.pdf.PdfRect
import io.matita.pdf.PdfTools
import java.io.Closeable
import java.io.File

class NeedsPasswordException : Exception()

/** Geometry of a page as stored in the PDF (needed to map taps to PDF coordinates). */
data class PageGeom(val x: Float, val y: Float, val w: Float, val h: Float, val rotation: Int)

/**
 * Read-only rendering handle. Encrypted PDFs are decrypted with the user's
 * password into a private temp file that is deleted on [close].
 */
class PdfDoc private constructor(
    private val pfd: ParcelFileDescriptor,
    private val tempPlain: File?,
    val geometry: List<PageGeom>,
    /** Highlights and notes per page, drawn over the rendered page. */
    private val marks: List<List<PdfMark>> = emptyList(),
    /** Reads the text characters of a page (with their boxes) on demand. */
    private val loadGlyphs: (Int) -> List<PdfGlyph> = { emptyList() },
    /** Links per page (web addresses and jumps inside the document). */
    private val links: List<List<io.matita.pdf.PdfLink>> = emptyList(),
    /** The document's table of contents, if it has one. */
    val outline: List<io.matita.pdf.OutlineItem> = emptyList(),
) : Closeable {
    private val renderer = PdfRenderer(pfd)
    val pageCount: Int get() = renderer.pageCount
    /** Rendered pages, bounded by memory (a zoomed page can weigh tens of MB), not by count. */
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 5).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    /** The PDF actually rendered (decrypted copy when the source has a password). */
    val plainFile: File? get() = tempPlain

    /** Displayed size ratio (height / width) of a page, rotation applied. */
    fun ratio(i: Int): Float = geometry.getOrNull(i)?.let { g -> if (g.rotation % 180 == 0) g.h / g.w else g.w / g.h } ?: 1.414f

    /** Set once the document is closed: a page still being drawn for a screen that just left must not touch it. */
    @Volatile private var closed = false

    @Synchronized
    fun render(i: Int, widthPx: Int): Bitmap {
        val key = "$i/$widthPx"
        cache.get(key)?.let { if (!it.isRecycled) return it }
        if (closed) throw kotlinx.coroutines.CancellationException("document closed")
        renderer.openPage(i).use { p ->
            // Never more than ~8 megapixels per page (32 MB): sharp enough at full zoom on a phone,
            // small enough that several pages fit in memory on modest devices.
            var w = widthPx.coerceIn(1, 3000)
            var h = (w * p.height / p.width.toFloat()).toInt().coerceAtLeast(1)
            val maxPx = MAX_PIXELS
            if (w.toLong() * h > maxPx) { val k = kotlin.math.sqrt(maxPx.toDouble() / (w.toLong() * h)); w = (w * k).toInt().coerceAtLeast(1); h = (h * k).toInt().coerceAtLeast(1) }
            val bmp = try { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) } catch (e: OutOfMemoryError) {
                // Free what we can and try once more at half the size rather than closing the app.
                cache.evictAll(); Bitmap.createBitmap((w / 2).coerceAtLeast(1), (h / 2).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            }
            bmp.eraseColor(Color.WHITE)
            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            drawMarks(i, bmp)
            cache.put(key, bmp)
            return bmp
        }
    }

    /** A new picture of a page with its highlights painted in, as the reader sees it (for export). */
    fun renderWithMarks(i: Int, widthPx: Int): Bitmap {
        val base = render(i, widthPx)
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        val c = android.graphics.Canvas(out)
        val p = android.graphics.Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.MULTIPLY) }
        for (m in highlights(i)) {
            p.color = 0xFF000000.toInt() or m.rgb
            if (m.style == io.matita.pdf.MarkStyle.INK) {
                val pen = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF000000.toInt() or m.rgb; style = android.graphics.Paint.Style.STROKE
                    strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
                    val g = geometry.getOrNull(i); val wPt = g?.let { if (((it.rotation % 360) + 360) % 360 % 180 == 0) it.w else it.h } ?: 595f
                    strokeWidth = io.matita.pdf.INK_WIDTH_PT * out.width / wPt
                }
                val path = android.graphics.Path()
                m.rects.forEachIndexed { k, r -> val f = displayBox(i, r); if (k == 0) path.moveTo(f.left * out.width, f.top * out.height) else path.lineTo(f.left * out.width, f.top * out.height) }
                c.drawPath(path, pen)
                continue
            }
            if (m.style.isShape || m.style.isPlaced) {
                // Shapes, corrector, form marks and stamps: drawn exactly as the viewer shows them.
                androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr,
                    androidx.compose.ui.graphics.Canvas(c), androidx.compose.ui.geometry.Size(out.width.toFloat(), out.height.toFloat())) {
                    drawShapeMark(this, this@PdfDoc, i, m.rects, androidx.compose.ui.graphics.Color(0xFF000000.toInt() or m.rgb), m.style, m.text)
                }
                continue
            }
            for (r in m.rects) {
                val f = displayBox(i, r)
                val rect = android.graphics.RectF(f.left * out.width, f.top * out.height, f.right * out.width, f.bottom * out.height)
                when (m.style) {
                    io.matita.pdf.MarkStyle.HIGHLIGHT -> c.drawRect(rect, p)
                    io.matita.pdf.MarkStyle.UNDERLINE -> c.drawRect(rect.left, rect.bottom - rect.height() * 0.1f, rect.right, rect.bottom, p)
                    io.matita.pdf.MarkStyle.STRIKE -> c.drawRect(rect.left, rect.centerY() - rect.height() * 0.05f, rect.right, rect.centerY() + rect.height() * 0.05f, p)
                    else -> {}
                }
            }
        }
        return out
    }

    /** Maps a point given as fractions (0–1) of the displayed page to PDF user space. */
    fun toPdf(page: Int, u: Float, v: Float): Pair<Float, Float> {
        val g = geometry[page]
        val (xn, ytn) = when (((g.rotation % 360) + 360) % 360) {
            90 -> v to 1 - u
            180 -> (1 - u) to (1 - v)
            270 -> (1 - v) to u
            else -> u to v
        }
        return (g.x + xn * g.w) to (g.y + (1 - ytn) * g.h)
    }

    fun toPdfRect(page: Int, u1: Float, v1: Float, u2: Float, v2: Float): PdfRect {
        val (ax, ay) = toPdf(page, u1, v1); val (bx, by) = toPdf(page, u2, v2)
        return PdfRect(minOf(ax, bx), minOf(ay, by), kotlin.math.abs(bx - ax), kotlin.math.abs(by - ay))
    }

    /** Maps a PDF user-space point to fractions (0–1) of the displayed page; inverse of [toPdf]. */
    fun fromPdf(page: Int, x: Float, y: Float): Pair<Float, Float> {
        val g = geometry[page]
        val xn = (x - g.x) / g.w; val ytn = 1 - (y - g.y) / g.h
        return when (((g.rotation % 360) + 360) % 360) {
            90 -> (1 - ytn) to xn
            180 -> (1 - xn) to (1 - ytn)
            270 -> ytn to (1 - xn)
            else -> xn to ytn
        }
    }

    /** The link under a point of the displayed page (fractions 0–1), if any. */
    fun linkAt(page: Int, u: Float, v: Float): io.matita.pdf.PdfLink? {
        // The link that really contains the point wins; otherwise the closest one within a finger's width.
        val all = links.getOrNull(page).orEmpty().map { it to displayBox(page, it.rect) }
        all.firstOrNull { (_, f) -> u in f.left..f.right && v in f.top..f.bottom }?.let { return it.first }
        return all.map { (l, f) -> l to maxOf(f.left - u, 0f, u - f.right) + maxOf(f.top - v, 0f, v - f.bottom) }
            .filter { it.second < 0.012f }.minByOrNull { it.second }?.first
    }

    /** The sticky note under a point, if any. */
    fun noteAt(page: Int, u: Float, v: Float): PdfMark? =
        marks.getOrNull(page).orEmpty().filter { it.kind == PdfMark.Kind.NOTE }.firstOrNull { m ->
            m.rects.any { r -> displayBox(page, r).let { f -> u in f.left - 0.03f..f.right + 0.03f && v in f.top - 0.03f..f.bottom + 0.03f } }
        }

    /** Every annotation with text (comments, notes on highlights), for the comments list. */
    fun comments(): List<Pair<Int, PdfMark>> = marks.flatMapIndexed { p, list -> list.filter { !it.text.isNullOrBlank() }.map { p to it } }

    /** Saved highlights of a page, in PDF user space. */
    fun highlights(page: Int): List<PdfMark> = marks.getOrNull(page).orEmpty().filter { it.kind == PdfMark.Kind.HIGHLIGHT }

    /** A PDF rectangle as fractions (0–1) of the displayed page. */
    fun displayBox(page: Int, r: PdfRect): android.graphics.RectF {
        val (u1, v1) = fromPdf(page, r.x, r.y); val (u2, v2) = fromPdf(page, r.x + r.w, r.y + r.h)
        return android.graphics.RectF(minOf(u1, u2), minOf(v1, v2), maxOf(u1, u2), maxOf(v1, v2))
    }

    private class PageText(val glyphs: List<PdfGlyph>, val boxes: List<android.graphics.RectF>)
    private val texts = java.util.concurrent.ConcurrentHashMap<Int, PageText>()

    /** Loads the page's text so highlighting can follow it. Call off the main thread. */
    fun loadText(page: Int) {
        if (texts.containsKey(page)) return
        val g = runCatching { loadGlyphs(page) }.getOrDefault(emptyList())
        texts[page] = PageText(g, g.map { displayBox(page, it.rect) })
    }

    /**
     * Highlighting like a marker: the text between where the finger started and
     * where it is now, in reading order, snapped to whole words, one rectangle
     * per line. Null when the page has no text there (scans, images): the
     * caller then falls back to a plain rectangle.
     */
    /** The text a selection covers (words separated by spaces, lines by line breaks). */
    fun selectedText(page: Int, u1: Float, v1: Float, u2: Float, v2: Float): String? {
        val t = texts[page]?.takeIf { it.glyphs.isNotEmpty() } ?: return null
        val r = glyphRange(t, u1, v1, u2, v2) ?: return null
        val g = t.glyphs
        val sb = StringBuilder()
        for (k in r) {
            if (k > r.first) sb.append(if (g[k].line != g[k - 1].line) "\n" else if (g[k].word != g[k - 1].word) " " else "")
            sb.append(g[k].text)
        }
        return sb.toString()
    }

    /**
     * Where [query] appears on a page (accents and capitals ignored), one list of
     * line rectangles per occurrence. Needs [loadText] first.
     */
    fun find(page: Int, query: String): List<List<PdfRect>> {
        val t = texts[page]?.takeIf { it.glyphs.isNotEmpty() } ?: return emptyList()
        val q = fold(query).replace(Regex("\\s+"), " ").trim()
        if (q.isEmpty()) return emptyList()
        // The page as one string (a space between words), remembering which glyph each character came from.
        val sb = StringBuilder(); val owner = ArrayList<Int>()
        t.glyphs.forEachIndexed { k, gl ->
            if (k > 0 && (gl.word != t.glyphs[k - 1].word || gl.line != t.glyphs[k - 1].line)) { sb.append(' '); owner.add(k) }
            val f = fold(gl.text)
            sb.append(f); repeat(f.length) { owner.add(k) }
        }
        val text = sb.toString()
        val out = mutableListOf<List<PdfRect>>()
        var at = text.indexOf(q)
        while (at >= 0) {
            val ks = (at until at + q.length).map { owner[it] }.distinct()
            out += ks.map { t.glyphs[it] }.groupBy { it.line }.values.map { line ->
                val x1 = line.minOf { it.rect.x }; val y1 = line.minOf { it.rect.y }
                PdfRect(x1, y1, line.maxOf { it.rect.x + it.rect.w } - x1, line.maxOf { it.rect.y + it.rect.h } - y1)
            }
            at = text.indexOf(q, at + q.length)
        }
        return out
    }

    private fun fold(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

    private fun glyphRange(t: PageText, u1: Float, v1: Float, u2: Float, v2: Float): IntRange? {
        fun nearest(u: Float, v: Float): Pair<Int, Float> {
            var best = -1; var bestD = Float.MAX_VALUE
            t.boxes.forEachIndexed { k, b ->
                val dx = maxOf(b.left - u, 0f, u - b.right)
                val dy = maxOf(b.top - v, 0f, v - b.bottom)
                val d = dx * dx + 4 * dy * dy
                if (d < bestD) { bestD = d; best = k }
            }
            return best to kotlin.math.sqrt(bestD)
        }
        val (a, da) = nearest(u1, v1)
        if (a < 0 || da > 0.05f) return null
        val (b, _) = nearest(u2, v2)
        var lo = minOf(a, b); var hi = maxOf(a, b)
        val g = t.glyphs
        while (lo > 0 && g[lo - 1].word == g[lo].word) lo--
        while (hi < g.size - 1 && g[hi + 1].word == g[hi].word) hi++
        return lo..hi
    }

    fun textSelection(page: Int, u1: Float, v1: Float, u2: Float, v2: Float): List<PdfRect>? {
        val t = texts[page]?.takeIf { it.glyphs.isNotEmpty() } ?: return null
        fun nearest(u: Float, v: Float): Pair<Int, Float> {
            var best = -1; var bestD = Float.MAX_VALUE
            t.boxes.forEachIndexed { k, b ->
                val dx = maxOf(b.left - u, 0f, u - b.right)
                val dy = maxOf(b.top - v, 0f, v - b.bottom)
                val d = dx * dx + 4 * dy * dy // prefer the line under the finger
                if (d < bestD) { bestD = d; best = k }
            }
            return best to kotlin.math.sqrt(bestD)
        }
        val r = glyphRange(t, u1, v1, u2, v2) ?: return null // started away from any text
        val g = t.glyphs
        return g.subList(r.first, r.last + 1).groupBy { it.line }.values.map { line ->
            val x1 = line.minOf { it.rect.x }; val y1 = line.minOf { it.rect.y }
            val x2 = line.maxOf { it.rect.x + it.rect.w }; val y2 = line.maxOf { it.rect.y + it.rect.h }
            PdfRect(x1, y1, x2 - x1, y2 - y1)
        }
    }

    /**
     * Paints highlights like a marker (multiplied, so the text stays dark) and
     * sticky notes as small yellow squares. Android's renderer skips both.
     */
    private fun drawMarks(i: Int, bmp: Bitmap) {
        // Highlights are drawn by the viewer on top (so they can be erased before saving); notes go into the bitmap.
        val list = marks.getOrNull(i).orEmpty().filter { it.kind == PdfMark.Kind.NOTE }
        if (list.isEmpty()) return
        val canvas = android.graphics.Canvas(bmp)
        val marker = android.graphics.Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.MULTIPLY) }
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val edge = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; color = 0xFF8D6E00.toInt(); strokeWidth = bmp.width / 400f }
        for (m in list) for (r in m.rects) {
            val f = displayBox(i, r)
            val box = android.graphics.RectF(f.left * bmp.width, f.top * bmp.height, f.right * bmp.width, f.bottom * bmp.height)
            when (m.kind) {
                PdfMark.Kind.HIGHLIGHT -> { marker.color = 0xFF000000.toInt() or m.rgb; canvas.drawRect(box, marker) }
                PdfMark.Kind.NOTE -> {
                    val s = maxOf(box.width(), box.height(), bmp.width / 30f); val note = android.graphics.RectF(box.left, box.top, box.left + s, box.top + s)
                    fill.color = 0xFF000000.toInt() or m.rgb; canvas.drawRoundRect(note, s / 6, s / 6, fill); canvas.drawRoundRect(note, s / 6, s / 6, edge)
                }
            }
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        runCatching { renderer.close() }
        runCatching { pfd.close() }
        tempPlain?.delete()
        cache.evictAll()
    }

    companion object {
        private const val MAX_PIXELS = 8_000_000L

        /** @throws NeedsPasswordException when the file is encrypted and no (or a wrong) password is given. */
        fun open(io: DocumentIO, ref: DocRef, password: String?): PdfDoc {
            var marks: List<List<PdfMark>> = emptyList()
            var links: List<List<io.matita.pdf.PdfLink>> = emptyList()
            var outline: List<io.matita.pdf.OutlineItem> = emptyList()
            var encrypted = false
            val glyphs: (Int) -> List<PdfGlyph> = { page -> PdfTools.glyphs(io.open(ref), password, page) }
            // The file is read once for everything the viewer needs (big PDFs used to be parsed several times).
            val geometry = runCatching {
                PdfTools.load(io.open(ref), password).use { d ->
                    encrypted = d.isEncrypted
                    marks = d.pages.map { PdfTools.marks(it) }
                    links = d.pages.map { runCatching { PdfTools.links(d, it) }.getOrDefault(emptyList()) }
                    outline = PdfTools.outline(d)
                    d.pages.map { p -> val b = p.cropBox; PageGeom(b.lowerLeftX, b.lowerLeftY, b.width, b.height, p.rotation) }
                }
            }.getOrElse { if (it is io.matita.pdf.WrongPasswordException) throw NeedsPasswordException() else throw it }
            if (encrypted) {
                val tmp = io.tempFile("pdf")
                tmp.outputStream().use { out -> PdfTools.unlock(io.open(ref), password ?: "", out) }
                return PdfDoc(ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY), tmp, geometry, marks, glyphs, links, outline)
            }
            val file = io.fileOf(ref)
            val pfd = if (file != null) ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            else runCatching { io.contextResolver().openFileDescriptor(Uri.parse(ref.uri), "r") }.getOrNull()
            // Some providers give non-seekable streams: fall back to a private copy.
            if (pfd != null && runCatching { android.system.Os.lseek(pfd.fileDescriptor, 0, android.system.OsConstants.SEEK_SET) }.isSuccess) return PdfDoc(pfd, null, geometry, marks, glyphs, links, outline)
            pfd?.close()
            val tmp = io.tempFile("pdf")
            io.open(ref).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            return PdfDoc(ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY), tmp, geometry, marks, glyphs, links, outline)
        }
    }
}
