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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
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
private class ScanPage(val file: java.io.File, val thumb: Bitmap)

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
fun ScannerScreen(vm: AppViewModel, sendAfter: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }

    var stage by remember { mutableStateOf(Stage.CAMERA) }
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    var quad by remember { mutableStateOf(Quad.DEFAULT) }
    var cropped by remember { mutableStateOf<Bitmap?>(null) }
    var filter by remember { mutableStateOf(ScanFilter.ENHANCED) }
    var filtered by remember { mutableStateOf<Bitmap?>(null) }
    val pages = remember { mutableStateListOf<ScanPage>() }
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<DocRef?>(null) }
    var recognise by remember { mutableStateOf(true) }
    val draftDir = remember { java.io.File(ctx.filesDir, "scan-draft").apply { mkdirs() } }
    var askResume by remember { mutableStateOf<List<java.io.File>?>(null) }
    var askLeave by remember { mutableStateOf(false) }

    // Pages left from a scan that was interrupted (app closed, phone restarted…): offer them back.
    LaunchedEffect(Unit) {
        val left = withContext(Dispatchers.IO) { draftDir.listFiles { f -> f.name.endsWith(".jpg") }?.sortedBy { it.name }.orEmpty() }
        if (left.isNotEmpty() && pages.isEmpty()) askResume = left
    }

    /** Keeps a finished page as a JPEG in the draft folder; only a small picture stays in memory. */
    fun keepPage(b: Bitmap, then: () -> Unit) {
        busy = ctx.getString(R.string.working)
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val f = java.io.File(draftDir, "p${System.currentTimeMillis()}.jpg")
                    f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    ScanPage(f, thumbOf(b))
                }
            }.onSuccess { pages.add(it); shot = null; cropped = null; filtered = null; then() }
                .onFailure { vm.say(friendlyError(ctx, it)) }
            busy = null
        }
    }
    fun discardDraft() { pages.clear(); scope.launch(Dispatchers.IO) { draftDir.listFiles()?.forEach { it.delete() } } }
    /** Leaving with pages not yet saved asks first; nothing scanned is lost silently. */
    fun leave() { if (result == null && pages.isNotEmpty()) askLeave = true else vm.back() }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val b = withContext(Dispatchers.IO) { runCatching { loadBitmap(ctx, uri) }.getOrNull() } ?: return@launch
            shot = b; quad = withContext(Dispatchers.Default) { ScanImage.detect(b) } ?: Quad.DEFAULT; stage = Stage.CROP
        }
    }

    BackHandler(enabled = stage == Stage.CROP || stage == Stage.FILTER) { stage = Stage.CAMERA }
    BackHandler(enabled = (stage == Stage.CAMERA || stage == Stage.DONE) && result == null && pages.isNotEmpty()) { askLeave = true }

    Scaffold(topBar = { MatitaTopBar(stringResource(R.string.tool_scan), onBack = { leave() }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            when (stage) {
                Stage.CAMERA -> {
                    if (!granted) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                            io.matita.app.ui.common.ToolStart(
                                io.matita.app.ui.home.Tool.SCAN.icon, stringResource(R.string.tool_scan), stringResource(R.string.camera_permission_body),
                                stringResource(R.string.allow_camera), onAction = { ask.launch(Manifest.permission.CAMERA) },
                            ) {
                                OutlinedButton(onClick = { gallery.launch("image/*") }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.from_gallery)) }
                            }
                        }
                    } else CameraStage(
                        pageCount = pages.size,
                        onCaptured = { b -> shot = b; scope.launch { quad = withContext(Dispatchers.Default) { ScanImage.detect(b) } ?: Quad.DEFAULT; stage = Stage.CROP } },
                        onGallery = { gallery.launch("image/*") },
                        onFinish = { stage = Stage.DONE },
                    )
                }
                Stage.CROP -> shot?.let { b ->
                    Text(stringResource(R.string.scan_adjust_corners), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(12.dp))
                    CropView(b, quad, { quad = it }, Modifier.weight(1f).fillMaxWidth().padding(12.dp))
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { stage = Stage.CAMERA }, Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.retake)) }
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
                        OutlinedButton(onClick = { keepPage(f) { stage = Stage.CAMERA } }, Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.add_another_page)) }
                        Button(onClick = { keepPage(f) { stage = Stage.DONE } }, Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.finish)) }
                    }
                }
                Stage.DONE -> {
                    val r = result
                    if (r == null) Column(Modifier.fillMaxSize().padding(16.dp)) {
                        Text(pluralStringResource(R.plurals.scan_pages_n, pages.size, pages.size), style = MaterialTheme.typography.titleLarge)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 12.dp)) {
                            itemsIndexed(pages, key = { _, p -> p.file.name }) { i, p ->
                                Box {
                                    Image(p.thumb.asImageBitmap(), stringResource(R.string.page_n, i + 1), Modifier.size(110.dp, 150.dp).background(Color.White))
                                    IconButton(onClick = { pages.removeAt(i); p.file.delete() }, Modifier.align(Alignment.TopEnd).background(Color(0x88000000), CircleShape).size(36.dp)) {
                                        Icon(Icons.Outlined.Close, stringResource(R.string.remove), tint = Color.White)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.scan_recognise), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(R.string.scan_recognise_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(recognise, { recognise = it })
                        }
                        OutlinedButton(onClick = { stage = Stage.CAMERA }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.add_another_page)) }
                        Button(enabled = pages.isNotEmpty(), onClick = {
                            busy = ctx.getString(R.string.creating_pdf)
                            scope.launch {
                                if (recognise) busy = ctx.getString(R.string.ocr_working)
                                runCatching {
                                    val files = pages.map { it.file }
                                    withContext(Dispatchers.IO) {
                                        val name = ctx.getString(R.string.scan_name) + " " + SimpleDateFormat("d MMM yyyy HH.mm", Locale.getDefault()).format(Date()) + ".pdf"
                                        // With recognition: Tesseract writes the page images plus an invisible,
                                        // searchable text layer. Any OCR failure falls back to an image-only PDF.
                                        val searchable = if (!recognise) null else runCatching {
                                            val dir = java.io.File(ctx.cacheDir, "tmp/scan-${System.nanoTime()}").apply { mkdirs() }
                                            try {
                                                val pdf = java.io.File(dir, "scan.pdf")
                                                io.matita.ocr.OcrEngine.open(ctx).use { it.searchablePdf(files, pdf, name) }
                                                vm.library.createFile("", name) { out -> pdf.inputStream().use { it.copyTo(out) } }
                                            } finally { dir.deleteRecursively() }
                                        }.getOrNull()
                                        val e = searchable ?: vm.library.createFile("", name) { out -> PdfTools.imagesToPdf(files.map { f -> { f.inputStream() } }, true, 0.88f, out) }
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
                        val restored = withContext(Dispatchers.IO) { files.mapNotNull { f -> readThumb(f)?.let { ScanPage(f, it) } } }
                        pages.addAll(restored); stage = Stage.DONE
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
private fun CameraStage(pageCount: Int, onCaptured: (Bitmap) -> Unit, onGallery: () -> Unit, onFinish: () -> Unit) {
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

    fun take() {
        if (capturing) return
        capturing = true
        capture.takePicture(ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val rot = image.imageInfo.rotationDegrees
                val bmp = image.toBitmap()
                image.close()
                val scaled = downscale(bmp, 2600)
                onCaptured(ScanImage.rotate(scaled, rot)); capturing = false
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
                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
            }, ContextCompat.getMainExecutor(c))
            view
        }, modifier = Modifier.fillMaxSize())

        // Overlay of the detected sheet, mapped onto the letterboxed 3:4 preview.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
            val imgW: Float; val imgH: Float
            if (w / h > 3f / 4f) { imgH = h; imgW = h * 3 / 4 } else { imgW = w; imgH = w * 4 / 3 }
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.auto_capture), color = Color.White); Spacer(Modifier.size(8.dp))
                    Switch(auto, { auto = it })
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
            Image(b.asImageBitmap(), stringResource(R.string.scanned_page), Modifier.fillMaxSize())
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
            }
        }
    }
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

