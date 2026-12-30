// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.slides

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.matita.app.R
import io.matita.engine.slides.SlideTransition
import io.matita.engine.slides.SlideView
import io.matita.engine.slides.SlidesSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.pointerInput

/**
 * How a slide comes in, the same in the presentation and in the preview of the transition sheet.
 * [forward]: going to the next slide (back plays it mirrored).
 */
fun slideTransitionSpec(t: SlideTransition, forward: Boolean, reduce: Boolean): ContentTransform {
    if (t == SlideTransition.NONE) return EnterTransition.None togetherWith ExitTransition.None
    if (reduce) return fadeIn(tween(150)) togetherWith fadeOut(tween(150))
    val ease = FastOutSlowInEasing
    return when (t) {
        SlideTransition.FADE -> fadeIn(tween(500)) togetherWith fadeOut(tween(500))
        SlideTransition.PUSH -> slideInHorizontally(tween(450, easing = ease)) { if (forward) it else -it } togetherWith
            slideOutHorizontally(tween(450, easing = ease)) { if (forward) -it else it }
        SlideTransition.WIPE -> expandHorizontally(tween(550, easing = ease), expandFrom = if (forward) Alignment.Start else Alignment.End, clip = true) togetherWith
            stay(550)
        SlideTransition.COVER -> slideInHorizontally(tween(450, easing = ease)) { if (forward) it else -it } togetherWith stay(550)
        SlideTransition.ZOOM -> (scaleIn(tween(450, easing = ease), initialScale = 0.6f) + fadeIn(tween(350))) togetherWith fadeOut(tween(300))
        SlideTransition.NONE -> EnterTransition.None togetherWith ExitTransition.None
    }
}

/** The slide being left stays as it is under the one coming in. */
private fun stay(ms: Int) = fadeOut(tween(ms), targetAlpha = 0.999f)

val TRANSITION_LABELS = listOf(
    SlideTransition.NONE to R.string.tr_none, SlideTransition.FADE to R.string.tr_fade, SlideTransition.PUSH to R.string.tr_push,
    SlideTransition.WIPE to R.string.tr_wipe, SlideTransition.COVER to R.string.tr_cover, SlideTransition.ZOOM to R.string.tr_zoom,
)

/** A slide drawn into a bitmap (for previews). */
fun slideBitmap(v: SlideView, sw: Long, sh: Long, w: Int, key: String): Bitmap {
    val h = (w * sh / sw.toDouble()).toInt().coerceAtLeast(1)
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    SlideRenderer.draw(android.graphics.Canvas(b), v, sw, sh, w, h, key = key)
    return b
}

