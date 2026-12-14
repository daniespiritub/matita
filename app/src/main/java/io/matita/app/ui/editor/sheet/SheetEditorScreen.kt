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

/** Common functions offered in the function picker (the engine supports many more). */
private val FUNCTIONS = listOf("SUM", "AVERAGE", "MIN", "MAX", "COUNT", "COUNTA", "IF", "ROUND", "SUMIF", "COUNTIF", "VLOOKUP", "TODAY", "NOW", "CONCATENATE", "LEN", "UPPER", "ABS", "AND", "OR", "IFERROR")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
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
    var editing by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf<ViewFilter?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var formulaError by remember { mutableStateOf<String?>(null) }

    suspend fun load(from: java.io.File?) {
        session = withContext(Dispatchers.IO) {
            val open = { from?.inputStream() ?: vm.io.open(initialRef) }
            if (format == DocFormat.CSV && from == null) open().use { SheetSession.openCsv(it) } else open().use { SheetSession.open(it) }
        }
        state = if (from != null) SaveState.DIRTY else SaveState.SAVED
    }
    LaunchedEffect(initialRef) {
        try { Recovery.find(ctx, initialRef.uri, ext)?.let { askRecovery = it } ?: load(null) } catch (t: Throwable) { error = t }
    }
    val s = session

    fun changed() { version++; state = SaveState.DIRTY }

    val cellCache = remember(s, sheet, version) { HashMap<Long, CellView>() }
    fun cell(r: Int, c: Int): CellView = cellCache.getOrPut((r.toLong() shl 20) or c.toLong()) { s!!.cell(sheet, r, c) }

    LaunchedEffect(sel, sheet, version, s) { if (s != null && !editing) input = s.cell(sheet, sel.r1, sel.c1).input }

    fun commit(moveDown: Boolean) {
        val ss = s ?: return
        try {
            if (input != ss.cell(sheet, sel.r1, sel.c1).input) { ss.setCell(sheet, sel.r1, sel.c1, input.trim()); changed() }
            formulaError = null; editing = false
            if (moveDown) sel = Sel((sel.r1 + 1).coerceAtMost(ss.maxRows - 1), sel.c1)
        } catch (e: SheetException) {
            formulaError = ctx.getString(R.string.formula_invalid)
        }
    }

    suspend fun save(silent: Boolean): Boolean {
        val ss = s ?: return false
        if (editing) commit(false)
        state = SaveState.SAVING
        return try {
            withContext(Dispatchers.IO) {
                var target = ref
                if (!vm.io.canWrite(target)) {
                    val e = vm.library.createFile("", if (format == DocFormat.CSV) target.name else target.name) {}
                    target = DocRef(e.uri, e.name)
                }
                vm.io.save(target) { ss.save(it) }
                Recovery.clear(ctx, initialRef.uri, ext)
                if (target != ref) withContext(Dispatchers.Main) {
                    ref = target; vm.library.recordOpened(target.uri, target.name, null)
                    vm.say(ctx.getString(R.string.saved_as_copy, target.name))
                }
            }
            state = SaveState.SAVED
            if (!silent) vm.say(ctx.getString(if (format == DocFormat.CSV && ss.sheetNames.size > 1) R.string.csv_first_sheet_only else R.string.saved))
            version++
            true
        } catch (t: Throwable) { state = SaveState.DIRTY; vm.say(friendlyError(ctx, t)); false }
    }

    LaunchedEffect(s) {
        while (s != null) {
            delay(15_000)
            if (state != SaveState.DIRTY || editing) continue
            if (settings?.autosave == true && withContext(Dispatchers.IO) { vm.io.canWrite(ref) }) save(true)
            else runCatching { withContext(Dispatchers.IO) { Recovery.write(ctx, initialRef.uri, ext) { s.save(it) } } }
        }
    }
    OnStop { if (state == SaveState.DIRTY && s != null) scope.launch {
        if (settings?.autosave == true && vm.io.canWrite(ref)) save(true) else runCatching { withContext(Dispatchers.IO) { Recovery.write(ctx, initialRef.uri, ext) { s.save(it) } } }
    } }

    var confirmLeave by remember { mutableStateOf(false) }
    BackHandler(enabled = state == SaveState.DIRTY) { confirmLeave = true }
    var menu by remember { mutableStateOf(false) }

    fun exportPdf(then: (java.io.File) -> Unit) = scope.launch {
        val ss = s ?: return@launch
        val (rows, cols) = ss.usedSize(sheet)
        val grid = ss.displayRange(sheet, CellRangeAddress(0, rows - 1, 0, cols - 1))
        val file = withContext(Dispatchers.IO) {
            val dir = java.io.File(ctx.cacheDir, "share").apply { mkdirs() }
            java.io.File(dir, withExtension(initialRef.name, "pdf")).also { f -> f.outputStream().use { PdfExport.write(listOf(grid), ss.sheetNames[sheet], "", true, it) } }
        }
        then(file)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(ref.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(when (state) { SaveState.SAVED -> R.string.state_saved; SaveState.DIRTY -> R.string.state_dirty; SaveState.SAVING -> R.string.state_saving; SaveState.READ_ONLY -> R.string.state_readonly }),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = { if (state == SaveState.DIRTY) confirmLeave = true else vm.back() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton(onClick = { scope.launch { save(false) } }, enabled = s != null && state != SaveState.SAVING) { Icon(Icons.Outlined.Save, stringResource(R.string.save)) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.insert_row)) }, onClick = { menu = false; s?.insertRow(sheet, sel.top); changed() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.delete_row)) }, onClick = { menu = false; s?.deleteRow(sheet, sel.top); changed() })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text(stringResource(R.string.export_pdf)) }, onClick = { menu = false; exportPdf { f -> scope.launch { val e = vm.library.import("", f.name, f.inputStream()); vm.say(ctx.getString(R.string.exported_to_library, e.name)) } } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.print)) }, onClick = { menu = false; exportPdf { f -> Printing.printFile(ctx, f, initialRef.name) } })
                            DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, onClick = {
                                menu = false
                                scope.launch { if (state == SaveState.DIRTY && !save(true)) return@launch; ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(ref)), ctx.getString(R.string.share_with))) }
                            })
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (s != null) Column(Modifier.imePadding().navigationBarsPadding()) {
                SheetToolbar(simple, onAction = { a ->
                    when (a) {
                        "bold" -> { s.format(sheet, sel.range, CellFormat(bold = !cell(sel.r1, sel.c1).bold)); changed() }
                        "italic" -> { s.format(sheet, sel.range, CellFormat(italic = !cell(sel.r1, sel.c1).italic)); changed() }
                        "left" -> { s.format(sheet, sel.range, CellFormat(align = CellAlign.LEFT)); changed() }
                        "center" -> { s.format(sheet, sel.range, CellFormat(align = CellAlign.CENTER)); changed() }
                        "right" -> { s.format(sheet, sel.range, CellFormat(align = CellAlign.RIGHT)); changed() }
                        "sortAsc", "sortDesc" -> {
                            val (rows, cols) = s.usedSize(sheet)
                            val range = if (sel.single) CellRangeAddress(1.coerceAtMost(rows - 1), rows - 1, 0, cols - 1) else sel.range
                            s.sort(sheet, range, sel.c1.coerceIn(range.firstColumn, range.lastColumn), a == "sortAsc"); changed()
                        }
                        else -> dialog = a
                    }
                }, rangeMode = rangeMode, onRangeMode = { rangeMode = !rangeMode })
                SheetTabs(s.sheetNames, sheet, onSelect = { sheet = it; sel = Sel(0, 0); filter = null }, onAdd = { sheet = s.addSheet(ctx.getString(R.string.default_sheet_tab)); changed() },
                    onRename = { dialog = "renameSheet" }, onDelete = { dialog = "deleteSheet" })
            }
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            when {
                error != null -> ErrorBox(friendlyError(error!!)) { vm.back() }
                s == null -> Box(Modifier.fillMaxSize()) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
                else -> {
                    if (format == DocFormat.CSV) Notice(stringResource(R.string.csv_note))
                    FormulaBar(
                        ref = if (sel.single) SheetSession.ref(sel.r1, sel.c1) else SheetSession.ref(sel.top, sel.left) + ":" + SheetSession.ref(sel.bottom, sel.right),
                        input = input, onInput = { input = it; editing = true },
                        onCommit = { commit(true) }, onCancel = { editing = false; formulaError = null; input = s.cell(sheet, sel.r1, sel.c1).input },
                        error = formulaError,
                        suggestions = if (editing && input.isNotEmpty() && !input.startsWith("=")) suggestions(s, sheet, sel.c1, input) else emptyList(),
                        onSuggestion = { input = it },
                    )
                    filter?.let { f ->
                        InputChip(selected = true, onClick = { filter = null }, label = { Text(stringResource(R.string.filter_active, SheetSession.columnName(f.col), f.text)) },
                            trailingIcon = { Icon(Icons.Outlined.Close, stringResource(R.string.filter_remove)) }, modifier = Modifier.padding(horizontal = 8.dp))
                    }
                    Grid(s, sheet, version, sel, filter, ::cell, onTap = { r, c ->
                        if (editing) commit(false)
                        sel = if (rangeMode) { rangeMode = false; sel.copy(r2 = r, c2 = c) } else Sel(r, c)
                    })
                }
            }
        }
    }

    // ------------------------------------------------------------- dialogs
    when (dialog) {
        "fill" -> ColorDialog(onPick = { c -> s?.format(sheet, sel.range, if (c == null) CellFormat(clearFill = true) else CellFormat(fill = c)); changed(); dialog = null }, onDismiss = { dialog = null }, highlight = false)
        "number" -> NumberFormatDialog(onPick = { f -> s?.format(sheet, sel.range, CellFormat(numberFormat = f)); changed(); dialog = null }, onDismiss = { dialog = null })
        "function" -> FunctionDialog(onPick = { fn ->
            val r = if (!sel.single) sel.range.formatAsString() else ""
            input = "=$fn($r)"; editing = true; dialog = null
        }, onDismiss = { dialog = null })
        "filter" -> TextInputDialog(stringResource(R.string.filter_title, SheetSession.columnName(sel.c1)), filter?.text ?: "", stringResource(R.string.filter_contains), stringResource(R.string.apply),
            onConfirm = { t -> filter = ViewFilter(sel.c1, t) }, onDismiss = { dialog = null })
        "chart" -> s?.let { ChartDialog(vm, it, sheet, if (sel.single) null else sel.range) { dialog = null } }
        "renameSheet" -> s?.let { ss -> TextInputDialog(stringResource(R.string.rename_sheet), ss.sheetNames[sheet], stringResource(R.string.name), stringResource(R.string.rename),
            onConfirm = { n -> ss.renameSheet(sheet, n); changed() }, onDismiss = { dialog = null }) }
        "deleteSheet" -> s?.let { ss ->
            if (ss.sheetNames.size <= 1) { dialog = null; vm.say(ctx.getString(R.string.last_sheet)) }
            else ConfirmDialog(stringResource(R.string.delete_sheet_q, ss.sheetNames[sheet]), stringResource(R.string.delete_sheet_body), stringResource(R.string.delete),
                onConfirm = { ss.deleteSheet(sheet); sheet = 0; changed() }, onDismiss = { dialog = null })
        }
    }
    askRecovery?.let { f ->
        AlertDialog(onDismissRequest = {}, title = { Text(stringResource(R.string.recovery_title)) },
            text = { Text(stringResource(R.string.recovery_body, io.matita.app.ui.common.relativeTime(f.lastModified()))) },
            confirmButton = { Button(onClick = { askRecovery = null; scope.launch { runCatching { load(f) }.onFailure { error = it } } }) { Text(stringResource(R.string.recover)) } },
            dismissButton = { TextButton(onClick = { askRecovery = null; Recovery.clear(ctx, initialRef.uri, ext); scope.launch { runCatching { load(null) }.onFailure { error = it } } }) { Text(stringResource(R.string.discard)) } })
    }
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text(stringResource(R.string.unsaved_title)) }, text = { Text(stringResource(R.string.unsaved_body)) },
        confirmButton = { Button(onClick = { confirmLeave = false; scope.launch { if (save(false)) vm.back() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { Row {
            TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.cancel)) }
            TextButton(onClick = { confirmLeave = false; Recovery.clear(ctx, initialRef.uri, ext); vm.back() }) { Text(stringResource(R.string.discard_changes)) }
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

@Composable
private fun FormulaBar(ref: String, input: String, onInput: (String) -> Unit, onCommit: () -> Unit, onCancel: () -> Unit, error: String?, suggestions: List<String>, onSuggestion: (String) -> Unit) {
    val fr = remember { FocusRequester() }
    Surface(tonalElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ref, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
                OutlinedTextField(
                    value = input, onValueChange = onInput, singleLine = true, isError = error != null,
                    placeholder = { Text(stringResource(R.string.cell_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onCommit() }),
                    modifier = Modifier.weight(1f).focusRequester(fr).semantics { contentDescription = ref },
                )
                IconButton(onClick = onCommit) { Icon(Icons.Outlined.Check, stringResource(R.string.confirm)) }
                IconButton(onClick = onCancel) { Icon(Icons.Outlined.Close, stringResource(R.string.cancel)) }
            }
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (suggestions.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(suggestions) { _, sug -> AssistChip(onClick = { onSuggestion(sug) }, label = { Text(sug) }) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Grid(s: SheetSession, sheet: Int, version: Int, sel: Sel, filter: ViewFilter?, cell: (Int, Int) -> CellView, onTap: (Int, Int) -> Unit) {
    val (usedRows, usedCols) = remember(sheet, version) { s.usedSize(sheet) }
    val cols = (usedCols + 5).coerceIn(12, 200)
    var rowLimit by remember(sheet) { mutableIntStateOf((usedRows + 40).coerceAtLeast(80)) }
    val rows = remember(sheet, version, filter, rowLimit) {
        if (filter == null) (0 until rowLimit.coerceAtMost(s.maxRows)).toList()
        else listOf(0) + (1 until usedRows).filter { cell(it, filter.col).display.contains(filter.text, ignoreCase = true) }
    }
    val widths = remember(sheet, version) { (0 until cols).map { c -> s.columnWidthChars(sheet, c).let { w -> (w * 10).coerceIn(84, 280).dp } } }
    val h = rememberScrollState()
    val list = rememberLazyListState()
    val nearEnd by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > list.layoutInfo.totalItemsCount - 15 } }
    LaunchedEffect(nearEnd) { if (nearEnd && filter == null) rowLimit += 100 }
    val line = MaterialTheme.colorScheme.outlineVariant
    val paperLine = Color(0xFFDADCE0) // cells are always on white "paper", whatever the app theme
    LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
        stickyHeader {
            Row(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Box(Modifier.width(44.dp).height(32.dp))
                Row(Modifier.horizontalScroll(h)) {
                    for (c in 0 until cols) Box(Modifier.width(widths[c]).height(32.dp).hairlines(line)
                        .background(if (c in sel.left..sel.right) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent), contentAlignment = Alignment.Center) {
                        Text(SheetSession.columnName(c), style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (c in sel.left..sel.right) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
        itemsIndexed(rows, key = { _, r -> r }) { _, r ->
            Row {
                Box(Modifier.width(44.dp).height(40.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .background(if (r in sel.top..sel.bottom) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent).hairlines(line), contentAlignment = Alignment.Center) {
                    Text((r + 1).toString(), style = MaterialTheme.typography.labelMedium, fontWeight = if (r in sel.top..sel.bottom) FontWeight.Bold else FontWeight.Normal)
                }
                Row(Modifier.horizontalScroll(h)) {
                    for (c in 0 until cols) CellBox(cell(r, c), widths[c], sel.contains(r, c), sel.r1 == r && sel.c1 == c, paperLine) { onTap(r, c) }
                }
            }
        }
    }
}

@Composable
private fun CellBox(v: CellView, width: Dp, inRange: Boolean, active: Boolean, line: Color, onTap: () -> Unit) {
    val bg = when {
        inRange && !active -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        v.fill != null -> Color(0xFF000000.toInt() or v.fill!!)
        else -> Color.White
    }
    Box(
        Modifier.width(width).height(40.dp).background(bg).hairlines(line)
            .then(if (active) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier)
            .clickable(onClick = onTap).padding(horizontal = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            v.display, maxLines = 1, overflow = TextOverflow.Clip,
            color = if (v.isError) Color(0xFFB3261E) else Color(0xFF1B1D1B),
            fontWeight = if (v.bold) FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (v.italic) FontStyle.Italic else FontStyle.Normal,
            textAlign = when (v.align) { CellAlign.LEFT -> TextAlign.Start; CellAlign.CENTER -> TextAlign.Center; CellAlign.RIGHT -> TextAlign.End; CellAlign.GENERAL -> if (v.isNumber) TextAlign.End else TextAlign.Start },
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SheetToolbar(simple: Boolean, onAction: (String) -> Unit, rangeMode: Boolean, onRangeMode: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(rangeMode, onRangeMode, { Text(stringResource(R.string.select_range)) }, leadingIcon = { Icon(Icons.Outlined.SelectAll, null) }, modifier = Modifier.padding(horizontal = 4.dp))
            @Composable fun b(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, action: String) =
                io.matita.app.ui.editor.text.ToolbarButton(icon, stringResource(label), simple) { onAction(action) }
            b(Icons.Outlined.Functions, R.string.functions, "function")
            b(Icons.Outlined.FormatBold, R.string.bold, "bold")
            b(Icons.Outlined.FormatItalic, R.string.italic, "italic")
            b(Icons.Outlined.FormatColorFill, R.string.fill_color, "fill")
            b(Icons.Outlined.Numbers, R.string.number_format, "number")
            b(Icons.AutoMirrored.Outlined.FormatAlignLeft, R.string.align_left, "left")
            b(Icons.Outlined.FormatAlignCenter, R.string.align_center, "center")
            b(Icons.AutoMirrored.Outlined.FormatAlignRight, R.string.align_right, "right")
            b(Icons.AutoMirrored.Outlined.Sort, R.string.sort_asc, "sortAsc")
            b(Icons.Outlined.TableRows, R.string.sort_desc, "sortDesc")
            b(Icons.Outlined.FilterAlt, R.string.filter, "filter")
            b(Icons.Outlined.BarChart, R.string.chart, "chart")
        }
    }
}

@Composable
private fun SheetTabs(names: List<String>, current: Int, onSelect: (Int) -> Unit, onAdd: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).horizontalScroll(rememberScrollState()).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        names.forEachIndexed { i, n ->
            FilterChip(selected = i == current, onClick = { if (i == current) menu = true else onSelect(i) }, label = { Text(n) }, modifier = Modifier.padding(horizontal = 3.dp))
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
        "0%" to R.string.nf_percent, "#,##0.00 €" to R.string.nf_euro, "dd/mm/yyyy" to R.string.nf_date)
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


/** One-pixel grid lines on the right and bottom edges, so neighbouring cells never double them. */
private fun Modifier.hairlines(color: Color) = drawBehind {
    drawLine(color, androidx.compose.ui.geometry.Offset(size.width - 0.5f, 0f), androidx.compose.ui.geometry.Offset(size.width - 0.5f, size.height), 1f)
    drawLine(color, androidx.compose.ui.geometry.Offset(0f, size.height - 0.5f), androidx.compose.ui.geometry.Offset(size.width, size.height - 0.5f), 1f)
}
