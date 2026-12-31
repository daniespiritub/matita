// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.MatitaTopBar
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.editor.sheet.SheetEditorScreen
import io.matita.app.ui.editor.slides.SlidesEditorScreen
import io.matita.app.ui.editor.text.TextEditorScreen
import io.matita.app.ui.nav.PdfToolKind
import io.matita.app.ui.nav.Screen
import io.matita.app.ui.pdf.PdfViewerScreen
import io.matita.engine.format.DocFormat

/** Detects the real format of a document and opens the matching editor. */
@Composable
fun EditorRouter(vm: AppViewModel, ref: DocRef, page: Int = 0) {
    var format by remember(ref) { mutableStateOf<DocFormat?>(null) }
    var error by remember(ref) { mutableStateOf<Throwable?>(null) }
    LaunchedEffect(ref) { runCatching { vm.io.detect(ref) }.onSuccess { format = it }.onFailure { error = it } }
    when {
        error != null -> Unsupported(vm, ref, friendlyError(error!!), canShare = false)
        format == null -> Box(Modifier.fillMaxSize()) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
        else -> when (val f = format!!) {
            DocFormat.DOCX, DocFormat.DOC, DocFormat.TXT -> TextEditorScreen(vm, ref, f)
            DocFormat.XLSX, DocFormat.XLS, DocFormat.CSV -> SheetEditorScreen(vm, ref, f)
            DocFormat.PPTX -> SlidesEditorScreen(vm, ref)
            DocFormat.PDF -> PdfViewerScreen(vm, ref, page)
            DocFormat.JPEG, DocFormat.PNG -> ImageScreen(vm, ref)
            DocFormat.ODT, DocFormat.ODS, DocFormat.ODP, DocFormat.RTF, DocFormat.PPT -> ImportOpen(vm, ref, f)
            DocFormat.UNKNOWN -> Unsupported(vm, ref, stringResource(R.string.unsupported_unknown), canShare = true)
        }
    }
}

/**
 * LibreOffice files, RTF and old PowerPoint: turned into a Word, Excel or PowerPoint copy in My
 * documents (the original is not touched) and opened there. Opening the same file again reuses it.
 */
@Composable
private fun ImportOpen(vm: AppViewModel, ref: DocRef, f: DocFormat) {
    val ctx = LocalContext.current
    var failed by remember(ref) { mutableStateOf<Throwable?>(null) }
    LaunchedEffect(ref) {
        runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { io.matita.app.data.Imported.copyFor(ctx, vm, ref, f) } }
            .onSuccess { (copy, fresh) ->
                if (fresh) f.extension.uppercase().let { ext ->
                    // Only texts and sheets can be written back as OpenDocument.
                    vm.say(if (ext == "ODT" || ext == "ODS") ctx.getString(R.string.imported_as_copy_back, ext, copy.name, ext)
                        else ctx.getString(R.string.imported_as_copy, ext, copy.name))
                }
                vm.replace(io.matita.app.ui.nav.Screen.Editor(copy))
            }
            .onFailure { failed = it }
    }
    failed?.let { Unsupported(vm, ref, friendlyError(it), canShare = true); return }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.size(16.dp))
            Text(stringResource(R.string.importing_format, f.extension.uppercase()), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Honest dead end: says what is not supported and offers what can be done instead. */
@Composable
private fun Unsupported(vm: AppViewModel, ref: DocRef, message: String, canShare: Boolean) {
    val ctx = LocalContext.current
    Scaffold(topBar = { MatitaTopBar(ref.name, onBack = { vm.back() }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.size(24.dp))
            if (canShare) Button(onClick = {
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(vm.io.shareUri(ref), ref.mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), ctx.getString(R.string.open_with)))
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.open_with)) }
            Spacer(Modifier.size(8.dp))
            OutlinedButton(onClick = { vm.library.removeRecent(ref.uri); vm.back() }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.remove_from_recent))
            }
        }
    }
}

/** Photos/images: view and turn into a PDF. */
@Composable
private fun ImageScreen(vm: AppViewModel, ref: DocRef) {
    val ctx = LocalContext.current
    var bmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(ref) {
        bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { vm.io.open(ref).use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }) } }.getOrNull()
        }
    }
    Scaffold(topBar = { MatitaTopBar(ref.name, onBack = { vm.back() }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            bmp?.let { androidx.compose.foundation.Image(it.asImageBitmapCompat(), ref.name, Modifier.weight(1f).fillMaxWidth()) }
                ?: Box(Modifier.weight(1f)) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
            Button(onClick = { vm.go(Screen.Ocr(listOf(ref))) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.ocr_this_photo))
            }
            Spacer(Modifier.size(8.dp))
            OutlinedButton(onClick = { vm.go(Screen.PdfTool(PdfToolKind.IMAGES_TO_PDF, listOf(ref))) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.tool_images_to_pdf_simple))
            }
            Spacer(Modifier.size(8.dp))
            OutlinedButton(onClick = { ctx.startActivity(Intent.createChooser(vm.io.shareIntent(listOf(ref)), ctx.getString(R.string.share_with))) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.share)) }
        }
    }
}

private fun android.graphics.Bitmap.asImageBitmapCompat(): androidx.compose.ui.graphics.ImageBitmap = asImageBitmap()
