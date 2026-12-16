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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clipToBounds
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

/** A highlight made but not saved yet: one rectangle per line, in PDF user space. */
private class Draft(val page: Int, val rects: List<PdfRect>, val rgb: Int)

/** Marker colours (light, so the text stays readable), with their names for TalkBack. */
private val MARKERS = listOf(0xFFE066 to R.string.color_yellow, 0x8EF0A0 to R.string.color_green, 0x8FD3FF to R.string.color_blue,
    0xFF9ECF to R.string.color_pink, 0xFFB766 to R.string.color_orange)

/** What «Deshacer» can take back while highlighting. */
private sealed interface Step {
    class Added(val draft: Draft) : Step
    class ErasedDraft(val draft: Draft, val at: Int) : Step
    class ErasedSaved(val key: Pair<Int, Int>) : Step
}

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
    // Highlights made, and saved highlights erased, not saved yet: applied together with «Guardar».
    val drafts = remember { mutableStateListOf<Draft>() }
    var marker by rememberSaveable { mutableIntStateOf(MARKERS[0].first) }
    val erased = remember { mutableStateListOf<Pair<Int, Int>>() } // (page, annotation index)
    val history = remember { mutableStateListOf<Step>() }
    val dirty = drafts.isNotEmpty() || erased.isNotEmpty()
    fun clearEdits() { drafts.clear(); erased.clear(); history.clear() }
    fun undo() {
        when (val s = history.removeLastOrNull() ?: return) {
            is Step.Added -> drafts.remove(s.draft)
            is Step.ErasedDraft -> drafts.add(s.at.coerceAtMost(drafts.size), s.draft)
            is Step.ErasedSaved -> erased.remove(s.key)
        }
    }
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
        runCatching { pdfEdit(vm, ref, ctx.getString(suffix), password, op) }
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
        val items = drafts.map { io.matita.pdf.PdfHighlight(it.page, it.rects, it.rgb) }
        val remove = erased.toList()
        if (items.isEmpty() && remove.isEmpty()) { then(); return }
        apply(R.string.suffix_annotated, onDone = { clearEdits(); mode = Mode.READ; then() }) { input, out ->
            PdfTools.highlights(input, password, items, remove, null, out)
        }
    }

    /** Erases the highlight under a tap: one not saved yet first, otherwise a saved one. */
    fun eraseAt(d: PdfDoc, page: Int, u: Float, v: Float) {
        fun hit(rects: List<PdfRect>) = rects.any { r -> d.displayBox(page, r).let { f -> u in f.left - 0.01f..f.right + 0.01f && v in f.top - 0.01f..f.bottom + 0.01f } }
        val k = drafts.indexOfLast { it.page == page && hit(it.rects) }
        if (k >= 0) { val dr = drafts.removeAt(k); history.add(Step.ErasedDraft(dr, k)); return }
        val m = d.highlights(page).lastOrNull { (page to it.index) !in erased && hit(it.rects) } ?: return
        erased.add(page to m.index); history.add(Step.ErasedSaved(page to m.index))
    }

    /** Runs [action] now, or first asks whether to save the highlighting changes not saved yet. */
    fun leaveHighlight(action: () -> Unit) { if (!dirty) action() else askLeave = action }
    BackHandler(enabled = dirty) { askLeave = { vm.back() } }

    val page by remember { derivedStateOf { list.firstVisibleItemIndex } }
    var zoom by remember { mutableFloatStateOf(1f) }
    var hOffset by remember { mutableFloatStateOf(0f) } // how far a zoomed page is moved to the left, in px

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
                val annotatedSuffix = stringResource(R.string.suffix_annotated)
                var savesHere by remember(ref) { mutableStateOf(false) }
                LaunchedEffect(ref, password, revision) { savesHere = isCopyFor(vm, ref, annotatedSuffix, password) }
                val hint = stringResource(when (mode) { Mode.HIGHLIGHT -> if (savesHere) R.string.mode_highlight_hint_here else R.string.mode_highlight_hint; Mode.COMMENT -> R.string.mode_comment_hint; else -> R.string.mode_text_hint })
                @Composable fun colors() {
                    // The marker colour for the next highlights.
                    for ((rgb, name) in MARKERS) {
                        val selected = rgb == marker
                        Box(Modifier.size(44.dp).clickable(role = androidx.compose.ui.semantics.Role.RadioButton, onClickLabel = stringResource(name)) { marker = rgb }
                            .semantics { contentDescription = ctx.getString(name); this.selected = selected },
                            contentAlignment = Alignment.Center) {
                            Box(Modifier.size(if (selected) 30.dp else 24.dp).background(Color(0xFF000000.toInt() or rgb), androidx.compose.foundation.shape.CircleShape)
                                .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.onSecondaryContainer else Color(0x55000000), androidx.compose.foundation.shape.CircleShape))
                        }
                    }
                }
                @Composable fun actions() {
                    TextButton(onClick = { undo() }, enabled = history.isNotEmpty()) { Text(stringResource(R.string.undo)) }
                    Button(onClick = { saveHighlights() }, enabled = dirty, modifier = Modifier.padding(end = 8.dp)) { Text(stringResource(R.string.save)) }
                }
                BoxWithConstraints {
                    // Narrow (portrait): buttons under the hint, so the hint is not squeezed into a tall column.
                    if (mode == Mode.HIGHLIGHT && maxWidth < 600.dp) Column {
                        Text(hint, Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp), style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            colors(); Spacer(Modifier.weight(1f)); actions()
                        }
                    } else Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(hint, Modifier.weight(1f).padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                        if (mode == Mode.HIGHLIGHT) { colors(); Spacer(Modifier.size(8.dp)); actions() }
                    }
                }
            }
            if (searchOpen) PdfSearch(vm, ref, password) { p -> scope.launch { list.animateScrollToItem(p) } }
            val d = doc
            when {
                error != null -> ErrorBox(friendlyError(error!!)) { vm.back() }
                d == null -> Box(Modifier.fillMaxSize()) { if (!askPassword) CircularProgressIndicator(Modifier.align(Alignment.Center)) }
                else -> BoxWithConstraints(
                    Modifier.fillMaxSize().clipToBounds()
                        // Two fingers: pinch (open/close) to zoom around the fingers, and move together to scroll.
                        // One finger scrolls when reading; while highlighting one finger marks text instead.
                        .pointerInput(mode) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val e = awaitPointerEvent()
                                    val down = e.changes.filter { it.pressed }
                                    val maxH = size.width * (zoom - 1f)
                                    if (down.size == 1 && mode != Mode.HIGHLIGHT && zoom > 1f) {
                                        // Reading: one finger also moves a zoomed page sideways (the list handles up/down).
                                        val c = down[0]
                                        hOffset = (hOffset - (c.position - c.previousPosition).x).coerceIn(0f, maxH)
                                    }
                                    if (down.size >= 2) {
                                        val a = down[0]; val b = down[1]
                                        val prev = (a.previousPosition - b.previousPosition).getDistance()
                                        val now = (a.position - b.position).getDistance()
                                        val centroid = (a.position + b.position) / 2f; val prevC = (a.previousPosition + b.previousPosition) / 2f
                                        val z0 = zoom
                                        val z1 = if (prev > 0f) (z0 * now / prev).coerceIn(1f, 4f) else z0
                                        // Everything is applied right away (no delayed correction that could undo the movement).
                                        if (z1 != z0) {
                                            zoom = z1
                                            val r = z1 / z0
                                            // Keep the point between the fingers in place while zooming.
                                            hOffset = ((hOffset + centroid.x) * r - centroid.x).coerceIn(0f, size.width * (z1 - 1f))
                                            list.dispatchRawDelta((list.firstVisibleItemScrollOffset + centroid.y) * (r - 1f))
                                        }
                                        val move = centroid - prevC
                                        hOffset = (hOffset - move.x).coerceIn(0f, size.width * (zoom - 1f))
                                        // Reading mode scrolls up/down by itself; while highlighting the two fingers drive it.
                                        if (mode == Mode.HIGHLIGHT) list.dispatchRawDelta(-move.y)
                                        e.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                } while (e.changes.any { it.pressed })
                            }
                        },
                ) {
                    val widthPx = constraints.maxWidth
                    val density = LocalDensity.current
                    // Turning the phone changes the width: start again at normal size instead of
                    // landing on an empty corner of a zoomed page.
                    var lastWidth by remember { mutableIntStateOf(widthPx) }
                    LaunchedEffect(widthPx) { if (lastWidth != widthPx) { lastWidth = widthPx; zoom = 1f; hOffset = 0f } }
                    // Pages are laid out really bigger when zoomed (no scaling of the drawing), so every part
                    // of every page can be reached by scrolling, up/down and left/right, in any orientation.
                    val renderStep = (kotlin.math.round(minOf(zoom, 3f) * 2f) / 2f)
                    Box(Modifier.fillMaxSize()) {
                    LazyColumn(state = list, userScrollEnabled = mode != Mode.HIGHLIGHT,
                        modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true)
                            .width(with(density) { (widthPx * zoom).toDp() }).fillMaxHeight()
                            .graphicsLayer { translationX = -hOffset.coerceIn(0f, widthPx * (zoom - 1f)) }) {
                        items(d.pageCount) { i ->
                            PdfPage(d, i, (widthPx * renderStep).roundToInt(), mode,
                                saved = d.highlights(i).filter { (i to it.index) !in erased },
                                drafts = drafts.filter { it.page == i }.map { it.rects to it.rgb }, marker = marker,
                                onTap = { u, v ->
                                    when (mode) {
                                        Mode.COMMENT, Mode.TEXT -> pending = Triple(i, u, v)
                                        Mode.HIGHLIGHT -> eraseAt(d, i, u, v)
                                        else -> {}
                                    }
                                },
                                onHighlight = { rects -> if (mode == Mode.HIGHLIGHT && rects.isNotEmpty()) Draft(i, rects, marker).let { drafts.add(it); history.add(Step.Added(it)) } })
                            Spacer(Modifier.size(with(density) { 8.toDp() }))
                        }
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
                TextButton(onClick = { askLeave = null; clearEdits(); then() }) { Text(stringResource(R.string.discard_changes)) }
            } },
        )
    }
    if (askPassword) PasswordDialog(wrong = wrongPassword, onOk = { askPassword = false; password = it }, onCancel = { askPassword = false; vm.back() })
    busy?.let { BusyOverlay(it) }
}

