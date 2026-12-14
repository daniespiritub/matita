// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.ocr

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.matita.app.AppViewModel
import io.matita.app.R
import io.matita.app.data.DocRef
import io.matita.app.ui.common.MatitaTopBar
import io.matita.app.ui.common.friendlyError
import io.matita.app.ui.editor.rememberTts
import io.matita.app.ui.editor.text.Notice
import io.matita.app.ui.nav.Screen
import io.matita.engine.text.PlainText
import io.matita.engine.word.TextRun
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordParagraph
import io.matita.engine.word.WordSession
import io.matita.ocr.OcrEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Extract text from a photo": offline OCR of one or more pictures. The text
 * can be copied, read aloud, or saved as a TXT or DOCX in My documents.
 */
@Composable
fun OcrScreen(vm: AppViewModel, initial: List<DocRef>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tts = rememberTts()
    var refs by remember { mutableStateOf(initial) }
    var text by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var running by remember { mutableStateOf(false) }
    var lowConfidence by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) { refs = uris.map { vm.io.refFor(it) }; text = null }
    }
    LaunchedEffect(Unit) { if (refs.isEmpty()) pick.launch(arrayOf("image/*")) }

    LaunchedEffect(refs) {
        if (refs.isEmpty()) return@LaunchedEffect
        running = true; progress = 0f
        job = launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    OcrEngine.open(ctx).use { ocr ->
                        val parts = mutableListOf<String>(); var conf = 0
                        refs.forEachIndexed { i, r ->
                            ensureActive()
                            val bmp = decodeImage(ctx, vm, r) ?: return@forEachIndexed
                            val t = ocr.recognize(bmp); bmp.recycle()
                            conf += ocr.confidence()
                            parts += if (refs.size > 1) ctx.getString(R.string.page_n, i + 1) + "\n" + t else t
                            progress = (i + 1f) / refs.size
                        }
                        lowConfidence = refs.isNotEmpty() && conf / refs.size < 55
                        parts.joinToString("\n\n")
                    }
                }
                text = result
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (t: Throwable) { vm.say(friendlyError(ctx, t)); text = "" }
            running = false
        }
    }

    Scaffold(topBar = { MatitaTopBar(stringResource(R.string.tool_ocr_simple), onBack = { job?.cancel(); vm.back() }) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).wrapContentWidth().widthIn(max = 840.dp).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val t = text
            when {
                refs.isEmpty() -> io.matita.app.ui.common.ToolStart(
                    io.matita.app.ui.home.Tool.OCR.icon, stringResource(R.string.tool_ocr_simple), stringResource(R.string.ocr_intro),
                    stringResource(R.string.ocr_choose_photos), onAction = { pick.launch(arrayOf("image/*")) },
                ) {
                    OutlinedButton(onClick = { vm.replace(Screen.Scanner()) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.tool_scan_simple)) }
                }
                running -> {
                    Text(stringResource(R.string.ocr_working), style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { job?.cancel(); running = false; vm.back() }) { Text(stringResource(R.string.cancel)) }
                }
                t.isNullOrBlank() -> {
                    Text(stringResource(R.string.ocr_nothing), style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = { pick.launch(arrayOf("image/*")) }) { Text(stringResource(R.string.ocr_choose_photos)) }
                }
                else -> {
                    if (lowConfidence) Notice(stringResource(R.string.ocr_low_confidence))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("text", t))
                            vm.say(ctx.getString(R.string.copied))
                        }) { Text(stringResource(R.string.copy)) }
                        OutlinedButton(onClick = { if (tts.speaking) tts.stop() else tts.speak(t) }) { Text(stringResource(if (tts.speaking) R.string.stop_reading else R.string.read_aloud)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { scope.launch { saveText(vm, ctx, t, docx = true) } }) { Text(stringResource(R.string.save_as_docx)) }
                        OutlinedButton(onClick = { scope.launch { saveText(vm, ctx, t, docx = false) } }) { Text(stringResource(R.string.save_as_txt)) }
                    }
                    SelectionContainer(Modifier.weight(1f)) {
                        Text(t, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            Spacer(Modifier.size(8.dp))
        }
    }
}

private suspend fun saveText(vm: AppViewModel, ctx: Context, text: String, docx: Boolean) {
    val name = ctx.getString(R.string.ocr_file_name) + " " + SimpleDateFormat("d MMM yyyy HH.mm", Locale.getDefault()).format(Date()) + if (docx) ".docx" else ".txt"
    runCatching {
        val e = vm.library.createFile("", name) { out ->
            if (docx) WordSession.createNew().use { s ->
                val c = s.read()
                s.apply(c.copy(blocks = listOf(WordBlock.Text(text.split('\n').map { WordParagraph(-1, listOf(TextRun(it))) }))))
                s.save(out)
            } else PlainText.write(out, text, null)
        }
        vm.library.recordOpened(e.uri, e.name, null)
        vm.say(ctx.getString(R.string.exported_to_library, e.name))
    }.onFailure { vm.say(friendlyError(ctx, it)) }
}

/** Decodes a picked photo upright and at a size Tesseract reads well. */
fun decodeImage(ctx: Context, vm: AppViewModel, ref: DocRef, maxSide: Int = 3000): Bitmap? = runCatching {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    vm.io.open(ref).use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / sample > maxSide) sample *= 2
    val bmp = vm.io.open(ref).use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
    val rot = runCatching { vm.io.open(ref).use { androidx.exifinterface.media.ExifInterface(it).rotationDegrees } }.getOrDefault(0)
    if (rot == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(rot.toFloat()) }, true).also { bmp.recycle() }
}.getOrNull()
