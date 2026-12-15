// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.pdf

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.Canvas
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import io.matita.pdf.PdfRect
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.ViewQuilt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.BusyOverlay
import io.matita.app.ui.common.Printing
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.common.isSimple
import io.matita.app.ui.editor.rememberTts
import io.matita.app.ui.editor.text.ErrorBox
import io.matita.app.ui.nav.PdfToolKind
import io.matita.app.ui.nav.Screen
import io.matita.pdf.FormField
import io.matita.pdf.PdfTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class Mode { READ, HIGHLIGHT, COMMENT, TEXT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(vm: AppViewModel, ref: DocRef) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val simple = isSimple()
    var password by remember { mutableStateOf<String?>(null) }
    var askPassword by remember { mutableStateOf(false) }
    var wrongPassword by remember { mutableStateOf(false) }
    var doc by remember { mutableStateOf<PdfDoc?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf(Mode.READ) }
    var pending by remember { mutableStateOf<Triple<Int, Float, Float>?>(null) } // page, u, v for comment/text
    var menu by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var forms by remember { mutableStateOf<List<FormField>?>(null) }
    // Highlights made but not saved yet (page, one rectangle per line): saved together with «Guardar».
    val drafts = remember { mutableStateListOf<Pair<Int, List<PdfRect>>>() }
    var askLeave by remember { mutableStateOf<(() -> Unit)?>(null) }
    val tts = rememberTts()
    val list = rememberLazyListState()

    var revision by remember { mutableIntStateOf(0) } // bumped when the open copy is changed in place
    LaunchedEffect(ref, password, revision) {
        // On an in-place reload keep the old pages on screen (and the scroll position) until the new ones are ready.
        if (revision == 0) { doc?.close(); doc = null }
        try {
            val fresh = withContext(Dispatchers.IO) { PdfDoc.open(vm.io, ref, password) }
            doc?.close(); doc = fresh
        } catch (e: NeedsPasswordException) {
            wrongPassword = password != null; askPassword = true
        } catch (t: Throwable) { error = t }
    }
    DisposableEffect(Unit) { onDispose { doc?.close() } }

    /**
     * Applies a change. The first change makes a copy and opens it; later ones
     * of the same kind go into that copy, which is reloaded at the same page.
     */
    fun apply(suffix: Int, onDone: () -> Unit = {}, op: (java.io.InputStream, java.io.OutputStream) -> Unit) = scope.launch {
        busy = ctx.getString(R.string.working)
        runCatching { pdfEdit(vm, ref, ctx.getString(suffix), op) }
            .onSuccess { (out, inPlace) ->
                vm.library.recordOpened(out.uri, out.name, out.mime)
                if (inPlace) { vm.say(ctx.getString(R.string.saved_into, out.name)); revision++ }
                else { vm.say(ctx.getString(R.string.saved_copy_named, out.name)); vm.replace(Screen.Editor(out)) }
                onDone()
            }
            .onFailure { vm.say(friendlyError(ctx, it)) }
        busy = null
    }

    fun saveHighlights(then: () -> Unit = {}) {
        val items = drafts.toList()
        if (items.isEmpty()) { then(); return }
        apply(R.string.suffix_annotated, onDone = { drafts.clear(); mode = Mode.READ; then() }) { input, out ->
            PdfTools.highlights(input, password, items, 0xFFE066, null, out)
        }
    }

    /** Runs [action] now, or first asks whether to save the highlights not saved yet. */
    fun leaveHighlight(action: () -> Unit) { if (drafts.isEmpty()) action() else askLeave = action }
    BackHandler(enabled = drafts.isNotEmpty()) { askLeave = { vm.back() } }

    val page by remember { derivedStateOf { list.firstVisibleItemIndex } }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(ref.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        doc?.let { Text(stringResource(R.string.page_x_of_y, page + 1, it.pageCount), style = MaterialTheme.typography.labelMedium) }
                    }
                },
                navigationIcon = { IconButton(onClick = { leaveHighlight { vm.back() } }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton(onClick = { searchOpen = !searchOpen }) { Icon(Icons.Outlined.Search, stringResource(R.string.find)) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options)) }
                        DropdownMenu(menu, { menu = false }) {
                            @Composable fun item(label: Int, action: () -> Unit) = DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { menu = false; leaveHighlight(action) })
                            item(if (tts.speaking) R.string.stop_reading else R.string.read_aloud) {
                                if (tts.speaking) tts.stop() else scope.launch {
                                    val t = withContext(Dispatchers.IO) { runCatching { PdfTools.extractText(vm.io.open(ref), password) }.getOrDefault("") }
                                    if (t.isBlank()) vm.say(ctx.getString(R.string.no_text_layer)) else tts.speak(t)
                                }
                            }
                            item(R.string.fill_form) {
                                scope.launch {
                                    forms = withContext(Dispatchers.IO) { runCatching { PdfTools.formFields(vm.io.open(ref), password) }.getOrDefault(emptyList()) }
                                    if (forms!!.isEmpty()) { forms = null; vm.say(ctx.getString(R.string.no_form)) }
                                }
                            }
                            item(R.string.tool_organize) { vm.go(Screen.PdfTool(PdfToolKind.ORGANIZE, listOf(ref))) }
                            item(R.string.tool_extract_text) { vm.go(Screen.PdfTool(PdfToolKind.EXTRACT_TEXT, listOf(ref))) }
                            item(R.string.tool_protect) { vm.go(Screen.PdfTool(PdfToolKind.PROTECT, listOf(ref))) }
                            item(R.string.tool_compress) { vm.go(Screen.PdfTool(PdfToolKind.COMPRESS, listOf(ref))) }
                            item(R.string.tool_pdf_to_images) { vm.go(Screen.PdfTool(PdfToolKind.PDF_TO_IMAGES, listOf(ref))) }
                            item(R.string.print) { doc?.plainFile?.let { Printing.printFile(ctx, it, ref.name) } ?: Printing.printPdf(ctx, ref, vm.io) }
                            item(R.string.share) { ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(ref)), ctx.getString(R.string.share_with))) }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, modifier = Modifier.navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    @Composable fun t(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, active: Boolean = false, onClick: () -> Unit) =
                        TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 56.dp).background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, MaterialTheme.shapes.medium)) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(icon, null); Text(stringResource(label), style = MaterialTheme.typography.labelMedium) }
                        }
                    t(Icons.Outlined.Draw, R.string.sign) { leaveHighlight { vm.go(Screen.Sign(ref)) } }
                    t(Icons.Outlined.BorderColor, R.string.highlight, mode == Mode.HIGHLIGHT) { if (mode == Mode.HIGHLIGHT) leaveHighlight { mode = Mode.READ } else mode = Mode.HIGHLIGHT }
                    t(Icons.AutoMirrored.Outlined.Comment, R.string.comment, mode == Mode.COMMENT) { leaveHighlight { mode = if (mode == Mode.COMMENT) Mode.READ else Mode.COMMENT } }
                    t(Icons.Outlined.TextFields, R.string.add_text, mode == Mode.TEXT) { leaveHighlight { mode = if (mode == Mode.TEXT) Mode.READ else Mode.TEXT } }
                    if (!simple) t(Icons.Outlined.EditNote, R.string.fill_form) { menu = false; scope.launch {
                        forms = withContext(Dispatchers.IO) { runCatching { PdfTools.formFields(vm.io.open(ref), password) }.getOrDefault(emptyList()) }
                        if (forms!!.isEmpty()) { forms = null; vm.say(ctx.getString(R.string.no_form)) }
                    } }
                    if (!simple) t(Icons.Outlined.ViewQuilt, R.string.pages) { leaveHighlight { vm.go(Screen.PdfTool(PdfToolKind.ORGANIZE, listOf(ref))) } }
                    t(Icons.AutoMirrored.Outlined.VolumeUp, if (tts.speaking) R.string.stop_reading else R.string.read_aloud) {
                        if (tts.speaking) tts.stop() else scope.launch {
                            val t = withContext(Dispatchers.IO) { runCatching { PdfTools.extractText(vm.io.open(ref), password) }.getOrDefault("") }
                            if (t.isBlank()) vm.say(ctx.getString(R.string.no_text_layer)) else tts.speak(t)
                        }
                    }
                }
            }
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).background(MaterialTheme.colorScheme.surfaceContainer)) {
            if (mode != Mode.READ) Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(when (mode) { Mode.HIGHLIGHT -> if (isCopyFor(ref, stringResource(R.string.suffix_annotated))) R.string.mode_highlight_hint_here else R.string.mode_highlight_hint; Mode.COMMENT -> R.string.mode_comment_hint; else -> R.string.mode_text_hint }),
                        Modifier.weight(1f).padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                    if (mode == Mode.HIGHLIGHT) {
                        TextButton(onClick = { drafts.removeAt(drafts.lastIndex) }, enabled = drafts.isNotEmpty()) { Text(stringResource(R.string.undo)) }
                        Button(onClick = { saveHighlights() }, enabled = drafts.isNotEmpty(), modifier = Modifier.padding(end = 8.dp)) { Text(stringResource(R.string.save)) }
                    }
                }
            }
            if (searchOpen) PdfSearch(vm, ref, password) { p -> scope.launch { list.animateScrollToItem(p) } }
            val d = doc
            when {
                error != null -> ErrorBox(friendlyError(error!!)) { vm.back() }
                d == null -> Box(Modifier.fillMaxSize()) { if (!askPassword) CircularProgressIndicator(Modifier.align(Alignment.Center)) }
                else -> BoxWithConstraints(
                    Modifier.fillMaxSize()
                        // Two-finger pinch to zoom; one finger keeps scrolling the pages.
                        .pointerInput(mode) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val e = awaitPointerEvent()
                                    if (e.changes.size >= 2) {
                                        val a = e.changes[0]; val b = e.changes[1]
                                        val prev = (a.previousPosition - b.previousPosition).getDistance()
                                        val now = (a.position - b.position).getDistance()
                                        if (prev > 0f) zoom = (zoom * now / prev).coerceIn(1f, 4f)
                                        val centroid = (a.position + b.position) / 2f; val prevC = (a.previousPosition + b.previousPosition) / 2f
                                        pan = if (zoom == 1f) Offset.Zero else pan + Offset((centroid - prevC).x, 0f)
                                        // While highlighting, one finger marks text: two fingers move the pages up and down.
                                        if (mode == Mode.HIGHLIGHT) list.dispatchRawDelta(-(centroid - prevC).y / zoom)
                                        e.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                } while (e.changes.any { it.pressed })
                            }
                        },
                ) {
                    val widthPx = constraints.maxWidth
                    val density = LocalDensity.current
                    LazyColumn(state = list, userScrollEnabled = mode != Mode.HIGHLIGHT, modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = zoom; scaleY = zoom
                        val maxPan = widthPx * (zoom - 1) / 2
                        translationX = pan.x.coerceIn(-maxPan, maxPan)
                    }) {
                        items(d.pageCount) { i ->
                            PdfPage(d, i, (widthPx * minOf(zoom, 2f)).roundToInt(), mode, drafts.filter { it.first == i }.map { it.second },
                                onTap = { u, v -> if (mode == Mode.COMMENT || mode == Mode.TEXT) pending = Triple(i, u, v) },
                                onHighlight = { rects -> if (mode == Mode.HIGHLIGHT && rects.isNotEmpty()) drafts.add(i to rects) })
                            Spacer(Modifier.size(with(density) { 8.toDp() }))
                        }
                    }
                }
            }
        }
    }

    pending?.let { (pageIndex, u, v) ->
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(if (mode == Mode.COMMENT) R.string.comment else R.string.add_text)) },
            text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp)) },
            confirmButton = {
                Button(enabled = text.isNotBlank(), onClick = {
                    val d = doc ?: return@Button
                    val (x, y) = d.toPdf(pageIndex, u, v)
                    val isComment = mode == Mode.COMMENT
                    val alias = vm.profile.value.alias.ifBlank { null }
                    pending = null; mode = Mode.READ
                    if (isComment) apply(R.string.suffix_annotated) { input, out -> PdfTools.addComment(input, password, pageIndex, x, y, text, alias, out) }
                    else apply(R.string.suffix_edited) { input, out -> PdfTools.addText(input, password, pageIndex, x, y, text, 12f, 0x000000, out) }
                }) { Text(stringResource(R.string.apply)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    forms?.let { fields ->
        val values = remember(fields) { androidx.compose.runtime.mutableStateMapOf<String, String>().apply { fields.forEach { put(it.name, it.value) } } }
        AlertDialog(
            onDismissRequest = { forms = null },
            title = { Text(stringResource(R.string.fill_form)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(fields.filter { !it.readOnly }) { f ->
                        when (f.kind) {
                            FormField.Kind.TEXT -> OutlinedTextField(values[f.name].orEmpty(), { values[f.name] = it }, label = { Text(f.name.substringAfterLast('.')) }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                            FormField.Kind.CHECKBOX -> Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(values[f.name] == "true", { values[f.name] = it.toString() }); Text(f.name.substringAfterLast('.'))
                            }
                            else -> {}
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = {
                val changed = values.filter { (k, v) -> fields.first { it.name == k }.value != v }
                forms = null
                apply(R.string.suffix_filled) { input, out -> PdfTools.fillForm(input, password, changed, out) }
            }) { Text(stringResource(R.string.save_copy)) } },
            dismissButton = { TextButton(onClick = { forms = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    askLeave?.let { then ->
        AlertDialog(
            onDismissRequest = { askLeave = null },
            title = { Text(stringResource(R.string.unsaved_title)) }, text = { Text(stringResource(R.string.unsaved_body)) },
            confirmButton = { Button(onClick = { askLeave = null; saveHighlights(then) }) { Text(stringResource(R.string.save)) } },
            dismissButton = { Row {
                TextButton(onClick = { askLeave = null }) { Text(stringResource(R.string.cancel)) }
                TextButton(onClick = { askLeave = null; drafts.clear(); then() }) { Text(stringResource(R.string.discard_changes)) }
            } },
        )
    }
    if (askPassword) PasswordDialog(wrong = wrongPassword, onOk = { askPassword = false; password = it }, onCancel = { askPassword = false; vm.back() })
    busy?.let { BusyOverlay(it) }
}

@Composable
private fun PdfPage(d: PdfDoc, i: Int, widthPx: Int, mode: Mode, drafts: List<List<PdfRect>>, onTap: (Float, Float) -> Unit, onHighlight: (List<PdfRect>) -> Unit) {
    var bmp by remember(d, i, widthPx) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(d, i, widthPx) { bmp = withContext(Dispatchers.IO) { runCatching { d.render(i, widthPx) }.getOrNull() } }
    // The page's text, so the highlighter follows words and lines like a real marker.
    LaunchedEffect(d, i, mode) { if (mode == Mode.HIGHLIGHT) withContext(Dispatchers.IO) { d.loadText(i) } }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragNow by remember { mutableStateOf<Offset?>(null) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    // Text under the finger (null = no text there: plain rectangle, e.g. a scan).
    val selection = remember(dragStart, dragNow, boxSize) {
        val a = dragStart; val b = dragNow
        if (a == null || b == null || boxSize.width == 0) null
        else d.textSelection(i, a.x / boxSize.width, a.y / boxSize.height, b.x / boxSize.width, b.y / boxSize.height)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f / d.ratio(i)).background(Color.White)
        .onSizeChanged { boxSize = it }
        .pointerInput(mode) {
            if (mode == Mode.COMMENT || mode == Mode.TEXT) detectTapGestures { o -> onTap(o.x / size.width, o.y / size.height) }
        }
        .pointerInput(mode) {
            if (mode == Mode.HIGHLIGHT) awaitEachGesture {
                val down = awaitFirstDown()
                var started = false
                var ended = false
                while (true) {
                    val e = awaitPointerEvent()
                    // A second finger means scrolling or zooming, not highlighting: drop this stroke.
                    if (e.changes.count { it.pressed } >= 2) { dragStart = null; dragNow = null; return@awaitEachGesture }
                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) { ended = started; break }
                    if (!started) {
                        if ((c.position - down.position).getDistance() < viewConfiguration.touchSlop) continue
                        started = true; dragStart = down.position
                    }
                    c.consume(); dragNow = c.position
                }
                val a = dragStart; val b = dragNow
                dragStart = null; dragNow = null
                if (ended && a != null && b != null) {
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    val rects = d.textSelection(i, a.x / w, a.y / h, b.x / w, b.y / h)
                        ?: listOf(d.toPdfRect(i, a.x / w, a.y / h, b.x / w, b.y / h))
                    onHighlight(rects)
                }
            }
        },
    ) {
        bmp?.let { Image(it.asImageBitmap(), stringResource(R.string.page_n, i + 1), Modifier.fillMaxSize()) }
            ?: CircularProgressIndicator(Modifier.align(Alignment.Center))
        // Highlights made but not saved yet, drawn like the saved ones.
        if (drafts.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
            for (r in drafts.flatten()) {
                val f = d.displayBox(i, r)
                drawRect(Color(0xFFFFE066), Offset(f.left * size.width, f.top * size.height),
                    androidx.compose.ui.geometry.Size(f.width() * size.width, f.height() * size.height), blendMode = BlendMode.Multiply)
            }
        }
        val a = dragStart; val b = dragNow
        if (a != null && b != null) {
            if (selection != null) Canvas(Modifier.fillMaxSize()) {
                for (r in selection) {
                    val f = d.displayBox(i, r)
                    drawRect(Color(0xFFFFE066), Offset(f.left * size.width, f.top * size.height),
                        androidx.compose.ui.geometry.Size(f.width() * size.width, f.height() * size.height), blendMode = BlendMode.Multiply)
                }
            } else {
                val density = LocalDensity.current
                Box(Modifier.offset { IntOffset(minOf(a.x, b.x).roundToInt(), minOf(a.y, b.y).roundToInt()) }
                    .size(with(density) { kotlin.math.abs(b.x - a.x).toDp() }, with(density) { kotlin.math.abs(b.y - a.y).toDp() })
                    .background(Color(0x66FFE066)).border(1.dp, Color(0xFFC9A400)))
            }
        }
    }
}

@Composable
private fun PdfSearch(vm: AppViewModel, ref: DocRef, password: String?, onGo: (Int) -> Unit) {
    var q by remember { mutableStateOf("") }
    var pages by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(ref) {
        pages = withContext(Dispatchers.IO) {
            runCatching {
                val n = PdfTools.pageCount(vm.io.open(ref), password)
                (0 until n).map { PdfTools.extractText(vm.io.open(ref), password, it..it) }
            }.getOrDefault(emptyList())
        }
    }
    val hits = remember(q, pages) {
        if (q.length < 2) emptyList() else pages.orEmpty().mapIndexedNotNull { i, t ->
            val at = t.indexOf(q, ignoreCase = true); if (at < 0) null else i to t.substring((at - 30).coerceAtLeast(0), (at + q.length + 30).coerceAtMost(t.length)).replace('\n', ' ')
        }
    }
    Surface(tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.find_in_pdf)) })
            if (pages == null) Text(stringResource(R.string.indexing))
            else if (pages!!.all { it.isBlank() }) Text(stringResource(R.string.no_text_layer))
            LazyColumn(Modifier.heightIn(max = 200.dp)) {
                items(hits) { (p, snippet) ->
                    ListItem(headlineContent = { Text(stringResource(R.string.page_n, p + 1)) }, supportingContent = { Text("…$snippet…", maxLines = 2) },
                        modifier = Modifier.clickable { onGo(p) })
                }
            }
        }
    }
}

@Composable
fun PasswordDialog(wrong: Boolean, onOk: (String) -> Unit, onCancel: () -> Unit) {
    var p by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.pdf_password_title)) },
        text = {
            Column {
                Text(stringResource(if (wrong) R.string.err_password else R.string.pdf_password_body))
                OutlinedTextField(p, { p = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        },
        confirmButton = { Button(onClick = { onOk(p) }, enabled = p.isNotEmpty()) { Text(stringResource(R.string.open)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
