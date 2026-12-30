// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.slides

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.matita.app.R
import io.matita.app.ui.editor.sheet.ChartKind
import io.matita.engine.sheet.FileChartKind
import io.matita.engine.sheet.SheetChart

/**
 * A chart's data typed in a small table, as PowerPoint's «Edit data» sheet: categories down, series
 * across, the chart drawn live underneath. New charts start with example numbers to replace.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SlideChartDialog(initial: SheetChart?, onDone: (FileChartKind, String?, List<String>, List<String>, List<List<Double?>>) -> Unit, onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun catName(i: Int) = ctx.getString(R.string.chart_category_n, i)
    fun serName(i: Int) = ctx.getString(R.string.chart_series_n, i)
    val nf = remember { java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 4; isGroupingUsed = false } }
    var kind by remember { mutableStateOf(initial?.kind ?: FileChartKind.BAR) }
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    val cats = remember { mutableStateListOf<String>().apply { addAll(initial?.categories ?: (1..4).map { catName(it) }) } }
    val names = remember { mutableStateListOf<String>().apply { addAll(initial?.names ?: (1..2).map { serName(it) }) } }
    // Numbers as typed, so a half-typed "3," stays while writing.
    val cells = remember {
        mutableStateListOf<MutableList<String>>().apply {
            val sample = listOf(listOf(4.3, 2.5, 3.5, 4.5), listOf(2.4, 4.4, 1.8, 2.8))
            val src = initial?.series ?: sample
            for (i in cats.indices) add(MutableList(names.size) { j -> src.getOrNull(j)?.getOrNull(i)?.let { nf.format(it) } ?: "" })
        }
    }
    var tick by remember { mutableStateOf(0) }
    fun num(t: String): Double? = t.trim().replace(" ", "").replace(',', '.').toDoubleOrNull()
    val values: List<List<Double?>> = names.indices.map { j -> cats.indices.map { i -> num(cells[i][j]) } }
    val ok = cats.isNotEmpty() && names.isNotEmpty() && values.any { s -> s.any { it != null } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Never taller than the screen; on a wide screen (landscape) the chart sits beside its data.
        val conf = androidx.compose.ui.platform.LocalConfiguration.current
        val wide = conf.screenWidthDp > conf.screenHeightDp && conf.screenWidthDp >= 600
        val maxH = (conf.screenHeightDp * 0.92f).toInt().let { if (wide) it else minOf(680, it) }.dp

        @Composable fun kinds() = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(FileChartKind.BAR to R.string.chart_bar, FileChartKind.LINE to R.string.chart_line, FileChartKind.PIE to R.string.chart_pie).forEach { (k, l) ->
                FilterChip(kind == k, { kind = k }, { Text(stringResource(l)) }, modifier = Modifier.heightIn(min = 40.dp))
            }
        }
        @Composable fun titleField() = OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.chart_title_field)) })
        // The chart as it will look: drawn at the shape of the box that shows it.
        @Composable fun preview(m: Modifier, w: Int, @Suppress("UNUSED_PARAMETER") h: Int) {
            Surface(shape = RoundedCornerShape(16.dp), color = Color.White, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = m) {
                Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (title.isNotBlank()) Text(title.trim(), color = Color(0xFF202124), style = MaterialTheme.typography.titleSmall, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        // Laid out at [w] wide with the box's own shape, drawn at its real pixels: sharp, no bands.
                        val pw = constraints.maxWidth.coerceAtLeast(1); val ph = constraints.maxHeight.coerceAtLeast(1)
                        val lh = (w * ph / pw.toFloat()).toInt().coerceIn(160, 2000)
                        val bmp = remember(kind, values.hashCode(), names.toList(), cats.toList(), tick, pw, ph) {
                            if (!ok) null else runCatching {
                                io.matita.app.ui.editor.sheet.render(when (kind) { FileChartKind.BAR -> ChartKind.BAR; FileChartKind.LINE -> ChartKind.LINE; FileChartKind.PIE -> ChartKind.PIE },
                                    cats.toList(), values, names.toList(), w, lh, pw / w.toFloat())
                            }.getOrNull()
                        }
                        if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                        else Text(stringResource(R.string.chart_no_numbers), color = Color(0xFF5F6368), textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
                    }
                }
            }
        }
        @Composable fun pieNote() {
            if (kind == FileChartKind.PIE && names.size > 1) Text(stringResource(R.string.chart_pie_first, names.first()), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
        // The data, on paper like a sheet: titles bold on grey, numbers to the right.
        @Composable fun grid() {
            Text(stringResource(R.string.chart_data), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            val line = Color(0xFFDADCE0)
            @Composable fun cell(value: String, header: Boolean, number: Boolean, w: Int, onChange: (String) -> Unit) =
                Surface(color = if (header) Color(0xFFF1F3F4) else Color.White, border = BorderStroke(0.5.dp, line)) {
                    BasicTextField(value, onChange, Modifier.width(w.dp).padding(horizontal = 8.dp, vertical = 10.dp), singleLine = true,
                        textStyle = TextStyle(color = Color(0xFF202124), fontWeight = if (header) FontWeight.SemiBold else null, textAlign = if (number) TextAlign.End else TextAlign.Start),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default)
                }
            Surface(shape = RoundedCornerShape(10.dp), color = Color.White, border = BorderStroke(1.dp, line)) {
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    Row {
                        cell("", true, false, 120) {}
                        names.forEachIndexed { j, n -> cell(n, true, true, 96) { names[j] = it } }
                    }
                    cats.forEachIndexed { i, c ->
                        Row {
                            cell(c, true, false, 120) { cats[i] = it }
                            for (j in names.indices) cell(cells[i][j], false, true, 96) { v -> cells[i] = cells[i].toMutableList().also { it[j] = v }; tick++ }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            // Rows and series: a stepper each, its count between − and +.
            @Composable fun stepper(label: Int, count: Int, canLess: Boolean, canMore: Boolean, less: () -> Unit, more: () -> Unit) =
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(label), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 4.dp))
                    androidx.compose.material3.IconButton(onClick = less, enabled = canLess) { Icon(Icons.Outlined.Remove, stringResource(R.string.remove)) }
                    Text(count.toString(), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 20.dp))
                    androidx.compose.material3.IconButton(onClick = more, enabled = canMore) { Icon(Icons.Outlined.Add, stringResource(R.string.add)) }
                }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                stepper(R.string.chart_rows, cats.size, cats.size > 1, cats.size < 24,
                    { cats.removeAt(cats.lastIndex); cells.removeAt(cells.lastIndex) },
                    { cats.add(catName(cats.size + 1)); cells.add(MutableList(names.size) { "" }) })
                stepper(R.string.chart_series, names.size, names.size > 1, names.size < 6,
                    { names.removeAt(names.lastIndex); for (i in cells.indices) cells[i] = cells[i].dropLast(1).toMutableList() },
                    { names.add(serName(names.size + 1)); for (i in cells.indices) cells[i] = (cells[i] + "").toMutableList() })
            }
        }
        @Composable fun buttons() = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            Button(enabled = ok, onClick = { onDone(kind, title.trim().ifBlank { null }, cats.toList(), names.toList(), values) }) {
                Text(stringResource(if (initial == null) R.string.chart_insert_slide else R.string.apply))
            }
        }

        // Wide: kept clear of the navigation bar at the side (the dialog is centred on the whole screen).
        Surface(Modifier.widthIn(max = if (wide) 1100.dp else 760.dp).fillMaxWidth(if (wide) 0.88f else 0.96f).heightIn(max = maxH), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            if (wide) Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.chart), style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(10.dp)); kinds(); Spacer(Modifier.height(10.dp))
                    preview(Modifier.fillMaxWidth().weight(1f), 720, 520)
                    pieNote()
                }
                Column(Modifier.weight(1f)) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        titleField(); Spacer(Modifier.height(14.dp)); grid()
                    }
                    Spacer(Modifier.height(12.dp)); buttons()
                }
            } else Column(Modifier.padding(20.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.chart), style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(10.dp)); kinds(); Spacer(Modifier.height(4.dp)); titleField(); Spacer(Modifier.height(12.dp))
                    preview(Modifier.fillMaxWidth().height(210.dp), 900, 460)
                    pieNote(); Spacer(Modifier.height(14.dp)); grid()
                }
                Spacer(Modifier.height(12.dp)); buttons()
            }
        }
    }
}
