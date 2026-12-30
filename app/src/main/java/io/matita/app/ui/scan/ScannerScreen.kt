// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.scan

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.PointF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.foundation.clickable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.BusyOverlay
import io.matita.app.ui.common.MatitaTopBar
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.nav.Screen
import io.matita.engine.format.DocFormat
import io.matita.pdf.PdfTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private enum class Stage { CAMERA, CROP, FILTER, DONE }

/**
 * A scanned page: the full image as a JPEG file in the draft folder (so many pages never
 * fill the memory, and a closed app does not lose them) and a small picture for the list.
 */
private class ScanPage(val file: java.io.File, val thumb: Bitmap, val original: java.io.File? = null, val quad: Quad = Quad.DEFAULT, val filter: ScanFilter = ScanFilter.ENHANCED)

private fun thumbOf(b: Bitmap): Bitmap {
    val s = 360f / maxOf(b.width, b.height)
    return if (s >= 1f) b.copy(Bitmap.Config.ARGB_8888, false) else Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true)
}

private fun readThumb(f: java.io.File): Bitmap? {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(f.path, o)
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 360) sample *= 2
    return android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
}

/** Multi-page document scanner. Everything runs on the phone; images never leave it. */
@Composable
fun ScannerScreen(vm: AppViewModel, sendAfter: Boolean, images: List<DocRef> = emptyList()) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    // Denied for good ("Don't ask again"): Android no longer shows its question, so the button opens the settings.
    var deniedForGood by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        deniedForGood = !it && (ctx as? android.app.Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false
    }
    LaunchedEffect(Unit) { if (!granted && images.isEmpty()) ask.launch(Manifest.permission.CAMERA) }
    // Back from the settings: look again.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        }
        lifecycle.addObserver(o); onDispose { lifecycle.removeObserver(o) }
    }
    fun openSettings() = ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)))

    var stage by remember { mutableStateOf(Stage.CAMERA) }
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    var quad by remember { mutableStateOf(Quad.DEFAULT) }
    var cropped by remember { mutableStateOf<Bitmap?>(null) }
    var filter by remember { mutableStateOf(ScanFilter.ENHANCED) }
    var filtered by remember { mutableStateOf<Bitmap?>(null) }
    var idCard by remember { mutableStateOf(false) }
    val pages = remember { mutableStateListOf<ScanPage>() }
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<DocRef?>(null) }
    var recognise by remember { mutableStateOf(true) }
    val draftDir = remember { java.io.File(ctx.filesDir, "scan-draft").apply { mkdirs() } }
    var askResume by remember { mutableStateOf<List<java.io.File>?>(null) }
    var askLeave by remember { mutableStateOf(false) }
    /** Page being cropped again (tapped in the list), or -1 for a new page. */
    var redo by remember { mutableStateOf(-1) }
    var original by remember { mutableStateOf<java.io.File?>(null) }
    var docName by remember { mutableStateOf(ctx.getString(R.string.scan_name) + " " + SimpleDateFormat("d MMM yyyy HH.mm", Locale.getDefault()).format(Date())) }
    /** Pictures shared to Matita or picked, waiting to be cropped one after the other. */
    val queue = remember { mutableStateListOf<DocRef>().apply { addAll(images) } }

    // Pages left from a scan that was interrupted (app closed, phone restarted…): offer them back.
    LaunchedEffect(Unit) {
        val left = withContext(Dispatchers.IO) { draftDir.listFiles { f -> f.name.endsWith(".jpg") }?.sortedBy { it.name }.orEmpty() }
        if (left.isNotEmpty() && pages.isEmpty()) askResume = left
    }

    /** A picture into the cropping step (sheet found automatically when possible). */
    suspend fun loadForCrop(r: DocRef) {
        val b = withContext(Dispatchers.IO) { runCatching { io.matita.app.ui.ocr.decodeImage(ctx, vm, r, 2600) }.getOrNull() } ?: return
        shot = b; original = null; quad = withContext(Dispatchers.Default) { ScanImage.detect(b) } ?: Quad.DEFAULT; stage = Stage.CROP
    }
    /** Keeps a finished page as a JPEG in the draft folder; only a small picture stays in memory. */
    fun keepPage(b: Bitmap, src: Bitmap? = shot, q: Quad = quad, fl: ScanFilter = filter, then: () -> Unit) {
        busy = ctx.getString(R.string.working)
        val at = redo
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val stamp = System.currentTimeMillis()
                    val f = java.io.File(draftDir, "p$stamp.jpg")
                    f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    // The photo as taken stays too (outside the page list), so the page can be cropped again.
                    val o = original ?: src?.let { s0 -> java.io.File(draftDir, "o$stamp.orig").also { of -> of.outputStream().use { s0.compress(Bitmap.CompressFormat.JPEG, 88, it) } } }
                    // How it was cropped, so cropping it again starts from there (also after a restart).
                    java.io.File(draftDir, "p$stamp.crop").writeText(q.points.joinToString(",") { "${it.x},${it.y}" } + "," + fl.name)
                    ScanPage(f, thumbOf(b), o, q, fl)
                }
            }.onSuccess { p ->
                if (at in pages.indices) {
                    val old = pages[at]; old.file.delete(); java.io.File(old.file.path.removeSuffix(".jpg") + ".crop").delete()
                    if (old.original != p.original) old.original?.delete()
                    pages[at] = p
                } else pages.add(p)
                shot = null; cropped = null; filtered = null; original = null; redo = -1
                // Shared or picked pictures: the next one comes straight to cropping.
                val next = queue.removeFirstOrNull()
                if (next != null && at < 0) scope.launch { loadForCrop(next) } else then()
            }.onFailure { vm.say(friendlyError(ctx, it)) }
            busy = null
        }
    }
    fun discardDraft() { pages.clear(); scope.launch(Dispatchers.IO) { draftDir.listFiles()?.forEach { it.delete() } } }

    LaunchedEffect(Unit) { queue.removeFirstOrNull()?.let { loadForCrop(it) } }

    /** Several pages in a row: each photo is cropped and cleaned up on its own, the camera stays. */
    fun burst(b: Bitmap) {
        scope.launch {
            val q = withContext(Dispatchers.Default) { ScanImage.detect(b) } ?: Quad.DEFAULT
            val page = withContext(Dispatchers.Default) { ScanImage.apply(ScanImage.warp(b, q), ScanFilter.ENHANCED) }
            keepPage(page, b, q, ScanFilter.ENHANCED) {}
        }
    }
    /** Leaving with pages not yet saved asks first; nothing scanned is lost silently. */
    fun leave() { if (result == null && pages.isNotEmpty()) askLeave = true else vm.back() }

    // The system's photo picker (not a file browser); several photos come one after the other.
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        queue.addAll(uris.map { vm.io.refFor(it) })
        scope.launch { queue.removeFirstOrNull()?.let { loadForCrop(it) } }
    }
    fun pickPhotos() = gallery.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    BackHandler(enabled = stage == Stage.CROP || stage == Stage.FILTER) { stage = Stage.CAMERA }
    BackHandler(enabled = (stage == Stage.CAMERA || stage == Stage.DONE) && result == null && pages.isNotEmpty()) { askLeave = true }

    Scaffold(topBar = { MatitaTopBar(stringResource(R.string.tool_scan), onBack = { leave() }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            when (stage) {
                Stage.CAMERA -> {
                    if (!granted) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                            io.matita.app.ui.common.ToolStart(
                                io.matita.app.ui.home.Tool.SCAN.icon, stringResource(R.string.tool_scan),
                                stringResource(if (deniedForGood) R.string.camera_denied_body else R.string.camera_permission_body),
                                stringResource(if (deniedForGood) R.string.open_settings else R.string.allow_camera),
                                onAction = { if (deniedForGood) openSettings() else ask.launch(Manifest.permission.CAMERA) },
                            ) {
                                OutlinedButton(onClick = { pickPhotos() }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.from_gallery)) }
                                // Pages already made are never stuck behind the camera.
                                if (pages.isNotEmpty()) OutlinedButton(onClick = { stage = Stage.DONE }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                                    Text(stringResource(R.string.finish) + " (" + pages.size + ")")
                                }
                            }
                        }
                    } else CameraStage(
                        pageCount = pages.size,
                        onCaptured = { b -> shot = b; original = null; scope.launch { quad = withContext(Dispatchers.Default) { ScanImage.detect(b) } ?: Quad.DEFAULT; stage = Stage.CROP } },
                        onBurst = { b -> burst(b) },
                        onGallery = { pickPhotos() },
                        onFinish = { stage = Stage.DONE },
                    )
                }
                Stage.CROP -> shot?.let { b ->
                    Text(stringResource(R.string.scan_adjust_corners), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(12.dp))
                    CropView(b, quad, { quad = it }, Modifier.weight(1f).fillMaxWidth().padding(12.dp))
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { stage = if (redo >= 0) { redo = -1; Stage.DONE } else Stage.CAMERA }, Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(if (redo >= 0) R.string.cancel else R.string.retake)) }
                        OutlinedButton(onClick = { quad = Quad(PointF(0f, 0f), PointF(1f, 0f), PointF(1f, 1f), PointF(0f, 1f)) }, Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.whole_photo)) }
                        Button(onClick = {
                            busy = ctx.getString(R.string.working)
                            scope.launch {
                                cropped = withContext(Dispatchers.Default) { ScanImage.warp(b, quad) }
                                filtered = withContext(Dispatchers.Default) { ScanImage.apply(cropped!!, filter) }
                                busy = null; stage = Stage.FILTER
                            }
                        }, Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.next)) }
                    }
                }
                Stage.FILTER -> filtered?.let { f ->
                    Image(f.asImageBitmap(), stringResource(R.string.scanned_page), Modifier.weight(1f).fillMaxWidth().padding(12.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(ScanFilter.ENHANCED to R.string.filter_enhanced, ScanFilter.BW to R.string.filter_bw, ScanFilter.GRAY to R.string.filter_gray, ScanFilter.ORIGINAL to R.string.filter_original).forEach { (k, l) ->
                            FilterChip(filter == k, {
                                filter = k
                                scope.launch { filtered = withContext(Dispatchers.Default) { ScanImage.apply(cropped!!, k) } }
                            }, { Text(stringResource(l)) })
                        }
                        IconButton(onClick = { scope.launch {
                            cropped = withContext(Dispatchers.Default) { ScanImage.rotate(cropped!!, 90) }
                            filtered = withContext(Dispatchers.Default) { ScanImage.apply(cropped!!, filter) }
                        } }) { Icon(Icons.AutoMirrored.Outlined.RotateRight, stringResource(R.string.rotate)) }
                    }
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (redo < 0) OutlinedButton(onClick = { keepPage(f) { stage = Stage.CAMERA } }, Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.add_another_page)) }
                        Button(onClick = { keepPage(f) { stage = Stage.DONE } }, Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(if (redo >= 0) R.string.apply else R.string.finish)) }
                    }
                }
                Stage.DONE -> {
                    val r = result
                    if (r == null) Column(Modifier.fillMaxSize().padding(16.dp)) {
                        Text(pluralStringResource(R.plurals.scan_pages_n, pages.size, pages.size), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.scan_pages_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 12.dp)) {
                            itemsIndexed(pages, key = { _, p -> p.file.name }) { i, p ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box {
                                        // Tap a page to crop it again (from the photo as it was taken).
                                        Image(p.thumb.asImageBitmap(), stringResource(R.string.page_n, i + 1), Modifier.size(110.dp, 150.dp).background(Color.White)
                                            .androidx_clickable(p.original != null) {
                                                scope.launch {
                                                    val o = p.original ?: return@launch
                                                    val b = withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(o.path) } ?: return@launch
                                                    shot = b; original = o; quad = p.quad; filter = p.filter; redo = i; stage = Stage.CROP
                                                }
                                            })
                                        IconButton(onClick = { pages.removeAt(i); p.file.delete(); p.original?.delete(); java.io.File(p.file.path.removeSuffix(".jpg") + ".crop").delete() }, Modifier.align(Alignment.TopEnd).background(Color(0x88000000), CircleShape).size(36.dp)) {
                                            Icon(Icons.Outlined.Close, stringResource(R.string.remove), tint = Color.White)
                                        }
                                    }
                                    // Order of the pages.
                                    Row {
                                        IconButton(onClick = { val x = pages.removeAt(i); pages.add(i - 1, x) }, enabled = i > 0) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.move_left)) }
                                        IconButton(onClick = { val x = pages.removeAt(i); pages.add(i + 1, x) }, enabled = i < pages.size - 1) { Icon(Icons.AutoMirrored.Outlined.ArrowForward, stringResource(R.string.move_right)) }
                                    }
                                }
                            }
                        }
                        androidx.compose.material3.OutlinedTextField(docName, { docName = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.file_name)) }, suffix = { Text(".pdf") })
                        Spacer(Modifier.weight(1f))
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.scan_recognise), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(R.string.scan_recognise_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(recognise, { recognise = it })
                        }
                        // Two photos: perhaps the two sides of an ID card, which offices want on one page.
                        if (pages.size == 2) Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.scan_id_card), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(R.string.scan_id_card_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(idCard, { idCard = it })
                        }
                        OutlinedButton(onClick = { stage = Stage.CAMERA }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.add_another_page)) }
                        Button(enabled = pages.isNotEmpty(), onClick = {
                            busy = ctx.getString(R.string.creating_pdf)
                            scope.launch {
                                if (recognise) busy = ctx.getString(R.string.ocr_working)
                                runCatching {
                                    val files = pages.map { it.file }
                                    withContext(Dispatchers.IO) {
                                        val name = docName.trim().ifBlank { ctx.getString(R.string.scan_name) }.replace(Regex("[\\\\/:*?\"<>|]"), "-") + ".pdf"
                                        // With recognition: Tesseract writes the page images plus an invisible,
                                        // searchable text layer. Any OCR failure falls back to an image-only PDF.
                                        val card = if (idCard && files.size == 2) vm.library.createFile("", name) { out -> PdfTools.idCardPdf({ files[0].inputStream() }, { files[1].inputStream() }, out) } else null
                                        val searchable = if (!recognise || card != null) null else runCatching {
                                            val dir = java.io.File(ctx.cacheDir, "tmp/scan-${System.nanoTime()}").apply { mkdirs() }
                                            try {
                                                val pdf = java.io.File(dir, "scan.pdf")
                                                // Progress page by page: recognising a long scan takes a while.
                                                io.matita.ocr.OcrEngine.open(ctx).use { it.searchablePdf(files, pdf, name) { p -> busy = ctx.getString(R.string.ocr_page_x_of_y, p + 1, files.size) } }
                                                vm.library.createFile("", name) { out -> pdf.inputStream().use { it.copyTo(out) } }
                                            } finally { dir.deleteRecursively() }
                                        }.getOrNull()
                                        val e = card ?: searchable ?: vm.library.createFile("", name) { out -> PdfTools.imagesToPdf(files.map { f -> { f.inputStream() } }, true, 0.88f, out) }
                                        DocRef(e.uri, e.name, DocFormat.PDF.mime)
                                    }
                                }.onSuccess { result = it; vm.library.recordOpened(it.uri, it.name, it.mime); discardDraft() }.onFailure { vm.say(friendlyError(ctx, it)) }
                                busy = null
                            }
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 8.dp)) { Text(stringResource(R.string.save_as_pdf)) }
                    } else Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.scan_saved), style = MaterialTheme.typography.headlineSmall)
                        Text(r.name, style = MaterialTheme.typography.titleMedium)
                        val wa = remember { vm.io.whatsappPackage() }
                        if (sendAfter && wa != null) Button(onClick = { ctx.startActivity(vm.io.shareIntent(listOf(r), wa)) }, Modifier.fillMaxWidth().heightIn(min = 60.dp)) { Text(stringResource(R.string.send_whatsapp)) }
                        Button(onClick = { ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(r)), ctx.getString(R.string.share_with))) }, Modifier.fillMaxWidth().heightIn(min = 60.dp)) { Text(stringResource(R.string.share)) }
                        OutlinedButton(onClick = { vm.replace(Screen.Editor(r)) }, Modifier.fillMaxWidth().heightIn(min = 60.dp)) { Text(stringResource(R.string.open)) }
                        TextButton(onClick = { vm.home() }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.go_home)) }
                    }
                }
            }
        }
    }
    busy?.let { BusyOverlay(it) }
    askResume?.let { files ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.scan_resume_title)) },
            text = { Text(pluralStringResource(R.plurals.scan_resume_body, files.size, files.size)) },
            confirmButton = {
                Button(onClick = {
                    askResume = null
                    scope.launch {
                        val restored = withContext(Dispatchers.IO) { files.mapNotNull { f -> readThumb(f)?.let { restorePage(f, it) } } }
                        pages.addAll(0, restored)
                        // A photo shared just now stays in cropping; it is added after these.
                        if (shot == null) stage = Stage.DONE
                    }
                }) { Text(stringResource(R.string.scan_resume)) }
            },
            dismissButton = { TextButton(onClick = { askResume = null; discardDraft() }) { Text(stringResource(R.string.discard)) } },
        )
    }
    if (askLeave) AlertDialog(
        onDismissRequest = { askLeave = false },
        title = { Text(stringResource(R.string.scan_leave_title)) },
        text = { Text(pluralStringResource(R.plurals.scan_leave_body, pages.size, pages.size)) },
        confirmButton = { Button(onClick = { askLeave = false; stage = Stage.DONE }) { Text(stringResource(R.string.save_as_pdf)) } },
        dismissButton = {
            Row {
                TextButton(onClick = { askLeave = false }) { Text(stringResource(R.string.cancel)) }
                TextButton(onClick = { askLeave = false; discardDraft(); vm.back() }) { Text(stringResource(R.string.discard)) }
            }
        },
    )
}

