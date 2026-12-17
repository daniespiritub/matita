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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Close
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.KeyboardArrowDown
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
private class Draft(val page: Int, val rects: List<PdfRect>, val rgb: Int, val style: io.matita.pdf.MarkStyle = io.matita.pdf.MarkStyle.HIGHLIGHT)

/** Text being placed: shown over the page, dragged into place, edited, and only then written into the PDF. */
private data class TextDraft(val page: Int, val u: Float, val v: Float, val text: String, val sizePt: Float, val rgb: Int)

/** Unsaved marks of a PDF in a small private file, one line per mark: page rgb style x y w h… */
private object DraftStore {
    fun file(ctx: android.content.Context, uri: String): java.io.File {
        val name = java.security.MessageDigest.getInstance("SHA-1").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }
        return java.io.File(java.io.File(ctx.filesDir, "pdf-drafts").apply { mkdirs() }, name)
    }
    fun write(f: java.io.File, list: List<Draft>) {
        if (list.isEmpty()) { f.delete(); return }
        f.writeText(list.joinToString("\n") { d -> (listOf(d.page, d.rgb, d.style.ordinal) + d.rects.flatMap { listOf(it.x, it.y, it.w, it.h) }).joinToString(" ") })
    }
    fun read(f: java.io.File): List<Draft> = runCatching {
        if (!f.exists()) emptyList() else f.readLines().filter { it.isNotBlank() }.map { line ->
            val p = line.split(' ')
            val n = p.drop(3).map { it.toFloat() }
            Draft(p[0].toInt(), (n.indices step 4).map { k -> PdfRect(n[k], n[k + 1], n[k + 2], n[k + 3]) }, p[1].toInt(), io.matita.pdf.MarkStyle.entries[p[2].toInt()])
        }
    }.getOrDefault(emptyList())
}

/** Drafts as plain arrays (what a saved state can hold): [page, rgb, style] + the rectangles' numbers. */
private val DraftsSaver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.snapshots.SnapshotStateList<Draft>, ArrayList<Any>>(
    save = { list -> ArrayList<Any>().apply { list.forEach { d -> add(intArrayOf(d.page, d.rgb, d.style.ordinal)); add(d.rects.flatMap { listOf(it.x, it.y, it.w, it.h) }.toFloatArray()) } } },
    restore = { saved ->
        mutableStateListOf<Draft>().apply {
            saved.chunked(2).forEach { (meta, nums) ->
                val m = meta as IntArray; val f = nums as FloatArray
                add(Draft(m[0], (f.indices step 4).map { k -> PdfRect(f[k], f[k + 1], f[k + 2], f[k + 3]) }, m[1], io.matita.pdf.MarkStyle.entries[m[2]]))
            }
        }
    },
)
private val ErasedSaver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.snapshots.SnapshotStateList<Pair<Int, Int>>, IntArray>(
    save = { list -> list.flatMap { listOf(it.first, it.second) }.toIntArray() },
    restore = { a -> mutableStateListOf<Pair<Int, Int>>().apply { for (k in a.indices step 2) add(a[k] to a[k + 1]) } },
)

/** Text selected while reading (press and hold, then drag). */
private class TextSel(val page: Int, val rects: List<PdfRect>, val text: String)

/** Where the search is: the query, every match as (page, n-th on that page), and the current one. */
private class SearchState(val query: String, val hits: List<Pair<Int, Int>>, val current: Int)

/** The last page read of each PDF, so reopening it continues there (like Acrobat or Chrome). */
private object LastPage {
    private fun prefs(ctx: android.content.Context) = ctx.getSharedPreferences("pdf_pages", android.content.Context.MODE_PRIVATE)
    private fun key(uri: String) = Integer.toHexString(uri.hashCode())
    fun get(ctx: android.content.Context, uri: String) = prefs(ctx).getInt(key(uri), 0)
    fun set(ctx: android.content.Context, uri: String, page: Int) = prefs(ctx).edit().putInt(key(uri), page).apply()
}

