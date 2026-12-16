// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.sheet

import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.SpreadsheetVersion
import org.apache.poi.ss.formula.FormulaParseException
import org.apache.poi.ss.usermodel.BorderStyle
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.DateUtil
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.ss.usermodel.FormulaEvaluator
import org.apache.poi.ss.usermodel.HorizontalAlignment
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.apache.poi.ss.util.CellRangeAddress
import org.apache.poi.ss.util.CellReference
import org.apache.poi.ss.util.CellUtil
import org.apache.poi.xssf.usermodel.XSSFCellStyle
import org.apache.poi.xssf.usermodel.XSSFColor
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

/** What the grid shows for one cell. */
data class CellView(
    /** Formatted value as the spreadsheet would display it (formulas evaluated). */
    val display: String,
    /** What the user typed: "=SUM(A1:A3)" for formulas, the raw value otherwise. */
    val input: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val align: CellAlign = CellAlign.GENERAL,
    /** 0xRRGGBB fill, or null. */
    val fill: Int? = null,
    val isNumber: Boolean = false,
    val isError: Boolean = false,
)

enum class CellAlign { GENERAL, LEFT, CENTER, RIGHT }

data class CellFormat(
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val align: CellAlign? = null,
    val fill: Int? = null,
    val clearFill: Boolean = false,
    /** Excel number format, e.g. "0.00", "#,##0", "0%", "dd/mm/yyyy". */
    val numberFormat: String? = null,
    val border: Boolean? = null,
)

class SheetException(val code: String, message: String) : Exception(message)

/**
 * A workbook (XLSX, XLS or CSV) backed by Apache POI's SS model.
 * Formulas are evaluated with POI's evaluator (≈ 400 Excel functions);
 * cached results are recalculated before saving so other apps show fresh values.
 */
