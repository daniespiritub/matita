// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.word

import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy
import org.apache.poi.xwpf.usermodel.BodyElementType
import org.apache.poi.xwpf.usermodel.ParagraphAlignment
import org.apache.poi.xwpf.usermodel.UnderlinePatterns
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFFieldRun
import org.apache.poi.xwpf.usermodel.XWPFHeaderFooter
import org.apache.poi.xwpf.usermodel.XWPFHyperlinkRun
import org.apache.poi.xwpf.usermodel.XWPFParagraph
import org.apache.poi.xwpf.usermodel.XWPFRun
import org.apache.poi.xwpf.usermodel.XWPFStyle
import org.apache.poi.xwpf.usermodel.XWPFTable
import org.apache.poi.xwpf.usermodel.XWPFTableCell
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTAbstractNum
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRPr
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTStyle
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STStyleType
import org.openxmlformats.schemas.wordprocessingml.x2006.main.StylesDocument
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger

/**
 * An open DOCX document backed by Apache POI's XWPF model.
 *
 * Design goal: keep the original file intact except for what the user edits.
 * [apply] aligns the edited paragraphs with the originals (LCS on text), so
 * unchanged paragraphs, tables, images, section settings, styles, comments
 * and every package part the editor does not understand are written back
 * exactly as they were read.
 */
class WordSession private constructor(private val doc: XWPFDocument) : AutoCloseable {

    private class TextBlockRef(val paragraphs: List<Pair<XWPFParagraph, WordParagraph>>, val before: Any?)

    private var textRefs: List<TextBlockRef> = emptyList()
    private var tableRefs: List<Pair<XWPFTable, List<List<String>>>> = emptyList()
    private var bulletNumId: BigInteger? = null
    private val styleNames: Map<String, String> by lazy { readStyleNames() }

    /** Paragraph styles that carry their own numbering (e.g. Word's "List Bullet"), including inherited. */
    private val numberedStyles: Set<String> by lazy {
        val styles = doc.styles ?: return@lazy emptySet()
        runCatching {
            val list = styles.packagePart.inputStream.use { StylesDocument.Factory.parse(it) }.styles.styleList
            val byId = list.associateBy { it.styleId }
            fun numbered(id: String?, depth: Int = 0): Boolean {
                val st = byId[id] ?: return false
                val num = st.pPr?.numPr?.numId
                if (num != null) return num.`val`.toInt() != 0
                return depth < 10 && numbered(st.basedOn?.`val`, depth + 1)
            }
            list.filter { it.type == STStyleType.PARAGRAPH && numbered(it.styleId) }.map { it.styleId }.toSet()
        }.getOrDefault(emptySet())
    }

    /** Reads the current state of the document for the editor. */
    fun read(): WordContent {
        val blocks = mutableListOf<WordBlock>()
        val texts = mutableListOf<TextBlockRef>()
        val tables = mutableListOf<Pair<XWPFTable, List<List<String>>>>()
        var current = mutableListOf<Pair<XWPFParagraph, WordParagraph>>()
        var lastNonParagraph: Any? = null

        fun flush() {
            if (current.isEmpty()) return
            texts += TextBlockRef(current, lastNonParagraph)
            blocks += WordBlock.Text(current.map { it.second })
            current = mutableListOf()
        }

        val pictures = mutableMapOf<Int, List<ByteArray>>()
        doc.bodyElements.forEachIndexed { index, element ->
            when (element.elementType) {
                BodyElementType.PARAGRAPH -> {
                    val p = element as XWPFParagraph
                    current += p to toModel(index, p)
                    val pics = p.runs.flatMap { r -> r.embeddedPictures.mapNotNull { runCatching { it.pictureData.data }.getOrNull() } }
                    if (pics.isNotEmpty()) pictures[index] = pics
                }
                BodyElementType.TABLE -> {
                    flush()
                    val t = element as XWPFTable
                    val cells = rowsOf(t).map { row -> row.tableCells.map { cellText(it) } }
                    tables += t to cells
                    blocks += WordBlock.Table(index, cells)
                    lastNonParagraph = t
                }
                else -> {
                    flush()
                    blocks += WordBlock.Opaque(index, element.elementType.name)
                    lastNonParagraph = element
                }
            }
        }
        flush()
        // An empty document still needs somewhere to type.
        if (texts.isEmpty()) {
            texts += TextBlockRef(emptyList(), lastNonParagraph)
            blocks.add(0, WordBlock.Text(emptyList()))
        }
        textRefs = texts
        tableRefs = tables

        val policy = doc.headerFooterPolicy
        val footer = policy?.defaultFooter
        return WordContent(
            blocks = blocks,
            header = policy?.defaultHeader?.let { headerFooterText(it) }.orEmpty(),
            footer = footer?.let { headerFooterText(it, skipPageField = true) }.orEmpty(),
            hasPageNumbers = footer?.let { hasPageField(it) } ?: false,
            paragraphStyles = availableStyles(),
            pictures = pictures,
        )
    }

