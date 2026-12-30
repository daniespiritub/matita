// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.MatitaTopBar
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.editor.slides.SlideRenderer
import io.matita.app.ui.editor.text.PdfExport
import io.matita.app.ui.theme.Brand
import io.matita.engine.format.DocFamily
import io.matita.engine.sheet.SheetSession
import io.matita.engine.slides.SlidesSession
import io.matita.engine.templates.Templates
import io.matita.engine.word.WordSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One starting point in the gallery: a blank document, one of Matita's templates, or a slide style. */
private sealed interface Start {
    val key: String
    data class Blank(val family: DocFamily) : Start { override val key = "blank-$family" }
    data class Doc(val id: Templates.Id) : Start { override val key = id.name }
    data class Deck(val bg: Int?, val name: Int) : Start { override val key = "deck-$bg" }
}

/**
 * «New»: what can be started, each shown as it really looks (pictures drawn from the document
 * itself, never stock images). Everything is made on the phone, in the person's language.
 */
@Composable
fun TemplateGalleryScreen(vm: AppViewModel, initial: DocFamily) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var family by rememberSaveable { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    val starts: List<Start> = when (family) {
        DocFamily.SPREADSHEET -> listOf(Start.Blank(family)) + Templates.Id.values().filter { it.family == Templates.Family.SHEET }.map { Start.Doc(it) }
        DocFamily.PRESENTATION -> SLIDE_TEMPLATES.map { (name, bg) -> Start.Deck(bg, name) }
        else -> listOf(Start.Blank(DocFamily.TEXT)) + Templates.Id.values().filter { it.family == Templates.Family.TEXT }.map { Start.Doc(it) }
    }

    fun create(s: Start, title: String) = scope.launch {
        if (busy) return@launch
        busy = true
        val date = SimpleDateFormat("d MMM yyyy HH.mm", Locale.getDefault()).format(Date())
        try {
            val entry = withContext(Dispatchers.IO) {
                when (s) {
                    is Start.Blank -> if (s.family == DocFamily.SPREADSHEET)
                        vm.library.createFile("", "${ctx.getString(R.string.default_sheet_name)} $date.xlsx") { out -> SheetSession.createNew(ctx.getString(R.string.default_sheet_tab)).use { it.save(out) } }
                    else vm.library.createFile("", "${ctx.getString(R.string.default_doc_name)} $date.docx") { out -> WordSession.createNew().use { it.save(out) } }
                    is Start.Doc -> {
                        val bytes = Templates.build(s.id, Locale.getDefault())
                        vm.library.createFile("", "$title $date.${if (s.id.family == Templates.Family.SHEET) "xlsx" else "docx"}") { it.write(bytes) }
                    }
                    is Start.Deck -> vm.library.createFile("", "${ctx.getString(R.string.default_slides_name)} $date.pptx") { out ->
                        newDeck(ctx.getString(R.string.default_slides_title), ctx.getString(R.string.default_slides_subtitle), s.bg).use { it.save(out) }
                    }
                }
            }
            vm.back()
            vm.openDocument(DocRef(entry.uri, entry.name))
        } catch (t: Throwable) {
            vm.say(friendlyError(ctx, t))
        } finally { busy = false }
    }

    Scaffold(topBar = { MatitaTopBar(stringResource(R.string.new_title), onBack = { vm.back() }) }) { pad ->
        val minCell = when (family) { DocFamily.TEXT -> 150.dp; else -> 200.dp }
        LazyVerticalGrid(
            GridCells.Adaptive(minCell),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 1100.dp).navigationBarsPadding(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    listOf(DocFamily.TEXT to R.string.filter_text, DocFamily.SPREADSHEET to R.string.filter_sheets, DocFamily.PRESENTATION to R.string.filter_slides).forEachIndexed { i, (f, l) ->
                        SegmentedButton(family == f, { family = f }, SegmentedButtonDefaults.itemShape(i, 3)) { Text(stringResource(l)) }
                    }
                }
            }
            items(starts, key = { it.key }) { s ->
                val title = titleOf(s); val hint = hintOf(s)
                StartCard(s, title, hint, family) { create(s, title) }
            }
        }
    }
}

