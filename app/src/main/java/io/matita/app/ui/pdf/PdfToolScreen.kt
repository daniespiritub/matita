// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.pdf

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import kotlinx.coroutines.ensureActive
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.BusyOverlay
import io.matita.app.ui.common.MatitaTopBar
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.common.humanSize
import io.matita.app.ui.editor.rememberTts
import io.matita.app.ui.editor.slides.SlideRenderer
import io.matita.app.ui.editor.text.PdfExport
import io.matita.app.ui.editor.withExtension
import io.matita.app.ui.home.FormatBadge
import io.matita.app.ui.home.OPENABLE_MIMES
import io.matita.app.ui.nav.PdfToolKind
import io.matita.app.ui.nav.Screen
import io.matita.engine.format.DocFamily
import io.matita.engine.format.DocFormat
import io.matita.engine.sheet.SheetSession
import io.matita.engine.slides.SlidesSession
import io.matita.engine.text.PlainText
import io.matita.engine.word.WordSession
import io.matita.pdf.PagePlan
import io.matita.pdf.PdfTools
import io.matita.pdf.WrongPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.poi.ss.util.CellRangeAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PageItem(val source: Int, val rotation: Int = 0, val deleted: Boolean = false, val selected: Boolean = false, val crop: io.matita.pdf.PageCrop? = null)

