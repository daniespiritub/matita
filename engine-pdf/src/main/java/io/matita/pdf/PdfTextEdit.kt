// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.pdf

import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.IdentityHashMap

/**
 * One line of text as it sits on the page, in page space (points from the bottom-left corner),
 * with how it looks: size, colour, weight, slant and kind of letter.
 */
data class PdfTextLine(
    val index: Int, val text: String, val rect: PdfRect,
    val sizePt: Float, val rgb: Int, val bold: Boolean, val italic: Boolean, val serif: Boolean, val mono: Boolean,
)

/** A stretch of a line written the same way. */
data class PdfRun(val text: String, val sizePt: Float, val bold: Boolean, val italic: Boolean, val rgb: Int)

/** One line as laid out: where it starts and ends, its baseline (from the top of the page) and its runs. */
data class PdfLayoutLine(val x0: Float, val x1: Float, val top: Float, val sizePt: Float, val runs: List<PdfRun>) {
    val text: String get() = runs.joinToString("") { it.text }
}

/** A page's lines in reading order, with the page's size (points). */
data class PdfLayoutPage(val width: Float, val height: Float, val lines: List<PdfLayoutLine>)

/** What a replacement did: [removed] is false when the old text could only be covered, not taken out of the file. */
data class PdfReplaceResult(val removed: Boolean)

/**
 * Editing the words already printed in a PDF, line by line: the old text is taken out of the
 * page's drawing instructions (so it can no longer be copied or found) and the new text is
 * written in the same place, size, colour and style.
 */
object PdfTextEdit {

    private class Glyph(val tp: TextPosition, val op: Int, val rgb: Int)
    private class Line(val glyphs: List<Glyph>)

    /** Reads the page's lines, remembering which drawing instruction printed each letter. */
    private class Reader : PDFTextStripper() {
        val info = IdentityHashMap<TextPosition, Glyph>()
        val opGlyphs = HashMap<Int, Int>()
        val lines = ArrayList<Line>()
        private var current = ArrayList<Glyph>()
        private var op = -1
        private var depth = 0

        init {
            // The text reader does not follow colours by itself: taught to, so the new words keep theirs.
            addOperator(com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingColorSpace())
            addOperator(com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingColor())
            addOperator(com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingColorN())
            addOperator(com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingDeviceRGBColor())
            addOperator(com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingDeviceGrayColor())
            addOperator(com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingDeviceCMYKColor())
        }

        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            if (depth == 0) op++
            super.processOperator(operator, operands)
        }

        override fun showForm(form: PDFormXObject) {
            depth++
            try { super.showForm(form) } finally { depth-- }
        }

        override fun processTextPosition(text: TextPosition) {
            val rgb = runCatching { graphicsState.nonStrokingColor.toRGB() }.getOrDefault(0)
            // Text inside a form (a stamp, a logo) is not ours to take out: marked so.
            val g = Glyph(text, if (depth == 0) op else -1, rgb)
            info[text] = g
            if (g.op >= 0) opGlyphs[g.op] = (opGlyphs[g.op] ?: 0) + 1
            super.processTextPosition(text)
        }