/**
 * «Transition»: choose how this slide comes in, seen playing at once from the previous slide
 * (looping, so the choice is felt, not guessed), and apply it to this slide or to all.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TransitionSheet(s: SlidesSession, current: Int, key: String, reduce: Boolean, onApply: (SlideTransition, Boolean) -> Unit, onDismiss: () -> Unit) {
    val (sw, sh) = s.size
    var choice by remember { mutableStateOf(s.transition(current).let { if (it == SlideTransition.NONE) SlideTransition.FADE else it }) }
    val from = remember { slideBitmap(s.slide(if (current > 0) current - 1 else (current + 1).coerceAtMost(s.slideCount - 1)), sw, sh, 640, key).asImageBitmap() }
    val to = remember { slideBitmap(s.slide(current), sw, sh, 640, key).asImageBitmap() }
    var showTo by remember { mutableStateOf(false) }
    // Replays the choice: from the previous slide to this one, again and again.
    LaunchedEffect(choice) { showTo = false; delay(350); while (true) { showTo = true; delay(1600); showTo = false; delay(700) } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.transition), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.slide_n, current + 1), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().aspectRatio(sw / sh.toFloat()).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
                AnimatedContent(showTo, transitionSpec = { slideTransitionSpec(if (targetState) choice else SlideTransition.NONE, true, reduce) }, label = "preview") { on ->
                    Image(if (on) to else from, null, Modifier.fillMaxSize())
                }
            }
            Spacer(Modifier.height(16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TRANSITION_LABELS.forEach { (t, l) -> FilterChip(choice == t, { choice = t }, { Text(stringResource(l)) }, modifier = Modifier.heightIn(min = 40.dp)) }
            }
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onApply(choice, true); onDismiss() }) { Text(stringResource(R.string.tr_apply_all)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                Button(onClick = { onApply(choice, false); onDismiss() }) { Text(stringResource(R.string.apply)) }
            }
        }
    }
}

/** Table size chosen on a grid, as in Word: drag or tap to the size wanted. */
@Composable
fun TableSizeDialog(onPick: (Int, Int) -> Unit, onDismiss: () -> Unit) {
    var rows by remember { mutableIntStateOf(3) }
    var cols by remember { mutableIntStateOf(3) }
    val maxR = 8; val maxC = 6
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.insert_table)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.table_size, rows, cols), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                val primary = MaterialTheme.colorScheme.primary; val outline = MaterialTheme.colorScheme.outlineVariant
                Canvas(Modifier.width(240.dp).aspectRatio(maxC / maxR.toFloat())
                    .pointerInputGrid(maxR, maxC) { r, c -> rows = r; cols = c }) {
                    val cw = size.width / maxC; val ch = size.height / maxR; val gap = 3.dp.toPx()
                    for (r in 0 until maxR) for (c in 0 until maxC) {
                        val on = r < rows && c < cols
                        drawRoundRect(if (on) primary.copy(alpha = 0.85f) else outline.copy(alpha = 0.5f),
                            androidx.compose.ui.geometry.Offset(c * cw + gap / 2, r * ch + gap / 2), androidx.compose.ui.geometry.Size(cw - gap, ch - gap),
                            androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onPick(rows, cols); onDismiss() }) { Text(stringResource(R.string.insert)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun Modifier.pointerInputGrid(maxR: Int, maxC: Int, onSize: (Int, Int) -> Unit): Modifier =
    this.pointerInput(Unit) {
        fun at(o: androidx.compose.ui.geometry.Offset) = onSize(
            ((o.y / size.height) * maxR).toInt().coerceIn(0, maxR - 1) + 1,
            ((o.x / size.width) * maxC).toInt().coerceIn(0, maxC - 1) + 1)
        kotlinx.coroutines.coroutineScope {
            launch { detectTapGestures { at(it) } }
            launch { detectDragGestures(onDragStart = { at(it) }) { ch, _ -> at(ch.position) } }
        }
    }

/**
 * Editing a table: every cell as a field, rows and columns added or removed at the end; applied
 * as one change (one undo).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TableEditor(initial: List<List<String>>, header: Boolean, onApply: (List<List<String>>) -> Unit, onDismiss: () -> Unit) {
    val cols0 = initial.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
    val grid = remember { mutableStateListOf<MutableList<String>>().apply { initial.forEach { add(it.toMutableList().also { r -> while (r.size < cols0) r += "" }) } } }
    var cols by remember { mutableIntStateOf(cols0) }
    var tick by remember { mutableIntStateOf(0) }
    // Back or a tap outside keeps what was typed (only «Cancel» throws it away).
    Dialog(onDismissRequest = { onApply(grid.map { it.toList() }); onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.96f).heightIn(max = 620.dp), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(20.dp)) {
                Text(stringResource(R.string.edit_table), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.table_size, grid.size, cols), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())) {
                    Column(Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp))) {
                        key(tick) {
                            grid.forEachIndexed { r, row ->
                                // Cells of a row stay as tall as the tallest one.
                                Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                                    for (c in 0 until cols) {
                                        val head = header && r == 0
                                        var v by remember(r, c, tick) { mutableStateOf(row.getOrElse(c) { "" }) }
                                        // «Next» on the keyboard goes to the following cell, as in a spreadsheet.
                                        BasicTextField(v, { v = it; row[c] = it }, singleLine = true,
                                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = if (r == grid.size - 1 && c == cols - 1) androidx.compose.ui.text.input.ImeAction.Done else androidx.compose.ui.text.input.ImeAction.Next),
                                            cursorBrush = androidx.compose.ui.graphics.SolidColor(if (head) Color.White else Color(0xFF1B1D1B)),
                                            textStyle = TextStyle(color = if (head) Color.White else Color(0xFF1B1D1B), fontWeight = if (head) FontWeight.SemiBold else FontWeight.Normal,
                                                fontSize = MaterialTheme.typography.bodyMedium.fontSize),
                                            modifier = Modifier.width(120.dp).heightIn(min = 44.dp).fillMaxHeight()
                                                .background(when { head -> Color(0xFF4472C4); r % 2 == 1 && header -> Color(0xFFCFD5EA); else -> Color(0xFFE9EBF5) })
                                                .border(0.5.dp, Color.White).padding(horizontal = 8.dp, vertical = 12.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    OutlinedButton(onClick = { grid.add(MutableList(cols) { "" }); tick++ }, enabled = grid.size < 50) { Text(stringResource(R.string.table_add_row)) }
                    OutlinedButton(onClick = { grid.forEach { it += "" }; cols++; tick++ }, enabled = cols < 20) { Text(stringResource(R.string.table_add_col)) }
                    OutlinedButton(onClick = { grid.removeAt(grid.size - 1); tick++ }, enabled = grid.size > 1) { Text(stringResource(R.string.table_del_row)) }
                    OutlinedButton(onClick = { grid.forEach { it.removeAt(it.size - 1) }; cols--; tick++ }, enabled = cols > 1) { Text(stringResource(R.string.table_del_col)) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    Button(onClick = { onApply(grid.map { it.toList() }); onDismiss() }) { Text(stringResource(R.string.done)) }
                }
            }
        }
    }
}

@Composable
private fun key(k: Any, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }

/**
 * «Read as a list»: the slides one under the other, as on a phone you scroll a document, with
 * their notes if wanted. Tapping one goes to it in the editor.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingList(s: SlidesSession, key: String, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val (sw, sh) = s.size
    var notes by remember { mutableStateOf(true) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val bars = io.matita.app.ui.common.FillScreenWindow()
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxSize().padding(bars)) {
                TopAppBar(windowInsets = androidx.compose.foundation.layout.WindowInsets(0),
                    title = { Text(stringResource(R.string.read_list)) },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                    actions = {
                        Text(stringResource(R.string.notes), style = MaterialTheme.typography.labelLarge)
                        Switch(notes, { notes = it }, Modifier.padding(horizontal = 12.dp))
                    },
                )
                LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    itemsIndexed((0 until s.slideCount).toList()) { _, i ->
                        val v = remember(i) { s.slide(i) }
                        Column(Modifier.clickable { onPick(i); onDismiss() }) {
                            Text(stringResource(R.string.slide_n, i + 1) + if (v.hidden) " · " + stringResource(R.string.hidden_slide) else "",
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                            Canvas(Modifier.fillMaxWidth().aspectRatio(sw / sh.toFloat()).clip(RoundedCornerShape(10.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))) {
                                SlideRenderer.draw(drawContext.canvas.nativeCanvas, v, sw, sh, size.width.toInt(), size.height.toInt(), key = key)
                            }
                            if (notes && v.notes.isNotBlank()) Text(v.notes, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 10.dp))
                        }
                    }
                }
            }
        }
    }
}
