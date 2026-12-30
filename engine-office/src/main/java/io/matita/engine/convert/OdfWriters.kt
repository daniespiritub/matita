// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.convert

import io.matita.engine.sheet.SheetSession
import io.matita.engine.word.Align
import io.matita.engine.word.ListKind
import io.matita.engine.word.RunStyle
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordContent
import io.matita.engine.word.WordSession
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Writes OpenDocument files (LibreOffice's own formats) from what Matita has open. */
object OdfWriters {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        .filter { it == '\t' || it == '\n' || it.code >= 0x20 }

    private fun zip(out: OutputStream, mime: String, content: String, styles: String) {
        ZipOutputStream(out).use { z ->
            // The mimetype comes first and uncompressed, as the format asks.
            val m = mime.toByteArray()
            z.putNextEntry(ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = m.size.toLong(); compressedSize = m.size.toLong(); crc = CRC32().also { it.update(m) }.value })
            z.write(m); z.closeEntry()
            fun put(n: String, s: String) { z.putNextEntry(ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            put("content.xml", content); put("styles.xml", styles)
            put("META-INF/manifest.xml", """<?xml version="1.0" encoding="UTF-8"?><manifest:manifest xmlns:manifest="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0" manifest:version="1.3"><manifest:file-entry manifest:full-path="/" manifest:media-type="$mime"/><manifest:file-entry manifest:full-path="content.xml" manifest:media-type="text/xml"/><manifest:file-entry manifest:full-path="styles.xml" manifest:media-type="text/xml"/></manifest:manifest>""")
        }
    }

    private const val NS = """xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0" xmlns:fo="urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0" xmlns:of="urn:oasis:names:tc:opendocument:xmlns:of:1.2" office:version="1.3""""

    /** A text document (.odt): headings, paragraphs with their look, lists, tables, page breaks. */
    fun writeOdt(c: WordContent, out: OutputStream) {
        val runStyles = LinkedHashMap<RunStyle, String>()
        val paraStyles = LinkedHashMap<String, String>()
        fun rs(s: RunStyle): String? {
            if (s == RunStyle()) return null
            return runStyles.getOrPut(s.copy(link = null)) { "T${runStyles.size + 1}" }
        }
        fun ps(align: Align, breakBefore: Boolean): String? {
            if (align == Align.START && !breakBefore) return null
            val key = "$align/$breakBefore"
            return paraStyles.getOrPut(key) { "P${paraStyles.size + 1}" }
        }
        val body = StringBuilder()
        var openList: Pair<Int, ListKind?>? = null
        fun closeList() { if (openList != null) { body.append("</text:list>"); openList = null } }
        var breakNext = false
        for (b in c.blocks) when (b) {
            is WordBlock.Text -> for (p in b.paragraphs) {
                if (p.text == WordSession.PAGE_BREAK.toString()) { breakNext = true; continue }
                val inner = StringBuilder()
                for (r in p.runs) {
                    val t = esc(r.text.replace(WordSession.PICTURE.toString(), "").replace(WordSession.PAGE_BREAK.toString(), ""))
                        .replace("\t", "<text:tab/>").replace("\n", "<text:line-break/>").replace(Regex(" {2,}")) { m -> " <text:s text:c=\"${m.value.length - 1}\"/>" }
                    if (t.isEmpty()) continue
                    val st = rs(r.style)
                    inner.append(if (st != null) "<text:span text:style-name=\"$st\">$t</text:span>" else t)
                }
                val pst = ps(p.align, breakNext).also { breakNext = false }
                val styleAttr = pst?.let { " text:style-name=\"$it\"" }.orEmpty()
                if (p.isList) {
                    val key = p.listId to p.listKind
                    if (openList != key) { closeList(); body.append("<text:list text:style-name=\"${if (p.listKind == ListKind.BULLET || p.listKind == null) "LB" else "LN"}\">"); openList = key }
                    body.append("<text:list-item><text:p$styleAttr>$inner</text:p></text:list-item>")
                    continue
                }
                closeList()
                if (p.headingLevel > 0) {
                    val named = if (p.styleId.equals("Title", true)) "Title" else "Heading_20_${p.headingLevel}"
                    body.append("<text:h text:style-name=\"${pst ?: named}\" text:outline-level=\"${p.headingLevel}\">$inner</text:h>")
                } else body.append("<text:p$styleAttr>$inner</text:p>")
            }
            is WordBlock.Table -> {
                closeList()
                if (b.deleted) continue
                val cols = b.cells.maxOfOrNull { it.size } ?: 0
                body.append("<table:table table:style-name=\"Tbl\"><table:table-column table:number-columns-repeated=\"$cols\"/>")
                for (row in b.cells) {
                    body.append("<table:table-row>")
                    for (i in 0 until cols) body.append("<table:table-cell table:style-name=\"Cell\" office:value-type=\"string\"><text:p>${esc(row.getOrNull(i).orEmpty())}</text:p></table:table-cell>")
                    body.append("</table:table-row>")
                }
                body.append("</table:table>")
            }
            is WordBlock.Opaque -> { closeList(); if (b.text.isNotBlank()) b.text.split('\n').forEach { body.append("<text:p>${esc(it)}</text:p>") } }
        }
        closeList()
        val auto = StringBuilder()
        for ((s, n) in runStyles) {
            auto.append("<style:style style:name=\"$n\" style:family=\"text\"><style:text-properties")
            if (s.bold) auto.append(" fo:font-weight=\"bold\"")
            if (s.italic) auto.append(" fo:font-style=\"italic\"")
            if (s.underline) auto.append(" style:text-underline-style=\"solid\" style:text-underline-width=\"auto\" style:text-underline-color=\"font-color\"")
            if (s.strike) auto.append(" style:text-line-through-style=\"solid\"")
            s.color?.let { auto.append(" fo:color=\"#%06x\"".format(it and 0xFFFFFF)) }
            s.sizePt?.let { auto.append(" fo:font-size=\"${it}pt\"") }
            s.highlight?.let { auto.append(" fo:background-color=\"#%06x\"".format(it and 0xFFFFFF)) }
            auto.append("/></style:style>")
        }
        for ((k, n) in paraStyles) {
            val (align, br) = k.split('/')
            val a = when (Align.valueOf(align)) { Align.CENTER -> "center"; Align.END -> "end"; Align.JUSTIFY -> "justify"; else -> "start" }
            auto.append("<style:style style:name=\"$n\" style:family=\"paragraph\" style:parent-style-name=\"Standard\"><style:paragraph-properties fo:text-align=\"$a\"${if (br == "true") " fo:break-before=\"page\"" else ""}/></style:style>")
        }
        auto.append("""<style:style style:name="Tbl" style:family="table"><style:table-properties style:width="17cm" table:align="margins"/></style:style><style:style style:name="Cell" style:family="table-cell"><style:table-cell-properties fo:padding="0.1cm" fo:border="0.5pt solid #bfbfbf"/></style:style>""")
        auto.append("""<text:list-style style:name="LB"><text:list-level-style-bullet text:level="1" text:bullet-char="•"><style:list-level-properties text:list-level-position-and-space-mode="label-alignment"><style:list-level-label-alignment text:label-followed-by="listtab" fo:text-indent="-0.6cm" fo:margin-left="1.2cm"/></style:list-level-properties></text:list-level-style-bullet></text:list-style>""")
        auto.append("""<text:list-style style:name="LN"><text:list-level-style-number text:level="1" style:num-format="1" style:num-suffix="."><style:list-level-properties text:list-level-position-and-space-mode="label-alignment"><style:list-level-label-alignment text:label-followed-by="listtab" fo:text-indent="-0.6cm" fo:margin-left="1.2cm"/></style:list-level-properties></text:list-level-style-number></text:list-style>""")
        val content = """<?xml version="1.0" encoding="UTF-8"?><office:document-content $NS><office:automatic-styles>$auto</office:automatic-styles><office:body><office:text>$body</office:text></office:body></office:document-content>"""
        val styles = """<?xml version="1.0" encoding="UTF-8"?><office:document-styles $NS><office:styles>
            <style:style style:name="Standard" style:family="paragraph"><style:paragraph-properties fo:margin-bottom="0.21cm"/><style:text-properties fo:font-size="11pt"/></style:style>
            <style:style style:name="Title" style:family="paragraph" style:parent-style-name="Standard"><style:text-properties fo:font-size="26pt" fo:font-weight="bold"/></style:style>
            <style:style style:name="Heading_20_1" style:display-name="Heading 1" style:family="paragraph" style:parent-style-name="Standard" style:default-outline-level="1"><style:paragraph-properties fo:margin-top="0.6cm"/><style:text-properties fo:font-size="16pt" fo:font-weight="bold" fo:color="#1f3864"/></style:style>
            <style:style style:name="Heading_20_2" style:display-name="Heading 2" style:family="paragraph" style:parent-style-name="Standard" style:default-outline-level="2"><style:paragraph-properties fo:margin-top="0.4cm"/><style:text-properties fo:font-size="14pt" fo:font-weight="bold" fo:color="#2f5496"/></style:style>
            <style:style style:name="Heading_20_3" style:display-name="Heading 3" style:family="paragraph" style:parent-style-name="Standard" style:default-outline-level="3"><style:paragraph-properties fo:margin-top="0.3cm"/><style:text-properties fo:font-size="12pt" fo:font-weight="bold"/></style:style>
            </office:styles></office:document-styles>"""
        zip(out, "application/vnd.oasis.opendocument.text", content, styles)
    }

    /** Excel formula → OpenDocument formula ("SUM(A1:A3,B1)" → "of:=SUM([.A1:.A3];[.B1])"). */
    fun odfFormula(excel: String): String {
        val src = excel.removePrefix("=")
        val out = StringBuilder(); var i = 0; var quoted = false
        val ref = Regex("""^(?:('[^']+'|[A-Za-z_][\w.]*)!)?(\$?[A-Z]{1,3}\$?\d+)(?::(\$?[A-Z]{1,3}\$?\d+))?(?![\w(])""")
        while (i < src.length) {
            val ch = src[i]
            if (ch == '"') { quoted = !quoted; out.append(ch); i++; continue }
            if (!quoted && (i == 0 || !src[i - 1].isLetterOrDigit() && src[i - 1] != '_')) {
                val m = ref.find(src.substring(i))
                if (m != null) {
                    val sheet = m.groupValues[1].removeSurrounding("'")
                    val pre = if (sheet.isNotEmpty()) "'$sheet'" else ""
                    out.append("[").append(pre).append(".").append(m.groupValues[2])
                    if (m.groupValues[3].isNotEmpty()) out.append(":").append(pre).append(".").append(m.groupValues[3])
                    out.append("]"); i += m.value.length; continue
                }
            }
            out.append(if (ch == ',' && !quoted) ';' else ch); i++
        }
        return "of:=$out"
    }

    /** A spreadsheet (.ods): every sheet's values and formulas, bold cells. */
    fun writeOds(s: SheetSession, out: OutputStream) {
        val body = StringBuilder()
        val wb = s.workbook
        for (si in s.sheetNames.indices) {
            val sh = wb.getSheetAt(si)
            body.append("<table:table table:name=\"${esc(s.sheetNames[si])}\">")
            val (rows, cols) = s.usedSize(si)
            body.append("<table:table-column table:number-columns-repeated=\"${cols.coerceAtLeast(1)}\"/>")
            for (r in 0 until rows) {
                body.append("<table:table-row>")
                for (c in 0 until cols) {
                    val cell = sh.getRow(r)?.getCell(c)
                    val v = s.cell(si, r, c)
                    val st = if (v.bold) " table:style-name=\"B\"" else ""
                    when {
                        cell == null || (v.display.isEmpty() && v.input.isEmpty()) -> body.append("<table:table-cell$st/>")
                        v.input.startsWith("=") -> {
                            val num = runCatching { cell.numericCellValue }.getOrNull()
                            val typed = if (num != null) " office:value-type=\"float\" office:value=\"$num\"" else " office:value-type=\"string\""
                            body.append("<table:table-cell$st table:formula=\"${esc(odfFormula(v.input))}\"$typed><text:p>${esc(v.display)}</text:p></table:table-cell>")
                        }
                        cell.cellType == org.apache.poi.ss.usermodel.CellType.NUMERIC ->
                            body.append("<table:table-cell$st office:value-type=\"float\" office:value=\"${cell.numericCellValue}\"><text:p>${esc(v.display)}</text:p></table:table-cell>")
                        cell.cellType == org.apache.poi.ss.usermodel.CellType.BOOLEAN ->
                            body.append("<table:table-cell$st office:value-type=\"boolean\" office:boolean-value=\"${cell.booleanCellValue}\"><text:p>${esc(v.display)}</text:p></table:table-cell>")
                        else -> body.append("<table:table-cell$st office:value-type=\"string\"><text:p>${esc(v.display)}</text:p></table:table-cell>")
                    }
                }
                body.append("</table:table-row>")
            }
            body.append("</table:table>")
        }
        val content = """<?xml version="1.0" encoding="UTF-8"?><office:document-content $NS><office:automatic-styles><style:style style:name="B" style:family="table-cell"><style:text-properties fo:font-weight="bold"/></style:style></office:automatic-styles><office:body><office:spreadsheet>$body</office:spreadsheet></office:body></office:document-content>"""
        val styles = """<?xml version="1.0" encoding="UTF-8"?><office:document-styles $NS><office:styles/></office:document-styles>"""
        zip(out, "application/vnd.oasis.opendocument.spreadsheet", content, styles)
    }
}
