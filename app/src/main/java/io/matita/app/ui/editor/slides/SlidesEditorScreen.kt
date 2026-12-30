// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.slides

import android.content.Intent
import android.graphics.pdf.PdfDocument
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Interests
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.outlined.FormatColorText
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.TextIncrease
import androidx.compose.material.icons.outlined.TextDecrease
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.ConfirmDialog
import io.matita.app.ui.common.Printing
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.common.isSimple
import io.matita.app.ui.editor.OnStop
import io.matita.app.ui.editor.Recovery
import io.matita.app.ui.editor.SaveState
import io.matita.app.ui.editor.text.ColorDialog
import io.matita.app.ui.editor.text.ErrorBox
import io.matita.app.ui.editor.withExtension
import io.matita.app.ui.theme.LocalReduceMotion
import io.matita.engine.slides.Box as EmuBox
import io.matita.engine.slides.NewSlideLayout
import io.matita.engine.slides.ShapeKind
import io.matita.engine.slides.SlideView
import io.matita.engine.slides.SlidesSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlidesEditorScreen(vm: AppViewModel, initialRef: DocRef) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val simple = isSimple()
    val settings by vm.settings.collectAsState()
    var ref by remember { mutableStateOf(initialRef) }
    var session by remember { mutableStateOf<SlidesSession?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var askRecovery by remember { mutableStateOf<java.io.File?>(null) }
    var state by remember { mutableStateOf(SaveState.SAVED) }
    // How deep the undo history was when the file last matched the screen (-1: no longer reachable).
    var cleanDepth by remember { mutableIntStateOf(0) }
    var current by remember { mutableIntStateOf(0) }
    var version by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var editText by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var presenting by remember { mutableStateOf(false) }
    val hint = stringResource(R.string.tap_to_add_text)
    // A text box just added: if it is left empty, it goes away instead of staying as an empty box.
    var freshBox by remember { mutableStateOf<Int?>(null) }
    // Labels for charts and diagrams drawn as boxes.
    SlideRenderer.chartLabel = stringResource(R.string.chart_box); SlideRenderer.diagramLabel = stringResource(R.string.diagram_box); SlideRenderer.objectLabel = stringResource(R.string.object_box)

    val original = remember { io.matita.app.ui.editor.OriginalCopy(ctx, vm.io, initialRef.uri) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { original.clear() } }
    var askRevert by remember { mutableStateOf(false) }
    var showVersions by remember { mutableStateOf(false) }
    suspend fun load(from: java.io.File?) {
        session = withContext(Dispatchers.IO) { (from?.inputStream() ?: vm.io.open(initialRef)).use { SlidesSession.open(it) } }
        state = if (from != null) SaveState.DIRTY else SaveState.SAVED
        cleanDepth = if (from != null) -1 else 0
        original.keep(ref, fresh = from == null)
    }
    LaunchedEffect(initialRef) { try { Recovery.find(ctx, initialRef.uri, "pptx")?.let { askRecovery = it } ?: load(null) } catch (t: Throwable) { error = t } }
    val s = session
    // Every change counts; a save only marks "saved" if nothing changed while it was writing.
    var edits by remember { mutableIntStateOf(0) }
    fun changed() { version++; edits++; state = SaveState.DIRTY }

    // Undo/redo: a snapshot of the whole presentation before each change (bounded in memory).
    val undoStack = remember { ArrayDeque<ByteArray>() }
    val redoStack = remember { ArrayDeque<ByteArray>() }
    fun snapshot(ss: SlidesSession): ByteArray = java.io.ByteArrayOutputStream().also { ss.save(it) }.toByteArray()
    fun trim(stack: ArrayDeque<ByteArray>) {
        while (stack.size > 30 || (stack.size > 1 && stack.sumOf { it.size.toLong() } > 64L * 1024 * 1024)) {
            stack.removeFirst()
            if (stack === undoStack) cleanDepth = if (cleanDepth > 0) cleanDepth - 1 else -1
        }
    }
    /**
     * Runs a change to the presentation. POI is not thread-safe, so every access to the
     * session happens here, on the main thread; files are written from a copy in memory.
     */
    fun edit(block: (SlidesSession) -> Unit) {
        val ss = s ?: return
        val before = runCatching { snapshot(ss) }.getOrNull()
        try { block(ss) } catch (t: Throwable) { vm.say(friendlyError(ctx, t)); return }
        if (undoStack.size < cleanDepth) cleanDepth = -1 // the saved state was undone and replaced
        if (before != null) { undoStack.addLast(before); trim(undoStack); redoStack.clear() }
        changed()
    }
    fun restore(bytes: ByteArray, push: ArrayDeque<ByteArray>) {
        val ss = s ?: return
        val next = runCatching { SlidesSession.open(java.io.ByteArrayInputStream(bytes)) }.getOrElse { vm.say(friendlyError(ctx, it)); return }
        runCatching { push.addLast(snapshot(ss)); trim(push) }
        session = next
        runCatching { ss.close() }
        selected = null
        current = current.coerceIn(0, next.slideCount - 1)
        changed()
        // Undoing back to what the file holds is not an unsaved change.
        if (undoStack.size == cleanDepth) state = SaveState.SAVED
    }
    fun undo() { undoStack.removeLastOrNull()?.let { restore(it, redoStack) } }
    fun redo() { redoStack.removeLastOrNull()?.let { restore(it, undoStack) } }
    val view: SlideView? = remember(s, current, version) { s?.let { runCatching { it.slide(current.coerceIn(0, it.slideCount - 1)) }.getOrNull() } }

    suspend fun save(silent: Boolean): Boolean {
        val ss = s ?: return false
        state = SaveState.SAVING
        val startedAt = edits
        return try {
            val bytes = snapshot(ss) // on the main thread, like every other access to the session
            withContext(Dispatchers.IO) {
                var target = ref
                if (!vm.io.canWrite(target)) { val e = vm.library.createFile("", target.name) {}; target = DocRef(e.uri, e.name) }
                vm.io.save(target) { it.write(bytes) }
                Recovery.clear(ctx, initialRef.uri, "pptx")
                if (target != ref) withContext(Dispatchers.Main) { ref = target; vm.library.recordOpened(target.uri, target.name, null); vm.say(ctx.getString(R.string.saved_as_copy, target.name)) }
            }
            state = if (edits == startedAt) SaveState.SAVED.also { cleanDepth = undoStack.size } else SaveState.DIRTY
            if (silent) original.autosaved = true else { original.autosaved = false; original.keep(ref) }
            if (!silent) vm.say(ctx.getString(R.string.saved))
            true
        } catch (t: Throwable) { state = SaveState.DIRTY; vm.say(friendlyError(ctx, t)); false }
    }
    suspend fun writeRecovery(ss: SlidesSession) = runCatching {
        val bytes = snapshot(ss)
        withContext(Dispatchers.IO) { Recovery.write(ctx, initialRef.uri, "pptx") { it.write(bytes) } }
    }
    LaunchedEffect(s) {
        while (s != null) {
            delay(15_000)
            if (state != SaveState.DIRTY) continue
            if (settings?.autosave == true && withContext(Dispatchers.IO) { vm.io.canWrite(ref) }) save(true)
            else writeRecovery(s)
        }
    }
    OnStop { if (state == SaveState.DIRTY && s != null) scope.launch {
        if (settings?.autosave == true && vm.io.canWrite(ref)) save(true) else writeRecovery(s)
    } }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val ss = s ?: return@rememberLauncherForActivityResult
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { normalizeImage(ctx.contentResolver.openInputStream(uri)!!.readBytes()) } }
                .onSuccess { img ->
                    edit { ss2 ->
                        val (sw, sh) = ss2.size
                        var boxH = sh * 3 / 5; var boxW = (boxH * img.w / img.h.toDouble()).toLong()
                        if (boxW > sw * 4 / 5) { boxW = sw * 4 / 5; boxH = (boxW * img.h / img.w.toDouble()).toLong() }
                        selected = ss2.addPicture(current, img.bytes, img.png, EmuBox((sw - boxW) / 2, (sh - boxH) / 2, boxW, boxH))
                    }
                }
                .onFailure { vm.say(friendlyError(ctx, it)) }
        }
    }

    var exporting by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    fun exportPdf(then: (java.io.File) -> Unit) = scope.launch {
        val ss = s ?: return@launch
        if (exporting != null) return@launch
        val (sw, sh) = ss.size
        val w = 842; val h = (842.0 * sh / sw).toInt()
        val n = ss.slideCount
        val doc = PdfDocument()
        try {
            for (i in 0 until n) {
                exporting = i + 1 to n
                val v = ss.slide(i) // read on the main thread...
                withContext(Dispatchers.Default) { // ...drawn in the background
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
                    SlideRenderer.draw(page.canvas, v, sw, sh, w, h)
                    doc.finishPage(page)
                }
            }
            val file = withContext(Dispatchers.IO) {
                val dir = java.io.File(ctx.cacheDir, "share").apply { mkdirs() }
                java.io.File(dir, withExtension(initialRef.name, "pdf")).also { f -> f.outputStream().use { doc.writeTo(it) } }
            }
            then(file)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (t: Throwable) {
            vm.say(if (t is OutOfMemoryError) ctx.getString(R.string.err_too_big) else friendlyError(ctx, t))
        } finally { doc.close(); exporting = null }
    }

    /** Menu of a thumbnail (or a drag): move, duplicate, hide, delete. */
    fun slideAction(a: String, i: Int) {
        when {
            a == "duplicate" -> edit { current = it.duplicateSlide(i) }
            a == "hide" -> edit { it.setHidden(i, !it.slide(i).hidden) }
            a == "delete" -> { current = i; dialog = "deleteSlide" }
            a.startsWith("move:") -> { val to = a.removePrefix("move:").toInt(); if (to != i) { edit { it.moveSlide(i, to) }; current = to } }
        }
    }
    var confirmLeave by remember { mutableStateOf(false) }
    BackHandler(enabled = state == SaveState.DIRTY && !presenting) { confirmLeave = true }
    var wide by remember { mutableStateOf(false) }
    var editDone by remember { mutableStateOf<(() -> Unit)?>(null) }
    var menu by remember { mutableStateOf(false) }

    Scaffold(
        // The document's backdrop runs on under the floating toolbar: no seam.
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
                navigationIcon = { IconButton(onClick = { if (state == SaveState.DIRTY) confirmLeave = true else vm.back() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton(onClick = { undo() }, enabled = undoStack.isNotEmpty() && version >= 0) { Icon(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.undo)) }
                    IconButton(onClick = { redo() }, enabled = redoStack.isNotEmpty() && version >= 0) { Icon(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.redo)) }
                    IconButton(onClick = { presenting = true }, enabled = s != null) { Icon(Icons.Outlined.PlayArrow, stringResource(R.string.present)) }
                    IconButton(onClick = { scope.launch { save(false) } }, enabled = s != null && state != SaveState.SAVING) { Icon(Icons.Outlined.Save, stringResource(R.string.save)) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.notes)) }, onClick = { menu = false; dialog = "notes" })
                            DropdownMenuItem(text = { Text(stringResource(R.string.read_list)) }, leadingIcon = { Icon(Icons.Outlined.ViewAgenda, null) }, onClick = { menu = false; dialog = "read" })
                            if (original.canRestore) DropdownMenuItem(text = { Text(stringResource(R.string.revert_opened)) }, onClick = { menu = false; askRevert = true })
                            DropdownMenuItem(text = { Text(stringResource(R.string.versions)) }, onClick = { menu = false; scope.launch { if (state == SaveState.DIRTY && !save(true)) return@launch; showVersions = true } })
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
            if (s != null && editText != null) TextFormatBar(s.textStyle(current, editText!!.first), onStyle = { size, bold, italic, color, align ->
                val id = editText!!.first; edit { it.setTextStyle(current, id, size, bold, italic, color, align) }
            }, onDone = { editDone?.invoke() })
            else if (s != null) Column(Modifier.navigationBarsPadding()) {
                io.matita.app.ui.common.FloatingBar {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        @Composable fun b(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, enabled: Boolean = true, onClick: () -> Unit) =
                            Box(Modifier.alpha(if (enabled) 1f else 0.38f)) {
                                io.matita.app.ui.editor.text.ToolbarButton(icon, stringResource(label), simple) { if (enabled) onClick() }
                            }
                        b(Icons.Outlined.Add, R.string.add_slide) { dialog = "layout" }
                        b(Icons.Outlined.TextFields, R.string.add_text) {
                            edit { ss -> val (sw, sh) = ss.size; selected = ss.addTextBox(current, EmuBox(sw / 6, sh * 2 / 5, sw * 2 / 3, sh / 6), "") }
                            selected?.let { editText = it to ""; freshBox = it }
                        }
                        b(Icons.Outlined.Interests, R.string.add_shape) { dialog = "shape" }
                        b(Icons.Outlined.Image, R.string.add_image) { pickImage.launch("image/*") }
                        b(Icons.Outlined.TableChart, R.string.insert_table) { dialog = "table" }
                        b(Icons.Outlined.BarChart, R.string.chart) { dialog = "chart" }
                        b(Icons.Outlined.Animation, R.string.transition) { dialog = "transition" }
                        b(Icons.Outlined.FormatColorFill, R.string.background) { dialog = "bg" }
                        b(Icons.Outlined.Edit, R.string.edit_text, enabled = selected != null && view?.shapes?.firstOrNull { it.id == selected }?.let { it.kind == ShapeKind.TEXT || it.kind == ShapeKind.SHAPE || it.table != null || it.chart != null } == true) {
                            view?.shapes?.firstOrNull { it.id == selected }?.let { if (it.chart != null) dialog = "chartEdit" else if (it.table != null) dialog = "tableEdit" else editText = it.id to it.paragraphs.joinToString("\n") }
                        }
                        b(Icons.Outlined.Delete, R.string.delete_element, enabled = selected != null) { val id = selected!!; edit { it.deleteShape(current, id) }; selected = null }
                        b(Icons.Outlined.ContentCopy, R.string.duplicate_slide) { edit { current = it.duplicateSlide(current) } }
                        b(Icons.Outlined.StickyNote2, R.string.notes) { dialog = "notes" }
                        b(Icons.Outlined.DeleteSweep, R.string.delete_slide, enabled = s.slideCount > 1) { dialog = "deleteSlide" }
                    }
                }
                if (!wide) Thumbnails(s, version, current, initialRef.uri, vertical = false, onAction = { a, i -> slideAction(a, i) }) { current = it; selected = null }
            }
        },
    ) { pad ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(pad).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
            // Landscape: the slides' list goes to the side, so the slide itself can be big.
            wide = maxWidth > maxHeight && maxWidth >= 560.dp
            when {
                error != null -> ErrorBox(friendlyError(error!!)) { vm.back() }
                s == null || view == null -> CircularProgressIndicator()
                else -> Row(Modifier.fillMaxSize()) {
                    if (wide) Thumbnails(s, version, current, initialRef.uri, vertical = true, onAction = { a, i -> slideAction(a, i) }) { current = it; selected = null }
                    Box(Modifier.weight(1f).fillMaxSize()) { SlideArea(s, view, current, selected, hint, initialRef.uri, editText,
                        onSelect = { selected = it },
                        onEdit = { id, t -> selected = id; editText = id to t },
                        onMove = { id, box -> edit { it.moveShape(current, id, box) } },
                        onText = { id, t -> if (t != view.shapes.firstOrNull { it.id == id }?.paragraphs?.joinToString("\n")) edit { it.setText(current, id, t) } },
                        onEditEnd = { id, t ->
                            // A new text box left empty goes away (no empty frame left on the slide).
                            if (id == freshBox && t.isBlank()) { edit { it.deleteShape(current, id) }; selected = null }
                            freshBox = null; editText = null; editDone = null
                        },
                        setDone = { editDone = it },
                        onRotate = { id, deg -> edit { it.rotateShape(current, id, deg) } },
                        onTable = { id -> selected = id; dialog = if (view?.shapes?.firstOrNull { it.id == id }?.chart != null) "chartEdit" else "tableEdit" })
                    }
                }
            }
        }
    }

    exporting?.let { (i, n) -> io.matita.app.ui.common.BusyOverlay(stringResource(R.string.preparing_pdf_n, i, n)) }
    if (presenting && s != null) Presenter(s, initialRef.uri, current) { presenting = false }
    when (dialog) {
        "layout" -> AlertDialog(onDismissRequest = { dialog = null }, title = { Text(stringResource(R.string.add_slide)) },
            text = { Column { listOf(NewSlideLayout.TITLE_AND_CONTENT to R.string.layout_title_content, NewSlideLayout.TITLE to R.string.layout_title, NewSlideLayout.TITLE_ONLY to R.string.layout_title_only, NewSlideLayout.BLANK to R.string.layout_blank).forEach { (l, label) ->
                TextButton(onClick = { edit { current = it.addSlide(l, current) }; dialog = null }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(label), Modifier.fillMaxWidth()) }
            } } }, confirmButton = {}, dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel)) } })
        "shape" -> AlertDialog(onDismissRequest = { dialog = null }, title = { Text(stringResource(R.string.add_shape)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { listOf("rect" to R.string.shape_rect, "roundRect" to R.string.shape_round, "ellipse" to R.string.shape_ellipse,
                "triangle" to R.string.shape_triangle, "rightArrow" to R.string.shape_arrow, "star5" to R.string.shape_star, "diamond" to R.string.shape_diamond, "chevron" to R.string.shape_chevron).forEach { (g, label) ->
                TextButton(onClick = {
                    edit { ss -> val (sw, sh) = ss.size; selected = ss.addShape(current, EmuBox(sw / 3, sh / 3, sw / 3, sh / 4), g, 0x7FC4B8) }; dialog = null
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(label), Modifier.fillMaxWidth()) }
            } } }, confirmButton = {}, dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel)) } })
        "table" -> TableSizeDialog(onPick = { r, c ->
            edit { ss -> val (sw, sh) = ss.size; val h = minOf(sh / 11 * r, sh * 7 / 10); selected = ss.addTable(current, EmuBox(sw / 10, (sh - h) / 2, sw * 8 / 10, h), r, c) }
            dialog = "tableEdit"
        }, onDismiss = { if (dialog == "table") dialog = null })
        "chart" -> SlideChartDialog(null, onDone = { k, t, cats, names, vals ->
            edit { ss -> val (sw, sh) = ss.size; selected = ss.addChart(current, EmuBox(sw / 10, sh / 6, sw * 8 / 10, sh * 2 / 3), k, t, cats, names, vals) }
            dialog = null
        }, onDismiss = { dialog = null })
        "chartEdit" -> view?.shapes?.firstOrNull { it.id == selected && it.chart != null }?.let { shp ->
            SlideChartDialog(shp.chart, onDone = { k, t, cats, names, vals ->
                if (io.matita.engine.sheet.SheetChart(k, t, cats, names, vals) != shp.chart) edit { ss -> selected = ss.setChart(current, shp.id, k, t, cats, names, vals) }
                dialog = null
            }, onDismiss = { dialog = null })
        } ?: run { dialog = null }
        "tableEdit" -> view?.shapes?.firstOrNull { it.id == selected && it.table != null }?.let { t ->
            TableEditor(t.table!!, t.tableHeader, onApply = { g -> if (g != t.table) edit { it.setTable(current, t.id, g) } }, onDismiss = { dialog = null })
        } ?: run { dialog = null }
        "transition" -> s?.let { ss -> TransitionSheet(ss, current, initialRef.uri, LocalReduceMotion.current,
            onApply = { t, all -> edit { e -> if (all) for (i in 0 until e.slideCount) e.setTransition(i, t) else e.setTransition(current, t) }
                vm.say(ctx.getString(if (all) R.string.tr_applied_all else R.string.tr_applied)) },
            onDismiss = { dialog = null }) }
        "read" -> s?.let { ss -> ReadingList(ss, initialRef.uri, onPick = { current = it; selected = null }, onDismiss = { dialog = null }) }
        "bg" -> ColorDialog(onPick = { c -> edit { it.setBackground(current, c ?: 0xFFFFFF) }; dialog = null }, onDismiss = { dialog = null }, highlight = false,
            title = stringResource(R.string.slide_background), noneLabel = stringResource(R.string.white))
        "deleteSlide" -> ConfirmDialog(stringResource(R.string.delete_slide_q, current + 1), stringResource(R.string.delete_slide_body), stringResource(R.string.delete),
            onConfirm = { edit { it.deleteSlide(current) }; current = (current - 1).coerceAtLeast(0); selected = null }, onDismiss = { dialog = null })
        "notes" -> {
            // Speaker notes: what to say on this slide (shown while presenting, not on the slide).
            var notes by remember(current) { mutableStateOf(view?.notes.orEmpty()) }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text(stringResource(R.string.notes_for, current + 1)) },
                text = { OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp), placeholder = { Text(stringResource(R.string.notes_hint)) }) },
                confirmButton = { Button(onClick = { if (notes != view?.notes.orEmpty()) edit { it.setNotes(current, notes) }; dialog = null }) { Text(stringResource(R.string.save)) } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel)) } })
        }
    }
    askRecovery?.let { f ->
        AlertDialog(onDismissRequest = {}, title = { Text(stringResource(R.string.recovery_title)) },
            text = { Text(stringResource(R.string.recovery_body, io.matita.app.ui.common.relativeTime(f.lastModified()))) },
            confirmButton = { Button(onClick = { askRecovery = null; scope.launch { runCatching { load(f) }.onFailure { error = it } } }) { Text(stringResource(R.string.recover)) } },
            dismissButton = { TextButton(onClick = { askRecovery = null; Recovery.clear(ctx, initialRef.uri, "pptx"); scope.launch { runCatching { load(null) }.onFailure { error = it } } }) { Text(stringResource(R.string.discard)) } })
    }
    if (showVersions) io.matita.app.ui.common.VersionsSheet(vm, ref) { showVersions = false }
    if (askRevert) io.matita.app.ui.common.ConfirmDialog(stringResource(R.string.revert_opened_q), stringResource(R.string.revert_opened_body), stringResource(R.string.revert_opened),
        onConfirm = { scope.launch { val r = ref; if (r != null && original.restore(r)) { original.clear(); vm.say(ctx.getString(R.string.reverted)); vm.replace(io.matita.app.ui.nav.Screen.Editor(r)) } } },
        onDismiss = { askRevert = false })
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text(stringResource(R.string.unsaved_title)) },
        text = { Text(stringResource(if (original.canRestore) R.string.unsaved_body_autosaved else R.string.unsaved_body)) },
        // One under the other: with large text three buttons in a row do not fit.
        confirmButton = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                Button(onClick = { confirmLeave = false; scope.launch { if (save(false)) vm.back() } }) { Text(stringResource(R.string.save)) }
                TextButton(onClick = { confirmLeave = false; Recovery.clear(ctx, initialRef.uri, "pptx"); scope.launch { if (original.canRestore) original.restore(ref); vm.back() } }) { Text(stringResource(R.string.discard_changes)) }
                TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/**
 * The slide being edited: tap selects, a tap on the selected text (or a double tap) edits it in
 * place; dragging moves the selected element only when it starts on it; the corner handles
 * resize it; two fingers zoom and move the slide.
 */