        override fun writeString(text: String, positions: MutableList<TextPosition>) {
            for (tp in positions) info[tp]?.let { current += it }
        }
        override fun writeWordSeparator() {}
        override fun writeLineSeparator() = flush()
        override fun writeParagraphEnd() = flush()
        override fun endPage(page: com.tom_roush.pdfbox.pdmodel.PDPage?) { flush(); super.endPage(page) }
        private fun flush() { if (current.isNotEmpty()) { lines += Line(current); current = ArrayList() } }
    }

    private fun read(d: PDDocument, page: Int): Reader {
        val r = Reader()
        r.sortByPosition = true
        r.startPage = page + 1; r.endPage = page + 1
        r.getText(d)
        return r
    }

    /** Horizontal text only: turned or slanted lines are left alone (they cannot be rewritten in place reliably). */
    private fun upright(g: Glyph): Boolean {
        val m = g.tp.textMatrix
        return m.getValue(0, 0) > 0f && kotlin.math.abs(m.getValue(0, 1)) < 0.01f * m.getValue(0, 0)
    }

    private fun describe(d: PDDocument, page: Int, index: Int, l: Line): PdfTextLine? {
        if (l.glyphs.isEmpty() || !l.glyphs.all(::upright)) return null
        val crop = d.getPage(page).cropBox
        val text = buildString {
            var lastEnd = Float.NaN
            for (g in l.glyphs) {
                val x = g.tp.textMatrix.translateX
                // A gap wider than a third of a letter is a space the file did not write.
                if (!lastEnd.isNaN() && x - lastEnd > g.tp.fontSizeInPt * 0.25f && !endsWith(" ")) append(' ')
                append(g.tp.unicode ?: "")
                lastEnd = x + g.tp.widthDirAdj
            }
        }.trim()
        if (text.isEmpty()) return null
        val first = l.glyphs.first().tp
        val size = l.glyphs.map { it.tp.fontSizeInPt }.sortedBy { it }.let { it[it.size / 2] }.takeIf { it > 0f } ?: return null
        val x0 = l.glyphs.minOf { it.tp.textMatrix.translateX }
        val x1 = l.glyphs.maxOf { it.tp.textMatrix.translateX + it.tp.widthDirAdj }
        val base = first.textMatrix.translateY
        val name = (first.font?.name ?: "").lowercase()
        val rgb = l.glyphs.groupingBy { it.rgb }.eachCount().maxByOrNull { it.value }?.key ?: 0
        return PdfTextLine(
            index, text,
            PdfRect(x0 + crop.lowerLeftX, base - size * 0.25f + crop.lowerLeftY, x1 - x0, size * 1.2f),
            size, rgb and 0xFFFFFF,
            bold = listOf("bold", "black", "heavy", "semibold", "demi").any { it in name } || (first.font?.fontDescriptor?.isForceBold == true),
            italic = listOf("italic", "oblique").any { it in name } || (first.font?.fontDescriptor?.isItalic == true),
            serif = listOf("times", "serif", "georgia", "garamond", "cambria", "book", "minion", "roman").any { it in name } && "sans" !in name,
            mono = listOf("courier", "mono", "consol").any { it in name },
        )
    }

    /** Every line of a page with how each part is written (for turning a PDF into a document). */
    fun layout(input: InputStream, password: String?, page: Int): PdfLayoutPage = PdfTools.load(input, password).use { d ->
        val r = read(d, page)
        val pg = d.getPage(page)
        val crop = pg.cropBox
        val lines = r.lines.mapNotNull { l ->
            val gs = l.glyphs.filter { upright(it) }.ifEmpty { return@mapNotNull null }
            val runs = ArrayList<PdfRun>()
            var lastEnd = Float.NaN
            for (g in gs) {
                val tp = g.tp
                val name = (tp.font?.name ?: "").lowercase()
                val bold = listOf("bold", "black", "heavy", "semibold", "demi").any { it in name } || tp.font?.fontDescriptor?.isForceBold == true
                val italic = listOf("italic", "oblique").any { it in name } || tp.font?.fontDescriptor?.isItalic == true
                val x = tp.textMatrix.translateX
                val gap = !lastEnd.isNaN() && x - lastEnd > tp.fontSizeInPt * 0.25f
                val t = (if (gap) " " else "") + (tp.unicode ?: "")
                lastEnd = x + tp.widthDirAdj
                val prev = runs.lastOrNull()
                val size = tp.fontSizeInPt
                if (prev != null && prev.bold == bold && prev.italic == italic && prev.rgb == (g.rgb and 0xFFFFFF) && kotlin.math.abs(prev.sizePt - size) < 0.6f)
                    runs[runs.lastIndex] = prev.copy(text = prev.text + t)
                else runs += PdfRun(t, size, bold, italic, g.rgb and 0xFFFFFF)
            }
            val size = gs.map { it.tp.fontSizeInPt }.sortedBy { it }.let { it[it.size / 2] }
            PdfLayoutLine(gs.minOf { it.tp.textMatrix.translateX }, gs.maxOf { it.tp.textMatrix.translateX + it.tp.widthDirAdj },
                crop.height - gs.first().tp.textMatrix.translateY, size, runs)
        }.sortedWith(compareBy({ kotlin.math.round(it.top / 2f) }, { it.x0 }))
        PdfLayoutPage(crop.width, crop.height, lines)
    }

    /** The page's lines of horizontal text that can be edited, top to bottom. */
    fun lines(input: InputStream, password: String?, page: Int): List<PdfTextLine> = PdfTools.load(input, password).use { d ->
        val r = read(d, page)
        r.lines.mapIndexedNotNull { i, l -> describe(d, page, i, l) }
    }

    /**
     * Replaces line [index] of page [page] (as [lines] numbers it) with [newText]. The old letters
     * are removed from the page's own instructions when they were drawn there; otherwise (text in
     * a form or shared with other lines) they are covered in white.
     */
    fun replace(input: InputStream, password: String?, page: Int, index: Int, newText: String, out: OutputStream, fallbackFont: File? = null): PdfReplaceResult =
        PdfTools.load(input, password).use { d ->
            val r = read(d, page)
            val line = r.lines.getOrNull(index) ?: throw IllegalArgumentException("No line $index")
            val look = describe(d, page, index, line) ?: throw IllegalArgumentException("Line $index cannot be edited")
            val pg = d.getPage(page)

            // 1. Out of the page: every instruction whose letters all belong to this line.
            val mine = line.glyphs.filter { it.op >= 0 }.groupingBy { it.op }.eachCount()
            val drop = mine.filter { (op, n) -> n >= (r.opGlyphs[op] ?: Int.MAX_VALUE) }.keys
            val removedAll = line.glyphs.all { it.op in drop }
            if (drop.isNotEmpty()) {
                val parser = PDFStreamParser(pg)
                parser.parse()
                val tokens = parser.tokens
                var op = -1
                for (i in tokens.indices) {
                    val t = tokens[i] as? Operator ?: continue
                    op++
                    if (op !in drop) continue
                    when (t.name) {
                        "Tj", "'" -> (i - 1).takeIf { it >= 0 && tokens[it] is COSString }?.let { tokens[it] = COSString("") }
                        "\"" -> (i - 1).takeIf { it >= 0 && tokens[it] is COSString }?.let { tokens[it] = COSString("") }
                        "TJ" -> (i - 1).takeIf { it >= 0 && tokens[it] is COSArray }?.let { tokens[it] = COSArray() }
                    }
                }
                val stream = PDStream(d)
                stream.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(tokens) }
                pg.setContents(stream)
            }

            // 2. The new words, in the same place and look.
            PDPageContentStream(d, pg, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                if (!removedAll) {
                    // Whatever could not be taken out is hidden under paper-white.
                    cs.setNonStrokingColor(1f, 1f, 1f)
                    cs.addRect(look.rect.x - 1f, look.rect.y, look.rect.w + 2f, look.rect.h)
                    cs.fill()
                }
                if (newText.isNotEmpty()) {
                    val font = fontFor(d, look, newText, fallbackFont)
                    cs.beginText()
                    cs.setFont(font, look.sizePt)
                    cs.setNonStrokingColor((look.rgb shr 16 and 255) / 255f, (look.rgb shr 8 and 255) / 255f, (look.rgb and 255) / 255f)
                    cs.newLineAtOffset(look.rect.x, look.rect.y + look.sizePt * 0.25f)
                    cs.showText(newText)
                    cs.endText()
                }
            }
            d.save(out)
            PdfReplaceResult(removedAll)
        }

    /** One of the PDF's own standard faces when the text fits it; a full Unicode font otherwise. */
    private fun fontFor(d: PDDocument, l: PdfTextLine, text: String, fallback: File?): PDFont {
        val latin = text.all { it.code < 256 || it == '€' || it == '–' || it == '—' || it == '’' || it == '“' || it == '”' }
        if (latin) return when {
            l.mono -> if (l.bold && l.italic) PDType1Font.COURIER_BOLD_OBLIQUE else if (l.bold) PDType1Font.COURIER_BOLD else if (l.italic) PDType1Font.COURIER_OBLIQUE else PDType1Font.COURIER
            l.serif -> if (l.bold && l.italic) PDType1Font.TIMES_BOLD_ITALIC else if (l.bold) PDType1Font.TIMES_BOLD else if (l.italic) PDType1Font.TIMES_ITALIC else PDType1Font.TIMES_ROMAN
            else -> if (l.bold && l.italic) PDType1Font.HELVETICA_BOLD_OBLIQUE else if (l.bold) PDType1Font.HELVETICA_BOLD else if (l.italic) PDType1Font.HELVETICA_OBLIQUE else PDType1Font.HELVETICA
        }
        val candidates = listOfNotNull(fallback, File("/system/fonts/Roboto-Regular.ttf"), File("/system/fonts/NotoSans-Regular.ttf"), File("/system/fonts/DroidSans.ttf"))
        for (f in candidates) if (f.canRead()) runCatching { return PDType0Font.load(d, f) }
        return PDType1Font.HELVETICA
    }
}
