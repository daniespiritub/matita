// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.sheet

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Highlight
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PlaylistRemove
import androidx.compose.material.icons.outlined.PivotTableChart
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.Functions
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.TableRows
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Backspace
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.ConfirmDialog
import io.matita.app.ui.common.Printing
import io.matita.app.ui.common.TextInputDialog
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.common.isSimple
import io.matita.app.ui.editor.OnStop
import io.matita.app.ui.editor.Recovery
import io.matita.app.ui.editor.SaveState
import io.matita.app.ui.editor.text.ColorDialog
import io.matita.app.ui.editor.text.ErrorBox
import io.matita.app.ui.editor.text.Notice
import io.matita.app.ui.editor.text.PdfExport
import io.matita.app.ui.editor.withExtension
import io.matita.engine.format.DocFormat
import io.matita.engine.sheet.CellAlign
import io.matita.engine.sheet.CellFormat
import io.matita.engine.sheet.CellView
import io.matita.engine.sheet.SheetException
import io.matita.engine.sheet.SheetSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.poi.ss.util.CellRangeAddress

private data class Sel(val r1: Int, val c1: Int, val r2: Int = r1, val c2: Int = c1) {
    val top get() = minOf(r1, r2); val bottom get() = maxOf(r1, r2)
    val left get() = minOf(c1, c2); val right get() = maxOf(c1, c2)
    val range get() = CellRangeAddress(top, bottom, left, right)
    fun contains(r: Int, c: Int) = r in top..bottom && c in left..right
    val single get() = r1 == r2 && c1 == c2
}

private data class ViewFilter(val col: Int, val text: String)

/** One step of the undo history: a single cell (cheap), or the whole workbook for bigger changes. */
private sealed interface UndoStep {
    class CellChange(val sheet: Int, val row: Int, val col: Int, val before: String, val after: String) : UndoStep
    class Whole(val bytes: ByteArray) : UndoStep
}

/** What was copied: the cells as typed (formulas move when pasted) and as shown (for other apps). */
private class Clip(val sheet: Int, val top: Int, val left: Int, val cells: List<List<String>>, val cut: Boolean, val text: String)