@Composable
fun PdfToolScreen(vm: AppViewModel, screen: Screen.PdfTool) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val kind = screen.kind
    val inputs = remember { mutableStateListOf<DocRef>().apply { addAll(screen.refs) } }
    var results by remember { mutableStateOf<List<DocRef>>(emptyList()) }
    var info by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    // The password typed in the viewer comes along: it is not asked again for every tool.
    var password by remember { mutableStateOf(screen.password) }
    var progress by remember { mutableStateOf<String?>(null) }
    var askPassword by remember { mutableStateOf<(() -> Unit)?>(null) }

    val multi = kind == PdfToolKind.MERGE || kind == PdfToolKind.IMAGES_TO_PDF
    val mimes = when (kind) {
        PdfToolKind.IMAGES_TO_PDF -> arrayOf("image/*")
        PdfToolKind.TO_PDF -> OPENABLE_MIMES + "image/*"
        else -> arrayOf(DocFormat.PDF.mime)
    }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> inputs.addAll(uris.map { vm.io.refFor(it) }) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { inputs.clear(); inputs.add(vm.io.refFor(it)); password = null; info = null } }
    val pick = { if (multi) pickMany.launch(mimes) else pickOne.launch(mimes) }
    LaunchedEffect(Unit) { if (inputs.isEmpty()) pick() }

    // Merging: one password per protected file, asked naming the file.
    val mergePasswords = remember { mutableStateMapOf<String, String>() }
    var askMerge by remember { mutableStateOf<Pair<Int, () -> Unit>?>(null) }
    var mergeWrong by remember { mutableStateOf(false) }

    /**
     * Runs a job off the main thread; asks for the PDF password and retries when needed.
     * [onWrongPassword] replaces the dialog when the password was typed on the screen itself
     * (asking again in a dialog would retry with the same wrong one forever).
     */
    fun run(onWrongPassword: (() -> Unit)? = null, block: suspend () -> List<DocRef>) {
        job = scope.launch {
            busy = true; progress = null
            val started = System.currentTimeMillis() - 1000
            try {
                results = withContext(Dispatchers.IO) { block() }
                results.filterNot { r -> r.uri.startsWith("lib:") && vm.library.resolve(r.uri.removePrefix("lib:")).isDirectory }.forEach { vm.library.recordOpened(it.uri, it.name, it.mime) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Cancelled: whatever the job had already written is removed, nothing half-done is left behind.
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                    runCatching {
                        vm.library.allFiles().filter { e -> e.modified >= started && screen.refs.none { r -> r.uri == "lib:${e.path}" } }.forEach { vm.library.deleteNow(it.path) }
                        vm.library.folders().filter { it.isNotEmpty() && vm.library.resolve(it).let { f -> f.lastModified() >= started && f.list()?.isEmpty() == true } }
                            .forEach { vm.library.deleteNow(it) }
                    }
                }
                throw e
            } catch (e: NeedsPasswordException) {
                askPassword = { run(onWrongPassword, block) }
            } catch (e: WrongPasswordException) {
                if (onWrongPassword != null) onWrongPassword() else askPassword = { run(onWrongPassword, block) }
            } catch (e: io.matita.pdf.PasswordNeededException) {
                mergeWrong = inputs.getOrNull(e.index)?.uri in mergePasswords
                askMerge = e.index to { run(onWrongPassword, block) }
            } catch (t: Throwable) {
                vm.say(if (t is OutOfMemoryError) ctx.getString(R.string.err_too_big) else friendlyError(ctx, t))
            } finally { busy = false; progress = null }
        }
    }

    val title = stringResource(when (kind) {
        PdfToolKind.MERGE -> R.string.tool_merge; PdfToolKind.ORGANIZE -> R.string.tool_organize; PdfToolKind.PROTECT -> R.string.tool_protect
        PdfToolKind.UNLOCK -> R.string.tool_unlock; PdfToolKind.COMPRESS -> R.string.tool_compress; PdfToolKind.WATERMARK -> R.string.tool_watermark; PdfToolKind.IMAGES_TO_PDF -> R.string.tool_images_to_pdf
        PdfToolKind.PDF_TO_IMAGES -> R.string.tool_pdf_to_images; PdfToolKind.EXTRACT_TEXT -> R.string.tool_extract_text
        PdfToolKind.EXTRACT_IMAGES -> R.string.tool_extract_images; PdfToolKind.TO_PDF -> R.string.tool_to_pdf
        PdfToolKind.PDF_TO_WORD -> R.string.tool_pdf_to_word
    })

    Scaffold(topBar = { MatitaTopBar(title, onBack = { vm.back() }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).wrapContentWidth().widthIn(max = 840.dp).padding(horizontal = 16.dp)) {
            if (results.isNotEmpty()) { Results(vm, results, info) { results = it }; return@Column }
            // A job that ended without a new file (nothing to gain) still says what happened.
            info?.let { msg ->
                androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(msg, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(16.dp))
                }
            }
            if (inputs.isEmpty()) {
                val tool = when (kind) {
                    PdfToolKind.MERGE -> io.matita.app.ui.home.Tool.MERGE_PDF; PdfToolKind.ORGANIZE -> io.matita.app.ui.home.Tool.ORGANIZE_PDF
                    PdfToolKind.PROTECT -> io.matita.app.ui.home.Tool.PROTECT_PDF; PdfToolKind.UNLOCK -> io.matita.app.ui.home.Tool.UNLOCK_PDF
                    PdfToolKind.COMPRESS -> io.matita.app.ui.home.Tool.COMPRESS_PDF; PdfToolKind.WATERMARK -> io.matita.app.ui.home.Tool.WATERMARK_PDF; PdfToolKind.IMAGES_TO_PDF -> io.matita.app.ui.home.Tool.IMAGES_TO_PDF
                    PdfToolKind.PDF_TO_IMAGES -> io.matita.app.ui.home.Tool.PDF_TO_IMAGES; PdfToolKind.EXTRACT_TEXT -> io.matita.app.ui.home.Tool.EXTRACT_TEXT
                    PdfToolKind.EXTRACT_IMAGES -> io.matita.app.ui.home.Tool.EXTRACT_IMAGES; PdfToolKind.TO_PDF -> io.matita.app.ui.home.Tool.TO_PDF
                    PdfToolKind.PDF_TO_WORD -> io.matita.app.ui.home.Tool.PDF_TO_WORD
                }
                io.matita.app.ui.common.ToolStart(tool.icon, title, stringResource(tool.hint), stringResource(R.string.choose_files), onAction = pick)
                return@Column
            }
            when (kind) {
                PdfToolKind.MERGE, PdfToolKind.IMAGES_TO_PDF -> {
                    var fitA4 by remember { mutableStateOf(true) }
                    Text(stringResource(R.string.order_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                    LazyColumn(Modifier.weight(1f)) {
                        itemsIndexed(inputs, key = { i, r -> "$i${r.uri}" }) { i, r ->
                            ListItem(
                                leadingContent = { FormatBadge(r.format) },
                                headlineContent = { Text("${i + 1}. ${r.name}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                trailingContent = {
                                    Row {
                                        IconButton(onClick = { if (i > 0) { val x = inputs.removeAt(i); inputs.add(i - 1, x) } }, enabled = i > 0) { Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.move_up)) }
                                        IconButton(onClick = { if (i < inputs.size - 1) { val x = inputs.removeAt(i); inputs.add(i + 1, x) } }, enabled = i < inputs.size - 1) { Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.move_down)) }
                                        IconButton(onClick = { inputs.removeAt(i) }) { Icon(Icons.Outlined.Close, stringResource(R.string.remove)) }
                                    }
                                },
                            )
                        }
                    }
                    if (kind == PdfToolKind.IMAGES_TO_PDF) Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(fitA4, { fitA4 = it }); Text(stringResource(R.string.fit_a4)) }
                    OutlinedButton(onClick = pick, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.add_more)) }
                    Button(enabled = inputs.size >= (if (kind == PdfToolKind.MERGE) 2 else 1), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp), onClick = {
                        val list = inputs.toList()
                        run {
                            val stamp = SimpleDateFormat("d MMM HH.mm", Locale.getDefault()).format(Date())
                            val name = if (kind == PdfToolKind.MERGE) list.first().name.substringBeforeLast('.') + " + ${list.size - 1}.pdf"
                                else ctx.getString(R.string.photos_name) + " $stamp.pdf"
                            val e = vm.library.createFile("", name) { out ->
                                if (kind == PdfToolKind.MERGE) PdfTools.merge(list.map { r -> { vm.io.open(r) } }, out, list.map { mergePasswords[it.uri] })
                                else PdfTools.imagesToPdf(list.map { r -> { vm.io.open(r) } }, fitA4, 0.85f, out)
                            }
                            listOf(DocRef(e.uri, e.name, DocFormat.PDF.mime))
                        }
                    }) { Text(stringResource(if (kind == PdfToolKind.MERGE) R.string.merge_now else R.string.create_pdf)) }
                }
                PdfToolKind.ORGANIZE -> Organize(vm, inputs.first(), password, onNeedPassword = { retry -> askPassword = retry }) { plans, split ->
                    run {
                        val src = inputs.first()
                        if (split) {
                            val base = src.name.substringBeforeLast('.')
                            val folder = vm.library.createFolder("", base).path
                            val out = mutableListOf<DocRef>()
                            PdfTools.load(vm.io.open(src), password).use { d -> d.numberOfPages }.let { n ->
                                for (p in plans) {
                                    val e = vm.library.createFile(folder, "$base - ${ctx.getString(R.string.page_n, p.sourcePage + 1)}.pdf") { o -> PdfTools.rearrange(vm.io.open(src), password, listOf(p), o) }
                                    out += DocRef(e.uri, e.name, DocFormat.PDF.mime)
                                }
                                check(n > 0)
                            }
                            info = ctx.getString(R.string.split_done, out.size, folder)
                            listOf(DocRef("lib:$folder", folder))
                        } else listOf(pdfCopy(vm, src, ctx.getString(R.string.suffix_organized)) { i, o -> PdfTools.rearrange(i, password, plans, o) })
                    }
                }
                PdfToolKind.PROTECT -> {
                    var p1 by remember { mutableStateOf("") }; var p2 by remember { mutableStateOf("") }
                    var print by remember { mutableStateOf(true) }; var copy by remember { mutableStateOf(false) }
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SourceLine(inputs.first(), pick)
                        Text(stringResource(R.string.protect_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                        PasswordField(p1, { p1 = it }, stringResource(R.string.new_password))
                        PasswordField(p2, { p2 = it }, stringResource(R.string.repeat_password))
                        if (p2.isNotEmpty() && p1 != p2) Text(stringResource(R.string.passwords_differ), color = MaterialTheme.colorScheme.error)
                        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(print, { print = it }); Text(stringResource(R.string.allow_print)) }
                        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(copy, { copy = it }); Text(stringResource(R.string.allow_copy)) }
                        Text(stringResource(R.string.protect_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(enabled = p1.length >= 4 && p1 == p2, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 12.dp), onClick = {
                            run { listOf(pdfCopy(vm, inputs.first(), ctx.getString(R.string.suffix_protected)) { i, o -> PdfTools.protect(i, password, p1, null, print, copy, o) }) }
                        }) { Text(stringResource(R.string.protect_now)) }
                        if (p1.isNotEmpty() && p1.length < 4) Text(stringResource(R.string.password_short), style = MaterialTheme.typography.bodySmall)
                    }
                }
                PdfToolKind.UNLOCK -> {
                    var p by remember { mutableStateOf("") }
                    var wrong by remember { mutableStateOf(false) }
                    SourceLine(inputs.first(), pick)
                    Text(stringResource(R.string.unlock_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                    PasswordField(p, { p = it; wrong = false }, stringResource(R.string.current_password))
                    // A wrong password is said right here, under the field where it was typed.
                    if (wrong) Text(stringResource(R.string.err_password), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    Button(enabled = p.isNotEmpty() && !wrong, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 12.dp), onClick = {
                        val typed = p
                        run(onWrongPassword = { wrong = true }) { listOf(pdfCopy(vm, inputs.first(), ctx.getString(R.string.suffix_unlocked)) { i, o -> PdfTools.unlock(i, typed, o) }) }
                    }) { Text(stringResource(R.string.unlock_now)) }
                }
                PdfToolKind.WATERMARK -> {
                    // Free and written into the pages (not an annotation anyone can delete with a tap).
                    val defaultText = stringResource(R.string.stamp_confidential).uppercase()
                    var text by remember { mutableStateOf(defaultText) }
                    var rgb by remember { mutableStateOf(0x9E9E9E) }
                    var opacity by remember { mutableStateOf(0.18f) }
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SourceLine(inputs.first(), pick)
                        Text(stringResource(R.string.watermark_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                        androidx.compose.material3.OutlinedTextField(text, { text = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.watermark_text)) })
                        Row(Modifier.padding(vertical = 8.dp).horizontalScroll(rememberScrollState())) {
                            for ((c, name) in listOf(0x9E9E9E to R.string.color_gray, 0xC62828 to R.string.color_red, 0x1565C0 to R.string.color_blue, 0x2E7D32 to R.string.color_green)) {
                                FilterChip(rgb == c, { rgb = c }, { Text(stringResource(name)) }, modifier = Modifier.padding(end = 6.dp),
                                    leadingIcon = { androidx.compose.foundation.layout.Box(Modifier.size(16.dp).background(Color(0xFF000000.toInt() or c), androidx.compose.foundation.shape.CircleShape)) })
                            }
                        }
                        Text(stringResource(R.string.watermark_strength, (opacity * 100).toInt()), style = MaterialTheme.typography.bodyMedium)
                        androidx.compose.material3.Slider(opacity, { opacity = it }, valueRange = 0.08f..0.45f)
                        // What it will look like.
                        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().heightIn(min = 150.dp, max = 150.dp).background(Color.White, MaterialTheme.shapes.medium).clip(MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
                            Text(text, color = Color(0xFF000000.toInt() or rgb).copy(alpha = opacity), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge, maxLines = 1, modifier = Modifier.graphicsLayer { rotationZ = -30f })
                        }
                        Button(enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 12.dp), onClick = {
                            val t = text.trim(); val c = rgb; val o = opacity
                            run { listOf(pdfCopy(vm, inputs.first(), ctx.getString(R.string.suffix_watermark)) { i, out -> PdfTools.watermark(i, password, t, c, o, out) }) }
                        }) { Text(stringResource(R.string.watermark_now)) }
                    }
                }
                PdfToolKind.COMPRESS -> {
                    var level by remember { mutableStateOf(1) }
                    SourceLine(inputs.first(), pick)
                    Text(stringResource(R.string.compress_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                    listOf(R.string.compress_light, R.string.compress_medium, R.string.compress_strong).forEachIndexed { i, l ->
                        FilterChip(level == i, { level = i }, { Text(stringResource(l)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))
                    }
                    Button(modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 12.dp), onClick = {
                        val (side, q) = listOf(2000 to 0.8f, 1400 to 0.65f, 1000 to 0.5f)[level]
                        run {
                            val src = inputs.first()
                            val before = vm.io.size(src)
                            val r = pdfCopy(vm, src, ctx.getString(R.string.suffix_compressed)) { i, o -> PdfTools.compress(i, password, side, q, o) }
                            val after = vm.io.size(r)
                            if (before in 1..after) {
                                // No gain (already optimised, or mostly text and drawings): keep only the original.
                                r.uri.removePrefix(DocRef.LIB).let { path -> runCatching { vm.library.deleteNow(path) } }
                                info = ctx.getString(R.string.compress_no_gain, humanSize(before))
                                emptyList()
                            } else {
                                info = ctx.getString(R.string.compress_result, humanSize(before), humanSize(after))
                                listOf(r)
                            }
                        }
                    }) { Text(stringResource(R.string.compress_now)) }
                }
                PdfToolKind.PDF_TO_IMAGES, PdfToolKind.EXTRACT_IMAGES -> {
                    SourceLine(inputs.first(), pick)
                    Text(stringResource(if (kind == PdfToolKind.PDF_TO_IMAGES) R.string.to_images_hint else R.string.extract_images_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                    Button(modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), onClick = {
                        run {
                            val src = inputs.first()
                            val base = src.name.substringBeforeLast('.')
                            val folder = vm.library.createFolder("", "$base - ${ctx.getString(R.string.images)}").path
                            var count = 0
                            if (kind == PdfToolKind.PDF_TO_IMAGES) {
                                PdfDoc.open(vm.io, src, password).use { d ->
                                    for (i in 0 until d.pageCount) {
                                        kotlin.coroutines.coroutineContext.ensureActive() // «Cancelar» stops between pages
                                        progress = ctx.getString(R.string.page_x_of_y, i + 1, d.pageCount)
                                        // Highlights and notes are part of the picture, as the reader saw them.
                                        val bmp = d.renderWithMarks(i, 1240) // ~150 dpi on A4
                                        vm.library.createFile(folder, "$base ${i + 1}.jpg") { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                                        bmp.recycle()
                                        count++
                                    }
                                }
                            } else {
                                // Each picture goes straight to a file: a PDF full of photos never fills the memory.
                                val dir = vm.library.resolve(folder)
                                PdfTools.extractImages(vm.io.open(src), password) { page, _, b ->
                                    count++
                                    progress = ctx.resources.getQuantityString(R.plurals.images_found, count, count)
                                    val f = java.io.File(dir, vm.library.uniqueName(folder, "$base p${page + 1}-$count.png"))
                                    io.matita.core.files.LibraryRepository.writeAtomically(f) { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                                    b.recycle()
                                }
                                vm.library.notifyChanged()
                            }
                            info = ctx.getString(R.string.images_saved, count, folder)
                            if (count == 0) emptyList<DocRef>().also {
                                vm.library.deleteNow(folder)
                                withContext(Dispatchers.Main) { vm.say(ctx.getString(R.string.no_images_found)) }
                            } else listOf(DocRef("lib:$folder", folder))
                        }
                    }) { Text(stringResource(R.string.start)) }
                }
                PdfToolKind.EXTRACT_TEXT -> ExtractText(vm, inputs.first(), password, onNeedPassword = { retry -> askPassword = retry }, pick)
                PdfToolKind.PDF_TO_WORD -> {
                    SourceLine(inputs.first(), pick)
                    Text(stringResource(R.string.pdf_to_word_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                    Button(modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 8.dp), onClick = {
                        run {
                            val src = inputs.first()
                            // A real file to read pages from (a private copy when the PDF comes from elsewhere).
                            val copy = vm.io.fileOf(src) == null
                            val pdf = vm.io.fileOf(src) ?: vm.io.tempFile("pdf").also { t -> vm.io.open(src).use { i -> t.outputStream().use { i.copyTo(it) } } }
                            var engine: io.matita.ocr.OcrEngine? = null
                            try {
                                var result: PdfToWord.Result? = null
                                val entry = vm.library.createFile("", src.name.substringBeforeLast('.') + ".docx") { out ->
                                    result = PdfToWord.convert(pdf, password, out, ocr = { b -> (engine ?: io.matita.ocr.OcrEngine.open(ctx).also { engine = it }).recognize(b) },
                                        onPage = { p, n -> progress = ctx.getString(R.string.page_x_of_y, p + 1, n) })
                                }
                                result?.let { r -> info = if (r.readByOcr > 0) ctx.getString(R.string.pdf_to_word_done_ocr, r.pages, r.readByOcr) else ctx.getString(R.string.pdf_to_word_done, r.pages) }
                                listOf(DocRef(entry.uri, entry.name))
                            } finally { engine?.close(); if (copy) pdf.delete() }
                        }
                    }) { Text(stringResource(R.string.pdf_to_word_now)) }
                }
                PdfToolKind.TO_PDF -> {
                    SourceLine(inputs.first(), pick)
                    val f = inputs.first().format
                    Text(stringResource(R.string.to_pdf_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                    if (f == DocFormat.PDF) Text(stringResource(R.string.already_pdf))
                    else if (!(f.canOpen && f.family != DocFamily.OTHER)) Text(stringResource(R.string.unsupported_format, f.extension.uppercase()))
                    else Button(modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), onClick = {
                        run { listOf(convertToPdf(ctx, vm, inputs.first())) }
                    }) { Text(stringResource(R.string.convert_now)) }
                }
            }
        }
    }
    askMerge?.let { (index, retry) ->
        val r = inputs.getOrNull(index)
        PasswordDialog(wrong = mergeWrong, fileName = r?.name, onOk = { pw -> r?.let { mergePasswords[it.uri] = pw }; askMerge = null; retry() }, onCancel = { askMerge = null })
    }
    askPassword?.let { retry ->
        PasswordDialog(wrong = password != null, onOk = { password = it; askPassword = null; retry() }, onCancel = { askPassword = null })
    }
    if (busy) BusyOverlay(progress ?: stringResource(R.string.working), onCancel = { job?.cancel(); busy = false })
}

@Composable
private fun SourceLine(ref: DocRef, change: () -> Unit) {
    ListItem(leadingContent = { FormatBadge(ref.format) }, headlineContent = { Text(ref.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = { androidx.compose.material3.TextButton(onClick = change) { Text(stringResource(R.string.change)) } })
}

@Composable
private fun PasswordField(v: String, on: (String) -> Unit, label: String) =
    OutlinedTextField(v, on, label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))

@Composable
private fun Results(vm: AppViewModel, results: List<DocRef>, info: String?, onRenamed: (List<DocRef>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var renaming by remember { mutableStateOf(false) }
    Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.done), style = MaterialTheme.typography.headlineSmall)
        info?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        val single = results.singleOrNull()?.takeIf { !it.name.endsWith("/") && it.format != DocFormat.UNKNOWN }
        // A folder (pages split, pictures): open it, not just its first file.
        val folder = results.singleOrNull()?.takeIf { it.uri.startsWith(DocRef.LIB) && single == null }?.uri?.removePrefix(DocRef.LIB)
        if (single != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(single.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                // The result gets a real name, not only the automatic one.
                if (single.uri.startsWith(DocRef.LIB)) TextButton(onClick = { renaming = true }) { Text(stringResource(R.string.rename)) }
            }
            Button(onClick = { vm.replace(Screen.Editor(single)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.open)) }
            OutlinedButton(onClick = { ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(single)), ctx.getString(R.string.share_with))) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.share)) }
            if (renaming) {
                val ext = single.name.substringAfterLast('.', "")
                io.matita.app.ui.common.TextInputDialog(stringResource(R.string.rename), single.name.substringBeforeLast('.'), stringResource(R.string.file_name), stringResource(R.string.save),
                    onConfirm = { n ->
                        renaming = false
                        scope.launch {
                            runCatching { vm.library.rename(single.uri.removePrefix(DocRef.LIB), n.trim() + if (ext.isEmpty()) "" else ".$ext") }
                                .onSuccess { e -> onRenamed(listOf(DocRef(e.uri, e.name, single.mime))) }
                                .onFailure { vm.say(friendlyError(ctx, it)) }
                        }
                    },
                    onDismiss = { renaming = false },
                    validate = { if (it.isBlank()) ctx.getString(R.string.name_empty) else null })
            }
        } else if (folder != null) {
            Button(onClick = { vm.replace(Screen.Library(folder = folder)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.open_folder)) }
        }
        OutlinedButton(onClick = { vm.go(Screen.Library()) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.tool_my_docs)) }
    }
}