@Composable
private fun PdfPage(d: PdfDoc, i: Int, widthPx: Int, mode: Mode, saved: List<io.matita.pdf.PdfMark>, drafts: List<Pair<List<PdfRect>, Int>>, marker: Int, onTap: (Float, Float) -> Unit, onHighlight: (List<PdfRect>) -> Unit) {
    // Keep showing the previous picture while a sharper one is rendered after zooming.
    var bmp by remember(d, i) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(d, i, widthPx) { withContext(Dispatchers.IO) { runCatching { d.render(i, widthPx) }.getOrNull() }?.let { bmp = it } }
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
                    if (!c.pressed) {
                        // A tap (no drag) on a highlight erases it.
                        if (!started) onTap(down.position.x / size.width, down.position.y / size.height)
                        ended = started; break
                    }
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
        // Saved highlights and the ones not saved yet, painted like a marker (the text stays dark).
        if (saved.isNotEmpty() || drafts.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
            fun mark(r: PdfRect, color: Color) {
                val f = d.displayBox(i, r)
                drawRect(color, Offset(f.left * size.width, f.top * size.height),
                    androidx.compose.ui.geometry.Size(f.width() * size.width, f.height() * size.height), blendMode = BlendMode.Multiply)
            }
            for (m in saved) for (r in m.rects) mark(r, Color(0xFF000000.toInt() or m.rgb))
            for ((rects, rgb) in drafts) for (r in rects) mark(r, Color(0xFF000000.toInt() or rgb))
        }
        val a = dragStart; val b = dragNow
        if (a != null && b != null) {
            if (selection != null) Canvas(Modifier.fillMaxSize()) {
                for (r in selection) {
                    val f = d.displayBox(i, r)
                    drawRect(Color(0xFF000000.toInt() or marker), Offset(f.left * size.width, f.top * size.height),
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
fun PasswordDialog(wrong: Boolean, onOk: (String) -> Unit, onCancel: () -> Unit, fileName: String? = null) {
    var p by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.pdf_password_title)) },
        text = {
            Column {
                Text(when {
                    wrong -> stringResource(R.string.err_password)
                    fileName != null -> stringResource(R.string.pdf_password_for, fileName)
                    else -> stringResource(R.string.pdf_password_body)
                })
                OutlinedTextField(p, { p = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        },
        confirmButton = { Button(onClick = { onOk(p) }, enabled = p.isNotEmpty()) { Text(stringResource(R.string.open)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
