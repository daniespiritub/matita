// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.sheet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.matita.app.R
import io.matita.engine.sheet.CellInput
import io.matita.engine.sheet.CellRule
import io.matita.engine.sheet.FileChartKind
import io.matita.engine.sheet.Highlight
import io.matita.engine.sheet.Parsed
import io.matita.engine.sheet.SheetChart
import io.matita.engine.sheet.SheetSession
import org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType
import org.apache.poi.ss.util.CellRangeAddress
import java.util.Locale

/** A number typed in the person's language ("1.234,5" in Spanish), or null. */
private fun number(t: String): Double? = when (val p = CellInput.parse(t.trim(), Locale.getDefault())) {
    is Parsed.Number -> p.value
    is Parsed.DateTime -> p.serial
    // "5,5" or "5.5" whatever the phone's language: a plain decimal is never ambiguous here.
    else -> t.trim().takeIf { Regex("-?[0-9]+([.,][0-9]+)?").matches(it) }?.replace(',', '.')?.toDoubleOrNull()
}

private fun numberText(d: Double) = CellInput.numberText(d, Locale.getDefault())

/** Fill and text colour pairs, as Excel's ready-made highlight styles. */
private val STYLES = listOf(0xFFC7CE to 0x9C0006, 0xFFEB9C to 0x9C5700, 0xC6EFCE to 0x006100, 0xDDEBF7 to 0x1F4E79)
private val SCALES = listOf(0xFFFFFF to 0x57BB8A, 0xFFFFFF to 0xE67C73, 0xFFFFFF to 0x5B9BD5)
private val BARS = listOf(0x638EC6, 0x63BE7B, 0xFFB628)

private enum class HKind(val label: Int, val needsA: Boolean = false, val needsB: Boolean = false, val needsText: Boolean = false, val colored: Boolean = true) {
    GREATER(R.string.cf_greater, needsA = true), LESS(R.string.cf_less, needsA = true), BETWEEN(R.string.cf_between, needsA = true, needsB = true),
    EQUAL(R.string.cf_equal, needsA = true), CONTAINS(R.string.cf_contains, needsText = true), DUPLICATES(R.string.cf_duplicates),
    TOP(R.string.cf_top), BOTTOM(R.string.cf_bottom), SCALE(R.string.cf_scale, colored = false), BARS(R.string.cf_bars, colored = false),
}

private fun c(rgb: Int) = Color(0xFF000000.toInt() or rgb)

