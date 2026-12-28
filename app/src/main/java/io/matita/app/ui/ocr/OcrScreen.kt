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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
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
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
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
    /** No photo could be opened (no access, damaged file): said as such, not as "no text found". */
    var unreadable by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    /** Language of the paper: "" = the phone's language first, then the others. */
    var lang by remember { mutableStateOf("") }
    /** The recognised text as the person corrected it. */
    var edited by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }

    // The system's photo picker (photos only, no file browser).
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isNotEmpty()) { refs = uris.map { vm.io.refFor(it) }; text = null }
    }
    fun pickPhotos() = pick.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    // A photo taken now with the phone's camera app, kept in the cache only.
    val camFile = remember { java.io.File(java.io.File(ctx.cacheDir, "share").apply { mkdirs() }, "ocr-photo.jpg") }
    val camUri = remember { androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", camFile) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) { refs = listOf(DocRef(android.net.Uri.fromFile(camFile).toString(), camFile.name, "image/jpeg")); text = null }
    }
    var cameraDenied by remember { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) take.launch(camUri)
        else cameraDenied = (ctx as? android.app.Activity)?.shouldShowRequestPermissionRationale(android.Manifest.permission.CAMERA) == false
    }
    fun takePhoto() {
        // Matita declares the camera, so Android only lets the camera app open once the permission is given.
        if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) take.launch(camUri)
        else if (cameraDenied) ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)))
        else askCamera.launch(android.Manifest.permission.CAMERA)
    }

    LaunchedEffect(refs, lang) {
        if (refs.isEmpty()) return@LaunchedEffect
        running = true; progress = 0f
        job = launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    (if (lang.isEmpty()) OcrEngine.open(ctx) else OcrEngine.open(ctx, lang)).use { ocr ->
                        val parts = mutableListOf<String>(); var conf = 0; var missing = 0
                        refs.forEachIndexed { i, r ->
                            ensureActive()
                            val bmp = decodeImage(ctx, vm, r) ?: run { missing++; null } ?: return@forEachIndexed
                            val t = ocr.recognize(bmp); bmp.recycle()
                            conf += ocr.confidence()
                            parts += if (refs.size > 1) ctx.getString(R.string.page_n, i + 1) + "\n" + t else t
                            progress = (i + 1f) / refs.size
                        }
                        lowConfidence = refs.isNotEmpty() && conf / refs.size < 55
                        unreadable = missing == refs.size
                        parts.joinToString("\n\n")
                    }
                }
                text = result; edited = androidx.compose.ui.text.input.TextFieldValue(result)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (t: Throwable) { vm.say(friendlyError(ctx, t)); text = "" }
            running = false
        }
    }

    val typing = androidx.compose.foundation.layout.WindowInsets.isImeVisible
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    Scaffold(topBar = {
        MatitaTopBar(stringResource(R.string.tool_ocr_simple), onBack = { job?.cancel(); vm.back() }) {
            if (typing) androidx.compose.material3.TextButton(onClick = { keyboard?.hide(); focus.clearFocus() }) { Text(stringResource(R.string.done)) }
        }
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().wrapContentWidth().widthIn(max = 840.dp).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val t = text
            when {
                refs.isEmpty() -> io.matita.app.ui.common.ToolStart(
                    io.matita.app.ui.home.Tool.OCR.icon, stringResource(R.string.tool_ocr_simple), stringResource(R.string.ocr_intro),
                    stringResource(R.string.ocr_choose_photos), onAction = { pickPhotos() },
                ) {
                    OutlinedButton(onClick = { takePhoto() }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Text(stringResource(if (cameraDenied) R.string.open_settings else R.string.ocr_take_photo))
                    }
                    if (cameraDenied) Text(stringResource(R.string.camera_denied_body), style = MaterialTheme.typography.bodySmall)
                }
                running -> {
                    Text(stringResource(R.string.ocr_working), style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { job?.cancel(); running = false; vm.back() }) { Text(stringResource(R.string.cancel)) }
                }
                t.isNullOrBlank() -> {
                    Text(stringResource(if (unreadable) R.string.picture_unreadable else R.string.ocr_nothing), style = MaterialTheme.typography.bodyLarge)
                    LangChips(lang) { lang = it }
                    Button(onClick = { pickPhotos() }) { Text(stringResource(R.string.ocr_choose_photos)) }
                }
                else -> {
                    // While typing (keyboard open) the text gets all the room; the tools come back after.
                    val now = edited.text
                    if (!typing) {
                    if (lowConfidence) Notice(stringResource(R.string.ocr_low_confidence))
                    // Wrong language read badly: choose it and the photos are read again.
                    LangChips(lang) { lang = it }
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("text", now))
                            vm.say(ctx.getString(R.string.copied))
                        }) { Text(stringResource(R.string.copy)) }
                        OutlinedButton(onClick = {
                            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, now)
                            ctx.startActivity(android.content.Intent.createChooser(send, ctx.getString(R.string.share)))
                        }) { Text(stringResource(R.string.share)) }
                        OutlinedButton(onClick = { if (tts.speaking) tts.stop() else tts.speak(now) }) { Text(stringResource(if (tts.speaking) R.string.stop_reading else R.string.read_aloud)) }
                        OutlinedButton(onClick = { scope.launch { saveText(vm, ctx, now, docx = true) } }) { Text(stringResource(R.string.save_as_docx)) }
                        OutlinedButton(onClick = { scope.launch { saveText(vm, ctx, now, docx = false) } }) { Text(stringResource(R.string.save_as_txt)) }
                    }
                    }
                    // The text can be corrected before copying or saving it.
                    androidx.compose.material3.OutlinedTextField(
                        edited, { edited = it }, Modifier.fillMaxWidth().weight(1f),
                        textStyle = MaterialTheme.typography.bodyLarge, label = { Text(stringResource(R.string.ocr_text_label)) },
                    )
                }
            }
            Spacer(Modifier.size(8.dp))
        }
    }
}

/** The language of the paper; choosing one reads the photos again. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LangChips(lang: String, onPick: (String) -> Unit) {
    val opts = listOf("" to R.string.ocr_lang_auto, "spa" to R.string.lang_es, "ita" to R.string.lang_it, "eng" to R.string.lang_en)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        opts.forEach { (code, label) ->
            androidx.compose.material3.FilterChip(lang == code, { onPick(code) }, { Text(stringResource(label)) })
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