/** Marker colours (light, so the text stays readable), with their names for TalkBack. */
/** Pen colours: ink that reads on paper (the marker colours are too pale for writing). */
private val PENS = listOf(0x1A237E to R.string.color_blue, 0x000000 to R.string.color_black, 0xC62828 to R.string.color_red, 0x2E7D32 to R.string.color_green)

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
fun PdfViewerScreen(vm: AppViewModel, ref: DocRef, startPage: Int = 0) {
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
    var placing by remember { mutableStateOf<TextDraft?>(null) }
    var menu by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var forms by remember { mutableStateOf<List<FormField>?>(null) }
    // Highlights made, and saved highlights erased, not saved yet: applied together with «Guardar».
    // Kept in the saved state: if Android closes Matita in the background, the unsaved marks come back.
    val drafts = rememberSaveable(saver = DraftsSaver) { mutableStateListOf<Draft>() }
    var marker by rememberSaveable { mutableIntStateOf(MARKERS[0].first) }
    val erased = rememberSaveable(saver = ErasedSaver) { mutableStateListOf<Pair<Int, Int>>() } // (page, annotation index)
    val history = remember { mutableStateListOf<Step>() }
    val dirty = drafts.isNotEmpty() || erased.isNotEmpty()
    val draftFile = remember(ref.uri) { DraftStore.file(ctx, ref.uri) }
    fun clearEdits() { drafts.clear(); erased.clear(); history.clear(); draftFile.delete() }
    // Also on disk, per document: marks survive Android closing the app (the screen itself is not reopened then).
    LaunchedEffect(ref.uri) {
        if (drafts.isEmpty()) {
            val back = withContext(Dispatchers.IO) { DraftStore.read(draftFile) }
            if (back.isNotEmpty()) { back.forEach { drafts.add(it); history.add(Step.Added(it)) }; mode = Mode.HIGHLIGHT; vm.say(ctx.getString(R.string.pdf_marks_restored)) }
        }
    }
    LaunchedEffect(drafts.toList()) { withContext(Dispatchers.IO) { DraftStore.write(draftFile, drafts.toList()) } }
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
    // Reading extras: full screen, text selection, search, side panels, markup style.
    var chrome by remember { mutableStateOf(true) }
    var textSel by remember { mutableStateOf<TextSel?>(null) }
    var search by remember { mutableStateOf<SearchState?>(null) }
    var panel by remember { mutableStateOf<String?>(null) } // thumbs, outline, comments, goto
    var openLink by remember { mutableStateOf<String?>(null) }
    var showNote by remember { mutableStateOf<String?>(null) }
    var markStyle by rememberSaveable { mutableStateOf(io.matita.pdf.MarkStyle.HIGHLIGHT) }
    var pen by rememberSaveable { mutableIntStateOf(PENS[0].first) }
    val pencil = markStyle == io.matita.pdf.MarkStyle.INK
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current

    var revision by remember { mutableIntStateOf(0) } // bumped when the open copy is changed in place
    val prefs = remember { ctx.getSharedPreferences("pdf_viewer", android.content.Context.MODE_PRIVATE) }
    var look by remember { mutableStateOf(runCatching { PageLook.valueOf(prefs.getString("look", null) ?: "NORMAL") }.getOrDefault(PageLook.NORMAL)) }
    val screenView = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(Unit) { screenView.keepScreenOn = true; onDispose { screenView.keepScreenOn = false } }
    // The long explanation of a tool the first time; afterwards one line (tap it to read it all).
    val seenHints = remember { androidx.compose.runtime.mutableStateMapOf<Mode, Boolean>().apply { Mode.entries.forEach { put(it, prefs.getBoolean("hint_" + it.name, false)) } } }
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
                // The copy opens at the same page, not back at page 1.
                else { vm.say(ctx.getString(R.string.saved_copy_named, out.name)); vm.replace(Screen.Editor(out, page = list.firstVisibleItemIndex)) }
                onDone()
            }
            .onFailure { vm.say(friendlyError(ctx, it)) }
        busy = null
    }

    fun saveHighlights(then: () -> Unit = {}) {
        val items = drafts.map { io.matita.pdf.PdfHighlight(it.page, it.rects, it.rgb, it.style) }
        val remove = erased.toList()
        if (items.isEmpty() && remove.isEmpty()) { then(); return }
        apply(R.string.suffix_annotated, onDone = { clearEdits(); mode = Mode.READ; then() }) { input, out ->
            PdfTools.highlights(input, password, items, remove, null, out)
        }
    }

    /** Erases the highlight under a tap: one not saved yet first, otherwise a saved one. */
    fun eraseAt(d: PdfDoc, page: Int, u: Float, v: Float) {
        fun hit(rects: List<PdfRect>) = rects.any { r -> d.displayBox(page, r).let { f -> u in f.left - 0.015f..f.right + 0.015f && v in f.top - 0.015f..f.bottom + 0.015f } }
        val k = drafts.indexOfLast { it.page == page && hit(it.rects) }
        if (k >= 0) { val dr = drafts.removeAt(k); history.add(Step.ErasedDraft(dr, k)); return }
        val m = d.highlights(page).lastOrNull { (page to it.index) !in erased && hit(it.rects) } ?: return
        erased.add(page to m.index); history.add(Step.ErasedSaved(page to m.index))
    }

    /** Runs [action] now, or first asks whether to save the highlighting changes not saved yet. */
    fun leaveHighlight(action: () -> Unit) { if (!dirty) action() else askLeave = action }
    BackHandler(enabled = dirty) { askLeave = { vm.back() } }
    BackHandler(enabled = !dirty && mode != Mode.READ && placing == null) { mode = Mode.READ }

    val page by remember { derivedStateOf { list.firstVisibleItemIndex } }
    // Open where the reader left off (or where the previous copy was), and remember the page.
    var positioned by remember(ref) { mutableStateOf(false) }
    LaunchedEffect(doc) {
        val d = doc ?: return@LaunchedEffect
        if (!positioned) {
            positioned = true
            val target = (if (startPage > 0) startPage else LastPage.get(ctx, ref.uri)).coerceIn(0, d.pageCount - 1)
            if (target > 0) list.scrollToItem(target)
        }
    }
    LaunchedEffect(page, doc) { if (doc != null && positioned) LastPage.set(ctx, ref.uri, page) }
    // Full screen while reading: the system bars hide too; any tool brings everything back.
    val view = androidx.compose.ui.platform.LocalView.current
    val showChrome = chrome || mode != Mode.READ
    LaunchedEffect(showChrome) {
        (view.context as? android.app.Activity)?.window?.let { w ->
            val c = androidx.core.view.WindowCompat.getInsetsController(w, view)
            c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (showChrome) c.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) else c.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(Unit) { onDispose { (view.context as? android.app.Activity)?.window?.let { w -> androidx.core.view.WindowCompat.getInsetsController(w, view).show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) } } }
    androidx.activity.compose.BackHandler(enabled = textSel != null || search != null || !chrome) {
        when { textSel != null -> textSel = null; search != null -> { search = null; searchOpen = false }; else -> chrome = true }
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    var hOffset by remember { mutableFloatStateOf(0f) } // how far a zoomed page is moved to the left, in px

    Scaffold(
        topBar = {
            if (showChrome) TopAppBar(
                title = {
                    Column(Modifier.clickable(enabled = doc != null, onClickLabel = stringResource(R.string.go_to_page)) { panel = "goto" }) {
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
                                    val t = withContext(Dispatchers.IO) { runCatching { PdfTools.extractText(vm.io.open(ref), password, page until (doc?.pageCount ?: (page + 1))) }.getOrDefault("") }
                                    if (t.isBlank()) vm.say(ctx.getString(R.string.no_text_layer_viewer)) else tts.speak(t)
                                }
                            }
                            item(R.string.go_to_page) { panel = "goto" }
                            item(R.string.page_look) { panel = "look" }
                            item(R.string.pages_overview) { panel = "thumbs" }
                            if (doc?.outline?.isNotEmpty() == true) item(R.string.pdf_outline) { panel = "outline" }
                            if (doc?.comments()?.isNotEmpty() == true) item(R.string.pdf_comments) { panel = "comments" }
                            item(R.string.fill_form) {
                                scope.launch {
                                    forms = withContext(Dispatchers.IO) { runCatching { PdfTools.formFields(vm.io.open(ref), password) }.getOrDefault(emptyList()) }
                                    if (forms!!.isEmpty()) { forms = null; vm.say(ctx.getString(R.string.no_form)) }
                                }
                            }
                            item(R.string.tool_organize) { vm.go(Screen.PdfTool(PdfToolKind.ORGANIZE, listOf(ref), password)) }
                            item(R.string.tool_extract_text) { vm.go(Screen.PdfTool(PdfToolKind.EXTRACT_TEXT, listOf(ref), password)) }
                            item(R.string.tool_protect) { vm.go(Screen.PdfTool(PdfToolKind.PROTECT, listOf(ref), password)) }
                            item(R.string.tool_compress) { vm.go(Screen.PdfTool(PdfToolKind.COMPRESS, listOf(ref), password)) }
                            item(R.string.tool_pdf_to_images) { vm.go(Screen.PdfTool(PdfToolKind.PDF_TO_IMAGES, listOf(ref), password)) }
                            item(R.string.print) { doc?.plainFile?.let { Printing.printFile(ctx, it, ref.name) } ?: Printing.printPdf(ctx, ref, vm.io) }
                            item(R.string.share) { ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(ref)), ctx.getString(R.string.share_with))) }
                        }
                    }
                },
            )
        },
        bottomBar = {
            placing?.let { tp ->
                // Added text waits here: drag it on the page, change it, or write it in.
                Surface(tonalElevation = 3.dp, modifier = Modifier.navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.text_drag_hint), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { placing = null }) { Text(stringResource(R.string.cancel)) }
                        TextButton(onClick = { pending = Triple(tp.page, tp.u, tp.v) }) { Text(stringResource(R.string.edit)) }
                        Button(onClick = {
                            val d = doc ?: return@Button
                            val (x, y) = d.toPdf(tp.page, tp.u, tp.v)
                            placing = null
                            apply(R.string.suffix_edited) { input, out -> PdfTools.addText(input, password, tp.page, x, y, tp.text, tp.sizePt, tp.rgb, out) }
                        }) { Text(stringResource(R.string.done)) }
                    }
                }
                return@Scaffold
            }
            textSel?.let { sel ->
                // Selected text: copy it, mark it, or send it.
                Surface(tonalElevation = 3.dp, modifier = Modifier.navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(sel.text)); vm.say(ctx.getString(R.string.copied)); textSel = null }) {
                            Icon(Icons.Outlined.ContentCopy, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.copy)) }
                        TextButton(onClick = {
                            Draft(sel.page, sel.rects, marker, if (pencil) io.matita.pdf.MarkStyle.HIGHLIGHT else markStyle).let { drafts.add(it); history.add(Step.Added(it)) }
                            textSel = null; saveHighlights()
                        }) { Icon(Icons.Outlined.BorderColor, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.highlight)) }
                        TextButton(onClick = {
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, sel.text), ctx.getString(R.string.share_with))); textSel = null
                        }) { Icon(Icons.Outlined.Share, null); Spacer(Modifier.size(6.dp)); Text(stringResource(R.string.share)) }
                        IconButton(onClick = { textSel = null }) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
                    }
                }
                return@Scaffold
            }
            if (showChrome) Surface(tonalElevation = 3.dp, modifier = Modifier.navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    @Composable fun t(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, active: Boolean? = null, onClick: () -> Unit) =
                        TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 56.dp)
                            .then(if (active != null) Modifier.semantics { selected = active } else Modifier).background(if (active == true) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, MaterialTheme.shapes.medium)) {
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
                    if (!simple) t(Icons.Outlined.ViewQuilt, R.string.pages) { leaveHighlight { vm.go(Screen.PdfTool(PdfToolKind.ORGANIZE, listOf(ref), password)) } }
                    t(Icons.AutoMirrored.Outlined.VolumeUp, if (tts.speaking) R.string.stop_reading else R.string.read_aloud) {
                        if (tts.speaking) tts.stop() else scope.launch {
                            val t = withContext(Dispatchers.IO) { runCatching { PdfTools.extractText(vm.io.open(ref), password, page until (doc?.pageCount ?: (page + 1))) }.getOrDefault("") }
                            if (t.isBlank()) vm.say(ctx.getString(R.string.no_text_layer_viewer)) else tts.speak(t)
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
                val hint = stringResource(when (mode) { Mode.HIGHLIGHT -> if (pencil) R.string.mode_pen_hint else if (savesHere) R.string.mode_highlight_hint_here else R.string.mode_highlight_hint; Mode.COMMENT -> R.string.mode_comment_hint; else -> R.string.mode_text_hint })
                var hintOpen by remember(mode) { mutableStateOf(seenHints[mode] != true) }
                LaunchedEffect(mode) { if (seenHints[mode] != true) { seenHints[mode] = true; prefs.edit().putBoolean("hint_" + mode.name, true).apply() } }
                @Composable fun Hint(m: Modifier) = Text(hint, m.clickable(onClickLabel = stringResource(R.string.show_more)) { hintOpen = !hintOpen },
                    style = MaterialTheme.typography.bodyMedium, maxLines = if (hintOpen) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                @Composable fun colors() {
                    // The marker colour for the next highlights (or the pen's ink).
                    for ((rgb, name) in if (pencil) PENS else MARKERS) {
                        val selected = rgb == (if (pencil) pen else marker)
                        Box(Modifier.size(44.dp).clickable(role = androidx.compose.ui.semantics.Role.RadioButton, onClickLabel = stringResource(name)) { if (pencil) pen = rgb else marker = rgb }
                            .semantics { contentDescription = ctx.getString(name); this.selected = selected },
                            contentAlignment = Alignment.Center) {
                            Box(Modifier.size(if (selected) 30.dp else 24.dp).background(Color(0xFF000000.toInt() or rgb), androidx.compose.foundation.shape.CircleShape)
                                .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.onSecondaryContainer else Color(0x55000000), androidx.compose.foundation.shape.CircleShape))
                        }
                    }
                }
                @Composable fun styles() {
                    // Marker, underline or strike-through (all of them real annotations other readers show).
                    for ((st, label) in listOf(io.matita.pdf.MarkStyle.HIGHLIGHT to R.string.mark_highlight, io.matita.pdf.MarkStyle.UNDERLINE to R.string.mark_underline, io.matita.pdf.MarkStyle.STRIKE to R.string.mark_strike, io.matita.pdf.MarkStyle.INK to R.string.mark_pen)) {
                        androidx.compose.material3.FilterChip(markStyle == st, { markStyle = st }, { Text(stringResource(label)) }, modifier = Modifier.padding(end = 6.dp),
                            // The bar is already the chip's default selected colour: make the chosen tool stand out.
                            colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary))
                    }
                }
                @Composable fun actions() {
                    TextButton(onClick = { undo() }, enabled = history.isNotEmpty()) { Text(stringResource(R.string.undo)) }
                    Button(onClick = { saveHighlights() }, enabled = dirty, modifier = Modifier.padding(end = 8.dp)) { Text(stringResource(R.string.save)) }
                }
                BoxWithConstraints {
                    // Narrow (portrait): buttons under the hint, so the hint is not squeezed into a tall column.
                    if (mode == Mode.HIGHLIGHT && maxWidth < 600.dp) Column {
                        Hint(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp))
                        Row(Modifier.padding(start = 12.dp, top = 6.dp).horizontalScroll(rememberScrollState())) { styles() }
                        Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            colors(); Spacer(Modifier.weight(1f)); actions()
                        }
                    } else if (mode == Mode.HIGHLIGHT && maxWidth < 1200.dp) Column {
                        // Phone in landscape: the hint on one wide line, the tools on the next (a tall bar would hide the page).
                        Hint(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp))
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { styles(); colors() }
                            actions()
                        }
                    } else Row(verticalAlignment = Alignment.CenterVertically) {
                        Hint(Modifier.weight(1f).padding(12.dp))
                        if (mode == Mode.HIGHLIGHT) { styles(); colors(); Spacer(Modifier.size(8.dp)); actions() }
                    }
                }
            }
            if (searchOpen) PdfSearch(vm, ref, password, onState = { st ->
                search = st
                st?.hits?.getOrNull(st.current)?.let { (p, _) -> scope.launch { if (list.firstVisibleItemIndex != p) list.animateScrollToItem(p) } }
            }, onClose = { searchOpen = false; search = null })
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
                            PdfPage(d, i, (widthPx * renderStep).roundToInt(), mode, look = look,
                                saved = d.highlights(i).filter { (i to it.index) !in erased },
                                drafts = drafts.filter { it.page == i }.map { Triple(it.rects, it.rgb, it.style) }, marker = marker,
                                selected = textSel?.takeIf { it.page == i }?.rects,
                                search = search,
                                onTap = { u, v ->
                                    when (mode) {
                                        Mode.COMMENT, Mode.TEXT -> pending = Triple(i, u, v)
                                        Mode.HIGHLIGHT -> eraseAt(d, i, u, v)
                                        Mode.READ -> {
                                            // A link opens, a note shows its text; anywhere else toggles full screen.
                                            val link = d.linkAt(i, u, v)
                                            val note = d.noteAt(i, u, v)
                                            when {
                                                textSel != null -> textSel = null
                                                link?.page != null -> scope.launch { list.animateScrollToItem(link.page!!) }
                                                link?.uri != null -> openLink = link.uri
                                                note != null -> showNote = note.text ?: ""
                                                else -> chrome = !chrome
                                            }
                                        }
                                    }
                                },
                                onDoubleTap = { u, v ->
                                    // Double tap: zoom in on that spot, or back to the whole page.
                                    if (zoom > 1.05f) { zoom = 1f; hOffset = 0f }
                                    else {
                                        val z = 2.5f
                                        zoom = z
                                        hOffset = (u * widthPx * z - u * widthPx).coerceIn(0f, widthPx * (z - 1f))
                                        val pageH = widthPx * z * d.ratio(i)
                                        scope.launch { list.scrollToItem(i, (v * pageH - list.layoutInfo.viewportSize.height / 2f).roundToInt().coerceAtLeast(0)) }
                                    }
                                },
                                placing = placing, onMovePlacing = { du, dv -> placing = placing?.let { it.copy(u = (it.u + du).coerceIn(0f, 0.98f), v = (it.v + dv).coerceIn(0.02f, 1f)) } },
                                onSelection = { rects, text -> textSel = if (rects.isEmpty() || text.isBlank()) null else TextSel(i, rects, text) },
                                pencil = pencil, penColor = pen,
                                onHighlight = { rects -> if (mode == Mode.HIGHLIGHT && rects.isNotEmpty()) Draft(i, rects, if (pencil) pen else marker, markStyle).let { drafts.add(it); history.add(Step.Added(it)) } })
                            Spacer(Modifier.size(8.dp))
                        }
                    }
                    if (d.pageCount > 4) FastScroller(d.pageCount, page, Modifier.align(Alignment.CenterEnd)) { p -> scope.launch { list.scrollToItem(p) } }
                    }
                }
            }
        }
    }

    pending?.let { (pageIndex, u, v) ->
        val editing = placing?.takeIf { mode == Mode.TEXT || it.page == pageIndex }
        var text by remember { mutableStateOf(editing?.text ?: "") }
        var sizePt by remember { mutableFloatStateOf(editing?.sizePt ?: 12f) }
        var ink by remember { mutableIntStateOf(editing?.rgb ?: 0x000000) }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(if (mode == Mode.COMMENT && editing == null) R.string.comment else R.string.add_text)) },
            text = {
                Column {
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp))
                    if (mode == Mode.TEXT || editing != null) {
                        // Size and colour of the added text, like a pen on paper.
                        Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                            for (pt in listOf(10f, 12f, 16f, 22f, 30f)) androidx.compose.material3.FilterChip(sizePt == pt, { sizePt = pt }, { Text(pt.toInt().toString()) }, modifier = Modifier.padding(end = 6.dp))
                        }
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            for ((rgb, name) in listOf(0x000000 to R.string.color_black, 0x1565C0 to R.string.color_blue, 0xC62828 to R.string.color_red, 0x2E7D32 to R.string.color_green)) {
                                Box(Modifier.size(44.dp).clickable(onClickLabel = stringResource(name)) { ink = rgb }, contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(if (ink == rgb) 30.dp else 24.dp).background(Color(0xFF000000.toInt() or rgb), androidx.compose.foundation.shape.CircleShape)
                                        .border(if (ink == rgb) 3.dp else 0.dp, MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.CircleShape))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = text.isNotBlank(), onClick = {
                    val d = doc ?: return@Button
                    val (x, y) = d.toPdf(pageIndex, u, v)
                    val isComment = mode == Mode.COMMENT && editing == null
                    val alias = vm.profile.value.alias.ifBlank { null }
                    pending = null
                    if (isComment) apply(R.string.suffix_annotated) { input, out -> PdfTools.addComment(input, password, pageIndex, x, y, text, alias, out) }
                    else placing = TextDraft(pageIndex, u, v, text, sizePt, ink)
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
                            FormField.Kind.TEXT -> OutlinedTextField(values[f.name].orEmpty(), { values[f.name] = it }, label = { Text(f.label) }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                            FormField.Kind.CHECKBOX -> Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(values[f.name] == "true", { values[f.name] = it.toString() }); Text(f.label)
                            }
                            FormField.Kind.CHOICE, FormField.Kind.RADIO -> Column(Modifier.padding(vertical = 4.dp)) {
                                Text(f.label, style = MaterialTheme.typography.labelLarge)
                                f.options.forEach { o ->
                                    Row(Modifier.fillMaxWidth().clickable { values[f.name] = o }.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                                        androidx.compose.material3.RadioButton(values[f.name] == o, null); Spacer(Modifier.size(8.dp)); Text(o)
                                    }
                                }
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
    showNote?.let { t ->
        AlertDialog(onDismissRequest = { showNote = null }, title = { Text(stringResource(R.string.comment)) },
            text = { Text(t.ifBlank { stringResource(R.string.note_empty) }, style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(onClick = { showNote = null }) { Text(stringResource(R.string.close)) } })
    }
    openLink?.let { url ->
        // Web links are confirmed first: a document must not send anyone anywhere unasked.
        AlertDialog(onDismissRequest = { openLink = null }, title = { Text(stringResource(R.string.open_link_q)) },
            text = { Text(url, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { Button(onClick = { openLink = null; io.matita.app.update.openLink(ctx, url) }) { Text(stringResource(R.string.open)) } },
            dismissButton = { TextButton(onClick = { openLink = null }) { Text(stringResource(R.string.cancel)) } })
    }
    doc?.let { d ->
        when (panel) {
            "look" -> AlertDialog(
                onDismissRequest = { panel = null },
                title = { Text(stringResource(R.string.page_look)) },
                text = {
                    Column {
                        PageLook.entries.forEach { l ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = androidx.compose.ui.semantics.Role.RadioButton) {
                                look = l; prefs.edit().putString("look", l.name).apply(); panel = null
                            }, verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.RadioButton(look == l, null); Spacer(Modifier.size(12.dp)); Text(stringResource(l.label))
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { panel = null }) { Text(stringResource(R.string.close)) } },
            )
            "goto" -> io.matita.app.ui.common.TextInputDialog(stringResource(R.string.go_to_page), "", stringResource(R.string.page_number_of, d.pageCount), stringResource(R.string.go),
                onConfirm = { t -> t.trim().toIntOrNull()?.takeIf { it in 1..d.pageCount }?.let { p -> scope.launch { list.scrollToItem(p - 1) } } ?: vm.say(ctx.getString(R.string.page_number_bad, d.pageCount)) },
                onDismiss = { panel = null })
            "thumbs" -> androidx.compose.material3.ModalBottomSheet(onDismissRequest = { panel = null }) {
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Adaptive(104.dp),
                    Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(horizontal = 12.dp),
                    state = androidx.compose.foundation.lazy.grid.rememberLazyGridState(initialFirstVisibleItemIndex = page),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(d.pageCount) { i -> PageThumb(d, i, i == page) { panel = null; scope.launch { list.scrollToItem(i) } } }
                }
                Spacer(Modifier.size(24.dp))
            }
            "outline" -> androidx.compose.material3.ModalBottomSheet(onDismissRequest = { panel = null }) {
                LazyColumn(Modifier.heightIn(max = 560.dp)) {
                    items(d.outline) { o ->
                        ListItem(headlineContent = { Text(o.title.ifBlank { "…" }) }, trailingContent = { Text((o.page + 1).toString()) },
                            modifier = Modifier.clickable { panel = null; scope.launch { list.scrollToItem(o.page) } }.padding(start = (o.level * 16).dp))
                    }
                }
            }
            "comments" -> androidx.compose.material3.ModalBottomSheet(onDismissRequest = { panel = null }) {
                LazyColumn(Modifier.heightIn(max = 560.dp)) {
                    items(d.comments()) { (p, m) ->
                        ListItem(headlineContent = { Text(m.text.orEmpty(), maxLines = 3) }, supportingContent = { Text(stringResource(R.string.page_n, p + 1)) },
                            modifier = Modifier.clickable { panel = null; scope.launch { list.scrollToItem(p) } })
                    }
                }
            }
        }
    }
    if (askPassword) PasswordDialog(wrong = wrongPassword, onOk = { askPassword = false; password = it }, onCancel = { askPassword = false; vm.back() })
    busy?.let { BusyOverlay(it) }
}

@Composable
private fun PdfPage(
    d: PdfDoc, i: Int, widthPx: Int, mode: Mode, saved: List<io.matita.pdf.PdfMark>, drafts: List<Triple<List<PdfRect>, Int, io.matita.pdf.MarkStyle>>, marker: Int,
    selected: List<PdfRect>?, search: SearchState?,
    placing: TextDraft? = null, onMovePlacing: (Float, Float) -> Unit = { _, _ -> }, look: PageLook = PageLook.NORMAL,
    pencil: Boolean = false, penColor: Int = 0,
    onTap: (Float, Float) -> Unit, onDoubleTap: (Float, Float) -> Unit, onSelection: (List<PdfRect>, String) -> Unit, onHighlight: (List<PdfRect>) -> Unit,
) {
    // Keep showing the previous picture while a sharper one is rendered after zooming.
    var bmp by remember(i) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(d, i, widthPx) { withContext(Dispatchers.IO) { runCatching { d.render(i, widthPx) }.getOrNull() }?.let { bmp = it } }
    // With TalkBack on, the page is read with its text, not just its number.
    // Only for a screen reader: reading every page's text costs time while scrolling.
    val a11y = LocalContext.current.let { c -> remember { (c.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager).isTouchExplorationEnabled } }
    var spoken by remember(d, i) { mutableStateOf("") }
    if (a11y) LaunchedEffect(d, i) { spoken = withContext(Dispatchers.IO) { runCatching { d.loadText(i); d.selectedText(i, 0f, 0f, 1f, 1f).orEmpty() }.getOrDefault("") } }
    // The page's text: the highlighter follows words and lines, selection and search need it too.
    var textReady by remember(d, i) { mutableStateOf(false) }
    LaunchedEffect(d, i, mode, search?.query) { if (mode == Mode.HIGHLIGHT || search != null) { withContext(Dispatchers.IO) { d.loadText(i) }; textReady = true } }
    val scope = rememberCoroutineScope()
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragNow by remember { mutableStateOf<Offset?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var inkNow by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    // Text under the finger (null = no text there: plain rectangle, e.g. a scan).
    val selection = remember(dragStart, dragNow, boxSize, textReady) {
        val a = dragStart; val b = dragNow
        if (a == null || b == null || boxSize.width == 0) null
        else d.textSelection(i, a.x / boxSize.width, a.y / boxSize.height, b.x / boxSize.width, b.y / boxSize.height)
    }
    val matches = remember(search?.query, textReady) { if (search == null || !textReady) emptyList() else d.find(i, search.query) }
    val currentMatch = search?.hits?.getOrNull(search.current)?.takeIf { it.first == i }?.second
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f / d.ratio(i)).background(Color.White)
        .onSizeChanged { boxSize = it }
        .pointerInput(mode) {
            if (mode == Mode.COMMENT || mode == Mode.TEXT) detectTapGestures { o -> onTap(o.x / size.width, o.y / size.height) }
        }
        .pointerInput(mode) {
            // Reading: tap, double tap, and press-and-hold then drag to select text.
            if (mode == Mode.READ) awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val res = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.count { it.pressed } >= 2) return@withTimeoutOrNull "multi"
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "multi"
                        if (!c.pressed) return@withTimeoutOrNull "up"
                        if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull "move"
                    }
                    @Suppress("UNREACHABLE_CODE") "up"
                }
                val u = down.position.x / size.width; val v = down.position.y / size.height
                when (res) {
                    "up" -> {
                        val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown(requireUnconsumed = false) }
                        if (second != null && (second.position - down.position).getDistance() < viewConfiguration.touchSlop * 4) { waitForUpOrCancellation(); onDoubleTap(u, v) }
                        else onTap(u, v)
                    }
                    null -> {
                        scope.launch { withContext(Dispatchers.IO) { d.loadText(i) }; textReady = true }
                        selecting = true; dragStart = down.position; dragNow = down.position
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            dragNow = c.position; c.consume()
                        }
                        val a = dragStart; val b = dragNow
                        selecting = false; dragStart = null; dragNow = null
                        if (a != null && b != null) {
                            val w = size.width.toFloat(); val h = size.height.toFloat()
                            scope.launch {
                                withContext(Dispatchers.IO) { d.loadText(i) }; textReady = true
                                val rects = d.textSelection(i, a.x / w, a.y / h, b.x / w, b.y / h).orEmpty()
                                onSelection(rects, d.selectedText(i, a.x / w, a.y / h, b.x / w, b.y / h).orEmpty())
                            }
                        }
                    }
                    else -> {}
                }
            }
        }
        .pointerInput(mode) {
            if (mode == Mode.HIGHLIGHT && pencil) awaitEachGesture {
                // Pen: the line follows the finger from where it lands; a tap (no movement) erases instead.
                val down = awaitFirstDown()
                val pts = mutableListOf(down.position)
                var moved = false
                while (true) {
                    val e = awaitPointerEvent()
                    if (e.changes.count { it.pressed } >= 2) { inkNow = emptyList(); return@awaitEachGesture }
                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    if (!moved && (c.position - down.position).getDistance() < viewConfiguration.touchSlop / 2) continue
                    moved = true
                    pts += c.position; c.consume(); inkNow = pts.toList()
                }
                inkNow = emptyList()
                if (!moved) onTap(down.position.x / size.width, down.position.y / size.height)
                else {
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    // Fewer points for the file: drop those closer than ~1 px to the previous one.
                    val kept = pts.fold(mutableListOf<Offset>()) { acc, p -> if (acc.isEmpty() || (p - acc.last()).getDistance() > 1.5f) acc += p; acc }
                    onHighlight(kept.map { p -> val (x, y) = d.toPdf(i, p.x / w, p.y / h); PdfRect(x, y, 0f, 0f) })
                }
            } else if (mode == Mode.HIGHLIGHT) awaitEachGesture {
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
                    // A stroke made before the page's text arrived still snaps to the words: wait for the text.
                    scope.launch {
                        withContext(Dispatchers.IO) { d.loadText(i) }; textReady = true
                        val rects = d.textSelection(i, a.x / w, a.y / h, b.x / w, b.y / h)
                            ?: listOf(d.toPdfRect(i, a.x / w, a.y / h, b.x / w, b.y / h))
                        onHighlight(rects)
                    }
                }
            }
        },
    ) {
        val pageLabel = stringResource(R.string.page_n, i + 1)
        bmp?.let { Image(it.asImageBitmap(), if (spoken.isBlank()) pageLabel else "$pageLabel. $spoken", Modifier.fillMaxSize(), colorFilter = look.filter) }
            ?: CircularProgressIndicator(Modifier.align(Alignment.Center))
        placing?.takeIf { it.page == i }?.let { tp ->
            // Same size as it will have on paper: points → pixels of this page as displayed.
            val g = d.geometry.getOrNull(i)
            val pageWidthPt = g?.let { if (((it.rotation % 360) + 360) % 360 % 180 == 0) it.w else it.h } ?: 595f
            val pxPerPt = boxSize.width / pageWidthPt
            val fontPx = tp.sizePt * pxPerPt
            val density = LocalDensity.current
            val pad = with(density) { 4.dp.toPx() }
            Text(tp.text, color = Color(0xFF000000.toInt() or tp.rgb),
                fontSize = with(density) { fontPx.toSp() }, lineHeight = with(density) { (fontPx * 1.2f).toSp() },
                fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif,
                modifier = Modifier
                    // The tap point is where the first line sits (its baseline), as in the saved PDF.
                    .offset { IntOffset((tp.u * boxSize.width - pad).roundToInt(), (tp.v * boxSize.height - fontPx * 0.93f - pad).roundToInt()) }
                    .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
                    .padding(4.dp)
                    .pointerInput(boxSize) {
                        detectDragGestures { c, amount -> c.consume(); onMovePlacing(amount.x / boxSize.width, amount.y / boxSize.height) }
                    })
        }
        // Saved marks and the ones not saved yet: a marker over the text, or a line under / through it.
        if (saved.isNotEmpty() || drafts.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
            fun mark(r: PdfRect, color: Color, style: io.matita.pdf.MarkStyle) {
                val f = d.displayBox(i, r)
                val l = f.left * size.width; val t = f.top * size.height; val w = f.width() * size.width; val h = f.height() * size.height
                when (style) {
                    io.matita.pdf.MarkStyle.HIGHLIGHT -> drawRect(color, Offset(l, t), androidx.compose.ui.geometry.Size(w, h), blendMode = BlendMode.Multiply)
                    io.matita.pdf.MarkStyle.UNDERLINE -> drawLine(color.copy(alpha = 1f).darker(), Offset(l, t + h * 0.95f), Offset(l + w, t + h * 0.95f), (h * 0.08f).coerceAtLeast(2f))
                    io.matita.pdf.MarkStyle.STRIKE -> drawLine(color.copy(alpha = 1f).darker(), Offset(l, t + h * 0.55f), Offset(l + w, t + h * 0.55f), (h * 0.08f).coerceAtLeast(2f))
                    io.matita.pdf.MarkStyle.INK -> {}
                }
            }
            fun stroke(pts: List<PdfRect>, color: Color) {
                val o = pts.map { p -> d.displayBox(i, p).let { f -> Offset(f.left * size.width, f.top * size.height) } }
                val w = io.matita.pdf.INK_WIDTH_PT * size.width / pageWidthPt(d, i)
                if (o.size == 1) drawCircle(color, w / 2, o[0])
                else drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(o[0].x, o[0].y); o.drop(1).forEach { lineTo(it.x, it.y) } }, color,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
            for (m in saved) if (m.style == io.matita.pdf.MarkStyle.INK) stroke(m.rects, Color(0xFF000000.toInt() or m.rgb)) else for (r in m.rects) mark(r, Color(0xFF000000.toInt() or m.rgb), m.style)
            for ((rects, rgb, style) in drafts) if (style == io.matita.pdf.MarkStyle.INK) stroke(rects, Color(0xFF000000.toInt() or rgb)) else for (r in rects) mark(r, Color(0xFF000000.toInt() or rgb), style)
        }
        // The pen line being drawn right now.
        if (inkNow.size > 1) Canvas(Modifier.fillMaxSize()) {
            val w = io.matita.pdf.INK_WIDTH_PT * size.width / pageWidthPt(d, i)
            drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(inkNow[0].x, inkNow[0].y); inkNow.drop(1).forEach { lineTo(it.x, it.y) } }, Color(0xFF000000.toInt() or penColor),
                style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
        // Search results on this page: all of them in yellow, the current one in orange.
        if (matches.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
            matches.forEachIndexed { k, rects ->
                val c = if (k == currentMatch) Color(0xFFFF9800) else Color(0xFFFFEB3B)
                for (r in rects) { val f = d.displayBox(i, r); drawRect(c, Offset(f.left * size.width, f.top * size.height), androidx.compose.ui.geometry.Size(f.width() * size.width, f.height() * size.height), blendMode = BlendMode.Multiply) }
            }
        }
        // Selected text (while dragging, and after letting go until it is used or dismissed).
        val sel = if (selecting) selection else selected
        if (sel != null) Canvas(Modifier.fillMaxSize()) {
            for (r in sel) { val f = d.displayBox(i, r); drawRect(Color(0x553D7BFD), Offset(f.left * size.width, f.top * size.height), androidx.compose.ui.geometry.Size(f.width() * size.width, f.height() * size.height)) }
        }
        val a = dragStart; val b = dragNow
        if (!selecting && a != null && b != null) {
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

/** How pages are shown: as printed, light on dark for the night, or warm paper. */
enum class PageLook(val label: Int, val filter: androidx.compose.ui.graphics.ColorFilter?) {
    NORMAL(R.string.page_look_normal, null),
    NIGHT(R.string.page_look_night, androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
        -0.85f, 0f, 0f, 0f, 235f,
        0f, -0.85f, 0f, 0f, 235f,
        0f, 0f, -0.85f, 0f, 235f,
        0f, 0f, 0f, 1f, 0f)))),
    SEPIA(R.string.page_look_sepia, androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
        0.393f * 0.9f, 0.769f * 0.9f, 0.189f * 0.9f, 0f, 20f,
        0.349f * 0.9f, 0.686f * 0.9f, 0.168f * 0.9f, 0f, 12f,
        0.272f * 0.9f, 0.534f * 0.9f, 0.131f * 0.9f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f)))),
}