@Composable
private fun SlideArea(
    s: SlidesSession, view: SlideView, current: Int, selected: Int?, hint: String, key: String, editText: Pair<Int, String>?,
    onSelect: (Int?) -> Unit, onEdit: (Int, String) -> Unit, onMove: (Int, EmuBox) -> Unit,
    onText: (Int, String) -> Unit, onEditEnd: (Int, String) -> Unit, setDone: ((() -> Unit)?) -> Unit,
    onRotate: (Int, Float) -> Unit = { _, _ -> }, onTable: (Int) -> Unit = {},
) {
    val (sw, sh) = s.size
    var zoom by remember(current) { mutableFloatStateOf(1f) }
    var pan by remember(current) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var drag by remember(current, selected) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var resize by remember(current, selected) { mutableStateOf<android.graphics.RectF?>(null) }
    var turning by remember(current, selected) { mutableStateOf<Float?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp).clipToBounds()
        .pointerInput(current) {
            // Two fingers: zoom in on the slide and move around it.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                while (true) {
                    val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if (ev.changes.none { it.pressed }) break
                    if (ev.changes.count { it.pressed } >= 2) {
                        zoom = (zoom * ev.calculateZoom()).coerceIn(1f, 5f)
                        pan = if (zoom <= 1.01f) androidx.compose.ui.geometry.Offset.Zero else pan + ev.calculatePan()
                        ev.changes.forEach { it.consume() }
                    }
                }
            }
        }, contentAlignment = Alignment.Center) {
        val fitW = minOf(maxWidth, maxHeight * (sw / sh.toFloat()))
        BoxWithConstraints(Modifier.width(fitW).aspectRatio(sw / sh.toFloat()).graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }) {
            val wPx = constraints.maxWidth; val hPx = constraints.maxHeight
            val sx = wPx / sw.toFloat(); val sy = hPx / sh.toFloat()
            val a11y = io.matita.app.ui.common.rememberAccessibilityOn()
            val slideLabel = stringResource(R.string.slide_x_of_y, current + 1, s.slideCount)
            Canvas(
                Modifier.fillMaxSize().border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    .semantics { contentDescription = if (a11y) slideLabel else view.shapes.flatMap { it.paragraphs }.joinToString(". ") }
                    .pointerInput(view, selected, editText) {
                        detectTapGestures(
                            onTap = { o ->
                                val hit = SlideRenderer.hit(view, sw, sh, wPx, hPx, o.x, o.y)
                                val texty = hit?.kind == ShapeKind.TEXT || hit?.kind == ShapeKind.SHAPE
                                if (editText != null) return@detectTapGestures
                                // The selected text tapped again: edit it (no double tap needed); a table opens its cells.
                                if (hit != null && hit.id == selected && (hit.table != null || hit.chart != null)) onTable(hit.id)
                                else if (hit != null && hit.id == selected && texty) onEdit(hit.id, hit.paragraphs.joinToString("\n")) else onSelect(hit?.id)
                            },
                            onDoubleTap = { o ->
                                SlideRenderer.hit(view, sw, sh, wPx, hPx, o.x, o.y)?.takeIf { it.table != null || it.chart != null }?.let { onSelect(it.id); onTable(it.id); return@detectTapGestures }
                                SlideRenderer.hit(view, sw, sh, wPx, hPx, o.x, o.y)?.takeIf { it.kind == ShapeKind.TEXT || it.kind == ShapeKind.SHAPE }
                                    ?.let { onEdit(it.id, it.paragraphs.joinToString("\n")) }
                            },
                        )
                    }
                    .pointerInput(view, selected) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val shp = view.shapes.firstOrNull { it.id == selected } ?: return@awaitEachGesture
                            val b = shp.box ?: return@awaitEachGesture
                            val handle = SlideRenderer.handleAt(shp, sw, sh, wPx, hPx, down.position.x, down.position.y, 28.dp.toPx())
                            // A drag that starts outside the selected element does not move it.
                            if (handle < 0 && SlideRenderer.hit(view, sw, sh, wPx, hPx, down.position.x, down.position.y)?.id != selected) return@awaitEachGesture
                            val start = android.graphics.RectF(b.x * sx, b.y * sy, (b.x + b.w) * sx, (b.y + b.h) * sy)
                            var total = androidx.compose.ui.geometry.Offset.Zero
                            var moving = false
                            val min = 24.dp.toPx()
                            while (true) {
                                val ev = awaitPointerEvent()
                                if (ev.changes.count { it.pressed } >= 2 || ev.changes.any { it.isConsumed && it.id != down.id }) { drag = androidx.compose.ui.geometry.Offset.Zero; resize = null; return@awaitEachGesture }
                                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                total += c.positionChange()
                                if (!moving && total.getDistance() > viewConfiguration.touchSlop) moving = true
                                if (!moving) continue
                                c.consume()
                                if (handle == 4) {
                                    // Turning: the angle from the centre to the finger, settling on 15° steps when close.
                                    val cx = start.centerX(); val cy = start.centerY()
                                    val p = c.position
                                    var deg = Math.toDegrees(kotlin.math.atan2((p.y - cy).toDouble(), (p.x - cx).toDouble())).toFloat() + 90f
                                    deg = ((deg % 360f) + 360f) % 360f
                                    val snapped = Math.round(deg / 15f) * 15f
                                    if (kotlin.math.abs(deg - snapped) < 4f) deg = snapped % 360f
                                    turning = deg
                                } else if (handle >= 0) {
                                    // A turned shape is resized along its own sides.
                                    val t = if (shp.rotation != 0f) {
                                        val a = Math.toRadians(-shp.rotation.toDouble())
                                        androidx.compose.ui.geometry.Offset((total.x * Math.cos(a) - total.y * Math.sin(a)).toFloat(), (total.x * Math.sin(a) + total.y * Math.cos(a)).toFloat())
                                    } else total
                                    val r = android.graphics.RectF(start)
                                    when (handle) {
                                        0 -> { r.left = minOf(start.left + t.x, r.right - min); r.top = minOf(start.top + t.y, r.bottom - min) }
                                        1 -> { r.right = maxOf(start.right + t.x, r.left + min); r.top = minOf(start.top + t.y, r.bottom - min) }
                                        2 -> { r.left = minOf(start.left + t.x, r.right - min); r.bottom = maxOf(start.bottom + t.y, r.top + min) }
                                        else -> { r.right = maxOf(start.right + t.x, r.left + min); r.bottom = maxOf(start.bottom + t.y, r.top + min) }
                                    }
                                    // Pictures keep their proportions.
                                    if (shp.kind == ShapeKind.PICTURE && start.width() > 0) {
                                        val k = start.height() / start.width(); val hNew = r.width() * k
                                        if (handle <= 1) r.top = r.bottom - hNew else r.bottom = r.top + hNew
                                    }
                                    resize = r
                                } else drag = total
                            }
                            val r = resize
                            val turned = turning
                            if (moving && turned != null) onRotate(shp.id, turned)
                            else if (moving) {
                                if (r != null) onMove(shp.id, EmuBox((r.left / sx).toLong(), (r.top / sy).toLong(), (r.width() / sx).toLong(), (r.height() / sy).toLong()))
                                else onMove(shp.id, b.copy(x = b.x + (total.x / sx).toLong(), y = b.y + (total.y / sy).toLong()))
                            }
                            drag = androidx.compose.ui.geometry.Offset.Zero; resize = null; turning = null
                        }
                    },
            ) {
                SlideRenderer.draw(drawContext.canvas.nativeCanvas, view, sw, sh, size.width.toInt(), size.height.toInt(), selected, editing = true, hint = hint,
                    key = key, dragId = selected, dragDx = drag.x, dragDy = drag.y, resizeId = if (resize != null) selected else null, resizeBox = resize,
                    rotateId = if (turning != null) selected else null, rotateDeg = turning ?: 0f)
            }
            // The turn handle sits above the shape, often outside the slide: it gets its own touch area there.
            view.shapes.firstOrNull { it.id == selected }?.takeIf { it.table == null && editText == null }?.let { shp ->
                val b = shp.box ?: return@let
                val dens = LocalDensity.current
                val half = with(dens) { 24.dp.toPx() }
                val cx = (b.x + b.w / 2f) * sx; val cy = (b.y + b.h / 2f) * sy
                val up = (b.h / 2f) * sy + with(dens) { SlideRenderer.ROT_HANDLE_DP.dp.toPx() }
                val a = Math.toRadians(shp.rotation.toDouble())
                val hx = (cx + up * Math.sin(a)).toFloat(); val hy = (cy - up * Math.cos(a)).toFloat()
                Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((hx - half).toInt(), (hy - half).toInt()) }.size(48.dp)
                    .clearAndSetSemantics { }
                    .pointerInput(shp.id, shp.rotation, b) {
                        fun angle(p: androidx.compose.ui.geometry.Offset): Float {
                            val px = p.x + hx - half; val py = p.y + hy - half
                            var deg = Math.toDegrees(kotlin.math.atan2((py - cy).toDouble(), (px - cx).toDouble())).toFloat() + 90f
                            deg = ((deg % 360f) + 360f) % 360f
                            val snapped = Math.round(deg / 15f) * 15f
                            return if (kotlin.math.abs(deg - snapped) < 4f) snapped % 360f else deg
                        }
                        detectDragGestures(
                            onDragStart = { turning = angle(it) },
                            onDragEnd = { turning?.let { onRotate(shp.id, it) }; turning = null },
                            onDragCancel = { turning = null },
                        ) { ch, _ -> ch.consume(); turning = angle(ch.position) }
                    })
            }
            // TalkBack: each element is its own item ("Title: Hello, selected") with actions that
            // replace dragging (move a little, bigger, smaller, edit its text).
            if (a11y && editText == null) {
                val dens = LocalDensity.current
                val lblPicture = stringResource(R.string.add_image); val lblShape = stringResource(R.string.add_shape)
                val lblTable = stringResource(R.string.insert_table); val lblChart = stringResource(R.string.chart_box)
                val aLeft = stringResource(R.string.move_shape_left); val aRight = stringResource(R.string.move_shape_right)
                val aUp = stringResource(R.string.move_shape_up); val aDown = stringResource(R.string.move_shape_down)
                val aBig = stringResource(R.string.larger); val aSmall = stringResource(R.string.smaller); val aEdit = stringResource(R.string.edit_text)
                val aSelect = stringResource(R.string.select); val aSelected = stringResource(R.string.state_selected)
                view.shapes.forEach { shp ->
                    val b = shp.box ?: return@forEach
                    val text = shp.paragraphs.joinToString(" ").trim()
                    val kind = when { shp.kind == ShapeKind.PICTURE -> lblPicture; shp.table != null -> lblTable; shp.objectKind != null -> lblChart; text.isNotEmpty() -> null; else -> lblShape }
                    val texty = shp.kind == ShapeKind.TEXT || shp.kind == ShapeKind.SHAPE
                    fun moved(dx: Long, dy: Long) = onMove(shp.id, b.copy(x = (b.x + dx).coerceIn(0, sw - b.w.coerceAtMost(sw)), y = (b.y + dy).coerceIn(0, sh - b.h.coerceAtMost(sh))))
                    fun scaled(k: Double) { val w = (b.w * k).toLong(); val h = (b.h * k).toLong(); onMove(shp.id, b.copy(x = b.x - (w - b.w) / 2, y = b.y - (h - b.h) / 2, w = w, h = h)) }
                    val stepX = sw / 50; val stepY = sh / 50
                    Box(Modifier
                        .offset { androidx.compose.ui.unit.IntOffset((b.x * sx).toInt(), (b.y * sy).toInt()) }
                        .size(with(dens) { (b.w * sx).coerceAtLeast(1f).toDp() }, with(dens) { (b.h * sy).coerceAtLeast(1f).toDp() })
                        .semantics {
                            contentDescription = listOfNotNull(kind, text.takeIf { it.isNotEmpty() }).joinToString(": ")
                            if (shp.id == selected) stateDescription = aSelected
                            onClick(aSelect) { onSelect(shp.id); true }
                            customActions = buildList {
                                if (texty) add(androidx.compose.ui.semantics.CustomAccessibilityAction(aEdit) { onEdit(shp.id, shp.paragraphs.joinToString("\n")); true })
                                add(androidx.compose.ui.semantics.CustomAccessibilityAction(aLeft) { moved(-stepX, 0); true })
                                add(androidx.compose.ui.semantics.CustomAccessibilityAction(aRight) { moved(stepX, 0); true })
                                add(androidx.compose.ui.semantics.CustomAccessibilityAction(aUp) { moved(0, -stepY); true })
                                add(androidx.compose.ui.semantics.CustomAccessibilityAction(aDown) { moved(0, stepY); true })
                                add(androidx.compose.ui.semantics.CustomAccessibilityAction(aBig) { scaled(1.1); true })
                                add(androidx.compose.ui.semantics.CustomAccessibilityAction(aSmall) { scaled(1 / 1.1); true })
                            }
                        })
                }
            }
            editText?.let { (id, text) -> view.shapes.firstOrNull { it.id == id }?.let { shp -> InPlaceText(shp, text, sx, sy, onText, onEditEnd, setDone) } }
        }
        if (zoom > 1.01f) androidx.compose.material3.FilledTonalButton(onClick = { zoom = 1f; pan = androidx.compose.ui.geometry.Offset.Zero },
            modifier = Modifier.align(Alignment.TopEnd)) { Text(stringResource(R.string.fit_slide)) }
    }
}

