// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.convert

import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.InputStream

/**
 * OpenDocument spreadsheet (.ods) into an Excel workbook: every sheet, numbers, dates, text,
 * formulas (rewritten as Excel writes them) and bold cells.
 */
object OdsReader {
    fun read(input: InputStream): XSSFWorkbook {
        val pkg = OdfPackage(input)
        val content = pkg.xml("content.xml")!!
        // Which automatic cell styles are bold.
        val bold = content.deep(Ns.STYLE, "style").filter { s -> s.kids(Ns.STYLE, "text-properties").any { it.attr(Ns.FO, "font-weight") == "bold" } }
            .mapNotNull { it.attr(Ns.STYLE, "name") }.toSet()
        val wb = XSSFWorkbook()
        val boldStyle = wb.createCellStyle().apply { setFont(wb.createFont().apply { this.bold = true }) }
        val dateStyle = wb.createCellStyle().apply { dataFormat = wb.createDataFormat().getFormat("dd/mm/yyyy") }
        val sheets = content.kids(Ns.OFFICE, "body").firstOrNull()?.kids(Ns.OFFICE, "spreadsheet")?.firstOrNull()?.kids(Ns.TABLE, "table").orEmpty()
        for ((n, t) in sheets.withIndex()) {
            val name = (t.attr(Ns.TABLE, "name") ?: "Sheet${n + 1}").replace(Regex("[\\\\/?*\\[\\]:]"), " ").take(31)
            val sh = wb.createSheet(if (wb.getSheet(name) == null) name else "$name (${n + 1})")
            var r = 0
            val rows = t.deep(Ns.TABLE, "table-row")
            for (row in rows) {
                val repeatRows = (row.attr(Ns.TABLE, "number-rows-repeated")?.toIntOrNull() ?: 1)
                val cells = row.kids().filter { it.localName == "table-cell" || it.localName == "covered-table-cell" }
                val hasContent = cells.any { it.hasChildNodes() || it.attr(Ns.OFFICE, "value-type") != null }
                // Long runs of empty rows (to the end of the sheet) are not written out.
                if (!hasContent) { r += repeatRows; if (r > 100_000) break; continue }
                repeat(repeatRows.coerceAtMost(500)) {
                    val xr = sh.createRow(r)
                    var c = 0
                    for (cell in cells) {
                        val rep = (cell.attr(Ns.TABLE, "number-columns-repeated")?.toIntOrNull() ?: 1)
                        val type = cell.attr(Ns.OFFICE, "value-type")
                        val formula = cell.attr(Ns.TABLE, "formula")
                        val text = cell.kids(Ns.TEXT, "p").joinToString("\n") { it.textContent }
                        if (type == null && formula == null && text.isEmpty()) { c += rep; continue }
                        repeat(rep.coerceAtMost(200)) {
                            val xc = xr.createCell(c)
                            when {
                                formula != null && runCatching { xc.cellFormula = excelFormula(formula); true }.getOrDefault(false) -> {}
                                type == "float" || type == "percentage" || type == "currency" -> xc.setCellValue(cell.attr(Ns.OFFICE, "value")?.toDoubleOrNull() ?: 0.0)
                                type == "date" -> runCatching { java.time.LocalDate.parse(cell.attr(Ns.OFFICE, "date-value")!!.take(10)) }.getOrNull()
                                    ?.let { d -> xc.setCellValue(d); xc.cellStyle = dateStyle } ?: xc.setCellValue(text)
                                type == "boolean" -> xc.setCellValue(cell.attr(Ns.OFFICE, "boolean-value") == "true")
                                else -> xc.setCellValue(text)
                            }
                            if (cell.attr(Ns.TABLE, "style-name") in bold && xc.cellType != CellType.FORMULA) xc.cellStyle = boldStyle
                            c++
                        }
                    }
                    r++
                }
            }
            for (col in 0 until 12) runCatching { sh.setColumnWidth(col, 14 * 256) }
        }
        if (wb.numberOfSheets == 0) wb.createSheet("Sheet1")
        runCatching { wb.creationHelper.createFormulaEvaluator().evaluateAll() }
        return wb
    }