@Composable
private fun CameraStage(pageCount: Int, onCaptured: (Bitmap) -> Unit, onBurst: (Bitmap) -> Unit, onGallery: () -> Unit, onFinish: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val capture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()).build()
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var live by remember { mutableStateOf<Quad?>(null) }
    var auto by remember { mutableStateOf(true) }
    var capturing by remember { mutableStateOf(false) }
    val history = remember { ArrayDeque<Quad>() }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    var many by remember { mutableStateOf(false) }

    fun take() {
        if (capturing) return
        capturing = true
        capture.takePicture(ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val rot = image.imageInfo.rotationDegrees
                val bmp = image.toBitmap()
                image.close()
                val scaled = downscale(bmp, 2600)
                val upright = ScanImage.rotate(scaled, rot)
                if (many) onBurst(upright) else onCaptured(upright)
                capturing = false
            }
            override fun onError(e: ImageCaptureException) { capturing = false }
        })
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { c ->
            val view = PreviewView(c).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
            val providerFuture = ProcessCameraProvider.getInstance(c)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val selector = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
                val preview = Preview.Builder().setResolutionSelector(selector).build().also { it.setSurfaceProvider(view.surfaceProvider) }
                val analysis = ImageAnalysis.Builder().setResolutionSelector(selector).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                var last = 0L
                analysis.setAnalyzer(analysisExecutor) { img ->
                    val now = System.currentTimeMillis()
                    if (now - last < 120) { img.close(); return@setAnalyzer }
                    last = now
                    val plane = img.planes[0]
                    val buf = plane.buffer
                    val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                    val q = ScanImage.detect(bytes, img.width, img.height, plane.rowStride)?.let { rotateQuad(it, img.imageInfo.rotationDegrees) }
                    img.close()
                    view.post {
                        live = q
                        if (q == null) history.clear() else { history.addLast(q); if (history.size > 10) history.removeFirst() }
                        // Auto-capture: a sheet detected and steady for ~1.2 s.
                        if (auto && !capturing && history.size >= 10 && history.all { it.distance(history.last()) < 0.025f } && q != null && q.area() > 0.2f) {
                            history.clear(); take()
                        }
                    }
                }
                provider.unbindAll()
                camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
            }, ContextCompat.getMainExecutor(c))
            view
        }, modifier = Modifier.fillMaxSize())

        // Overlay of the detected sheet, mapped onto the letterboxed 3:4 preview.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
            val imgW: Float; val imgH: Float
            // The picture is 3:4 upright, or 4:3 when the phone is turned.
            val aspect = if (w > h) 4f / 3f else 3f / 4f
            if (w / h > aspect) { imgH = h; imgW = h * aspect } else { imgW = w; imgH = w / aspect }
            val ox = (w - imgW) / 2; val oy = (h - imgH) / 2
            Canvas(Modifier.fillMaxSize()) {
                live?.let { q ->
                    val path = Path().apply {
                        q.points.forEachIndexed { i, p -> val x = ox + p.x * imgW; val y = oy + p.y * imgH; if (i == 0) moveTo(x, y) else lineTo(x, y) }
                        close()
                    }
                    drawPath(path, Color(0x5514403B)); drawPath(path, Color(0xFF7FC4B8), style = Stroke(6f))
                }
            }
        }
        Surface(color = Color(0xAA000000), modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()) {
            Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(if (live != null) R.string.scan_hold_still else R.string.scan_point_camera), color = Color.White, style = MaterialTheme.typography.bodyLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onGallery) { Text(stringResource(R.string.from_gallery), color = Color.White) }
                    Surface(onClick = { take() }, shape = CircleShape, color = Color.White, modifier = Modifier.size(76.dp).semantics { contentDescription = ctx.getString(R.string.take_photo) }) {
                        Box(contentAlignment = Alignment.Center) { if (capturing) CircularProgressIndicator() else Icon(Icons.Outlined.PhotoCamera, null, tint = Color.Black, modifier = Modifier.size(36.dp)) }
                    }
                    if (pageCount > 0) TextButton(onClick = onFinish) { Text(stringResource(R.string.finish_n, pageCount), color = Color.White) }
                    else Spacer(Modifier.size(64.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.auto_capture), color = Color.White); Spacer(Modifier.size(8.dp))
                    Switch(auto, { auto = it })
                    Spacer(Modifier.size(16.dp))
                    // Several pages in a row: each one is cropped and cleaned up by itself.
                    Text(stringResource(R.string.scan_many), color = Color.White); Spacer(Modifier.size(8.dp))
                    Switch(many, { many = it })
                    Spacer(Modifier.size(16.dp))
                    IconButton(onClick = { torch = !torch; camera?.cameraControl?.enableTorch(torch) }, enabled = camera?.cameraInfo?.hasFlashUnit() == true) {
                        Icon(if (torch) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff, stringResource(if (torch) R.string.flash_off else R.string.flash_on), tint = Color.White)
                    }
                }
            }
        }
    }
    DisposableEffect(Unit) { onDispose { analysisExecutor.shutdown() } }
}