/** The text of a shape typed right on the slide, in its own size, colour and alignment. */
@Composable
private fun InPlaceText(shp: io.matita.engine.slides.SlideShape, initial: String, sx: Float, sy: Float,
                        onText: (Int, String) -> Unit, onEnd: (Int, String) -> Unit, setDone: ((() -> Unit)?) -> Unit) {
    val b = shp.box ?: return
    var value by remember(shp.id) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial, androidx.compose.ui.text.TextRange(initial.length))) }
    val density = LocalDensity.current
    val look = shp.looks.firstOrNull()
    val px = (look?.sizePt ?: shp.fontSizePt ?: if (shp.isTitle) 40f else 18f) * 12700f * sx
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(shp.id) { focus.requestFocus() }
    fun finish() { onText(shp.id, value.text); onEnd(shp.id, value.text) }
    androidx.compose.runtime.DisposableEffect(shp.id) { setDone { finish() }; onDispose { setDone(null) } }
    BackHandler { finish() }
    // Readable even when the slide is small (landscape with the keyboard open): at least 16 sp,
    // and then the field grows beyond the shape instead of squeezing the words.
    val small = with(density) { px.toSp().value } < 16f
    androidx.compose.foundation.text.BasicTextField(value, { value = it },
        Modifier.offset { androidx.compose.ui.unit.IntOffset((b.x * sx).toInt(), (b.y * sy).toInt()) }
            .then(if (small) Modifier.widthIn(min = with(density) { (b.w * sx).toDp() }, max = 640.dp).heightIn(min = 48.dp)
                  else Modifier.size(with(density) { (b.w * sx).toDp() }, with(density) { (b.h * sy).toDp().coerceAtLeast(48.dp) }))
            .background(Color.White.copy(alpha = 0.94f)).border(2.dp, MaterialTheme.colorScheme.primary).padding(4.dp).focusRequester(focus),
        textStyle = androidx.compose.ui.text.TextStyle(
            fontSize = if (small) androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp) else with(density) { px.toSp() },
            color = look?.color?.let { Color(0xFF000000.toInt() or it) }?.takeIf { it.luminance() < 0.85f } ?: Color(0xFF1B1D1B),
            textAlign = when (look?.align) { 1 -> androidx.compose.ui.text.style.TextAlign.Center; 2 -> androidx.compose.ui.text.style.TextAlign.End; else -> androidx.compose.ui.text.style.TextAlign.Start },
            fontWeight = if (look?.bold == true) androidx.compose.ui.text.font.FontWeight.Bold else null,
            fontStyle = if (look?.italic == true) androidx.compose.ui.text.font.FontStyle.Italic else null,
        ),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary))
}

