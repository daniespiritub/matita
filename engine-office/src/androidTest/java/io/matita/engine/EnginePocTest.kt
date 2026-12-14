// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.matita.engine.sheet.SheetSession
import io.matita.engine.slides.SlidesSession
import io.matita.engine.word.RunStyle
import io.matita.engine.word.TextRun
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordParagraph
import io.matita.engine.word.WordSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Phase-1 proof of concept, run on a real device: open real DOCX/XLSX/PPTX
 * files, modify them, save, reopen, and check both the edit and that the
 * untouched content survived.
 */
@RunWith(AndroidJUnit4::class)
class EnginePocTest {
    private fun asset(name: String) =
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).readBytes()

    /** Keeps the saved file on the device so it can be checked with other software (adb pull). */
    private fun export(name: String, bytes: ByteArray) {
        val dir = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "poc")
        dir.mkdirs()
        java.io.File(dir, name).writeBytes(bytes)
    }

    private fun zipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val out = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) { val e = z.nextEntry ?: break; out[e.name] = z.readBytes() }
        }
        return out
    }

    @Test
    fun docxRoundTrip() {
        val original = asset("prueba.docx")
        val s = WordSession.open(ByteArrayInputStream(original))
        val c = s.read()
        val text = c.blocks.filterIsInstance<WordBlock.Text>()
        assertTrue(text.first().paragraphs.any { it.text == "Informe de prueba" && it.headingLevel == 1 })
        val p1 = text.first().paragraphs[1]
        assertTrue(p1.runs.first().style.bold)
        assertEquals("Encabezado de prueba", c.header)

        // Edit paragraph 2, insert a new paragraph after it, edit a table cell and the header.
        val paras = text.first().paragraphs.toMutableList()
        val centered = paras[2]
        paras[2] = centered.copy(runs = listOf(TextRun("Párrafo editado en Android", RunStyle(italic = true))))
        paras.add(3, WordParagraph(-1, listOf(TextRun("Nuevo párrafo", RunStyle(bold = true, color = 0x0055AA)))))
        val table = c.blocks.filterIsInstance<WordBlock.Table>().first()
        val cells = table.cells.map { it.toMutableList() }.toMutableList()
        cells[0][0] = "Celda editada"
        val newBlocks = c.blocks.map {
            when (it) {
                is WordBlock.Text -> if (it === text.first()) WordBlock.Text(paras) else it
                is WordBlock.Table -> if (it === table) table.copy(cells = cells) else it
                else -> it
            }
        }
        val warnings = s.apply(c.copy(blocks = newBlocks, header = "Encabezado nuevo", hasPageNumbers = true))
        assertTrue(warnings.isEmpty())
        val saved = ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        s.close()
        export("editado.docx", saved)

        val r = WordSession.open(ByteArrayInputStream(saved))
        val c2 = r.read()
        val t2 = c2.blocks.filterIsInstance<WordBlock.Text>().first().paragraphs
        assertEquals("Párrafo editado en Android", t2[2].text)
        assertTrue(t2[2].runs.first().style.italic)
        assertEquals(io.matita.engine.word.Align.CENTER, t2[2].align) // paragraph props kept
        assertEquals("Nuevo párrafo", t2[3].text)
        assertEquals(0x0055AA, t2[3].runs.first().style.color)
        assertEquals(paras[1].runs, t2[1].runs) // untouched paragraph identical
        assertEquals("Celda editada", c2.blocks.filterIsInstance<WordBlock.Table>().first().cells[0][0])
        assertEquals("Encabezado nuevo", c2.header)
        assertTrue(c2.hasPageNumbers)
        // Every package part of the original is still present.
        assertTrue(zipEntries(saved).keys.containsAll(zipEntries(original).keys))
        r.close()
    }

    @Test
    fun newDocx() {
        val s = WordSession.createNew()
        val c = s.read()
        val block = WordBlock.Text(listOf(
            WordParagraph(-1, listOf(TextRun("Título")), styleId = "Heading1"),
            WordParagraph(-1, listOf(TextRun("Lista")), isList = true),
        ))
        s.apply(c.copy(blocks = listOf(block)))
        val bytes = ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        val c2 = WordSession.open(ByteArrayInputStream(bytes)).read()
        val p = c2.blocks.filterIsInstance<WordBlock.Text>().first().paragraphs
        assertEquals(1, p[0].headingLevel)
        assertTrue(p[1].isList)
    }

    @Test
    fun xlsxRoundTrip() {
        val s = SheetSession.open(ByteArrayInputStream(asset("prueba.xlsx")), Locale.US)
        assertEquals(listOf("Datos", "Resumen"), s.sheetNames)
        // openpyxl stores no cached results: these come from POI's evaluator.
        assertEquals("13.95", s.cell(0, 4, 3).display.replace(",", "."))
        assertEquals("27.9", s.cell(1, 0, 0).display.replace(",", "."))
        assertEquals("alto", s.cell(1, 1, 0).display)
        s.setCell(0, 1, 1, "20") // Lápiz quantity 10 -> 20
        assertEquals("18.95", s.cell(0, 4, 3).display.replace(",", "."))
        s.setCell(0, 5, 3, "=AVERAGE(D2:D4)")
        s.format(0, SheetSession.parseRange("A6:D6"), io.matita.engine.sheet.CellFormat(bold = true, fill = 0xFFEE88))
        val bytes = ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        s.close()
        export("editado.xlsx", bytes)
        val r = SheetSession.open(ByteArrayInputStream(bytes), Locale.US)
        assertEquals("=SUM(D2:D4)", r.cell(0, 4, 3).input)
        assertEquals("=AVERAGE(D2:D4)", r.cell(0, 5, 3).input)
        assertEquals(6.3167, r.numbers(0, SheetSession.parseRange("D6"))[0][0]!!, 0.001)
        assertTrue(r.cell(0, 5, 3).bold)
        assertEquals(0xFFEE88, r.cell(0, 5, 3).fill)
        assertEquals("37.9", r.cell(1, 0, 0).display.replace(",", "."))
        r.close()
    }

    @Test
    fun pptxRoundTrip() {
        val s = SlidesSession.open(ByteArrayInputStream(asset("prueba.pptx")))
        assertEquals(2, s.slideCount)
        val v = s.slide(0)
        val title = v.shapes.first { it.isTitle }
        assertEquals("Presentación de prueba", title.paragraphs.joinToString("\n"))
        assertTrue("title must have an inherited position", title.box != null)
        val body = s.slide(1).shapes.first { it.paragraphs == listOf("Punto uno", "Punto dos") }
        s.setText(1, body.id, "Punto uno editado\nPunto dos\nPunto tres")
        val added = s.addSlide(io.matita.engine.slides.NewSlideLayout.TITLE_AND_CONTENT)
        s.setBackground(added, 0x223344)
        s.moveSlide(added, 0)
        val bytes = ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        s.close()
        export("editado.pptx", bytes)
        val r = SlidesSession.open(ByteArrayInputStream(bytes))
        assertEquals(3, r.slideCount)
        assertEquals(0x223344, r.slide(0).background)
        assertTrue(r.slide(0).shapes.all { sh -> sh.paragraphs.all { it.isEmpty() } })
        assertTrue(r.slide(2).shapes.any { it.paragraphs == listOf("Punto uno editado", "Punto dos", "Punto tres") })
        assertTrue(r.slide(2).shapes.any { it.paragraphs == listOf("Forma") })
        r.close()
    }

    @Test
    fun csvParse() {
        val rows = SheetSession.parseCsv("a;\"b;c\";\"d\"\"e\"\n1;2;3\n", ';')
        assertEquals(listOf(listOf("a", "b;c", "d\"e"), listOf("1", "2", "3")), rows)
    }
}