/**
 * «Highlight cells»: Excel's conditional formatting made simple. Every choice is previewed live on
 * the first values of the selection before applying, and what is applied is a real rule in the file.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HighlightSheet(s: SheetSession, sheet: Int, range: CellRangeAddress, onApply: (Highlight) -> Unit, onClear: (() -> Unit)?, onDismiss: () -> Unit) {
    var kind by remember { mutableStateOf(HKind.GREATER) }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var style by remember { mutableStateOf(0) }
    // What the selection holds, to preview the rule on it (up to 20 000 cells).
    val cells = remember(range) {
        val n = (range.lastRow - range.firstRow + 1).toLong() * (range.lastColumn - range.firstColumn + 1)
        if (n > 20_000) emptyList() else {
            val shown = s.displayRange(sheet, range).flatten()
            val nums = s.numbers(sheet, range).flatten()
            shown.zip(nums)
        }
    }
    val values = cells.filter { it.first.isNotBlank() }
    val nums = values.mapNotNull { it.second }
    val lo = nums.minOrNull() ?: 0.0; val hi = nums.maxOrNull() ?: 0.0
    val counts = remember(values) { values.groupingBy { it.first.trim().lowercase() }.eachCount() }
    val tenth = remember(nums) { nums.sortedDescending() }
    val av = number(a); val bv = number(b)
    val rule: Highlight? = run {
        val (fill, ink) = STYLES[style.coerceIn(0, STYLES.lastIndex)]
        when (kind) {
            HKind.GREATER -> av?.let { Highlight.Compare(Highlight.Op.GREATER, it, fill = fill, textColor = ink) }
            HKind.LESS -> av?.let { Highlight.Compare(Highlight.Op.LESS, it, fill = fill, textColor = ink) }
            HKind.EQUAL -> av?.let { Highlight.Compare(Highlight.Op.EQUAL, it, fill = fill, textColor = ink) }
            HKind.BETWEEN -> if (av != null && bv != null) Highlight.Compare(Highlight.Op.BETWEEN, av, bv, fill, ink) else null
            HKind.CONTAINS -> text.trim().takeIf { it.isNotEmpty() }?.let { Highlight.Contains(it, fill, ink) }
            HKind.DUPLICATES -> Highlight.Duplicates(fill, ink)
            HKind.TOP -> Highlight.Top(10, false, fill, ink)
            HKind.BOTTOM -> Highlight.Top(10, true, fill, ink)
            HKind.SCALE -> SCALES[style.coerceIn(0, SCALES.lastIndex)].let { (l, h) -> Highlight.Scale(l, h) }
            HKind.BARS -> Highlight.Bars(BARS[style.coerceIn(0, BARS.lastIndex)])
        }
    }
    fun frac(v: Double) = if (hi <= lo) 0.5f else ((v - lo) / (hi - lo)).toFloat()
    /** How a value looks with the rule: fill, text colour, bar. */
    fun lookOf(shown: String, v: Double?): Triple<Int?, Int?, Float?> = when (val r = rule) {
        is Highlight.Compare -> if (v != null && when (r.op) {
                Highlight.Op.GREATER -> v > r.a; Highlight.Op.LESS -> v < r.a; Highlight.Op.EQUAL -> v == r.a
                Highlight.Op.BETWEEN -> v >= minOf(r.a, r.b ?: r.a) && v <= maxOf(r.a, r.b ?: r.a)
            }) Triple(r.fill, r.textColor, null) else Triple(null, null, null)
        is Highlight.Contains -> if (shown.contains(r.text, ignoreCase = true)) Triple(r.fill, r.textColor, null) else Triple(null, null, null)
        is Highlight.Duplicates -> if ((counts[shown.trim().lowercase()] ?: 0) > 1) Triple(r.fill, r.textColor, null) else Triple(null, null, null)
        is Highlight.Top -> {
            val edge = if (r.bottom) tenth.reversed().getOrNull(r.n - 1) ?: tenth.firstOrNull() else tenth.getOrNull(r.n - 1) ?: tenth.lastOrNull()
            if (v != null && edge != null && (if (r.bottom) v <= edge else v >= edge)) Triple(r.fill, r.textColor, null) else Triple(null, null, null)
        }
        is Highlight.Scale -> if (v != null) Triple(mix(r.low, r.high, frac(v)), null, null) else Triple(null, null, null)
        is Highlight.Bars -> if (v != null) Triple(null, null, 0.1f + 0.9f * frac(v)) else Triple(null, null, null)
        null -> Triple(null, null, null)
    }
    val matches = rule?.let { values.count { (t, v) -> lookOf(t, v).let { l -> l.first != null || l.third != null } } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.cf_title), style = MaterialTheme.typography.titleLarge)
            Text(range.formatAsString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.cf_when), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HKind.entries.forEach { k -> FilterChip(kind == k, { kind = k; style = 0 }, { Text(stringResource(k.label)) }, modifier = Modifier.heightIn(min = 40.dp)) }
            }
            if (kind.needsA || kind.needsText) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (kind.needsText) OutlinedTextField(text, { text = it }, label = { Text(stringResource(R.string.cf_text)) }, singleLine = true, modifier = Modifier.weight(1f))
                    if (kind.needsA) OutlinedTextField(a, { a = it }, label = { Text(stringResource(if (kind.needsB) R.string.cf_from else R.string.cf_value)) }, singleLine = true,
                        isError = a.isNotBlank() && av == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    if (kind.needsB) OutlinedTextField(b, { b = it }, label = { Text(stringResource(R.string.cf_to)) }, singleLine = true,
                        isError = b.isNotBlank() && bv == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.cf_style), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val n = when (kind) { HKind.SCALE -> SCALES.size; HKind.BARS -> BARS.size; else -> STYLES.size }
                for (i in 0 until n) {
                    val on = style == i
                    Box(Modifier.size(56.dp, 40.dp).clip(RoundedCornerShape(8.dp))
                        .border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                        .clickable { style = i }
                        .then(when (kind) {
                            HKind.SCALE -> Modifier.drawBehind {
                                val (l, h) = SCALES[i]
                                for (x in 0 until 8) drawRect(c(mix(l, h, x / 7f)), Offset(size.width * x / 8, 0f), Size(size.width / 8 + 1, size.height))
                            }
                            HKind.BARS -> Modifier.background(Color.White).drawBehind { drawRect(c(BARS[i]).copy(alpha = 0.75f), Offset(0f, size.height * 0.25f), Size(size.width * 0.7f, size.height * 0.5f)) }
                            else -> Modifier.background(c(STYLES[i].first))
                        }),
                        contentAlignment = Alignment.Center) {
                        if (kind.colored) Text("Aa", color = c(STYLES[i].second), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            // Live preview on the selection's own values.
            Text(stringResource(R.string.cf_preview), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            if (values.isEmpty()) Text(stringResource(R.string.cf_preview_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Surface(shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), color = Color.White) {
                Row(Modifier.fillMaxWidth().height(40.dp)) {
                    values.take(6).forEachIndexed { i, (t, v) ->
                        val (fill, ink, bar) = lookOf(t, v)
                        if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0xFFE0E0E0)))
                        Box(Modifier.weight(1f).fillMaxHeight().background(fill?.let { c(it) } ?: Color.White)
                            .drawBehind { if (bar != null) drawRect(c(BARS[style.coerceIn(0, BARS.lastIndex)]).copy(alpha = 0.6f), Offset(0f, 6f), Size(size.width * bar, size.height - 12f)) }
                            .padding(horizontal = 6.dp), contentAlignment = if (v != null) Alignment.CenterEnd else Alignment.CenterStart) {
                            Text(t, color = ink?.let { c(it) } ?: Color(0xFF1B1D1B), maxLines = 1, overflow = TextOverflow.Clip, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (matches != null && values.isNotEmpty() && kind.colored)
                Text(androidx.compose.ui.res.pluralStringResource(R.plurals.cf_matches, matches, matches, values.size), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onClear != null) TextButton(onClick = { onClear(); onDismiss() }) { Text(stringResource(R.string.cf_clear)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                Button(onClick = { rule?.let(onApply); onDismiss() }, enabled = rule != null) { Text(stringResource(R.string.apply)) }
            }
        }
    }
}

private fun mix(a: Int, b: Int, t: Float): Int {
    fun ch(x: Int, sh: Int) = (x shr sh) and 255
    fun m(sh: Int) = (ch(a, sh) + (ch(b, sh) - ch(a, sh)) * t.coerceIn(0f, 1f)).toInt()
    return (m(16) shl 16) or (m(8) shl 8) or m(0)
}

private enum class RKind(val label: Int) { LIST(R.string.rule_list), WHOLE(R.string.rule_whole), DECIMAL(R.string.rule_decimal), ANY(R.string.rule_any) }

/**
 * «Allowed values» (Excel's data validation): a drop-down list or a range of numbers. The list
 * starts with the different values already in the selection, so the usual case is one tap.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuleDialog(s: SheetSession, sheet: Int, range: CellRangeAddress, onApply: (CellRule?) -> Unit, onDismiss: () -> Unit) {
    val current = remember(range) { s.ruleAt(sheet, range.firstRow, range.firstColumn) }
    val seeded = remember(range) {
        val n = (range.lastRow - range.firstRow + 1).toLong() * (range.lastColumn - range.firstColumn + 1)
        if (n > 5_000) "" else s.displayRange(sheet, range).flatten().map { it.trim() }.filter { it.isNotEmpty() && !it.contains(',') }.distinct().take(30).joinToString(", ")
    }
    var kind by remember { mutableStateOf(when (current) { is CellRule.OneOf -> RKind.LIST; is CellRule.Number -> if (current.whole) RKind.WHOLE else RKind.DECIMAL; null -> RKind.LIST }) }
    var items by remember { mutableStateOf((current as? CellRule.OneOf)?.items?.joinToString(", ") ?: seeded) }
    val cn = current as? CellRule.Number
    var min by remember { mutableStateOf(cn?.let { if (it.op == OperatorType.LESS_OR_EQUAL || it.op == OperatorType.LESS_THAN) "" else numberText(it.a) } ?: "") }
    var max by remember { mutableStateOf(cn?.let { when (it.op) { OperatorType.BETWEEN -> it.b?.let(::numberText); OperatorType.LESS_OR_EQUAL, OperatorType.LESS_THAN -> numberText(it.a); else -> null } } ?: "") }
    val list = items.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val lo = number(min); val hi = number(max)
    val tooLong = list.joinToString(",").length > 255
    val rule: CellRule? = when (kind) {
        RKind.LIST -> list.takeIf { it.isNotEmpty() && !tooLong }?.let { CellRule.OneOf(it) }
        RKind.WHOLE, RKind.DECIMAL -> when {
            lo != null && hi != null -> CellRule.Number(OperatorType.BETWEEN, minOf(lo, hi), maxOf(lo, hi), kind == RKind.WHOLE)
            lo != null -> CellRule.Number(OperatorType.GREATER_OR_EQUAL, lo, null, kind == RKind.WHOLE)
            hi != null -> CellRule.Number(OperatorType.LESS_OR_EQUAL, hi, null, kind == RKind.WHOLE)
            else -> null
        }
        RKind.ANY -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rule_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(range.formatAsString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RKind.entries.forEach { k -> FilterChip(kind == k, { kind = k }, { Text(stringResource(k.label)) }, modifier = Modifier.heightIn(min = 40.dp)) }
                }
                Spacer(Modifier.height(8.dp))
                when (kind) {
                    RKind.LIST -> {
                        OutlinedTextField(items, { items = it }, label = { Text(stringResource(R.string.rule_items)) }, minLines = 2, maxLines = 5,
                            isError = tooLong, supportingText = { Text(stringResource(if (tooLong) R.string.rule_too_long else R.string.rule_items_hint)) }, modifier = Modifier.fillMaxWidth())
                        if (list.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            list.take(12).forEach { Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) { Text(it, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge) } }
                        }
                    }
                    RKind.WHOLE, RKind.DECIMAL -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(min, { min = it }, label = { Text(stringResource(R.string.rule_min)) }, singleLine = true, isError = min.isNotBlank() && lo == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        OutlinedTextField(max, { max = it }, label = { Text(stringResource(R.string.rule_max)) }, singleLine = true, isError = max.isNotBlank() && hi == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    }
                    RKind.ANY -> {}
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(if (kind == RKind.ANY) R.string.rule_any_note else R.string.rule_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button(onClick = { onApply(rule); onDismiss() }, enabled = kind == RKind.ANY || rule != null) { Text(stringResource(R.string.apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** «Remove duplicates»: says the range and whether the first row is titles before doing it. */
@Composable
fun DuplicatesDialog(range: CellRangeAddress, headerGuess: Boolean, onApply: (Boolean) -> Unit, onDismiss: () -> Unit) {
    var header by remember { mutableStateOf(headerGuess) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dup_title)) },
        text = {
            Column {
                Text(stringResource(R.string.dup_body, range.formatAsString()), style = MaterialTheme.typography.bodyLarge)
                Row(Modifier.fillMaxWidth().clickable { header = !header }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(header, { header = it }); Text(stringResource(R.string.dup_header))
                }
            }
        },
        confirmButton = { Button(onClick = { onApply(header); onDismiss() }) { Text(stringResource(R.string.dup_apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Protect (password optional) or unprotect (password asked only when the sheet has one). */
@Composable
fun ProtectDialog(protecting: Boolean, wrong: Boolean, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (protecting) R.string.protect_title else R.string.unprotect_title)) },
        text = {
            Column {
                Text(stringResource(if (protecting) R.string.protect_body else R.string.unprotect_body), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(pw, { pw = it }, label = { Text(stringResource(if (protecting) R.string.protect_password else R.string.protect_pw_ask)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = wrong, supportingText = if (wrong) { { Text(stringResource(R.string.protect_wrong)) } } else null,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus))
            }
        },
        confirmButton = { Button(onClick = { onConfirm(pw) }, enabled = protecting || pw.isNotEmpty()) { Text(stringResource(if (protecting) R.string.protect_apply else R.string.unprotect_apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The charts stored in the sheet (also those made in Excel or Sheets), drawn with today's values. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetChartsDialog(charts: List<SheetChart>, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.94f).heightIn(max = 640.dp), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(20.dp)) {
                Text(androidx.compose.ui.res.pluralStringResource(R.plurals.charts_in_sheet, charts.size, charts.size), style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    charts.forEach { ch ->
                        val bmp = remember(ch) {
                            render(when (ch.kind) { FileChartKind.BAR -> ChartKind.BAR; FileChartKind.LINE -> ChartKind.LINE; FileChartKind.PIE -> ChartKind.PIE },
                                ch.categories, ch.series, ch.names, 1000, 640)
                        }
                        Column {
                            ch.title?.let { Text(it, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 6.dp)) }
                            Image(bmp.asImageBitmap(), ch.title ?: stringResource(R.string.chart), Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } }
            }
        }
    }
}
