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
fun ChartDialog(vm: AppViewModel, s: SheetSession, sheet: Int, selected: CellRangeAddress?, onDismiss: () -> Unit) {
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
    val bmp = remember(kind, range) { render(kind, cats, series, names, 1000, 640) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chart)) },
        text = {
            Column {
                Row {
                    listOf(ChartKind.BAR to R.string.chart_bar, ChartKind.LINE to R.string.chart_line, ChartKind.PIE to R.string.chart_pie).forEach { (k, l) ->
                        FilterChip(kind == k, { kind = k }, { Text(stringResource(l)) }, modifier = androidx.compose.ui.Modifier.heightIn(min = 40.dp).let { it })
                    }
                }
                if (series.isEmpty()) Text(stringResource(R.string.chart_no_numbers))
                else Image(bmp.asImageBitmap(), stringResource(R.string.chart), Modifier.fillMaxWidth())
                if (kind == ChartKind.PIE && series.size > 1) Text(stringResource(R.string.chart_pie_first, names.first()), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.chart_note), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = series.isNotEmpty(), onClick = {
                scope.launch {
                    val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                    val e = vm.library.createFile("", ctx.getString(R.string.chart) + ".png") { it.write(bytes) }
                    vm.say(ctx.getString(R.string.exported_to_library, e.name)); onDismiss()
                }
            }) { Text(stringResource(R.string.save_as_image)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

private val COLORS = intArrayOf(0xFF3D5A99.toInt(), 0xFF2E7D5B.toInt(), 0xFFC8742C.toInt(), 0xFFB1453B.toInt(), 0xFF6B5B95.toInt(), 0xFF00838F.toInt())

fun render(kind: ChartKind, cats: List<String>, series: List<List<Double?>>, names: List<String>, w: Int, h: Int): Bitmap {
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    c.drawColor(android.graphics.Color.WHITE)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 24f; color = 0xFF333333.toInt() }
    if (series.isEmpty() || cats.isEmpty()) return b
    // legend
    names.forEachIndexed { i, n -> p.color = COLORS[i % COLORS.size]; c.drawRect(20f + i * 180, 14f, 44f + i * 180, 38f, p); c.drawText(n.take(12), 52f + i * 180, 34f, text) }
    val left = 90f; val top = 60f; val right = w - 20f; val bottom = h - 70f
    if (kind == ChartKind.PIE) {
        val values = series.first().map { max(0.0, it ?: 0.0) }
        val total = values.sum().takeIf { it > 0 } ?: return b
        val r = minOf(right - left, bottom - top) / 2
        val oval = RectF((w - 2 * r) / 2, top + 10, (w + 2 * r) / 2, top + 10 + 2 * r)
        var start = -90f
        values.forEachIndexed { i, v ->
            val sweep = (v / total * 360).toFloat()
            p.color = COLORS[i % COLORS.size]; c.drawArc(oval, start, sweep, true, p)
            val mid = Math.toRadians((start + sweep / 2).toDouble())
            c.drawText(cats.getOrElse(i) { "" }.take(10), (oval.centerX() + r * 1.05 * Math.cos(mid)).toFloat(), (oval.centerY() + r * 1.05 * Math.sin(mid)).toFloat(), text)
            start += sweep
        }
        return b
    }
    val all = series.flatten().filterNotNull()
    val maxV = max(all.maxOrNull() ?: 1.0, 0.0).let { if (it == 0.0) 1.0 else it }
    val minV = minOf(all.minOrNull() ?: 0.0, 0.0)
    fun y(v: Double) = (bottom - (v - minV) / (maxV - minV) * (bottom - top)).toFloat()
    p.color = 0xFFDDDDDD.toInt(); p.strokeWidth = 2f
    for (i in 0..4) { val v = minV + (maxV - minV) * i / 4; c.drawLine(left, y(v), right, y(v), p); c.drawText(fmt(v), 6f, y(v) + 8, text) }
    val slot = (right - left) / cats.size
    cats.forEachIndexed { i, cat -> c.drawText(cat.take(8), left + slot * i + 4, bottom + 34, text) }
    series.forEachIndexed { si, s ->
        p.color = COLORS[si % COLORS.size]
        if (kind == ChartKind.BAR) {
            val bw = slot * 0.8f / series.size
            s.forEachIndexed { i, v -> if (v != null) { val x = left + slot * i + slot * 0.1f + bw * si; c.drawRect(x, y(maxOf(v, 0.0)), x + bw, y(minOf(v, 0.0)), p) } }
        } else {
            p.strokeWidth = 5f
            for (i in 1 until s.size) { val a = s[i - 1]; val b2 = s[i]; if (a != null && b2 != null) c.drawLine(left + slot * (i - 0.5f), y(a), left + slot * (i + 0.5f), y(b2), p) }
            s.forEachIndexed { i, v -> if (v != null) c.drawCircle(left + slot * (i + 0.5f), y(v), 7f, p) }
        }
    }
    return b
}

private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(v)
