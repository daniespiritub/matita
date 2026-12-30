// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.text

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.selected
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Image
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatAlignJustify
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatClear
import androidx.compose.material.icons.outlined.FormatPaint
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.FormatColorText
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.FormatStrikethrough
import androidx.compose.material.icons.outlined.FormatUnderlined
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.TextDecrease
import androidx.compose.material.icons.outlined.TextIncrease
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.GridOff
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FontDownload
import androidx.compose.material.icons.outlined.FormatLineSpacing
import androidx.compose.material.icons.automirrored.outlined.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.outlined.FormatIndentDecrease
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.ui.semantics.disabled
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.InsertPageBreak
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Subscript
import androidx.compose.material.icons.outlined.Superscript
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.Printing
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.common.isSimple
import io.matita.app.ui.editor.OnStop
import io.matita.app.ui.editor.Recovery
import io.matita.app.ui.editor.SaveState
import io.matita.app.ui.editor.rememberDictation
import io.matita.app.ui.editor.rememberTts
import io.matita.app.ui.editor.withExtension
import io.matita.engine.format.DocFormat
import io.matita.engine.text.PlainText
import io.matita.engine.word.Align
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordContent
import io.matita.engine.word.WordParagraph
import io.matita.engine.word.WordSession
import io.matita.engine.word.TextRun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private class Loaded(
    val session: WordSession?,
    val decoded: PlainText.Decoded?,
    val content: WordContent,
    val fromRecovery: Boolean,
    /** Opened with changes not yet saved (recovered copy, or after inserting a picture). */
    val startDirty: Boolean = fromRecovery,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditorScreen(vm: AppViewModel, initialRef: DocRef, format: DocFormat) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val simple = isSimple()
    val settings by vm.settings.collectAsState()
    val isTxt = format == DocFormat.TXT
    val ext = if (isTxt) "txt" else "docx"
    var ref by remember { mutableStateOf(if (format == DocFormat.DOC) null else initialRef) } // DOC: first save creates a .docx copy
    var loaded by remember { mutableStateOf<Loaded?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var askRecovery by remember { mutableStateOf<java.io.File?>(null) }
    var state by remember { mutableStateOf(SaveState.SAVED) }
    val mutex = remember { Mutex() }
    // The zoom chosen last time (pinch or View › Zoom) is kept for every document.
    var zoom by remember { mutableFloatStateOf(vm.settings.value?.docZoom ?: 1f) }
    val labels = TextEditorController.Labels(stringResource(R.string.header_hint), stringResource(R.string.footer_hint), stringResource(R.string.opaque_block), stringResource(R.string.doc_body),
        stringResource(R.string.add_row), stringResource(R.string.remove_row), stringResource(R.string.page_break))
    var reveal by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    /** After inserting a table: which table gets the cursor once the editor is built again. */
    var focusTable by remember { mutableStateOf(-1) }
    val original = remember { io.matita.app.ui.editor.OriginalCopy(ctx, vm.io, initialRef.uri) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { original.clear() } }
    var askRevert by remember { mutableStateOf(false) }
    var showVersions by remember { mutableStateOf(false) }

    suspend fun load(fromRecovery: java.io.File?) {
        loaded = withContext(Dispatchers.IO) {
            val src = { fromRecovery?.inputStream() ?: vm.io.open(initialRef) }
            when (format) {
                DocFormat.TXT -> {
                    val d = src().use { PlainText.read(it) }
                    Loaded(null, d, WordContent(listOf(WordBlock.Text(d.text.split('\n').map { WordParagraph(-1, listOf(TextRun(it))) })), "", "", false, emptyList()), fromRecovery != null)
                }
                DocFormat.DOC -> { val s = if (fromRecovery != null) src().use { WordSession.open(it) } else src().use { WordSession.importDoc(it) }; Loaded(s, null, s.read(), fromRecovery != null) }
                else -> { val s = src().use { WordSession.open(it) }; Loaded(s, null, s.read(), fromRecovery != null) }
            }
        }
        state = if (fromRecovery != null) SaveState.DIRTY else SaveState.SAVED
        ref?.let { original.keep(it, fresh = fromRecovery == null) }
    }

    LaunchedEffect(initialRef) {
        try {
            val rec = Recovery.find(ctx, initialRef.uri, ext)
            if (rec != null) askRecovery = rec else load(null)
        } catch (t: Throwable) { error = t }
    }

    val l = loaded
    val controller = remember(l) { l?.let { TextEditorController(ctx, it.content, isTxt, zoom, labels) } }
    // Reading view: remembered, so whoever reads mostly gets documents opened for reading.
    val readPrefs = remember { ctx.getSharedPreferences("text_editor", android.content.Context.MODE_PRIVATE) }
    var reading by remember { mutableStateOf(readPrefs.getBoolean("reading", false)) }
    var readLook by remember { mutableStateOf(runCatching { TextEditorController.ReadLook.valueOf(readPrefs.getString("look", null) ?: "PAPER") }.getOrDefault(TextEditorController.ReadLook.PAPER)) }
    LaunchedEffect(controller, reading, readLook) {
        controller?.setReading(reading, readLook)
        readPrefs.edit().putBoolean("reading", reading).putString("look", readLook.name).apply()
    }
    val dirty by (controller?.dirty ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    // Undoing back to what is in the file makes the document saved again.
    LaunchedEffect(dirty) { if (state != SaveState.SAVING) state = if (dirty) SaveState.DIRTY else if (state == SaveState.DIRTY) SaveState.SAVED else state }
    LaunchedEffect(controller) {
        controller?.zoomLevel?.collect { z -> zoom = z; kotlinx.coroutines.delay(400); vm.settingsRepo.setDocZoom(z) }
    }
    LaunchedEffect(controller) {
        if (l?.startDirty == true) controller?.dirty?.value = true
        if (focusTable >= 0) { controller?.focusTable(focusTable); focusTable = -1 }
        controller?.notice?.collect { m -> if (m != null) { vm.say(m); controller.notice.value = null } }
        reveal?.let { (b, p) -> controller?.reveal(b, p); reveal = null }
    }

    fun warningText(warnings: List<io.matita.engine.word.SaveWarning>) = warnings.joinToString(" ") { w ->
        when (w.code) {
            "hyperlink_flattened" -> ctx.getString(R.string.warn_links, w.count)
            "field_flattened" -> ctx.getString(R.string.warn_fields, w.count)
            "not_tracked" -> ctx.getResources().getQuantityString(R.plurals.warn_not_tracked, w.count, w.count)
            else -> ctx.getString(R.string.warn_objects, w.count)
        }
    }

    // Insert picture: the edits so far go into the document model, the picture is added after
    // the paragraph with the cursor, and the editor is rebuilt from the model.
    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val c = controller; val data = loaded
        if (uri == null || c == null || data?.session == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                // Only the picture is prepared in the background; the text is not touched there.
                val pic = withContext(Dispatchers.IO) { preparePicture(ctx, vm, uri) } ?: error(ctx.getString(R.string.picture_unreadable))
                c.insertPicture(io.matita.engine.word.NewPicture(pic.bytes, pic.png, pic.widthPt, pic.heightPt))
                state = SaveState.DIRTY
                vm.say(ctx.getString(R.string.picture_inserted))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (t: Throwable) { vm.say(friendlyError(ctx, t)) }
        }
    }

    /** Writes the document; read-only sources (e.g. WhatsApp) get a copy in My documents. */
    suspend fun save(silent: Boolean): Boolean {
        val c = controller ?: return false
        val data = loaded ?: return false
        val content = c.content(); val text = c.plainText(); val at = c.edits
        state = SaveState.SAVING
        return try {
            val warnings = mutex.withLock {
                withContext(Dispatchers.IO) {
                    var target = ref
                    if (target == null || !vm.io.canWrite(target)) {
                        val name = if (format == DocFormat.DOC) withExtension(initialRef.name, "docx") else initialRef.name
                        val e = vm.library.createFile("", name) {}
                        target = DocRef(e.uri, e.name)
                    }
                    val w = if (isTxt) { vm.io.save(target) { PlainText.write(it, text, data.decoded) }; emptyList() }
                    else {
                        // «Track my changes»: what was added and deleted is written as marked changes, with the author's name.
                        data.session!!.trackAuthor = if (data.session.tracksRevisions) ctx.getSharedPreferences("text_editor", android.content.Context.MODE_PRIVATE).getString("author", null)
                            ?.ifBlank { null } ?: vm.profile.value.alias.ifBlank { null } ?: ctx.getString(R.string.someone) else null
                        val w = data.session.apply(content); vm.io.save(target) { data.session.save(it) }; w
                    }
                    if (target != ref) {
                        ref = target
                        vm.library.recordOpened(target.uri, target.name, target.mime)
                        withContext(Dispatchers.Main) { vm.say(ctx.getString(R.string.saved_as_copy, target.name)) }
                    }
                    Recovery.clear(ctx, initialRef.uri, ext)
                    w
                }
            }
            // Typing that happened while the file was being written stays marked as unsaved.
            c.markSaved(at); state = if (c.dirty.value) SaveState.DIRTY else SaveState.SAVED
            if (data.session?.trackAuthor != null) {
                // Marked changes were written into the file's XML: the document is read again from it,
                // so the editor shows them (and the next save starts from what is really there).
                val ns = withContext(Dispatchers.IO) { mutex.withLock { WordSession.open(java.io.ByteArrayInputStream(java.io.ByteArrayOutputStream().also { data.session.save(it) }.toByteArray())) } }
                loaded = Loaded(ns, null, ns.read(), data.fromRecovery, startDirty = c.dirty.value)
                runCatching { data.session.close() }
            } else if (content.blocks.any { it is WordBlock.Table && it.deleted } && data.session != null) {
                val fresh = withContext(Dispatchers.IO) { mutex.withLock { data.session.read() } }
                loaded = Loaded(data.session, null, fresh, data.fromRecovery, startDirty = c.dirty.value)
            }
            // An explicit Save is the new point to go back to; an automatic one is not.
            if (silent) original.autosaved = true else { original.autosaved = false; ref?.let { original.keep(it) } }
            if (warnings.isNotEmpty()) vm.say(warningText(warnings)) else if (!silent) vm.say(ctx.getString(R.string.saved))
            true
        } catch (t: Throwable) {
            state = SaveState.DIRTY
            vm.say(friendlyError(ctx, t))
            false
        }
    }

    /** Autosave (when allowed and possible) or a private recovery copy, every 15 s while there are changes. */
    LaunchedEffect(controller) {
        while (controller != null) {
            delay(15_000)
            if (!controller.dirty.value || state == SaveState.SAVING) continue
            val canAutosave = settings?.autosave == true && ref != null && withContext(Dispatchers.IO) { vm.io.canWrite(ref!!) }
            if (canAutosave) save(silent = true)
            else runCatching {
                val content = controller.content(); val text = controller.plainText(); val data = loaded!!
                mutex.withLock {
                    withContext(Dispatchers.IO) {
                        Recovery.write(ctx, initialRef.uri, ext) { out ->
                            if (isTxt) PlainText.write(out, text, data.decoded) else { data.session!!.apply(content); data.session.save(out) }
                        }
                    }
                }
            }
        }
    }
    OnStop {
        val c = controller ?: return@OnStop
        if (c.dirty.value) scope.launch {
            if (settings?.autosave == true && ref != null && vm.io.canWrite(ref!!)) save(true)
            else runCatching { val content = c.content(); val text = c.plainText(); val data = loaded!!
                mutex.withLock { withContext(Dispatchers.IO) { Recovery.write(ctx, initialRef.uri, ext) { out -> if (isTxt) PlainText.write(out, text, data.decoded) else { data.session!!.apply(content); data.session.save(out) } } } } }
        }
    }

    var confirmLeave by remember { mutableStateOf(false) }
    var askRename by remember { mutableStateOf(false) }
    var askCopy by remember { mutableStateOf(false) }
    var askLink by remember { mutableStateOf(false) }
    var askMargins by remember { mutableStateOf(false) }
    var askTable by remember { mutableStateOf(false) }
    var showOutline by remember { mutableStateOf(false) }
    var showReview by remember { mutableStateOf(false) }
    /** After the editor is built again: the comment or change to show (id, is a comment). */
    var revealMark by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var askColumns by remember { mutableStateOf(false) }
    BackHandler(enabled = state == SaveState.DIRTY) { confirmLeave = true }

    var menu by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var showCounts by remember { mutableStateOf(false) }
    var showZoom by remember { mutableStateOf(false) }
    /** «Page view»: the pages as they will print or save as PDF. */
    var preview by remember { mutableStateOf<java.io.File?>(null) }
    var colorFor by remember { mutableStateOf<String?>(null) }
    val tts = rememberTts()
    val dictate = rememberDictation { text -> controller?.dictate(text) }
    val tick by (controller?.selectionTick ?: kotlinx.coroutines.flow.MutableStateFlow(0)).collectAsState()
    // Physical keyboard: Ctrl+S saves, Ctrl+F finds.
    LaunchedEffect(controller) { controller?.shortcut = { ch -> when (ch) { 's' -> { scope.launch { save(false) }; true }; 'f' -> { findOpen = true; true }; else -> false } } }

    var exporting by remember { mutableStateOf(false) }
    fun exportPdf(then: (java.io.File) -> Unit) = scope.launch {
        val c = controller ?: return@launch
        if (exporting) return@launch
        // Read the views here, on the main thread; lay out the pages in the background.
        val areas = PdfExport.snapshot(c.areas()); val h = c.header?.text?.toString().orEmpty(); val f = c.footer?.text?.toString().orEmpty(); val pn = c.pageNumbers
        val pageGeom = PdfExport.page(c.pageSize, c.margins, c.columns, c.columnGapTwips)
        val density = ctx.resources.displayMetrics.density
        exporting = true
        try {
            val file = withContext(Dispatchers.IO) {
                val dir = java.io.File(ctx.cacheDir, "share").apply { mkdirs() }
                java.io.File(dir, withExtension(initialRef.name, "pdf")).also { out ->
                    try { out.outputStream().use { PdfExport.write(areas, h, f, pn, it, density, pageGeom) } } catch (t: Throwable) { out.delete(); throw t }
                }
            }
            then(file)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (t: Throwable) {
            // Includes running out of memory on a huge document: say so instead of closing the app.
            vm.say(if (t is OutOfMemoryError) ctx.getString(R.string.err_too_big) else friendlyError(ctx, t))
        } finally { exporting = false }
    }

    Scaffold(
        // The document's backdrop runs on under the floating toolbar: no seam.
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(ref?.name ?: withExtension(initialRef.name, "docx"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(when (state) { SaveState.SAVED -> R.string.state_saved; SaveState.DIRTY -> R.string.state_dirty; SaveState.SAVING -> R.string.state_saving; SaveState.READ_ONLY -> R.string.state_readonly }),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (state == SaveState.DIRTY) confirmLeave = true else vm.back() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    if (controller != null && reading) {
                        // Reading: one clear way back to editing.
                        FilledTonalButton(onClick = { reading = false }, modifier = Modifier.padding(end = 4.dp)) {
                            Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.edit))
                        }
                    }
                    if (controller != null && !reading) {
                        IconButton(onClick = { reading = true }) { Icon(Icons.AutoMirrored.Outlined.MenuBook, stringResource(R.string.reading_view)) }
                        IconButton(onClick = { controller.undo() }, enabled = tick >= 0 && controller.canUndo()) { Icon(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.undo)) }
                        IconButton(onClick = { controller.redo() }, enabled = tick >= 0 && controller.canRedo()) { Icon(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.redo)) }
                        if (simple) FilledTonalButton(onClick = { scope.launch { save(false) } }, enabled = state != SaveState.SAVING) { Text(stringResource(R.string.save)) }
                        else IconButton(onClick = { scope.launch { save(false) } }, enabled = state != SaveState.SAVING) { Icon(Icons.Outlined.Save, stringResource(R.string.save)) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options)) }
                            DropdownMenu(menu, { menu = false }) {
                                @Composable fun item(label: Int, action: () -> Unit) = DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { menu = false; action() })
                                item(R.string.find_replace) { findOpen = true }
                                if (!isTxt) item(R.string.outline) { showOutline = true }
                                if (!isTxt && loaded?.session != null) item(R.string.review) { showReview = true }
                                if (ref?.isInternal == true) item(R.string.rename) { askRename = true }
                                item(R.string.save_copy) { askCopy = true }
                                if (!isTxt) item(R.string.save_as_odt) {
                                    // LibreOffice's own format, as a copy next to this one.
                                    val content = controller.content()
                                    scope.launch {
                                        runCatching { kotlinx.coroutines.withContext(Dispatchers.IO) {
                                            vm.library.createFile("", withExtension(initialRef.name, "odt")) { io.matita.engine.convert.OdfWriters.writeOdt(content, it) }
                                        } }.onSuccess { vm.say(ctx.getString(R.string.exported_to_library, it.name)) }.onFailure { vm.say(friendlyError(ctx, it)) }
                                    }
                                }
                                if (original.canRestore) item(R.string.revert_opened) { askRevert = true }
                                if (ref != null) item(R.string.versions) { scope.launch { if (dirty && !save(true)) return@launch; showVersions = true } }
                                item(R.string.word_count) { showCounts = true }
                                item(if (tts.speaking) R.string.stop_reading else R.string.read_aloud) {
                                    if (tts.speaking) tts.stop() else {
                                        val et = controller.focused
                                        val sel = et?.let { if (it.hasSelection()) it.text.substring(it.selectionStart, it.selectionEnd) else null }
                                        tts.speak(sel ?: controller.plainText())
                                    }
                                }
                                if (dictate != null) item(R.string.dictate) { dictate() }
                                item(R.string.view_zoom) { showZoom = true }
                                if (!isTxt) item(R.string.page_view) { exportPdf { f -> preview = f } }
                                if (!isTxt) item(if (controller.pageNumbers) R.string.page_numbers_off else R.string.page_numbers_on) { controller.pageNumbers = !controller.pageNumbers }
                                if (!isTxt) item(R.string.margins) { askMargins = true }
                                if (!isTxt) item(R.string.columns) { askColumns = true }
                                HorizontalDivider()
                                item(R.string.export_pdf) { exportPdf { f -> scope.launch {
                                    val e = vm.library.import("", f.name, f.inputStream())
                                    val saved = DocRef(e.uri, e.name, "application/pdf")
                                    vm.library.recordOpened(e.uri, e.name, "application/pdf")
                                    vm.say(ctx.getString(R.string.exported_to_library, e.name), ctx.getString(R.string.open)) { vm.go(io.matita.app.ui.nav.Screen.Editor(saved)) } } } }
                                item(R.string.print) { exportPdf { f -> Printing.printFile(ctx, f, initialRef.name) } }
                                item(R.string.share) {
                                    scope.launch {
                                        if (state == SaveState.DIRTY && !save(true)) return@launch
                                        // An old .doc not edited yet is sent as it is (there is no .docx copy to send).
                                        val r = ref ?: initialRef
                                        ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(r)), ctx.getString(R.string.share_with)))
                                    }
                                }
                                item(R.string.share_as_pdf) { exportPdf { f ->
                                    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), ctx.getString(R.string.share_with)))
                                } }
                            }
                        }
                    }
                },
            )
        },
        bottomBar = { if (controller != null && reading) ReadingBar(readLook, onLook = { readLook = it },
            onSmaller = { controller.setZoom((controller.zoomLevel.value / 1.15f).coerceIn(0.6f, 2.5f)) },
            onBigger = { controller.setZoom((controller.zoomLevel.value * 1.15f).coerceIn(0.6f, 2.5f)) })
            else if (controller != null && !isTxt) FormatBar(controller, tick, simple, l!!.content.paragraphStyles, l.content.styleInfo, onColor = { colorFor = it }, onPicture = { pickPicture.launch(arrayOf("image/*")) },
            onLink = { askLink = true }, onTable = { askTable = true }) },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).background(MaterialTheme.colorScheme.surfaceContainer)) {
            when {
                error != null -> ErrorBox(friendlyError(error!!)) { vm.back() }
                controller == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> Column {
                    if (format == DocFormat.DOC && ref == null) Notice(stringResource(R.string.doc_import_note))
                    if (findOpen) FindBar(controller) { findOpen = false }
                    // Keyed: inserting a picture rebuilds the controller, and the new views must replace the old ones.
                    androidx.compose.runtime.key(controller) {
                        // With the format bar (which already sits above the keyboard) the document must not add the
                        // keyboard's height again: that double gap hid the text being typed in landscape.
                        AndroidView(factory = { controller.root.also { (it.parent as? android.view.ViewGroup)?.removeView(it) } },
                            modifier = (if (isTxt) Modifier.fillMaxSize().imePadding() else Modifier.fillMaxSize()).clipToBounds())
                    }
                }
            }
        }
    }

    if (exporting) io.matita.app.ui.common.BusyOverlay(stringResource(R.string.preparing_pdf))
    if (askRename) ref?.let { r ->
        NameDialog(stringResource(R.string.rename), r.name.substringBeforeLast('.'), onDismiss = { askRename = false }) { base ->
            askRename = false
            scope.launch {
                runCatching {
                    val name = withExtension(base.trim(), r.name.substringAfterLast('.', ext))
                    val repo = if (r.isPrivate) io.matita.app.MatitaApp.instance.privateLibrary else vm.library
                    val prefix = if (r.isPrivate) DocRef.PRIV else DocRef.LIB
                    val e = repo.rename(r.uri.removePrefix(prefix), name)
                    val now = DocRef(prefix + e.path, e.name, r.mime)
                    Recovery.clear(ctx, initialRef.uri, ext)
                    ref = now
                    vm.say(ctx.getString(R.string.renamed_to, e.name))
                }.onFailure { vm.say(friendlyError(ctx, it)) }
            }
        }
    }
    if (askCopy) NameDialog(stringResource(R.string.save_copy), (ref?.name ?: initialRef.name).substringBeforeLast('.') + " " + stringResource(R.string.copy_suffix),
        onDismiss = { askCopy = false }) { base ->
        askCopy = false
        val c = controller; val data = loaded
        if (c != null && data != null) scope.launch {
            // The copy gets everything on screen; the document itself stays as it is in its file.
            val content = c.content(); val text = c.plainText()
            runCatching {
                val e = mutex.withLock {
                    withContext(Dispatchers.IO) {
                        vm.library.createFile("", withExtension(base.trim(), ext)) { out ->
                            if (isTxt) PlainText.write(out, text, data.decoded)
                            else { data.session!!.apply(content); data.session.save(out) }
                        }
                    }
                }
                vm.library.recordOpened(e.uri, e.name, null)
                vm.say(ctx.getString(R.string.saved_copy_named, e.name))
            }.onFailure { vm.say(friendlyError(ctx, it)) }
        }
    }
    if (askTable && controller != null) TableDialog(onDismiss = { askTable = false }) { rows, cols ->
        askTable = false
        val c = controller; val data = loaded
        if (data?.session != null) scope.launch {
            // The text so far goes into the document, the table is added after the paragraph with the
            // cursor, and the editor is built again with it (the table's first cell gets the cursor).
            val (block, para) = c.cursorParagraph()
            val content = c.content()
            runCatching {
                val (fresh, ordinal) = mutex.withLock {
                    withContext(Dispatchers.IO) {
                        data.session.apply(content)
                        val pos = data.session.insertTable(block, para, rows, cols)
                        val read = data.session.read()
                        read to read.blocks.filterIsInstance<WordBlock.Table>().indexOfFirst { it.sourceIndex == pos }
                    }
                }
                focusTable = ordinal
                loaded = Loaded(data.session, null, fresh, data.fromRecovery, startDirty = true)
                state = SaveState.DIRTY
            }.onFailure { vm.say(friendlyError(ctx, it)) }
        }
    }
    /**
     * Changes made on the file itself (index, comments, accepting changes): the text so far goes into
     * the document, [op] works on it, and the editor is built again from the result.
     */
    fun rebuildWith(message: String?, reveal: Pair<String, Boolean>? = null, revealIn: ((WordSession) -> Pair<String, Boolean>?)? = null, op: (WordSession) -> WordSession?) {
        val c = controller ?: return; val data = loaded ?: return; val sess = data.session ?: return
        scope.launch {
            val content = c.content()
            runCatching {
                var shown = reveal
                val fresh = mutex.withLock { withContext(Dispatchers.IO) { sess.apply(content); op(sess)?.let { s2 -> s2.read().also { revealIn?.invoke(s2)?.let { r -> shown = r } }.let { s2 to it } } } }
                if (fresh != null) {
                    loaded = Loaded(fresh.first, null, fresh.second, data.fromRecovery, startDirty = true)
                    if (fresh.first !== sess) runCatching { sess.close() }
                    state = SaveState.DIRTY
                    revealMark = shown
                    message?.let { vm.say(it) }
                }
            }.onFailure { vm.say(friendlyError(ctx, it)) }
        }
    }
    LaunchedEffect(controller, revealMark) {
        val c = controller; val r = revealMark
        if (c != null && r != null) { kotlinx.coroutines.delay(350); c.goToMark(r.first, r.second); revealMark = null }
    }
    // Opened with comments or tracked changes: say so once, with a way to see them.
    var announced by remember { mutableStateOf(false) }
    LaunchedEffect(loaded) {
        val s = loaded?.session ?: return@LaunchedEffect
        if (announced) return@LaunchedEffect
        announced = true
        val any = withContext(Dispatchers.IO) { runCatching { s.comments().isNotEmpty() || s.revisions().isNotEmpty() || s.formatRevisionCount() > 0 }.getOrDefault(false) }
        if (any) vm.say(ctx.getString(R.string.review_found), ctx.getString(R.string.review_open)) { showReview = true }
    }
    if (showReview && controller != null && loaded?.session != null) {
        val s = loaded!!.session!!
        val prefs = remember { ctx.getSharedPreferences("text_editor", android.content.Context.MODE_PRIVATE) }
        val comments = remember(loaded) { runCatching { s.comments() }.getOrDefault(emptyList()) }
        val revisions = remember(loaded) { s.revisions() }
        val formats = remember(loaded) { s.formatRevisionCount() }
        val selection = remember { controller.selectionInParagraph() }
        var tracking by remember { mutableStateOf(s.tracksRevisions) }
        ReviewSheet(comments, revisions, formats, canComment = selection != null && !controller.reading.value, author = prefs.getString("author", "").orEmpty(),
            tracking = tracking, onTracking = { on -> tracking = on; s.tracksRevisions = on; vm.say(ctx.getString(if (on) R.string.tracking_on else R.string.tracking_off)) },
            onGo = { id, isComment -> controller.goToMark(id, isComment) },
            onAdd = { text, author ->
                prefs.edit().putString("author", author).apply()
                val sel = selection ?: return@ReviewSheet
                // The new comment is shown once the editor is built again.
                rebuildWith(ctx.getString(R.string.comment_added), revealIn = { r -> r.comments().maxByOrNull { it.id.toIntOrNull() ?: -1 }?.id?.let { it to true } }) { ss ->
                    ss.addComment(sel[0], sel[1], sel[2], sel[3], text, author)
                }
            },
            onDelete = { id -> rebuildWith(ctx.getString(R.string.comment_deleted)) { ss -> ss.deleteComment(id) } },
            onResolve = { ids, accept ->
                // One by one, the next change is shown afterwards; all at once, nothing to show.
                val next = ids?.let { set -> revisions.dropWhile { it.id !in set }.drop(1).firstOrNull()?.id }
                rebuildWith(ctx.getString(R.string.changes_done), next?.let { it to false }) { ss -> ss.resolveRevisions(ids, accept) }
            },
            onDismiss = { showReview = false })
    }
    if (showOutline && controller != null) {
        val entries = remember { controller.outline() }
        OutlineSheet(entries, remember { controller.cursorParagraph() }, onGo = { e -> controller.goToParagraph(e.block, e.para) },
            onInsertToc = if (loaded?.session != null && !controller.reading.value) { {
                val c = controller; val data = loaded
                if (data?.session != null) scope.launch {
                    // As with tables: the text so far goes into the document, the index goes after the
                    // paragraph with the cursor, and the editor is built again with it.
                    val (block, para) = c.cursorParagraph()
                    val content = c.content()
                    runCatching {
                        val fresh = mutex.withLock {
                            withContext(Dispatchers.IO) {
                                data.session.apply(content)
                                data.session.insertToc(block, para, ctx.getString(R.string.toc_title))?.let { s2 -> s2 to s2.read() }
                            }
                        }
                        if (fresh == null) vm.say(ctx.getString(R.string.outline_empty))
                        else {
                            loaded = Loaded(fresh.first, null, fresh.second, data.fromRecovery, startDirty = true)
                            runCatching { data.session.close() } // replaced by the re-read one
                            state = SaveState.DIRTY
                            vm.say(ctx.getString(R.string.toc_inserted))
                        }
                    }.onFailure { vm.say(friendlyError(ctx, it)) }
                }
            } } else null,
            onDismiss = { showOutline = false })
    }
    if (askColumns && controller != null) ColumnsDialog(controller.columns, onDismiss = { askColumns = false }) { n ->
        askColumns = false; controller.columns = n
        vm.say(ctx.getString(R.string.columns_set), ctx.getString(R.string.page_view)) { exportPdf { f -> preview = f } }
    }
    if (askMargins && controller != null) MarginsDialog(controller.margins, onDismiss = { askMargins = false }) { m -> askMargins = false; controller.margins = m }
    if (askLink && controller != null) LinkDialog(controller.currentLink(), onDismiss = { askLink = false }) { url -> askLink = false; controller.setLink(url) }
    askRecovery?.let { f ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.recovery_title)) },
            text = { Text(stringResource(R.string.recovery_body, io.matita.app.ui.common.relativeTime(f.lastModified()))) },
            confirmButton = { Button(onClick = { askRecovery = null; scope.launch { runCatching { load(f) }.onFailure { error = it } } }) { Text(stringResource(R.string.recover)) } },
            dismissButton = { TextButton(onClick = { askRecovery = null; Recovery.clear(ctx, initialRef.uri, ext); scope.launch { runCatching { load(null) }.onFailure { error = it } } }) { Text(stringResource(R.string.discard)) } },
        )
    }
    if (showVersions) ref?.let { r -> io.matita.app.ui.common.VersionsSheet(vm, r) { showVersions = false } }
    if (askRevert) io.matita.app.ui.common.ConfirmDialog(stringResource(R.string.revert_opened_q), stringResource(R.string.revert_opened_body), stringResource(R.string.revert_opened),
        onConfirm = { scope.launch { val r = ref; if (r != null && original.restore(r)) { original.clear(); vm.say(ctx.getString(R.string.reverted)); vm.replace(io.matita.app.ui.nav.Screen.Editor(r)) } } },
        onDismiss = { askRevert = false })
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text(stringResource(R.string.unsaved_title)) },
        text = { Text(stringResource(if (original.canRestore) R.string.unsaved_body_autosaved else R.string.unsaved_body)) },
        confirmButton = { Button(onClick = { confirmLeave = false; scope.launch { if (save(false)) vm.back() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            Row {
                TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.cancel)) }
                TextButton(onClick = { confirmLeave = false; Recovery.clear(ctx, initialRef.uri, ext); scope.launch { if (original.canRestore) ref?.let { original.restore(it) }; vm.back() } }) { Text(stringResource(R.string.discard_changes)) }
            }
        },
    )
    val removeTable by (controller?.confirmRemoveTable ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    removeTable?.let { drop ->
        io.matita.app.ui.common.ConfirmDialog(stringResource(R.string.delete_table), stringResource(R.string.delete_table_confirm), stringResource(R.string.remove),
            onConfirm = { drop(); controller?.confirmRemoveTable?.value = null }, onDismiss = { controller?.confirmRemoveTable?.value = null })
    }
    val removeRow by (controller?.confirmRemoveRow ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    removeRow?.let { drop ->
        io.matita.app.ui.common.ConfirmDialog(stringResource(R.string.remove_row), stringResource(R.string.remove_row_confirm), stringResource(R.string.remove),
            onConfirm = drop, onDismiss = { controller?.confirmRemoveRow?.value = null })
    }
    if (showCounts && controller != null) {
        val c = controller.counts()
        AlertDialog(onDismissRequest = { showCounts = false }, title = { Text(stringResource(R.string.word_count)) },
            text = { Text(stringResource(R.string.counts_body, c.words, c.chars, c.charsNoSpaces, c.paragraphs), style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { showCounts = false }) { Text(stringResource(R.string.close)) } })
    }
    preview?.let { f ->
        PagePreview(vm, f, onPrint = { Printing.printFile(ctx, f, initialRef.name) }, onClose = { preview = null })
    }
    if (showZoom) AlertDialog(onDismissRequest = { showZoom = false }, title = { Text(stringResource(R.string.view_zoom)) },
        text = { Column { Text("${(zoom * 100).toInt()} %"); Slider(zoom, { zoom = it; controller?.setZoom(it) }, valueRange = 0.6f..2.5f) } },
        confirmButton = { TextButton(onClick = { showZoom = false }) { Text(stringResource(R.string.close)) } },
        dismissButton = { TextButton(onClick = { zoom = 1f; controller?.setZoom(1f) }, enabled = zoom != 1f) { Text("100 %") } })
    colorFor?.let { which ->
        ColorDialog(onPick = { c -> if (which == "text") controller?.setColor(c) else controller?.setHighlight(c); colorFor = null }, onDismiss = { colorFor = null }, highlight = which != "text")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormatBar(c: TextEditorController, tick: Int, simple: Boolean, styles: List<Pair<String, String>>, styleInfo: List<io.matita.engine.word.StyleInfo>,
                      onColor: (String) -> Unit, onPicture: () -> Unit, onLink: () -> Unit, onTable: () -> Unit) {
    val st = remember(tick) { c.currentStyle() }
    val para = remember(tick) { c.currentParagraph() }
    val text = remember(tick) { c.activeIsText }
    var styleMenu by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    io.matita.app.ui.common.FloatingBar(Modifier.imePadding().navigationBarsPadding()) {
      Column {
        // In the header, the footer or a table cell there is only plain text: say so instead of
        // offering buttons that would change the text somewhere else.
        if (!text) Text(stringResource(R.string.plain_field_hint), Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 4.dp, vertical = 2.dp)
            .then(if (text) Modifier else Modifier.semantics { this.disabled() }), verticalAlignment = Alignment.CenterVertically) {
          if (text) {
            Box {
                val current = styleInfo.firstOrNull { it.id == para?.styleId }
                TextButton(onClick = { styleMenu = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Title, null); Spacer(Modifier.size(4.dp))
                    Text(if (current != null) styleName(current) else styleLabel(para?.heading ?: 0), maxLines = 1, modifier = Modifier.widthIn(max = 150.dp), overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Outlined.KeyboardArrowDown, null)
                }
                DropdownMenu(styleMenu, { styleMenu = false }) {
                    if (styleInfo.isNotEmpty()) {
                        // The document's own styles, each shown in its own look.
                        val ordered = styleInfo.sortedWith(compareBy({ if (it.name.equals("Normal", true)) 0 else if (it.headingLevel > 0) it.headingLevel else 20 }, { it.name }))
                        ordered.forEach { st ->
                            DropdownMenuItem(text = {
                                Text(styleName(st), fontWeight = if (st.bold || st.headingLevel > 0) androidx.compose.ui.text.font.FontWeight.Bold else null,
                                    fontStyle = if (st.italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
                                    fontSize = ((st.sizePt ?: 11f).coerceIn(10f, 22f) * 1.3f).let { androidx.compose.ui.unit.TextUnit(it, androidx.compose.ui.unit.TextUnitType.Sp) })
                            }, onClick = { styleMenu = false; c.setStyle(st) })
                        }
                    } else {
                        val options = listOf(0 to "normal", 1 to "heading 1", 2 to "heading 2", 3 to "heading 3")
                        options.forEach { (level, name) ->
                            val id = styles.firstOrNull { it.second.equals(name, true) }?.first
                            if (level == 0 || id != null) DropdownMenuItem(text = { Text(styleLabel(level)) }, onClick = { styleMenu = false; c.setHeading(level, if (level == 0) id else id) })
                        }
                    }
                }
            }
            Tog(Icons.Outlined.FormatBold, R.string.bold, st.bold, simple) { c.toggle(RichText.Toggle.BOLD) }
            Tog(Icons.Outlined.FormatItalic, R.string.italic, st.italic, simple) { c.toggle(RichText.Toggle.ITALIC) }
            Tog(Icons.Outlined.FormatUnderlined, R.string.underline, st.underline, simple) { c.toggle(RichText.Toggle.UNDERLINE) }
            if (!simple) Tog(Icons.Outlined.FormatStrikethrough, R.string.strike, st.strike, false) { c.toggle(RichText.Toggle.STRIKE) }
            Btn(Icons.Outlined.TextDecrease, R.string.smaller, simple) { c.growSize(-1f) }
            // The size the text really has: its own, or its style's.
            val shown = remember(tick) { c.shownSize() }
            Text(shown.let { if (it % 1f == 0f) it.toInt().toString() else "%.1f".format(it) }, style = MaterialTheme.typography.labelLarge)
            Btn(Icons.Outlined.TextIncrease, R.string.larger, simple) { c.growSize(1f) }
            Btn(Icons.Outlined.FormatColorText, R.string.text_color, simple) { onColor("text") }
            Btn(Icons.Outlined.FormatColorFill, R.string.highlight, simple) { onColor("highlight") }
            Tog(Icons.AutoMirrored.Outlined.FormatAlignLeft, if (simple) R.string.align_left_short else R.string.align_left, para?.align == Align.START, simple) { c.setAlign(Align.START) }
            Tog(Icons.Outlined.FormatAlignCenter, R.string.align_center, para?.align == Align.CENTER, simple) { c.setAlign(Align.CENTER) }
            Tog(Icons.AutoMirrored.Outlined.FormatAlignRight, if (simple) R.string.align_right_short else R.string.align_right, para?.align == Align.END, simple) { c.setAlign(Align.END) }
            if (!simple) Tog(Icons.Outlined.FormatAlignJustify, R.string.align_justify, para?.align == Align.JUSTIFY, false) { c.setAlign(Align.JUSTIFY) }
            Tog(Icons.AutoMirrored.Outlined.FormatListBulleted, R.string.bullets, para?.list == true && (para.listKind ?: io.matita.engine.word.ListKind.BULLET) == io.matita.engine.word.ListKind.BULLET, simple) { c.toggleList(io.matita.engine.word.ListKind.BULLET) }
            Tog(Icons.Outlined.FormatListNumbered, R.string.numbering, para?.list == true && para.listKind != null && para.listKind != io.matita.engine.word.ListKind.BULLET, simple) { c.toggleList(io.matita.engine.word.ListKind.DECIMAL) }
            if (!simple) {
                Btn(Icons.AutoMirrored.Outlined.FormatIndentDecrease, R.string.indent_less, false) { c.indent(-1) }
                Btn(Icons.AutoMirrored.Outlined.FormatIndentIncrease, R.string.indent_more, false) { c.indent(1) }
                Box {
                    var spacingMenu by remember { mutableStateOf(false) }
                    Tog(Icons.Outlined.FormatLineSpacing, R.string.line_spacing, (para?.lineSpacing ?: 1f) > 1.05f, false) { spacingMenu = true }
                    DropdownMenu(spacingMenu, { spacingMenu = false }) {
                        listOf(1f, 1.15f, 1.5f, 2f).forEach { k ->
                            DropdownMenuItem(text = { Text((if (k == 1f) "1" else k.toString()).replace('.', ',')) },
                                leadingIcon = { if ((para?.lineSpacing ?: 1f) == k) Icon(Icons.Outlined.Check, null) }, onClick = { spacingMenu = false; c.setLineSpacing(if (k == 1f) null else k) })
                        }
                    }
                }
                Box {
                    var fontMenu by remember { mutableStateOf(false) }
                    Btn(Icons.Outlined.FontDownload, R.string.font, false) { fontMenu = true }
                    DropdownMenu(fontMenu, { fontMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.font_default)) }, onClick = { fontMenu = false; c.setFont(null) },
                            leadingIcon = { if (st.font == null) Icon(Icons.Outlined.Check, null) })
                        FONTS.forEach { f ->
                            DropdownMenuItem(text = { Text(f, fontFamily = when (FontNameSpan.familyOf(f)) {
                                android.graphics.Typeface.SERIF -> androidx.compose.ui.text.font.FontFamily.Serif
                                android.graphics.Typeface.MONOSPACE -> androidx.compose.ui.text.font.FontFamily.Monospace
                                else -> androidx.compose.ui.text.font.FontFamily.SansSerif }) },
                                leadingIcon = { if (st.font.equals(f, true)) Icon(Icons.Outlined.Check, null) }, onClick = { fontMenu = false; c.setFont(f) })
                        }
                    }
                }
            }
            Btn(Icons.Outlined.Image, R.string.insert_picture, simple) { onPicture() }
            Btn(Icons.Outlined.TableChart, R.string.insert_table, simple) { onTable() }
            if (!simple) {
                Tog(Icons.Outlined.Superscript, R.string.superscript, st.vertAlign == io.matita.engine.word.VertAlign.SUPER, false) { c.toggle(RichText.Toggle.SUPER) }
                Tog(Icons.Outlined.Subscript, R.string.subscript, st.vertAlign == io.matita.engine.word.VertAlign.SUB, false) { c.toggle(RichText.Toggle.SUB) }
            }
            Tog(Icons.Outlined.Link, R.string.link, st.link != null, simple) { onLink() }
            if (!simple) Btn(Icons.Outlined.InsertPageBreak, R.string.page_break, false) { c.insertPageBreak() }
            val painting by c.copiedFormat.collectAsState()
            // First tap copies the look of the text at the cursor; select other text and tap again to apply it.
            val ctx0 = androidx.compose.ui.platform.LocalContext.current
            Tog(Icons.Outlined.FormatPaint, R.string.format_painter, painting != null, simple) { if (c.formatPainter()) android.widget.Toast.makeText(ctx0, ctx0.getString(R.string.format_copied), android.widget.Toast.LENGTH_LONG).show() }
            Btn(Icons.Outlined.FormatClear, R.string.clear_format, simple) { c.clearFormatting() }
          } else if (c.inTable) {
            // In a table cell: rows and columns where the cursor is.
            Btn(Icons.Outlined.VerticalAlignTop, R.string.row_above, true) { c.tableRow(false) }
            Btn(Icons.Outlined.VerticalAlignBottom, R.string.row_below, true) { c.tableRow(true) }
            Btn(Icons.Outlined.Delete, R.string.delete_row, true) { c.tableDeleteRow() }
            Btn(Icons.AutoMirrored.Outlined.ArrowBack, R.string.column_left, true) { c.tableColumn(false) }
            Btn(Icons.AutoMirrored.Outlined.ArrowForward, R.string.column_right, true) { c.tableColumn(true) }
            Btn(Icons.Outlined.Delete, R.string.delete_column, true) { c.tableDeleteColumn() }
            Btn(Icons.Outlined.GridOff, R.string.delete_table, true) { c.tableDelete() }
          } else {
            Btn(Icons.Outlined.Image, R.string.insert_picture, simple) { onPicture() }
          }
        }
        // More buttons to the right: a fade and an arrow say so (the labels make the bar long in simple mode).
        if (scroll.canScrollForward) Box(Modifier.align(Alignment.CenterEnd).size(width = 40.dp, height = 56.dp)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, io.matita.app.ui.common.floatingBarColor())))) {
            Icon(Icons.Outlined.ChevronRight, null, Modifier.align(Alignment.CenterEnd), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        }
      }
    }
}

