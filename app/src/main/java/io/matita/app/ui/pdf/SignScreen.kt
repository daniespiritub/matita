// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.pdf

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NavigateBefore
import androidx.compose.material.icons.automirrored.outlined.NavigateNext
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.BusyOverlay
import io.matita.app.ui.common.MatitaTopBar
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.editor.text.ErrorBox
import io.matita.app.ui.nav.Screen
import io.matita.pdf.PdfRect
import io.matita.pdf.PdfTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

/**
 * Handwritten signature: draw with a finger, place it on a page, save a
 * signed copy. This is a visual signature (an image), NOT a cryptographic
 * digital signature; the screen says so.
 */
@Composable
fun SignScreen(vm: AppViewModel, ref: DocRef, guided: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sigDir = remember { File(ctx.filesDir, "signatures").apply { mkdirs() } }
    var step by remember { mutableIntStateOf(0) } // 0 draw/pick, 1 place, 2 done
    var signature by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf<DocRef?>(null) }
    var doc by remember { mutableStateOf<PdfDoc?>(null) }
    var password by remember { mutableStateOf<String?>(null) }
    var askPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(ref, password) {
        doc?.close(); doc = null
        try { doc = withContext(Dispatchers.IO) { PdfDoc.open(vm.io, ref, password) } }
        catch (e: NeedsPasswordException) { askPassword = true }
        catch (t: Throwable) { error = t }
    }
    DisposableEffect(Unit) { onDispose { doc?.close() } }

    val totalSteps = if (guided) 5 else 3
    val stepOffset = if (guided) 1 else 0 // in the guide, step 1 was choosing the document

    Scaffold(topBar = { MatitaTopBar(stringResource(R.string.sign_title), onBack = { if (step > 0 && step < 2) step-- else vm.back() }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(16.dp)) {
            LinearProgressIndicator(progress = { (if (step == 2) totalSteps else step + 1 + stepOffset) / totalSteps.toFloat() }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.step_x_of_y, if (step == 2) totalSteps else step + 1 + stepOffset, totalSteps), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 8.dp))
            when {
                error != null -> ErrorBox(friendlyError(error!!)) { vm.back() }
                step == 0 -> DrawStep(sigDir, onDone = { signature = it; step = 1 })
                step == 1 -> doc?.let { d ->
                    PlaceStep(d, signature!!) { placements ->
                        busy = true
                        scope.launch {
                            val png = ByteArrayOutputStream().also { signature!!.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                            runCatching {
                                pdfCopy(vm, ref, ctx.getString(R.string.suffix_signed)) { input, out ->
                                    // Every place chosen (one per page, initials on each sheet…) in the same signed copy.
                                    var bytes = input.readBytes()
                                    placements.forEachIndexed { k, (page, rect) ->
                                        if (k == placements.lastIndex) PdfTools.stampImage(bytes.inputStream(), password, page, rect, png, out)
                                        else bytes = ByteArrayOutputStream().also { PdfTools.stampImage(bytes.inputStream(), password, page, rect, png, it) }.toByteArray()
                                    }
                                }
                            }
                                .onSuccess { result = it; vm.library.recordOpened(it.uri, it.name, it.mime); step = 2 }
                                .onFailure { vm.say(friendlyError(ctx, it)) }
                            busy = false
                        }
                    }
                } ?: CircularProgressIndicator()
                else -> DoneStep(vm, result!!, guided)
            }
        }
    }
    if (askPassword) PasswordDialog(wrong = password != null, onOk = { askPassword = false; password = it }, onCancel = { askPassword = false; vm.back() })
    if (busy) BusyOverlay(stringResource(R.string.saving_signed))
}

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun DrawStep(dir: File, onDone: (Bitmap) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var color by remember { mutableStateOf(Color(0xFF0B1F5C)) }
    var saved by remember { mutableStateOf(dir.listFiles()?.filter { it.extension == "png" }?.sortedByDescending { it.lastModified() }.orEmpty()) }
    var size by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
    var remember by remember { mutableStateOf(true) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(stringResource(R.string.sign_draw_instruction), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.sign_visual_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(12.dp))
        if (saved.isNotEmpty()) {
            Text(stringResource(R.string.saved_signatures), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(saved, key = { it.name }) { f ->
                    val bmp = remember(f) { BitmapFactory.decodeFile(f.path) } ?: return@items
                    Surface(shape = RoundedCornerShape(12.dp), color = Color.White, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(bmp.asImageBitmap(), stringResource(R.string.saved_signature), Modifier.width(140.dp).height(70.dp).clickable { f.setLastModified(System.currentTimeMillis()); onDone(bmp) }.padding(6.dp))
                            IconButton(onClick = { f.delete(); saved = saved - f }) { Icon(Icons.Outlined.Delete, stringResource(R.string.delete)) }
                        }
                    }
                }
            }
        }
        if (saved.isNotEmpty()) Text(stringResource(R.string.or_draw_new), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
        // Pad height adapts to the screen so the buttons stay reachable in landscape.
        val padHeight = (LocalConfiguration.current.screenHeightDp * 0.38f).coerceIn(140f, 240f).dp
        Box(Modifier.fillMaxWidth().height(padHeight).clipToBounds().background(Color.White, RoundedCornerShape(12.dp)).border(2.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))) {
            Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                // The line starts exactly where the finger lands (no lost first millimetres), and a tap leaves a dot (the i, the full stop).
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    current = listOf(down.position)
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        c.historical.forEach { h -> current = current + h.position }
                        current = current + c.position
                        c.consume()
                    }
                    strokes.add(current); current = emptyList()
                }
            }) {
                size = this.size
                val w = inkWidth(this.size.width)
                clipRect {
                    (strokes + listOf(current)).forEach { pts ->
                        if (pts.size == 1) drawCircle(color, w / 2, pts[0])
                        else if (pts.size > 1) drawPath(smoothPath(pts) { Path() }, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    drawLine(Color(0x33000000), Offset(24f, this.size.height * 0.75f), Offset(this.size.width - 24f, this.size.height * 0.75f), 2f)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            FilterChip(color == Color(0xFF0B1F5C), { color = Color(0xFF0B1F5C) }, { Text(stringResource(R.string.ink_blue)) })
            Spacer(Modifier.size(8.dp))
            FilterChip(color == Color.Black, { color = Color.Black }, { Text(stringResource(R.string.ink_black)) })
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }, enabled = strokes.isNotEmpty()) { Text(stringResource(R.string.undo)) }
            TextButton(onClick = { strokes.clear() }, enabled = strokes.isNotEmpty()) { Text(stringResource(R.string.clear_drawing)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { remember = !remember }) {
            androidx.compose.material3.Checkbox(remember, { remember = it })
            Text(stringResource(R.string.remember_signature), style = MaterialTheme.typography.bodyLarge)
        }
        Button(onClick = {
            val bmp = toBitmap(strokes, size, color)
            if (bmp != null) {
                if (remember) {
                    // Named after its content: the same signature is never stored twice; only the last few are kept.
                    val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                    val hash = java.security.MessageDigest.getInstance("SHA-1").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
                    File(dir, "firma-$hash.png").writeBytes(bytes)
                    dir.listFiles()?.filter { it.extension == "png" }?.sortedByDescending { it.lastModified() }?.drop(MAX_SAVED_SIGNATURES)?.forEach { it.delete() }
                }
                onDone(bmp)
            }
        }, enabled = strokes.isNotEmpty(), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.use_this_signature)) }

    }
}