    /**
     * Writes the editor's content back into the document model.
     * Blocks must be in the same order and count as returned by the last [read].
     * @return what could not be preserved exactly (shown to the user, never hidden).
     */
    fun apply(content: WordContent): List<SaveWarning> {
        val warnings = mutableMapOf<String, Int>()
        val newTexts = content.blocks.filterIsInstance<WordBlock.Text>()
        val newTables = content.blocks.filterIsInstance<WordBlock.Table>()
        require(newTexts.size == textRefs.size && newTables.size == tableRefs.size) {
            "Document structure changed since it was read"
        }
        newTexts.forEachIndexed { i, block -> applyTextBlock(textRefs[i], block.paragraphs, warnings) }
        newTables.forEachIndexed { i, block -> applyTable(tableRefs[i].first, tableRefs[i].second, block.cells) }
        applyHeaderFooter(content)
        read() // refresh references so further edits/saves work on the new state
        return warnings.map { SaveWarning(it.key, it.value) }
    }

    /**
     * Inserts a picture as a new paragraph after paragraph [paragraph] of text block
     * [block] (as numbered in the last [read]). Size in points; call [read] again after.
     */
    fun insertPicture(block: Int, paragraph: Int, data: ByteArray, png: Boolean, widthPt: Double, heightPt: Double) {
        val ref = textRefs[block]
        val anchor = ref.paragraphs.getOrNull(paragraph)?.first ?: ref.paragraphs.lastOrNull()?.first
        val p = insertParagraphAfter(anchor, ref)
        p.alignment = ParagraphAlignment.CENTER
        p.createRun().addPicture(java.io.ByteArrayInputStream(data),
            if (png) org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG else org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_JPEG,
            if (png) "image.png" else "image.jpg",
            org.apache.poi.util.Units.toEMU(widthPt), org.apache.poi.util.Units.toEMU(heightPt))
    }

    fun save(out: OutputStream) {
        doc.write(out)
    }

    /** Plain text, for word count, search, reading aloud and TXT export. */
    fun plainText(): String = doc.bodyElements.joinToString("\n") { e ->
        when (e) {
            is XWPFParagraph -> e.text
            is XWPFTable -> rowsOf(e).joinToString("\n") { r -> r.tableCells.joinToString("\t") { it.text } }
            else -> ""
        }
    }

    override fun close() = doc.close()

    // ---------------------------------------------------------------- reading

    private fun toModel(index: Int, p: XWPFParagraph): WordParagraph {
        var hasObjects = false
        val runs = mutableListOf<TextRun>()
        for (r in p.runs) {
            if (r is XWPFHyperlinkRun || r is XWPFFieldRun || isObjectRun(r)) hasObjects = true
            val pics = r.embeddedPictures.size
            if (pics > 0) runs += TextRun(PICTURE.toString().repeat(pics), styleOf(r))
            val text = runText(r)
            if (text.isNotEmpty()) runs += TextRun(text, styleOf(r))
        }
        if (p.iRuns.size != p.runs.size) hasObjects = true // content controls inside the paragraph
        return WordParagraph(
            sourceIndex = index,
            runs = mergeAdjacent(runs),
            align = when (p.alignment) {
                ParagraphAlignment.CENTER -> Align.CENTER
                ParagraphAlignment.RIGHT, ParagraphAlignment.END -> Align.END
                ParagraphAlignment.BOTH, ParagraphAlignment.DISTRIBUTE -> Align.JUSTIFY
                else -> Align.START
            },
            styleId = p.style,
            headingLevel = headingLevel(p.style),
            isList = p.numID.let { n -> if (n == null) p.style in numberedStyles else n != BigInteger.ZERO },
            hasObjects = hasObjects,
        )
    }