/** The analysis frame is in sensor orientation; rotate the quad to match the upright picture. */
private fun rotateQuad(q: Quad, deg: Int): Quad {
    fun r(p: PointF) = when (deg) { 90 -> PointF(1 - p.y, p.x); 180 -> PointF(1 - p.x, 1 - p.y); 270 -> PointF(p.y, 1 - p.x); else -> p }
    val pts = q.points.map(::r)
    // re-order so the corners are again tl, tr, br, bl
    val tl = pts.minBy { it.x + it.y }; val br = pts.maxBy { it.x + it.y }
    val tr = pts.maxBy { it.x - it.y }; val bl = pts.minBy { it.x - it.y }
    return Quad(tl, tr, br, bl)
}

/** Photo with four draggable corners (large touch targets). */
@Composable
private fun CropView(b: Bitmap, quad: Quad, onChange: (Quad) -> Unit, modifier: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val ratio = b.width / b.height.toFloat()
        Box(Modifier.aspectRatio(ratio)) {
            val img = remember(b) { b.asImageBitmap() }
            Image(img, stringResource(R.string.scanned_page), Modifier.fillMaxSize())
            var dragging by remember { mutableStateOf(-1) }
            Canvas(Modifier.fillMaxSize().pointerInput(quad) {
                detectDragGestures(
                    onDragStart = { o ->
                        dragging = quad.points.withIndex().minBy { (_, p) -> kotlin.math.hypot(p.x * size.width - o.x, p.y * size.height - o.y) }.index
                    },
                    onDrag = { c, _ ->
                        c.consume()
                        val np = PointF((c.position.x / size.width).coerceIn(0f, 1f), (c.position.y / size.height).coerceIn(0f, 1f))
                        val pts = quad.points.toMutableList(); if (dragging >= 0) pts[dragging] = np
                        onChange(Quad(pts[0], pts[1], pts[2], pts[3]))
                    },
                    onDragEnd = { dragging = -1 },
                )
            }) {
                val pts = quad.points.map { Offset(it.x * size.width, it.y * size.height) }
                val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                drawPath(path, Color(0x3314403B)); drawPath(path, Color(0xFF7FC4B8), style = Stroke(5f))
                pts.forEach { drawCircle(Color.White, 26f, it); drawCircle(Color(0xFF14403B), 18f, it) }
                // A magnifier while a corner moves: the finger hides it, the circle shows it twice as big.
                if (dragging >= 0) {
                    val p = pts[dragging]
                    val r = 110f
                    val c = Offset(if (p.x < size.width / 2) size.width - r - 16f else r + 16f, r + 16f)
                    val clip = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
                    clipPath(clip) {
                        // The whole photo at twice the size, placed so the corner sits under the cross.
                        drawCircle(Color.Black, r, c)
                        drawImage(img, androidx.compose.ui.unit.IntOffset.Zero, androidx.compose.ui.unit.IntSize(img.width, img.height),
                            androidx.compose.ui.unit.IntOffset((c.x - 2 * p.x).toInt(), (c.y - 2 * p.y).toInt()),
                            androidx.compose.ui.unit.IntSize((2 * size.width).toInt(), (2 * size.height).toInt()))
                        // The edge being placed, so its line can be matched to the paper.
                        val lp = pts.map { Offset(c.x + 2 * (it.x - p.x), c.y + 2 * (it.y - p.y)) }
                        val lpath = Path().apply { moveTo(lp[0].x, lp[0].y); lp.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                        drawPath(lpath, Color(0xFF7FC4B8), style = Stroke(3f))
                    }
                    drawCircle(Color.White, r, c, style = Stroke(5f))
                    drawLine(Color(0xFF7FC4B8), Offset(c.x - 14, c.y), Offset(c.x + 14, c.y), 3f); drawLine(Color(0xFF7FC4B8), Offset(c.x, c.y - 14), Offset(c.x, c.y + 14), 3f)
                }
            }
        }
    }
}