/** Format of the text being typed: size, bold, italic, colour, alignment; «Listo» ends editing. */
@Composable
private fun TextFormatBar(look: io.matita.engine.slides.ParaLook?, onStyle: (Float?, Boolean?, Boolean?, Int?, Int?) -> Unit, onDone: () -> Unit) {
    var colors by remember { mutableStateOf(false) }
    val size = look?.sizePt ?: 18f
    io.matita.app.ui.common.FloatingBar(Modifier.imePadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable fun t(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, on: Boolean = false, click: () -> Unit) =
                io.matita.app.ui.editor.text.ToolbarButton(icon, stringResource(label), false, on, click)
            t(Icons.Outlined.TextDecrease, R.string.smaller) { onStyle((size - 2).coerceAtLeast(6f), null, null, null, null) }
            Text(if (size % 1f == 0f) size.toInt().toString() else size.toString(), style = MaterialTheme.typography.labelLarge)
            t(Icons.Outlined.TextIncrease, R.string.larger) { onStyle((size + 2).coerceAtMost(200f), null, null, null, null) }
            t(Icons.Outlined.FormatBold, R.string.bold, look?.bold == true) { onStyle(null, !(look?.bold ?: false), null, null, null) }
            t(Icons.Outlined.FormatItalic, R.string.italic, look?.italic == true) { onStyle(null, null, !(look?.italic ?: false), null, null) }
            t(Icons.Outlined.FormatColorText, R.string.text_color) { colors = true }
            t(Icons.AutoMirrored.Outlined.FormatAlignLeft, R.string.align_left, (look?.align ?: 0) == 0) { onStyle(null, null, null, null, 0) }
            t(Icons.Outlined.FormatAlignCenter, R.string.align_center, look?.align == 1) { onStyle(null, null, null, null, 1) }
            t(Icons.AutoMirrored.Outlined.FormatAlignRight, R.string.align_right, look?.align == 2) { onStyle(null, null, null, null, 2) }
            Spacer(Modifier.size(8.dp))
            Button(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.done)) }
        }
    }
    if (colors) ColorDialog(onPick = { c -> colors = false; if (c != null) onStyle(null, null, null, c, null) }, onDismiss = { colors = false }, highlight = false)
}