    private fun runText(r: XWPFRun): String = buildString {
        val c = r.ctr.newCursor()
        try {
            if (c.toFirstChild()) do {
                when (c.name?.localPart) {
                    "t", "delText" -> if (c.name.localPart == "t") append(c.textValue)
                    "tab", "ptab" -> append('\t')
                    "br", "cr" -> append(LINE_BREAK)
                    "noBreakHyphen" -> append('‑')
                    "softHyphen" -> append('­')
                }
            } while (c.toNextSibling())
        } finally {
            c.dispose()
        }
    }

    private fun styleOf(r: XWPFRun): RunStyle = RunStyle(
        bold = r.isBold,
        italic = r.isItalic,
        underline = r.underline != UnderlinePatterns.NONE,
        strike = r.isStrikeThrough || r.isDoubleStrikeThrough,
        sizePt = r.fontSizeAsDouble?.toFloat(),
        color = r.color?.takeIf { it.length == 6 }?.toIntOrNull(16),
        font = r.fontFamily,
        highlight = if (r.isHighlighted) HIGHLIGHTS[r.textHightlightColor?.toString()] else null,
    )

    private fun isObjectRun(r: XWPFRun): Boolean {
        if (r.embeddedPictures.isNotEmpty()) return true
        val x = r.ctr
        return x.sizeOfDrawingArray() > 0 || x.sizeOfPictArray() > 0 || x.sizeOfObjectArray() > 0 ||
            x.sizeOfFldCharArray() > 0 || x.sizeOfInstrTextArray() > 0 || x.sizeOfFootnoteReferenceArray() > 0 ||
            x.sizeOfEndnoteReferenceArray() > 0 || x.sizeOfCommentReferenceArray() > 0
    }

    private fun mergeAdjacent(runs: List<TextRun>): List<TextRun> {
        val out = mutableListOf<TextRun>()
        for (r in runs) {
            val last = out.lastOrNull()
            if (last != null && last.style == r.style) out[out.lastIndex] = TextRun(last.text + r.text, r.style)
            else out += r
        }
        return out
    }

    private fun cellText(cell: XWPFTableCell) = cell.paragraphs.joinToString("\n") { it.text }

    private fun headerFooterText(hf: XWPFHeaderFooter, skipPageField: Boolean = false) =
        hf.paragraphs.filterNot { skipPageField && isPageNumberParagraph(it) }.joinToString("\n") { it.text }.trim()

    private fun hasPageField(hf: XWPFHeaderFooter) = hf.paragraphs.any { isPageNumberParagraph(it) }

    private fun isPageNumberParagraph(p: XWPFParagraph): Boolean {
        val xml = p.ctp.xmlText()
        return Regex("""instr="\s*PAGE\b""").containsMatchIn(xml) || Regex(""">\s*PAGE\b""").containsMatchIn(xml)
    }

    private fun readStyleNames(): Map<String, String> {
        val styles = doc.styles ?: return emptyMap()
        val parsed = try {
            styles.packagePart.inputStream.use { StylesDocument.Factory.parse(it) }.styles.styleList
                .filter { it.type == STStyleType.PARAGRAPH && it.name != null }
                .associate { it.styleId to it.name.`val` }
        } catch (e: Exception) {
            emptyMap()
        }
        if (parsed.isNotEmpty()) return parsed
        // Documents created in memory have no serialized styles part yet.
        return listOf("Normal", "Title", "Heading1", "Heading2", "Heading3", "Quote")
            .mapNotNull { id -> styles.getStyle(id)?.let { id to it.name } }.toMap()
    }

