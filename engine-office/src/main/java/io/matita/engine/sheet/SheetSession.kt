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
    /** 0xRRGGBB text colour from the file, or null (automatic). */
    val textColor: Int? = null,
    /** Borders drawn in the file: top, right, bottom, left. */
    val borders: Int = 0,
    /** The text wraps inside the cell instead of running over its neighbours. */
    val wrap: Boolean = false,
    /** Top-left cell of a merged block: how many columns and rows it covers (1 = not merged). */
    val spanCols: Int = 1,
    val spanRows: Int = 1,
    /** Part of a merged block other than its top-left cell: drawn as part of that cell. */
    val covered: Boolean = false,
    /** Conditional data bar: how much of the cell it fills (0..1) and its colour. */
    val bar: Float? = null,
    val barColor: Int? = null,
) {
    companion object { const val TOP = 1; const val RIGHT = 2; const val BOTTOM = 4; const val LEFT = 8 }
}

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

/** How a summary (pivot table) adds up its values. */
enum class PivotCalc { SUM, COUNT, AVERAGE, MAX, MIN }

/** A summary of the rows of [range] (first row = titles): grouped by [rowCol], optionally across [colCol], adding up [valueCol]. */
data class PivotSpec(val range: CellRangeAddress, val rowCol: Int, val colCol: Int?, val valueCol: Int, val calc: PivotCalc)