/** Rows and columns of a new table. */
@Composable
private fun TableDialog(onDismiss: () -> Unit, onOk: (Int, Int) -> Unit) {
    var rows by remember { mutableIntStateOf(3) }
    var cols by remember { mutableIntStateOf(3) }
    @Composable fun stepper(label: Int, v: Int, set: (Int) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        IconButton(onClick = { set((v - 1).coerceAtLeast(1)) }, enabled = v > 1) { Icon(Icons.Outlined.Remove, stringResource(R.string.smaller)) }
        Text("$v", style = MaterialTheme.typography.titleMedium, modifier = Modifier.widthIn(min = 32.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton(onClick = { set((v + 1).coerceAtMost(30)) }, enabled = v < 30) { Icon(Icons.Outlined.Add, stringResource(R.string.larger)) }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.insert_table)) },
        text = { Column { stepper(R.string.rows, rows) { rows = it }; stepper(R.string.columns, cols) { cols = it } } },
        confirmButton = { Button(onClick = { onOk(rows, cols) }) { Text(stringResource(R.string.insert)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/** Page margins: the usual presets, or each side in centimetres. */
@Composable
private fun MarginsDialog(current: IntArray?, onDismiss: () -> Unit, onOk: (IntArray) -> Unit) {
    fun cm(tw: Int) = "%.2f".format(tw / 566.93f).trimEnd('0').trimEnd('.', ',')
    val now = current ?: intArrayOf(1440, 1440, 1440, 1440)
    val fields = remember { now.map { mutableStateOf(cm(it)) } }
    fun parsed() = fields.map { f -> f.value.replace(',', '.').toFloatOrNull()?.takeIf { it in 0f..10f }?.let { (it * 566.93f).toInt() } }
    val presets = listOf(R.string.margins_normal to intArrayOf(1440, 1440, 1440, 1440), R.string.margins_narrow to intArrayOf(720, 720, 720, 720),
        R.string.margins_moderate to intArrayOf(1440, 1080, 1440, 1080), R.string.margins_wide to intArrayOf(1440, 2880, 1440, 2880))
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.margins)) },
        text = {
            Column {
                presets.forEach { (label, m) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(m.contentEquals(now), role = androidx.compose.ui.semantics.Role.RadioButton) { onOk(m) },
                        verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(m.contentEquals(now), null)
                        Text(stringResource(label), Modifier.padding(start = 8.dp))
                    }
                }
                Text(stringResource(R.string.margins_custom), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                val names = listOf(R.string.margin_top, R.string.margin_right, R.string.margin_bottom, R.string.margin_left)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    fields.forEachIndexed { i, f ->
                        OutlinedTextField(f.value, { f.value = it }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(names[i]), maxLines = 1) },
                            suffix = { Text("cm") }, isError = parsed()[i] == null,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onOk(parsed().map { it!! }.toIntArray()) }, enabled = parsed().all { it != null }) { Text(stringResource(R.string.apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/** A name for a document (rename, save a copy): the extension stays as it is. */
@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial, androidx.compose.ui.text.TextRange(0, initial.length))) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val bad = name.text.isBlank() || name.text.any { it in "/\\:*?\"<>|" }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, Modifier.focusRequester(focus), singleLine = true, isError = bad && name.text.isNotEmpty(),
            supportingText = { if (bad && name.text.isNotEmpty()) Text(stringResource(R.string.name_invalid)) }) },
        confirmButton = { Button(onClick = { onOk(name.text) }, enabled = !bad) { Text(stringResource(R.string.apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/** Link address for the selection; «Remove link» when it already is one. */
@Composable
private fun LinkDialog(current: String?, onDismiss: () -> Unit, onOk: (String?) -> Unit) {
    var url by remember { mutableStateOf(current ?: "") }
    fun normal(u: String): String {
        val t = u.trim()
        return when {
            t.startsWith("#") || Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(t) -> t
            t.contains('@') && !t.contains('/') -> "mailto:$t"
            else -> "https://$t"
        }
    }
    val ok = url.trim().let { it.isNotEmpty() && (it.startsWith("#") || it.contains('.') || it.contains(':')) && !it.contains(' ') }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.link)) },
        text = { OutlinedTextField(url, { url = it }, singleLine = true, placeholder = { Text("matita.example") },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri)) },
        confirmButton = { Button(onClick = { onOk(normal(url)) }, enabled = ok) { Text(stringResource(R.string.apply)) } },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onOk(null) }) { Text(stringResource(R.string.remove_link)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        })
}