/**
 * The slides' list (a row, or a column in landscape). Tap opens a slide; press and drag moves
 * it; press and hold without moving opens its menu (duplicate, hide, move, delete).
 */
@Composable
private fun Thumbnails(s: SlidesSession, version: Int, current: Int, key: String, vertical: Boolean, onAction: (String, Int) -> Unit, onPick: (Int) -> Unit) {
    // Slides already read stay at hand (the last few dozen): scrolling back and forth through a long
    // presentation does not read them from the file again. Any change starts afresh.
    val read = remember(s, version) { android.util.LruCache<Int, io.matita.engine.slides.SlideView>(48) }
    val ctx0 = androidx.compose.ui.platform.LocalContext.current
    val (sw, sh) = s.size
    val n = s.slageCountSafe()
    var menuFor by remember { mutableStateOf<Int?>(null) }
    var dragging by remember { mutableStateOf<Int?>(null) }
    var dragOff by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val thumbW = if (vertical) 120.dp else 96.dp
    val stepPx = with(density) { (if (vertical) thumbW / (sw / sh.toFloat()) + 26.dp else thumbW + 8.dp).toPx() }
    val item: @Composable (Int) -> Unit = { i ->
        val v = remember(i, version) { read.get(i) ?: runCatching { s.slide(i) }.getOrNull()?.also { read.put(i, it) } }
        Box {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier
                .graphicsLayer {
                    if (dragging == i) { if (vertical) translationY = dragOff else translationX = dragOff; scaleX = 1.06f; scaleY = 1.06f; shadowElevation = 12f }
                }
                // Inside the click: a long press (with or without a drag) is handled here first.
                // TalkBack: "Slide 3 of 12, selected" (the number alone said little).
                .semantics(mergeDescendants = true) {
                    contentDescription = ctx0.getString(R.string.slide_x_of_y, i + 1, n) + if (v?.hidden == true) ", " + ctx0.getString(R.string.hidden) else ""
                    if (i == current) stateDescription = ctx0.getString(R.string.state_selected)
                }
                .clickable(onClickLabel = stringResource(R.string.open_slide, i + 1)) { onPick(i) }
                .pointerInput(i, n) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { dragging = i; dragOff = 0f },
                        onDrag = { c, a -> c.consume(); dragOff += if (vertical) a.y else a.x },
                        onDragEnd = {
                            val to = (i + kotlin.math.round(dragOff / stepPx).toInt()).coerceIn(0, n - 1)
                            dragging = null; dragOff = 0f
                            if (to != i) onAction("move:$to", i) else menuFor = i
                        },
                        onDragCancel = { dragging = null; dragOff = 0f },
                    )
                }) {
                Canvas(Modifier.width(thumbW).aspectRatio(sw / sh.toFloat())
                    .border(if (i == current) 3.dp else 1.dp, if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                    .alpha(if (v?.hidden == true) 0.4f else 1f)) {
                    v?.let { SlideRenderer.draw(drawContext.canvas.nativeCanvas, it, sw, sh, size.width.toInt(), size.height.toInt(), key = key) }
                }
                Text(if (v?.hidden == true) "${i + 1} · ${stringResource(R.string.hidden)}" else "${i + 1}", style = MaterialTheme.typography.labelSmall)
            }
            DropdownMenu(menuFor == i, { menuFor = null }) {
                @Composable fun mi(label: Int, enabled: Boolean = true, a: () -> Unit) = DropdownMenuItem(text = { Text(stringResource(label)) }, enabled = enabled, onClick = { menuFor = null; a() })
                mi(R.string.duplicate_slide) { onAction("duplicate", i) }
                mi(if (v?.hidden == true) R.string.show_slide else R.string.hide_slide) { onAction("hide", i) }
                mi(if (vertical) R.string.move_up else R.string.move_left, i > 0) { onAction("move:${i - 1}", i) }
                mi(if (vertical) R.string.move_down else R.string.move_right, i < n - 1) { onAction("move:${i + 1}", i) }
                mi(R.string.delete_slide, n > 1) { onAction("delete", i) }
            }
        }
    }
    if (vertical) androidx.compose.foundation.lazy.LazyColumn(Modifier.width(144.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        items(n, key = { "$it-$version" }) { item(it) }
    } else LazyRow(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(n, key = { "$it-$version" }) { item(it) }
    }
}