private const val MAX_SAVED_SIGNATURES = 6

/** Ink about as thick as a pen on paper, whatever the size of the screen. */
private fun inkWidth(padWidth: Float) = (padWidth / 140f).coerceIn(4f, 12f)

/** A smooth line through the points (curves between midpoints) instead of a chain of straight segments. */
private fun <P> smoothPath(pts: List<Offset>, make: () -> P): P where P : Any {
    val p = make()
    fun move(x: Float, y: Float) = when (p) { is Path -> p.moveTo(x, y); is android.graphics.Path -> p.moveTo(x, y); else -> Unit }
    fun quad(x1: Float, y1: Float, x2: Float, y2: Float) = when (p) { is Path -> p.quadraticTo(x1, y1, x2, y2); is android.graphics.Path -> p.quadTo(x1, y1, x2, y2); else -> Unit }
    fun line(x: Float, y: Float) = when (p) { is Path -> p.lineTo(x, y); is android.graphics.Path -> p.lineTo(x, y); else -> Unit }
    move(pts[0].x, pts[0].y)
    for (k in 1 until pts.size - 1) {
        val a = pts[k]; val b = pts[k + 1]
        quad(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2)
    }
    line(pts.last().x, pts.last().y)
    return p
}

/** Transparent PNG cropped to the drawn strokes. */
private fun toBitmap(strokes: List<List<Offset>>, size: androidx.compose.ui.geometry.Size, color: Color): Bitmap? {
    val pts = strokes.flatten()
    if (pts.isEmpty() || size.width <= 0) return null
    val ink = inkWidth(size.width)
    val pad = ink + 4f
    val minX = (pts.minOf { it.x } - pad).coerceAtLeast(0f); val minY = (pts.minOf { it.y } - pad).coerceAtLeast(0f)
    val maxX = (pts.maxOf { it.x } + pad).coerceAtMost(size.width); val maxY = (pts.maxOf { it.y } + pad).coerceAtMost(size.height)
    val w = (maxX - minX).roundToInt().coerceAtLeast(2); val h = (maxY - minY).roundToInt().coerceAtLeast(2)
    val scale = 2f // render at 2x for print quality
    val bmp = Bitmap.createBitmap((w * scale).toInt(), (h * scale).toInt(), Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val argb = android.graphics.Color.argb(255, (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt())
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeWidth = ink * scale; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
        this.color = argb
    }
    val dot = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = argb }
    strokes.forEach { s ->
        val moved = s.map { Offset((it.x - minX) * scale, (it.y - minY) * scale) }
        if (moved.size == 1) c.drawCircle(moved[0].x, moved[0].y, ink * scale / 2, dot)
        else if (moved.size > 1) c.drawPath(smoothPath(moved) { android.graphics.Path() }, p)
    }
    return bmp
}