/** Common functions offered in the function picker (the engine supports many more). */
private val FUNCTIONS = listOf("SUM", "AVERAGE", "MIN", "MAX", "COUNT", "COUNTA", "IF", "ROUND", "SUMIF", "COUNTIF", "VLOOKUP", "TODAY", "NOW", "CONCATENATE", "LEN", "UPPER", "ABS", "AND", "OR", "IFERROR")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SheetEditorScreen(vm: AppViewModel, initialRef: DocRef, format: DocFormat) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val simple = isSimple()
    val settings by vm.settings.collectAsState()
    val ext = format.extension
    var ref by remember { mutableStateOf(initialRef) }
    var session by remember { mutableStateOf<SheetSession?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var askRecovery by remember { mutableStateOf<java.io.File?>(null) }
    var state by remember { mutableStateOf(SaveState.SAVED) }
    var sheet by remember { mutableIntStateOf(0) }
    var version by remember { mutableIntStateOf(0) } // bumps after every change → grid recomposes
    var sel by remember { mutableStateOf(Sel(0, 0)) }
    var rangeMode by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var caret by remember { mutableIntStateOf(0) }
    var focusTick by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf<ViewFilter?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var formulaError by remember { mutableStateOf<String?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var cellMenu by remember { mutableStateOf(false) }
    var wrongPassword by remember { mutableStateOf(false) }

    val original = remember { io.matita.app.ui.editor.OriginalCopy(ctx, vm.io, initialRef.uri) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { original.clear() } }
    var askRevert by remember { mutableStateOf(false) }
    var showVersions by remember { mutableStateOf(false) }
    suspend fun load(from: java.io.File?) {
        session = withContext(Dispatchers.IO) {
            val open = { from?.inputStream() ?: vm.io.open(initialRef) }
            // The recovery copy of a CSV is CSV too, so it must be read the same way.
            if (format == DocFormat.CSV) open().use { SheetSession.openCsv(it) } else open().use { SheetSession.open(it) }
        }
        state = if (from != null) SaveState.DIRTY else SaveState.SAVED
        original.keep(ref, fresh = from == null)
    }
    LaunchedEffect(initialRef) {
        try { Recovery.find(ctx, initialRef.uri, ext)?.let { askRecovery = it } ?: load(null) } catch (t: Throwable) { error = t }
    }
    val s = session

    fun changed() { version++; state = SaveState.DIRTY }

    // ---------------------------------------------------------------- undo / redo
    val undoStack = remember { ArrayDeque<UndoStep>() }
    val redoStack = remember { ArrayDeque<UndoStep>() }
    fun bounded(stack: ArrayDeque<UndoStep>) {
        while (stack.size > 60 || (stack.size > 1 && stack.sumOf { (it as? UndoStep.Whole)?.bytes?.size?.toLong() ?: 0L } > 48L * 1024 * 1024)) stack.removeFirst()
    }
    fun record(step: UndoStep) { undoStack.addLast(step); bounded(undoStack); redoStack.clear() }
    fun replaceSession(next: SheetSession) {
        val old = session; session = next; runCatching { old?.close() }
        sheet = sheet.coerceIn(0, next.sheetNames.size - 1)
    }

    val cellCache = remember(s, sheet, version) { HashMap<Long, CellView>() }
    fun cell(r: Int, c: Int): CellView = cellCache.getOrPut((r.toLong() shl 20) or c.toLong()) { s!!.cell(sheet, r, c) }

    LaunchedEffect(sel, sheet, version, s) { if (s != null && !editing) { input = s.cell(sheet, sel.r1, sel.c1).input; caret = input.length } }

    /** What a cell's rule allows, said to the person who typed something else. */
    fun refusal(r: io.matita.engine.sheet.CellRule): String = when (r) {
        is io.matita.engine.sheet.CellRule.OneOf -> ctx.getString(R.string.rule_refused_list, r.items.take(8).joinToString(", ") + if (r.items.size > 8) "…" else "")
        is io.matita.engine.sheet.CellRule.Number -> {
            val kind = ctx.getString(if (r.whole) R.string.rule_kind_whole else R.string.rule_kind_number)
            val nf = { d: Double -> io.matita.engine.sheet.CellInput.numberText(d, java.util.Locale.getDefault()) }
            when (r.op) {
                org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.BETWEEN -> ctx.getString(R.string.rule_refused_between, kind, nf(r.a), nf(r.b ?: r.a))
                org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.GREATER_OR_EQUAL, org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.GREATER_THAN -> ctx.getString(R.string.rule_refused_min, kind, nf(r.a))
                org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.LESS_OR_EQUAL, org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.LESS_THAN -> ctx.getString(R.string.rule_refused_max, kind, nf(r.a))
                else -> ctx.getString(R.string.rule_refused)
            }
        }
    }

    /** Writes what is being typed into the selected cell. False when it is not valid (the text stays in the bar). */
    fun commit(moveDown: Boolean): Boolean {
        val ss = s ?: return false
        return try {
            val before = ss.cell(sheet, sel.r1, sel.c1).input
            if (input != before && !ss.canEdit(sheet, sel.r1, sel.c1)) {
                formulaError = ctx.getString(R.string.protected_cell); return false
            }
            if (input != before && !ss.accepts(sheet, sel.r1, sel.c1, input)) {
                // Like Excel's stop message: the value is not written and the bar says what is allowed.
                formulaError = ss.ruleAt(sheet, sel.r1, sel.c1)?.let { refusal(it) } ?: ctx.getString(R.string.rule_refused); return false
            }
            if (input != before) {
                ss.setCell(sheet, sel.r1, sel.c1, input.trim())
                record(UndoStep.CellChange(sheet, sel.r1, sel.c1, before, input.trim())); changed()
            }
            formulaError = null; editing = false
            if (moveDown) sel = Sel((sel.r1 + 1).coerceAtMost(ss.maxRows - 1), sel.c1)
            true
        } catch (e: SheetException) {
            formulaError = ctx.getString(R.string.formula_invalid); false
        }
    }

    /** Before anything that changes what the bar refers to (another cell, sheet, rows…): finish the typing first. */
    fun settle(): Boolean = !editing || commit(false)

    /** Any change other than typing in one cell: the workbook is kept first so it can be undone. */
    fun mutate(guard: Boolean = true, block: (SheetSession) -> Unit) {
        val ss = s ?: return
        if (!settle()) return
        // A protected sheet only takes typing in its unlocked cells (Excel's default protection).
        if (guard && ss.isProtected(sheet)) { vm.say(ctx.getString(R.string.protected_sheet_action)); return }
        val before = runCatching { ss.snapshot() }.getOrNull()
        try { block(ss) } catch (t: Throwable) { vm.say(friendlyError(ctx, t)); return }
        before?.let { record(UndoStep.Whole(it)) }
        changed()
    }

    fun undo() {
        val ss = s ?: return
        if (!settle()) return
        when (val st = undoStack.removeLastOrNull() ?: return) {
            is UndoStep.CellChange -> { runCatching { ss.setCell(st.sheet, st.row, st.col, st.before) }; redoStack.addLast(st); sheet = st.sheet; sel = Sel(st.row, st.col) }
            is UndoStep.Whole -> { runCatching { redoStack.addLast(UndoStep.Whole(ss.snapshot())); replaceSession(ss.fromSnapshot(st.bytes)) } }
        }
        bounded(redoStack); changed()
    }

    fun redo() {
        val ss = s ?: return
        if (!settle()) return
        when (val st = redoStack.removeLastOrNull() ?: return) {
            is UndoStep.CellChange -> { runCatching { ss.setCell(st.sheet, st.row, st.col, st.after) }; undoStack.addLast(st); sheet = st.sheet; sel = Sel(st.row, st.col) }
            is UndoStep.Whole -> { runCatching { undoStack.addLast(UndoStep.Whole(ss.snapshot())); replaceSession(ss.fromSnapshot(st.bytes)) } }
        }
        bounded(undoStack); changed()
    }

    // ---------------------------------------------------------------- clipboard
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var clip by remember { mutableStateOf<Clip?>(null) }
    fun copy(cut: Boolean) {
        val ss = s ?: return
        if (!settle()) return
        val r = sel.range
        if ((r.lastRow - r.firstRow + 1).toLong() * (r.lastColumn - r.firstColumn + 1) > 50_000) { vm.say(ctx.getString(R.string.too_many_cells)); return }
        val cells = (r.firstRow..r.lastRow).map { row -> (r.firstColumn..r.lastColumn).map { c -> ss.copyText(sheet, row, c) } }
        // Other apps get what is shown, separated by tabs (pasting into another spreadsheet keeps the columns).
        val text = (r.firstRow..r.lastRow).joinToString("\n") { row -> (r.firstColumn..r.lastColumn).joinToString("\t") { c -> ss.cell(sheet, row, c).display } }
        clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
        clip = Clip(sheet, r.firstRow, r.firstColumn, cells, cut, text)
        vm.say(ctx.getString(if (cut) R.string.cut_done else R.string.copied))
    }
    fun paste() {
        val c = clip
        val sys = clipboard.getText()?.text
        if (c != null && (sys == null || sys == c.text)) {
            mutate { ss ->
                c.cells.forEachIndexed { i, row -> row.forEachIndexed { j, v -> ss.paste(sheet, sel.top + i, sel.left + j, v, c.top + i, c.left + j) } }
                if (c.cut && (c.sheet != sheet || c.top != sel.top || c.left != sel.left)) {
                    // Moving: the source empties, except where the pasted block landed on top of it.
                    c.cells.forEachIndexed { i, row -> row.indices.forEach { j ->
                        val rr = c.top + i; val cc = c.left + j
                        val inTarget = c.sheet == sheet && rr in sel.top until sel.top + c.cells.size && cc in sel.left until sel.left + row.size
                        if (!inTarget) ss.clear(c.sheet, CellRangeAddress(rr, rr, cc, cc))
                    } }
                }
            }
            sel = Sel(sel.top, sel.left, sel.top + c.cells.size - 1, sel.left + (c.cells.firstOrNull()?.size ?: 1) - 1)
            if (c.cut) clip = null
        } else if (!sys.isNullOrEmpty()) {
            // Text from another app: tabs and lines become columns and rows.
            val rows = sys.trimEnd('\n', '\r').split(Regex("\r?\n")).map { it.split('\t') }
            mutate { ss -> rows.forEachIndexed { i, row -> row.forEachIndexed { j, v -> ss.setCell(sheet, sel.top + i, sel.left + j, v) } } }
            sel = Sel(sel.top, sel.left, sel.top + rows.size - 1, sel.left + (rows.maxOfOrNull { it.size } ?: 1) - 1)
        } else vm.say(ctx.getString(R.string.nothing_to_paste))
    }
    fun clearSelection() = mutate { it.clear(sheet, sel.range) }

    var lastFind by remember { mutableStateOf("") }
    /** Finds the next cell (after the selected one, row by row) that shows [q], ignoring case and accents. */
    fun findNext(ss: SheetSession, q: String) {
        if (q.isBlank()) return
        val key = io.matita.core.files.LibraryRepository.fold(q)
        val (rows, cols) = ss.usedSize(sheet)
        val start = sel.r1 * cols + sel.c1
        val total = rows * cols
        for (k in 1..total) {
            val i = (start + k) % total; val r = i / cols; val c = i % cols
            if (io.matita.core.files.LibraryRepository.fold(ss.cell(sheet, r, c).display).contains(key)) { if (settle()) sel = Sel(r, c); return }
        }
        vm.say(ctx.getString(R.string.search_none))
    }

    /** AutoSum, like Excel's Σ: the numbers above (or to the left), or the selected range. */
    fun autoSum() {
        val ss = s ?: return
        if (!settle()) return
        val fn = io.matita.engine.sheet.FormulaLocale.FUNCTIONS.first().name(java.util.Locale.getDefault())
        val sepRange = { r: CellRangeAddress -> r.formatAsString() }
        if (!sel.single) {
            val r = sel.range
            sel = Sel((r.lastRow + 1).coerceAtMost(ss.maxRows - 1), r.firstColumn)
            input = "=$fn(${sepRange(r)})"; caret = input.length; editing = true; focusTick++
            return
        }
        var top = sel.r1 - 1
        while (top >= 0 && cell(top, sel.c1).isNumber) top--
        val range = if (top < sel.r1 - 1) CellRangeAddress(top + 1, sel.r1 - 1, sel.c1, sel.c1) else {
            var left = sel.c1 - 1
            while (left >= 0 && cell(sel.r1, left).isNumber) left--
            if (left < sel.c1 - 1) CellRangeAddress(sel.r1, sel.r1, left + 1, sel.c1 - 1) else null
        }
        input = "=$fn(" + (range?.let(sepRange) ?: "") + ")"; caret = input.length - if (range == null) 1 else 0; editing = true; focusTick++
    }
    /** Fill down: the first row of the selection is copied into the rest (formulas follow each row). */
    fun fillDown() = mutate { ss ->
        val r = sel.range
        for (c in r.firstColumn..r.lastColumn) {
            val v = ss.copyText(sheet, r.firstRow, c)
            for (row in r.firstRow + 1..r.lastRow) ss.paste(sheet, row, c, v, r.firstRow, c)
        }
    }

    suspend fun save(silent: Boolean): Boolean {
        val ss = s ?: return false
        if (editing && !commit(false)) return false
        val startedAt = version
        state = SaveState.SAVING
        return try {
            // The workbook is not thread-safe: it is written to memory here, on the same thread as the
            // edits, and only the finished bytes go to the disk in the background.
            val bytes = java.io.ByteArrayOutputStream().also { ss.save(it) }.toByteArray()
            withContext(Dispatchers.IO) {
                var target = ref
                if (!vm.io.canWrite(target)) {
                    val e = vm.library.createFile("", if (format == DocFormat.CSV) target.name else target.name) {}
                    target = DocRef(e.uri, e.name)
                }
                vm.io.save(target) { it.write(bytes) }
                Recovery.clear(ctx, initialRef.uri, ext)
                if (target != ref) withContext(Dispatchers.Main) {
                    ref = target; vm.library.recordOpened(target.uri, target.name, null)
                    vm.say(ctx.getString(R.string.saved_as_copy, target.name))
                }
            }
            // Edits made while the file was being written are not in it: keep them marked as unsaved.
            state = if (version == startedAt) SaveState.SAVED else SaveState.DIRTY
            if (silent) original.autosaved = true else { original.autosaved = false; original.keep(ref) }
            if (!silent) vm.say(ctx.getString(if (format == DocFormat.CSV && ss.sheetNames.size > 1) R.string.csv_first_sheet_only else R.string.saved))
            version++
            true
        } catch (t: Throwable) { state = SaveState.DIRTY; vm.say(friendlyError(ctx, t)); false }
    }

    suspend fun writeRecovery(ss: SheetSession) = runCatching {
        val bytes = java.io.ByteArrayOutputStream().also { ss.save(it) }.toByteArray()
        withContext(Dispatchers.IO) { Recovery.write(ctx, initialRef.uri, ext) { it.write(bytes) } }
    }

    LaunchedEffect(s) {
        while (s != null) {
            delay(15_000)
            if (state != SaveState.DIRTY || editing) continue
            if (settings?.autosave == true && withContext(Dispatchers.IO) { vm.io.canWrite(ref) }) save(true)
            else writeRecovery(s)
        }
    }
    OnStop {
        if (editing) commit(false) // text typed but not confirmed is kept too
        if (state == SaveState.DIRTY && s != null) scope.launch {
            if (settings?.autosave == true && vm.io.canWrite(ref)) save(true) else writeRecovery(s)
        }
    }

    var confirmLeave by remember { mutableStateOf(false) }
    BackHandler(enabled = state == SaveState.DIRTY || editing) { confirmLeave = true }
    var menu by remember { mutableStateOf(false) }

    var exporting by remember { mutableStateOf(false) }
    fun exportPdf(then: (java.io.File) -> Unit) = scope.launch {
        val ss = s ?: return@launch
        if (!settle() || exporting) return@launch
        exporting = true
        try {
            // Read on the main thread (the workbook is not thread-safe), draw the pages in the background.
            val (rows, cols) = ss.usedSize(sheet)
            val cells = (0 until rows).map { r -> (0 until cols).map { c -> ss.cell(sheet, r, c) } }
            val widths = (0 until cols).map { ss.columnWidthChars(sheet, it) }
            val header = rows > 1 && cells[0].any { it.display.isNotEmpty() } && cells[0].none { it.isNumber }
            val title = ref.name.substringBeforeLast('.') + " · " + ss.sheetNames[sheet]
            val file = withContext(Dispatchers.IO) {
                val dir = java.io.File(ctx.cacheDir, "share").apply { mkdirs() }
                java.io.File(dir, withExtension(initialRef.name, "pdf")).also { f -> f.outputStream().use { SheetPdf.write(title, cells, widths, header, it) } }
            }
            then(file)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (t: Throwable) {
            vm.say(if (t is OutOfMemoryError) ctx.getString(R.string.err_too_big) else friendlyError(ctx, t))
        } finally { exporting = false }
    }

    Scaffold(
        // One backdrop around the grid, the floating toolbar and the sheet tabs: no dark band.
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(ref.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(when (state) { SaveState.SAVED -> R.string.state_saved; SaveState.DIRTY -> R.string.state_dirty; SaveState.SAVING -> R.string.state_saving; SaveState.READ_ONLY -> R.string.state_readonly }),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = { if (state == SaveState.DIRTY || editing) confirmLeave = true else vm.back() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton(onClick = { undo() }, enabled = undoStack.isNotEmpty() && version >= 0) { Icon(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.undo)) }
                    IconButton(onClick = { redo() }, enabled = redoStack.isNotEmpty() && version >= 0) { Icon(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.redo)) }
                    IconButton(onClick = { scope.launch { save(false) } }, enabled = s != null && state != SaveState.SAVING) { Icon(Icons.Outlined.Save, stringResource(R.string.save)) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.find)) }, onClick = { menu = false; dialog = "find" })
                            DropdownMenuItem(text = { Text(stringResource(R.string.go_to_cell)) }, onClick = { menu = false; dialog = "goto" })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text(stringResource(R.string.insert_row)) }, onClick = { menu = false; mutate { it.insertRow(sheet, sel.top) } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.delete_row)) }, onClick = { menu = false; mutate { it.deleteRow(sheet, sel.top) } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.insert_column)) }, onClick = { menu = false; mutate { it.insertColumn(sheet, sel.left) } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.delete_column)) }, onClick = { menu = false; mutate { it.deleteColumn(sheet, sel.left) } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.column_width)) }, onClick = { menu = false; dialog = "width" })
                            val frozen = s?.isTopRowFrozen(sheet) == true && version >= 0
                            DropdownMenuItem(text = { Text(stringResource(if (frozen) R.string.unfreeze_row else R.string.freeze_row)) }, onClick = { menu = false; mutate { it.setTopRowFrozen(sheet, !frozen) } })
                            HorizontalDivider()
                            if (s != null) DropdownMenuItem(text = { Text(stringResource(R.string.save_as_ods)) }, onClick = {
                                menu = false
                                scope.launch {
                                    runCatching { val bytes = java.io.ByteArrayOutputStream().also { io.matita.engine.convert.OdfWriters.writeOds(s, it) }.toByteArray()
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vm.library.createFile("", initialRef.name.substringBeforeLast('.') + ".ods") { it.write(bytes) } }
                                    }.onSuccess { vm.say(ctx.getString(R.string.exported_to_library, it.name)) }.onFailure { vm.say(friendlyError(ctx, it)) }
                                }
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.versions)) }, onClick = { menu = false; scope.launch { if (state == SaveState.DIRTY && !save(true)) return@launch; showVersions = true } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.export_pdf)) }, onClick = { menu = false; exportPdf { f -> scope.launch { val e = vm.library.import("", f.name, f.inputStream()); vm.say(ctx.getString(R.string.exported_to_library, e.name)) } } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.print)) }, onClick = { menu = false; exportPdf { f -> Printing.printFile(ctx, f, initialRef.name) } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, onClick = {
                                menu = false
                                scope.launch { if (state == SaveState.DIRTY && !save(true)) return@launch; ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(ref)), ctx.getString(R.string.share_with))) }
                            })
                            if (s != null && format != DocFormat.CSV) DropdownMenuItem(text = { Text(stringResource(if (s.isProtected(sheet) && version >= 0) R.string.unprotect_sheet else R.string.protect_sheet)) },
                                leadingIcon = { Icon(if (s.isProtected(sheet)) Icons.Outlined.LockOpen else Icons.Outlined.Lock, null) },
                                onClick = { menu = false; wrongPassword = false
                                    if (!s.isProtected(sheet)) dialog = "protect"
                                    // No password: unprotect at once; otherwise ask for it.
                                    else { val before = runCatching { s.snapshot() }.getOrNull()
                                        if (s.unprotect(sheet, "")) { before?.let { record(UndoStep.Whole(it)) }; changed(); vm.say(ctx.getString(R.string.unprotected)) } else dialog = "unprotect" } })
                            if (original.canRestore) DropdownMenuItem(text = { Text(stringResource(R.string.revert_opened)) }, onClick = { menu = false; askRevert = true })
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (s != null) Column(Modifier.imePadding().navigationBarsPadding()) {
                // Sum, average and count of the selected range, as in the status bar of Excel or Sheets.
                if (!sel.single) {
                    val stats = remember(sel, sheet, version) {
                        val r = sel.range
                        if ((r.lastRow - r.firstRow + 1).toLong() * (r.lastColumn - r.firstColumn + 1) > 20_000) null
                        else s.numbers(sheet, r).flatten().filterNotNull()
                    }
                    if (stats != null && stats.isNotEmpty()) {
                        val nf = java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 4 }
                        Surface(tonalElevation = 2.dp) {
                            Text(stringResource(R.string.range_stats, nf.format(stats.sum()), nf.format(stats.average()), stats.size),
                                style = MaterialTheme.typography.labelLarge, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                    }
                }
                // Landscape with the keyboard open: the rows matter more than the toolbars.
                val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                if (!(landscape && androidx.compose.foundation.layout.WindowInsets.isImeVisible)) {
                SheetToolbar(simple, onAction = { a ->
                    if (!settle()) return@SheetToolbar
                    when (a) {
                        "bold" -> { val v = !cell(sel.r1, sel.c1).bold; mutate { it.format(sheet, sel.range, CellFormat(bold = v)) } }
                        "italic" -> { val v = !cell(sel.r1, sel.c1).italic; mutate { it.format(sheet, sel.range, CellFormat(italic = v)) } }
                        "left" -> mutate { it.format(sheet, sel.range, CellFormat(align = CellAlign.LEFT)) }
                        "center" -> mutate { it.format(sheet, sel.range, CellFormat(align = CellAlign.CENTER)) }
                        "right" -> mutate { it.format(sheet, sel.range, CellFormat(align = CellAlign.RIGHT)) }
                        "autosum" -> autoSum()
                        "sortAsc", "sortDesc" -> {
                            val (rows, cols) = s.usedSize(sheet)
                            // One cell selected: the whole table below the header row, by that column.
                            val range = if (sel.single) CellRangeAddress(1.coerceAtMost(rows - 1), rows - 1, 0, cols - 1) else sel.range
                            mutate { it.sort(sheet, range, sel.c1.coerceIn(range.firstColumn, range.lastColumn), a == "sortAsc") }
                            vm.say(ctx.getString(if (a == "sortAsc") R.string.sorted_asc else R.string.sorted_desc, SheetSession.columnName(sel.c1)))
                        }
                        else -> dialog = a
                    }
                }, rangeMode = rangeMode, onRangeMode = { rangeMode = !rangeMode }, current = if (s != null) cell(sel.r1, sel.c1) else null)
                SheetTabs(s.sheetNames, sheet, onSelect = { if (settle()) { sheet = it; sel = Sel(0, 0); filter = null } }, onAdd = { mutate(guard = false) { sheet = it.addSheet(ctx.getString(R.string.default_sheet_tab)) }; sel = Sel(0, 0); filter = null },
                    onRename = { dialog = "renameSheet" }, onDelete = { dialog = "deleteSheet" })
                }
            }
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            when {
                error != null -> ErrorBox(friendlyError(error!!)) { vm.back() }
                s == null -> Box(Modifier.fillMaxSize()) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
                else -> {
                    if (format == DocFormat.CSV) Notice(stringResource(R.string.csv_note))
                    if (s.isProtected(sheet) && version >= 0) Notice(stringResource(R.string.protected_note))
                    val charts = remember(s, sheet, version) { s.charts(sheet) }
                    val listRule = remember(s, sheet, version, sel) { if (sel.single) s.ruleAt(sheet, sel.r1, sel.c1) as? io.matita.engine.sheet.CellRule.OneOf else null }
                    val locale = java.util.Locale.getDefault()
                    // While writing a formula: the functions that match what is being typed, and the arguments of the one being filled in.
                    val fnPrefix = if (editing && input.startsWith("=")) Regex("([A-Za-zÀ-ÿ][A-Za-zÀ-ÿ0-9.]*)$").find(input.take(caret))?.groupValues?.get(1)
                        ?.takeIf { !Regex("^[A-Za-z]{1,3}[0-9]+$").matches(it) } else null
                    val fnMatches = fnPrefix?.let { io.matita.engine.sheet.FormulaLocale.matching(it, locale) }.orEmpty()
                    val hint = if (editing && input.startsWith("=")) currentFunction(input.take(caret))?.let { name ->
                        io.matita.engine.sheet.FormulaLocale.FUNCTIONS.firstOrNull { it.name(locale).equals(name, true) || it.en.equals(name, true) }
                            ?.let { io.matita.engine.sheet.FormulaLocale.signature(it, locale) }
                    } else null
                    val values = remember(input, editing, sheet, sel.c1, version) { if (editing && input.isNotEmpty() && !input.startsWith("=")) suggestions(s, sheet, sel.c1, input) else emptyList() }
                    FormulaBar(
                        ref = if (sel.single) SheetSession.ref(sel.r1, sel.c1) else SheetSession.ref(sel.top, sel.left) + ":" + SheetSession.ref(sel.bottom, sel.right),
                        input = input, caret = caret, focusTick = focusTick,
                        onInput = { t, c -> if (t != input) editing = true; input = t; caret = c },
                        onCommit = { commit(true) }, onCancel = { editing = false; formulaError = null; input = s.cell(sheet, sel.r1, sel.c1).input },
                        error = formulaError,
                        suggestions = if (fnMatches.isNotEmpty()) fnMatches.map { it.name(locale) + "(" } else values,
                        onSuggestion = { sug ->
                            if (fnMatches.isNotEmpty() && fnPrefix != null) {
                                val before = input.take(caret).dropLast(fnPrefix.length) + sug
                                input = before + input.drop(caret); caret = before.length; focusTick++
                            } else { input = sug; caret = sug.length }
                        },
                        hint = hint, editing = editing,
                    )
                    // The cell takes one of a list: its values as chips, one tap writes it (Excel's drop-down, made for fingers).
                    androidx.compose.animation.AnimatedVisibility(listRule != null || charts.isNotEmpty()) { Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (charts.isNotEmpty()) androidx.compose.material3.AssistChip(onClick = { dialog = "charts" },
                            label = { Text(androidx.compose.ui.res.pluralStringResource(R.plurals.charts_in_sheet, charts.size, charts.size)) },
                            leadingIcon = { Icon(Icons.Outlined.BarChart, null) })
                        listRule?.items?.forEach { item ->
                            val current = cell(sel.r1, sel.c1).display.trim().equals(item, true)
                            androidx.compose.material3.FilterChip(current, onClick = {
                                if (!settle()) return@FilterChip
                                input = item; editing = true; commit(false)
                            }, label = { Text(item) })
                        }
                    } }
                    filter?.let { f ->
                        InputChip(selected = true, onClick = { filter = null }, label = { Text(stringResource(R.string.filter_active, SheetSession.columnName(f.col), f.text)) },
                            trailingIcon = { Icon(Icons.Outlined.Close, stringResource(R.string.filter_remove)) }, modifier = Modifier.padding(horizontal = 8.dp))
                    }
                    Grid(s, sheet, version, sel, filter, ::cell, frozen = s.isTopRowFrozen(sheet), zoom = zoom, onZoom = { zoom = it },
                        onSelect = { n -> if (settle()) sel = n },
                        onMenu = { r, c -> if (settle()) { if (!sel.contains(r, c)) sel = Sel(r, c); cellMenu = true } },
                        onTap = { r, c ->
                        if (editing && input.startsWith("=")) {
                            // Like Sheets/Excel: while writing a formula, tapping a cell adds its reference where the caret is.
                            val at = caret.coerceIn(0, input.length)
                            val before = input.take(at)
                            val sep = if (before.lastOrNull()?.let { it in "=(,;+-*/^&<>: " } != false) "" else ","
                            val add = sep + SheetSession.ref(r, c)
                            input = before + add + input.drop(at); caret = at + add.length; focusTick++
                        } else if (!rangeMode && sel.single && sel.r1 == r && sel.c1 == c) {
                            focusTick++ // tapping the selected cell again starts typing in it
                        } else if (settle()) {
                            sel = if (rangeMode) { rangeMode = false; sel.copy(r2 = r, c2 = c) } else Sel(r, c)
                        }
                    })
                }
            }
        }
    }

    if (exporting) io.matita.app.ui.common.BusyOverlay(stringResource(R.string.preparing_pdf))
    if (cellMenu && s != null) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { cellMenu = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(if (sel.single) SheetSession.ref(sel.r1, sel.c1) else sel.range.formatAsString(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                @Composable fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, enabled: Boolean = true, action: () -> Unit) =
                    androidx.compose.material3.ListItem(headlineContent = { Text(stringResource(label)) }, leadingContent = { Icon(icon, null) },
                        modifier = Modifier.clickable(enabled = enabled) { cellMenu = false; action() }.alpha(if (enabled) 1f else 0.4f))
                item(Icons.Outlined.ContentCut, R.string.cut) { copy(cut = true) }
                item(Icons.Outlined.ContentCopy, R.string.copy) { copy(cut = false) }
                item(Icons.Outlined.ContentPaste, R.string.paste) { paste() }
                item(Icons.Outlined.Backspace, R.string.clear_contents) { clearSelection() }
                if (sel.bottom > sel.top) item(Icons.Outlined.VerticalAlignBottom, R.string.fill_down) { fillDown() }
                HorizontalDivider()
                item(Icons.Outlined.TableRows, R.string.insert_row_above) { mutate { it.insertRow(sheet, sel.top) } }
                item(Icons.Outlined.TableRows, R.string.insert_row_below) { mutate { it.insertRow(sheet, sel.bottom + 1) } }
                item(Icons.Outlined.ViewColumn, R.string.insert_col_left) { mutate { it.insertColumn(sheet, sel.left) } }
                item(Icons.Outlined.ViewColumn, R.string.insert_col_right) { mutate { it.insertColumn(sheet, sel.right + 1) } }
                item(Icons.Outlined.Delete, R.string.delete_row) { mutate { for (r in sel.bottom downTo sel.top) it.deleteRow(sheet, r) } }
                item(Icons.Outlined.Delete, R.string.delete_column) { mutate { for (c in sel.right downTo sel.left) it.deleteColumn(sheet, c) } }
                item(Icons.Outlined.SwapHoriz, R.string.column_width) { dialog = "width" }
            }
        }
    }

    // ------------------------------------------------------------- dialogs
    when (dialog) {
        "fill" -> ColorDialog(onPick = { c -> mutate { it.format(sheet, sel.range, if (c == null) CellFormat(clearFill = true) else CellFormat(fill = c)) }; dialog = null }, onDismiss = { dialog = null },
            highlight = false, title = stringResource(R.string.fill_color), noneLabel = stringResource(R.string.no_fill))
        "number" -> NumberFormatDialog(onPick = { f -> mutate { it.format(sheet, sel.range, CellFormat(numberFormat = f)) }; dialog = null }, onDismiss = { dialog = null })
        "find" -> TextInputDialog(stringResource(R.string.find), lastFind, stringResource(R.string.find_in_sheet), stringResource(R.string.next),
            onConfirm = { q -> lastFind = q; s?.let { ss -> findNext(ss, q) } }, onDismiss = { dialog = null })
        "goto" -> TextInputDialog(stringResource(R.string.go_to_cell), "", stringResource(R.string.cell_reference), stringResource(R.string.go),
            onConfirm = { t ->
                runCatching { CellRangeAddress.valueOf(t.trim().uppercase()) }.getOrNull()?.let { r -> if (settle()) sel = Sel(r.firstRow, r.firstColumn, r.lastRow, r.lastColumn) }
                    ?: vm.say(ctx.getString(R.string.cell_reference_bad))
            }, onDismiss = { dialog = null })
        "width" -> s?.let { ss ->
            var w by remember { mutableFloatStateOf(ss.columnWidthChars(sheet, sel.left).coerceIn(4, 60).toFloat()) }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text(stringResource(R.string.column_width_of, SheetSession.columnName(sel.left))) },
                text = { Column { Text(stringResource(R.string.characters_n, w.toInt())); androidx.compose.material3.Slider(w, { w = it }, valueRange = 4f..60f) } },
                confirmButton = { Button(onClick = { val cw = w.toInt(); mutate { for (c in sel.left..sel.right) it.setColumnWidth(sheet, c, cw) }; dialog = null }) { Text(stringResource(R.string.apply)) } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel)) } })
        }
        "function" -> FunctionDialog(onPick = { fn ->
            val r = if (!sel.single) sel.range.formatAsString() else ""
            // Like AutoSum: with a range selected the result goes in the cell under it, not inside the range.
            if (!sel.single) sel = Sel((sel.bottom + 1).coerceAtMost((s?.maxRows ?: 1) - 1), sel.left)
            input = "=$fn($r)"; caret = input.length - 1; editing = true; dialog = null; focusTick++ // caret inside the brackets
        }, onDismiss = { dialog = null })
        "filter" -> TextInputDialog(stringResource(R.string.filter_title, SheetSession.columnName(sel.c1)), filter?.text ?: "", stringResource(R.string.filter_contains), stringResource(R.string.apply),
            onConfirm = { t -> filter = ViewFilter(sel.c1, t) }, onDismiss = { dialog = null })
        "chart" -> s?.let { ChartDialog(vm, it, sheet, if (sel.single) null else sel.range,
            onInsert = if (it.supportsCharts) { { range, kind -> mutate { ss -> ss.insertChart(sheet, range, kind, null) }; vm.say(ctx.getString(R.string.chart_inserted)) } } else null) { dialog = null } }
        "charts" -> s?.let { ss -> SheetChartsDialog(remember(version, sheet) { ss.charts(sheet) }) { dialog = null } }
        "highlight" -> s?.let { ss ->
            val range = if (sel.single) ss.usedSize(sheet).let { (r, c) -> CellRangeAddress(0, r - 1, sel.c1, sel.c1).let { col -> if (r > 1) CellRangeAddress(1, r - 1, sel.c1, sel.c1) else col } } else sel.range
            if (ss.isProtected(sheet)) { dialog = null; vm.say(ctx.getString(R.string.protected_sheet_action)) }
            else HighlightSheet(ss, sheet, range, onApply = { h -> mutate { it.addHighlight(sheet, range, h) } },
                onClear = if (ss.hasHighlights(sheet, range)) { { mutate { it.clearHighlights(sheet, range) } } } else null, onDismiss = { dialog = null })
        }
        "rule" -> s?.let { ss ->
            when {
                !ss.supportsRules -> { dialog = null; vm.say(ctx.getString(R.string.rule_xlsx_only)) }
                ss.isProtected(sheet) -> { dialog = null; vm.say(ctx.getString(R.string.protected_sheet_action)) }
                else -> RuleDialog(ss, sheet, sel.range, onApply = { r -> mutate { it.setRule(sheet, sel.range, r) } }, onDismiss = { dialog = null })
            }
        }
        "dups" -> s?.let { ss ->
            val (rows, cols) = ss.usedSize(sheet)
            val range = if (sel.single) CellRangeAddress(0, rows - 1, 0, cols - 1) else sel.range
            // Titles: a first row of text above columns that hold numbers, or written in bold.
            val guess = remember(range, version) {
                val top = CellRangeAddress(range.firstRow, range.firstRow, range.firstColumn, range.lastColumn)
                range.lastRow > range.firstRow && ss.numbers(sheet, top).flatten().all { it == null } && ss.displayRange(sheet, top).flatten().any { it.isNotBlank() } &&
                    ((range.firstColumn..range.lastColumn).any { c -> ss.cell(sheet, range.firstRow, c).bold } ||
                        ss.numbers(sheet, CellRangeAddress(range.firstRow + 1, minOf(range.lastRow, range.firstRow + 50), range.firstColumn, range.lastColumn)).flatten().any { it != null })
            }
            DuplicatesDialog(range, guess, onApply = { header ->
                var n = 0
                mutate { n = it.removeDuplicates(sheet, range, header) }
                vm.say(if (n == 0) ctx.getString(R.string.dup_none) else ctx.resources.getQuantityString(R.plurals.dup_removed, n, n))
            }, onDismiss = { dialog = null })
        }
        "pivot" -> s?.let { ss ->
            if (!ss.supportsRules) { dialog = null; vm.say(ctx.getString(R.string.pivot_xlsx_only)) }
            else {
                val (rows, cols) = ss.usedSize(sheet)
                val range = if (sel.single) CellRangeAddress(0, rows - 1, 0, cols - 1) else sel.range
                PivotSheet(ss, sheet, range, onCreate = { spec ->
                    var idx = -1
                    val heads = ss.displayRange(sheet, CellRangeAddress(range.firstRow, range.firstRow, range.firstColumn, range.lastColumn)).firstOrNull().orEmpty()
                    fun head(c: Int) = heads.getOrNull(c - range.firstColumn)?.takeIf { it.isNotBlank() } ?: SheetSession.columnName(c)
                    val calcName = ctx.getString(spec.calc.label)
                    val title = ctx.getString(R.string.pivot_heading, calcName, head(spec.valueCol), head(spec.rowCol) + (spec.colCol?.let { " / " + head(it) } ?: ""))
                    // Summaries are made on a new sheet: allowed even when the data's sheet is protected.
                    mutate(guard = false) { idx = it.createPivot(sheet, spec, ctx.getString(R.string.pivot_sheet), title, ctx.getString(R.string.pivot_empty),
                        ctx.getString(R.string.total), calcName + " · " + head(spec.valueCol)) }
                    if (idx >= 0) { sheet = idx; vm.say(ctx.getString(R.string.pivot_done, ss.sheetNames[idx])) }
                }, onDismiss = { dialog = null })
            }
        }
        "protect" -> ProtectDialog(true, false, onConfirm = { pw -> mutate(guard = false) { it.protect(sheet, pw) }; dialog = null; vm.say(ctx.getString(R.string.protected_done)) }, onDismiss = { dialog = null })
        "unprotect" -> s?.let { ss -> ProtectDialog(false, wrongPassword, onConfirm = { pw ->
            val before = runCatching { ss.snapshot() }.getOrNull()
            if (ss.unprotect(sheet, pw)) { before?.let { record(UndoStep.Whole(it)) }; changed(); dialog = null; vm.say(ctx.getString(R.string.unprotected)) } else wrongPassword = true
        }, onDismiss = { dialog = null }) }
        "renameSheet" -> s?.let { ss ->
            val taken = stringResource(R.string.sheet_name_taken); val tooLong = stringResource(R.string.sheet_name_too_long); val badChars = stringResource(R.string.sheet_name_bad_chars)
            TextInputDialog(stringResource(R.string.rename_sheet), ss.sheetNames[sheet], stringResource(R.string.name), stringResource(R.string.rename),
                onConfirm = { n -> mutate { it.renameSheet(sheet, n.trim()) } },
                onDismiss = { dialog = null },
                validate = { n ->
                    val t = n.trim()
                    when {
                        t.length > 31 -> tooLong
                        t.any { it in "\\/?*[]:" } -> badChars
                        ss.sheetNames.withIndex().any { (i, other) -> i != sheet && other.equals(t, ignoreCase = true) } -> taken
                        else -> null
                    }
                })
        }
        "deleteSheet" -> s?.let { ss ->
            if (ss.sheetNames.size <= 1) { dialog = null; vm.say(ctx.getString(R.string.last_sheet)) }
            else ConfirmDialog(stringResource(R.string.delete_sheet_q, ss.sheetNames[sheet]), stringResource(R.string.delete_sheet_body), stringResource(R.string.delete),
                onConfirm = { mutate { it.deleteSheet(sheet) }; sheet = 0 }, onDismiss = { dialog = null })
        }
    }
    askRecovery?.let { f ->
        AlertDialog(onDismissRequest = {}, title = { Text(stringResource(R.string.recovery_title)) },
            text = { Text(stringResource(R.string.recovery_body, io.matita.app.ui.common.relativeTime(f.lastModified()))) },
            confirmButton = { Button(onClick = { askRecovery = null; scope.launch { runCatching { load(f) }.onFailure { error = it } } }) { Text(stringResource(R.string.recover)) } },
            dismissButton = { TextButton(onClick = { askRecovery = null; Recovery.clear(ctx, initialRef.uri, ext); scope.launch { runCatching { load(null) }.onFailure { error = it } } }) { Text(stringResource(R.string.discard)) } })
    }
    if (showVersions) io.matita.app.ui.common.VersionsSheet(vm, ref) { showVersions = false }
    if (askRevert) io.matita.app.ui.common.ConfirmDialog(stringResource(R.string.revert_opened_q), stringResource(R.string.revert_opened_body), stringResource(R.string.revert_opened),
        onConfirm = { scope.launch { val r = ref; if (r != null && original.restore(r)) { original.clear(); vm.say(ctx.getString(R.string.reverted)); vm.replace(io.matita.app.ui.nav.Screen.Editor(r)) } } },
        onDismiss = { askRevert = false })
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text(stringResource(R.string.unsaved_title)) }, text = { Text(stringResource(if (original.canRestore) R.string.unsaved_body_autosaved else R.string.unsaved_body)) },
        confirmButton = { Button(onClick = { confirmLeave = false; scope.launch { if (save(false)) vm.back() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { Row {
            TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.cancel)) }
            TextButton(onClick = { confirmLeave = false; Recovery.clear(ctx, initialRef.uri, ext); scope.launch { if (original.canRestore) original.restore(ref); vm.back() } }) { Text(stringResource(R.string.discard_changes)) }
        } },
    )
}