/** Fonts every Word installation has: what the person picks is what others see in Word. */
private val FONTS = listOf("Calibri", "Arial", "Times New Roman", "Georgia", "Verdana", "Courier New")

/** A style's name as Word shows it in the person's language (built-in styles), or as it is in the file. */
@Composable
private fun styleName(st: io.matita.engine.word.StyleInfo): String {
    val n = st.name.lowercase()
    return when {
        n == "normal" -> stringResource(R.string.style_normal)
        n == "title" -> stringResource(R.string.style_title)
        n == "subtitle" -> stringResource(R.string.style_subtitle)
        n == "quote" -> stringResource(R.string.style_quote)
        n == "intense quote" -> stringResource(R.string.style_quote_intense)
        n == "list paragraph" -> stringResource(R.string.style_list_paragraph)
        n == "no spacing" -> stringResource(R.string.style_no_spacing)
        st.headingLevel > 0 && n.startsWith("heading") -> stringResource(R.string.style_heading_n, st.headingLevel)
        else -> st.name
    }
}

@Composable
private fun styleLabel(level: Int) = stringResource(when (level) { 1 -> R.string.style_h1; 2 -> R.string.style_h2; 3 -> R.string.style_h3; else -> R.string.style_normal })

/** Toolbar button; in simple mode the label is shown under the icon and the button grows to fit it. */
@Composable
fun ToolbarButton(icon: ImageVector, label: String, showLabel: Boolean, on: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
        color = if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = Modifier.padding(horizontal = 2.dp).heightIn(min = 48.dp).widthIn(min = 48.dp)
            .semantics { if (!showLabel) contentDescription = label; stateDescription = if (on) "✓" else "" },
    ) {
        Column(Modifier.padding(horizontal = if (showLabel) 10.dp else 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, tint = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
            if (showLabel) Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun Tog(icon: ImageVector, label: Int, on: Boolean, showLabel: Boolean, onClick: () -> Unit) =
    ToolbarButton(icon, stringResource(label), showLabel, on, onClick)

@Composable
private fun Btn(icon: ImageVector, label: Int, showLabel: Boolean, onClick: () -> Unit) =
    ToolbarButton(icon, stringResource(label), showLabel, false, onClick)

@Composable
private fun FindBar(c: TextEditorController, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var r by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    var showReplace by remember { mutableStateOf(false) }
    var idx by remember { mutableIntStateOf(0) }
    var version by remember { mutableIntStateOf(0) }
    var lastQuery by remember { mutableStateOf("" to false) }
    val ctx = LocalContext.current
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val matches = remember(q, matchCase, version) { c.findAll(q, matchCase) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(matches) {
        // A new search starts at the first result; after replacing one, stay where you were.
        idx = if (lastQuery != (q to matchCase)) 0 else idx.coerceIn(0, (matches.size - 1).coerceAtLeast(0))
        lastQuery = q to matchCase
        matches.getOrNull(idx)?.let { c.select(it, focus = false) } ?: c.clearFindMark()
    }
    fun go(step: Int) { if (matches.isNotEmpty()) { idx = (idx + step + matches.size) % matches.size; c.select(matches[idx], focus = false) } }
    fun close() {
        // Leave the cursor on the result you were looking at, ready to edit it.
        c.clearFindMark(); matches.getOrNull(idx)?.let { c.select(it, focus = true) }; onClose()
    }
    BackHandler { close() }
    Surface(tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(q, { q = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                    placeholder = { Text(stringResource(R.string.find)) },
                    trailingIcon = { if (q.isNotEmpty()) Text(if (matches.isEmpty()) "0" else "${idx + 1}/${matches.size}", Modifier.padding(end = 12.dp), style = MaterialTheme.typography.labelLarge,
                        color = if (matches.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { go(1) }))
                IconButton(onClick = { go(-1) }, enabled = matches.size > 1) { Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.previous)) }
                IconButton(onClick = { go(1) }, enabled = matches.size > 1) { Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.next)) }
                IconButton(onClick = { showReplace = !showReplace }) {
                    Icon(Icons.Outlined.FindReplace, stringResource(R.string.replace), tint = if (showReplace) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { close() }) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
            }
            if (showReplace) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(r, { r = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text(stringResource(R.string.replace_with)) })
                    TextButton(onClick = { matches.getOrNull(idx)?.let { c.replace(it, r); version++ } }, enabled = matches.isNotEmpty()) { Text(stringResource(R.string.replace)) }
                    TextButton(onClick = { val n = c.replaceAll(q, r, matchCase); version++; android.widget.Toast.makeText(ctx, ctx.resources.getQuantityString(R.plurals.replaced_n, n, n), android.widget.Toast.LENGTH_SHORT).show() }, enabled = matches.isNotEmpty()) { Text(stringResource(R.string.replace_all)) }
                }
                Row(Modifier.heightIn(min = 48.dp).toggleable(matchCase, role = androidx.compose.ui.semantics.Role.Checkbox) { matchCase = it }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(matchCase, null); Text(stringResource(R.string.match_case))
                }
            }
        }
    }
}