@Composable
private fun PlaceStep(d: PdfDoc, sig: Bitmap, onPlace: (List<Pair<Int, PdfRect>>) -> Unit) {
    var page by remember { mutableIntStateOf(d.pageCount - 1) } // signatures usually go on the last page
    var pos by remember { mutableStateOf(Offset(0.55f, 0.78f)) } // fraction of page
    var widthFrac by remember { mutableFloatStateOf(0.32f) }
    val density = LocalDensity.current
    // Places already chosen (page, centre, width), shown on the page; all are stamped together.
    val placed = remember { mutableStateListOf<Triple<Int, Offset, Float>>() }
    fun rectOf(p: Int, c: Offset, wf: Float): PdfRect {
        val hFrac = wf * sig.height / sig.width / d.ratio(p)
        return d.toPdfRect(p, c.x - wf / 2, c.y - hFrac / 2, c.x + wf / 2, c.y + hFrac / 2)
    }

    val preview: @Composable (Modifier) -> Unit = { mod ->
        BoxWithConstraints(mod, contentAlignment = Alignment.Center) {
            val ratio = d.ratio(page)
            // Fit the page inside the available space in both orientations.
            val w = minOf(maxWidth, maxHeight / ratio)
            BoxWithConstraints(Modifier.size(w, w * ratio).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant).clipToBounds()) {
                val wPx = constraints.maxWidth.toFloat(); val hPx = constraints.maxHeight.toFloat()
                var bmp by remember(page) { mutableStateOf<Bitmap?>(null) }
                LaunchedEffect(page, wPx) { bmp = withContext(Dispatchers.IO) { d.render(page, wPx.toInt()) } }
                bmp?.let { Image(it.asImageBitmap(), stringResource(R.string.page_n, page + 1), Modifier.fillMaxSize()) }
                placed.filter { it.first == page }.forEach { (_, c, wf) ->
                    val pw = wPx * wf; val ph = pw * sig.height / sig.width
                    Image(sig.asImageBitmap(), null, Modifier.offset { IntOffset((c.x * wPx - pw / 2).roundToInt(), (c.y * hPx - ph / 2).roundToInt()) }
                        .size(with(density) { pw.toDp() }, with(density) { ph.toDp() }))
                }
                val sw = wPx * widthFrac; val sh = sw * sig.height / sig.width
                Image(sig.asImageBitmap(), stringResource(R.string.your_signature),
                    Modifier.offset { IntOffset((pos.x * wPx - sw / 2).roundToInt(), (pos.y * hPx - sh / 2).roundToInt()) }
                        .size(with(density) { sw.toDp() }, with(density) { sh.toDp() })
                        .border(2.dp, MaterialTheme.colorScheme.primary)
                        .pointerInput(Unit) {
                            detectDragGestures { c, amount -> c.consume(); pos = Offset((pos.x + amount.x / wPx).coerceIn(0f, 1f), (pos.y + amount.y / hPx).coerceIn(0f, 1f)) }
                        })
            }
        }
    }
    val controls: @Composable () -> Unit = {
        Text(stringResource(R.string.sign_place_instruction), style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (page > 0) page-- }, enabled = page > 0) { Icon(Icons.AutoMirrored.Outlined.NavigateBefore, stringResource(R.string.previous_page)) }
            Text(stringResource(R.string.page_x_of_y, page + 1, d.pageCount), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { if (page < d.pageCount - 1) page++ }, enabled = page < d.pageCount - 1) { Icon(Icons.AutoMirrored.Outlined.NavigateNext, stringResource(R.string.next_page)) }
        }
        Text(stringResource(R.string.signature_size), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
        Slider(widthFrac, { widthFrac = it }, valueRange = 0.08f..0.7f)
        if (placed.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(pluralStringResource(R.plurals.signatures_placed, placed.size, placed.size), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { placed.removeAt(placed.lastIndex) }) { Text(stringResource(R.string.undo)) }
        }
        Button(onClick = {
            onPlace(placed.map { (p, c, wf) -> p to rectOf(p, c, wf) } + (page to rectOf(page, pos, widthFrac)))
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(if (placed.isEmpty()) R.string.put_signature_here else R.string.put_here_and_save))
        }
        // Contracts often want a signature or initials on every page: place this one and keep going.
        OutlinedButton(onClick = {
            placed.add(Triple(page, pos, widthFrac))
            if (page < d.pageCount - 1) page++ else if (page > 0) page--
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(top = 8.dp)) { Text(stringResource(R.string.place_and_add_another)) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            preview(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { controls() }
        } else Column {
            preview(Modifier.weight(1f).fillMaxWidth())
            controls()
        }
    }
}

@Composable
private fun DoneStep(vm: AppViewModel, result: DocRef, guided: Boolean) {
    val ctx = LocalContext.current
    val wa = remember { vm.io.whatsappPackage() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.signed_done_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.signed_done_body, result.name), style = MaterialTheme.typography.bodyLarge)
        if (guided) Text(stringResource(R.string.guide_send_step), style = MaterialTheme.typography.titleMedium)
        if (wa != null) Button(onClick = { ctx.startActivity(vm.io.shareIntent(listOf(result), wa)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
            Text(stringResource(R.string.send_whatsapp))
        }
        OutlinedButton(onClick = { ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(result)), ctx.getString(R.string.share_with))) }, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
            Text(stringResource(R.string.send_other))
        }
        OutlinedButton(onClick = { vm.replace(Screen.Editor(result)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) { Text(stringResource(R.string.view_signed)) }
        TextButton(onClick = { vm.home() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.go_home)) }
    }
}
