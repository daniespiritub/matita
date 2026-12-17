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
    var zoom by remember { mutableFloatStateOf(1f) }
    val labels = TextEditorController.Labels(stringResource(R.string.header_hint), stringResource(R.string.footer_hint), stringResource(R.string.opaque_block), stringResource(R.string.doc_body),
        stringResource(R.string.add_row), stringResource(R.string.remove_row))
    var reveal by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val original = remember { io.matita.app.ui.editor.OriginalCopy(ctx, vm.io, initialRef.uri) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { original.clear() } }
    var askRevert by remember { mutableStateOf(false) }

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
    val dirty by (controller?.dirty ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    LaunchedEffect(dirty) { if (dirty && state != SaveState.SAVING) state = SaveState.DIRTY }
    LaunchedEffect(controller) {
        if (l?.startDirty == true) controller?.dirty?.value = true
        reveal?.let { (b, p) -> controller?.reveal(b, p); reveal = null }
    }

    fun warningText(warnings: List<io.matita.engine.word.SaveWarning>) = warnings.joinToString(" ") { w ->
        when (w.code) {
            "hyperlink_flattened" -> ctx.getString(R.string.warn_links, w.count)
            "field_flattened" -> ctx.getString(R.string.warn_fields, w.count)
            else -> ctx.getString(R.string.warn_objects, w.count)
        }
    }

    // Insert picture: the edits so far go into the document model, the picture is added after
    // the paragraph with the cursor, and the editor is rebuilt from the model.
    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val c = controller; val data = loaded
        if (uri == null || c == null || data?.session == null) return@rememberLauncherForActivityResult
        val (block, para) = c.cursorParagraph()
        scope.launch {
            try {
                val (content, warnings) = mutex.withLock {
                    withContext(Dispatchers.IO) {
                        val pic = preparePicture(ctx, vm, uri) ?: error(ctx.getString(R.string.picture_unreadable))
                        val w = data.session.apply(c.content())
                        data.session.insertPicture(block, para, pic.bytes, pic.png, pic.widthPt, pic.heightPt)
                        data.session.read() to w
                    }
                }
                reveal = block to para + 1
                loaded = Loaded(data.session, null, content, data.fromRecovery, startDirty = true)
                state = SaveState.DIRTY
                vm.say(if (warnings.isNotEmpty()) warningText(warnings) else ctx.getString(R.string.picture_inserted))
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
                    else { val w = data.session!!.apply(content); vm.io.save(target) { data.session.save(it) }; w }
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
    BackHandler(enabled = state == SaveState.DIRTY) { confirmLeave = true }

    var menu by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var showCounts by remember { mutableStateOf(false) }
    var showZoom by remember { mutableStateOf(false) }
    var colorFor by remember { mutableStateOf<String?>(null) }
    val tts = rememberTts()
    val dictate = rememberDictation { text -> controller?.insertAtCursor(if (text.isNotEmpty()) "$text " else text) }
    val tick by (controller?.selectionTick ?: kotlinx.coroutines.flow.MutableStateFlow(0)).collectAsState()

    var exporting by remember { mutableStateOf(false) }
    fun exportPdf(then: (java.io.File) -> Unit) = scope.launch {
        val c = controller ?: return@launch
        if (exporting) return@launch
        // Read the views here, on the main thread; lay out the pages in the background.
        val areas = PdfExport.snapshot(c.areas()); val h = c.header?.text?.toString().orEmpty(); val f = c.footer?.text?.toString().orEmpty(); val pn = c.pageNumbers
        val density = ctx.resources.displayMetrics.density
        exporting = true
        try {
            val file = withContext(Dispatchers.IO) {
                val dir = java.io.File(ctx.cacheDir, "share").apply { mkdirs() }
                java.io.File(dir, withExtension(initialRef.name, "pdf")).also { out ->
                    try { out.outputStream().use { PdfExport.write(areas, h, f, pn, it, density) } } catch (t: Throwable) { out.delete(); throw t }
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
                    if (controller != null) {
                        IconButton(onClick = { controller.undo() }, enabled = tick >= 0 && controller.canUndo()) { Icon(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.undo)) }
                        IconButton(onClick = { controller.redo() }, enabled = tick >= 0 && controller.canRedo()) { Icon(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.redo)) }
                        if (simple) FilledTonalButton(onClick = { scope.launch { save(false) } }, enabled = state != SaveState.SAVING) { Text(stringResource(R.string.save)) }
                        else IconButton(onClick = { scope.launch { save(false) } }, enabled = state != SaveState.SAVING) { Icon(Icons.Outlined.Save, stringResource(R.string.save)) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options)) }
                            DropdownMenu(menu, { menu = false }) {
                                @Composable fun item(label: Int, action: () -> Unit) = DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { menu = false; action() })
                                item(R.string.find_replace) { findOpen = true }
                                if (original.canRestore) item(R.string.revert_opened) { askRevert = true }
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
                                if (!isTxt) item(if (controller.pageNumbers) R.string.page_numbers_off else R.string.page_numbers_on) { controller.pageNumbers = !controller.pageNumbers }
                                HorizontalDivider()
                                item(R.string.export_pdf) { exportPdf { f -> scope.launch {
                                    val e = vm.library.import("", f.name, f.inputStream()); vm.say(ctx.getString(R.string.exported_to_library, e.name)) } } }
                                item(R.string.print) { exportPdf { f -> Printing.printFile(ctx, f, initialRef.name) } }
                                item(R.string.share) {
                                    scope.launch {
                                        if (state == SaveState.DIRTY && !save(true)) return@launch
                                        ref?.let { ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(it)), ctx.getString(R.string.share_with))) }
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
        bottomBar = { if (controller != null && !isTxt) FormatBar(controller, tick, simple, l!!.content.paragraphStyles, onColor = { colorFor = it }, onPicture = { pickPicture.launch(arrayOf("image/*")) }) },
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
    askRecovery?.let { f ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.recovery_title)) },
            text = { Text(stringResource(R.string.recovery_body, io.matita.app.ui.common.relativeTime(f.lastModified()))) },
            confirmButton = { Button(onClick = { askRecovery = null; scope.launch { runCatching { load(f) }.onFailure { error = it } } }) { Text(stringResource(R.string.recover)) } },
            dismissButton = { TextButton(onClick = { askRecovery = null; Recovery.clear(ctx, initialRef.uri, ext); scope.launch { runCatching { load(null) }.onFailure { error = it } } }) { Text(stringResource(R.string.discard)) } },
        )
    }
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
    if (showZoom) AlertDialog(onDismissRequest = { showZoom = false }, title = { Text(stringResource(R.string.view_zoom)) },
        text = { Column { Text("${(zoom * 100).toInt()} %"); Slider(zoom, { zoom = it; controller?.setZoom(it) }, valueRange = 0.6f..2.5f) } },
        confirmButton = { TextButton(onClick = { showZoom = false }) { Text(stringResource(R.string.close)) } })
    colorFor?.let { which ->
        ColorDialog(onPick = { c -> if (which == "text") controller?.setColor(c) else controller?.setHighlight(c); colorFor = null }, onDismiss = { colorFor = null }, highlight = which != "text")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormatBar(c: TextEditorController, tick: Int, simple: Boolean, styles: List<Pair<String, String>>, onColor: (String) -> Unit, onPicture: () -> Unit) {
    val st = remember(tick) { c.currentStyle() }
    val para = remember(tick) { c.currentParagraph() }
    var styleMenu by remember { mutableStateOf(false) }
    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp, modifier = Modifier.imePadding()) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                TextButton(onClick = { styleMenu = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Title, null); Spacer(Modifier.size(4.dp))
                    Text(styleLabel(para?.heading ?: 0)); Icon(Icons.Outlined.KeyboardArrowDown, null)
                }
                DropdownMenu(styleMenu, { styleMenu = false }) {
                    val options = listOf(0 to "normal", 1 to "heading 1", 2 to "heading 2", 3 to "heading 3")
                    options.forEach { (level, name) ->
                        val id = styles.firstOrNull { it.second.equals(name, true) }?.first
                        if (level == 0 || id != null) DropdownMenuItem(text = { Text(styleLabel(level)) }, onClick = { styleMenu = false; c.setHeading(level, if (level == 0) id else id) })
                    }
                }
            }
            Tog(Icons.Outlined.FormatBold, R.string.bold, st.bold, simple) { c.toggle(RichText.Toggle.BOLD) }
            Tog(Icons.Outlined.FormatItalic, R.string.italic, st.italic, simple) { c.toggle(RichText.Toggle.ITALIC) }
            Tog(Icons.Outlined.FormatUnderlined, R.string.underline, st.underline, simple) { c.toggle(RichText.Toggle.UNDERLINE) }
            if (!simple) Tog(Icons.Outlined.FormatStrikethrough, R.string.strike, st.strike, false) { c.toggle(RichText.Toggle.STRIKE) }
            Btn(Icons.Outlined.TextDecrease, R.string.smaller, simple) { c.growSize(-1f) }
            Text("${(st.sizePt ?: BASE_PT).let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }}", style = MaterialTheme.typography.labelLarge)
            Btn(Icons.Outlined.TextIncrease, R.string.larger, simple) { c.growSize(1f) }
            Btn(Icons.Outlined.FormatColorText, R.string.text_color, simple) { onColor("text") }
            Btn(Icons.Outlined.FormatColorFill, R.string.highlight, simple) { onColor("highlight") }
            Tog(Icons.AutoMirrored.Outlined.FormatAlignLeft, if (simple) R.string.align_left_short else R.string.align_left, para?.align == Align.START, simple) { c.setAlign(Align.START) }
            Tog(Icons.Outlined.FormatAlignCenter, R.string.align_center, para?.align == Align.CENTER, simple) { c.setAlign(Align.CENTER) }
            Tog(Icons.AutoMirrored.Outlined.FormatAlignRight, if (simple) R.string.align_right_short else R.string.align_right, para?.align == Align.END, simple) { c.setAlign(Align.END) }
            if (!simple) Tog(Icons.Outlined.FormatAlignJustify, R.string.align_justify, para?.align == Align.JUSTIFY, false) { c.setAlign(Align.JUSTIFY) }
            Tog(Icons.AutoMirrored.Outlined.FormatListBulleted, R.string.bullets, para?.list == true, simple) { c.toggleList() }
            Btn(Icons.Outlined.Image, R.string.insert_picture, simple) { onPicture() }
            Btn(Icons.Outlined.FormatClear, R.string.clear_format, simple) { c.clearFormatting() }
        }
    }
}

@Composable
private fun styleLabel(level: Int) = stringResource(when (level) { 1 -> R.string.style_h1; 2 -> R.string.style_h2; 3 -> R.string.style_h3; else -> R.string.style_normal })

/** Toolbar button; in simple mode the label is shown under the icon and the button grows to fit it. */
@Composable
fun ToolbarButton(icon: ImageVector, label: String, showLabel: Boolean, on: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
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
                    Surface(onClick = { onPick(c) }, shape = CircleShape, color = Color(0xFF000000.toInt() or c),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline), modifier = Modifier.size(48.dp)) {}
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
