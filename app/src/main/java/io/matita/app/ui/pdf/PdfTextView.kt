// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.pdf

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.pdf.PdfTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class TextLook(val page: Long, val ink: Long, val label: Int) {
    PAPER(0xFFFFFFFF, 0xFF1B1B1B, R.string.look_paper), SEPIA(0xFFF6EEDC, 0xFF4B3A2A, R.string.look_sepia), NIGHT(0xFF1C1B1F, 0xFFE6E1E5, R.string.look_night),
}

/**
 * «Text view» of a PDF: its text flowed to the phone's width — no zooming and panning across a
 * page made for paper. Justified with hyphenation, in the size and colours the reader picks,
 * page by page. Starts at the page being read.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfTextView(vm: AppViewModel, ref: DocRef, password: String?, startPage: Int, onPage: (Int) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("pdf_viewer", android.content.Context.MODE_PRIVATE) }
    var size by remember { mutableFloatStateOf(prefs.getFloat("text_size", 18f)) }
    var look by remember { mutableStateOf(runCatching { TextLook.valueOf(prefs.getString("text_look", null) ?: "PAPER") }.getOrDefault(TextLook.PAPER)) }
    var pages by remember { mutableStateOf<List<List<String>>?>(null) }
    LaunchedEffect(ref) {
        pages = withContext(Dispatchers.IO) { runCatching { PdfTools.pageTexts(vm.io.open(ref), password).map { PdfTools.paragraphs(it) } }.getOrDefault(emptyList()) }
    }
    LaunchedEffect(size, look) { prefs.edit().putFloat("text_size", size).putString("text_look", look.name).apply() }
    val state = rememberLazyListState()
    // Scroll to the page that was on screen (each page: a header item plus its paragraphs).
    LaunchedEffect(pages) {
        val p = pages ?: return@LaunchedEffect
        val idx = p.take(startPage.coerceIn(0, p.size)).sumOf { it.size + 1 }
        if (idx > 0) state.scrollToItem(idx)
    }
    val page = Color(look.page); val ink = Color(look.ink)
    // Read here, in the screen: inside the dialog's window the system bars are not reported.
    val bottomBar = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        io.matita.app.ui.common.FillScreenWindow()
        Surface(Modifier.fillMaxSize(), color = page) {
            // Edge to edge: the bars of the system are kept clear by insets (the bottom bar sat under them).
            Column(Modifier.fillMaxSize().padding(bottom = bottomBar)) {
                TopAppBar(
                    title = { Text(stringResource(R.string.text_view), color = ink) },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back), tint = ink) } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = page),
                )
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    val p = pages
                    when {
                        p == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        p.all { it.isEmpty() } -> Text(stringResource(R.string.text_view_empty), color = ink, style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(32.dp))
                        else -> {
                            // The page shown at the top: the viewer follows it when closing.
                            val top = state.firstVisibleItemIndex
                            LaunchedEffect(top) {
                                var acc = 0
                                for ((i, para) in p.withIndex()) { acc += para.size + 1; if (top < acc) { onPage(i); break } }
                            }
                            val body = TextStyle(fontSize = size.sp, lineHeight = 1.5.em, color = ink, textAlign = TextAlign.Justify,
                                hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph)
                            LazyColumn(state = state, modifier = Modifier.fillMaxSize().widthIn(max = 720.dp),
                                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)) {
                                p.forEachIndexed { i, paras ->
                                    item(key = "h$i") {
                                        Text(stringResource(R.string.page_n, i + 1), color = ink.copy(alpha = 0.55f), style = MaterialTheme.typography.labelLarge,
                                            modifier = Modifier.padding(top = if (i == 0) 0.dp else 20.dp, bottom = 10.dp).semantics { heading() })
                                    }
                                    items(paras.size, key = { k -> "p$i-$k" }) { k ->
                                        Text(paras[k], style = body, modifier = Modifier.fillMaxWidth().padding(bottom = (size * 0.7f).dp))
                                    }
                                }
                            }
                        }
                    }
                }
                Surface(color = page, tonalElevation = 2.dp) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedIconButton(onClick = { size = (size - 2f).coerceAtLeast(12f) }) { Text("A", color = ink, style = MaterialTheme.typography.labelLarge) }
                        OutlinedIconButton(onClick = { size = (size + 2f).coerceAtMost(34f) }) { Text("A", color = ink, style = MaterialTheme.typography.titleLarge) }
                        Spacer(Modifier.width(8.dp))
                        TextLook.entries.forEach { l ->
                            val on = look == l
                            Surface(onClick = { look = l }, shape = RoundedCornerShape(20.dp), color = Color(l.page),
                                border = BorderStroke(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else Color(0x33808080)),
                                modifier = Modifier.semantics { selected = on }) {
                                Text(stringResource(l.label), color = Color(l.ink), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