@Composable
private fun titleOf(s: Start): String = when (s) {
    is Start.Blank -> stringResource(R.string.blank)
    is Start.Deck -> stringResource(s.name)
    is Start.Doc -> stringResource(when (s.id) {
        Templates.Id.LETTER -> R.string.tpl_letter; Templates.Id.RESUME -> R.string.tpl_resume
        Templates.Id.REPORT -> R.string.tpl_report; Templates.Id.MINUTES -> R.string.tpl_minutes
        Templates.Id.INVOICE -> R.string.tpl_invoice; Templates.Id.BUDGET -> R.string.tpl_budget
        Templates.Id.TIMETABLE -> R.string.tpl_timetable; Templates.Id.TASKS -> R.string.tpl_tasks
    })
}

@Composable
private fun hintOf(s: Start): String? = when (s) {
    is Start.Blank -> null
    is Start.Deck -> null
    is Start.Doc -> stringResource(when (s.id) {
        Templates.Id.LETTER -> R.string.tpl_letter_hint; Templates.Id.RESUME -> R.string.tpl_resume_hint
        Templates.Id.REPORT -> R.string.tpl_report_hint; Templates.Id.MINUTES -> R.string.tpl_minutes_hint
        Templates.Id.INVOICE -> R.string.tpl_invoice_hint; Templates.Id.BUDGET -> R.string.tpl_budget_hint
        Templates.Id.TIMETABLE -> R.string.tpl_timetable_hint; Templates.Id.TASKS -> R.string.tpl_tasks_hint
    })
}

@Composable
private fun StartCard(s: Start, title: String, hint: String?, family: DocFamily, onClick: () -> Unit) {
    val ratio = when (family) { DocFamily.TEXT -> 0.707f; DocFamily.SPREADSHEET -> 1.33f; else -> 16f / 9f }
    // The whole card answers a tap: the picture, the name or the line under it.
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).semantics(mergeDescendants = true) { role = Role.Button }.padding(bottom = 4.dp)) {
        Surface(
            shape = RoundedCornerShape(14.dp), color = Color.White, shadowElevation = 3.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth().aspectRatio(ratio),
        ) {
            BoxWithConstraints(contentAlignment = Alignment.Center) {
                val px = constraints.maxWidth.coerceIn(64, 1400); val ph = constraints.maxHeight.coerceIn(64, 2000)
                if (s is Start.Blank) {
                    // A clean sheet with one clear sign: start from nothing.
                    Box(Modifier.size(56.dp).background(Brand.family(family).copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Add, null, tint = Brand.family(family), modifier = Modifier.size(30.dp))
                    }
                } else {
                    val ctx = LocalContext.current
                    var bmp by remember(s.key, px) { mutableStateOf(THUMBS.get(s.key + "@" + px + Locale.getDefault().language)) }
                    LaunchedEffect(s.key, px) {
                        if (bmp == null) bmp = withContext(Dispatchers.IO) { runCatching { thumbnail(ctx, s, px, ph) }.getOrNull() }
                            ?.also { THUMBS.put(s.key + "@" + px + Locale.getDefault().language, it) }
                    }
                    bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
                }
            }
        }
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Pictures already drawn, by template, size and language (drawing one takes a moment). */
private val THUMBS = object : android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

private fun thumbnail(ctx: android.content.Context, s: Start, w: Int, h: Int): Bitmap? = when (s) {
    is Start.Blank -> null
    is Start.Deck -> newDeck(ctx.getString(R.string.default_slides_title), ctx.getString(R.string.default_slides_subtitle), s.bg).use { ss ->
        val (sw, sh) = ss.size
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> SlideRenderer.draw(Canvas(b), ss.slide(0), sw, sh, w, h) }
    }
    is Start.Doc -> if (s.id.family == Templates.Family.TEXT) textThumb(ctx, Templates.build(s.id, Locale.getDefault()), w)
        else sheetThumb(Templates.build(s.id, Locale.getDefault()), w, h)
}

