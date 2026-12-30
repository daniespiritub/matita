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

    /** The document's styles, parsed once. */
    private val styleList: List<CTStyle> by lazy {
        val styles = doc.styles ?: return@lazy emptyList()
        runCatching { styles.packagePart.inputStream.use { StylesDocument.Factory.parse(it) }.styles.styleList.toList() }.getOrDefault(emptyList())
    }
    private val styleById: Map<String, CTStyle> by lazy { styleList.associateBy { it.styleId } }

    /** Font size of the document's default text (docDefaults), in points. */
    private val defaultSizePt: Float by lazy {
        runCatching {
            doc.styles?.packagePart?.inputStream?.use { StylesDocument.Factory.parse(it) }?.styles?.docDefaults?.rPrDefault?.rPr
                ?.let { if (it.sizeOfSzArray() > 0) (it.getSzArray(0).`val`.toString().toFloat() / 2f) else null }
        }.getOrNull() ?: 11f
    }

    /** What a paragraph style gives its text, following "based on" (size in points, bold, italic). */
    private fun styleRun(id: String?): Triple<Float?, Boolean, Boolean> {
        var size: Float? = null; var bold: Boolean? = null; var italic: Boolean? = null
        var cur = id?.let { styleById[it] }; var depth = 0
        while (cur != null && depth++ < 12) {
            val r = cur.rPr
            if (r != null) {
                if (size == null && r.sizeOfSzArray() > 0) size = runCatching { r.getSzArray(0).`val`.toString().toFloat() / 2f }.getOrNull()
                if (bold == null && r.sizeOfBArray() > 0) bold = runCatching { r.getBArray(0).`val`?.toString()?.let { it == "true" || it == "1" || it == "on" } ?: true }.getOrDefault(true)
                if (italic == null && r.sizeOfIArray() > 0) italic = runCatching { r.getIArray(0).`val`?.toString()?.let { it == "true" || it == "1" || it == "on" } ?: true }.getOrDefault(true)
            }
            cur = cur.basedOn?.`val`?.let { styleById[it] }
        }
        return Triple(size, bold ?: false, italic ?: false)
    }

    /** Text colour a paragraph style gives (following "based on"); null for automatic. */
    private fun styleColor(id: String?): Int? {
        var cur = id?.let { styleById[it] }; var depth = 0
        while (cur != null && depth++ < 12) {
            val r = cur.rPr
            if (r != null && r.sizeOfColorArray() > 0) {
                // The colour comes as raw bytes (hexBinary) or as text, depending on the schema classes.
                val v = runCatching { r.getColorArray(0).`val`.let { c -> if (c is ByteArray) c.joinToString("") { "%02X".format(it) } else c?.toString() } }.getOrNull()
                return v?.takeIf { it.length == 6 && it != "auto" }?.toIntOrNull(16)
            }
            cur = cur.basedOn?.`val`?.let { styleById[it] }
        }
        return null
    }

    /** Space before and after (points) set on a paragraph's own properties. */
    private fun spacingOf(sp: org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSpacing?): Pair<Float?, Float?> {
        if (sp == null) return null to null
        fun pt(v: Any?) = v?.toString()?.toFloatOrNull()?.div(20f)
        return (if (sp.isSetBefore) pt(sp.before) else null) to (if (sp.isSetAfter) pt(sp.after) else null)
    }

    /** Spacing of the document's default paragraph (docDefaults). */
    private val defaultSpacing: Pair<Float?, Float?> by lazy {
        runCatching { spacingOf(doc.styles?.packagePart?.inputStream?.use { StylesDocument.Factory.parse(it) }?.styles?.docDefaults?.pPrDefault?.pPr?.spacing) }.getOrNull() ?: (null to null)
    }

    /** Space before/after a paragraph of style [id] gets from the style chain, then from the document defaults. */
    private fun styleSpacing(id: String?): Pair<Float?, Float?> {
        var before: Float? = null; var after: Float? = null
        var cur = id?.let { styleById[it] }; var depth = 0
        while (cur != null && depth++ < 12 && (before == null || after == null)) {
            val (b, a) = spacingOf(cur.pPr?.spacing)
            if (before == null) before = b
            if (after == null) after = a
            cur = cur.basedOn?.`val`?.let { styleById[it] }
        }
        return (before ?: defaultSpacing.first) to (after ?: defaultSpacing.second)
    }

    /** Numbering a paragraph style carries (numId, level), following "based on". */
    private fun styleNumbering(id: String?): Pair<BigInteger, Int>? {
        var cur = id?.let { styleById[it] }; var depth = 0
        while (cur != null && depth++ < 12) {
            val np = cur.pPr?.numPr
            if (np?.numId != null) return np.numId.`val` to (np.ilvl?.`val`?.toInt() ?: 0)
            cur = cur.basedOn?.`val`?.let { styleById[it] }
        }
        return null
    }

    /** Bullet or number style and pattern of numbering [numId] at [level]. */
    private fun numberingOf(numId: BigInteger, level: Int): Pair<ListKind, String?>? {
        if (numId == BigInteger.ZERO) return null
        return runCatching {
            val numbering = doc.numbering ?: return null
            val absId = numbering.getAbstractNumID(numId) ?: return null
            val abs = numbering.getAbstractNum(absId)?.ctAbstractNum ?: return null
            val lvl = abs.lvlList.firstOrNull { it.ilvl?.toInt() == level } ?: abs.lvlList.getOrNull(level) ?: return null
            val kind = when (lvl.numFmt?.`val`?.toString()) {
                "bullet", null -> ListKind.BULLET
                "lowerLetter" -> ListKind.LOWER_LETTER
                "upperLetter" -> ListKind.UPPER_LETTER
                "lowerRoman" -> ListKind.LOWER_ROMAN
                "upperRoman" -> ListKind.UPPER_ROMAN
                else -> ListKind.DECIMAL
            }
            kind to lvl.lvlText?.`val`
        }.getOrNull()
    }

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

    private fun twips(v: Any?): Int = v?.toString()?.toDoubleOrNull()?.toInt() ?: 1440

    /** Page margins (twips: top, right, bottom, left), written into the document's section. */
    private fun applyMargins(m: IntArray) {
        val body = doc.document.body
        val sect = if (body.isSetSectPr) body.sectPr else body.addNewSectPr()
        val pg = if (sect.isSetPgMar) sect.pgMar else sect.addNewPgMar()
        pg.top = BigInteger.valueOf(m[0].toLong()); pg.right = BigInteger.valueOf(m[1].toLong())
        pg.bottom = BigInteger.valueOf(m[2].toLong()); pg.left = BigInteger.valueOf(m[3].toLong())
    }

    /** Text columns of the document's (last) section and the space between them, in twips. */
    private fun columnsNow(): Pair<Int, Int> = runCatching {
        val c = doc.document.body.sectPr?.cols
        val n = c?.takeIf { it.isSetNum }?.num?.toString()?.toIntOrNull() ?: 1
        val gap = c?.takeIf { it.isSetSpace }?.space?.toString()?.toDoubleOrNull()?.toInt() ?: 720
        n.coerceIn(1, 4) to gap
    }.getOrDefault(1 to 720)

    /** Equal columns over the whole section, as Word's Layout ▸ Columns; 1 takes them away. */
    private fun applyColumns(n: Int, gapTwips: Int) {
        val body = doc.document.body
        val sect = if (body.isSetSectPr) body.sectPr else body.addNewSectPr()
        if (n <= 1) { if (sect.isSetCols) sect.unsetCols(); return }
        val c = if (sect.isSetCols) sect.cols else sect.addNewCols()
        while (c.sizeOfColArray() > 0) c.removeCol(0)
        c.num = BigInteger.valueOf(n.coerceIn(2, 4).toLong())
        c.space = BigInteger.valueOf(gapTwips.coerceIn(0, 4000).toLong())
        if (c.isSetEqualWidth) c.unsetEqualWidth() // equal is the default
    }

    /** Reads the current state of the document for the editor. */
    fun read(): WordContent {
        scanMarks()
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
        var sdtN = 0
        val sdts = runCatching { doc.document.body.sdtList.toList() }.getOrDefault(emptyList())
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
                    val merged = runCatching { t.ctTbl.trList.any { tr -> tr.tcList.any { tc -> tc.tcPr?.let { it.isSetGridSpan || it.isSetVMerge || it.isSetHMerge } == true } } }.getOrDefault(true)
                    blocks += WordBlock.Table(index, cells, merged = merged)
                    lastNonParagraph = t
                }
                else -> {
                    flush()
                    // Shown read-only with its text (an index, a cover page…): it is kept exactly as it is.
                    val sdt = element as? org.apache.poi.xwpf.usermodel.XWPFSDT
                    val text = runCatching { sdt?.content?.text }.getOrNull().orEmpty().trim()
                    val toc = runCatching { sdt?.let { it.content.toString(); (it as? org.apache.poi.xwpf.usermodel.XWPFAbstractSDT)?.tag?.contains("TOC", true) == true } }.getOrNull() == true ||
                        text.isNotEmpty() && runCatching { doc.document.body.xmlText().contains("Table of Contents") }.getOrDefault(false) && index < 6
                    val ct = if (sdt != null) sdts.getOrNull(sdtN++) else null
                    val (tocTitle, entries) = if (toc && ct != null) runCatching { tocLines(ct) }.getOrNull() ?: (null to emptyList()) else (null to emptyList())
                    blocks += WordBlock.Opaque(index, element.elementType.name, text, toc, tocTitle, entries)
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
            styleInfo = styleList.filter { it.type == STStyleType.PARAGRAPH && it.name != null && (it.isSetQFormat || headingLevel(it.styleId) > 0) && !it.isSetHidden && !it.isSetSemiHidden }
                .map { st -> val (size, b, i) = styleRun(st.styleId); val (sb, sa) = styleSpacing(st.styleId)
                    StyleInfo(st.styleId, st.name.`val`, headingLevel(st.styleId), size ?: defaultSizePt, b, i, styleColor(st.styleId), sb, sa) },
            margins = runCatching { doc.document.body.sectPr?.pgMar?.let { m -> intArrayOf(twips(m.top), twips(m.right), twips(m.bottom), twips(m.left)) } }.getOrNull(),
            pageSize = runCatching { doc.document.body.sectPr?.pgSz?.takeIf { it.isSetW && it.isSetH }?.let { s -> intArrayOf(twips(s.w), twips(s.h)) } }.getOrNull(),
            columns = columnsNow().first, columnGapTwips = columnsNow().second,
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
        pendingPictures = content.newPictures
        newTexts.forEachIndexed { i, block -> applyTextBlock(textRefs[i], block.paragraphs, warnings) }
        pendingPictures = emptyMap()
        newTables.forEachIndexed { i, block -> applyTable(tableRefs[i].first, tableRefs[i].second, block) }
        applyHeaderFooter(content)
        val nowMargins = runCatching { doc.document.body.sectPr?.pgMar?.let { m -> intArrayOf(twips(m.top), twips(m.right), twips(m.bottom), twips(m.left)) } }.getOrNull()
        content.margins?.let { if (!it.contentEquals(nowMargins)) applyMargins(it) }
        if (content.columns != columnsNow().first) applyColumns(content.columns, content.columnGapTwips)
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
            if (r is XWPFFieldRun || isObjectRun(r)) hasObjects = true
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
            marks = marksBySource[index].orEmpty(),
        ).let { m ->
            // Which list, at which level and how it is numbered (direct numbering first, then the style's).
            val direct = p.numID?.takeIf { it != BigInteger.ZERO }
            val byStyle = if (p.numID == null) styleNumbering(p.style) else null
            val numId = direct ?: byStyle?.first
            val level = p.numIlvl?.toInt() ?: byStyle?.second ?: 0
            val numbering = if (m.isList && numId != null) numberingOf(numId, level) else null
            val ind = if (p.ctp.isSetPPr && p.ctp.pPr.isSetInd) runCatching { p.ctp.pPr.ind.left?.toString()?.toInt() }.getOrNull() else null
            val spacing = p.spacingBetween.takeIf { it > 0 && p.spacingLineRule == org.apache.poi.xwpf.usermodel.LineSpacingRule.AUTO }?.toFloat()
            m.copy(
                listKind = if (m.isList) numbering?.first ?: ListKind.BULLET else null,
                listLevel = if (m.isList) level.coerceIn(0, 8) else 0,
                listId = numId?.toInt() ?: 0,
                listText = numbering?.second,
                indentTwips = if (m.isList) null else ind,
                lineSpacing = spacing,
                styleSizePt = styleRun(p.style).first ?: defaultSizePt,
                styleColor = styleColor(p.style),
            ).let { mm ->
                // Own spacing first, then the style's, then the document's.
                val own = spacingOf(if (p.ctp.isSetPPr) p.ctp.pPr.spacing else null)
                val st = styleSpacing(p.style ?: styleById.values.firstOrNull { it.type == org.openxmlformats.schemas.wordprocessingml.x2006.main.STStyleType.PARAGRAPH && it.isSetDefault && it.default.toString().let { d -> d == "1" || d == "true" || d == "on" } }?.styleId)
                mm.copy(spaceBeforePt = (own.first ?: st.first)?.coerceIn(0f, 72f), spaceAfterPt = (own.second ?: st.second)?.coerceIn(0f, 72f))
            }
        }
    }

    private fun runText(r: XWPFRun): String = buildString {
        val c = r.ctr.newCursor()
        try {
            if (c.toFirstChild()) do {
                when (c.name?.localPart) {
                    "t", "delText" -> if (c.name.localPart == "t") append(c.textValue)
                    "tab", "ptab" -> append('\t')
                    "br", "cr" -> append(if (c.getAttributeText(W_TYPE) == "page") PAGE_BREAK else LINE_BREAK)
                    "noBreakHyphen" -> append('‑')
                    "softHyphen" -> append('­')
                }
            } while (c.toNextSibling())
        } finally {
            c.dispose()
        }
    }

    private fun styleOf(r: XWPFRun): RunStyle = RunStyle(
        vertAlign = vertAlignOf(r),
        link = linkOf(r),
        bold = r.isBold,
        italic = r.isItalic,
        underline = r.underline != UnderlinePatterns.NONE,
        strike = r.isStrikeThrough || r.isDoubleStrikeThrough,
        sizePt = r.fontSizeAsDouble?.toFloat(),
        color = r.color?.takeIf { it.length == 6 }?.toIntOrNull(16),
        font = r.fontFamily,
        highlight = if (r.isHighlighted) HIGHLIGHTS[r.textHightlightColor?.toString()] else null,
    )

    /**
     * Raised or lowered text, read from the XML itself: POI's getter adds an empty (invalid)
     * vertAlign element to every run it looks at.
     */
    private fun vertAlignOf(r: XWPFRun): VertAlign {
        val rPr = r.ctr.rPr ?: return VertAlign.BASELINE
        if (rPr.sizeOfVertAlignArray() == 0) return VertAlign.BASELINE
        return when (runCatching { rPr.getVertAlignArray(0).`val`?.toString() }.getOrNull()) {
            "superscript" -> VertAlign.SUPER; "subscript" -> VertAlign.SUB; else -> VertAlign.BASELINE
        }
    }

    /** Where a hyperlink run points to: its web address, or "#bookmark" inside the document. */
    private fun linkOf(r: XWPFRun): String? {
        if (r !is XWPFHyperlinkRun) return null
        return runCatching { r.getHyperlink(doc)?.url }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: r.anchor?.takeIf { it.isNotBlank() }?.let { "#$it" }
    }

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

    /**
     * An index's title and lines as the file keeps them: level from its TOC1…TOC9 style (or its
     * indent), page number after the last tab. Field codes and deleted text are skipped.
     */
    private fun tocLines(ct: org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtBlock): Pair<String?, List<WordBlock.TocEntry>> {
        val paras = ct.sdtContent?.pList.orEmpty()
        var title: String? = null
        val out = ArrayList<WordBlock.TocEntry>()
        paras.forEachIndexed { i, p ->
            val sb = StringBuilder()
            var link = false
            run {
                // Walk every element inside the paragraph, in order.
                val walk = p.newCursor()
                try {
                    var depth = 0
                    while (true) {
                        val tok = walk.toNextToken()
                        if (tok == org.apache.xmlbeans.XmlCursor.TokenType.START) {
                            depth++
                            when (walk.name.localPart) {
                                "t" -> sb.append(walk.textValue)
                                "tab" -> if (walk.name.namespaceURI == wNs && depth > 1) sb.append('\t')
                                "hyperlink" -> link = true
                                "instrText", "delText", "pPr", "rPr" -> { walk.toEndToken(); depth-- }
                            }
                        } else if (tok == org.apache.xmlbeans.XmlCursor.TokenType.END) {
                            if (depth == 0) break
                            depth--
                        } else if (tok == org.apache.xmlbeans.XmlCursor.TokenType.ENDDOC || tok == org.apache.xmlbeans.XmlCursor.TokenType.NONE) break
                    }
                } finally { walk.dispose() }
            }
            val raw = sb.toString()
            if (raw.isBlank()) return@forEachIndexed
            val style = p.pPr?.pStyle?.`val`.orEmpty()
            val styleName = (styleNames[style] ?: style).lowercase().replace(" ", "")
            val level = Regex("""toc(\d)""").find(styleName)?.groupValues?.get(1)?.toIntOrNull()
                ?: p.pPr?.ind?.left?.toString()?.toIntOrNull()?.let { it / 440 + 1 }?.coerceIn(1, 9)
            val tab = raw.lastIndexOf('\t')
            val page = if (tab >= 0) raw.substring(tab + 1).trim().takeIf { it.isNotEmpty() && it.length <= 6 } else null
            val text = (if (page != null) raw.substring(0, tab) else raw).replace('\t', ' ').trim()
            // The first line, without a link, number or entry style, is the index's own title.
            if (out.isEmpty() && title == null && !link && page == null && level == null && i == 0) { title = text; return@forEachIndexed }
            if (text.isNotEmpty()) out += WordBlock.TocEntry(level ?: 1, text, page)
        }
        return title to out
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

    /**
     * When set, edits are written as Word's tracked changes by this author (insertions and
     * deletions with the date), so they can be accepted or rejected later, here or in Word.
     */
    var trackAuthor: String? = null

    /** Whether the document asks to keep tracking changes (Word's «Track changes» switch). */
    var tracksRevisions: Boolean
        get() = runCatching { doc.isTrackRevisions }.getOrDefault(false)
        set(v) { runCatching { doc.isTrackRevisions = v } }

    private var trackSeq = 0
    private fun trackId(): java.math.BigInteger = java.math.BigInteger.valueOf(900_000L + (System.currentTimeMillis() / 1000 % 100_000) * 10 + trackSeq++)
    private fun nowCal(): java.util.Calendar = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))

    /** A paragraph simple enough to rewrite with marks: plain runs, no earlier marks, fields, links or pictures. */
    private fun trackable(p: XWPFParagraph): Boolean {
        val x = p.ctp.xmlText()
        if (listOf("<w:ins", "<w:del ", "<w:del>", "w:fldChar", "w:fldSimple", "w:hyperlink", "w:drawing", "w:pict", "w:object", "w:moveFrom", "w:moveTo").any { it in x }) return false
        return p.runs.all { it.embeddedPictures.isEmpty() && !isObjectRun(it) && it !is XWPFHyperlinkRun && it !is XWPFFieldRun }
    }

    private class Seg(val kind: Int, val text: StringBuilder, val style: RunStyle?, val rPr: CTRPr?) // kind: 0 same, 1 added, 2 deleted

    /** Rewrites [p] so its old text becomes [after]'s, with what was added and deleted marked. */
    private fun trackedRewrite(p: XWPFParagraph, after: WordParagraph?, fromNothing: Boolean = false) {
        val author = trackAuthor ?: return
        val runs = p.runs.toList()
        val oldChars = ArrayList<Triple<Char, RunStyle, CTRPr?>>()
        if (!fromNothing) for (r in runs) { val st = styleOf(r); val rp = r.ctr.rPr?.copy() as CTRPr?; for (ch in runText(r)) oldChars += Triple(ch, st, rp) }
        val newText = after?.text.orEmpty()
        val newStyles = after?.runs?.flatMap { r -> List(r.text.length) { r.style } }.orEmpty()
        // Word by word, so the marks read naturally ("casa" → "piso", not letters scattered).
        fun tokens(s: String): List<IntRange> { val out = ArrayList<IntRange>(); var i = 0
            while (i < s.length) { val start = i; val word = s[i].isLetterOrDigit(); i++; while (i < s.length && s[i].isLetterOrDigit() == word && word) i++; out += start until i }
            return out }
        val oldS = oldChars.map { it.first }.joinToString("")
        val a = tokens(oldS); val b = tokens(newText)
        val lcs = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.size - 1 downTo 0) for (j in b.size - 1 downTo 0)
            lcs[i][j] = if (oldS.substring(a[i]) == newText.substring(b[j])) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        val segs = ArrayList<Seg>()
        fun put(kind: Int, ch: Char, st: RunStyle?, rp: CTRPr?) {
            val l = segs.lastOrNull()
            if (l != null && l.kind == kind && l.style == st && (kind != 2 || l.rPr?.xmlText() == rp?.xmlText())) l.text.append(ch) else segs += Seg(kind, StringBuilder().append(ch), st, rp)
        }
        // Mostly rewritten: the old sentence struck out whole and the new one added whole (easier to read).
        fun words(t: List<IntRange>, s: String) = t.count { r -> s[r.first].isLetterOrDigit() }
        val commonWords = run { var n = 0; var x = 0; var y = 0
            while (x < a.size && y < b.size) { if (oldS.substring(a[x]) == newText.substring(b[y])) { if (oldS[a[x].first].isLetterOrDigit()) n++; x++; y++ } else if (lcs[x + 1][y] >= lcs[x][y + 1]) x++ else y++ }; n }
        val whole = a.isNotEmpty() && b.isNotEmpty() && commonWords * 2 < maxOf(words(a, oldS), words(b, newText))
        var i = 0; var j = 0
        if (whole) {
            for (k in oldChars.indices) put(2, oldChars[k].first, oldChars[k].second, oldChars[k].third)
            for (k in newText.indices) put(1, newText[k], newStyles.getOrNull(k), null)
            i = a.size; j = b.size
        }
        while (i < a.size || j < b.size) when {
            i < a.size && j < b.size && oldS.substring(a[i]) == newText.substring(b[j]) -> { for (k in b[j]) put(0, newText[k], newStyles.getOrNull(k), null); i++; j++ }
            j < b.size && (i == a.size || lcs[i][j + 1] >= lcs[i + 1][j]) -> { for (k in b[j]) put(1, newText[k], newStyles.getOrNull(k), null); j++ }
            else -> { for (k in a[i]) put(2, oldChars[k].first, oldChars[k].second, oldChars[k].third); i++ }
        }
        val baseRPr = runs.firstOrNull()?.ctr?.rPr?.copy() as CTRPr?
        while (p.runs.isNotEmpty()) p.removeRun(0)
        val scratch = doc.createParagraph()
        try {
            val c = p.ctp.newCursor()
            try {
                c.toEndToken()
                for (sg in segs) {
                    val tr = scratch.createRun()
                    if (sg.kind == 2) {
                        sg.rPr?.let { tr.ctr.rPr = it.copy() as CTRPr }
                        tr.ctr.addNewDelText().apply { stringValue = sg.text.toString(); space = org.apache.xmlbeans.impl.xb.xmlschema.SpaceAttribute.Space.PRESERVE }
                    } else {
                        baseRPr?.let { tr.ctr.rPr = it.copy() as CTRPr }
                        sg.style?.let { applyStyle(tr, it, tr.ctr.rPr) }
                        setRunText(tr, sg.text.toString())
                    }
                    if (sg.kind == 0) { tr.ctr.newCursor().let { src -> src.copyXml(c); src.dispose() } }
                    else {
                        c.beginElement(wq(if (sg.kind == 1) "ins" else "del"))
                        c.insertAttributeWithValue(wq("id"), trackId().toString())
                        c.insertAttributeWithValue(wq("author"), author)
                        c.insertAttributeWithValue(wq("date"), java.time.Instant.now().toString().substringBefore('.') + "Z")
                        tr.ctr.newCursor().let { src -> src.copyXml(c); src.dispose() }
                        c.toNextToken()
                    }
                }
            } finally { c.dispose() }
        } finally { doc.removeBodyElement(doc.getPosOfParagraph(scratch)) }
    }

    /** The paragraph's mark itself added or deleted (a whole new or removed paragraph). */
    private fun markParagraph(p: XWPFParagraph, added: Boolean) {
        val author = trackAuthor ?: return
        val pPr = p.ctp.pPr ?: p.ctp.addNewPPr()
        val rPr = pPr.rPr ?: pPr.addNewRPr()
        val t = if (added) rPr.addNewIns() else rPr.addNewDel()
        t.id = trackId(); t.author = author; t.date = nowCal()
    }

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
                    if (trackAuthor != null && before.text != edited[op.n].text) {
                        if (trackable(p)) {
                            writeParagraphProps(p, edited[op.n], before)
                            trackedRewrite(p, edited[op.n])
                        } else { warnings.merge("not_tracked", 1, Int::plus); updateParagraph(p, before, edited[op.n], warnings) }
                    } else updateParagraph(p, before, edited[op.n], warnings)
                    anchor = p
                }
                is Op.Delete -> {
                    val p = orig[op.o].first
                    if (trackAuthor != null && trackable(p)) {
                        // Kept, struck through as deleted, until someone accepts it.
                        trackedRewrite(p, null); markParagraph(p, added = false)
                        anchor = p
                    } else {
                        if (orig[op.o].second.hasObjects) warnings.merge("objects_removed", 1, Int::plus)
                        doc.removeBodyElement(doc.getPosOfParagraph(p))
                    }
                }
                is Op.Insert -> {
                    val template = anchor ?: orig.firstOrNull()?.first
                    val p = insertParagraphAfter(anchor, ref)
                    if (template != null && template.ctp.isSetPPr) p.ctp.pPr = template.ctp.pPr.copy() as org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr
                    // Like pressing Enter in Word: the new paragraph continues the text just before it.
                    val baseRPr = template?.runs?.lastOrNull { !isObjectRun(it) && runText(it).isNotEmpty() }?.ctr?.rPr
                    writeParagraphProps(p, edited[op.n], null)
                    writeRuns(p, edited[op.n].runs, baseRPr, 0, edited[op.n].pictureIds)
                    if (trackAuthor != null && trackable(p)) { trackedRewrite(p, edited[op.n], fromNothing = true); markParagraph(p, added = true) }
                    anchor = p
                }
            }
        }
    }

    private fun updateParagraph(p: XWPFParagraph, before: WordParagraph, after: WordParagraph, warnings: MutableMap<String, Int>) {
        if (before.align != after.align || before.styleId != after.styleId || before.isList != after.isList || before.listKind != after.listKind ||
            before.listLevel != after.listLevel || before.listId != after.listId || before.indentTwips != after.indentTwips || before.lineSpacing != after.lineSpacing) {
            writeParagraphProps(p, after, before)
        }
        if (before.runs == after.runs) return // byte-identical runs: nothing to do
        editInPlace(p, after.text, after.runs.flatMap { r -> List(r.text.length) { r.style } }, after.pictureIds)
    }

    /** A piece of the original paragraph: one character (or one picture) and the run that holds it. */
    private class Tok(val ch: Char, val run: XWPFRun, val picId: Long? = null)

    /**
     * Edits the paragraph where it changed, keeping everything else as it was.
     *
     * Each original run keeps its own properties (character style, superscript, language,
     * spacing… also what the editor cannot show), footnote and comment marks, fields,
     * bookmarks and links stay exactly where they were, and new text takes the format of
     * the character before it, as when typing in Word. Only the formatting the editor shows
     * ([RunStyle]) is changed, and only where the person changed it.
     *
     * [styles] gives the style of every character of [text]; null keeps each run's own
     * (plain-text fields: header, footer, table cells). With null [pictureIds] pictures are
     * left alone and are not part of [text].
     */
    private fun editInPlace(p: XWPFParagraph, text: String, styles: List<RunStyle>?, pictureIds: List<Long>?, withPictures: Boolean = true) {
        val runs = p.runs.toList()
        val own = runs.associateWith { styleOf(it) }
        val ownRPr = runs.associateWith { it.ctr.rPr?.copy() as CTRPr? }
        val before = mutableListOf<Tok>()
        for (r in runs) {
            if (withPictures) for (pic in r.embeddedPictures) before += Tok(PICTURE, r, runCatching { pictureId(pic.pictureData.data) }.getOrNull())
            for (ch in runText(r)) before += Tok(ch, r)
        }
        val ids = ArrayDeque(pictureIds.orEmpty())
        val afterPic = text.map { if (it == PICTURE) ids.removeFirstOrNull() else null }
        fun same(b: Tok, k: Int) = b.ch == text[k] && (b.ch != PICTURE || afterPic[k] == null || b.picId == null || b.picId == afterPic[k])
        var pre = 0
        while (pre < before.size && pre < text.length && same(before[pre], pre)) pre++
        var suf = 0
        while (suf < before.size - pre && suf < text.length - pre && same(before[before.size - 1 - suf], text.length - 1 - suf)) suf++

        // The changed middle is aligned character by character (pictures by their content), so a
        // picture that stays is recognised even when text around it was deleted and retyped.
        val bm = before.size - pre - suf; val am = text.length - pre - suf
        val steps = mutableListOf<Pair<Int, Int>>() // (before index or -1, after index or -1)
        for (k in 0 until pre) steps += k to k
        if (bm.toLong() * am <= 2_000_000L) {
            val lcs = Array(bm + 1) { IntArray(am + 1) }
            for (i in bm - 1 downTo 0) for (j in am - 1 downTo 0)
                lcs[i][j] = if (same(before[pre + i], pre + j)) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
            var i = 0; var j = 0
            while (i < bm || j < am) when {
                i < bm && j < am && same(before[pre + i], pre + j) -> { steps += (pre + i) to (pre + j); i++; j++ }
                j < am && (i == bm || lcs[i][j + 1] >= lcs[i + 1][j]) -> { steps += -1 to (pre + j); j++ }
                else -> { steps += (pre + i) to -1; i++ }
            }
        } else {
            for (i in 0 until bm) steps += (pre + i) to -1
            for (j in 0 until am) steps += -1 to (pre + j)
        }
        for (k in 0 until suf) steps += (before.size - suf + k) to (text.length - suf + k)

        // What each run holds afterwards: its characters (with the style they should have) in order.
        val holds = LinkedHashMap<XWPFRun, MutableList<Pair<Char, RunStyle?>>>()
        runs.forEach { holds[it] = mutableListOf() }
        val keptPictures = HashMap<XWPFRun, Int>()
        val gone = mutableListOf<Tok>()
        val added = mutableListOf<Pair<Char, RunStyle?>>()
        val newPics = mutableListOf<Long?>()
        var lastRun: XWPFRun? = null
        steps.forEachIndexed { n, (bi, ai) ->
            when {
                bi >= 0 && ai >= 0 -> {
                    val t = before[bi]
                    if (t.ch == PICTURE) keptPictures.merge(t.run, 1, Int::plus)
                    else { holds.getValue(t.run) += t.ch to styles?.getOrNull(ai); lastRun = t.run }
                }
                bi >= 0 -> gone += before[bi]
                else -> {
                    if (text[ai] == PICTURE) { newPics += afterPic[ai]; return@forEachIndexed }
                    // New text goes into the run of the character before it (as when typing), but not
                    // into the end of a link: typing right after a link is ordinary text, as in Word.
                    val next = steps.drop(n + 1).firstOrNull { it.first >= 0 && before[it.first].ch != PICTURE }?.let { before[it.first].run }
                    val prev = lastRun
                    val host = when {
                        prev != null && !(prev is XWPFHyperlinkRun && next != null && next != prev && next !is XWPFHyperlinkRun) -> prev
                        next != null -> next
                        else -> runs.lastOrNull { it.embeddedPictures.isEmpty() && !isObjectRun(it) }
                    }
                    if (host != null) { holds.getValue(host) += text[ai] to styles?.getOrNull(ai); lastRun = host }
                    else added += text[ai] to styles?.getOrNull(ai)
                }
            }
        }
        // A picture "deleted" here and "added" there is the same picture moved: keep it rather than lose it.
        val readded = newPics.filterNotNull().toMutableList()
        val gonePictures = gone.filter { it.ch == PICTURE && !(it.picId != null && readded.remove(it.picId)) }.map { it.run }.toSet()

        // Realise it: rewrite runs whose text or format changed; split a run where its format now differs.
        for (r in runs) {
            val chars = holds.getValue(r)
            val hadText = runText(r)
            val hasPictures = withPictures && r.embeddedPictures.isNotEmpty()
            if (r in gonePictures && (keptPictures[r] ?: 0) == 0 && chars.isEmpty()) { p.removeRun(p.runs.indexOf(r)); continue }
            val segments = mutableListOf<Pair<RunStyle?, StringBuilder>>()
            for ((ch, st) in chars) {
                val last = segments.lastOrNull()
                if (last != null && last.first == st) last.second.append(ch) else segments += st to StringBuilder().append(ch)
            }
            val unchanged = segments.size <= 1 && chars.joinToString("") { it.first.toString() } == hadText &&
                (segments.isEmpty() || segments[0].first == null || segments[0].first == own[r])
            if (unchanged) continue
            if (segments.isEmpty()) {
                // Nothing left in this run: plain runs go, runs holding a picture or a mark keep it.
                if (!hasPictures && !isObjectRun(r) && r !is XWPFHyperlinkRun && r !is XWPFFieldRun) p.removeRun(p.runs.indexOf(r))
                else setRunText(r, "")
                continue
            }
            var at = p.runs.indexOf(r)
            segments.forEachIndexed { i, (st, sb) ->
                val want = st ?: own.getValue(r)
                val target: XWPFRun = if (i == 0 && want.link == own.getValue(r).link) r else {
                    if (i == 0) setRunText(r, "")
                    // Another format inside the run: a new run right after it, with the run's own properties.
                    newRunAt(p, ++at, want.link).also { nr -> ownRPr[r]?.let { nr.ctr.rPr = it.copy() as CTRPr } }
                }
                if (target !== r || want != own[r]) applyStyle(target, want, target.ctr.rPr)
                if (target !== r && want.link != null && want.link != own.getValue(r).link) looksLikeLink(target, want)
                setRunText(target, sb.toString())
            }
            if (segments.first().first?.link != own.getValue(r).link && segments.first().first != null && runText(r).isEmpty() &&
                !hasPictures && !isObjectRun(r) && r !is XWPFHyperlinkRun) p.removeRun(p.runs.indexOf(r))
        }
        // Text with nowhere to go (the paragraph had no text run) and new pictures: at the end.
        if (added.isNotEmpty()) writeRuns(p, groupRuns(added), null, p.runs.size)
        newPics.forEach { id -> id?.let { pendingPictures[it] }?.let { pic -> addPictureRun(p.insertNewRun(p.runs.size), pic) } }
    }

    private fun groupRuns(chars: List<Pair<Char, RunStyle?>>): List<TextRun> {
        val out = mutableListOf<TextRun>()
        for ((ch, st) in chars) {
            val s = st ?: RunStyle()
            val last = out.lastOrNull()
            if (last != null && last.style == s) out[out.lastIndex] = TextRun(last.text + ch, s) else out += TextRun(ch.toString(), s)
        }
        return out
    }

    /** A new run at [pos]: a link run when [link] is set. */
    private fun newRunAt(p: XWPFParagraph, pos: Int, link: String?): XWPFRun {
        val at = pos.coerceIn(0, p.runs.size)
        if (link == null) return p.insertNewRun(at)
        val r = if (link.startsWith("#")) {
            // A jump inside the document (bookmark): w:hyperlink with an anchor, no relationship.
            p.insertNewHyperlinkRun(at, "").also { (it as? XWPFHyperlinkRun)?.ctHyperlink?.let { h -> if (h.isSetId) h.unsetId(); h.anchor = link.removePrefix("#") } }
        } else p.insertNewHyperlinkRun(at, link)
        return r
    }

    /** A new link looks like one in Word: the document's Hyperlink character style, or blue underlined text. */
    private fun looksLikeLink(r: XWPFRun, s: RunStyle) {
        if (doc.styles?.styleExist("Hyperlink") == true) { r.style = "Hyperlink"; return }
        if (s.color == null) r.color = "0563C1"
        if (!s.underline) r.underline = UnderlinePatterns.SINGLE
    }

    private fun addPictureRun(r: XWPFRun, pic: NewPicture) {
        r.addPicture(java.io.ByteArrayInputStream(pic.bytes),
            if (pic.png) org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG else org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_JPEG,
            if (pic.png) "image.png" else "image.jpg",
            org.apache.poi.util.Units.toEMU(pic.widthPt), org.apache.poi.util.Units.toEMU(pic.heightPt))
    }

    /** Pictures added in the editor, available while [apply] runs. */
    private var pendingPictures: Map<Long, NewPicture> = emptyMap()

    /**
     * Replaces the text of a run, in order (text, tabs, line and page breaks), leaving
     * everything else in it (marks, drawings) untouched.
     */
    private fun setRunText(r: XWPFRun, text: String) {
        // Remove the old text pieces (only those: marks and drawings stay).
        r.ctr.newCursor().let { c ->
            try {
                if (c.toFirstChild()) while (true) {
                    if (c.name?.localPart in TEXT_PARTS) {
                        c.removeXml()
                        while (!c.isStart && !c.isEnd && !c.isEnddoc) c.toNextToken()
                        if (!c.isStart) break
                        continue
                    }
                    if (!c.toNextSibling()) break
                }
            } finally { c.dispose() }
        }
        val c = r.ctr.newCursor()
        try {
            c.toEndToken()
            val sb = StringBuilder()
            fun element(local: String, type: String? = null) {
                c.beginElement(javax.xml.namespace.QName(W_NS, local, "w"))
                if (type != null) c.insertAttributeWithValue(W_TYPE, type)
                c.toNextToken()
            }
            fun flush() {
                if (sb.isEmpty()) return
                c.beginElement(javax.xml.namespace.QName(W_NS, "t", "w"))
                if (sb.first().isWhitespace() || sb.last().isWhitespace()) c.insertAttributeWithValue(javax.xml.namespace.QName("http://www.w3.org/XML/1998/namespace", "space", "xml"), "preserve")
                c.insertChars(sb.toString())
                c.toNextToken()
                sb.clear()
            }
            for (ch in text) when (ch) {
                '\t' -> { flush(); element("tab") }
                LINE_BREAK, '\n' -> { flush(); element("br") }
                PAGE_BREAK -> { flush(); element("br", "page") }
                else -> sb.append(ch)
            }
            flush()
        } finally {
            c.dispose()
        }
    }

    private fun writeParagraphProps(p: XWPFParagraph, m: WordParagraph, before: WordParagraph?) {
        writeAlignStyleList(p, m)
        // List style and level: the same list keeps its numbering; another style gets its own.
        if (m.isList) {
            val kind = m.listKind ?: ListKind.BULLET
            val level = m.listLevel.coerceIn(0, 8)
            val direct = p.numID?.takeIf { it != BigInteger.ZERO }
            val viaStyle = if (direct == null) styleNumbering(p.style) else null
            val current = direct ?: viaStyle?.first
            val known = m.listId.takeIf { it > 0 }?.let { BigInteger.valueOf(it.toLong()) }
            val numId = when {
                known != null && numberingOf(known, level)?.first == kind -> known
                current != null && numberingOf(current, level)?.first == kind -> current
                else -> newList(kind, m.listId)
            }
            if (numId != viaStyle?.first || level != (viaStyle?.second ?: 0) || direct != null) {
                p.numID = numId
                p.setNumILvl(BigInteger.valueOf(level.toLong()))
            }
        }
        // Left indent (lists are indented by their level instead).
        if (!m.isList && m.indentTwips != before?.indentTwips) {
            val ppr = if (p.ctp.isSetPPr) p.ctp.pPr else p.ctp.addNewPPr()
            val ind = m.indentTwips
            if (ind == null || ind <= 0) { if (ppr.isSetInd && ppr.ind.isSetLeft) ppr.ind.unsetLeft() }
            else (if (ppr.isSetInd) ppr.ind else ppr.addNewInd()).left = BigInteger.valueOf(ind.toLong())
        }
        // Line spacing (multiples of single).
        if (m.lineSpacing != before?.lineSpacing) {
            val sp = m.lineSpacing
            if (sp == null) { if (p.ctp.isSetPPr && p.ctp.pPr.isSetSpacing && p.ctp.pPr.spacing.isSetLine) { p.ctp.pPr.spacing.unsetLine(); if (p.ctp.pPr.spacing.isSetLineRule) p.ctp.pPr.spacing.unsetLineRule() } }
            else p.setSpacingBetween(sp.toDouble(), org.apache.poi.xwpf.usermodel.LineSpacingRule.AUTO)
        }
    }

    /** Lists made in the editor: one numbering per list (so a new list starts at 1), by the editor's list id. */
    private val newLists = HashMap<Int, BigInteger>()

    private fun newList(kind: ListKind, editorId: Int): BigInteger {
        val key = if (editorId < 0) editorId else Int.MIN_VALUE + kind.ordinal
        newLists[key]?.let { if (numberingOf(it, 0)?.first == kind || kind != ListKind.BULLET) return it }
        val numbering = doc.numbering ?: doc.createNumbering()
        val abs = CTAbstractNum.Factory.newInstance()
        val absId = BigInteger.valueOf(9100L + (numbering.abstractNums.size) + kind.ordinal * 100L)
        abs.abstractNumId = absId
        for (l in 0..8) {
            val lvl = abs.addNewLvl()
            lvl.ilvl = BigInteger.valueOf(l.toLong())
            lvl.addNewStart().`val` = BigInteger.ONE
            val (fmt, text) = when (kind) {
                ListKind.BULLET -> STNumberFormat.BULLET to listOf("•", "◦", "▪")[l % 3]
                ListKind.DECIMAL -> when (l % 3) { 0 -> STNumberFormat.DECIMAL to "%${l + 1}."; 1 -> STNumberFormat.LOWER_LETTER to "%${l + 1}."; else -> STNumberFormat.LOWER_ROMAN to "%${l + 1}." }
                ListKind.LOWER_LETTER -> STNumberFormat.LOWER_LETTER to "%${l + 1})"
                ListKind.UPPER_LETTER -> STNumberFormat.UPPER_LETTER to "%${l + 1}."
                ListKind.LOWER_ROMAN -> STNumberFormat.LOWER_ROMAN to "%${l + 1}."
                ListKind.UPPER_ROMAN -> STNumberFormat.UPPER_ROMAN to "%${l + 1}."
            }
            lvl.addNewNumFmt().`val` = fmt
            lvl.addNewLvlText().`val` = text
            lvl.addNewLvlJc().`val` = org.openxmlformats.schemas.wordprocessingml.x2006.main.STJc.LEFT
            val ind = lvl.addNewPPr().addNewInd()
            ind.left = BigInteger.valueOf(720L * (l + 1)); ind.hanging = BigInteger.valueOf(360)
        }
        val id = numbering.addAbstractNum(org.apache.poi.xwpf.usermodel.XWPFAbstractNum(abs, numbering))
        val numId = numbering.addNum(id)
        // A new list starts at 1 even if another list uses the same look.
        runCatching { numbering.getNum(numId).ctNum.addNewLvlOverride().apply { ilvl = BigInteger.ZERO; addNewStartOverride().`val` = BigInteger.ONE } }
        newLists[key] = numId
        return numId
    }

    private fun writeAlignStyleList(p: XWPFParagraph, m: WordParagraph) {
        when (m.align) {
            // Start of the line: whatever the style says (left, or right in right-to-left text).
            Align.START -> if (p.ctp.isSetPPr && p.ctp.pPr.isSetJc) p.ctp.pPr.unsetJc()
            Align.CENTER -> p.alignment = ParagraphAlignment.CENTER
            Align.END -> p.alignment = ParagraphAlignment.RIGHT
            Align.JUSTIFY -> p.alignment = ParagraphAlignment.BOTH
        }
        if (m.styleId != null) p.style = m.styleId
        else if (p.ctp.isSetPPr && p.ctp.pPr.isSetPStyle) p.ctp.pPr.unsetPStyle()
        val byStyle = p.style in numberedStyles
        // A list switched off earlier with numId 0 comes back from its style.
        if (m.isList && byStyle && p.numID == BigInteger.ZERO) p.ctp.pPr.unsetNumPr()
        val direct = p.numID != null && p.numID != BigInteger.ZERO
        if (m.isList && !direct && !byStyle && m.listKind == null) p.numID = bulletNumbering()
        if (!m.isList && direct) p.ctp.pPr.unsetNumPr()
        // A list that comes from the paragraph style is switched off with numId 0, as Word does.
        if (!m.isList && byStyle) {
            val ppr = if (p.ctp.isSetPPr) p.ctp.pPr else p.ctp.addNewPPr()
            val np = if (ppr.isSetNumPr) ppr.numPr else ppr.addNewNumPr()
            (np.numId ?: np.addNewNumId()).`val` = BigInteger.ZERO
        }
    }

    private fun writeRuns(p: XWPFParagraph, runs: List<TextRun>, base0: CTRPr?, startPos: Int, pictureIds: List<Long>? = null) {
        // The neighbour's properties are a template (font, language…), but its character style and
        // raised/lowered position belong to that word, not to the new text.
        val base = (base0?.copy() as CTRPr?)?.apply {
            while (sizeOfRStyleArray() > 0) removeRStyle(0)
            while (sizeOfVertAlignArray() > 0) removeVertAlign(0)
        }
        val ids = ArrayDeque(pictureIds.orEmpty())
        var pos = startPos
        for (run in runs) {
            // Pictures added in the editor become their own runs, in place.
            val parts = run.text.split(PICTURE)
            parts.forEachIndexed { i, part ->
                if (part.isNotEmpty()) {
                    val r = newRunAt(p, pos++, run.style.link)
                    if (base != null) r.ctr.rPr = base.copy() as CTRPr
                    applyStyle(r, run.style, base)
                    if (run.style.link != null) looksLikeLink(r, run.style)
                    setRunText(r, part)
                }
                if (i < parts.lastIndex) ids.removeFirstOrNull()?.let { pendingPictures[it] }?.let { pic -> addPictureRun(p.insertNewRun(pos++), pic) }
            }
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
        if (vertAlignOf(r) != s.vertAlign) when (s.vertAlign) {
            VertAlign.SUPER -> r.setVerticalAlignment("superscript")
            VertAlign.SUB -> r.setVerticalAlignment("subscript")
            VertAlign.BASELINE -> r.ctr.rPr?.let { while (it.sizeOfVertAlignArray() > 0) it.removeVertAlign(0) }
        }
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

    private fun applyTable(t: XWPFTable, before: List<List<String>>, block: WordBlock.Table) {
        if (block.deleted) { doc.removeBodyElement(doc.getPosOfTable(t)); return }
        val rowsFrom = block.rowOrigins; val colsFrom = block.colOrigins
        if (rowsFrom == null && colsFrom == null) return applyTable(t, before, block.cells)
        // Rows and columns rebuilt from copies of the originals (each cell keeps its borders, shading,
        // width and text format); new ones copy their neighbour and start empty.
        val ct = t.ctTbl
        val oldRows = ct.trList.map { it.copy() as org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRow }
        if (oldRows.isEmpty()) return
        val rows = rowsFrom ?: oldRows.indices.toList()
        val cols = colsFrom
        val newRows = mutableListOf<org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRow>()
        rows.forEachIndexed { r, o ->
            val fresh = o < 0 || o >= oldRows.size
            val base = (if (!fresh) oldRows[o] else oldRows[rows.take(r).lastOrNull { it in oldRows.indices } ?: (rows.drop(r).firstOrNull { it in oldRows.indices } ?: 0)]).copy() as org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRow
            if (cols != null && !block.merged) {
                val tcs = base.tcList.map { it.copy() as org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTc }
                while (base.sizeOfTcArray() > 0) base.removeTc(0)
                cols.forEachIndexed { c, oc ->
                    val src = tcs.getOrNull(if (oc >= 0) oc else (cols.take(c).lastOrNull { it >= 0 } ?: cols.drop(c).firstOrNull { it >= 0 } ?: 0)) ?: tcs.lastOrNull()
                    val tc = base.addNewTc()
                    if (src != null) tc.set(src)
                    if (oc < 0 && src != null) clearCell(tc)
                }
            }
            if (fresh) base.tcList.forEach { clearCell(it) }
            newRows += base
        }
        while (ct.sizeOfTrArray() > 0) ct.removeTr(0)
        newRows.forEach { ct.addNewTr().set(it) }
        // Column widths follow the columns.
        if (cols != null && !block.merged && ct.tblGrid == null) {
            // No grid in the file (some programs leave it out): one with equal columns, as Word expects.
            val g = ct.addNewTblGrid(); repeat(cols.size) { g.addNewGridCol().w = BigInteger.valueOf((9000 / cols.size.coerceAtLeast(1)).toLong()) }
        } else if (cols != null && !block.merged && ct.tblGrid != null) {
            val widths = ct.tblGrid.gridColList.map { it.w?.toString() }
            while (ct.tblGrid.sizeOfGridColArray() > 0) ct.tblGrid.removeGridCol(0)
            cols.forEachIndexed { c, oc ->
                val w = widths.getOrNull(if (oc >= 0) oc else (cols.take(c).lastOrNull { it >= 0 } ?: 0))
                ct.tblGrid.addNewGridCol().apply { if (w != null) runCatching { this.w = java.math.BigInteger(w) } }
            }
        }
        // Text: only cells whose text changed are rewritten (in place).
        val fresh = XWPFTable(ct, t.body).rows
        block.cells.forEachIndexed { r, row ->
            row.forEachIndexed { c, text ->
                val o = rows.getOrNull(r) ?: -1
                val oc = cols?.getOrNull(c) ?: c
                val was = if (o >= 0 && oc >= 0) before.getOrNull(o)?.getOrNull(oc) else ""
                if (was == text) return@forEachIndexed
                fresh.getOrNull(r)?.getCell(c)?.let { setCellText(it, text) }
            }
        }
    }

    /** An empty copy of a cell: its look stays, its text and pictures go. */
    private fun clearCell(tc: org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTc) {
        while (tc.sizeOfPArray() > 1) tc.removeP(tc.sizeOfPArray() - 1)
        while (tc.sizeOfTblArray() > 0) tc.removeTbl(0)
        if (tc.sizeOfPArray() == 0) tc.addNewP()
        val p = tc.getPArray(0)
        while (p.sizeOfRArray() > 0) p.removeR(0)
        while (p.sizeOfHyperlinkArray() > 0) p.removeHyperlink(0)
    }

    /**
     * Inserts an empty table of [rows] × [cols] after paragraph [paragraph] of text block [block]
     * (as numbered in the last [read]); call [read] again after.
     */
    fun insertTable(block: Int, paragraph: Int, rows: Int, cols: Int): Int {
        val ref = textRefs[block]
        val anchor = ref.paragraphs.getOrNull(paragraph)?.first ?: ref.paragraphs.lastOrNull()?.first
        val cursor = anchor?.ctp?.newCursor()?.also { it.toEndToken(); it.toNextToken() } ?: doc.document.body.newCursor().also { it.toEndToken() }
        val t = try { doc.insertNewTbl(cursor) } finally { cursor.dispose() } ?: doc.createTable()
        val ct = t.ctTbl
        while (ct.sizeOfTrArray() > 0) ct.removeTr(0)
        val pr = if (ct.tblPr != null) ct.tblPr else ct.addNewTblPr()
        if (doc.styles?.styleExist("TableGrid") == true) (if (pr.isSetTblStyle) pr.tblStyle else pr.addNewTblStyle()).`val` = "TableGrid"
        else {
            // No table style in the document: plain single borders, as Word's default table.
            val b = if (pr.isSetTblBorders) pr.tblBorders else pr.addNewTblBorders()
            listOf(b.addNewTop(), b.addNewLeft(), b.addNewBottom(), b.addNewRight(), b.addNewInsideH(), b.addNewInsideV()).forEach {
                it.`val` = org.openxmlformats.schemas.wordprocessingml.x2006.main.STBorder.SINGLE; it.sz = BigInteger.valueOf(4); it.color = "auto"
            }
        }
        (if (pr.isSetTblW) pr.tblW else pr.addNewTblW()).apply { type = org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth.PCT; w = BigInteger.valueOf(5000) }
        val grid = if (ct.tblGrid != null) ct.tblGrid else ct.addNewTblGrid()
        while (grid.sizeOfGridColArray() > 0) grid.removeGridCol(0)
        val colW = 9000 / cols.coerceAtLeast(1)
        repeat(cols) { grid.addNewGridCol().w = BigInteger.valueOf(colW.toLong()) }
        repeat(rows) {
            val tr = ct.addNewTr()
            repeat(cols) { tr.addNewTc().apply { addNewTcPr().addNewTcW().apply { type = org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth.DXA; w = BigInteger.valueOf(colW.toLong()) }; addNewP() } }
        }
        // Word needs a paragraph between two tables and after a table at the very end.
        if (anchor == null || doc.getPosOfTable(t) == doc.bodyElements.size - 1) doc.createParagraph()
        return doc.getPosOfTable(t)
    }

    /**
     * Inserts a table of contents after paragraph [paragraph] of text block [block] (as numbered in
     * the last [read]), built the way Word builds its own: a TOC field inside a content control,
     * one entry per heading of levels 1..[levels] linking to a bookmark on that heading. Word fills
     * in the page numbers when it opens the file (the document asks it to update its fields).
     *
     * @return a new session on the changed document (its parts are re-read), or null when the
     * document has no headings.
     */
    fun insertToc(block: Int, paragraph: Int, title: String, levels: Int = 3): WordSession? {
        // The document's title is not listed (Word's index takes the headings only).
        fun isTitle(m: WordParagraph) = m.styleId != null && (styleNames[m.styleId] ?: m.styleId).equals("title", ignoreCase = true)
        val heads = textRefs.flatMap { it.paragraphs }.filter { (_, m) -> m.headingLevel in 1..levels && m.text.isNotBlank() && !isTitle(m) }
        if (heads.isEmpty()) return null
        val ref = textRefs[block]
        val anchor = ref.paragraphs.getOrNull(paragraph)?.first ?: ref.paragraphs.lastOrNull()?.first
        // Bookmarks on the headings, with ids after the ones the document already has.
        var nextId = runCatching {
            Regex("w:bookmarkStart[^>]*w:id=\"(\\d+)\"").findAll(doc.document.xmlText()).maxOfOrNull { it.groupValues[1].toLong() } ?: 0L
        }.getOrDefault(0L) + 1
        val stamp = (System.currentTimeMillis() % 100_000_000L).toString()
        val entries = heads.mapIndexed { i, (p, m) ->
            val name = "_Toc" + stamp + i.toString().padStart(3, '0')
            val id = BigInteger.valueOf(nextId++)
            p.ctp.addNewBookmarkStart().apply { this.id = id; this.name = name }
            p.ctp.addNewBookmarkEnd().apply { this.id = id }
            Triple(m.headingLevel, m.text.replace(PICTURE.toString(), "").trim(), name)
        }
        fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        val hasTocStyles = doc.styles?.styleExist("TOC1") == true
        val headingStyle = when {
            doc.styles?.styleExist("TOCHeading") == true -> "TOCHeading"
            else -> null
        }
        val w = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        val sb = StringBuilder()
        sb.append("<w:sdt xmlns:w=\"").append(w).append("\"><w:sdtPr><w:tag w:val=\"TOC\"/><w:docPartObj><w:docPartGallery w:val=\"Table of Contents\"/><w:docPartUnique/></w:docPartObj></w:sdtPr><w:sdtContent>")
        sb.append("<w:p>")
        if (headingStyle != null) sb.append("<w:pPr><w:pStyle w:val=\"").append(headingStyle).append("\"/></w:pPr><w:r><w:t>")
        else sb.append("<w:pPr><w:spacing w:before=\"240\" w:after=\"120\"/></w:pPr><w:r><w:rPr><w:b/><w:sz w:val=\"32\"/></w:rPr><w:t>")
        sb.append(esc(title)).append("</w:t></w:r></w:p>")
        entries.forEachIndexed { i, (level, text, name) ->
            sb.append("<w:p><w:pPr>")
            if (hasTocStyles && doc.styles?.styleExist("TOC$level") == true) sb.append("<w:pStyle w:val=\"TOC").append(level).append("\"/>")
            sb.append("<w:tabs><w:tab w:val=\"right\" w:leader=\"dot\" w:pos=\"9350\"/></w:tabs>")
            if (!hasTocStyles) sb.append("<w:spacing w:after=\"60\"/><w:ind w:left=\"").append((level - 1) * 440).append("\"/>")
            sb.append("</w:pPr>")
            if (i == 0) sb.append("<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText xml:space=\"preserve\"> TOC \\o \"1-").append(levels)
                .append("\" \\h \\z \\u </w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>")
            sb.append("<w:hyperlink w:anchor=\"").append(name).append("\" w:history=\"1\"><w:r><w:t xml:space=\"preserve\">").append(esc(text)).append("</w:t></w:r></w:hyperlink>")
            sb.append("</w:p>")
        }
        sb.append("<w:p><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p></w:sdtContent></w:sdt>")
        // The <w:sdt> element itself is dropped on parsing: its children become the new control's.
        val parsed = org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtBlock.Factory.parse(sb.toString(),
            org.apache.xmlbeans.XmlOptions().setLoadReplaceDocumentElement(null))
        val body = doc.document.body
        val sdt = body.addNewSdt(); sdt.set(parsed)
        if (anchor != null) {
            val src = sdt.newCursor(); val dst = anchor.ctp.newCursor()
            try { dst.toEndToken(); dst.toNextToken(); src.moveXml(dst) } finally { src.dispose(); dst.dispose() }
        }
        // Word works out the page numbers on opening.
        runCatching { doc.enforceUpdateFields() }
        val bytes = java.io.ByteArrayOutputStream().also { doc.write(it) }.toByteArray()
        return open(java.io.ByteArrayInputStream(bytes))
    }

    // ---------------------------------------------------------------- comments and tracked changes

    private var marksBySource: Map<Int, List<TextMark>> = emptyMap()
    private var commentQuotes: Map<String, String> = emptyMap()
    private var revisionList: List<WordRevision> = emptyList()

    private val wNs = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private fun wq(local: String) = javax.xml.namespace.QName(wNs, local)

    /** Element names whose content is walked into when looking for runs and marks. */
    private val containers = setOf("hyperlink", "ins", "del", "smartTag", "sdt", "sdtContent", "fldSimple", "customXml", "moveTo", "moveFrom")

    private fun revDate(c: org.apache.xmlbeans.XmlCursor): Long? = c.getAttributeText(wq("date"))?.let {
        runCatching { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.LocalDateTime.parse(it.removeSuffix("Z")).toInstant(java.time.ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }

    /**
     * Finds comment anchors and tracked changes in the body's paragraphs, with their place in each
     * paragraph's text as the editor shows it (the same characters as [toModel] produces).
     */
    private fun scanMarks() {
        val marks = HashMap<Int, MutableList<TextMark>>()
        val quotes = HashMap<String, String>()
        val open = LinkedHashMap<String, StringBuilder>()
        val revs = ArrayList<WordRevision>()
        runCatching {
            doc.bodyElements.forEachIndexed { index, el ->
                if (el !is XWPFParagraph) return@forEachIndexed
                val texts = java.util.IdentityHashMap<Any, String>()
                for (r in el.runs) texts[r.ctr] = PICTURE.toString().repeat(r.embeddedPictures.size) + runText(r)
                val list = ArrayList<TextMark>()
                val starts = HashMap<String, Int>()
                for (id in open.keys) starts[id] = 0 // comments that began in an earlier paragraph
                var offset = 0
                val c = el.ctp.newCursor()
                try {
                    var depth = 0
                    var ok = c.toFirstChild().also { if (it) depth = 1 }
                    while (ok) {
                        val name = c.name?.localPart
                        var descend = false
                        when (name) {
                            "r" -> texts[c.getObject()]?.let { t -> offset += t.length; open.values.forEach { it.append(t) } }
                            "commentRangeStart" -> { val id = c.getAttributeText(wq("id")).orEmpty(); starts[id] = offset; open.getOrPut(id) { StringBuilder() } }
                            "commentRangeEnd" -> {
                                val id = c.getAttributeText(wq("id")).orEmpty()
                                val st = starts.remove(id)
                                if (st != null) list += TextMark(TextMark.Kind.COMMENT, id, st, offset)
                                open.remove(id)?.let { quotes[id] = it.toString().trim() }
                            }
                            "ins", "del" -> {
                                val id = c.getAttributeText(wq("id")).orEmpty()
                                val ins = name == "ins"
                                // The text it holds: for an insertion as shown, for a deletion the deleted words.
                                val sb = StringBuilder()
                                val k = c.newCursor()
                                try {
                                    var d = 0
                                    var more = k.toFirstChild().also { if (it) d = 1 }
                                    while (more) {
                                        val n = k.name?.localPart
                                        if (ins && n == "r") texts[k.getObject()]?.let { sb.append(it) }
                                        if (!ins && n == "delText") sb.append(k.textValue)
                                        more = if ((n in containers || n == "r") && k.toFirstChild()) { d++; true } else {
                                            var moved = false
                                            while (true) { if (k.toNextSibling()) { moved = true; break }; if (d <= 1) break; k.toParent(); d-- }
                                            moved
                                        }
                                    }
                                } finally { k.dispose() }
                                // Paragraph-mark changes (inside pPr) have no text: not listed one by one.
                                if (sb.isNotEmpty()) {
                                    list += TextMark(if (ins) TextMark.Kind.INSERT else TextMark.Kind.DELETE, id, offset, if (ins) offset + sb.length else offset)
                                    revs += WordRevision(id, ins, c.getAttributeText(wq("author")).orEmpty(), revDate(c), sb.toString())
                                }
                                descend = true
                            }
                            else -> descend = name in containers
                        }
                        ok = if (descend && c.toFirstChild()) { depth++; true } else {
                            var moved = false
                            while (true) { if (c.toNextSibling()) { moved = true; break }; if (depth <= 1) break; c.toParent(); depth-- }
                            moved
                        }
                    }
                } finally { c.dispose() }
                // A comment still open goes on into the next paragraph.
                for (id in open.keys) { list += TextMark(TextMark.Kind.COMMENT, id, starts[id] ?: 0, offset); open[id]?.append(' ') }
                if (list.isNotEmpty()) marks[index] = list
            }
        }
        marksBySource = marks; commentQuotes = quotes; revisionList = revs
    }

    /** The document's comments, in order, with the text each one is about. */
    fun comments(): List<WordComment> = runCatching {
        (doc.comments ?: emptyArray()).map { cm ->
            WordComment(cm.id.orEmpty(), cm.author.orEmpty(), runCatching { cm.date?.timeInMillis }.getOrNull(),
                runCatching { cm.text }.getOrNull().orEmpty().trim(), commentQuotes[cm.id].orEmpty())
        }
    }.getOrDefault(emptyList())

    /** Tracked changes (insertions and deletions) of the body, in reading order. */
    fun revisions(): List<WordRevision> = revisionList

    /** Formatting changes that are tracked too (Word records them apart); accepted or rejected with «all». */
    fun formatRevisionCount(): Int = runCatching {
        Regex("<w:(rPrChange|pPrChange)\\b").findAll(doc.document.xmlText()).count()
    }.getOrDefault(0)

    private fun reopened(): WordSession {
        val bytes = java.io.ByteArrayOutputStream().also { doc.write(it) }.toByteArray()
        return open(java.io.ByteArrayInputStream(bytes))
    }

    /** Every element of the body (tables included) with one of [names], in document order. */
    private fun elements(vararg names: String): List<org.apache.xmlbeans.XmlObject> {
        val out = ArrayList<org.apache.xmlbeans.XmlObject>()
        val c = doc.document.body.newCursor()
        try {
            var depth = 0
            var ok = c.toFirstChild().also { if (it) depth = 1 }
            while (ok) {
                if (c.name?.localPart in names && c.name?.namespaceURI == wNs) out += c.getObject()
                ok = if (c.toFirstChild()) { depth++; true } else {
                    var moved = false
                    while (true) { if (c.toNextSibling()) { moved = true; break }; if (depth <= 1) break; c.toParent(); depth-- }
                    moved
                }
            }
        } finally { c.dispose() }
        return out
    }

    /** Puts the children of [e] where [e] is and takes [e] away. */
    private fun unwrap(e: org.apache.xmlbeans.XmlObject) {
        while (true) {
            val ch = e.newCursor()
            if (!ch.toFirstChild()) { ch.dispose(); break }
            val dest = e.newCursor()
            ch.moveXml(dest); ch.dispose(); dest.dispose()
        }
        e.newCursor().apply { removeXml(); dispose() }
    }

    private fun remove(e: org.apache.xmlbeans.XmlObject) = e.newCursor().apply { removeXml(); dispose() }

    /**
     * Accepts or rejects tracked changes: those with an id in [ids], or every one (formatting
     * changes too) when [ids] is null. Accepting keeps an insertion and drops a deletion;
     * rejecting does the opposite.
     * @return a new session on the changed document.
     */
    fun resolveRevisions(ids: Set<String>?, accept: Boolean): WordSession {
        for (e in elements("ins", "del")) {
            val c = e.newCursor()
            val id = c.getAttributeText(wq("id")).orEmpty(); val ins = c.name.localPart == "ins"
            c.dispose()
            if (ids != null && id !in ids) continue
            // Inside a paragraph's own properties (the paragraph mark): only the record goes.
            val inProps = e.newCursor().let { k -> k.toParent(); val n = k.name?.localPart; k.dispose(); n == "rPr" }
            when {
                inProps -> remove(e)
                ins && accept -> unwrap(e)
                ins -> remove(e)
                accept -> remove(e)
                else -> {
                    // A rejected deletion comes back as normal text.
                    for (t in elementsIn(e, "delText")) t.newCursor().apply { setName(wq("t")); dispose() }
                    unwrap(e)
                }
            }
        }
        if (ids == null) for (e in elements("rPrChange", "pPrChange")) {
            if (!accept) {
                // The properties before the change come back.
                val props = e.newCursor().let { k -> k.toParent(); val o = k.getObject(); k.dispose(); o }
                val old = e.newCursor().let { k -> if (k.toFirstChild()) k.getObject().also { k.dispose() } else { k.dispose(); null } }
                val keep = setOf("rPrChange", "pPrChange", "sectPr", "pPrChange")
                val cur = props.newCursor()
                val drop = ArrayList<org.apache.xmlbeans.XmlObject>()
                if (cur.toFirstChild()) do { if (cur.name?.localPart !in keep) drop += cur.getObject() } while (cur.toNextSibling())
                cur.dispose()
                drop.forEach { remove(it) }
                if (old != null) while (true) {
                    val ch = old.newCursor()
                    if (!ch.toFirstChild()) { ch.dispose(); break }
                    val dest = e.newCursor()
                    ch.moveXml(dest); ch.dispose(); dest.dispose()
                }
            }
            remove(e)
        }
        return reopened()
    }

    private fun elementsIn(root: org.apache.xmlbeans.XmlObject, name: String): List<org.apache.xmlbeans.XmlObject> {
        val out = ArrayList<org.apache.xmlbeans.XmlObject>()
        val c = root.newCursor()
        try {
            var depth = 0
            var ok = c.toFirstChild().also { if (it) depth = 1 }
            while (ok) {
                if (c.name?.localPart == name) out += c.getObject()
                ok = if (c.toFirstChild()) { depth++; true } else {
                    var moved = false
                    while (true) { if (c.toNextSibling()) { moved = true; break }; if (depth <= 1) break; c.toParent(); depth-- }
                    moved
                }
            }
        } finally { c.dispose() }
        return out
    }

    /** Removes a comment: its text and its marks in the document. */
    fun deleteComment(id: String): WordSession {
        runCatching {
            val part = doc.docComments
            val i = part?.comments?.indexOfFirst { it.id == id } ?: -1
            if (i >= 0) part!!.removeComment(i)
        }
        for (e in elements("commentRangeStart", "commentRangeEnd", "commentReference")) {
            val c = e.newCursor(); val mine = c.getAttributeText(wq("id")) == id; val ref = c.name.localPart == "commentReference"; c.dispose()
            if (!mine) continue
            if (ref) {
                // The little run that only holds the reference goes with it.
                val run = e.newCursor().let { k -> k.toParent(); val o = k.getObject(); k.dispose(); o }
                val onlyRef = run.newCursor().let { k -> var n = 0; if (k.toFirstChild()) do { if (k.name?.localPart != "rPr") n++ } while (k.toNextSibling()); k.dispose(); n == 1 }
                remove(if (onlyRef) run else e)
            } else remove(e)
        }
        return reopened()
    }

    /**
     * Adds a comment on the characters [start] until [end] of paragraph [paragraph] of text block
     * [block] (as numbered in the last [read]); the whole paragraph when nothing is selected.
     * @return a new session on the changed document.
     */
    fun addComment(block: Int, paragraph: Int, start: Int, end: Int, text: String, author: String): WordSession {
        val p = textRefs.getOrNull(block)?.paragraphs?.getOrNull(paragraph)?.first ?: throw IllegalArgumentException("No paragraph")
        val total = p.runs.sumOf { it.embeddedPictures.size + runText(it).length }
        var a = start.coerceIn(0, total); var b = end.coerceIn(0, total)
        if (a > b) { val t = a; a = b; b = t }
        if (a == b) { a = 0; b = total }
        val part = doc.docComments ?: doc.createComments()
        val nextId = ((part.comments.mapNotNull { it.id?.toIntOrNull() }.maxOrNull() ?: -1) + 1).coerceAtLeast(
            (elements("commentRangeStart").mapNotNull { e -> e.newCursor().let { k -> k.getAttributeText(wq("id")).also { k.dispose() } }?.toIntOrNull() }.maxOrNull() ?: -1) + 1)
        val cm = part.createComment(BigInteger.valueOf(nextId.toLong()))
        cm.author = author.ifBlank { "Matita" }
        cm.initials = author.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "M" }
        cm.date = java.util.Calendar.getInstance()
        cm.createParagraph().createRun().setText(text)
        val id = nextId.toString()
        // Runs are split where the comment begins and ends, so it covers exactly what was chosen.
        splitRunAt(p, a); splitRunAt(p, b)
        val runs = p.ctp.newCursor().let { k ->
            val out = ArrayList<Pair<org.apache.xmlbeans.XmlObject, Int>>()
            val lens = java.util.IdentityHashMap<Any, Int>()
            for (r in XWPFParagraph(p.ctp, p.body).runs) lens[r.ctr] = r.embeddedPictures.size + runText(r).length
            var depth = 0
            var ok = k.toFirstChild().also { if (it) depth = 1 }
            while (ok) {
                val n = k.name?.localPart
                if (n == "r") lens[k.getObject()]?.let { out += k.getObject() to it }
                ok = if (n in containers && k.toFirstChild()) { depth++; true } else {
                    var moved = false
                    while (true) { if (k.toNextSibling()) { moved = true; break }; if (depth <= 1) break; k.toParent(); depth-- }
                    moved
                }
            }
            k.dispose(); out
        }
        var off = 0
        var first: org.apache.xmlbeans.XmlObject? = null; var last: org.apache.xmlbeans.XmlObject? = null
        for ((r, len) in runs) {
            if (len == 0) { off += 0; continue }
            if (first == null && off + len > a) first = r
            if (off < b) last = r
            off += len
        }
        val startAt = first?.newCursor() ?: p.ctp.newCursor().also { k -> if (!k.toFirstChild()) k.toEndToken() }
        startAt.beginElement(wq("commentRangeStart")); startAt.insertAttributeWithValue(wq("id"), id); startAt.dispose()
        val endAt = (last ?: first)?.newCursor()?.also { k -> k.toEndToken(); k.toNextToken() } ?: p.ctp.newCursor().also { k -> k.toEndToken() }
        endAt.beginElement(wq("commentRangeEnd")); endAt.insertAttributeWithValue(wq("id"), id)
        endAt.toEndToken(); endAt.toNextToken()
        endAt.beginElement(wq("r")); endAt.beginElement(wq("commentReference")); endAt.insertAttributeWithValue(wq("id"), id)
        endAt.dispose()
        return reopened()
    }

    /** Splits the run that has character [at] of the paragraph inside it (plain text runs only; otherwise its edge is used). */
    private fun splitRunAt(p: XWPFParagraph, at: Int) {
        var off = 0
        for (r in XWPFParagraph(p.ctp, p.body).runs) {
            val len = r.embeddedPictures.size + runText(r).length
            if (at > off && at < off + len) {
                if (r.embeddedPictures.isNotEmpty()) return
                val k = at - off
                val c = r.ctr.newCursor(); val dest = r.ctr.newCursor()
                dest.toEndToken(); dest.toNextToken()
                c.copyXml(dest); c.dispose(); dest.dispose()
                // The copy (after) loses the first k characters; the original keeps only them.
                val copy = r.ctr.newCursor().let { x -> x.toEndToken(); x.toNextToken(); val o = x.getObject(); x.dispose(); o }
                keepChars(r.ctr, 0, k); keepChars(copy, k, len)
                return
            }
            off += len
        }
    }

    /** Keeps only the characters [from] until [to] of a run (text, tabs and breaks count one each). */
    private fun keepChars(run: org.apache.xmlbeans.XmlObject, from: Int, to: Int) {
        var pos = 0
        val drop = ArrayList<org.apache.xmlbeans.XmlObject>()
        val c = run.newCursor()
        if (c.toFirstChild()) do {
            when (c.name?.localPart) {
                "t" -> {
                    val t = c.textValue; val s0 = pos; val e0 = pos + t.length
                    val a = (from - s0).coerceIn(0, t.length); val b = (to - s0).coerceIn(0, t.length)
                    if (b <= a) drop += c.getObject() else if (a > 0 || b < t.length) {
                        c.textValue = t.substring(a, b)
                        if (c.getAttributeText(javax.xml.namespace.QName("http://www.w3.org/XML/1998/namespace", "space")) == null)
                            c.setAttributeText(javax.xml.namespace.QName("http://www.w3.org/XML/1998/namespace", "space"), "preserve")
                    }
                    pos = e0
                }
                "tab", "ptab", "br", "cr", "noBreakHyphen", "softHyphen" -> { if (pos < from || pos >= to) drop += c.getObject(); pos++ }
            }
        } while (c.toNextSibling())
        c.dispose()
        drop.forEach { remove(it) }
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
            val p = cell.paragraphs.getOrNull(i)
            // Existing lines are edited in place: pictures, marks and each run's format stay.
            if (p != null) { if (p.text != line) editInPlace(p, line, null, null, withPictures = false) }
            else writeRuns(cell.addParagraph(), listOf(TextRun(line)), base, 0)
        }
        for (i in cell.paragraphs.size - 1 downTo lines.size) if (cell.paragraphs[i].runs.none { it.embeddedPictures.isNotEmpty() }) cell.removeParagraph(i)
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
            val p = textParas.getOrNull(i)
            if (p != null) { if (p.text != line) editInPlace(p, line, null, null, withPictures = false) }
            else writeRuns(hf.createParagraph(), listOf(TextRun(line)), base, 0)
        }
        // A line removed from the header goes, unless it holds a picture (a logo).
        textParas.drop(lines.size).filter { p -> p.runs.none { it.embeddedPictures.isNotEmpty() } }.forEach { hf.removeParagraph(it) }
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
        init { io.matita.engine.PoiLimits.ensure() }
        /** In-paragraph line break as represented in the editor. */
        const val LINE_BREAK = ' '

        /** A page break, as seen by the editor (FORM FEED). */
        const val PAGE_BREAK = '\u000C'

        private const val W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        private val W_TYPE = javax.xml.namespace.QName(W_NS, "type")
        private val TEXT_PARTS = setOf("t", "delText", "tab", "ptab", "br", "cr", "noBreakHyphen", "softHyphen")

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

        /**
         * A Word document from one read in another format (OpenDocument, RTF): paragraphs with
         * their look, headings, lists through the editor's own model; tables and pictures in place.
         */
        fun fromImport(d: io.matita.engine.convert.ImportDoc): WordSession {
            val mark = "⁣MATITA-OBJ:"
            val s = createNew()
            val c = s.read()
            val objects = ArrayList<io.matita.engine.convert.ImportDoc.Item>()
            val paras = d.items.map { item ->
                when (item) {
                    is io.matita.engine.convert.ImportDoc.Para -> {
                        val h = if (item.title) 1 else item.heading.coerceIn(0, 3)
                        WordParagraph(-1, item.runs.ifEmpty { listOf(TextRun("")) }, item.align,
                            styleId = if (item.title) "Title" else if (h > 0) "Heading$h" else null, headingLevel = h,
                            isList = item.list != null, listKind = item.list, listLevel = item.listLevel.coerceIn(0, 8), listId = item.listId)
                    }
                    else -> { objects += item; WordParagraph(-1, listOf(TextRun(mark + (objects.size - 1)))) }
                }
            }.ifEmpty { listOf(WordParagraph(-1, listOf(TextRun("")))) }
            s.apply(c.copy(blocks = listOf(WordBlock.Text(paras))))
            // Placeholders become the real tables and pictures.
            for (p in s.doc.paragraphs.toList()) {
                val t = p.text
                if (!t.startsWith(mark)) continue
                when (val o = objects.getOrNull(t.removePrefix(mark).trim().toIntOrNull() ?: -1)) {
                    is io.matita.engine.convert.ImportDoc.Table -> {
                        val cols = o.rows.maxOf { it.size }.coerceAtLeast(1)
                        val tbl = s.doc.insertNewTbl(p.ctp.newCursor())
                        o.rows.forEachIndexed { ri, row ->
                            val tr = if (ri == 0) tbl.getRow(0) else tbl.createRow()
                            while (tr.tableCells.size < cols) tr.addNewTableCell()
                            for (ci in 0 until cols) tr.getCell(ci).text = row.getOrNull(ci).orEmpty()
                        }
                        listOf(org.apache.poi.xwpf.usermodel.XWPFTable.XWPFBorderType.SINGLE).forEach { b ->
                            tbl.setInsideHBorder(b, 4, 0, "BFBFBF"); tbl.setInsideVBorder(b, 4, 0, "BFBFBF")
                            tbl.setTopBorder(b, 4, 0, "BFBFBF"); tbl.setBottomBorder(b, 4, 0, "BFBFBF"); tbl.setLeftBorder(b, 4, 0, "BFBFBF"); tbl.setRightBorder(b, 4, 0, "BFBFBF")
                        }
                        s.doc.removeBodyElement(s.doc.getPosOfParagraph(p))
                    }
                    is io.matita.engine.convert.ImportDoc.Image -> {
                        while (p.runs.isNotEmpty()) p.removeRun(0)
                        p.alignment = ParagraphAlignment.CENTER
                        val k = minOf(1.0, 450.0 / o.widthPt)
                        p.createRun().addPicture(java.io.ByteArrayInputStream(o.bytes),
                            if (o.png) org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG else org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_JPEG,
                            if (o.png) "image.png" else "image.jpg", org.apache.poi.util.Units.toEMU(o.widthPt * k), org.apache.poi.util.Units.toEMU(o.heightPt * k))
                    }
                    else -> {}
                }
            }
            val bytes = java.io.ByteArrayOutputStream().also { s.doc.write(it) }.toByteArray()
            s.close()
            return open(java.io.ByteArrayInputStream(bytes))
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
                // Headings keep air above them, as Word's own do (18 pt before a heading 1).
                val before = when (id) { "Heading1" -> 360; "Heading2" -> 240; "Heading3" -> 200; else -> 0 }
                ppr.addNewSpacing().apply { after = BigInteger.valueOf(if (id.startsWith("Heading")) 80 else 160); line = BigInteger.valueOf(276); if (before > 0) this.before = BigInteger.valueOf(before.toLong()) }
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
