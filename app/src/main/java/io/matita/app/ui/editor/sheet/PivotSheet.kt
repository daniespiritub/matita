// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.sheet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.matita.app.R
import io.matita.engine.sheet.PivotCalc
import io.matita.engine.sheet.PivotSpec
import io.matita.engine.sheet.SheetSession
import org.apache.poi.ss.util.CellRangeAddress

val PivotCalc.label: Int get() = when (this) {
    PivotCalc.SUM -> R.string.calc_sum; PivotCalc.COUNT -> R.string.calc_count; PivotCalc.AVERAGE -> R.string.calc_average
    PivotCalc.MAX -> R.string.calc_max; PivotCalc.MIN -> R.string.calc_min
}

/**
 * «Summarise» (a pivot table): group the rows by one column, optionally spread across another,
 * and add up a third. The result is previewed live; it is written on a new sheet with formulas,
 * so it follows the data afterwards, here and in Excel.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PivotSheet(s: SheetSession, sheet: Int, range: CellRangeAddress, onCreate: (PivotSpec) -> Unit, onDismiss: () -> Unit) {
    val cols = (range.firstColumn..range.lastColumn).toList()
    val heads = remember(range) {
        val top = s.displayRange(sheet, CellRangeAddress(range.firstRow, range.firstRow, range.firstColumn, range.lastColumn)).firstOrNull().orEmpty()
        cols.mapIndexed { i, c -> top.getOrNull(i)?.takeIf { it.isNotBlank() } ?: SheetSession.columnName(c) }
    }
    // Columns that hold numbers are the natural values; the others, the natural groups.
    val numeric = remember(range) {
        cols.filter { c -> s.numbers(sheet, CellRangeAddress(range.firstRow + 1, minOf(range.lastRow, range.firstRow + 200), c, c)).flatten().count { it != null } > 0 }.toSet()
    }
    var rowCol by remember { mutableStateOf(cols.firstOrNull { it !in numeric } ?: cols.first()) }
    var colCol by remember { mutableStateOf<Int?>(null) }
    var valueCol by remember { mutableStateOf(cols.lastOrNull { it in numeric && it != rowCol } ?: cols.last()) }
    var calc by remember { mutableStateOf(if (numeric.isEmpty()) PivotCalc.COUNT else PivotCalc.SUM) }
    val enough = range.lastRow > range.firstRow && cols.size >= 1
    val spec = PivotSpec(range, rowCol, colCol, valueCol, calc)
    val preview = remember(spec) { if (enough) runCatching { s.pivotPreview(sheet, spec, maxKeys = 50) }.getOrNull() else null }
    // Whole numbers stay whole; otherwise always two decimals, so the columns line up (968.80, not 968.8).
    val nf = remember(preview) {
        val frac = preview?.let { p -> (p.values.flatten() + p.totals).any { v -> v != null && v != Math.floor(v) } } ?: false
        java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = if (frac) 2 else 0; minimumFractionDigits = if (frac) 2 else 0 }
    }

    @Composable fun chips(title: Int, options: List<Pair<Int?, String>>, selected: Int?, onPick: (Int?) -> Unit) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (v, t) -> FilterChip(selected == v, { onPick(v) }, { Text(t, maxLines = 1, overflow = TextOverflow.Ellipsis) }, modifier = Modifier.heightIn(min = 40.dp)) }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.pivot_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.pivot_data, range.formatAsString()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!enough) {
                Text(stringResource(R.string.pivot_need), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 16.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.close)) }
                return@Column
            }
            chips(R.string.pivot_rows, cols.map { it to heads[it - range.firstColumn] }, rowCol) { v -> v?.let { rowCol = it; if (colCol == it) colCol = null } }
            chips(R.string.pivot_cols, listOf<Pair<Int?, String>>(null to stringResource(R.string.pivot_none)) + cols.filter { it != rowCol }.map { it to heads[it - range.firstColumn] }, colCol) { colCol = it }
            chips(R.string.pivot_value, cols.sortedBy { if (it in numeric) 0 else 1 }.map { it to heads[it - range.firstColumn] }, valueCol) { v -> v?.let { valueCol = it } }
            chips(R.string.pivot_calc, PivotCalc.entries.map { it.ordinal to stringResource(it.label) }, calc.ordinal) { v -> v?.let { calc = PivotCalc.entries[it] } }

            Text(stringResource(R.string.cf_preview), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            preview?.let { p -> PivotPreview(p, heads[rowCol - range.firstColumn], stringResource(calc.label) + " · " + heads[valueCol - range.firstColumn], nf) }
            Text(stringResource(R.string.pivot_live), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                Button(onClick = { onCreate(spec); onDismiss() }, enabled = preview != null) { Text(stringResource(R.string.pivot_create)) }
            }
        }
    }
}

/** The summary as a small table, on paper like the sheet: titles bold, totals under a line. */
@Composable
private fun PivotPreview(p: io.matita.engine.sheet.PivotTable, groupTitle: String, valueTitle: String, nf: java.text.NumberFormat) {
    val ink = Color(0xFF1B1D1B); val soft = Color(0xFF5F6368); val line = Color(0xFFE0E0E0)
    val total = stringResource(R.string.total)
    val empty = stringResource(R.string.pivot_empty)
    val heads = (p.colLabels?.map { it.ifEmpty { empty } } ?: emptyList()) + (if (p.colLabels == null) valueTitle else total)
    val shownRows = p.rowLabels.take(8)
    fun fmt(v: Double?) = v?.let { nf.format(it) } ?: ""
    @Composable fun cell(t: String, w: Int, bold: Boolean = false, end: Boolean = true, color: Color = ink) =
        Text(t, Modifier.width(w.dp).padding(horizontal = 8.dp, vertical = 6.dp), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (bold) FontWeight.SemiBold else null, textAlign = if (end) TextAlign.End else TextAlign.Start, style = MaterialTheme.typography.bodyMedium)
    Surface(shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), color = Color.White) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            // One column of values only: room for its full title ("Sum · Amount").
            val w = if (p.colLabels == null) 200 else 104
            Row { cell(groupTitle, 128, bold = true, end = false); heads.take(6).forEach { cell(it, w, bold = true) } }
            Box(Modifier.fillMaxWidth().height(1.dp).background(line))
            shownRows.forEachIndexed { i, r ->
                Row { cell(r.ifEmpty { empty }, 128, end = false); p.values[i].take(heads.size).take(6).forEach { cell(fmt(it), w) } }
            }
            if (p.rowLabels.size > shownRows.size)
                Text(stringResource(R.string.pivot_more, p.rowLabels.size - shownRows.size), Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = soft, style = MaterialTheme.typography.bodySmall)
            Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(alpha = 0.5f)))
            Row { cell(total, 128, bold = true, end = false); p.totals.take(6).forEach { cell(fmt(it), w, bold = true) } }
        }
    }
}