/** Values already typed in the same column that start with what is being typed. */
private fun suggestions(s: SheetSession, sheet: Int, col: Int, prefix: String): List<String> {
    val (rows, _) = s.usedSize(sheet)
    val p = prefix.lowercase()
    return (0 until minOf(rows, 2000)).asSequence().map { s.cell(sheet, it, col).input }
        .filter { it.length > prefix.length && it.lowercase().startsWith(p) && !it.startsWith("=") }.distinct().take(5).toList()
}

/** Name of the function whose brackets the caret is in ("SUMA" in "=SUMA(A1;|"), or null. */
private fun currentFunction(text: String): String? {
    var depth = 0
    for (i in text.indices.reversed()) {
        when (text[i]) {
            ')' -> depth++
            '(' -> if (depth == 0) return Regex("([A-Za-zÀ-ÿ][A-Za-zÀ-ÿ0-9.]*)$").find(text.take(i))?.groupValues?.get(1) else depth--
        }
    }
    return null
}

@Composable
private fun FormulaBar(ref: String, input: String, caret: Int, focusTick: Int, onInput: (String, Int) -> Unit, onCommit: () -> Unit, onCancel: () -> Unit, error: String?, suggestions: List<String>, onSuggestion: (String) -> Unit,
                       hint: String? = null, editing: Boolean = true) {
    val fr = remember { FocusRequester() }
    // The caret is kept by the screen so a tapped cell reference goes exactly where the user is writing.
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(input, androidx.compose.ui.text.TextRange(input.length))) }
    if (field.text != input) field = androidx.compose.ui.text.input.TextFieldValue(input, androidx.compose.ui.text.TextRange(caret.coerceIn(0, input.length)))
    LaunchedEffect(focusTick) { if (focusTick > 0) runCatching { fr.requestFocus() } }
    Surface(tonalElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ref, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
                OutlinedTextField(
                    value = field, onValueChange = { field = it; onInput(it.text, it.selection.end) }, singleLine = true, isError = error != null,
                    placeholder = { Text(stringResource(R.string.cell_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onCommit() }),
                    modifier = Modifier.weight(1f).focusRequester(fr).semantics { contentDescription = ref },
                )
                // ✓ and ✗ only mean something while a cell is being written.
                IconButton(onClick = onCommit, enabled = editing) { Icon(Icons.Outlined.Check, stringResource(R.string.confirm)) }
                IconButton(onClick = onCancel, enabled = editing) { Icon(Icons.Outlined.Close, stringResource(R.string.cancel)) }
            }
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 72.dp, top = 2.dp))
            if (suggestions.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(suggestions) { _, sug -> AssistChip(onClick = { onSuggestion(sug) }, label = { Text(sug) }) }
            }
        }
    }
}