/** The first page as it prints: laid out by the app's own page engine, then drawn. */
private fun textThumb(ctx: android.content.Context, bytes: ByteArray, w: Int): Bitmap {
    val pdf = java.io.File.createTempFile("tpl", ".pdf", ctx.cacheDir)
    try {
        WordSession.open(bytes.inputStream()).use { s ->
            val c = s.read()
            pdf.outputStream().use { PdfExport.write(PdfExport.fromContent(c, tocTitle = ctx.getString(R.string.toc_title)), c.header, c.footer, c.hasPageNumbers, it, page = PdfExport.page(c.pageSize, c.margins, c.columns, c.columnGapTwips)) }
        }
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                r.openPage(0).use { p ->
                    val h = (w * p.height / p.width.toFloat()).toInt().coerceAtLeast(1)
                    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                        b.eraseColor(android.graphics.Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
    } finally { pdf.delete() }
}

/** The top of the sheet as the grid shows it: column widths, fills, bold, colours, borders. */
private fun sheetThumb(bytes: ByteArray, w: Int, h: Int): Bitmap = SheetSession.open(bytes.inputStream()).use { s ->
    // Laid out at a fixed size (like a laptop screen) and scaled to the card.
    val lw = 620f; val k = w / lw; val lh = h / k
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(b); c.drawColor(android.graphics.Color.WHITE); c.scale(k, k)
    val grid = Paint().apply { color = 0xFFE8EAED.toInt(); strokeWidth = 0.8f }
    val line = Paint().apply { color = 0xFFBFC3CA.toInt(); strokeWidth = 1f }
    val fill = Paint()
    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f }
    val rowH = 19f; val pad = 14f
    val cols = (0 until 8).map { (s.columnWidthChars(0, it).coerceIn(4, 40) * 6.2f) }
    var y = pad
    var r = 0
    while (y < lh && r < 40) {
        val row = s.workbook.getSheetAt(0).getRow(r)
        val rh = ((row?.heightInPoints ?: 15f) * 1.25f).coerceIn(rowH, 44f)
        var x = pad
        for (col in cols.indices) {
            val cw = cols[col]
            val v = s.cell(0, r, col)
            v.fill?.let { fill.color = 0xFF000000.toInt() or it; c.drawRect(x, y, x + cw, y + rh, fill) }
            if (v.borders != 0) c.drawRect(x, y, x + cw, y + rh, Paint(line).apply { style = Paint.Style.STROKE })
            else { c.drawLine(x, y + rh, x + cw, y + rh, grid); c.drawLine(x + cw, y, x + cw, y + rh, grid) }
            if (v.display.isNotEmpty()) {
                val big = r == 0
                tp.textSize = if (big) 20f else 11f
                tp.typeface = if (v.bold || big) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                tp.color = 0xFF000000.toInt() or (v.textColor ?: 0x202124)
                // Text runs on over empty neighbours, as in a spreadsheet.
                var room = cw - 6f; var n = col + 1
                while (n < cols.size && s.cell(0, r, n).display.isEmpty()) { room += cols[n]; n++ }
                val t = TextUtils.ellipsize(v.display, tp, room, TextUtils.TruncateAt.END).toString()
                val tw = tp.measureText(t)
                val right = v.isNumber || v.align == io.matita.engine.sheet.CellAlign.RIGHT
                val center = v.align == io.matita.engine.sheet.CellAlign.CENTER
                val tx = when { right -> x + cw - 4f - tw; center -> x + (cw - tw) / 2f; else -> x + 4f }
                c.drawText(t, tx, y + rh / 2f + tp.textSize * 0.36f, tp)
            }
            x += cw
        }
        y += rh; r++
    }
    b
}
