// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.matita.app.R
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Locale

/**
 * Crash/unsaved-change recovery: while a document has unsaved changes a
 * copy is written to app-private storage every few seconds; it is deleted
 * after a successful save. On reopening, the user is offered the newer copy.
 */
object Recovery {
    private fun dir(ctx: Context) = File(ctx.filesDir, "recovery").apply { mkdirs() }
    private fun key(uri: String) = MessageDigest.getInstance("SHA-256").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)

    fun file(ctx: Context, uri: String, ext: String) = File(dir(ctx), "${key(uri)}.$ext")

    fun write(ctx: Context, uri: String, ext: String, writer: (OutputStream) -> Unit) =
        io.matita.core.files.LibraryRepository.writeAtomically(file(ctx, uri, ext), writer)

    fun find(ctx: Context, uri: String, ext: String): File? = file(ctx, uri, ext).takeIf { it.exists() && it.length() > 0 }

    fun clear(ctx: Context, uri: String, ext: String) { file(ctx, uri, ext).delete() }
}

/** Reads text aloud with the phone's own text-to-speech engine (works offline with downloaded voices). */
class Tts(ctx: Context) {
    var speaking by mutableStateOf(false); private set
    var available by mutableStateOf(true); private set
    private var ready = false
    private var queued: String? = null
    private val tts: TextToSpeech = TextToSpeech(ctx.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        available = ready
        queued?.let { speak(it) }; queued = null
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { speaking = true }
            override fun onDone(id: String?) { if (id == "last") speaking = false }
            @Deprecated("Deprecated in Java") override fun onError(id: String?) { speaking = false }
        })
    }

    fun speak(text: String, locale: Locale = Locale.getDefault()) {
        if (!ready) { queued = text; return }
        tts.language = locale
        // The engine limits utterance length: speak paragraph by paragraph.
        val chunks = text.split(Regex("\\n+")).flatMap { it.chunked(TextToSpeech.getMaxSpeechInputLength() - 1) }.filter { it.isNotBlank() }
        chunks.forEachIndexed { i, c ->
            tts.speak(c, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, if (i == chunks.lastIndex) "last" else "p$i")
        }
        speaking = chunks.isNotEmpty()
    }

    fun stop() { tts.stop(); speaking = false }
    fun shutdown() { tts.shutdown() }
}

@Composable
fun rememberTts(): Tts {
    val ctx = LocalContext.current
    val tts = remember { Tts(ctx) }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    return tts
}

/**
 * Voice dictation through the system recogniser, preferring on-device
 * recognition. Returns a launcher; null when no recogniser is installed.
 */
@Composable
fun rememberDictation(onText: (String) -> Unit): (() -> Unit)? {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onText)
    }
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        .putExtra(RecognizerIntent.EXTRA_PROMPT, ctx.getString(R.string.dictate_prompt))
    val available = remember { intent.resolveActivity(ctx.packageManager) != null }
    return if (available) ({ launcher.launch(intent) }) else null
}

/** Runs [onStop] when the app goes to the background (autosave point). */
@Composable
fun OnStop(onStop: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) onStop() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
}

enum class SaveState { SAVED, DIRTY, SAVING, READ_ONLY }

/** "Informe.doc" → "Informe.docx" (for formats saved in another format). */
fun withExtension(name: String, ext: String) = name.substringBeforeLast('.', name) + "." + ext