/**
 * The sheet. Gestures, as in Sheets and Excel on phones: tap selects a cell, tap a header selects
 * a whole row or column, press and hold then drag selects a range (holding without moving opens
 * the cell menu), two fingers zoom. The cells are drawn as the file has them: text colour, fill,
 * borders, merged cells, wrapped text, and text that runs over empty neighbours.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Grid(
    s: SheetSession, sheet: Int, version: Int, sel: Sel, filter: ViewFilter?, cell: (Int, Int) -> CellView, frozen: Boolean,
    zoom: Float, onZoom: (Float) -> Unit, onTap: (Int, Int) -> Unit, onSelect: (Sel) -> Unit, onMenu: (Int, Int) -> Unit,
) {
    val (usedRows, usedCols) = remember(sheet, version) { s.usedSize(sheet) }
    val cols = (usedCols + 5).coerceIn(12, 200)
    var rowLimit by remember(sheet) { mutableIntStateOf((usedRows + 40).coerceAtLeast(80)) }
    val rows = remember(sheet, version, filter, rowLimit, frozen) {
        val all = if (filter == null) (0 until rowLimit.coerceAtMost(s.maxRows)).toList()
        else listOf(0) + (1 until usedRows).filter { cell(it, filter.col).display.contains(filter.text, ignoreCase = true) }
        if (frozen) all.filter { it != 0 } else all
    }
    val widths = remember(sheet, version) { (0 until cols).map { c -> s.columnWidthChars(sheet, c).let { w -> (w * 10).coerceIn(84, 280).dp } } }
    // Each sheet opens at its top-left corner (a new sheet kept the old one's scroll, row 55 of nothing).
    val h = remember(sheet) { androidx.compose.foundation.ScrollState(0) }
    val list = remember(sheet) { androidx.compose.foundation.lazy.LazyListState() }
    val nearEnd by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > list.layoutInfo.totalItemsCount - 15 } }
    LaunchedEffect(nearEnd) { if (nearEnd && filter == null) rowLimit += 100 }
    val line = MaterialTheme.colorScheme.outlineVariant
    val paperLine = Color(0xFFDADCE0) // cells are always on white "paper", whatever the app theme
    val base = LocalDensity.current
    val zoomed = Density(base.density * zoom, base.fontScale)
    val px = base.density * zoom
    var viewport by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val headerPx = 32f * px + (if (frozen) 40f * px else 0f)

    /** The cell under a point of the grid, or null on the headers. */
    fun cellAt(p: Offset): Pair<Int, Int>? {
        if (p.y < 32f * px || p.x < 44f * px) return null
        val row = if (frozen && p.y < headerPx) 0 else list.layoutInfo.visibleItemsInfo.firstOrNull { it.key is Int && p.y >= it.offset && p.y < it.offset + it.size }?.key as? Int ?: return null
        var x = p.x - 44f * px + h.value
        for (c in 0 until cols) { val w = widths[c].value * px; if (x < w) return row to c; x -= w }
        return null
    }

    // The active cell stays in view (after Enter, Find, Go to, undo…).
    LaunchedEffect(sel.r1, sel.c1, sheet) {
        val idx = rows.indexOf(sel.r1)
        if (idx >= 0) {
            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == sel.r1 }
            if (item == null || item.offset < headerPx || item.offset + item.size > list.layoutInfo.viewportEndOffset) list.animateScrollToItem((idx + 1 - 2).coerceAtLeast(0))
        }
        val left = (0 until sel.c1.coerceAtMost(cols - 1)).sumOf { widths[it].value.toDouble() }.toFloat() * px
        val right = left + widths[sel.c1.coerceAtMost(cols - 1)].value * px
        val visible = viewport.width - 44f * px
        if (visible > 0) when {
            left < h.value -> h.animateScrollTo(left.toInt())
            right > h.value + visible -> h.animateScrollTo((right - visible).toInt())
        }
    }

    Box(
        Modifier.fillMaxSize().onSizeChanged { viewport = it }.pointerInput(sheet, cols, zoom, frozen, rows) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val start = down.position
                val result = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.changes.count { it.pressed } >= 2) return@withTimeoutOrNull "pinch"
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "up"
                        if (!ch.pressed) return@withTimeoutOrNull "up"
                        if ((ch.position - start).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull "move"
                    }
                    @Suppress("UNREACHABLE_CODE") "up"
                }
                when (result) {
                    null -> { // press and hold: drag to select a range, or let go for the menu
                        val anchor = cellAt(start) ?: return@awaitEachGesture
                        // The selection only changes once the finger moves: holding inside a selected range keeps it for the menu.
                        var moved = false
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            ev.changes.forEach { it.consume() }
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            cellAt(ch.position)?.let { (r, c) -> if (r != anchor.first || c != anchor.second || moved) { moved = true; onSelect(Sel(anchor.first, anchor.second, r, c)) } }
                        }
                        if (!moved) onMenu(anchor.first, anchor.second)
                    }
                    "pinch" -> { // two fingers: zoom
                        var z = zoom
                        var last = -1f
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.size < 2) break
                            val d = (pressed[0].position - pressed[1].position).getDistance()
                            if (last > 0f && d > 0f) { z = (z * d / last).coerceIn(0.5f, 2.5f); onZoom(z) }
                            last = d
                            ev.changes.forEach { it.consume() }
                        }
                    }
                    else -> {} // a tap or a scroll: the cells and the list handle it
                }
            }
        },
    ) {
        CompositionLocalProvider(LocalDensity provides zoomed) {
            @Composable
            fun RowView(r: Int) {
                val cells = (0 until cols).map { cell(r, it) }
                val tall = cells.any { it.wrap && it.display.isNotEmpty() }
                val height = if (tall) 60.dp else 40.dp
                Row(Modifier.background(Color.White)) {
                    Box(Modifier.width(44.dp).height(height).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .background(if (r in sel.top..sel.bottom) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent).hairlines(line)
                        .clickable(onClickLabel = stringResource(R.string.select_row)) { onSelect(Sel(r, 0, r, (usedCols - 1).coerceAtLeast(0))) },
                        contentAlignment = Alignment.Center) {
                        Text((r + 1).toString(), style = MaterialTheme.typography.labelMedium, fontWeight = if (r in sel.top..sel.bottom) FontWeight.Bold else FontWeight.Normal)
                    }
                    Row(Modifier.horizontalScroll(h)) {
                        var c = 0
                        while (c < cols) {
                            val v = cells[c]
                            val col = c
                            if (v.covered) {
                                Box(Modifier.width(widths[c]).height(height).background(v.fill?.let { Color(0xFF000000.toInt() or it) } ?: Color.White).clickable { onTap(r, col) })
                                c++; continue
                            }
                            val span = v.spanCols.coerceIn(1, cols - c)
                            var w = 0.dp; for (k in c until c + span) w += widths[k]
                            // Text runs over the empty cells to its right, as in Excel (up to 8 columns).
                            var allow = w
                            if (span == 1 && !v.isNumber && !v.wrap && v.display.isNotEmpty() && v.align != CellAlign.CENTER && v.align != CellAlign.RIGHT) {
                                var k = c + 1
                                while (k < cols && k < c + 8 && cells[k].display.isEmpty() && !cells[k].covered && cells[k].fill == null && !sel.contains(r, k)) { allow += widths[k]; k++ }
                            }
                            CellBox(v, w, allow, height, sel.contains(r, c), sel.r1 == r && sel.c1 == c, paperLine, SheetSession.ref(r, c)) { onTap(r, col) }
                            c += span
                        }
                    }
                }
            }
            LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                stickyHeader(key = "head") {
                    Column {
                        Row(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                            Box(Modifier.width(44.dp).height(32.dp))
                            Row(Modifier.horizontalScroll(h)) {
                                for (c in 0 until cols) Box(Modifier.width(widths[c]).height(32.dp).hairlines(line)
                                    .background(if (c in sel.left..sel.right) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent)
                                    .clickable(onClickLabel = stringResource(R.string.select_column)) { onSelect(Sel(0, c, (usedRows - 1).coerceAtLeast(0), c)) },
                                    contentAlignment = Alignment.Center) {
                                    Text(SheetSession.columnName(c), style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (c in sel.left..sel.right) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                        // A frozen first row stays on screen with the column letters.
                        if (frozen) Box(Modifier.shadow(2.dp)) { RowView(0) }
                    }
                }
                itemsIndexed(rows, key = { _, r -> r }) { _, r -> RowView(r) }
            }
        }
    }
}

@Composable
private fun CellBox(v: CellView, width: Dp, allow: Dp, height: Dp, inRange: Boolean, active: Boolean, line: Color, label: String, onTap: () -> Unit) {
    var tooWide by remember(v.display, width) { mutableStateOf(false) }
    val textColor = when {
        v.isError -> Color(0xFFB3261E)
        v.textColor != null -> Color(0xFF000000.toInt() or v.textColor!!)
        else -> Color(0xFF1B1D1B)
    }
    val align = when (v.align) { CellAlign.LEFT -> TextAlign.Start; CellAlign.CENTER -> TextAlign.Center; CellAlign.RIGHT -> TextAlign.End; CellAlign.GENERAL -> if (v.isNumber) TextAlign.End else TextAlign.Start }
    Box(
        Modifier.width(width).height(height)
            .then(if (v.fill != null) Modifier.background(Color(0xFF000000.toInt() or v.fill!!)) else Modifier)
            // Conditional data bar, under the value.
            .then(if (v.bar != null) Modifier.drawBehind {
                val inset = 3.dp.toPx()
                drawRect(Color(0xFF000000.toInt() or (v.barColor ?: 0x638EC6)).copy(alpha = 0.55f), androidx.compose.ui.geometry.Offset(0f, inset),
                    androidx.compose.ui.geometry.Size(size.width * v.bar!!, size.height - 2 * inset))
            } else Modifier)
            // The selection tints the cell without hiding its own colour.
            .then(if (inRange && !active) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)) else Modifier)
            .hairlines(line).fileBorders(v.borders)
            .then(if (active) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier)
            .clickable(onClick = onTap)
            .semantics { contentDescription = if (v.display.isEmpty()) label else "$label, ${v.display}"; selected = active }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (v.display.isNotEmpty()) {
            val style = MaterialTheme.typography.bodyMedium.copy(color = textColor,
                fontWeight = if (v.bold) FontWeight.Bold else FontWeight.Normal, fontStyle = if (v.italic) FontStyle.Italic else FontStyle.Normal, textAlign = align)
            if (allow > width) {
                // Placed wider than its own cell, over the empty neighbours.
                val extra = with(LocalDensity.current) { (allow - 8.dp).roundToPx() }
                Text(v.display, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                    modifier = Modifier.layout { m, c -> val p = m.measure(androidx.compose.ui.unit.Constraints(maxWidth = extra.coerceAtLeast(1))); layout(c.maxWidth, p.height) { p.place(0, 0) } })
            } else Text(
                // A number never shows cut: like Excel, "###" says the column is too narrow.
                if (tooWide && v.isNumber) "###" else v.display, style = style, maxLines = if (v.wrap) 3 else 1, softWrap = v.wrap, overflow = TextOverflow.Clip,
                onTextLayout = { if (v.isNumber && !tooWide && it.hasVisualOverflow) tooWide = true },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Borders the file draws around a cell (thin, dark), on top of the light grid lines. */
private fun Modifier.fileBorders(b: Int) = if (b == 0) this else drawBehind {
    val c = Color(0xFF3C4043); val w = 1.5f
    if (b and CellView.TOP != 0) drawLine(c, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), w)
    if (b and CellView.BOTTOM != 0) drawLine(c, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), w)
    if (b and CellView.LEFT != 0) drawLine(c, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(0f, size.height), w)
    if (b and CellView.RIGHT != 0) drawLine(c, androidx.compose.ui.geometry.Offset(size.width, 0f), androidx.compose.ui.geometry.Offset(size.width, size.height), w)
}

@Composable
private fun SheetToolbar(simple: Boolean, onAction: (String) -> Unit, rangeMode: Boolean, onRangeMode: () -> Unit, current: CellView? = null) {
    io.matita.app.ui.common.FloatingBar {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(rangeMode, onRangeMode, { Text(stringResource(R.string.select_range)) }, leadingIcon = { Icon(Icons.Outlined.SelectAll, null) }, modifier = Modifier.padding(horizontal = 4.dp))
            // Buttons show the state of the selected cell (bold on, centred…), like any editor.
            @Composable fun b(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, action: String, on: Boolean = false) =
                io.matita.app.ui.editor.text.ToolbarButton(icon, stringResource(label), simple, on) { onAction(action) }
            b(Icons.Outlined.Functions, R.string.autosum, "autosum")
            b(Icons.Outlined.Calculate, R.string.functions, "function")
            b(Icons.Outlined.FormatBold, R.string.bold, "bold", current?.bold == true)
            b(Icons.Outlined.FormatItalic, R.string.italic, "italic", current?.italic == true)
            b(Icons.Outlined.FormatColorFill, R.string.fill_color, "fill")
            b(Icons.Outlined.Numbers, R.string.number_format, "number")
            b(Icons.AutoMirrored.Outlined.FormatAlignLeft, R.string.align_left, "left", current?.align == CellAlign.LEFT)
            b(Icons.Outlined.FormatAlignCenter, R.string.align_center, "center", current?.align == CellAlign.CENTER)
            b(Icons.AutoMirrored.Outlined.FormatAlignRight, R.string.align_right, "right", current?.align == CellAlign.RIGHT)
            b(Icons.Outlined.ArrowUpward, R.string.sort_asc, "sortAsc")
            b(Icons.Outlined.ArrowDownward, R.string.sort_desc, "sortDesc")
            b(Icons.Outlined.FilterAlt, R.string.filter, "filter")
            b(Icons.Outlined.BarChart, R.string.chart, "chart")
            b(Icons.Outlined.Highlight, R.string.cf_short, "highlight")
            b(Icons.Outlined.Rule, R.string.rule_short, "rule")
            b(Icons.Outlined.PlaylistRemove, R.string.dup_short, "dups")
            b(Icons.Outlined.PivotTableChart, R.string.pivot_short, "pivot")
        }
    }
}

@Composable
private fun SheetTabs(names: List<String>, current: Int, onSelect: (Int) -> Unit, onAdd: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).horizontalScroll(rememberScrollState()).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        names.forEachIndexed { i, n ->
            FilterChip(selected = i == current, onClick = { if (i == current) menu = true else onSelect(i) }, label = { Text(n) }, modifier = Modifier.padding(horizontal = 3.dp),
                // The selected sheet shows that it has options (rename, delete).
                trailingIcon = if (i == current) ({ Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.sheet_options), Modifier.size(18.dp)) }) else null)
        }
        IconButton(onClick = onAdd) { Icon(Icons.Outlined.Add, stringResource(R.string.add_sheet)) }
        Box {
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.rename_sheet)) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text(stringResource(R.string.delete_sheet)) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun NumberFormatDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val options = listOf("General" to R.string.nf_general, "0" to R.string.nf_integer, "0.00" to R.string.nf_decimal, "#,##0.00" to R.string.nf_thousands,
        "0%" to R.string.nf_percent, currencyFormat() to R.string.nf_currency, io.matita.engine.sheet.CellInput.datePattern(java.util.Locale.getDefault()) to R.string.nf_date)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.number_format)) },
        text = { Column { options.forEach { (f, l) -> TextButton(onClick = { onPick(f) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(l), Modifier.fillMaxWidth()) } } } },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun FunctionDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.functions)) },
        text = {
            Column {
                Text(stringResource(R.string.functions_note), style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    itemsIndexed(FUNCTIONS) { _, f -> TextButton(onClick = { onPick(f) }, modifier = Modifier.fillMaxWidth()) { Text(f, Modifier.fillMaxWidth()) } }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}


/** Money in the currency of the phone's region: "$1,234.00", "1.234,00 €", "S/ 1,234.00"… */
private fun currencyFormat(): String {
    val l = java.util.Locale.getDefault()
    val sym = runCatching { java.util.Currency.getInstance(l).getSymbol(l) }.getOrDefault("€")
    val after = (java.text.NumberFormat.getCurrencyInstance(l) as? java.text.DecimalFormat)?.toPattern()?.trimEnd()?.endsWith("\u00A4") == true
    return if (after) "#,##0.00\\ \"$sym\"" else "\"$sym\"#,##0.00"
}

/** One-pixel grid lines on the right and bottom edges, so neighbouring cells never double them. */
private fun Modifier.hairlines(color: Color) = drawBehind {
    drawLine(color, androidx.compose.ui.geometry.Offset(size.width - 0.5f, 0f), androidx.compose.ui.geometry.Offset(size.width - 0.5f, size.height), 1f)
    drawLine(color, androidx.compose.ui.geometry.Offset(0f, size.height - 0.5f), androidx.compose.ui.geometry.Offset(size.width, size.height - 0.5f), 1f)
}