private fun SlidesSession.slageCountSafe() = runCatching { slideCount }.getOrDefault(0)

/** A plain view that draws one slide: used on an external screen (projector, TV, cast display). */
private class SlideCanvasView(context: android.content.Context, val s: SlidesSession, val key: String) : android.view.View(context) {
    var index = 0; set(v) { field = v; view = runCatching { s.slide(v) }.getOrNull(); invalidate() }
    var black = false; set(v) { field = v; invalidate() }
    var ended = false; set(v) { field = v; invalidate() }
    private var view: SlideView? = null
    override fun onDraw(c: android.graphics.Canvas) {
        c.drawColor(android.graphics.Color.BLACK)
        val v = view ?: return
        if (black || ended) return
        val (sw, sh) = s.size
        val k = minOf(width / sw.toFloat(), height / sh.toFloat())
        val w = (sw * k).toInt(); val h = (sh * k).toInt()
        c.save(); c.translate((width - w) / 2f, (height - h) / 2f)
        SlideRenderer.draw(c, v, sw, sh, w, h, key = key)
        c.restore()
    }
}

/**
 * Full-screen slideshow: tap the right half (or swipe, or a remote's / keyboard's next key)
 * for the next slide, the left half for the previous one. Hidden slides are skipped. The
 * presenter view shows the notes, the time and the next slide; with an external screen
 * connected, the slides go there and the phone keeps the presenter view.
 */
