// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.googlecode.leptonica.android.ReadFile
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessPdfRenderer
import java.io.File
import java.util.Locale

/**
 * Offline text recognition with Tesseract 5 (tessdata_fast models for
 * Spanish, Italian and English bundled in assets). Nothing leaves the phone.
 *
 * Tesseract keeps a few hundred MB of state while recognising; create one
 * engine per job, use it on a background thread and [close] it when done.
 */
class OcrEngine private constructor(private val api: TessBaseAPI, val languages: String) : AutoCloseable {

    /** Recognised text of one image (photo, scanned page or rendered PDF page). */
    fun recognize(bitmap: Bitmap): String {
        api.setImage(prepare(bitmap))
        val text = api.utF8Text.orEmpty().trim()
        lastConfidence = api.meanConfidence()
        api.clear()
        return text
    }

    private var lastConfidence = 0

    /** Mean confidence (0–100) of the last recognition; low values mean a poor photo. */
    fun confidence(): Int = lastConfidence

    /**
     * Writes a PDF whose pages are the given JPEG images with an invisible,
     * selectable and searchable text layer on top (like professional scanners).
     * @param jpegs page images, in order
     * @param outFile the PDF to create (its parent must exist)
     */
    fun searchablePdf(jpegs: List<File>, outFile: File, title: String, onPage: (Int) -> Unit = {}) {
        val base = outFile.path.removeSuffix(".pdf")
        val renderer = TessPdfRenderer(api, base)
        try {
            check(api.beginDocument(renderer, title)) { "Cannot start PDF" }
            jpegs.forEachIndexed { i, jpg ->
                withA4Density(jpg)
                val pix = ReadFile.readFile(jpg) ?: error("Unreadable page ${i + 1}")
                try { check(api.addPageToDocument(pix, jpg.path, renderer)) { "Page ${i + 1} failed" } } finally { pix.recycle() }
                onPage(i)
            }
            check(api.endDocument(renderer)) { "Cannot finish PDF" }
        } finally {
            renderer.recycle()
        }
        val produced = File("$base.pdf")
        if (produced != outFile) produced.renameTo(outFile)
    }

    override fun close() = api.recycle()

    /**
     * Tesseract sizes each PDF page from the image resolution and assumes ~70 dpi
     * when the JPEG declares none, giving 45 cm pages. Writes the resolution that
     * makes the page fit A4 into the JFIF header (units = dots per inch).
     */
    private fun withA4Density(jpg: File) {
        val bytes = jpg.readBytes()
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return
        val dpi = maxOf(o.outWidth / 8.27f, o.outHeight / 11.69f).toInt().coerceIn(72, 1200)
        // FF D8 FF E0 [len] 'J''F''I''F' 0 [ver 2] [units] [xdens 2] [ydens 2]
        if (bytes.size > 18 && bytes[2] == 0xFF.toByte() && bytes[3] == 0xE0.toByte() &&
            bytes[6] == 'J'.code.toByte() && bytes[7] == 'F'.code.toByte() && bytes[8] == 'I'.code.toByte() && bytes[9] == 'F'.code.toByte()
        ) {
            bytes[13] = 1
            bytes[14] = (dpi shr 8).toByte(); bytes[15] = dpi.toByte()
            bytes[16] = (dpi shr 8).toByte(); bytes[17] = dpi.toByte()
            jpg.writeBytes(bytes)
        }
    }

    /** Tesseract works best on large, upright, greyscale-friendly images; very small photos are upscaled. */
    private fun prepare(b: Bitmap): Bitmap {
        val minSide = minOf(b.width, b.height)
        val safe = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
        if (minSide >= 1000) return safe
        val s = 1000f / minSide
        return Bitmap.createScaledBitmap(safe, (safe.width * s).toInt(), (safe.height * s).toInt(), true)
    }

    companion object {
        private val BUNDLED = listOf("spa", "ita", "eng")

        /** Languages to recognise: the phone's language first, then the other bundled ones. */
        fun defaultLanguages(locale: Locale = Locale.getDefault()): String {
            val first = when (locale.language) { "es" -> "spa"; "it" -> "ita"; else -> "eng" }
            return (listOf(first) + BUNDLED.filter { it != first }).joinToString("+")
        }

        /**
         * Copies the bundled models to app storage once (Tesseract needs real
         * files) and starts an engine. Throws when the models are unavailable.
         */
        fun open(context: Context, languages: String = defaultLanguages()): OcrEngine {
            val root = File(context.noBackupFilesDir, "ocr")
            val dir = File(root, "tessdata").apply { mkdirs() }
            for (lang in languages.split('+')) {
                val f = File(dir, "$lang.traineddata")
                if (f.length() > 0) continue
                context.assets.open("tessdata/$lang.traineddata").use { input ->
                    val tmp = File(dir, "$lang.tmp")
                    tmp.outputStream().use { input.copyTo(it) }
                    tmp.renameTo(f)
                }
            }
            val api = TessBaseAPI()
            if (!api.init(root.path, languages, TessBaseAPI.OEM_LSTM_ONLY)) {
                api.recycle(); error("OCR models could not be loaded")
            }
            api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
            return OcrEngine(api, languages)
        }

        fun decode(file: File, maxSide: Int = 3000): Bitmap? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, o)
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / sample > maxSide) sample *= 2
            return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
}