    private fun headingLevel(styleId: String?): Int {
        if (styleId == null) return 0
        val name = (styleNames[styleId] ?: styleId).lowercase()
        if (name == "title") return 1
        return Regex("""heading\s*(\d)""").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    private fun availableStyles(): List<Pair<String, String>> {
        val wanted = listOf("normal", "title", "heading 1", "heading 2", "heading 3", "quote")
        return wanted.mapNotNull { n -> styleNames.entries.firstOrNull { it.value.equals(n, true) }?.let { it.key to n } }
    }

    // ---------------------------------------------------------------- writing

    private fun applyTextBlock(ref: TextBlockRef, edited: List<WordParagraph>, warnings: MutableMap<String, Int>) {
        val orig = ref.paragraphs
        val ops = align(orig.map { it.second.text }, edited.map { it.text })
        var anchor: XWPFParagraph? = null // last paragraph present in the output so far
        for (op in ops) {
            when (op) {
                is Op.Keep -> {
                    val (p, before) = orig[op.o]
                    updateParagraph(p, before, edited[op.n], warnings)
                    anchor = p
                }
                is Op.Modify -> {
                    val (p, before) = orig[op.o]
                    updateParagraph(p, before, edited[op.n], warnings)
                    anchor = p
                }
                is Op.Delete -> {
                    val p = orig[op.o].first
                    if (orig[op.o].second.hasObjects) warnings.merge("objects_removed", 1, Int::plus)
                    doc.removeBodyElement(doc.getPosOfParagraph(p))
                }
                is Op.Insert -> {
                    val template = anchor ?: orig.firstOrNull()?.first
                    val p = insertParagraphAfter(anchor, ref)
                    if (template != null && template.ctp.isSetPPr) p.ctp.pPr = template.ctp.pPr.copy() as org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr
                    val baseRPr = template?.runs?.firstOrNull { !isObjectRun(it) }?.ctr?.rPr
                    writeParagraphProps(p, edited[op.n])
                    writeRuns(p, edited[op.n].runs, baseRPr, 0)
                    anchor = p
                }
            }
        }
    }

    private fun updateParagraph(p: XWPFParagraph, before: WordParagraph, after: WordParagraph, warnings: MutableMap<String, Int>) {
        if (before.align != after.align || before.styleId != after.styleId || before.isList != after.isList) {
            writeParagraphProps(p, after)
        }
        if (before.runs == after.runs) return // byte-identical runs: nothing to do
        val ids = after.pictureIds
        if (ids != null && before.text.contains(PICTURE)) { updateWithPictures(p, after, ids, warnings); return }
        // Pictures the user deleted in the editor (fewer object characters) are removed, last first.
        var toRemove = before.text.count { it == PICTURE } - after.text.count { it == PICTURE }
        var k = p.runs.size - 1
        while (toRemove > 0 && k >= 0) {
            if (p.runs[k].embeddedPictures.isNotEmpty()) { p.removeRun(k); toRemove-- }
            k--
        }
        val hyperlinks = p.runs.count { it is XWPFHyperlinkRun }
        val fields = p.runs.count { it is XWPFFieldRun }
        if (hyperlinks > 0) warnings.merge("hyperlink_flattened", hyperlinks, Int::plus)
        if (fields > 0) warnings.merge("field_flattened", fields, Int::plus)
        val baseRPr = p.runs.firstOrNull { !isObjectRun(it) }?.ctr?.rPr?.copy() as CTRPr?
        // Keep picture/object runs; replace only text runs.
        var insertAt = -1
        var i = p.runs.size - 1
        while (i >= 0) {
            val r = p.runs[i]
            if (!isObjectRun(r)) {
                p.removeRun(i)
                insertAt = i
            }
            i--
        }
        if (insertAt < 0) insertAt = p.runs.size
        writeRuns(p, after.runs, baseRPr, insertAt.coerceAtMost(p.runs.size))
    }

    /**
     * A paragraph with pictures: removes exactly the pictures that are gone (matched by
     * content, so the right one goes even when several share a paragraph) and puts each
     * piece of text back between the pictures where the user typed it.
     */
    private fun updateWithPictures(p: XWPFParagraph, after: WordParagraph, ids: List<Long>, warnings: MutableMap<String, Int>) {
        val wanted = ids.groupingBy { it }.eachCount().toMutableMap()
        for (r in p.runs.toList()) {
            val pics = r.embeddedPictures
            if (pics.isEmpty()) continue
            val keep = pics.count { pic ->
                // A picture whose data cannot be read cannot be matched: keep it rather than guess.
                val id = runCatching { pictureId(pic.pictureData.data) }.getOrNull() ?: return@count true
                val left = wanted[id] ?: 0
                if (left > 0) { wanted[id] = left - 1; true } else false
            }
            if (keep == 0) p.removeRun(p.runs.indexOf(r))
        }
        val hyperlinks = p.runs.count { it is XWPFHyperlinkRun }
        val fields = p.runs.count { it is XWPFFieldRun }
        if (hyperlinks > 0) warnings.merge("hyperlink_flattened", hyperlinks, Int::plus)
        if (fields > 0) warnings.merge("field_flattened", fields, Int::plus)
        val baseRPr = p.runs.firstOrNull { !isObjectRun(it) }?.ctr?.rPr?.copy() as CTRPr?
        for (i in p.runs.indices.reversed()) if (!isObjectRun(p.runs[i])) p.removeRun(i)

        // Text between the pictures: segment j goes right before the j-th remaining picture.
        val segments = mutableListOf(mutableListOf<TextRun>())
        for (run in after.runs) {
            val buf = StringBuilder()
            for (ch in run.text) {
                if (ch == PICTURE) {
                    if (buf.isNotEmpty()) { segments.last() += TextRun(buf.toString(), run.style); buf.clear() }
                    segments += mutableListOf<TextRun>()
                } else buf.append(ch)
            }
            if (buf.isNotEmpty()) segments.last() += TextRun(buf.toString(), run.style)
        }
        val pictureRuns = p.runs.filter { it.embeddedPictures.isNotEmpty() }
        for (j in segments.indices.reversed()) {
            if (segments[j].isEmpty()) continue
            val pos = when {
                j < pictureRuns.size -> p.runs.indexOf(pictureRuns[j])
                pictureRuns.isNotEmpty() -> p.runs.indexOf(pictureRuns.last()) + 1
                else -> p.runs.size
            }
            writeRuns(p, segments[j], baseRPr, pos.coerceIn(0, p.runs.size))
        }
    }

    private fun writeParagraphProps(p: XWPFParagraph, m: WordParagraph) {
        p.alignment = when (m.align) {
            Align.START -> ParagraphAlignment.LEFT
            Align.CENTER -> ParagraphAlignment.CENTER
            Align.END -> ParagraphAlignment.RIGHT
            Align.JUSTIFY -> ParagraphAlignment.BOTH
        }
        if (m.styleId != null) p.style = m.styleId
        else if (p.ctp.isSetPPr && p.ctp.pPr.isSetPStyle) p.ctp.pPr.unsetPStyle()
        val byStyle = p.style in numberedStyles
        // A list switched off earlier with numId 0 comes back from its style.
        if (m.isList && byStyle && p.numID == BigInteger.ZERO) p.ctp.pPr.unsetNumPr()
        val direct = p.numID != null && p.numID != BigInteger.ZERO
        if (m.isList && !direct && !byStyle) p.numID = bulletNumbering()
        if (!m.isList && direct) p.ctp.pPr.unsetNumPr()
        // A list that comes from the paragraph style is switched off with numId 0, as Word does.
        if (!m.isList && byStyle) {
            val ppr = if (p.ctp.isSetPPr) p.ctp.pPr else p.ctp.addNewPPr()
            val np = if (ppr.isSetNumPr) ppr.numPr else ppr.addNewNumPr()
            (np.numId ?: np.addNewNumId()).`val` = BigInteger.ZERO
        }
    }

    private fun writeRuns(p: XWPFParagraph, runs: List<TextRun>, base: CTRPr?, startPos: Int) {
        var pos = startPos
        for (run0 in runs) {
            val run = run0.copy(text = run0.text.replace(PICTURE.toString(), "")) // pictures stay as their own runs
            if (run.text.isEmpty()) continue
            val r = p.insertNewRun(pos++)
            if (base != null) r.ctr.rPr = base.copy() as CTRPr
            applyStyle(r, run.style, base)
            appendText(r, run.text)
        }
    }

    private fun applyStyle(r: XWPFRun, s: RunStyle, base: CTRPr?) {
        val baseRun = base != null
        if (s.bold || (baseRun && r.isBold)) r.isBold = s.bold
        if (s.italic || (baseRun && r.isItalic)) r.isItalic = s.italic
        val hasUnderline = r.underline != UnderlinePatterns.NONE
        if (s.underline != hasUnderline) r.underline = if (s.underline) UnderlinePatterns.SINGLE else UnderlinePatterns.NONE
        if (s.strike || r.isStrikeThrough) r.isStrikeThrough = s.strike
        val rPr = r.ctr.rPr
        if (s.sizePt != null) r.setFontSize(s.sizePt.toDouble())
        else if (rPr != null) {
            if (rPr.sizeOfSzArray() > 0) rPr.removeSz(0)
            if (rPr.sizeOfSzCsArray() > 0) rPr.removeSzCs(0)
        }
        if (s.color != null) r.color = "%06X".format(s.color and 0xFFFFFF)
        else if (rPr != null && rPr.sizeOfColorArray() > 0) rPr.removeColor(0)
        if (s.font != null && s.font != r.fontFamily) r.fontFamily = s.font
        if (s.highlight != null) r.setTextHighlightColor(nearestHighlight(s.highlight))
        else if (rPr != null && rPr.sizeOfHighlightArray() > 0) rPr.removeHighlight(0)
    }

    private fun appendText(r: XWPFRun, text: String) {
        val sb = StringBuilder()
        var tIndex = 0
        fun flushText() {
            if (sb.isNotEmpty()) { r.setText(sb.toString(), tIndex++); sb.clear() }
        }
        for (ch in text) when (ch) {
            '\t' -> { flushText(); r.addTab() }
            LINE_BREAK, '\n' -> { flushText(); r.addBreak() }
            else -> sb.append(ch)
        }
        flushText()
    }

    private fun insertParagraphAfter(anchor: XWPFParagraph?, ref: TextBlockRef): XWPFParagraph {
        val cursor = when {
            anchor != null -> anchor.ctp.newCursor().also { it.toEndToken(); it.toNextToken() }
            ref.paragraphs.isNotEmpty() -> ref.paragraphs.first().first.ctp.newCursor()
            ref.before is XWPFTable -> (ref.before as XWPFTable).ctTbl.newCursor().also { it.toEndToken(); it.toNextToken() }
            else -> doc.document.body.newCursor().also { c ->
                if (!c.toFirstChild()) { c.dispose(); return doc.createParagraph() }
            }
        }
        try {
            return doc.insertNewParagraph(cursor) ?: doc.createParagraph()
        } finally {
            cursor.dispose()
        }
    }

    private fun applyTable(t: XWPFTable, before: List<List<String>>, after: List<List<String>>) {
        // Rows added in the editor copy the formatting of the last row; removed rows go from the end.
        // Done on the XML directly (POI's row helpers keep detached copies), then re-wrapped.
        val ct = t.ctTbl
        while (ct.sizeOfTrArray() > after.size && ct.sizeOfTrArray() > 1) ct.removeTr(ct.sizeOfTrArray() - 1)
        while (ct.sizeOfTrArray() < after.size && ct.sizeOfTrArray() > 0) {
            val last = ct.getTrArray(ct.sizeOfTrArray() - 1).copy()
            ct.addNewTr().set(last)
        }
        val rows = rowsOf(t)
        after.forEachIndexed { r, row ->
            val known = r < before.size
            row.forEachIndexed { c, text ->
                if (known && before[r].getOrNull(c) == text) return@forEachIndexed
                val cell = rows.getOrNull(r)?.getCell(c) ?: return@forEachIndexed
                setCellText(cell, text)
            }
            // New rows start from a copy of the last one: clear the cells the editor left out.
            if (!known) rows.getOrNull(r)?.tableCells?.drop(row.size)?.forEach { setCellText(it, "") }
        }
    }

    /** Rows of [t] read from its XML, so rows added or removed above are always seen. */
    private fun rowsOf(t: XWPFTable) = XWPFTable(t.ctTbl, t.body).rows

    private fun setCellText(cell: XWPFTableCell, text: String) {
        val lines = text.split('\n')
        val base = cell.paragraphs.firstOrNull()?.runs?.firstOrNull()?.ctr?.rPr?.copy() as CTRPr?
        lines.forEachIndexed { i, line ->
            val p = cell.paragraphs.getOrNull(i) ?: cell.addParagraph()
            for (k in p.runs.size - 1 downTo 0) p.removeRun(k)
            writeRuns(p, listOf(TextRun(line)), base, 0)
        }
        for (i in cell.paragraphs.size - 1 downTo lines.size) cell.removeParagraph(i)
    }

    private fun applyHeaderFooter(content: WordContent) {
        val policy = doc.headerFooterPolicy
        val oldHeader = policy?.defaultHeader?.let { headerFooterText(it) }.orEmpty()
        if (content.header != oldHeader) {
            val header = policy?.defaultHeader ?: ensurePolicy().createHeader(XWPFHeaderFooterPolicy.DEFAULT)
            setHeaderFooterText(header, content.header)
        }
        val footerNow = doc.headerFooterPolicy?.defaultFooter
        val oldFooter = footerNow?.let { headerFooterText(it, true) }.orEmpty()
        val hadPages = footerNow?.let { hasPageField(it) } ?: false
        if (content.footer != oldFooter || content.hasPageNumbers != hadPages) {
            val footer = footerNow ?: ensurePolicy().createFooter(XWPFHeaderFooterPolicy.DEFAULT)
            if (content.footer != oldFooter) setHeaderFooterText(footer, content.footer)
            if (content.hasPageNumbers && !hasPageField(footer)) {
                val p = footer.createParagraph()
                p.alignment = ParagraphAlignment.CENTER
                val f = p.ctp.addNewFldSimple()
                f.instr = "PAGE \\* MERGEFORMAT"
                f.addNewR().addNewT().stringValue = "1"
            } else if (!content.hasPageNumbers && hadPages) {
                footer.paragraphs.filter { isPageNumberParagraph(it) }.forEach { footer.removeParagraph(it) }
            }
        }
    }

    private fun setHeaderFooterText(hf: XWPFHeaderFooter, text: String) {
        val textParas = hf.paragraphs.filterNot { isPageNumberParagraph(it) }
        val base = textParas.firstOrNull()?.runs?.firstOrNull()?.ctr?.rPr?.copy() as CTRPr?
        val lines = if (text.isEmpty()) emptyList() else text.split('\n')
        lines.forEachIndexed { i, line ->
            val p = textParas.getOrNull(i) ?: hf.createParagraph()
            for (k in p.runs.size - 1 downTo 0) p.removeRun(k)
            writeRuns(p, listOf(TextRun(line)), base, 0)
        }
        textParas.drop(lines.size).forEach { hf.removeParagraph(it) }
    }

    private fun ensurePolicy(): XWPFHeaderFooterPolicy = doc.headerFooterPolicy ?: doc.createHeaderFooterPolicy()

    /** Creates (once) a simple bullet list definition so new list items have a real numbering. */
    private fun bulletNumbering(): BigInteger {
        bulletNumId?.let { return it }
        val numbering = doc.numbering ?: doc.createNumbering()
        val abs = CTAbstractNum.Factory.newInstance()
        abs.abstractNumId = BigInteger.valueOf(9000)
        val lvl = abs.addNewLvl()
        lvl.ilvl = BigInteger.ZERO
        lvl.addNewNumFmt().`val` = STNumberFormat.BULLET
        lvl.addNewLvlText().`val` = "•"
        val ind = lvl.addNewPPr().addNewInd()
        ind.left = BigInteger.valueOf(720)
        ind.hanging = BigInteger.valueOf(360)
        val absId = numbering.addAbstractNum(org.apache.poi.xwpf.usermodel.XWPFAbstractNum(abs, numbering))
        return numbering.addNum(absId).also { bulletNumId = it }
    }

    // ---------------------------------------------------------------- diff

    private sealed interface Op {
        data class Keep(val o: Int, val n: Int) : Op
        data class Modify(val o: Int, val n: Int) : Op
        data class Delete(val o: Int) : Op
        data class Insert(val n: Int) : Op
    }

    /** Aligns original and edited paragraphs; delete+insert pairs become modifications. */
    private fun align(a: List<String>, b: List<String>): List<Op> {
        var pre = 0
        while (pre < a.size && pre < b.size && a[pre] == b[pre]) pre++
        var suf = 0
        while (suf < a.size - pre && suf < b.size - pre && a[a.size - 1 - suf] == b[b.size - 1 - suf]) suf++
        val raw = mutableListOf<Op>()
        for (i in 0 until pre) raw += Op.Keep(i, i)
        val am = a.subList(pre, a.size - suf)
        val bm = b.subList(pre, b.size - suf)
        if (am.size.toLong() * bm.size <= 4_000_000L) {
            val n = am.size; val m = bm.size
            val lcs = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
                lcs[i][j] = if (am[i] == bm[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
            var i = 0; var j = 0
            while (i < n || j < m) when {
                i < n && j < m && am[i] == bm[j] -> { raw += Op.Keep(pre + i, pre + j); i++; j++ }
                j < m && (i == n || lcs[i][j + 1] >= lcs[i + 1][j]) -> { raw += Op.Insert(pre + j); j++ }
                else -> { raw += Op.Delete(pre + i); i++ }
            }
        } else {
            // Very large change set: pair positionally (still preserves untouched prefix/suffix).
            for (k in 0 until maxOf(am.size, bm.size)) raw += when {
                k < am.size && k < bm.size -> Op.Modify(pre + k, pre + k)
                k < am.size -> Op.Delete(pre + k)
                else -> Op.Insert(pre + k)
            }
        }
        for (k in 0 until suf) raw += Op.Keep(a.size - suf + k, b.size - suf + k)
        return pairModifications(raw)
    }

    private fun pairModifications(ops: List<Op>): List<Op> {
        val out = mutableListOf<Op>()
        var k = 0
        while (k < ops.size) {
            if (ops[k] !is Op.Delete && ops[k] !is Op.Insert) { out += ops[k]; k++; continue }
            val dels = mutableListOf<Op.Delete>(); val ins = mutableListOf<Op.Insert>()
            while (k < ops.size && (ops[k] is Op.Delete || ops[k] is Op.Insert)) {
                when (val o = ops[k]) { is Op.Delete -> dels += o; is Op.Insert -> ins += o; else -> {} }
                k++
            }
            val pairs = minOf(dels.size, ins.size)
            for (x in 0 until pairs) out += Op.Modify(dels[x].o, ins[x].n)
            for (x in pairs until dels.size) out += dels[x]
            for (x in pairs until ins.size) out += ins[x]
        }
        return out
    }

    companion object {
        /** In-paragraph line break as represented in the editor. */
        const val LINE_BREAK = ' '

        /** A picture inside a paragraph, as seen by the editor (Unicode OBJECT REPLACEMENT CHARACTER). */
        const val PICTURE = '\uFFFC'

        /** Identity of a picture by its content (CRC-32 of its bytes), shared by the editor and the writer. */
        fun pictureId(data: ByteArray): Long = java.util.zip.CRC32().apply { update(data) }.value

        private val HIGHLIGHTS = mapOf(
            "yellow" to 0xFFFF00, "green" to 0x00FF00, "cyan" to 0x00FFFF, "magenta" to 0xFF00FF,
            "blue" to 0x0000FF, "red" to 0xFF0000, "darkBlue" to 0x000080, "darkCyan" to 0x008080,
            "darkGreen" to 0x008000, "darkMagenta" to 0x800080, "darkRed" to 0x800000,
            "darkYellow" to 0x808000, "darkGray" to 0x808080, "lightGray" to 0xC0C0C0, "black" to 0x000000,
        )

        private fun nearestHighlight(rgb: Int): String = HIGHLIGHTS.minBy { (_, c) ->
            val dr = ((c shr 16) and 255) - ((rgb shr 16) and 255)
            val dg = ((c shr 8) and 255) - ((rgb shr 8) and 255)
            val db = (c and 255) - (rgb and 255)
            dr * dr + dg * dg + db * db
        }.key

        fun open(input: InputStream): WordSession = WordSession(XWPFDocument(input))

        /** Imports the text of a legacy .doc (formatting is not kept; the UI says so). */
        fun importDoc(input: InputStream): WordSession {
            val text = HWPFDocument(input).use { WordExtractor(it).use { ex -> ex.paragraphText.toList() } }
            val s = createNew()
            val doc = s.doc
            val first = doc.paragraphs.first()
            text.map { it.trimEnd('\r', '\n') }.forEachIndexed { i, line ->
                val p = if (i == 0) first else doc.createParagraph()
                p.createRun().setText(line)
            }
            return s
        }

        /** A new empty document with its own named styles (Normal, Title, Heading 1–3, Quote). */
        fun createNew(): WordSession {
            val doc = XWPFDocument()
            val styles = doc.createStyles()
            fun style(id: String, name: String, sizeHalfPt: Int, bold: Boolean, outline: Int?, italic: Boolean = false) {
                val st = CTStyle.Factory.newInstance()
                st.styleId = id
                st.type = STStyleType.PARAGRAPH
                st.addNewName().`val` = name
                if (id != "Normal") { st.addNewBasedOn().`val` = "Normal"; st.addNewNext().`val` = "Normal" }
                st.addNewQFormat()
                val ppr = st.addNewPPr()
                ppr.addNewSpacing().apply { after = BigInteger.valueOf(160); line = BigInteger.valueOf(276) }
                if (outline != null) ppr.addNewOutlineLvl().`val` = BigInteger.valueOf(outline.toLong())
                val rpr = st.addNewRPr()
                rpr.addNewSz().`val` = BigInteger.valueOf(sizeHalfPt.toLong())
                rpr.addNewSzCs().`val` = BigInteger.valueOf(sizeHalfPt.toLong())
                if (bold) rpr.addNewB()
                if (italic) rpr.addNewI()
                rpr.addNewRFonts().apply { ascii = "Calibri"; hAnsi = "Calibri"; cs = "Calibri" }
                styles.addStyle(XWPFStyle(st, styles))
            }
            style("Normal", "Normal", 22, false, null)
            style("Title", "Title", 52, true, 0)
            style("Heading1", "heading 1", 32, true, 0)
            style("Heading2", "heading 2", 28, true, 1)
            style("Heading3", "heading 3", 24, true, 2)
            style("Quote", "Quote", 22, false, null, italic = true)
            doc.createParagraph()
            return WordSession(doc)
        }
    }
}
