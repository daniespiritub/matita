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
        val input = when (c.cellType) {
            CellType.FORMULA -> "=" + c.cellFormula
            CellType.NUMERIC -> if (DateUtil.isCellDateFormatted(c)) formatter.formatCellValue(c) else plainNumber(c.numericCellValue)
            CellType.BOOLEAN -> if (c.booleanCellValue) "TRUE" else "FALSE"
            CellType.STRING -> c.stringCellValue
            else -> ""
        }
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
     * Sets a cell from what the user typed. "=..." is a formula, numbers use the
     * device locale's decimal separator or '.', TRUE/FALSE are booleans.
     * @throws SheetException("formula") with a message when the formula is invalid.
     */
    fun setCell(sheet: Int, row: Int, col: Int, input: String) {
        val s = workbook.getSheetAt(sheet)
        val r = s.getRow(row) ?: s.createRow(row)
        val c = r.getCell(col) ?: r.createCell(col)
        when {
            input.isEmpty() -> c.setBlank()
            input.startsWith("=") && input.length > 1 -> try {
                c.cellFormula = input.substring(1)
            } catch (e: FormulaParseException) {
                throw SheetException("formula", e.message ?: "Invalid formula")
            }
            else -> {
                val n = parseNumber(input)
                when {
                    n != null -> c.setCellValue(n)
                    input.equals("TRUE", true) || input.equals("VERDADERO", true) || input.equals("VERO", true) -> c.setCellValue(true)
                    input.equals("FALSE", true) || input.equals("FALSO", true) -> c.setCellValue(false)
                    else -> c.setCellValue(input)
                }
            }
        }
        evaluator.clearAllCachedResultValues()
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

    /** Sorts the rows of [range] by one column. Formulas inside the range keep their text. */
    fun sort(sheet: Int, range: CellRangeAddress, byColumn: Int, ascending: Boolean) {
        val s = workbook.getSheetAt(sheet)
        data class Snap(val input: String, val style: Short)
        val rows = (range.firstRow..range.lastRow).map { r ->
            (range.firstColumn..range.lastColumn).map { c ->
                val cell = s.getRow(r)?.getCell(c)
                Snap(cell?.let { cell(sheet, r, c).input } ?: "", cell?.cellStyle?.index ?: 0)
            }
        }
        val key = byColumn - range.firstColumn
        val cmp = Comparator<List<Snap>> { a, b ->
            val x = sortKey(a[key].input); val y = sortKey(b[key].input)
            when {
                x is Double && y is Double -> x.compareTo(y)
                x is Double -> -1
                y is Double -> 1
                else -> (x as String).compareTo(y as String, ignoreCase = true)
            }
        }
        val sorted = if (ascending) rows.sortedWith(cmp) else rows.sortedWith(cmp.reversed())
        sorted.forEachIndexed { i, rowSnap ->
            rowSnap.forEachIndexed { j, snap ->
                val r = range.firstRow + i; val c = range.firstColumn + j
                setCell(sheet, r, c, snap.input)
                s.getRow(r)?.getCell(c)?.cellStyle = workbook.getCellStyleAt(snap.style.toInt())
            }
        }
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

    private fun sortKey(input: String): Any = parseNumber(input) ?: input

    private fun parseNumber(s: String): Double? {
        val t = s.trim()
        if (t.isEmpty() || !t.any { it.isDigit() }) return null
        t.toDoubleOrNull()?.let { return it }
        val sym = java.text.DecimalFormatSymbols.getInstance(locale)
        val normal = t.replace(sym.groupingSeparator.toString(), "").replace(sym.decimalSeparator, '.')
        return normal.toDoubleOrNull()
    }

    private fun plainNumber(d: Double): String =
        if (d == Math.floor(d) && !d.isInfinite() && kotlin.math.abs(d) < 1e15) d.toLong().toString() else d.toString()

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

    private fun writeCsv(out: OutputStream) {
        val s = workbook.getSheetAt(0)
        val (rows, cols) = usedSize(0)
        val w = out.bufferedWriter(Charsets.UTF_8)
        for (r in 0 until rows) {
            val line = (0 until cols).joinToString(",") { c ->
                val v = s.getRow(r)?.getCell(c)?.let { formatter.formatCellValue(it, evaluator) } ?: ""
                if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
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

        /** RFC 4180 CSV (also accepts ';' separated files, common with Spanish/Italian Excel). */
        fun openCsv(input: InputStream, locale: Locale = Locale.getDefault()): SheetSession {
            val text = input.readBytes().toString(Charsets.UTF_8).removePrefix("﻿")
            val firstLine = text.lineSequence().firstOrNull().orEmpty()
            val sep = if (firstLine.count { it == ';' } > firstLine.count { it == ',' }) ';' else ','
            val wb = XSSFWorkbook()
            val sheet = wb.createSheet("CSV")
            val session = SheetSession(wb, true, locale)
            parseCsv(text, sep).forEachIndexed { r, fields ->
                if (r >= SpreadsheetVersion.EXCEL2007.maxRows) return@forEachIndexed
                val row: Row = sheet.createRow(r)
                fields.forEachIndexed { c, v ->
                    val cell = row.createCell(c)
                    val n = v.trim().toDoubleOrNull()
                    if (n != null) cell.setCellValue(n) else cell.setCellValue(v)
                }
            }
            return session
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
