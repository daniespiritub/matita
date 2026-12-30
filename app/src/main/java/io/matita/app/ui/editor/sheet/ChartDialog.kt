// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.sheet

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.engine.sheet.SheetSession
import kotlinx.coroutines.launch
import org.apache.poi.ss.util.CellRangeAddress
import java.io.ByteArrayOutputStream
import kotlin.math.max

enum class ChartKind { BAR, LINE, PIE }

/**
 * Chart from a range: first column = categories, other columns = series,
 * first row = series names when it is not numeric. Shown in the app and
 * savable as an image; inserting charts into the XLSX file is not
 * implemented yet (stated in the dialog).
 */
@Composable
fun ChartDialog(vm: AppViewModel, s: SheetSession, sheet: Int, selected: CellRangeAddress?, onInsert: ((CellRangeAddress, io.matita.engine.sheet.FileChartKind) -> Unit)? = null, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(ChartKind.BAR) }
    val range = selected ?: s.usedSize(sheet).let { (r, c) -> CellRangeAddress(0, r - 1, 0, c - 1) }
    val labels = remember(range) { s.displayRange(sheet, range).map { it.firstOrNull().orEmpty() } }
    val nums = remember(range) { s.numbers(sheet, range) }
    val headerRow = nums.firstOrNull()?.drop(1)?.all { it == null } == true && nums.size > 1
    val shown = remember(range) { s.displayRange(sheet, range) }
    // An honest chart: only columns that hold numbers become series, rows without a name (totals,
    // blank lines) are left out, and an empty cell is a gap, never a zero.
    val body = (if (headerRow) nums.indices.drop(1) else nums.indices).filter { r -> labels.getOrNull(r).orEmpty().isNotBlank() && nums[r].drop(1).any { it != null } }
    val cols = (1 until (nums.firstOrNull()?.size ?: 0)).filter { c -> body.any { nums[it].getOrNull(c) != null } }
    val cats = body.map { labels[it] }
    val series: List<List<Double?>> = cols.map { c -> body.map { nums[it].getOrNull(c) } }
    val names = cols.map { c -> if (headerRow) shown.first().getOrNull(c).orEmpty() else "S$c" }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chart)) },
        text = {
            Column {
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    listOf(ChartKind.BAR to R.string.chart_bar, ChartKind.LINE to R.string.chart_line, ChartKind.PIE to R.string.chart_pie).forEach { (k, l) ->
                        FilterChip(kind == k, { kind = k }, { Text(stringResource(l)) }, modifier = androidx.compose.ui.Modifier.heightIn(min = 40.dp).let { it })
                    }
                }
                if (series.isEmpty()) Text(stringResource(R.string.chart_no_numbers))
                else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    val px = constraints.maxWidth.coerceAtLeast(1)
                    val bmp = remember(kind, range, px) { render(kind, cats, series, names, 1000, 640, px / 1000f) }
                    Image(bmp.asImageBitmap(), stringResource(R.string.chart), Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)))
                }
                if (kind == ChartKind.PIE && series.size > 1) Text(stringResource(R.string.chart_pie_first, names.first()), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(if (onInsert != null) R.string.chart_note_insert else R.string.chart_note), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            if (onInsert != null) androidx.compose.material3.Button(enabled = series.isNotEmpty(), onClick = {
                onInsert(range, when (kind) { ChartKind.BAR -> io.matita.engine.sheet.FileChartKind.BAR; ChartKind.LINE -> io.matita.engine.sheet.FileChartKind.LINE; ChartKind.PIE -> io.matita.engine.sheet.FileChartKind.PIE })
                onDismiss()
            }) { Text(stringResource(R.string.chart_insert)) }
            else TextButton(enabled = series.isNotEmpty(), onClick = {
                scope.launch {
                    val bytes = ByteArrayOutputStream().also { render(kind, cats, series, names, 1000, 640, 2f).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                    val e = vm.library.createFile("", ctx.getString(R.string.chart) + ".png") { it.write(bytes) }
                    vm.say(ctx.getString(R.string.exported_to_library, e.name)); onDismiss()
                }
            }) { Text(stringResource(R.string.save_as_image)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
                if (onInsert != null) TextButton(enabled = series.isNotEmpty(), onClick = {
                    scope.launch {
                        val bytes = ByteArrayOutputStream().also { render(kind, cats, series, names, 1000, 640, 2f).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                        val e = vm.library.createFile("", ctx.getString(R.string.chart) + ".png") { it.write(bytes) }
                        vm.say(ctx.getString(R.string.exported_to_library, e.name)); onDismiss()
                    }
                }) { Text(stringResource(R.string.chart_image_short)) }
            }
        },
    )
}

private val COLORS = intArrayOf(0xFF4F6BED.toInt(), 0xFF2BA88A.toInt(), 0xFFF2A541.toInt(), 0xFFE5596B.toInt(), 0xFF8E6CE0.toInt(), 0xFF2C9FD6.toInt())

/**
 * Draws a chart as a clean image: round-number scale, soft grid, bars with rounded tops and their
 * values when there is room, a donut with percentages for parts of a whole.
 */
fun render(kind: ChartKind, cats: List<String>, series: List<List<Double?>>, names: List<String>, w: Int, h: Int, scale: Float = 1f): Bitmap {
    // Laid out at w × h, drawn [scale] times larger: as sharp as the screen, same proportions.
    val k = scale.coerceIn(0.25f, 4f)
    val b = Bitmap.createBitmap((w * k).toInt().coerceAtLeast(1), (h * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    c.scale(k, k)
    c.drawColor(android.graphics.Color.WHITE)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val ink = 0xFF44474E.toInt()
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26f; color = ink }
    val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f; color = 0xFF5F6368.toInt() }
    if (series.isEmpty() || cats.isEmpty()) return b
    fun fit(t: String, maxW: Float, paint: Paint): String {
        if (paint.measureText(t) <= maxW) return t
        var s = t
        while (s.length > 1 && paint.measureText("$s…") > maxW) s = s.dropLast(1)
        return "$s…"
    }
    // Legend: what each colour is (series names; categories for the donut), wrapping on lines.
    val legend = if (kind == ChartKind.PIE) cats else names
    var lx = 24f; var ly = 36f
    legend.forEachIndexed { i, n ->
        val label = fit(n, 220f, text)
        val wItem = 34f + text.measureText(label) + 28f
        if (lx + wItem > w - 16 && lx > 24f) { lx = 24f; ly += 38f }
        p.color = COLORS[i % COLORS.size]; c.drawCircle(lx + 10f, ly - 9f, 10f, p)
        c.drawText(label, lx + 28f, ly, text)
        lx += wItem
    }
    val top = ly + 34f
    if (kind == ChartKind.PIE) {
        val values = series.first().map { max(0.0, it ?: 0.0) }
        val total = values.sum().takeIf { it > 0 } ?: return b
        val r = minOf(w - 80f, h - top - 30f) / 2
        val cx = w / 2f; val cy = top + 10 + r
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)
        var start = -90f
        val sep = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 4f }
        values.forEachIndexed { i, v ->
            val sweep = (v / total * 360).toFloat()
            p.color = COLORS[i % COLORS.size]; c.drawArc(oval, start, sweep, true, p); c.drawArc(oval, start, sweep, true, sep)
            start += sweep
        }
        // A donut: the hole holds the total, each slice its share.
        p.color = android.graphics.Color.WHITE; c.drawCircle(cx, cy, r * 0.56f, p)
        val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 44f; color = 0xFF1B1D1B.toInt(); textAlign = Paint.Align.CENTER; isFakeBoldText = true }
        c.drawText(fmt(total), cx, cy + 16f, big)
        val pct = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 24f; color = android.graphics.Color.WHITE; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
        start = -90f
        values.forEach { v ->
            val sweep = (v / total * 360).toFloat()
            if (sweep >= 18f) {
                val mid = Math.toRadians((start + sweep / 2).toDouble()); val rr = r * 0.78
                c.drawText("${Math.round(v / total * 100)}%", (cx + rr * Math.cos(mid)).toFloat(), (cy + rr * Math.sin(mid)).toFloat() + 8f, pct)
            }
            start += sweep
        }
        return b
    }
    val all = series.flatten().filterNotNull()
    val (lo, hi, step) = niceScale(minOf(all.minOrNull() ?: 0.0, 0.0), max(all.maxOrNull() ?: 1.0, 0.0))
    val labelW = (generateSequence(lo) { it + step }.takeWhile { it <= hi + step / 2 }.maxOfOrNull { small.measureText(fmt(it)) } ?: 40f) + 18f
    val left = 16f + labelW; val right = w - 24f; val bottom = h - 56f
    fun y(v: Double) = (bottom - (v - lo) / (hi - lo) * (bottom - top)).toFloat()
    val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFECEDEF.toInt(); strokeWidth = 2f }
    var v = lo
    while (v <= hi + step / 2) {
        c.drawLine(left, y(v), right, y(v), grid)
        small.textAlign = Paint.Align.RIGHT; c.drawText(fmt(v), left - 10f, y(v) + 8f, small)
        v += step
    }
    small.textAlign = Paint.Align.LEFT
    p.color = 0xFF9AA0A6.toInt(); p.strokeWidth = 2f; c.drawLine(left, y(0.0), right, y(0.0), p)
    val slot = (right - left) / cats.size
    val catPaint = Paint(text).apply { textAlign = Paint.Align.CENTER; textSize = 24f }
    cats.forEachIndexed { i, cat -> c.drawText(fit(cat, slot - 8f, catPaint), left + slot * (i + 0.5f), bottom + 36f, catPaint) }
    val showValues = cats.size * series.size <= 12
    val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f; color = ink; textAlign = Paint.Align.CENTER }
    series.forEachIndexed { si, s ->
        val col = COLORS[si % COLORS.size]
        if (kind == ChartKind.BAR) {
            val group = slot * 0.72f
            val bw = group / series.size
            s.forEachIndexed { i, value ->
                if (value == null) return@forEachIndexed
                val x = left + slot * i + (slot - group) / 2 + bw * si
                val r = minOf(10f, bw * 0.25f)
                val y0 = y(maxOf(value, 0.0)); val y1 = y(minOf(value, 0.0))
                p.color = col
                // Rounded on the outer end only, like modern charts.
                val path = android.graphics.Path().apply {
                    val radii = if (value >= 0) floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) else floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
                    addRoundRect(RectF(x + 2f, y0, x + bw - 2f, y1), radii, android.graphics.Path.Direction.CW)
                }
                c.drawPath(path, p)
                if (showValues) c.drawText(fmt(value), x + bw / 2, if (value >= 0) y0 - 10f else y1 + 26f, valPaint)
            }
        } else {
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col; strokeWidth = 5f; style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
            val path = android.graphics.Path(); var pen = false
            s.forEachIndexed { i, value ->
                if (value == null) { pen = false; return@forEachIndexed }
                val px = left + slot * (i + 0.5f); val py = y(value)
                if (pen) path.lineTo(px, py) else path.moveTo(px, py); pen = true
            }
            c.drawPath(path, line)
            s.forEachIndexed { i, value ->
                if (value == null) return@forEachIndexed
                val px = left + slot * (i + 0.5f); val py = y(value)
                p.color = android.graphics.Color.WHITE; c.drawCircle(px, py, 8f, p)
                p.color = col; p.style = Paint.Style.STROKE; p.strokeWidth = 4f; c.drawCircle(px, py, 8f, p); p.style = Paint.Style.FILL
                if (showValues) c.drawText(fmt(value), px, py - 16f, valPaint)
            }
        }
    }
    return b
}

/** A scale with round steps (1, 2, 5 × 10ⁿ) that covers [lo, hi]. */
private fun niceScale(lo: Double, hi: Double): Triple<Double, Double, Double> {
    val span = (hi - lo).takeIf { it > 0 } ?: 1.0
    val raw = span / 5
    val mag = Math.pow(10.0, Math.floor(Math.log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * mag }.first { it >= raw }
    return Triple(Math.floor(lo / step) * step, Math.ceil(hi / step) * step, step)
}

private fun fmt(v: Double): String {
    val nf = java.text.NumberFormat.getNumberInstance()
    nf.maximumFractionDigits = if (Math.abs(v) >= 100 || v == Math.floor(v)) 0 else 2
    return nf.format(v)
}