@Composable
private fun Presenter(s: SlidesSession, key: String, start: Int, onExit: () -> Unit) {
    val order = remember { (0 until s.slideCount).filter { !s.isHidden(it) }.ifEmpty { (0 until s.slideCount).toList() } }
    var pos by remember { mutableIntStateOf(order.indexOfFirst { it >= start }.coerceAtLeast(0)) }
    val transitions = remember { order.associateWith { s.transition(it) } }
    var ended by remember { mutableStateOf(false) }
    var black by remember { mutableStateOf(false) }
    val (sw, sh) = s.size
    val reduce = LocalReduceMotion.current
    val view = LocalView.current
    val ctx = LocalContext.current
    val startedAt = remember { System.currentTimeMillis() }
    var now by remember { mutableStateOf(startedAt) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    // An external screen (projector, TV): the slides go there, the phone shows the presenter view.
    val external = remember {
        val dm = ctx.getSystemService(android.content.Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        dm.getDisplays(android.hardware.display.DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()?.let { d ->
            val canvas = SlideCanvasView(ctx, s, key)
            runCatching { android.app.Presentation(ctx, d).apply { setContentView(canvas); show() } }.getOrNull()?.let { it to canvas }
        }
    }
    var presenterView by remember { mutableStateOf(external != null) }
    LaunchedEffect(pos, ended, black) { external?.second?.let { it.index = order[pos]; it.ended = ended; it.black = black } }
    androidx.compose.runtime.DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false; external?.first?.dismiss() } }
    fun next() { if (ended) onExit() else if (pos < order.size - 1) pos++ else ended = true }
    fun prev() { if (ended) ended = false else if (pos > 0) pos-- }
    var dragX by remember { mutableFloatStateOf(0f) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    Dialog(onDismissRequest = onExit, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Real full screen: the status and navigation bars hide (a swipe from the edge shows them).
        val dv = LocalView.current
        LaunchedEffect(Unit) {
            (dv.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
                // Over the camera cut-out too, or the editor shows through a strip at the top.
                if (android.os.Build.VERSION.SDK_INT >= 28) w.attributes = w.attributes.apply {
                    layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
                androidx.core.view.WindowCompat.getInsetsController(w, dv).apply {
                    hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
            focus.requestFocus()
        }
        Box(Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(focus).focusable()
            .onKeyEvent { e ->
                // Presentation remotes and keyboards: next / previous / black screen / end.
                if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionRight, Key.DirectionDown, Key.PageDown, Key.Spacebar, Key.Enter, Key.N, Key.MediaNext -> { next(); true }
                    Key.DirectionLeft, Key.DirectionUp, Key.PageUp, Key.Backspace, Key.P, Key.MediaPrevious -> { prev(); true }
                    Key.B, Key.Period -> { black = !black; true }
                    Key.Escape -> { onExit(); true }
                    else -> false
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { o -> if (black) black = false else if (o.x > size.width / 2) next() else prev() }
            }
            .pointerInput(Unit) {
                val swipe = 48.dp.toPx()
                detectDragGestures(onDragEnd = { if (dragX < -swipe) next() else if (dragX > swipe) prev(); dragX = 0f }) { _, a -> dragX += a.x }
            },
            contentAlignment = Alignment.Center,
        ) {
            when {
                ended -> Text(stringResource(R.string.presentation_end), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.titleMedium)
                black -> {}
                presenterView -> PresenterView(s, key, order, pos, now - startedAt, sw, sh)
                // Each slide comes in with its own transition (back: the one being left, mirrored).
                else -> androidx.compose.animation.AnimatedContent(pos, transitionSpec = {
                    val fwd = targetState > initialState
                    slideTransitionSpec(transitions[order[if (fwd) targetState else initialState]] ?: io.matita.engine.slides.SlideTransition.NONE, fwd, reduce)
                }, label = "slide") { p -> val idx = order[p]
                    val v = remember(idx) { s.slide(idx) }
                    Canvas(Modifier.fillMaxSize().background(Color.Black).semantics { contentDescription = v.shapes.flatMap { it.paragraphs }.joinToString(". ") }) {
                        val k = minOf(size.width / sw, size.height / sh)
                        val w = sw * k; val h = sh * k
                        drawContext.canvas.nativeCanvas.apply {
                            save(); translate((size.width - w) / 2f, (size.height - h) / 2f)
                            SlideRenderer.draw(this, v, sw, sh, w.toInt(), h.toInt(), key = key)
                            restore()
                        }
                    }
                }
            }
            if (!ended) Text("${pos + 1} / ${order.size}", color = Color.White.copy(alpha = 0.7f), modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp))
            Row(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                IconButton(onClick = { presenterView = !presenterView }) {
                    Icon(Icons.Outlined.StickyNote2, stringResource(if (presenterView) R.string.audience_view else R.string.presenter_view), tint = Color.White.copy(alpha = if (presenterView) 1f else 0.7f))
                }
                IconButton(onClick = onExit) { Icon(Icons.Outlined.Close, stringResource(R.string.end_presentation), tint = Color.White) }
            }
        }
    }
}

/** What the presenter sees: this slide, the next one, the notes and the time. */
@Composable
private fun PresenterView(s: SlidesSession, key: String, order: List<Int>, pos: Int, elapsed: Long, sw: Long, sh: Long) {
    val idx = order[pos]
    val v = remember(idx) { s.slide(idx) }
    val next = remember(pos) { order.getOrNull(pos + 1)?.let { runCatching { s.slide(it) }.getOrNull() } }
    val time = "%d:%02d".format(elapsed / 60000, elapsed / 1000 % 60)
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
        val wideScreen = maxWidth > maxHeight
        @Composable fun slide(m: Modifier, sv: SlideView) = Canvas(m.aspectRatio(sw / sh.toFloat())) {
            SlideRenderer.draw(drawContext.canvas.nativeCanvas, sv, sw, sh, size.width.toInt(), size.height.toInt(), key = key)
        }
        @Composable fun side(m: Modifier) = Column(m, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(time, color = Color.White, style = MaterialTheme.typography.headlineMedium)
            if (next != null) { Text(stringResource(R.string.next_slide), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelLarge); slide(Modifier.fillMaxWidth(0.8f), next) }
            Text(v.notes.ifBlank { stringResource(R.string.notes_empty) }, color = Color.White, style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.verticalScroll(rememberScrollState()))
        }
        if (wideScreen) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            slide(Modifier.weight(1.4f), v)
            side(Modifier.weight(1f).fillMaxHeight())
        } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            slide(Modifier.fillMaxWidth(), v)
            side(Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/**
 * Re-encodes a picked image (removing EXIF location data): upright as the camera saw it, at most
 * 1920 px on its long side, JPEG for photos (PNG only when it has transparency). Returns the
 * bytes, whether they are PNG, and the size.
 */
private fun normalizeImage(bytes: ByteArray): NormalImage {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 1920) sample *= 2
    var bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        ?: error("Unreadable image")
    val turn = runCatching { androidx.exifinterface.media.ExifInterface(java.io.ByteArrayInputStream(bytes)).rotationDegrees }.getOrDefault(0)
    if (turn != 0) bmp = android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(turn.toFloat()) }, true)
    val scale = minOf(1f, 1920f / maxOf(bmp.width, bmp.height))
    if (scale < 1f) bmp = android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
    val png = bmp.hasAlpha()
    val out = java.io.ByteArrayOutputStream().also { bmp.compress(if (png) android.graphics.Bitmap.CompressFormat.PNG else android.graphics.Bitmap.CompressFormat.JPEG, if (png) 100 else 85, it) }.toByteArray()
    return NormalImage(out, png, bmp.width, bmp.height).also { bmp.recycle() }
}

private class NormalImage(val bytes: ByteArray, val png: Boolean, val w: Int, val h: Int)
