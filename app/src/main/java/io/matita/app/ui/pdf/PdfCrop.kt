// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.pdf

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.matita.app.R
import io.matita.pdf.PageCrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Crop the selected pages: the first one is shown with a frame to drag by its corners, its edges
 * or its middle. "Remove white margins" finds where the ink is. The same crop goes to every page
 * chosen (book scans and slides usually share their margins).
 */
@Composable
internal fun CropDialog(d: PdfDoc, page: Int, count: Int, initial: PageCrop?, onDismiss: () -> Unit, onApply: (PageCrop?) -> Unit) {
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(page) { bmp = withContext(Dispatchers.IO) { runCatching { d.render(page, 900) }.getOrNull() } }
    var crop by remember { mutableStateOf(initial ?: PageCrop(0f, 0f, 1f, 1f)) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val bars = io.matita.app.ui.common.FillScreenWindow()
        Surface(Modifier.fillMaxSize(), color = Color(0xFF26262B)) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(bars)) {
                val wide = maxWidth > maxHeight
                @Composable fun header() {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, stringResource(R.string.cancel), tint = Color.White) }
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.crop), style = MaterialTheme.typography.titleLarge, color = Color.White)
                            Text(stringResource(R.string.page_n, page + 1), style = MaterialTheme.typography.labelMedium, color = Color(0xFFC9C7CF))
                        }
                    }
                    Text(stringResource(R.string.crop_hint), style = MaterialTheme.typography.bodyMedium, color = Color(0xFFC9C7CF),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
                @Composable fun pageArea(m: Modifier) = Box(m.padding(28.dp), contentAlignment = Alignment.Center) {
                    val b = bmp
                    if (b == null) CircularProgressIndicator(color = Color.White)
                    else Box(Modifier.aspectRatio(b.width.toFloat() / b.height)) {
                        Image(b.asImageBitmap(), stringResource(R.string.page_n, page + 1), Modifier.fillMaxSize().background(Color.White))
                        CropFrame(crop) { crop = it }
                    }
                }
                @Composable fun autoButton(m: Modifier) = OutlinedButton(onClick = { bmp?.let { inkBounds(it) }?.let { crop = it } }, enabled = bmp != null,
                    modifier = m.heightIn(min = 52.dp)) { Text(stringResource(R.string.crop_auto), color = Color.White) }
                @Composable fun wholeButton(m: Modifier) = OutlinedButton(onClick = { crop = PageCrop(0f, 0f, 1f, 1f) }, modifier = m.heightIn(min = 52.dp)) {
                    Text(stringResource(R.string.crop_whole), color = Color.White)
                }
                @Composable fun applyButton(m: Modifier) = Button(onClick = { onApply(crop.takeUnless { it.isWhole }) }, modifier = m.heightIn(min = 56.dp)) {
                    Text(pluralStringResource(R.plurals.crop_apply, count, count))
                }
                if (wide) Row(Modifier.fillMaxSize()) {
                    // Landscape: the page takes the height, the controls stand beside it.
                    pageArea(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        header()
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            autoButton(Modifier.fillMaxWidth()); wholeButton(Modifier.fillMaxWidth()); applyButton(Modifier.fillMaxWidth())
                        }
                    }
                } else Column(Modifier.fillMaxSize()) {
                    header()
                    pageArea(Modifier.weight(1f).fillMaxWidth())
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        autoButton(Modifier.weight(1f)); wholeButton(Modifier.weight(1f))
                    }
                    applyButton(Modifier.fillMaxWidth().padding(16.dp))
                }
            }
        }
    }
}

private enum class Grab { TL, TR, BL, BR, L, T, R, B, MOVE }

@Composable
private fun CropFrame(crop: PageCrop, onChange: (PageCrop) -> Unit) {
    val reach = with(LocalDensity.current) { 28.dp.toPx() }
    val minSide = 0.05f
    var current by remember { mutableStateOf(crop) }
    current = crop
    Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
        var grab = Grab.MOVE
        detectDragGestures(onDragStart = { p ->
            val w = size.width.toFloat(); val h = size.height.toFloat(); val c = current
            val l = c.left * w; val t = c.top * h; val r = c.right * w; val bt = c.bottom * h
            fun near(x: Float, y: Float) = (p - Offset(x, y)).getDistance() < reach * 1.4f
            grab = when {
                near(l, t) -> Grab.TL; near(r, t) -> Grab.TR; near(l, bt) -> Grab.BL; near(r, bt) -> Grab.BR
                kotlin.math.abs(p.x - l) < reach && p.y in t..bt -> Grab.L
                kotlin.math.abs(p.x - r) < reach && p.y in t..bt -> Grab.R
                kotlin.math.abs(p.y - t) < reach && p.x in l..r -> Grab.T
                kotlin.math.abs(p.y - bt) < reach && p.x in l..r -> Grab.B
                else -> Grab.MOVE
            }
        }) { change, drag ->
            change.consume()
            val dx = drag.x / size.width; val dy = drag.y / size.height
            val c = current
            var l = c.left; var t = c.top; var r = c.right; var b = c.bottom
            when (grab) {
                Grab.TL -> { l += dx; t += dy }; Grab.TR -> { r += dx; t += dy }
                Grab.BL -> { l += dx; b += dy }; Grab.BR -> { r += dx; b += dy }
                Grab.L -> l += dx; Grab.R -> r += dx; Grab.T -> t += dy; Grab.B -> b += dy
                Grab.MOVE -> {
                    val mx = dx.coerceIn(-l, 1f - r); val my = dy.coerceIn(-t, 1f - b)
                    l += mx; r += mx; t += my; b += my
                }
            }
            l = l.coerceIn(0f, r - minSide); t = t.coerceIn(0f, b - minSide)
            r = r.coerceIn(l + minSide, 1f); b = b.coerceIn(t + minSide, 1f)
            current = PageCrop(l, t, r, b); onChange(current)
        }
    }) { drawFrame(crop) }
}