/** What each swatch is called, for TalkBack. */
fun colorName(rgb: Int): Int = when (rgb) {
    0x000000 -> R.string.color_black; 0x5F6368, 0xC0C0C0 -> R.string.color_gray; 0xC62828 -> R.string.color_red; 0xEF6C00 -> R.string.color_orange
    0xF9A825, 0xFFFF00 -> R.string.color_yellow; 0x2E7D32, 0x00FF00 -> R.string.color_green; 0x00838F -> R.string.color_teal; 0x1565C0 -> R.string.color_blue
    0x6A1B9A -> R.string.color_purple; 0xAD1457 -> R.string.color_pink; 0x00FFFF -> R.string.color_cyan; 0xFF00FF -> R.string.color_magenta
    else -> R.string.text_color
}

val PALETTE = listOf(0x000000, 0x5F6368, 0xC62828, 0xEF6C00, 0xF9A825, 0x2E7D32, 0x00838F, 0x1565C0, 0x6A1B9A, 0xAD1457)
val HIGHLIGHTS = listOf(0xFFFF00, 0x00FF00, 0x00FFFF, 0xFF00FF, 0xC0C0C0)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorDialog(onPick: (Int?) -> Unit, onDismiss: () -> Unit, highlight: Boolean = false, title: String? = null, noneLabel: String? = null) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title ?: stringResource(if (highlight) R.string.highlight else R.string.text_color)) },
        text = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                (if (highlight) HIGHLIGHTS else PALETTE).forEach { c ->
                    val name = stringResource(colorName(c))
                    Surface(onClick = { onPick(c) }, shape = CircleShape, color = Color(0xFF000000.toInt() or c),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.size(48.dp).semantics { contentDescription = name }) {}
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(null) }) { Text(noneLabel ?: stringResource(if (highlight) R.string.no_highlight else R.string.automatic)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun Notice(text: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
fun ErrorBox(message: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.size(16.dp))
        Button(onClick = onBack) { Text(stringResource(R.string.back)) }
    }
}

private class PreparedPicture(val bytes: ByteArray, val png: Boolean, val widthPt: Double, val heightPt: Double)

/**
 * Reads a picked picture upright, at most 1600 px on its long side (keeps documents
 * small), sized to the text width of an A4 page (and at most one page tall).
 */
private fun preparePicture(ctx: android.content.Context, vm: io.matita.app.AppViewModel, uri: android.net.Uri): PreparedPicture? {
    val bmp0 = io.matita.app.ui.ocr.decodeImage(ctx, vm, vm.io.refFor(uri), maxSide = 3200) ?: return null
    val scale = minOf(1f, 1600f / maxOf(bmp0.width, bmp0.height))
    val bmp = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(bmp0, (bmp0.width * scale).toInt().coerceAtLeast(1), (bmp0.height * scale).toInt().coerceAtLeast(1), true).also { if (it !== bmp0) bmp0.recycle() } else bmp0
    val png = bmp.hasAlpha()
    val out = java.io.ByteArrayOutputStream()
    bmp.compress(if (png) android.graphics.Bitmap.CompressFormat.PNG else android.graphics.Bitmap.CompressFormat.JPEG, 88, out)
    var w = minOf(451.0, bmp.width * 0.75)
    var h = w * bmp.height / bmp.width
    if (h > 650.0) { w *= 650.0 / h; h = 650.0 }
    bmp.recycle()
    return PreparedPicture(out.toByteArray(), png, w, h)
}

/** The document's pages exactly as they print or save as PDF (made with the same layout), to check before sending. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PagePreview(vm: AppViewModel, file: java.io.File, onPrint: () -> Unit, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Clear of the system bars (in landscape the navigation bar is at the side and hid «Print»).
        val bars = io.matita.app.ui.common.FillScreenWindow()
        var doc by remember { mutableStateOf<io.matita.app.ui.pdf.PdfDoc?>(null) }
        LaunchedEffect(file) { doc = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { io.matita.app.ui.pdf.PdfDoc.open(vm.io, DocRef(android.net.Uri.fromFile(file).toString(), file.name, "application/pdf"), null) }.getOrNull() } }
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { doc?.close() } }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxSize().padding(bars)) {
                androidx.compose.material3.TopAppBar(windowInsets = androidx.compose.foundation.layout.WindowInsets(0),
                    title = { Text(doc?.let { androidx.compose.ui.res.pluralStringResource(R.plurals.pages_count, it.pageCount, it.pageCount) } ?: stringResource(R.string.page_view)) },
                    navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                    actions = { TextButton(onClick = onPrint) { Text(stringResource(R.string.print)) } },
                )
                val d = doc
                if (d == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
                else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                    val w = constraints.maxWidth
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(d.pageCount) { i ->
                            var bmp by remember(i) { mutableStateOf<android.graphics.Bitmap?>(null) }
                            LaunchedEffect(i, w) { bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { d.render(i, w) }.getOrNull() } }
                            Box(Modifier.fillMaxWidth().aspectRatio(1f / d.ratio(i)).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                                bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), stringResource(R.string.page_n, i + 1), Modifier.fillMaxSize()) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The reading view's bar: text size and colours, big enough for any finger. */
@Composable
private fun ReadingBar(look: TextEditorController.ReadLook, onLook: (TextEditorController.ReadLook) -> Unit, onSmaller: () -> Unit, onBigger: () -> Unit) {
    io.matita.app.ui.common.FloatingBar(Modifier.navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.OutlinedIconButton(onClick = onSmaller) { Text("A", style = MaterialTheme.typography.labelLarge) }
            androidx.compose.material3.OutlinedIconButton(onClick = onBigger) { Text("A", style = MaterialTheme.typography.titleLarge) }
            Spacer(Modifier.width(8.dp))
            listOf(TextEditorController.ReadLook.PAPER to R.string.look_paper, TextEditorController.ReadLook.SEPIA to R.string.look_sepia, TextEditorController.ReadLook.NIGHT to R.string.look_night).forEach { (l, label) ->
                val on = look == l
                Surface(onClick = { onLook(l) }, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), color = Color(0xFF000000.toInt() or l.page),
                    border = androidx.compose.foundation.BorderStroke(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.semantics { selected = on }) {
                    Text(stringResource(label), color = Color(0xFF000000.toInt() or l.ink), style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }
        }
    }
}
