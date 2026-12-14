// SPDX-License-Identifier: GPL-3.0-or-later
package io.matita.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.matita.pdf.PdfTools
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Real on-device OCR: renders text into an image, recognises it, builds a searchable PDF. */
@RunWith(AndroidJUnit4::class)
class OcrEngineTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private fun page(lines: List<String>): Bitmap {
        val b = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888) // A4 at 150 dpi
        val c = Canvas(b); c.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 44f }
        lines.forEachIndexed { i, l -> c.drawText(l, 100f, 200f + i * 80f, p) }
        return b
    }

    @Test fun recognisesSpanishAndItalian() {
        OcrEngine.open(ctx, "spa+ita+eng").use { ocr ->
            val text = ocr.recognize(page(listOf("Contrato de alquiler", "La firma del cliente es obligatoria.", "Il documento è stato firmato.")))
            assertTrue(text, text.contains("Contrato") && text.contains("alquiler"))
            assertTrue(text, text.contains("documento") && text.contains("firmato"))
            assertTrue("confidence ${ocr.confidence()}", ocr.confidence() > 60)
        }
    }

    @Test fun searchablePdfHasTextLayer() {
        PdfTools.init(ctx)
        val dir = File(ctx.cacheDir, "ocrtest").apply { mkdirs() }
        val jpg = File(dir, "p1.jpg").also { f -> f.outputStream().use { page(listOf("Factura numero 2026", "Total a pagar 45 euros")).compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        val pdf = File(dir, "scan.pdf")
        OcrEngine.open(ctx).use { it.searchablePdf(listOf(jpg), pdf, "scan") }
        assertTrue(pdf.length() > 1000)
        val text = PdfTools.extractText(pdf.inputStream(), null)
        assertTrue(text, text.contains("Factura") && text.contains("Total"))
        PdfTools.load(pdf.inputStream()).use { d ->
            val box = d.getPage(0).mediaBox
            android.util.Log.i("MatitaOcrTest", "page size pt = ${box.width} x ${box.height}")
            // A4 is 595 x 842 pt; a 1240 px wide page must come out at a sane physical size.
            assertTrue("page ${box.width}x${box.height}", box.width in 400f..900f)
        }
    }
}