    /** "of:=SUM([.A1:.A3];[.B1])" → "SUM(A1:A3,B1)". */
    fun excelFormula(f: String): String {
        var s = f.substringAfter(':', f).removePrefix("=")
        s = s.replace(Regex("\\[\\$?'?([^\\].']*)'?\\.([A-Z$]+[0-9$]+)(?::\\.([A-Z$]+[0-9$]+))?]")) { m ->
            val sheet = m.groupValues[1]; val a = m.groupValues[2]; val b = m.groupValues[3]
            (if (sheet.isNotEmpty()) "'$sheet'!" else "") + a + (if (b.isNotEmpty()) ":$b" else "")
        }
        s = s.replace(Regex("\\[\\.([A-Z$]+[0-9$]+)(?::\\.([A-Z$]+[0-9$]+))?]")) { m -> m.groupValues[1] + (m.groupValues[2].takeIf { it.isNotEmpty() }?.let { ":$it" } ?: "") }
        // Argument separators outside quoted text.
        val out = StringBuilder(); var quoted = false
        for (ch in s) { if (ch == '"') quoted = !quoted; out.append(if (ch == ';' && !quoted) ',' else ch) }
        return out.toString()
    }
}

/** A slide as read from another format: its texts and pictures where they were, in points. */
class ImportSlide(val texts: List<Text>, val pictures: List<Picture>, val background: Int?) {
    class Text(val x: Double, val y: Double, val w: Double, val h: Double, val text: String, val title: Boolean, val sizePt: Float?, val bold: Boolean)
    class Picture(val x: Double, val y: Double, val w: Double, val h: Double, val bytes: ByteArray, val png: Boolean)
}

/** OpenDocument presentation (.odp): each slide's text boxes and pictures, in place. */
object OdpReader {
    fun read(input: InputStream): Pair<Pair<Double, Double>, List<ImportSlide>> {
        val pkg = OdfPackage(input)
        val content = pkg.xml("content.xml")!!
        val styles = OdfStyles(pkg.xml("styles.xml"), content)
        // Slide size from the page layout (cm or in), 28 cm × 15.75 cm (16:9) when not found.
        val layout = pkg.xml("styles.xml")?.deep(Ns.STYLE, "page-layout-properties")?.firstOrNull()
        val pw = odfPt(layout?.attr(Ns.FO, "page-width")) ?: (28 * 72 / 2.54); val ph = odfPt(layout?.attr(Ns.FO, "page-height")) ?: (15.75 * 72 / 2.54)
        val pages = content.kids(Ns.OFFICE, "body").firstOrNull()?.kids(Ns.OFFICE, "presentation")?.firstOrNull()?.kids(Ns.DRAW, "page").orEmpty()
        val slides = pages.map { page ->
            val texts = ArrayList<ImportSlide.Text>(); val pics = ArrayList<ImportSlide.Picture>()
            for (f in page.kids(Ns.DRAW, "frame") + page.deep(Ns.DRAW, "custom-shape")) {
                val x = odfPt(f.attr(Ns.SVG, "x")) ?: 0.0; val y = odfPt(f.attr(Ns.SVG, "y")) ?: 0.0
                val w = odfPt(f.attr(Ns.SVG, "width")) ?: pw / 2; val h = odfPt(f.attr(Ns.SVG, "height")) ?: ph / 4
                val img = f.kids(Ns.DRAW, "image").firstOrNull()
                val href = img?.attr(Ns.XLINK, "href")
                val bytes = href?.let { pkg.files[it] }
                if (bytes != null && href.lowercase().let { it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".jpeg") }) {
                    pics += ImportSlide.Picture(x, y, w, h, bytes, href.lowercase().endsWith(".png")); continue
                }
                val paras = f.deep(Ns.TEXT, "p")
                val text = paras.joinToString("\n") { it.textContent }.trim()
                if (text.isEmpty()) continue
                val cls = f.attr(Ns.PRES, "class")
                val look = paras.firstOrNull()?.let { p -> styles.style(p.deep(Ns.TEXT, "span").firstOrNull()?.attr(Ns.TEXT, "style-name") ?: p.attr(Ns.TEXT, "style-name")) }
                texts += ImportSlide.Text(x, y, w, h, text, cls == "title", look?.sizePt, look?.bold == true)
            }
            ImportSlide(texts, pics, null)
        }
        return (pw to ph) to slides
    }
}