private fun Color.darker() = Color(red * 0.7f, green * 0.7f, blue * 0.7f, 1f)

/** Width of a page as displayed, in points (rotation applied). */
private fun pageWidthPt(d: PdfDoc, i: Int): Float = d.geometry.getOrNull(i)?.let { if (((it.rotation % 360) + 360) % 360 % 180 == 0) it.w else it.h } ?: 595f

/** A small picture of a page for the overview grid; the current page is outlined. */
@Composable
private fun PageThumb(d: PdfDoc, i: Int, current: Boolean, onClick: () -> Unit) {
    var bmp by remember(d, i) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(d, i) { bmp = withContext(Dispatchers.IO) { runCatching { d.render(i, 260) }.getOrNull() } }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f / d.ratio(i)).background(Color.White)
            .border(if (current) 3.dp else 1.dp, if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
        }
        Text((i + 1).toString(), style = MaterialTheme.typography.labelMedium, fontWeight = if (current) androidx.compose.ui.text.font.FontWeight.Bold else null)
    }
}

/** A handle on the right edge to fly through long documents, with the page number while dragging. */
@Composable
private fun FastScroller(count: Int, page: Int, modifier: Modifier, onPage: (Int) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var heightPx by remember { mutableIntStateOf(1) }
    var shown by remember { mutableIntStateOf(page) }
    val frac = (if (dragging) shown else page).toFloat() / (count - 1).coerceAtLeast(1)
    val density = LocalDensity.current
    Box(modifier.fillMaxHeight().width(36.dp).onSizeChanged { heightPx = it.height }
        .pointerInput(count) {
            awaitEachGesture {
                val down = awaitFirstDown()
                fun at(y: Float) = ((y / heightPx) * count).toInt().coerceIn(0, count - 1)
                dragging = true; shown = at(down.position.y); onPage(shown); down.consume()
                while (true) {
                    val ev = awaitPointerEvent(); val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    val p = at(c.position.y); if (p != shown) { shown = p; onPage(p) }; c.consume()
                }
                dragging = false
            }
        }
        .semantics { contentDescription = "${page + 1} / $count" }) {
        val thumbH = 44.dp
        val y = with(density) { ((heightPx - thumbH.toPx()) * frac).toDp() }
        Box(Modifier.offset(y = y).align(Alignment.TopEnd).padding(end = 4.dp).size(10.dp, thumbH)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (dragging) 0.9f else 0.45f), MaterialTheme.shapes.small))
        if (dragging) Surface(color = MaterialTheme.colorScheme.inverseSurface, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.offset(x = (-64).dp, y = y).align(Alignment.TopEnd)) {
            Text("${shown + 1} / $count", color = MaterialTheme.colorScheme.inverseOnSurface, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
}

/**
 * Search like a reader's: every match counted ("3 / 12"), ▲ ▼ to move between them,
 * matches marked on the pages, capitals and accents ignored ("canción" finds "CANCION").
 */
@Composable
private fun PdfSearch(vm: AppViewModel, ref: DocRef, password: String?, onState: (SearchState?) -> Unit, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var pages by remember { mutableStateOf<List<String>?>(null) }
    var current by remember { mutableIntStateOf(0) }
    LaunchedEffect(ref) { pages = withContext(Dispatchers.IO) { runCatching { PdfTools.pageTexts(vm.io.open(ref), password) }.getOrDefault(emptyList()) } }
    fun fold(t: String) = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("\\s+"), " ")
    val folded = remember(pages) { pages?.map { fold(it) } }
    val hits = remember(q, folded) {
        val k = fold(q).trim()
        if (k.length < 2 || folded == null) emptyList() else folded.flatMapIndexed { p, t ->
            var n = 0; var at = t.indexOf(k); val out = mutableListOf<Pair<Int, Int>>()
            while (at >= 0) { out += p to n++; at = t.indexOf(k, at + k.length) }
            out
        }
    }
    LaunchedEffect(hits) { current = 0; onState(if (hits.isEmpty()) null else SearchState(q.trim(), hits, 0)) }
    fun go(step: Int) { if (hits.isNotEmpty()) { current = (current + step + hits.size) % hits.size; onState(SearchState(q.trim(), hits, current)) } }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Surface(tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(q, { q = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                placeholder = { Text(stringResource(R.string.find_in_pdf)) },
                supportingText = when {
                    pages == null -> ({ Text(stringResource(R.string.indexing)) })
                    pages!!.isNotEmpty() && pages!!.all { it.isBlank() } -> ({ Text(stringResource(R.string.no_text_layer_viewer)) })
                    else -> null
                },
                trailingIcon = { if (q.length >= 2) Text(if (hits.isEmpty()) "0" else "${current + 1}/${hits.size}", Modifier.padding(end = 12.dp), style = MaterialTheme.typography.labelLarge) },
                keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { go(1) }))
            IconButton(onClick = { go(-1) }, enabled = hits.size > 1) { Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.previous)) }
            IconButton(onClick = { go(1) }, enabled = hits.size > 1) { Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.next)) }
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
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
