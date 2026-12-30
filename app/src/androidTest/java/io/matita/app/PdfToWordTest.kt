// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import io.matita.app.ui.pdf.PdfToWord
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfToWordTest {
    /** A PDF made of lines becomes a document of paragraphs, headings and lists again. */
    @Test fun linesBecomeParagraphsHeadingsAndLists() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        io.matita.pdf.PdfTools.init(ctx)
        val pdf = java.io.File(ctx.cacheDir, "p2w.pdf")
        PDDocument().use { d ->
            val p = PDPage(PDRectangle.A4); d.addPage(p)
            PDPageContentStream(d, p).use { cs ->
                fun line(font: PDType1Font, size: Float, y: Float, t: String, x: Float = 72f) { cs.beginText(); cs.setFont(font, size); cs.newLineAtOffset(x, y); cs.showText(t); cs.endText() }
                line(PDType1Font.HELVETICA_BOLD, 26f, 760f, "Informe de ventas")
                line(PDType1Font.HELVETICA_BOLD, 16f, 715f, "Resumen")
                val long = "Este parrafo ocupa varias lineas del PDF y debe volver a ser uno solo en el documento"
                line(PDType1Font.HELVETICA, 11f, 690f, long + " para que")
                line(PDType1Font.HELVETICA, 11f, 676f, "se pueda escribir comodamente sin saltos de linea en medio de las frases que")
                line(PDType1Font.HELVETICA, 11f, 662f, "acaban aqui.")
                line(PDType1Font.HELVETICA, 11f, 630f, "• Primer punto")
                line(PDType1Font.HELVETICA, 11f, 616f, "• Segundo punto")
            }
            d.save(pdf)
        }
        val out = java.io.ByteArrayOutputStream()
        val r = PdfToWord.convert(pdf, null, out, ocr = null)
        assertEquals(1, r.pages)
        val paras = WordSession.open(out.toByteArray().inputStream()).use { s -> s.read().blocks.filterIsInstance<WordBlock.Text>().flatMap { it.paragraphs } }.filter { it.text.isNotBlank() }
        val texts = paras.map { it.text }
        assertEquals(texts.toString(), "Informe de ventas", texts[0]); assertEquals("Title", paras[0].styleId)
        assertEquals("Resumen", texts[1]); assertTrue(paras[1].styleId.toString(), paras[1].headingLevel == 2)
        assertTrue(texts[2], texts[2].startsWith("Este parrafo") && texts[2].endsWith("acaban aqui."))
        assertEquals(listOf("Primer punto", "Segundo punto"), paras.filter { it.isList }.map { it.text })
        pdf.delete()
    }
}