private fun Modifier.androidx_clickable(enabled: Boolean, onClick: () -> Unit) = this.then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)

/** A page left from an interrupted scan, with the photo it came from and how it was cropped. */
private fun restorePage(f: java.io.File, thumb: Bitmap): ScanPage {
    val stamp = f.name.removePrefix("p").removeSuffix(".jpg")
    val orig = java.io.File(f.parentFile, "o$stamp.orig").takeIf { it.exists() }
    val parts = runCatching { java.io.File(f.parentFile, "p$stamp.crop").readText().split(',') }.getOrNull()
    val quad = parts?.takeIf { it.size >= 9 }?.let { p ->
        val n = p.take(8).map { it.toFloat() }
        Quad(PointF(n[0], n[1]), PointF(n[2], n[3]), PointF(n[4], n[5]), PointF(n[6], n[7]))
    } ?: Quad.DEFAULT
    val filter = parts?.getOrNull(8)?.let { n -> ScanFilter.entries.firstOrNull { it.name == n } } ?: ScanFilter.ENHANCED
    return ScanPage(f, thumb, orig, quad, filter)
}

private fun downscale(b: Bitmap, maxSide: Int): Bitmap {
    val s = maxSide / maxOf(b.width, b.height).toFloat()
    return if (s >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * s).toInt(), (b.height * s).toInt(), true).also { b.recycle() }
}

private fun loadBitmap(ctx: android.content.Context, uri: android.net.Uri): Bitmap {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / sample > 2600) sample *= 2
    val bmp = ctx.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) }!!
    val rot = ctx.contentResolver.openInputStream(uri)!!.use { androidx.exifinterface.media.ExifInterface(it).rotationDegrees }
    return ScanImage.rotate(bmp, rot)
}