class SheetSession private constructor(
    val workbook: Workbook,
    val isCsv: Boolean,
    private val locale: Locale,
) : AutoCloseable {

    private val evaluator: FormulaEvaluator = workbook.creationHelper.createFormulaEvaluator()
    private val formatter = DataFormatter(locale)

    /** CSV only: the separator and encoding marker of the file, kept when saving. */
    private var csvSep = ','
    private var csvBom = false

    val sheetNames: List<String> get() = (0 until workbook.numberOfSheets).map { workbook.getSheetName(it) }

    val maxRows: Int get() = workbook.spreadsheetVersion.maxRows
    val maxColumns: Int get() = workbook.spreadsheetVersion.maxColumns

    /** Used area (rows, columns) of a sheet, at least 1×1. */
    fun usedSize(sheet: Int): Pair<Int, Int> {
        val s = workbook.getSheetAt(sheet)
        var cols = 0
        for (row in s) cols = maxOf(cols, row.lastCellNum.toInt())
        return maxOf(s.lastRowNum + 1, 1) to maxOf(cols, 1)
    }

    fun cell(sheet: Int, row: Int, col: Int): CellView {
        val c = workbook.getSheetAt(sheet).getRow(row)?.getCell(col) ?: return EMPTY
        val style = c.cellStyle
        val font = workbook.getFontAt(style.fontIndex)
        val input = editText(c)
        var isError = false
        val display = try {
            formatter.formatCellValue(c, evaluator)
        } catch (e: Exception) {
            isError = true
            "#ERROR"
        }
        val resultType = if (c.cellType == CellType.FORMULA) runCatching { evaluator.evaluateFormulaCell(c) }.getOrNull() else c.cellType
        if (resultType == CellType.ERROR) isError = true
        return CellView(
            display = display,
            input = input,
            bold = font.bold,
            italic = font.italic,
            align = when (style.alignment) {
                HorizontalAlignment.LEFT -> CellAlign.LEFT
                HorizontalAlignment.CENTER -> CellAlign.CENTER
                HorizontalAlignment.RIGHT -> CellAlign.RIGHT
                else -> CellAlign.GENERAL
            },
            fill = fillOf(style),
            isNumber = resultType == CellType.NUMERIC,
            isError = isError,
        )
    }

    /**
     * Sets a cell from what the user typed, understood in their language (see [CellInput]):
     * numbers, percentages, money, dates and times keep their meaning and get a fitting format;
     * codes like "007" and text typed after an apostrophe stay text.
     * @throws SheetException("formula") with a message when the formula is invalid.
     */
    fun setCell(sheet: Int, row: Int, col: Int, input: String) {
        val s = workbook.getSheetAt(sheet)
        val r = s.getRow(row) ?: s.createRow(row)
        val c = r.getCell(col) ?: r.createCell(col)
        write(c, CellInput.parse(input, locale))
        evaluator.clearAllCachedResultValues()
    }

    private fun write(c: Cell, p: Parsed) {
        if (c.cellStyle.quotePrefixed && p !is Parsed.Text) setStyle(c, quote = false)
        when (p) {
            Parsed.Blank -> c.setBlank()
            is Parsed.Formula -> try {
                c.cellFormula = p.text
            } catch (e: FormulaParseException) {
                throw SheetException("formula", e.message ?: "Invalid formula")
            }
            is Parsed.Bool -> c.setCellValue(p.value)
            is Parsed.Number -> { c.setCellValue(p.value); p.format?.let { setStyle(c, format = it) } }
            is Parsed.DateTime -> {
                c.setCellValue(p.serial)
                // A cell that already shows dates keeps its own date format (the user's choice).
                if (!isDateStyle(c.cellStyle) || p.format.startsWith("h:")) setStyle(c, format = p.format)
            }
            is Parsed.Text -> { c.setCellValue(p.value); if (p.forced) setStyle(c, quote = true) }
        }
    }

    private fun isDateStyle(st: org.apache.poi.ss.usermodel.CellStyle) =
        runCatching { DateUtil.isADateFormat(st.dataFormat.toInt(), st.dataFormatString) }.getOrDefault(false)

    /** What the person sees when editing the cell; typing it back gives the same value. */
    private fun editText(c: Cell): String = when (c.cellType) {
        CellType.FORMULA -> "=" + c.cellFormula
        CellType.NUMERIC -> {
            val v = c.numericCellValue
            val fmt = c.cellStyle.dataFormatString.orEmpty()
            when {
                DateUtil.isCellDateFormatted(c) -> CellInput.dateText(v, locale, timeOnly = v < 1 && !fmt.contains('d', true) && !fmt.contains('y', true))
                fmt.contains('%') -> CellInput.percentText(v, locale)
                else -> CellInput.numberText(v, locale)
            }
        }
        CellType.BOOLEAN -> if (c.booleanCellValue) "TRUE" else "FALSE"
        // Text that would be read as something else ("1.234", "15/03") is shown with Excel's apostrophe.
        CellType.STRING -> c.stringCellValue.let { t -> if (c.cellStyle.quotePrefixed || CellInput.parse(t, locale) !is Parsed.Text) "'$t" else t }
        else -> ""
    }

    // Styles are shared: one per (original style, change), so editing never bloats the file.
    private val styleCache = HashMap<String, org.apache.poi.ss.usermodel.CellStyle>()

    private fun setStyle(c: Cell, format: String? = null, quote: Boolean? = null) {
        val base = c.cellStyle
        val key = "${base.index}|${format ?: ""}|${quote ?: ""}"
        val st = styleCache.getOrPut(key) {
            workbook.createCellStyle().apply {
                cloneStyleFrom(base)
                if (format != null) dataFormat = workbook.createDataFormat().getFormat(format)
                if (quote != null) quotePrefixed = quote
            }
        }
        c.cellStyle = st
    }

    fun format(sheet: Int, range: CellRangeAddress, f: CellFormat) {
        val s = workbook.getSheetAt(sheet)
        for (r in range.firstRow..range.lastRow) {
            val row = s.getRow(r) ?: s.createRow(r)
            for (col in range.firstColumn..range.lastColumn) {
                val c = row.getCell(col) ?: row.createCell(col)
                val props = mutableMapOf<String, Any>()
                f.align?.let {
                    props[CellUtil.ALIGNMENT] = when (it) {
                        CellAlign.GENERAL -> HorizontalAlignment.GENERAL
                        CellAlign.LEFT -> HorizontalAlignment.LEFT
                        CellAlign.CENTER -> HorizontalAlignment.CENTER
                        CellAlign.RIGHT -> HorizontalAlignment.RIGHT
                    }
                }
                f.numberFormat?.let { props[CellUtil.DATA_FORMAT] = workbook.createDataFormat().getFormat(it) }
                f.border?.let { b ->
                    val st = if (b) BorderStyle.THIN else BorderStyle.NONE
                    props[CellUtil.BORDER_TOP] = st; props[CellUtil.BORDER_BOTTOM] = st
                    props[CellUtil.BORDER_LEFT] = st; props[CellUtil.BORDER_RIGHT] = st
                }
                if (f.clearFill) props[CellUtil.FILL_PATTERN] = FillPatternType.NO_FILL
                if (f.bold != null || f.italic != null) {
                    val old = workbook.getFontAt(c.cellStyle.fontIndex)
                    val wantBold = f.bold ?: old.bold
                    val wantItalic = f.italic ?: old.italic
                    val font = workbook.findFont(wantBold, old.color, old.fontHeight, old.fontName, wantItalic, old.strikeout, old.typeOffset, old.underline)
                        ?: workbook.createFont().also {
                            it.bold = wantBold; it.italic = wantItalic; it.fontHeight = old.fontHeight
                            it.fontName = old.fontName; it.color = old.color; it.underline = old.underline
                        }
                    props[CellUtil.FONT] = font.index
                }
                if (props.isNotEmpty()) CellUtil.setCellStyleProperties(c, props)
                if (f.fill != null) applyFill(c, f.fill)
            }
        }
    }

    /**
     * Sorts the rows of [range] by one column, as Excel does: each cell keeps its exact value
     * and type (dates, codes like "007", text), formulas move with their row (relative
     * references follow it), numbers come before text and empty cells always go last.
     */
    fun sort(sheet: Int, range: CellRangeAddress, byColumn: Int, ascending: Boolean) {
        val s = workbook.getSheetAt(sheet)
        class Snap(val type: CellType, val num: Double, val str: String?, val bool: Boolean, val formula: String?, val err: Byte, val style: org.apache.poi.ss.usermodel.CellStyle?)
        class RowSnap(val src: Int, val cells: List<Snap?>, val key: Any?)
        val collator = java.text.Collator.getInstance(locale).apply { strength = java.text.Collator.SECONDARY }
        val k = byColumn - range.firstColumn
        val rows = (range.firstRow..range.lastRow).map { r ->
            val cells = (range.firstColumn..range.lastColumn).map { c ->
                s.getRow(r)?.getCell(c)?.let { cell ->
                    Snap(cell.cellType,
                        if (cell.cellType == CellType.NUMERIC) cell.numericCellValue else 0.0,
                        if (cell.cellType == CellType.STRING) cell.stringCellValue else null,
                        cell.cellType == CellType.BOOLEAN && cell.booleanCellValue,
                        if (cell.cellType == CellType.FORMULA) cell.cellFormula else null,
                        if (cell.cellType == CellType.ERROR) cell.errorCellValue else 0,
                        cell.cellStyle)
                }
            }
            val keyCell = s.getRow(r)?.getCell(byColumn)
            val key: Any? = keyCell?.let { kc ->
                val v = runCatching { evaluator.evaluate(kc) }.getOrNull()
                when (v?.cellType) {
                    CellType.NUMERIC -> v.numberValue
                    CellType.STRING -> v.stringValue.ifEmpty { null }
                    CellType.BOOLEAN -> v.booleanValue
                    else -> null
                }
            }
            RowSnap(r, cells, key)
        }
        fun rank(x: Any) = when (x) { is Double -> 0; is String -> 1; else -> 2 }
        val byValue = Comparator<Any> { x, y ->
            if (rank(x) != rank(y)) rank(x) - rank(y)
            else when (x) {
                is Double -> x.compareTo(y as Double)
                is String -> collator.compare(x, y as String)
                else -> (x as Boolean).compareTo(y as Boolean)
            }
        }
        val filled = rows.filter { it.key != null }.sortedWith(compareBy(if (ascending) byValue else byValue.reversed()) { it.key!! })
        val sorted = filled + rows.filter { it.key == null } // blanks last, in their original order
        sorted.forEachIndexed { i, row ->
            val r = range.firstRow + i
            row.cells.forEachIndexed { j, snap ->
                val c = range.firstColumn + j
                val target = (s.getRow(r) ?: s.createRow(r)).let { it.getCell(c) ?: it.createCell(c) }
                if (snap == null) { target.setBlank(); target.cellStyle = workbook.getCellStyleAt(0); return@forEachIndexed }
                when (snap.type) {
                    CellType.NUMERIC -> target.setCellValue(snap.num)
                    CellType.STRING -> target.setCellValue(snap.str)
                    CellType.BOOLEAN -> target.setCellValue(snap.bool)
                    CellType.FORMULA -> target.cellFormula = shiftFormula(snap.formula!!, sheet, r - row.src)
                    CellType.ERROR -> target.setCellErrorValue(snap.err)
                    else -> target.setBlank()
                }
                snap.style?.let { target.cellStyle = it }
            }
        }
        evaluator.clearAllCachedResultValues()
    }

    /** A formula as it reads after moving [delta] rows: relative references follow, absolute ($A$1) do not. */
    private fun shiftFormula(formula: String, sheet: Int, delta: Int): String {
        if (delta == 0) return formula
        val (parsing, rendering) = when (val wb = workbook) {
            is XSSFWorkbook -> org.apache.poi.xssf.usermodel.XSSFEvaluationWorkbook.create(wb).let { it to it }
            is HSSFWorkbook -> org.apache.poi.hssf.usermodel.HSSFEvaluationWorkbook.create(wb).let { it to it }
            else -> return formula
        }
        return runCatching {
            val ptgs = org.apache.poi.ss.formula.FormulaParser.parse(formula, parsing, org.apache.poi.ss.formula.FormulaType.CELL, sheet)
            val last = maxRows - 1
            for (i in ptgs.indices) {
                when (val t = ptgs[i]) {
                    is org.apache.poi.ss.formula.ptg.RefPtgBase -> if (t.isRowRelative) {
                        val row = t.row + delta
                        if (row < 0 || row > last) ptgs[i] = org.apache.poi.ss.formula.ptg.RefErrorPtg() else t.row = row
                    }
                    is org.apache.poi.ss.formula.ptg.AreaPtgBase -> {
                        val first = if (t.isFirstRowRelative) t.firstRow + delta else t.firstRow
                        val lastRow = if (t.isLastRowRelative) t.lastRow + delta else t.lastRow
                        if (first < 0 || lastRow > last || first > lastRow) ptgs[i] = org.apache.poi.ss.formula.ptg.AreaErrPtg()
                        else { t.firstRow = first; t.lastRow = lastRow }
                    }
                }
            }
            org.apache.poi.ss.formula.FormulaRenderer.toFormulaString(rendering, ptgs)
        }.getOrDefault(formula)
    }

    /** Writes an AutoFilter (drop-down filter buttons) into the file for the given header range. */
    fun setAutoFilter(sheet: Int, range: CellRangeAddress?) {
        val s = workbook.getSheetAt(sheet)
        if (range != null) s.setAutoFilter(range)
        else if (s is org.apache.poi.xssf.usermodel.XSSFSheet && s.ctWorksheet.isSetAutoFilter) s.ctWorksheet.unsetAutoFilter()
    }

    fun addSheet(name: String): Int {
        val safe = org.apache.poi.ss.util.WorkbookUtil.createSafeSheetName(uniqueName(name))
        workbook.createSheet(safe)
        return workbook.numberOfSheets - 1
    }

    fun renameSheet(index: Int, name: String) {
        workbook.setSheetName(index, org.apache.poi.ss.util.WorkbookUtil.createSafeSheetName(name))
    }

    fun deleteSheet(index: Int) {
        if (workbook.numberOfSheets > 1) workbook.removeSheetAt(index)
    }

    fun insertRow(sheet: Int, at: Int) {
        val s = workbook.getSheetAt(sheet)
        if (at <= s.lastRowNum) s.shiftRows(at, s.lastRowNum, 1, true, false)
        evaluator.clearAllCachedResultValues()
    }

    fun deleteRow(sheet: Int, at: Int) {
        val s = workbook.getSheetAt(sheet)
        s.getRow(at)?.let { s.removeRow(it) }
        if (at < s.lastRowNum) s.shiftRows(at + 1, s.lastRowNum, -1, true, false)
        evaluator.clearAllCachedResultValues()
    }

    fun columnWidthChars(sheet: Int, col: Int): Int = workbook.getSheetAt(sheet).getColumnWidth(col) / 256

    /** Recalculates every formula and stores the results in the file, then writes it. */
    fun save(out: OutputStream) {
        evaluator.clearAllCachedResultValues()
        try {
            evaluator.evaluateAll()
        } catch (_: Exception) {
            // Unsupported functions keep their previous cached value; the file stays valid.
        }
        if (isCsv) writeCsv(out) else workbook.write(out)
    }

    /** Values of a rectangular range as numbers (for charts); non-numeric cells are null. */
    fun numbers(sheet: Int, range: CellRangeAddress): List<List<Double?>> =
        (range.firstRow..range.lastRow).map { r ->
            (range.firstColumn..range.lastColumn).map { c ->
                val cell = workbook.getSheetAt(sheet).getRow(r)?.getCell(c) ?: return@map null
                runCatching {
                    val v = evaluator.evaluate(cell) ?: return@runCatching null
                    if (v.cellType == CellType.NUMERIC) v.numberValue else null
                }.getOrNull()
            }
        }

    fun displayRange(sheet: Int, range: CellRangeAddress): List<List<String>> =
        (range.firstRow..range.lastRow).map { r -> (range.firstColumn..range.lastColumn).map { c -> cell(sheet, r, c).display } }

    override fun close() = workbook.close()

    // ------------------------------------------------------------ helpers

    private fun uniqueName(base: String): String {
        var n = base; var i = 2
        while (workbook.getSheet(n) != null) n = "$base ${i++}"
        return n
    }


    private fun fillOf(style: org.apache.poi.ss.usermodel.CellStyle): Int? {
        if (style.fillPattern != FillPatternType.SOLID_FOREGROUND) return null
        return when (style) {
            is XSSFCellStyle -> style.fillForegroundXSSFColor?.rgb?.let { rgbInt(it) }
            is org.apache.poi.hssf.usermodel.HSSFCellStyle -> style.fillForegroundColorColor?.let { c ->
                val t = (c as org.apache.poi.hssf.util.HSSFColor).triplet
                (t[0].toInt() shl 16) or (t[1].toInt() shl 8) or t[2].toInt()
            }
            else -> null
        }
    }

    private fun rgbInt(b: ByteArray): Int? =
        if (b.size >= 3) ((b[b.size - 3].toInt() and 255) shl 16) or ((b[b.size - 2].toInt() and 255) shl 8) or (b[b.size - 1].toInt() and 255) else null

    private fun applyFill(c: Cell, rgb: Int) {
        val wb = workbook
        if (wb is XSSFWorkbook) {
            // StylesTable de-duplicates fills and CellUtil reuses equal styles,
            // so repeated edits do not grow the style table.
            val color = XSSFColor(byteArrayOf((rgb shr 16).toByte(), (rgb shr 8).toByte(), rgb.toByte()), null)
            CellUtil.setCellStyleProperties(c, mapOf<String, Any>(
                CellUtil.FILL_FOREGROUND_COLOR_COLOR to color,
                CellUtil.FILL_PATTERN to FillPatternType.SOLID_FOREGROUND,
            ))
        } else if (wb is HSSFWorkbook) {
            val col = wb.customPalette.findSimilarColor((rgb shr 16) and 255, (rgb shr 8) and 255, rgb and 255)
            CellUtil.setCellStyleProperties(c, mapOf<String, Any>(
                CellUtil.FILL_FOREGROUND_COLOR to col.index,
                CellUtil.FILL_PATTERN to FillPatternType.SOLID_FOREGROUND,
            ))
        }
    }

    /**
     * Writes the first sheet as CSV with the file's own separator. Files that came with a BOM
     * or in a Windows encoding are written as UTF-8 with BOM, which Excel opens correctly.
     */
    private fun writeCsv(out: OutputStream) {
        val s = workbook.getSheetAt(0)
        val (rows, cols) = usedSize(0)
        val w = out.bufferedWriter(Charsets.UTF_8)
        if (csvBom) w.write("\uFEFF")
        for (r in 0 until rows) {
            val line = (0 until cols).joinToString(csvSep.toString()) { c ->
                val v = s.getRow(r)?.getCell(c)?.let { formatter.formatCellValue(it, evaluator) } ?: ""
                if (v.any { it == csvSep || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
            }
            w.write(line); w.write("\r\n")
        }
        w.flush()
    }

    companion object {
        private val EMPTY = CellView("", "")

        fun open(input: InputStream, locale: Locale = Locale.getDefault()): SheetSession =
            SheetSession(WorkbookFactory.create(input), false, locale)

        fun createNew(sheetName: String, locale: Locale = Locale.getDefault()): SheetSession {
            val wb = XSSFWorkbook()
            wb.createSheet(sheetName)
            return SheetSession(wb, false, locale)
        }

        /**
         * RFC 4180 CSV as real-world files come: UTF-8 (with or without BOM) or the Windows
         * encoding Spanish/Italian Excel uses, separated by ',', ';' or tabs. Values are read
         * like typed ones (numbers in the person's language, dates), codes keep their zeros,
         * and a field starting with '=' stays text (a CSV never holds formulas).
         */
        fun openCsv(input: InputStream, locale: Locale = Locale.getDefault()): SheetSession {
            val bytes = input.readBytes()
            val bom = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
            val utf8 = runCatching {
                Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            }.getOrNull()
            val text = (utf8 ?: String(bytes, charset("windows-1252"))).removePrefix("﻿")
            val sep = detectSeparator(text)
            val wb = XSSFWorkbook()
            val sheet = wb.createSheet("CSV")
            val session = SheetSession(wb, true, locale)
            session.csvSep = sep
            session.csvBom = bom || utf8 == null
            parseCsv(text, sep).forEachIndexed { r, fields ->
                if (r >= SpreadsheetVersion.EXCEL2007.maxRows) return@forEachIndexed
                val row: Row = sheet.createRow(r)
                fields.forEachIndexed { c, v ->
                    val p = CellInput.parse(v, locale).let { if (it is Parsed.Formula || (it is Parsed.Text && it.forced)) Parsed.Text(v) else it }
                    session.write(row.createCell(c), p)
                }
            }
            return session
        }

        /** The separator used outside quotes in the first lines: ';' (European Excel), tab, or ','. */
        fun detectSeparator(text: String): Char {
            val counts = mutableMapOf(',' to 0, ';' to 0, '\t' to 0)
            var quoted = false; var lines = 0
            for (ch in text) {
                if (ch == '"') quoted = !quoted
                else if (!quoted) {
                    if (ch == '\n' && ++lines >= 5) break
                    counts[ch]?.let { counts[ch] = it + 1 }
                }
            }
            return counts.entries.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key ?: ','
        }

        fun parseCsv(text: String, sep: Char): List<List<String>> {
            val rows = mutableListOf<List<String>>()
            var field = StringBuilder(); var row = mutableListOf<String>()
            var quoted = false; var i = 0
            while (i < text.length) {
                val ch = text[i]
                if (quoted) {
                    if (ch == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i++ } else quoted = false
                    } else field.append(ch)
                } else when (ch) {
                    '"' -> quoted = true
                    sep -> { row += field.toString(); field = StringBuilder() }
                    '\r' -> {}
                    '\n' -> { row += field.toString(); rows += row; row = mutableListOf(); field = StringBuilder() }
                    else -> field.append(ch)
                }
                i++
            }
            if (field.isNotEmpty() || row.isNotEmpty()) { row += field.toString(); rows += row }
            return rows
        }

        fun ref(row: Int, col: Int): String = CellReference(row, col).formatAsString()
        fun columnName(col: Int): String = CellReference.convertNumToColString(col)
        fun parseRange(text: String): CellRangeAddress = CellRangeAddress.valueOf(text)
    }
}