@Composable
private fun Organize(vm: AppViewModel, ref: DocRef, password: String?, onNeedPassword: (() -> Unit) -> Unit, onSave: (List<PagePlan>, Boolean) -> Unit) {
    var doc by remember { mutableStateOf<PdfDoc?>(null) }
    val pages = remember { mutableStateListOf<PageItem>() }
    var reload by remember { mutableStateOf(0) }
    var failed by remember(ref) { mutableStateOf<Throwable?>(null) }
    LaunchedEffect(ref, password, reload) {
        try {
            doc = withContext(Dispatchers.IO) { PdfDoc.open(vm.io, ref, password) }
            pages.clear(); pages.addAll((0 until doc!!.pageCount).map { PageItem(it) })
        } catch (e: NeedsPasswordException) { onNeedPassword { reload++ }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (t: Throwable) { failed = t } // damaged or unsupported file: say so instead of closing the app
    }
    DisposableEffect(Unit) { onDispose { doc?.close() } }
    failed?.let { t ->
        Text(friendlyError(t), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
        return
    }
    val d = doc ?: return
    Column {
        val conf = androidx.compose.ui.platform.LocalConfiguration.current
        val wide = conf.screenWidthDp > conf.screenHeightDp && conf.screenWidthDp >= 600
        // Short landscape screen: the hint gives its line to the pages.
        if (!wide) Text(stringResource(R.string.organize_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
        // Long documents: choose pages by number instead of tapping each one.
        var rangeText by remember { mutableStateOf("") }
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        fun applyRange() {
            val wanted = parseRanges(rangeText, pages.size)
            for (k in pages.indices) pages[k] = pages[k].copy(selected = pages[k].source in wanted)
        }
        // One line when there is room (landscape), wrapping on a narrow phone: the pages keep the space.
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth()) {
            OutlinedTextField(rangeText, { rangeText = it }, Modifier.widthIn(min = 220.dp, max = 420.dp).weight(1f), singleLine = true,
                label = { Text(stringResource(R.string.pages_range)) }, placeholder = { Text("1-3, 7") },
                keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { applyRange(); keyboard?.hide() }))
            TextButton(modifier = Modifier.align(Alignment.CenterVertically), onClick = { applyRange(); focus.clearFocus() }, enabled = rangeText.isNotBlank()) { Text(stringResource(R.string.select)) }
            TextButton(modifier = Modifier.align(Alignment.CenterVertically), onClick = { for (k in pages.indices) pages[k] = pages[k].copy(selected = true) }) { Text(stringResource(R.string.select_all)) }
            TextButton(modifier = Modifier.align(Alignment.CenterVertically), onClick = { for (k in pages.indices) pages[k] = pages[k].copy(selected = false) }) { Text(stringResource(R.string.select_none)) }
        }
        // What is selected can be turned, removed or moved in one go (page 300 to the front: one step, not 299 taps).
        val chosen = pages.count { it.selected }
        var moveTo by remember { mutableStateOf<String?>(null) }
        var cropping by remember { mutableStateOf(false) }
        if (chosen > 0) Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.pages_selected, chosen, chosen), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 8.dp))
            TextButton(onClick = { for (k in pages.indices) if (pages[k].selected) pages[k] = pages[k].copy(rotation = (pages[k].rotation + 90) % 360) }) { Text(stringResource(R.string.rotate)) }
            TextButton(onClick = {
                val allGone = pages.filter { it.selected }.all { it.deleted }
                for (k in pages.indices) if (pages[k].selected) pages[k] = pages[k].copy(deleted = !allGone)
            }) { Text(stringResource(R.string.delete)) }
            TextButton(onClick = { moveTo = "" }) { Text(stringResource(R.string.move_to)) }
            TextButton(onClick = { cropping = true }) { Text(stringResource(R.string.crop)) }
        }
        if (cropping) pages.firstOrNull { it.selected }?.let { first ->
            CropDialog(d, first.source, chosen, first.crop, onDismiss = { cropping = false }) { c ->
                for (k in pages.indices) if (pages[k].selected) pages[k] = pages[k].copy(crop = c)
                cropping = false
            }
        }
        moveTo?.let { typed ->
            androidx.compose.material3.AlertDialog(onDismissRequest = { moveTo = null },
                title = { Text(stringResource(R.string.move_to)) },
                text = {
                    OutlinedTextField(typed, { moveTo = it.filter(Char::isDigit) }, singleLine = true, label = { Text(stringResource(R.string.move_before_page, pages.size + 1)) },
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                },
                confirmButton = {
                    TextButton(enabled = typed.toIntOrNull()?.let { it in 1..pages.size + 1 } == true, onClick = {
                        val target = typed.toInt() - 1
                        val moving = pages.filter { it.selected }
                        // Position counted among the pages that stay where they are.
                        val before = pages.take(target).count { !it.selected }
                        val rest = pages.filterNot { it.selected }
                        pages.clear(); pages.addAll(rest.take(before) + moving + rest.drop(before))
                        moveTo = null
                    }) { Text(stringResource(R.string.move)) }
                },
                dismissButton = { TextButton(onClick = { moveTo = null }) { Text(stringResource(R.string.cancel)) } })
        }
        LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(pages, key = { i, p -> "${p.source}-$i" }) { i, p ->
                var bmp by remember(p.source) { mutableStateOf<Bitmap?>(null) }
                // Rendered at the thumbnail's real width (adaptive grid: wider in landscape), so it stays sharp.
                val thumbPx = with(androidx.compose.ui.platform.LocalDensity.current) { 180.dp.roundToPx() }
                LaunchedEffect(p.source, thumbPx) { bmp = withContext(Dispatchers.IO) { runCatching { d.render(p.source, thumbPx) }.getOrNull() } }
                Surface(shape = MaterialTheme.shapes.medium, color = if (p.selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    onClick = { pages[i] = p.copy(selected = !p.selected) }) {
                    Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(0.75f).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant), contentAlignment = Alignment.Center) {
                            val sideways = p.rotation % 180 != 0
                            bmp?.let {
                                // Turned a quarter: drawn in a box with the sides swapped, so it stays inside its square.
                                val r = it.width.toFloat() / it.height
                                val k = if (!sideways) 1f else if (r < 0.75f) 0.75f else minOf(r, 1f)
                                Image(it.asImageBitmap(), stringResource(R.string.page_n, p.source + 1), Modifier.fillMaxSize().graphicsLayer { rotationZ = p.rotation.toFloat(); scaleX = k; scaleY = k }
                                    .drawWithContent {
                                        drawContent()
                                        // The cut-away part is dimmed on the thumbnail (turned with it).
                                        p.crop?.let { c ->
                                            val s = minOf(size.width / it.width, size.height / it.height)
                                            val iw = it.width * s; val ih = it.height * s
                                            dimOutside(c, androidx.compose.ui.geometry.Rect((size.width - iw) / 2, (size.height - ih) / 2, (size.width + iw) / 2, (size.height + ih) / 2))
                                        }
                                    })
                            }
                            if (p.deleted) Box(Modifier.fillMaxSize().background(Color(0xAA000000)), contentAlignment = Alignment.Center) { Text(stringResource(R.string.will_delete), color = Color.White) }
                        }
                        Text(stringResource(R.string.page_n, p.source + 1) + (if (p.crop != null) " · " + stringResource(R.string.cropped) else ""), style = MaterialTheme.typography.labelMedium)
                        Row {
                            IconButton(onClick = { if (i > 0) { val x = pages.removeAt(i); pages.add(i - 1, x) } }, Modifier.weight(1f).heightIn(min = 40.dp)) { Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.move_up)) }
                            IconButton(onClick = { pages[i] = p.copy(rotation = (p.rotation + 90) % 360) }, Modifier.weight(1f).heightIn(min = 40.dp)) { Icon(Icons.AutoMirrored.Outlined.RotateRight, stringResource(R.string.rotate)) }
                            IconButton(onClick = { pages[i] = p.copy(deleted = !p.deleted) }, Modifier.weight(1f).heightIn(min = 40.dp)) {
                                Icon(if (p.deleted) Icons.Outlined.RestoreFromTrash else Icons.Outlined.Delete, stringResource(if (p.deleted) R.string.restore else R.string.delete))
                            }
                            IconButton(onClick = { if (i < pages.size - 1) { val x = pages.removeAt(i); pages.add(i + 1, x) } }, Modifier.weight(1f).heightIn(min = 40.dp)) { Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.move_down)) }
                        }
                    }
                }
            }
        }
        val kept = pages.filter { !it.deleted }
        val selected = pages.filter { it.selected && !it.deleted }
        @Composable fun saveButton(m: Modifier) = Button(enabled = kept.isNotEmpty(), onClick = { onSave(kept.map { PagePlan(it.source, it.rotation, it.crop) }, false) }, modifier = m.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.save_copy))
        }
        @Composable fun extractButton(m: Modifier) = OutlinedButton(enabled = selected.isNotEmpty(), onClick = { onSave(selected.map { PagePlan(it.source, it.rotation, it.crop) }, false) }, modifier = m.heightIn(min = 52.dp)) {
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.extract_selected, selected.size, selected.size))
        }
        @Composable fun splitButton(m: Modifier) = OutlinedButton(enabled = kept.size > 1, onClick = { onSave(kept.map { PagePlan(it.source, it.rotation, it.crop) }, true) }, modifier = m.heightIn(min = 52.dp)) {
            Text(stringResource(R.string.split_pages))
        }
        if (wide) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // Landscape: one row of buttons, the pages keep the height.
            extractButton(Modifier.weight(1f)); splitButton(Modifier.weight(1f)); saveButton(Modifier.weight(1f))
        } else {
            saveButton(Modifier.fillMaxWidth().padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { extractButton(Modifier.weight(1f)); splitButton(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun ExtractText(vm: AppViewModel, ref: DocRef, password: String?, onNeedPassword: (() -> Unit) -> Unit, pick: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tts = rememberTts()
    var text by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(ref, password, reload) {
        try { text = withContext(Dispatchers.IO) { PdfTools.extractText(vm.io.open(ref), password) } }
        catch (e: WrongPasswordException) { onNeedPassword { reload++ } }
        catch (t: Throwable) { vm.say(friendlyError(ctx, t)); text = "" }
    }
    Column {
        SourceLine(ref, pick)
        val t = text
        when {
            t == null -> Text(stringResource(R.string.working))
            t.isBlank() -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.no_text_layer), style = MaterialTheme.typography.bodyLarge)
                var ocrBusy by remember { mutableStateOf(false) }
                Button(enabled = !ocrBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), onClick = {
                    ocrBusy = true
                    scope.launch {
                        text = runCatching {
                            withContext(Dispatchers.Default) {
                                PdfDoc.open(vm.io, ref, password).use { d ->
                                    io.matita.ocr.OcrEngine.open(ctx).use { ocr ->
                                        (0 until d.pageCount).joinToString("\n\n") { i -> ocr.recognize(d.render(i, 2000)) }
                                    }
                                }
                            }
                        }.getOrElse { vm.say(friendlyError(ctx, it)); "" }
                        ocrBusy = false
                    }
                }) { Text(stringResource(if (ocrBusy) R.string.ocr_working else R.string.ocr_recognise_pdf)) }
                OutlinedButton(enabled = !ocrBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), onClick = {
                    ocrBusy = true
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                val dir = java.io.File(ctx.cacheDir, "tmp/ocrpdf-${System.nanoTime()}").apply { mkdirs() }
                                try {
                                    val files = PdfDoc.open(vm.io, ref, password).use { d ->
                                        (0 until d.pageCount).map { i -> java.io.File(dir, "p$i.jpg").also { f -> f.outputStream().use { d.render(i, 1754).compress(Bitmap.CompressFormat.JPEG, 85, it) } } }
                                    }
                                    val pdf = java.io.File(dir, "out.pdf")
                                    io.matita.ocr.OcrEngine.open(ctx).use { it.searchablePdf(files, pdf, ref.name) }
                                    pdfCopy(vm, ref, ctx.getString(R.string.suffix_searchable)) { _, out -> pdf.inputStream().use { it.copyTo(out) } }
                                } finally { dir.deleteRecursively() }
                            }
                        }.onSuccess { vm.library.recordOpened(it.uri, it.name, it.mime); vm.say(ctx.getString(R.string.saved_copy_named, it.name)); vm.replace(Screen.Editor(it)) }
                            .onFailure { vm.say(friendlyError(ctx, it)) }
                        ocrBusy = false
                    }
                }) { Text(stringResource(R.string.ocr_make_searchable)) }
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("text", t))
                        vm.say(ctx.getString(R.string.copied))
                    }) { Text(stringResource(R.string.copy)) }
                    OutlinedButton(onClick = { scope.launch {
                        val e = vm.library.createFile("", withExtension(ref.name, "txt")) { PlainText.write(it, t, null) }
                        vm.say(ctx.getString(R.string.exported_to_library, e.name))
                    } }) { Text(stringResource(R.string.save_as_txt)) }
                    OutlinedButton(onClick = { if (tts.speaking) tts.stop() else tts.speak(t) }) { Text(stringResource(if (tts.speaking) R.string.stop_reading else R.string.read_aloud)) }
                }
                SelectionContainer(Modifier.weight(1f).padding(top = 8.dp)) {
                    Text(t, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/** Converts a supported document to PDF with this app's own layout engines. */
private suspend fun convertToPdf(ctx: Context, vm: AppViewModel, src: DocRef): DocRef = withContext(Dispatchers.IO) {
    val format = vm.io.detect(src)
    val e = vm.library.createFile("", withExtension(src.name, "pdf")) { out ->
        when (format) {
            DocFormat.DOCX -> vm.io.open(src).use { WordSession.open(it) }.use { s -> val c = s.read(); PdfExport.write(PdfExport.fromContent(c, tocTitle = ctx.getString(R.string.toc_title)), c.header, c.footer, c.hasPageNumbers, out, page = PdfExport.page(c.pageSize, c.margins, c.columns, c.columnGapTwips)) }
            DocFormat.DOC -> vm.io.open(src).use { WordSession.importDoc(it) }.use { s -> val c = s.read(); PdfExport.write(PdfExport.fromContent(c), "", "", true, out) }
            DocFormat.TXT -> PdfTools.textToPdf(vm.io.open(src).use { PlainText.read(it) }.text, out)
            DocFormat.ODT, DocFormat.RTF -> vm.io.open(src).use { i -> WordSession.fromImport(if (format == DocFormat.ODT) io.matita.engine.convert.OdtReader.read(i) else io.matita.engine.convert.RtfReader.read(i)) }
                .use { s -> val c = s.read(); PdfExport.write(PdfExport.fromContent(c, tocTitle = ctx.getString(R.string.toc_title)), c.header, c.footer, c.hasPageNumbers, out) }
            DocFormat.ODS -> vm.io.open(src).use { SheetSession.importOds(it) }.use { s ->
                val areas = s.sheetNames.indices.map { i -> val (r, c) = s.usedSize(i); s.displayRange(i, CellRangeAddress(0, r - 1, 0, c - 1)) }
                PdfExport.write(areas, "", "", true, out)
            }
            DocFormat.ODP, DocFormat.PPT -> vm.io.open(src).use { i -> (if (format == DocFormat.ODP) io.matita.engine.convert.OdpReader.read(i) else io.matita.engine.convert.PptReader.read(i)).let { (size, slides) -> SlidesSession.fromImport(size, slides) } }.use { s ->
                val (sw, sh) = s.size
                val w = 842; val h = (842.0 * sh / sw).toInt()
                val doc = PdfDocument()
                for (i in 0 until s.slideCount) {
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
                    SlideRenderer.draw(page.canvas, s.slide(i), sw, sh, w, h)
                    doc.finishPage(page)
                }
                doc.writeTo(out); doc.close()
            }
            DocFormat.XLSX, DocFormat.XLS, DocFormat.CSV -> {
                val s = if (format == DocFormat.CSV) vm.io.open(src).use { SheetSession.openCsv(it) } else vm.io.open(src).use { SheetSession.open(it) }
                s.use {
                    val areas = s.sheetNames.indices.map { i -> val (r, c) = s.usedSize(i); s.displayRange(i, CellRangeAddress(0, r - 1, 0, c - 1)) }
                    PdfExport.write(areas, "", "", true, out)
                }
            }
            DocFormat.PPTX -> vm.io.open(src).use { SlidesSession.open(it) }.use { s ->
                val (sw, sh) = s.size
                val w = 842; val h = (842.0 * sh / sw).toInt()
                val doc = PdfDocument()
                for (i in 0 until s.slideCount) {
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
                    SlideRenderer.draw(page.canvas, s.slide(i), sw, sh, w, h)
                    doc.finishPage(page)
                }
                doc.writeTo(out); doc.close()
            }
            DocFormat.JPEG, DocFormat.PNG -> PdfTools.imagesToPdf(listOf { vm.io.open(src) }, true, 0.85f, out)
            else -> error("unsupported")
        }
    }
    DocRef(e.uri, e.name, DocFormat.PDF.mime)
}


/** "1-3, 7, 10-" → pages 0, 1, 2, 6, 9… (1-based as people count them, open ranges allowed). */
internal fun parseRanges(text: String, count: Int): Set<Int> = text.replace(Regex("""\s*[-–]\s*"""), "-").split(',', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() && it != "-" }.flatMap { part ->
    val m = Regex("^(\\d*)\\s*-\\s*(\\d*)$").find(part)
    if (m != null) {
        val a = m.groupValues[1].toIntOrNull() ?: 1; val b = m.groupValues[2].toIntOrNull() ?: count
        (a.coerceAtLeast(1)..b.coerceAtMost(count)).map { it - 1 }
    } else listOfNotNull(part.toIntOrNull()?.takeIf { it in 1..count }?.minus(1))
}.toSet()