/** A worked-out summary: [values] has one list per row group (one value per column group, then the row's total). */
data class PivotTable(val rowLabels: List<String>, val colLabels: List<String>?, val values: List<List<Double?>>, val totals: List<Double?>)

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
        val merge = merges(sheet).firstOrNull { it.isInRange(row, col) }
        val covered = merge != null && (merge.firstRow != row || merge.firstColumn != col)
        val c = workbook.getSheetAt(sheet).getRow(row)?.getCell(col)
            ?: return if (merge == null) EMPTY else CellView("", "", covered = covered,
                spanCols = if (covered) 1 else merge.lastColumn - merge.firstColumn + 1, spanRows = if (covered) 1 else merge.lastRow - merge.firstRow + 1)
        val style = c.cellStyle
        val font = workbook.getFontAt(style.fontIndex)
        val input = editText(c)
        var isError = false
        var resultType = c.cellType
        val display = try {
            formatter.formatCellValue(c, evaluator).also {
                if (c.cellType == CellType.FORMULA) resultType = evaluator.evaluateFormulaCell(c)
            }
        } catch (e: Exception) {
            // Functions the engine cannot calculate (newer Excel ones): show the value the file was saved with.
            cached(c)?.also { resultType = c.cachedFormulaResultType } ?: run { isError = true; "#ERROR" }
        }
        if (resultType == CellType.ERROR) isError = true
        // Conditional formatting, evaluated as Excel does (only on cells that show something).
        val look = if (display.isNotEmpty()) look(sheet, row, col, c) else null
        return CellView(
            bar = look?.bar, barColor = look?.barColor,
            textColor = look?.text ?: fontColor(font),
            borders = (if (style.borderTop != BorderStyle.NONE) CellView.TOP else 0) or (if (style.borderRight != BorderStyle.NONE) CellView.RIGHT else 0) or
                (if (style.borderBottom != BorderStyle.NONE) CellView.BOTTOM else 0) or (if (style.borderLeft != BorderStyle.NONE) CellView.LEFT else 0),
            wrap = style.wrapText,
            spanCols = if (merge != null && !covered) merge.lastColumn - merge.firstColumn + 1 else 1,
            spanRows = if (merge != null && !covered) merge.lastRow - merge.firstRow + 1 else 1,
            covered = covered,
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
            fill = look?.fill ?: fillOf(style),
            isNumber = resultType == CellType.NUMERIC,
            isError = isError,
        )
    }

    /** The result stored in the file for a formula, formatted as the cell shows it. */
    private fun cached(c: Cell): String? = runCatching {
        if (c.cellType != CellType.FORMULA) return null
        when (c.cachedFormulaResultType) {
            CellType.NUMERIC -> formatter.formatRawCellContents(c.numericCellValue, c.cellStyle.dataFormat.toInt(), c.cellStyle.dataFormatString)
            CellType.STRING -> c.richStringCellValue.string
            CellType.BOOLEAN -> if (c.booleanCellValue) "TRUE" else "FALSE"
            else -> null
        }
    }.getOrNull()

    private fun fontColor(font: org.apache.poi.ss.usermodel.Font): Int? = runCatching {
        when (font) {
            is org.apache.poi.xssf.usermodel.XSSFFont -> font.xssfColor?.rgb?.let { rgbInt(it) }
            is org.apache.poi.hssf.usermodel.HSSFFont -> (workbook as? HSSFWorkbook)?.customPalette?.getColor(font.color)?.triplet
                ?.let { t -> (t[0].toInt() shl 16) or (t[1].toInt() shl 8) or t[2].toInt() }
            else -> null
        }?.takeIf { it != 0x000000 }
    }.getOrNull()

    // Merged blocks change only with structure edits; reading them for every cell would be slow.
    private val mergeCache = HashMap<Int, List<CellRangeAddress>>()
    private fun merges(sheet: Int) = mergeCache.getOrPut(sheet) { workbook.getSheetAt(sheet).mergedRegions }
    private fun structureChanged() { mergeCache.clear(); evaluator.clearAllCachedResultValues(); dataChanged(); cfChanged() }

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
        val p = CellInput.parse(input, locale)
        write(c, p)
        dataChanged()
        // Only what depends on this cell is recalculated (not the whole workbook on every entry).
        if (p is Parsed.Formula) evaluator.clearAllCachedResultValues() else runCatching { evaluator.notifyUpdateCell(c) }.onFailure { evaluator.clearAllCachedResultValues() }
    }

    /** Empties the cells of [range], keeping their formatting (like the Delete key). */
    fun clear(sheet: Int, range: CellRangeAddress) {
        val s = workbook.getSheetAt(sheet)
        for (r in range.firstRow..range.lastRow) for (c in range.firstColumn..range.lastColumn) s.getRow(r)?.getCell(c)?.setBlank()
        evaluator.clearAllCachedResultValues(); dataChanged()
    }

    /** What a cell holds, to copy it elsewhere: its formula moves with it, like Excel's copy and paste. */
    fun copyText(sheet: Int, row: Int, col: Int): String = workbook.getSheetAt(sheet).getRow(row)?.getCell(col)?.let { editText(it) } ?: ""

    /** Pastes [input] copied from ([fromRow], [fromCol]): relative references in a formula follow the move. */
    fun paste(sheet: Int, row: Int, col: Int, input: String, fromRow: Int, fromCol: Int) {
        if (input.startsWith("=") && input.length > 1) {
            val engine = FormulaLocale.toEngine(input.substring(1), locale)
            val moved = shiftFormula(engine, sheet, row - fromRow, col - fromCol)
            setCell(sheet, row, col, "=" + FormulaLocale.fromEngine(moved, locale))
        } else setCell(sheet, row, col, input)
    }

    fun insertColumn(sheet: Int, at: Int) {
        val s = workbook.getSheetAt(sheet)
        val last = (0..s.lastRowNum).maxOfOrNull { s.getRow(it)?.lastCellNum?.toInt() ?: 0 } ?: 0
        if (at < last) s.shiftColumns(at, last - 1, 1)
        structureChanged()
    }

    fun deleteColumn(sheet: Int, at: Int) {
        val s = workbook.getSheetAt(sheet)
        for (r in 0..s.lastRowNum) s.getRow(r)?.getCell(at)?.let { s.getRow(r).removeCell(it) }
        val last = (0..s.lastRowNum).maxOfOrNull { s.getRow(it)?.lastCellNum?.toInt() ?: 0 } ?: 0
        if (at + 1 < last) s.shiftColumns(at + 1, last - 1, -1)
        structureChanged()
    }

    /** Column width in characters, as Excel measures it. */
    fun setColumnWidth(sheet: Int, col: Int, chars: Int) = workbook.getSheetAt(sheet).setColumnWidth(col, (chars.coerceIn(2, 100) * 256))

    /** Keeps the first row visible while scrolling (saved in the file, as Excel's "Freeze top row"). */
    fun setTopRowFrozen(sheet: Int, frozen: Boolean) = workbook.getSheetAt(sheet).createFreezePane(0, if (frozen) 1 else 0)

    fun isTopRowFrozen(sheet: Int): Boolean = runCatching {
        workbook.getSheetAt(sheet).paneInformation?.let { it.isFreezePane && it.horizontalSplitTopRow.toInt() >= 1 } ?: false
    }.getOrDefault(false)

    /** The whole workbook in memory, for undo. */
    fun snapshot(): ByteArray = java.io.ByteArrayOutputStream().also { workbook.write(it) }.toByteArray()

    /** A session from a [snapshot], with this one's file type (CSV keeps its separator and encoding). */
    fun fromSnapshot(bytes: ByteArray): SheetSession =
        SheetSession(WorkbookFactory.create(java.io.ByteArrayInputStream(bytes)), isCsv, locale).also { it.csvSep = csvSep; it.csvBom = csvBom }

    private fun write(c: Cell, p: Parsed) {
        if (c.cellStyle.quotePrefixed && p !is Parsed.Text) setStyle(c, quote = false)
        when (p) {
            Parsed.Blank -> c.setBlank()
            is Parsed.Formula -> try {
                c.cellFormula = FormulaLocale.toEngine(p.text, locale)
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
        CellType.FORMULA -> "=" + FormulaLocale.fromEngine(c.cellFormula, locale)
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
        val collator = java.text.Collator.getInstance(locale).apply { strength = java.text.Collator.SECONDARY }
        val rows = snapRows(s, range).map { row ->
            val keyCell = s.getRow(row.src)?.getCell(byColumn)
            val key: Any? = keyCell?.let { kc ->
                val v = runCatching { evaluator.evaluate(kc) }.getOrNull()
                when (v?.cellType) {
                    CellType.NUMERIC -> v.numberValue
                    CellType.STRING -> v.stringValue.ifEmpty { null }
                    CellType.BOOLEAN -> v.booleanValue
                    else -> null
                }
            }
            row to key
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
        val filled = rows.filter { it.second != null }.sortedWith(compareBy(if (ascending) byValue else byValue.reversed()) { it.second!! })
        writeRows(sheet, range, (filled + rows.filter { it.second == null }).map { it.first }) // blanks last, in their original order
    }

    /**
     * Removes the rows of [range] that repeat an earlier row (same values in all its columns, capitals
     * not counted), as Excel's «Remove duplicates»: the first one stays, the rest close up inside
     * the range with their formulas and formats. [header]: the first row is titles and is kept.
     * @return how many rows were removed.
     */
    fun removeDuplicates(sheet: Int, range: CellRangeAddress, header: Boolean): Int {
        val first = if (header) range.firstRow + 1 else range.firstRow
        if (first > range.lastRow) return 0
        val body = CellRangeAddress(first, range.lastRow, range.firstColumn, range.lastColumn)
        val s = workbook.getSheetAt(sheet)
        val rows = snapRows(s, body)
        val seen = HashSet<String>()
        val keep = rows.filter { r ->
            seen.add((body.firstColumn..body.lastColumn).joinToString("\u0001") { c ->
                s.getRow(r.src)?.getCell(c)?.let { runCatching { formatter.formatCellValue(it, evaluator) }.getOrDefault("") }.orEmpty().trim().lowercase(locale)
            })
        }
        if (keep.size == rows.size) return 0
        writeRows(sheet, body, keep)
        return rows.size - keep.size
    }

    private class Snap(val type: CellType, val num: Double, val str: String?, val bool: Boolean, val formula: String?, val err: Byte, val style: org.apache.poi.ss.usermodel.CellStyle?)
    private class RowSnap(val src: Int, val cells: List<Snap?>)

    /** Each row of [range] as it is: exact values and types, formulas and styles. */
    private fun snapRows(s: org.apache.poi.ss.usermodel.Sheet, range: CellRangeAddress): List<RowSnap> =
        (range.firstRow..range.lastRow).map { r ->
            RowSnap(r, (range.firstColumn..range.lastColumn).map { c ->
                s.getRow(r)?.getCell(c)?.let { cell ->
                    Snap(cell.cellType,
                        if (cell.cellType == CellType.NUMERIC) cell.numericCellValue else 0.0,
                        if (cell.cellType == CellType.STRING) cell.stringCellValue else null,
                        cell.cellType == CellType.BOOLEAN && cell.booleanCellValue,
                        if (cell.cellType == CellType.FORMULA) cell.cellFormula else null,
                        if (cell.cellType == CellType.ERROR) cell.errorCellValue else 0,
                        cell.cellStyle)
                }
            })
        }

    /** Writes [rows] from the top of [range] (formulas follow their row); rows of the range left over are emptied. */
    private fun writeRows(sheet: Int, range: CellRangeAddress, rows: List<RowSnap>) {
        val s = workbook.getSheetAt(sheet)
        for (i in 0..(range.lastRow - range.firstRow)) {
            val r = range.firstRow + i
            val row = rows.getOrNull(i)
            for (j in 0..(range.lastColumn - range.firstColumn)) {
                val c = range.firstColumn + j
                val snap = row?.cells?.getOrNull(j)
                val target = (s.getRow(r) ?: s.createRow(r)).let { it.getCell(c) ?: it.createCell(c) }
                if (snap == null) { target.setBlank(); target.cellStyle = workbook.getCellStyleAt(0); continue }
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
        evaluator.clearAllCachedResultValues(); dataChanged()
    }

    /** A formula as it reads after moving [delta] rows: relative references follow, absolute ($A$1) do not. */
    private fun shiftFormula(formula: String, sheet: Int, delta: Int, colDelta: Int = 0): String {
        if (delta == 0 && colDelta == 0) return formula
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
                    is org.apache.poi.ss.formula.ptg.RefPtgBase -> {
                        val row = if (t.isRowRelative) t.row + delta else t.row
                        val col = if (t.isColRelative) t.column + colDelta else t.column
                        if (row < 0 || row > last || col < 0 || col >= maxColumns) ptgs[i] = org.apache.poi.ss.formula.ptg.RefErrorPtg() else { t.row = row; t.column = col }
                    }
                    is org.apache.poi.ss.formula.ptg.AreaPtgBase -> {
                        val first = if (t.isFirstRowRelative) t.firstRow + delta else t.firstRow
                        val lastRow = if (t.isLastRowRelative) t.lastRow + delta else t.lastRow
                        val fc = if (t.isFirstColRelative) t.firstColumn + colDelta else t.firstColumn
                        val lc = if (t.isLastColRelative) t.lastColumn + colDelta else t.lastColumn
                        if (first < 0 || lastRow > last || first > lastRow || fc < 0 || lc >= maxColumns || fc > lc) ptgs[i] = org.apache.poi.ss.formula.ptg.AreaErrPtg()
                        else { t.firstRow = first; t.lastRow = lastRow; t.firstColumn = fc; t.lastColumn = lc }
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
        structureChanged()
    }

    fun insertRow(sheet: Int, at: Int) {
        val s = workbook.getSheetAt(sheet)
        if (at <= s.lastRowNum) s.shiftRows(at, s.lastRowNum, 1, true, false)
        structureChanged()
    }

    fun deleteRow(sheet: Int, at: Int) {
        val s = workbook.getSheetAt(sheet)
        s.getRow(at)?.let { s.removeRow(it) }
        if (at < s.lastRowNum) s.shiftRows(at + 1, s.lastRowNum, -1, true, false)
        structureChanged()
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

    // ------------------------------------------------------------ conditional formatting

    private val cfEvalDelegate = lazy { org.apache.poi.ss.formula.ConditionalFormattingEvaluator(workbook, evaluator as org.apache.poi.ss.formula.WorkbookEvaluatorProvider) }
    private val cfEval by cfEvalDelegate
    private val cfCount = HashMap<Int, Int>()
    private val scaleStats = HashMap<String, Pair<Double, Double>>()

    /** Values changed: conditional formats are evaluated again. */
    private fun dataChanged() {
        if (cfEvalDelegate.isInitialized()) cfEval.clearAllCachedValues()
        scaleStats.clear()
    }

    /** Rules changed. */
    private fun cfChanged() {
        if (cfEvalDelegate.isInitialized()) { cfEval.clearAllCachedFormats(); cfEval.clearAllCachedValues() }
        cfCount.clear(); scaleStats.clear()
    }

    private fun cfRules(sheet: Int) = cfCount.getOrPut(sheet) { runCatching { workbook.getSheetAt(sheet).sheetConditionalFormatting.numConditionalFormattings }.getOrDefault(0) }

    private class Look(val fill: Int?, val text: Int?, val bar: Float?, val barColor: Int?)

    /** What the sheet's conditional formatting gives a cell: fill, text colour, data bar. */
    private fun look(sheet: Int, row: Int, col: Int, c: Cell): Look? {
        if (cfRules(sheet) == 0) return null
        var fill: Int? = null; var text: Int? = null; var bar: Float? = null; var barColor: Int? = null
        // Rules by priority: the first one that sets something wins, as in Excel.
        runCatching {
            for (r in cfEval.getConditionalFormattingForCell(CellReference(workbook.getSheetName(sheet), row, col, false, false))) {
                val rule = r.rule
                if (fill == null) rule.patternFormatting?.let { pf -> fill = colorRgb(pf.fillBackgroundColorColor) ?: colorRgb(pf.fillForegroundColorColor) }
                if (text == null) rule.fontFormatting?.let { ff -> text = colorRgb(ff.fontColor) }
            }
        }
        // Colour scales and data bars depend on the lowest and highest value of their range (POI does not evaluate them).
        val v = runCatching { evaluator.evaluate(c)?.takeIf { it.cellType == CellType.NUMERIC }?.numberValue }.getOrNull()
        if (v != null) runCatching {
            val scf = workbook.getSheetAt(sheet).sheetConditionalFormatting
            for (i in 0 until scf.numConditionalFormattings) {
                val f = scf.getConditionalFormattingAt(i)
                val ranges = f.formattingRanges
                if (ranges.none { it.isInRange(row, col) }) continue
                for (k in 0 until f.numberOfRules) {
                    val rule = f.getRule(k)
                    when (rule.conditionType) {
                        org.apache.poi.ss.usermodel.ConditionType.COLOR_SCALE -> if (fill == null) {
                            val colors = rule.colorScaleFormatting.colors.mapNotNull { colorRgb(it) }
                            if (colors.size >= 2) fill = scaleColor(colors, fraction(sheet, ranges, v))
                        }
                        org.apache.poi.ss.usermodel.ConditionType.DATA_BAR -> if (bar == null) {
                            // Excel's default: the smallest value still shows a short bar.
                            bar = 0.1f + 0.9f * fraction(sheet, ranges, v); barColor = colorRgb(rule.dataBarFormatting.color) ?: 0x638EC6
                        }
                        else -> {}
                    }
                }
            }
        }
        return if (fill == null && text == null && bar == null) null else Look(fill, text, bar, barColor)
    }

    /** Where [v] sits between the lowest and highest number of [ranges] (0..1). */
    private fun fraction(sheet: Int, ranges: Array<CellRangeAddress>, v: Double): Float {
        val key = "$sheet|" + ranges.joinToString(",") { it.formatAsString() }
        val (lo, hi) = scaleStats.getOrPut(key) {
            val all = ranges.flatMap { numbers(sheet, it).flatten().filterNotNull() }
            (all.minOrNull() ?: 0.0) to (all.maxOrNull() ?: 0.0)
        }
        return if (hi <= lo) 0.5f else ((v - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f)
    }

    private fun scaleColor(colors: List<Int>, t: Float): Int {
        val seg = (colors.size - 1) * t
        val i = seg.toInt().coerceAtMost(colors.size - 2)
        val f = seg - i
        fun ch(c: Int, sh: Int) = (c shr sh) and 255
        fun mix(sh: Int) = (ch(colors[i], sh) + (ch(colors[i + 1], sh) - ch(colors[i], sh)) * f).toInt().coerceIn(0, 255)
        return (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    private fun colorRgb(c: org.apache.poi.ss.usermodel.Color?): Int? = runCatching {
        when (c) {
            is org.apache.poi.ss.usermodel.ExtendedColor -> (c.rgbWithTint ?: c.rgb)?.let { rgbInt(it) }
            is org.apache.poi.hssf.util.HSSFColor -> c.triplet.let { t -> (t[0].toInt() shl 16) or (t[1].toInt() shl 8) or t[2].toInt() }
            else -> null
        }
    }.getOrNull()

    private fun extColor(rgb: Int): org.apache.poi.ss.usermodel.ExtendedColor =
        workbook.creationHelper.createExtendedColor().apply { this.rgb = byteArrayOf((rgb shr 16).toByte(), (rgb shr 8).toByte(), rgb.toByte()) }

    /** Adds a highlight rule to [range]; newer rules come after the ones already there. */
    fun addHighlight(sheet: Int, range: CellRangeAddress, h: Highlight) {
        val scf = workbook.getSheetAt(sheet).sheetConditionalFormatting
        val first = CellReference(range.firstRow, range.firstColumn).formatAsString()
        val all = range.formatAsString(null, true)
        fun num(d: Double) = java.math.BigDecimal.valueOf(d).stripTrailingZeros().toPlainString()
        val rule: org.apache.poi.ss.usermodel.ConditionalFormattingRule = when (h) {
            is Highlight.Compare -> when (h.op) {
                Highlight.Op.GREATER -> scf.createConditionalFormattingRule(org.apache.poi.ss.usermodel.ComparisonOperator.GT, num(h.a))
                Highlight.Op.LESS -> scf.createConditionalFormattingRule(org.apache.poi.ss.usermodel.ComparisonOperator.LT, num(h.a))
                Highlight.Op.EQUAL -> scf.createConditionalFormattingRule(org.apache.poi.ss.usermodel.ComparisonOperator.EQUAL, num(h.a))
                Highlight.Op.BETWEEN -> { val b = h.b ?: h.a
                    scf.createConditionalFormattingRule(org.apache.poi.ss.usermodel.ComparisonOperator.BETWEEN, num(minOf(h.a, b)), num(maxOf(h.a, b))) }
            }
            is Highlight.Contains -> scf.createConditionalFormattingRule("NOT(ISERROR(SEARCH(\"" + h.text.replace("\"", "\"\"") + "\",$first)))")
            is Highlight.Duplicates -> scf.createConditionalFormattingRule("AND($first<>\"\",COUNTIF($all,$first)>1)")
            is Highlight.Top -> scf.createConditionalFormattingRule("AND(ISNUMBER($first),$first" + (if (h.bottom) "<=SMALL(" else ">=LARGE(") + "$all,${h.n.coerceAtLeast(1)}))")
            is Highlight.Scale -> scf.createConditionalFormattingColorScaleRule().also { r ->
                val cs = r.colorScaleFormatting
                cs.numControlPoints = 2
                cs.thresholds = arrayOf(cs.createThreshold().apply { rangeType = org.apache.poi.ss.usermodel.ConditionalFormattingThreshold.RangeType.MIN },
                    cs.createThreshold().apply { rangeType = org.apache.poi.ss.usermodel.ConditionalFormattingThreshold.RangeType.MAX })
                cs.colors = arrayOf(extColor(h.low), extColor(h.high))
            }
            is Highlight.Bars -> scf.createConditionalFormattingRule(extColor(h.color))
        }
        val (fill, text) = when (h) {
            is Highlight.Compare -> h.fill to h.textColor
            is Highlight.Contains -> h.fill to h.textColor
            is Highlight.Duplicates -> h.fill to h.textColor
            is Highlight.Top -> h.fill to h.textColor
            else -> null to null
        }
        if (fill != null) rule.createPatternFormatting().apply {
            fillPattern = org.apache.poi.ss.usermodel.PatternFormatting.SOLID_FOREGROUND
            setFillBackgroundColor(extColor(fill))
        }
        if (text != null) rule.createFontFormatting().setFontColor(extColor(text))
        scf.addConditionalFormatting(arrayOf(range), rule)
        cfChanged()
    }

    /** Whether any highlight rule touches [range]. */
    fun hasHighlights(sheet: Int, range: CellRangeAddress): Boolean = runCatching {
        val scf = workbook.getSheetAt(sheet).sheetConditionalFormatting
        (0 until scf.numConditionalFormattings).any { i -> scf.getConditionalFormattingAt(i).formattingRanges.any { it.intersects(range) } }
    }.getOrDefault(false)

    /** Removes the highlight rules that touch [range]. @return how many were removed. */
    fun clearHighlights(sheet: Int, range: CellRangeAddress): Int {
        val scf = workbook.getSheetAt(sheet).sheetConditionalFormatting
        var n = 0
        for (i in scf.numConditionalFormattings - 1 downTo 0)
            if (scf.getConditionalFormattingAt(i).formattingRanges.any { it.intersects(range) }) { scf.removeConditionalFormatting(i); n++ }
        cfChanged()
        return n
    }

    // ------------------------------------------------------------ data validation

    /** Cell rules can be written (XLSX). */
    val supportsRules: Boolean get() = workbook is XSSFWorkbook

    /** Sets what the cells of [range] accept (null: anything). Replaces the rules that touched it. */
    fun setRule(sheet: Int, range: CellRangeAddress, rule: CellRule?) {
        val s = workbook.getSheetAt(sheet)
        removeRules(s, range)
        if (rule == null) return
        val h = s.dataValidationHelper
        val constraint = when (rule) {
            is CellRule.OneOf -> {
                val items = rule.items.map { it.replace(",", " ").replace("\"", "'").trim() }.filter { it.isNotEmpty() }.distinct()
                if (items.isEmpty()) return
                // Excel keeps a written list in a 255-character formula.
                if (items.joinToString(",").length > 255) throw SheetException("list_too_long", "List too long")
                h.createExplicitListConstraint(items.toTypedArray())
            }
            is CellRule.Number -> {
                fun num(d: Double) = java.math.BigDecimal.valueOf(d).stripTrailingZeros().toPlainString()
                val b = rule.b?.let { num(it) }
                if (rule.whole) h.createIntegerConstraint(rule.op, num(rule.a), b) else h.createDecimalConstraint(rule.op, num(rule.a), b)
            }
        }
        val dv = h.createValidation(constraint, org.apache.poi.ss.util.CellRangeAddressList(range.firstRow, range.lastRow, range.firstColumn, range.lastColumn))
        dv.showErrorBox = true
        dv.emptyCellAllowed = true
        // XSSF writes this flag inverted: "true" shows the drop-down arrow in Excel.
        if (dv is org.apache.poi.xssf.usermodel.XSSFDataValidation && rule is CellRule.OneOf) dv.suppressDropDownArrow = true
        s.addValidationData(dv)
    }

    private fun removeRules(s: org.apache.poi.ss.usermodel.Sheet, range: CellRangeAddress) {
        val ws = (s as? org.apache.poi.xssf.usermodel.XSSFSheet)?.ctWorksheet ?: return
        if (!ws.isSetDataValidations) return
        val list = ws.dataValidations
        for (i in list.sizeOfDataValidationArray() - 1 downTo 0) {
            val refs = list.getDataValidationArray(i).sqref?.map { it.toString() }.orEmpty().flatMap { it.split(' ') }.filter { it.isNotBlank() }
            if (refs.any { runCatching { CellRangeAddress.valueOf(it).intersects(range) }.getOrDefault(false) }) list.removeDataValidation(i)
        }
        if (list.sizeOfDataValidationArray() == 0) ws.unsetDataValidations() else list.count = list.sizeOfDataValidationArray().toLong()
    }

    /** What cell ([row], [col]) accepts, or null when it takes anything (or the rule is one Matita does not check). */
    fun ruleAt(sheet: Int, row: Int, col: Int): CellRule? = runCatching {
        val s = workbook.getSheetAt(sheet)
        val dv = s.dataValidations.lastOrNull { d -> d.regions.cellRangeAddresses.any { it.isInRange(row, col) } } ?: return null
        val c = dv.validationConstraint
        when (c.validationType) {
            org.apache.poi.ss.usermodel.DataValidationConstraint.ValidationType.LIST ->
                CellRule.OneOf(c.explicitListValues?.toList() ?: listFrom(sheet, c.formula1) ?: return null)
            org.apache.poi.ss.usermodel.DataValidationConstraint.ValidationType.INTEGER,
            org.apache.poi.ss.usermodel.DataValidationConstraint.ValidationType.DECIMAL,
            org.apache.poi.ss.usermodel.DataValidationConstraint.ValidationType.DATE ->
                CellRule.Number(c.operator, c.formula1?.toDoubleOrNull() ?: return null, c.formula2?.toDoubleOrNull(),
                    c.validationType == org.apache.poi.ss.usermodel.DataValidationConstraint.ValidationType.INTEGER)
            else -> null
        }
    }.getOrNull()

    /** Values of the cells a list rule points to ("$A$1:$A$5", "Lists!$B$2:$B$9" or a name). */
    private fun listFrom(sheet: Int, formula: String?): List<String>? {
        var f = formula?.trim()?.removePrefix("=") ?: return null
        workbook.getName(f)?.let { f = it.refersToFormula }
        val area = org.apache.poi.ss.util.AreaReference(f, workbook.spreadsheetVersion)
        val target = area.firstCell.sheetName?.let { workbook.getSheetIndex(it) }?.takeIf { it >= 0 } ?: sheet
        return area.allReferencedCells.map { ref -> workbook.getSheetAt(target).getRow(ref.row)?.getCell(ref.col.toInt())?.let { formatter.formatCellValue(it, evaluator) }.orEmpty() }
            .filter { it.isNotBlank() }.distinct()
    }

    /** Whether typing [input] in the cell keeps to its rule (empty and formulas always do). */
    fun accepts(sheet: Int, row: Int, col: Int, input: String): Boolean {
        val rule = ruleAt(sheet, row, col) ?: return true
        val t = input.trim()
        if (t.isEmpty() || t.startsWith("=")) return true
        return when (rule) {
            is CellRule.OneOf -> rule.items.any { it.trim().equals(t, ignoreCase = true) }
            is CellRule.Number -> {
                val v = when (val p = CellInput.parse(t, locale)) { is Parsed.Number -> p.value; is Parsed.DateTime -> p.serial; else -> return false }
                if (rule.whole && v != Math.floor(v)) return false
                val a = rule.a; val b = rule.b ?: a
                when (rule.op) {
                    org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.BETWEEN -> v >= minOf(a, b) && v <= maxOf(a, b)
                    org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.NOT_BETWEEN -> v < minOf(a, b) || v > maxOf(a, b)
                    org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.EQUAL -> v == a
                    org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.NOT_EQUAL -> v != a
                    org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.GREATER_THAN -> v > a
                    org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.LESS_THAN -> v < a
                    org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.GREATER_OR_EQUAL -> v >= a
                    org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.LESS_OR_EQUAL -> v <= a
                    else -> true
                }
            }
        }
    }

    // ------------------------------------------------------------ protection

    fun isProtected(sheet: Int): Boolean = runCatching { workbook.getSheetAt(sheet).protect }.getOrDefault(false)

    /** Protects the sheet as Excel does (cells stay locked unless their format unlocks them); empty password: none. */
    fun protect(sheet: Int, password: String) {
        val s = workbook.getSheetAt(sheet)
        if (password.isEmpty() && s is org.apache.poi.xssf.usermodel.XSSFSheet) s.enableLocking() else s.protectSheet(password)
    }

    /** Removes the protection if [password] is right (or the sheet has none). */
    fun unprotect(sheet: Int, password: String): Boolean {
        val s = workbook.getSheetAt(sheet)
        val ok = when (s) {
            is org.apache.poi.xssf.usermodel.XSSFSheet -> {
                val p = s.ctWorksheet.sheetProtection
                val hasPassword = p != null && (p.isSetPassword || p.isSetHashValue)
                !hasPassword || s.validateSheetPassword(password)
            }
            is org.apache.poi.hssf.usermodel.HSSFSheet -> s.password.toInt() == 0 ||
                s.password == org.apache.poi.poifs.crypt.CryptoFunctions.createXorVerifier1(password).toShort()
            else -> false
        }
        if (ok) {
            s.protectSheet(null)
            (s as? org.apache.poi.xssf.usermodel.XSSFSheet)?.ctWorksheet?.let { if (it.isSetSheetProtection) it.unsetSheetProtection() }
        }
        return ok
    }

    /** A protected sheet only lets people type in the cells its format unlocks (Excel's rule). */
    fun canEdit(sheet: Int, row: Int, col: Int): Boolean =
        !isProtected(sheet) || workbook.getSheetAt(sheet).getRow(row)?.getCell(col)?.cellStyle?.locked == false

    // ------------------------------------------------------------ charts in the file

    /** Real charts can be written into the file (XLSX). */
    val supportsCharts: Boolean get() = workbook is XSSFWorkbook

    /**
     * Inserts a real chart (Excel's own kind, which other apps show and edit) beside [range]:
     * first column = categories, other columns with numbers = series, a first row without
     * numbers = series names. PIE takes the first series.
     */
    fun insertChart(sheet: Int, range: CellRangeAddress, kind: FileChartKind, title: String?) {
        val s = workbook.getSheetAt(sheet) as? org.apache.poi.xssf.usermodel.XSSFSheet ?: throw SheetException("charts", "Charts need an XLSX file")
        val nums = numbers(sheet, range)
        val header = nums.size > 1 && nums.first().drop(1).all { it == null }
        val first = range.firstRow + if (header) 1 else 0
        if (first > range.lastRow) throw SheetException("chart_empty", "No numbers")
        val valueCols = (range.firstColumn + 1..range.lastColumn).filter { c -> nums.drop(if (header) 1 else 0).any { it.getOrNull(c - range.firstColumn) != null } }
        if (valueCols.isEmpty()) throw SheetException("chart_empty", "No numbers")
        val drawing = s.createDrawingPatriarch()
        val anchor = drawing.createAnchor(0, 0, 0, 0, range.lastColumn + 2, range.firstRow, range.lastColumn + 10, range.firstRow + 16)
        val chart = drawing.createChart(anchor)
        if (!title.isNullOrBlank()) { chart.setTitleText(title); chart.titleOverlay = false }
        chart.orAddLegend.position = org.apache.poi.xddf.usermodel.chart.LegendPosition.BOTTOM
        val cats = org.apache.poi.xddf.usermodel.chart.XDDFDataSourcesFactory.fromStringCellRange(s, CellRangeAddress(first, range.lastRow, range.firstColumn, range.firstColumn))
        val data = if (kind == FileChartKind.PIE) chart.createData(org.apache.poi.xddf.usermodel.chart.ChartTypes.PIE, null, null)
        else {
            val bottom = chart.createCategoryAxis(org.apache.poi.xddf.usermodel.chart.AxisPosition.BOTTOM)
            val left = chart.createValueAxis(org.apache.poi.xddf.usermodel.chart.AxisPosition.LEFT)
            left.crosses = org.apache.poi.xddf.usermodel.chart.AxisCrosses.AUTO_ZERO
            chart.createData(if (kind == FileChartKind.BAR) org.apache.poi.xddf.usermodel.chart.ChartTypes.BAR else org.apache.poi.xddf.usermodel.chart.ChartTypes.LINE, bottom, left)
        }
        (if (kind == FileChartKind.PIE) valueCols.take(1) else valueCols).forEach { c ->
            val vals = org.apache.poi.xddf.usermodel.chart.XDDFDataSourcesFactory.fromNumericCellRange(s, CellRangeAddress(first, range.lastRow, c, c))
            val ser = data.addSeries(cats, vals)
            if (header) ser.setTitle(cell(sheet, range.firstRow, c).display, CellReference(range.firstRow, c))
            (ser as? org.apache.poi.xddf.usermodel.chart.XDDFLineChartData.Series)?.let { it.setMarkerStyle(org.apache.poi.xddf.usermodel.chart.MarkerStyle.CIRCLE); it.setSmooth(false) }
        }
        when (data) {
            is org.apache.poi.xddf.usermodel.chart.XDDFBarChartData -> { data.barDirection = org.apache.poi.xddf.usermodel.chart.BarDirection.COL; data.setVaryColors(false) }
            is org.apache.poi.xddf.usermodel.chart.XDDFPieChartData -> data.setVaryColors(true)
            is org.apache.poi.xddf.usermodel.chart.XDDFLineChartData -> data.setVaryColors(false)
        }
        chart.plot(data)
    }

    /** The charts stored in a sheet, with their cells' current values (from Excel, Sheets or Matita). */
    fun charts(sheet: Int): List<SheetChart> {
        val s = workbook.getSheetAt(sheet) as? org.apache.poi.xssf.usermodel.XSSFSheet ?: return emptyList()
        val d = runCatching { s.drawingPatriarch }.getOrNull() ?: return emptyList()
        return d.charts.mapNotNull { ch ->
            runCatching {
                val plots = ch.chartSeries
                val data = plots.firstOrNull() ?: return@runCatching null
                val kind = when (data) {
                    is org.apache.poi.xddf.usermodel.chart.XDDFPieChartData, is org.apache.poi.xddf.usermodel.chart.XDDFDoughnutChartData -> FileChartKind.PIE
                    is org.apache.poi.xddf.usermodel.chart.XDDFLineChartData, is org.apache.poi.xddf.usermodel.chart.XDDFScatterChartData -> FileChartKind.LINE
                    else -> FileChartKind.BAR
                }
                val series = (0 until data.seriesCount).map { data.getSeries(it) }
                val cats = series.firstOrNull()?.categoryData?.let { src -> sourceValues(sheet, src).map { it?.let { v -> if (v is Double) java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString() else v.toString() }.orEmpty() } }.orEmpty()
                val values = series.map { ser -> sourceValues(sheet, ser.valuesData).map { (it as? Number)?.toDouble() ?: (it as? String)?.toDoubleOrNull() } }
                val names = series.mapIndexed { i, ser -> seriesName(ser) ?: "${i + 1}" }
                SheetChart(kind, runCatching { ch.titleText?.string }.getOrNull()?.takeIf { it.isNotBlank() }, cats, names, values)
            }.getOrNull()
        }
    }

    /** A chart's data as the cells hold it now (the file's cached copy only when the cells cannot be read). */
    private fun sourceValues(sheet: Int, src: org.apache.poi.xddf.usermodel.chart.XDDFDataSource<*>): List<Any?> {
        if (src.isReference) runCatching {
            val area = org.apache.poi.ss.util.AreaReference(src.dataRangeReference, workbook.spreadsheetVersion)
            val target = area.firstCell.sheetName?.let { workbook.getSheetIndex(it) }?.takeIf { it >= 0 } ?: sheet
            return area.allReferencedCells.map { ref ->
                workbook.getSheetAt(target).getRow(ref.row)?.getCell(ref.col.toInt())?.let { c ->
                    val v = runCatching { evaluator.evaluate(c) }.getOrNull()
                    when (v?.cellType) { CellType.NUMERIC -> v.numberValue; CellType.STRING -> v.stringValue; CellType.BOOLEAN -> v.booleanValue.toString(); else -> null }
                }
            }
        }
        return (0 until src.pointCount).map { runCatching { src.getPointAt(it) }.getOrNull() }
    }

    private fun seriesName(ser: org.apache.poi.xddf.usermodel.chart.XDDFChartData.Series): String? = runCatching {
        val m = generateSequence<Class<*>>(ser.javaClass) { it.superclass }.firstNotNullOf { k -> runCatching { k.getDeclaredMethod("getSeriesText") }.getOrNull() }
        m.isAccessible = true
        val tx = m.invoke(ser) as? org.openxmlformats.schemas.drawingml.x2006.chart.CTSerTx ?: return null
        when {
            tx.isSetV -> tx.v
            tx.isSetStrRef -> {
                val ref = tx.strRef
                runCatching { CellReference(ref.f).let { r -> workbook.getSheet(r.sheetName ?: workbook.getSheetName(0))?.getRow(r.row)?.getCell(r.col.toInt())?.let { formatter.formatCellValue(it, evaluator) } } }.getOrNull()
                    ?: ref.strCache?.ptList?.firstOrNull()?.v
            }
            else -> null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }


    override fun close() = workbook.close()

    // ------------------------------------------------------------ summary (pivot table)

    /** A group of the summary: the value as written in the data (number, text or yes/no) and how it reads. */
    class PivotKey(val value: Any?, val label: String, internal val style: org.apache.poi.ss.usermodel.CellStyle?)

    /** The different values of column [col] in the data rows of [range] (first row = titles), in order. */
    fun pivotKeys(sheet: Int, range: CellRangeAddress, col: Int): List<PivotKey> {
        val s = workbook.getSheetAt(sheet)
        val seen = LinkedHashMap<String, PivotKey>()
        for (r in range.firstRow + 1..range.lastRow) {
            val c = s.getRow(r)?.getCell(col)
            val label = c?.let { runCatching { formatter.formatCellValue(it, evaluator) }.getOrDefault("") }.orEmpty().trim()
            // Excel's IFS functions match text without minding capitals: so do the groups.
            val k = label.lowercase(locale)
            if (k in seen) continue
            val v: Any? = when {
                c == null || label.isEmpty() -> null
                else -> when (val t = if (c.cellType == CellType.FORMULA) evaluator.evaluateFormulaCell(c) else c.cellType) {
                    CellType.NUMERIC -> c.numericCellValue
                    CellType.BOOLEAN -> c.booleanCellValue
                    else -> if (t == CellType.ERROR) label else c.stringCellValue.trim()
                }
            }
            seen[k] = PivotKey(v, label, c?.cellStyle)
        }
        val coll = java.text.Collator.getInstance(locale).apply { strength = java.text.Collator.PRIMARY }
        // Numbers and dates by size, words alphabetically; the empty group last.
        return seen.values.sortedWith(compareBy<PivotKey> { when (it.value) { null -> 2; is Double -> 0; else -> 1 } }
            .thenComparator { a, b -> val x = a.value; val y = b.value; if (x is Double && y is Double) x.compareTo(y) else coll.compare(a.label, b.label) })
    }

    /**
     * The summary as it will look, worked out here (for the live preview before creating it):
     * one row per group of [spec].rowCol, one column per group of colCol (or one), totals last.
     */
    fun pivotPreview(sheet: Int, spec: PivotSpec, maxKeys: Int = 200): PivotTable {
        val s = workbook.getSheetAt(sheet)
        val rows = pivotKeys(sheet, spec.range, spec.rowCol).take(maxKeys)
        val cols = spec.colCol?.let { pivotKeys(sheet, spec.range, it).take(maxKeys) }
        fun key(r: Int, c: Int) = s.getRow(r)?.getCell(c)?.let { runCatching { formatter.formatCellValue(it, evaluator) }.getOrDefault("") }.orEmpty().trim().lowercase(locale)
        val acc = HashMap<Pair<String?, String?>, MutableList<Double>>()
        val count = HashMap<Pair<String?, String?>, Int>()
        for (r in spec.range.firstRow + 1..spec.range.lastRow) {
            val rk = key(r, spec.rowCol); val ck = spec.colCol?.let { key(r, it) }
            val v = s.getRow(r)?.getCell(spec.valueCol)?.let { c ->
                when (if (c.cellType == CellType.FORMULA) evaluator.evaluateFormulaCell(c) else c.cellType) { CellType.NUMERIC -> c.numericCellValue; else -> null }
            }
            for (k in listOf(Pair(rk, ck), Pair(rk, null), Pair(null, ck), Pair(null, null)).distinct()) {
                count[k] = (count[k] ?: 0) + 1
                if (v != null) acc.getOrPut(k) { ArrayList() }.add(v)
            }
        }
        fun calc(k: Pair<String?, String?>): Double? {
            val xs = acc[k].orEmpty()
            return when (spec.calc) {
                PivotCalc.COUNT -> (count[k] ?: 0).toDouble()
                PivotCalc.SUM -> xs.sum()
                PivotCalc.AVERAGE -> if (xs.isEmpty()) null else xs.average()
                PivotCalc.MAX -> xs.maxOrNull() ?: 0.0
                PivotCalc.MIN -> xs.minOrNull() ?: 0.0
            }
        }
        val colKeys: List<String?> = cols?.map { it.label.lowercase(locale) } ?: emptyList()
        val values = rows.map { rk ->
            val r = rk.label.lowercase(locale)
            (if (cols == null) emptyList() else colKeys.map { calc(Pair(r, it)) }) + calc(Pair(r, if (cols == null) null else null))
        }
        val totals = (if (cols == null) emptyList() else colKeys.map { calc(Pair(null, it)) }) + calc(Pair(null, null))
        return PivotTable(rows.map { it.label }, cols?.map { it.label }, values, totals)
    }

    /**
     * Writes the summary on a new sheet named [name], with formulas (SUMIFS, COUNTIFS…) that point
     * to the data: when the numbers change, the summary follows, here and in Excel.
     * @return the index of the new sheet.
     */
    fun createPivot(sheet: Int, spec: PivotSpec, name: String, title: String, emptyLabel: String, totalLabel: String, calcLabel: String): Int {
        val src = workbook.getSheetAt(sheet)
        val rows = pivotKeys(sheet, spec.range, spec.rowCol)
        val cols = spec.colCol?.let { pivotKeys(sheet, spec.range, it) }
        val idx = addSheet(name)
        val out = workbook.getSheetAt(idx)
        val q = "'" + src.sheetName.replace("'", "''") + "'!"
        val first = spec.range.firstRow + 1; val last = maxOf(first, spec.range.lastRow)
        fun area(col: Int) = q + "$" + columnName(col) + "$" + (first + 1) + ":$" + columnName(col) + "$" + (last + 1)
        val vArea = area(spec.valueCol); val rArea = area(spec.rowCol); val cArea = spec.colCol?.let { area(it) }

        // A summary that reads at a glance, here and in Excel: a tinted heading row, soft bands,
        // the totals row set apart. Ink and tints from the app's cobalt.
        val ink = rgb(0x1F, 0x2A, 0x5C); val accent = rgb(0x34, 0x51, 0xD1)
        val tint = rgb(0xE2, 0xE7, 0xFF); val band = rgb(0xF4, 0xF6, 0xFB); val hair = rgb(0xDD, 0xDE, 0xE3)
        fun font(bold: Boolean, size: Short? = null, color: org.apache.poi.xssf.usermodel.XSSFColor? = null) =
            (workbook.createFont() as org.apache.poi.xssf.usermodel.XSSFFont).apply { this.bold = bold; size?.let { fontHeightInPoints = it }; color?.let { setColor(it) } }
        fun style(fill: org.apache.poi.xssf.usermodel.XSSFColor? = null, f: org.apache.poi.ss.usermodel.Font? = null, right: Boolean = false,
                  top: org.apache.poi.xssf.usermodel.XSSFColor? = null, bottom: org.apache.poi.xssf.usermodel.XSSFColor? = null, strong: Boolean = false) =
            (workbook.createCellStyle() as org.apache.poi.xssf.usermodel.XSSFCellStyle).apply {
                fill?.let { setFillForegroundColor(it); fillPattern = org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND }
                f?.let { setFont(it) }
                verticalAlignment = org.apache.poi.ss.usermodel.VerticalAlignment.CENTER
                if (right) alignment = org.apache.poi.ss.usermodel.HorizontalAlignment.RIGHT
                top?.let { borderTop = if (strong) org.apache.poi.ss.usermodel.BorderStyle.MEDIUM else org.apache.poi.ss.usermodel.BorderStyle.THIN; setTopBorderColor(it) }
                bottom?.let { borderBottom = if (strong) org.apache.poi.ss.usermodel.BorderStyle.MEDIUM else org.apache.poi.ss.usermodel.BorderStyle.THIN; setBottomBorderColor(it) }
            }
        val titleStyle = style(f = font(true, 14, ink))
        val head = style(tint, font(true, color = ink), bottom = accent, strong = true)
        val headNum = style(tint, font(true, color = ink), right = true, bottom = accent, strong = true)
        val label = arrayOf(style(bottom = hair), style(band, bottom = hair))
        val totalStyle = style(tint, font(true, color = ink), top = accent)
        // Results read like the data they come from (money stays money), counts are plain numbers.
        val valueFormat = src.getRow(first)?.getCell(spec.valueCol)?.cellStyle?.dataFormat
        fun numStyle(base: org.apache.poi.ss.usermodel.CellStyle): org.apache.poi.ss.usermodel.CellStyle = workbook.createCellStyle().apply {
            cloneStyleFrom(base)
            if (spec.calc != PivotCalc.COUNT && valueFormat != null) dataFormat = valueFormat
            else if (spec.calc == PivotCalc.AVERAGE) dataFormat = workbook.createDataFormat().getFormat("0.00")
        }
        val plain = arrayOf(numStyle(label[0]), numStyle(label[1])); val plainTotal = numStyle(totalStyle)
        // A row's own total: bold, without the line that only the totals row carries.
        val rowTotal = arrayOf(numStyle(style(bottom = hair, f = font(true, color = ink))), numStyle(style(band, bottom = hair, f = font(true, color = ink))))

        out.createRow(0).apply { heightInPoints = 24f }.createCell(0).apply { setCellValue(title); cellStyle = titleStyle }
        val hr = out.createRow(2).apply { heightInPoints = 22f }
        hr.createCell(0).apply { setCellValue(src.getRow(spec.range.firstRow)?.getCell(spec.rowCol)?.let { formatter.formatCellValue(it, evaluator) }.orEmpty().ifBlank { columnName(spec.rowCol) }); cellStyle = head }
        val colCount = cols?.size ?: 0
        cols?.forEachIndexed { i, k -> hr.createCell(1 + i).apply { writeKey(this, k, emptyLabel); cellStyle = headNum } }
        hr.createCell(1 + colCount).apply { setCellValue(if (cols == null) calcLabel else totalLabel); cellStyle = headNum }

        fun crit(area: String, keyRef: String?, key: PivotKey?): List<String> = when {
            key == null -> emptyList()
            key.value == null -> listOf(area, "\"=\"")         // the empty group: cells with nothing in them
            else -> listOf(area, keyRef!!)
        }
        fun formula(rowKey: PivotKey?, rowRef: String?, colKey: PivotKey?, colRef: String?): String {
            val c = crit(rArea, rowRef, rowKey) + (if (cArea != null) crit(cArea, colRef, colKey) else emptyList())
            val args = c.joinToString(",")
            return when (spec.calc) {
                PivotCalc.SUM -> if (c.isEmpty()) "SUM($vArea)" else "SUMIFS($vArea,$args)"
                PivotCalc.COUNT -> if (c.isEmpty()) "ROWS($rArea)" else "COUNTIFS($args)"
                PivotCalc.AVERAGE -> if (c.isEmpty()) "IFERROR(AVERAGE($vArea),\"\")" else "IFERROR(AVERAGEIFS($vArea,$args),\"\")"
                PivotCalc.MAX -> if (c.isEmpty()) "MAX($vArea)" else "MAXIFS($vArea,$args)"
                PivotCalc.MIN -> if (c.isEmpty()) "MIN($vArea)" else "MINIFS($vArea,$args)"
            }
        }
        rows.forEachIndexed { i, rk ->
            val r = out.createRow(3 + i).apply { heightInPoints = 18f }
            val b = i % 2
            r.createCell(0).also { c -> writeKey(c, rk, emptyLabel); c.cellStyle = workbook.createCellStyle().apply { cloneStyleFrom(label[b]); if (c.cellType == CellType.NUMERIC) dataFormat = rk.style?.dataFormat ?: 0.toShort() } }
            val rowRef = "\$A" + (4 + i)
            cols?.forEachIndexed { j, ck ->
                r.createCell(1 + j).apply { cellFormula = formula(rk, rowRef, ck, columnName(1 + j) + "\$3"); cellStyle = plain[b] }
            }
            r.createCell(1 + colCount).apply { cellFormula = formula(rk, rowRef, null, null); cellStyle = if (cols == null) plain[b] else rowTotal[b] }
        }
        val tr = out.createRow(3 + rows.size).apply { heightInPoints = 20f }
        tr.createCell(0).apply { setCellValue(totalLabel); cellStyle = totalStyle }
        cols?.forEachIndexed { j, ck -> tr.createCell(1 + j).apply { cellFormula = formula(null, null, ck, columnName(1 + j) + "\$3"); cellStyle = plainTotal } }
        tr.createCell(1 + colCount).apply { cellFormula = formula(null, null, null, null); cellStyle = plainTotal }

        out.setColumnWidth(0, (maxOf(12, (rows.maxOfOrNull { it.label.length } ?: 0) + 2).coerceAtMost(40)) * 256)
        for (j in 1..colCount + 1) out.setColumnWidth(j, 14 * 256)
        structureChanged()
        return idx
    }

    private fun rgb(r: Int, g: Int, b: Int) = org.apache.poi.xssf.usermodel.XSSFColor(byteArrayOf(r.toByte(), g.toByte(), b.toByte()), null)

    private fun writeKey(c: Cell, k: PivotKey, emptyLabel: String) {
        when (val v = k.value) {
            null -> c.setCellValue(emptyLabel)
            is Double -> {
                c.setCellValue(v)
                // Dates and money keep their look.
                k.style?.let { st -> c.cellStyle = workbook.createCellStyle().apply { dataFormat = st.dataFormat } }
            }
            is Boolean -> c.setCellValue(v)
            else -> c.setCellValue(v.toString())
        }
    }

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
        init { io.matita.engine.PoiLimits.ensure() }
        private val EMPTY = CellView("", "")

        fun open(input: InputStream, locale: Locale = Locale.getDefault()): SheetSession =
            SheetSession(WorkbookFactory.create(input), false, locale)

        /** An OpenDocument spreadsheet, read into an Excel workbook (sheets, values, formulas, bold). */
        fun importOds(input: InputStream, locale: Locale = Locale.getDefault()): SheetSession =
            SheetSession(io.matita.engine.convert.OdsReader.read(input), false, locale)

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
