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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

    val original = remember { io.matita.app.ui.editor.OriginalCopy(ctx, vm.io, initialRef.uri) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { original.clear() } }
    var askRevert by remember { mutableStateOf(false) }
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
                .onSuccess { (png, w, h) ->
                    edit { ss2 ->
                        val (sw, sh) = ss2.size
                        val boxW = sw / 2; val boxH = (boxW * h / w.toDouble()).toLong().coerceAtMost(sh * 3 / 4)
                        selected = ss2.addPicture(current, png, true, EmuBox((sw - boxW) / 2, (sh - boxH) / 2, boxW, boxH))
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

    var confirmLeave by remember { mutableStateOf(false) }
    BackHandler(enabled = state == SaveState.DIRTY && !presenting) { confirmLeave = true }
    var menu by remember { mutableStateOf(false) }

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
                    IconButton(onClick = { undo() }, enabled = undoStack.isNotEmpty() && version >= 0) { Icon(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.undo)) }
                    IconButton(onClick = { redo() }, enabled = redoStack.isNotEmpty() && version >= 0) { Icon(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.redo)) }
                    IconButton(onClick = { presenting = true }, enabled = s != null) { Icon(Icons.Outlined.PlayArrow, stringResource(R.string.present)) }
                    IconButton(onClick = { scope.launch { save(false) } }, enabled = s != null && state != SaveState.SAVING) { Icon(Icons.Outlined.Save, stringResource(R.string.save)) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.notes)) }, onClick = { menu = false; dialog = "notes" })
                            if (original.canRestore) DropdownMenuItem(text = { Text(stringResource(R.string.revert_opened)) }, onClick = { menu = false; askRevert = true })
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
            if (s != null) Column(Modifier.navigationBarsPadding()) {
                Surface(tonalElevation = 3.dp) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        @Composable fun b(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, enabled: Boolean = true, onClick: () -> Unit) =
                            Box(Modifier.alpha(if (enabled) 1f else 0.38f)) {
                                io.matita.app.ui.editor.text.ToolbarButton(icon, stringResource(label), simple) { if (enabled) onClick() }
                            }
                        b(Icons.Outlined.Add, R.string.add_slide) { dialog = "layout" }
                        b(Icons.Outlined.TextFields, R.string.add_text) {
                            edit { ss -> val (sw, sh) = ss.size; selected = ss.addTextBox(current, EmuBox(sw / 6, sh * 2 / 5, sw * 2 / 3, sh / 6), "") }
                            selected?.let { editText = it to "" }
                        }
                        b(Icons.Outlined.Interests, R.string.add_shape) { dialog = "shape" }
                        b(Icons.Outlined.Image, R.string.add_image) { pickImage.launch("image/*") }
                        b(Icons.Outlined.FormatColorFill, R.string.background) { dialog = "bg" }
                        b(Icons.Outlined.Edit, R.string.edit_text, enabled = selected != null && view?.shapes?.firstOrNull { it.id == selected }?.kind.let { it == ShapeKind.TEXT || it == ShapeKind.SHAPE }) {
                            view?.shapes?.firstOrNull { it.id == selected }?.let { editText = it.id to it.paragraphs.joinToString("\n") }
                        }
                        b(Icons.Outlined.Delete, R.string.delete_element, enabled = selected != null) { val id = selected!!; edit { it.deleteShape(current, id) }; selected = null }
                        b(Icons.Outlined.ContentCopy, R.string.duplicate_slide) { edit { current = it.duplicateSlide(current) } }
                        b(Icons.AutoMirrored.Outlined.ArrowBack, R.string.move_left, enabled = current > 0) { edit { it.moveSlide(current, current - 1) }; current-- }
                        b(Icons.AutoMirrored.Outlined.ArrowForward, R.string.move_right, enabled = current < s.slideCount - 1) { edit { it.moveSlide(current, current + 1) }; current++ }
                        b(Icons.Outlined.Close, R.string.delete_slide, enabled = s.slideCount > 1) { dialog = "deleteSlide" }
                    }
                }
                Thumbnails(s, version, current, initialRef.uri) { current = it; selected = null }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
            when {
                error != null -> ErrorBox(friendlyError(error!!)) { vm.back() }
                s == null || view == null -> CircularProgressIndicator()
                else -> {
                    val (sw, sh) = s.size
                    var drag by remember(current, selected) { mutableStateOf(0f to 0f) }
                    // Fit the slide inside the available area in both orientations.
                    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                    val fitW = minOf(maxWidth, maxHeight * (sw / sh.toFloat()))
                    BoxWithConstraints(Modifier.width(fitW).aspectRatio(sw / sh.toFloat())) {
                        val wPx = constraints.maxWidth; val hPx = constraints.maxHeight
                        Canvas(
                            Modifier.fillMaxSize().border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                .semantics { contentDescription = view.shapes.flatMap { it.paragraphs }.joinToString(". ") }
                                .pointerInput(view) {
                                    detectTapGestures(
                                        onTap = { o -> selected = SlideRenderer.hit(view, sw, sh, wPx, hPx, o.x, o.y)?.id },
                                        onDoubleTap = { o ->
                                            SlideRenderer.hit(view, sw, sh, wPx, hPx, o.x, o.y)?.takeIf { it.kind == ShapeKind.TEXT || it.kind == ShapeKind.SHAPE }
                                                ?.let { selected = it.id; editText = it.id to it.paragraphs.joinToString("\n") }
                                        },
                                    )
                                }
                                .pointerInput(view, selected) {
                                    detectDragGestures(
                                        onDrag = { change, amount -> if (selected != null) { change.consume(); drag = (drag.first + amount.x) to (drag.second + amount.y) } },
                                        onDragEnd = {
                                            val sh0 = view.shapes.firstOrNull { it.id == selected }?.box
                                            if (sh0 != null && (drag.first != 0f || drag.second != 0f)) {
                                                val dx = (drag.first * sw / wPx).toLong(); val dy = (drag.second * sh / hPx).toLong()
                                                val id = selected!!
                                                edit { it.moveShape(current, id, sh0.copy(x = sh0.x + dx, y = sh0.y + dy)) }
                                            }
                                            drag = 0f to 0f
                                        },
                                    )
                                },
                        ) {
                            SlideRenderer.draw(drawContext.canvas.nativeCanvas, view, sw, sh, size.width.toInt(), size.height.toInt(), selected, editing = true, hint = hint,
                                key = initialRef.uri, dragId = selected, dragDx = drag.first, dragDy = drag.second)
                        }
                    }
                    }
                }
            }
        }
    }

    exporting?.let { (i, n) -> io.matita.app.ui.common.BusyOverlay(stringResource(R.string.preparing_pdf_n, i, n)) }
    if (presenting && s != null) Presenter(s, initialRef.uri, current) { presenting = false }
    editText?.let { (id, text) ->
        var value by remember(id) { mutableStateOf(text) }
        AlertDialog(onDismissRequest = { editText = null }, title = { Text(stringResource(R.string.edit_text)) },
            text = { OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp), label = { Text(stringResource(R.string.one_line_per_paragraph)) }) },
            // Nothing changed: leave the shape exactly as it is (rewriting it could lose formatting).
            confirmButton = { Button(onClick = { if (value != text) edit { it.setText(current, id, value) }; editText = null }) { Text(stringResource(R.string.apply)) } },
            dismissButton = { TextButton(onClick = { editText = null }) { Text(stringResource(R.string.cancel)) } })
    }
    when (dialog) {
        "layout" -> AlertDialog(onDismissRequest = { dialog = null }, title = { Text(stringResource(R.string.add_slide)) },
            text = { Column { listOf(NewSlideLayout.TITLE_AND_CONTENT to R.string.layout_title_content, NewSlideLayout.TITLE to R.string.layout_title, NewSlideLayout.TITLE_ONLY to R.string.layout_title_only, NewSlideLayout.BLANK to R.string.layout_blank).forEach { (l, label) ->
                TextButton(onClick = { edit { current = it.addSlide(l, current) }; dialog = null }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(label), Modifier.fillMaxWidth()) }
            } } }, confirmButton = {}, dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel)) } })
        "shape" -> AlertDialog(onDismissRequest = { dialog = null }, title = { Text(stringResource(R.string.add_shape)) },
            text = { Column { listOf("rect" to R.string.shape_rect, "roundRect" to R.string.shape_round, "ellipse" to R.string.shape_ellipse).forEach { (g, label) ->
                TextButton(onClick = {
                    edit { ss -> val (sw, sh) = ss.size; selected = ss.addShape(current, EmuBox(sw / 3, sh / 3, sw / 3, sh / 4), g, 0x7FC4B8) }; dialog = null
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(label), Modifier.fillMaxWidth()) }
            } } }, confirmButton = {}, dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel)) } })
        "bg" -> ColorDialog(onPick = { c -> edit { it.setBackground(current, c ?: 0xFFFFFF) }; dialog = null }, onDismiss = { dialog = null }, highlight = false)
        "deleteSlide" -> ConfirmDialog(stringResource(R.string.delete_slide_q, current + 1), stringResource(R.string.delete_slide_body), stringResource(R.string.delete),
            onConfirm = { edit { it.deleteSlide(current) }; current = (current - 1).coerceAtLeast(0); selected = null }, onDismiss = { dialog = null })
        "notes" -> AlertDialog(onDismissRequest = { dialog = null }, title = { Text(stringResource(R.string.notes)) },
            text = { Text(view?.notes?.ifBlank { null } ?: stringResource(R.string.notes_empty)) },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.close)) } })
    }
    askRecovery?.let { f ->
        AlertDialog(onDismissRequest = {}, title = { Text(stringResource(R.string.recovery_title)) },
            text = { Text(stringResource(R.string.recovery_body, io.matita.app.ui.common.relativeTime(f.lastModified()))) },
            confirmButton = { Button(onClick = { askRecovery = null; scope.launch { runCatching { load(f) }.onFailure { error = it } } }) { Text(stringResource(R.string.recover)) } },
            dismissButton = { TextButton(onClick = { askRecovery = null; Recovery.clear(ctx, initialRef.uri, "pptx"); scope.launch { runCatching { load(null) }.onFailure { error = it } } }) { Text(stringResource(R.string.discard)) } })
    }
    if (askRevert) io.matita.app.ui.common.ConfirmDialog(stringResource(R.string.revert_opened_q), stringResource(R.string.revert_opened_body), stringResource(R.string.revert_opened),
        onConfirm = { scope.launch { val r = ref; if (r != null && original.restore(r)) { original.clear(); vm.say(ctx.getString(R.string.reverted)); vm.replace(io.matita.app.ui.nav.Screen.Editor(r)) } } },
        onDismiss = { askRevert = false })
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text(stringResource(R.string.unsaved_title)) }, text = { Text(stringResource(if (original.canRestore) R.string.unsaved_body_autosaved else R.string.unsaved_body)) },
        confirmButton = { Button(onClick = { confirmLeave = false; scope.launch { if (save(false)) vm.back() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { Row {
            TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.cancel)) }
            TextButton(onClick = { confirmLeave = false; Recovery.clear(ctx, initialRef.uri, "pptx"); scope.launch { if (original.canRestore) original.restore(ref); vm.back() } }) { Text(stringResource(R.string.discard_changes)) }
        } },
    )
}