/** Legacy PowerPoint (.ppt): each slide's texts and pictures, placed where the file puts them. */
object PptReader {
    fun read(input: InputStream): Pair<Pair<Double, Double>, List<ImportSlide>> {
        org.apache.poi.hslf.usermodel.HSLFSlideShow(input).use { ss ->
            // From the document's own record (master units, 576 per inch): no java.awt on Android.
            val atom = runCatching { ss.documentRecord.documentAtom }.getOrNull()
            val pw = atom?.slideSizeX?.let { it / 8.0 }?.takeIf { it > 50 } ?: 720.0
            val ph = atom?.slideSizeY?.let { it / 8.0 }?.takeIf { it > 50 } ?: 540.0
            val slides = ss.slides.map { slide ->
                val texts = ArrayList<ImportSlide.Text>(); val pics = ArrayList<ImportSlide.Picture>()
                var stack = 0.0
                for (shape in slide.shapes) {
                    // Position from the shape's own anchor record (master units: 576 per inch → points ÷ 8).
                    val box = runCatching {
                        val a = (shape as org.apache.poi.hslf.usermodel.HSLFShape).spContainer.getChildById(org.apache.poi.ddf.EscherClientAnchorRecord.RECORD_ID) as org.apache.poi.ddf.EscherClientAnchorRecord
                        doubleArrayOf(a.col1 / 8.0, a.flag / 8.0, (a.dx1 - a.col1) / 8.0, (a.row1 - a.flag) / 8.0)
                    }.getOrNull()?.takeIf { it[2] > 0 && it[3] > 0 && !(it[0] == 0.0 && it[1] == 0.0) }
                    when (shape) {
                        is org.apache.poi.hslf.usermodel.HSLFPictureShape -> runCatching {
                            val pd = shape.pictureData; val png = pd.type == org.apache.poi.sl.usermodel.PictureData.PictureType.PNG
                            if (png || pd.type == org.apache.poi.sl.usermodel.PictureData.PictureType.JPEG) {
                                val b = box ?: doubleArrayOf(pw * 0.25, ph * 0.3, pw * 0.5, ph * 0.5)
                                pics += ImportSlide.Picture(b[0], b[1], b[2], b[3], pd.data, png)
                            }
                        }
                        is org.apache.poi.hslf.usermodel.HSLFTextShape -> {
                            val t = shape.text?.replace('\r', '\n')?.trim().orEmpty()
                            if (t.isNotEmpty()) {
                                val title = runCatching { shape.runType == 0 || shape.runType == 6 }.getOrDefault(false)
                                val b = box ?: doubleArrayOf(pw * 0.08, ph * 0.1 + stack, pw * 0.84, ph * 0.18).also { stack += ph * 0.2 }
                                val first = runCatching { shape.textParagraphs.firstOrNull()?.textRuns?.firstOrNull() }.getOrNull()
                                texts += ImportSlide.Text(b[0], b[1], b[2], b[3], t, title, runCatching { first?.fontSize?.toFloat() }.getOrNull(), runCatching { first?.isBold == true }.getOrDefault(false))
                            }
                        }
                    }
                }
                ImportSlide(texts, pics, null)
            }
            return (pw to ph) to slides
        }
    }
}