private fun DrawScope.drawFrame(c: PageCrop) {
    val r = Rect(c.left * size.width, c.top * size.height, c.right * size.width, c.bottom * size.height)
    // What is cut away is dimmed, so the kept part reads at a glance.
    clipRect(r.left, r.top, r.right, r.bottom, ClipOp.Difference) { drawRect(Color(0x99000000)) }
    drawRect(Color.White, r.topLeft, r.size, style = Stroke(2.dp.toPx()))
    // Thirds, as in photo croppers: easier to centre.
    val thin = Stroke(1.dp.toPx())
    for (k in 1..2) {
        val x = r.left + r.width * k / 3; val y = r.top + r.height * k / 3
        drawLine(Color(0x66FFFFFF), Offset(x, r.top), Offset(x, r.bottom), thin.width)
        drawLine(Color(0x66FFFFFF), Offset(r.left, y), Offset(r.right, y), thin.width)
    }
    val len = 18.dp.toPx(); val w = 4.dp.toPx(); val accent = Color(0xFFFFFFFF)
    for ((x, y, sx, sy) in listOf(Corner(r.left, r.top, 1f, 1f), Corner(r.right, r.top, -1f, 1f), Corner(r.left, r.bottom, 1f, -1f), Corner(r.right, r.bottom, -1f, -1f))) {
        drawLine(accent, Offset(x, y), Offset(x + sx * len, y), w)
        drawLine(accent, Offset(x, y), Offset(x, y + sy * len), w)
    }
    // Edge grips in the middle of each side.
    val g = 14.dp.toPx()
    drawLine(accent, Offset(r.center.x - g, r.top), Offset(r.center.x + g, r.top), w)
    drawLine(accent, Offset(r.center.x - g, r.bottom), Offset(r.center.x + g, r.bottom), w)
    drawLine(accent, Offset(r.left, r.center.y - g), Offset(r.left, r.center.y + g), w)
    drawLine(accent, Offset(r.right, r.center.y - g), Offset(r.right, r.center.y + g), w)
}

private data class Corner(val x: Float, val y: Float, val sx: Float, val sy: Float)

/** Dims what a crop cuts away on a thumbnail drawn in [area]. */
internal fun DrawScope.dimOutside(c: PageCrop, area: Rect) {
    val r = Rect(area.left + c.left * area.width, area.top + c.top * area.height, area.left + c.right * area.width, area.top + c.bottom * area.height)
    // The whole thumbnail outside the kept part, also the strip around a narrow page.
    clipRect(r.left, r.top, r.right, r.bottom, ClipOp.Difference) { drawRect(Color(0xAA000000)) }
}

/** Where the ink is on a rendered page (anything clearly darker than paper), with a little air around it. */
internal fun inkBounds(b: Bitmap): PageCrop? {
    val w = b.width; val h = b.height
    val row = IntArray(w)
    var top = -1; var bottom = -1; var left = w; var right = -1
    for (y in 0 until h) {
        b.getPixels(row, 0, w, 0, y, w, 1)
        var any = false
        for (x in 0 until w) {
            val p = row[x]
            val dark = ((p shr 16) and 255) < 225 || ((p shr 8) and 255) < 225 || (p and 255) < 225
            if (dark) { any = true; if (x < left) left = x; if (x > right) right = x }
        }
        if (any) { if (top < 0) top = y; bottom = y }
    }
    if (top < 0) return null
    val padX = 0.015f; val padY = 0.015f * w / h
    return PageCrop(
        (left.toFloat() / w - padX).coerceAtLeast(0f), (top.toFloat() / h - padY).coerceAtLeast(0f),
        ((right + 1f) / w + padX).coerceAtMost(1f), ((bottom + 1f) / h + padY).coerceAtMost(1f))
}