@Composable
private fun Thumbnails(s: SlidesSession, version: Int, current: Int, key: String, onPick: (Int) -> Unit) {
    val (sw, sh) = s.size
    LazyRow(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(List(s.slideCount) { it }, key = { i, _ -> "$i-$version" }) { i, _ ->
            val v = remember(i, version) { runCatching { s.slide(i) }.getOrNull() }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.width(96.dp).aspectRatio(sw / sh.toFloat())
                    .border(if (i == current) 3.dp else 1.dp, if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                    .clickable { onPick(i) }) {
                    v?.let { SlideRenderer.draw(drawContext.canvas.nativeCanvas, it, sw, sh, size.width.toInt(), size.height.toInt(), key = key) }
                }
                Text("${i + 1}", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** Full-screen slideshow: tap right half (or swipe) for next, left half for previous. */
@Composable
private fun Presenter(s: SlidesSession, key: String, start: Int, onExit: () -> Unit) {
    var i by remember { mutableIntStateOf(start) }
    val (sw, sh) = s.size
    val reduce = LocalReduceMotion.current
    val view = LocalView.current
    androidx.compose.runtime.DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    var dragX by remember { mutableFloatStateOf(0f) }
    Dialog(onDismissRequest = onExit, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures { o -> if (o.x > size.width / 2) { if (i < s.slideCount - 1) i++ else onExit() } else if (i > 0) i-- }
            }
            .pointerInput(Unit) {
                detectDragGestures(onDragEnd = { if (dragX < -80 && i < s.slideCount - 1) i++ else if (dragX > 80 && i > 0) i--; dragX = 0f }) { _, a -> dragX += a.x }
            },
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(i, animationSpec = if (reduce) snap() else tween(250), label = "slide") { idx ->
                val v = remember(idx) { s.slide(idx) }
                Canvas(Modifier.fillMaxWidth().aspectRatio(sw / sh.toFloat()).semantics { contentDescription = v.shapes.flatMap { it.paragraphs }.joinToString(". ") }) {
                    SlideRenderer.draw(drawContext.canvas.nativeCanvas, v, sw, sh, size.width.toInt(), size.height.toInt(), key = key)
                }
            }
            Text("${i + 1} / ${s.slideCount}", color = Color.White.copy(alpha = 0.7f), modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp))
            IconButton(onClick = onExit, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) { Icon(Icons.Outlined.Close, stringResource(R.string.end_presentation), tint = Color.White) }
        }
    }
}

/** Re-encodes any picked image as PNG (removing EXIF location data) and returns it with its size. */
private fun normalizeImage(bytes: ByteArray): Triple<ByteArray, Int, Int> {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / sample > 1920) sample *= 2
    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        ?: error("Unreadable image")
    val out = java.io.ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    return Triple(out, bmp.width, bmp.height).also { bmp.recycle() }
}
