// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine

import io.matita.engine.convert.OdpReader
import io.matita.engine.convert.OdsReader
import io.matita.engine.convert.OdtReader
import io.matita.engine.convert.PptReader
import io.matita.engine.convert.RtfReader
import io.matita.engine.sheet.SheetSession
import io.matita.engine.slides.SlidesSession
import io.matita.engine.word.Align
import io.matita.engine.word.ListKind
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ImportsTest {
    private val ns = """xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0" xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0" xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0" xmlns:fo="urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0" xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0" xmlns:svg="urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0" xmlns:presentation="urn:oasis:names:tc:opendocument:xmlns:presentation:1.0" xmlns:xlink="http://www.w3.org/1999/xlink""""

    private fun zip(vararg files: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { b ->
        ZipOutputStream(b).use { z -> files.forEach { (n, c) -> z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    /** An OpenDocument text keeps its headings, bold, colour, alignment, lists and table as a Word file. */
    @Test fun odtBecomesWord() {
        val content = """<?xml version="1.0" encoding="UTF-8"?><office:document-content $ns>
            <office:automatic-styles>
              <style:style style:name="T1" style:family="text"><style:text-properties fo:font-weight="bold" fo:color="#c00000"/></style:style>
              <style:style style:name="P1" style:family="paragraph"><style:paragraph-properties fo:text-align="center"/></style:style>
              <text:list-style style:name="L1"><text:list-level-style-number text:level="1"/></text:list-style>
            </office:automatic-styles>
            <office:body><office:text>
              <text:h text:outline-level="1">Informe anual</text:h>
              <text:p text:style-name="P1">Texto <text:span text:style-name="T1">importante</text:span> centrado.</text:p>
              <text:list text:style-name="L1"><text:list-item><text:p>Uno</text:p></text:list-item><text:list-item><text:p>Dos</text:p></text:list-item></text:list>
              <table:table><table:table-row><table:table-cell><text:p>A</text:p></table:table-cell><table:table-cell><text:p>B</text:p></table:table-cell></table:table-row></table:table>
            </office:text></office:body></office:document-content>"""
        val d = OdtReader.read(zip("mimetype" to "application/vnd.oasis.opendocument.text", "content.xml" to content).inputStream())
        WordSession.fromImport(d).use { s ->
            val c = s.read()
            val paras = c.blocks.filterIsInstance<WordBlock.Text>().flatMap { it.paragraphs }.filter { it.text.isNotBlank() }
            assertEquals("Informe anual", paras[0].text); assertEquals(1, paras[0].headingLevel)
            val p1 = paras.first { it.text.startsWith("Texto") }
            assertEquals(Align.CENTER, p1.align)
            val bold = p1.runs.first { it.text == "importante" }
            assertTrue(bold.style.bold); assertEquals(0xC00000, bold.style.color)
            val items = paras.filter { it.isList }
            assertEquals(listOf("Uno", "Dos"), items.map { it.text }); assertEquals(ListKind.DECIMAL, items[0].listKind)
            val t = c.blocks.filterIsInstance<WordBlock.Table>().single()
            assertEquals(listOf(listOf("A", "B")), t.cells)
        }
    }

    /** RTF: paragraphs, bold, italics, colour, size, alignment and accented letters. */
    @Test fun rtfBecomesWord() {
        val rtf = """{\rtf1\ansi\ansicpg1252{\fonttbl{\f0 Arial;}}{\colortbl;\red0\green0\blue255;}
            \pard\qc\b\fs32 T\'edtulo\b0\par
            \pard Normal {\i cursiva} y {\cf1 azul}.\par
""" + "Unicode \\u8364? fin.\\par}"
        val d = RtfReader.read(rtf.byteInputStream(Charsets.ISO_8859_1))
        WordSession.fromImport(d).use { s ->
            val paras = s.read().blocks.filterIsInstance<WordBlock.Text>().flatMap { it.paragraphs }.filter { it.text.isNotBlank() }
            assertEquals("Título", paras[0].text.trim()); assertEquals(Align.CENTER, paras[0].align)
            assertTrue(paras[0].runs.first().style.bold); assertEquals(16f, paras[0].runs.first().style.sizePt)
            assertTrue(paras[1].runs.first { it.text.contains("cursiva") }.style.italic)
            assertEquals(0x0000FF, paras[1].runs.first { it.text.contains("azul") }.style.color)
            assertTrue(paras[2].text, paras[2].text.contains("€ fin"))
        }
    }

    /** An OpenDocument spreadsheet: sheets, numbers, text, repeated cells and formulas in Excel form. */
    @Test fun odsBecomesExcel() {
        val content = """<?xml version="1.0" encoding="UTF-8"?><office:document-content $ns><office:body><office:spreadsheet>
            <table:table table:name="Ventas">
              <table:table-row><table:table-cell office:value-type="string"><text:p>Mes</text:p></table:table-cell><table:table-cell office:value-type="string"><text:p>Importe</text:p></table:table-cell></table:table-row>
              <table:table-row><table:table-cell office:value-type="string"><text:p>Enero</text:p></table:table-cell><table:table-cell office:value-type="float" office:value="100"/></table:table-row>
              <table:table-row><table:table-cell office:value-type="string"><text:p>Febrero</text:p></table:table-cell><table:table-cell office:value-type="float" office:value="250.5"/></table:table-row>
              <table:table-row><table:table-cell office:value-type="string"><text:p>Total</text:p></table:table-cell><table:table-cell table:formula="of:=SUM([.B2:.B3])" office:value-type="float" office:value="350.5"/></table:table-row>
              <table:table-row table:number-rows-repeated="1048570"><table:table-cell table:number-columns-repeated="1024"/></table:table-row>
            </table:table></office:spreadsheet></office:body></office:document-content>"""
        SheetSession.importOds(zip("content.xml" to content).inputStream(), Locale.UK).use { s ->
            assertEquals(listOf("Ventas"), s.sheetNames)
            assertEquals("Enero", s.cell(0, 1, 0).display)
            assertEquals("=SUM(B2:B3)", s.cell(0, 3, 1).input)
            assertTrue(s.cell(0, 3, 1).display, s.cell(0, 3, 1).display.startsWith("350.5"))
            assertEquals(4, s.usedSize(0).first)
        }
        assertEquals("IF(A1>0,'Hoja 2'!B2,\"a;b\")", OdsReader.excelFormula("of:=IF([.A1]>0;['Hoja 2'.B2];\"a;b\")"))
    }

    /** An OpenDocument presentation: one slide per page with its texts where they were. */
    @Test fun odpBecomesPowerPoint() {
        val content = """<?xml version="1.0" encoding="UTF-8"?><office:document-content $ns><office:body><office:presentation>
            <draw:page draw:name="1"><draw:frame presentation:class="title" svg:x="2cm" svg:y="1cm" svg:width="24cm" svg:height="3cm"><draw:text-box><text:p>Bienvenidos</text:p></draw:text-box></draw:frame>
              <draw:frame svg:x="2cm" svg:y="5cm" svg:width="24cm" svg:height="8cm"><draw:text-box><text:p>Punto uno</text:p><text:p>Punto dos</text:p></draw:text-box></draw:frame></draw:page>
            <draw:page draw:name="2"><draw:frame svg:x="2cm" svg:y="2cm" svg:width="20cm" svg:height="4cm"><draw:text-box><text:p>Gracias</text:p></draw:text-box></draw:frame></draw:page>
            </office:presentation></office:body></office:document-content>"""
        val (size, slides) = OdpReader.read(zip("content.xml" to content).inputStream())
        SlidesSession.fromImport(size, slides).use { s ->
            assertEquals(2, s.slideCount)
            val texts = s.slide(0).shapes.flatMap { it.paragraphs }
            assertTrue(texts.toString(), texts.contains("Bienvenidos") && texts.contains("Punto dos"))
            assertTrue(s.slide(1).shapes.flatMap { it.paragraphs }.contains("Gracias"))
        }
    }

    /** Old PowerPoint (.ppt): slides and their texts come across. */
    @Test fun pptBecomesPowerPoint() {
        val ppt = ByteArrayOutputStream().also { b ->
            org.apache.poi.hslf.usermodel.HSLFSlideShow().use { ss ->
                val sl = ss.createSlide()
                sl.createTextBox().apply { text = "Diapositiva antigua" }
                sl.createTextBox().apply { text = "Con dos cuadros" }
                ss.write(b)
            }
        }.toByteArray()
        val (size, slides) = PptReader.read(ppt.inputStream())
        SlidesSession.fromImport(size, slides).use { s ->
            assertEquals(1, s.slideCount)
            val texts = s.slide(0).shapes.flatMap { it.paragraphs }
            assertTrue(texts.toString(), texts.contains("Diapositiva antigua") && texts.contains("Con dos cuadros"))
            val boxes = s.slide(0).shapes.filter { it.paragraphs.isNotEmpty() }.mapNotNull { it.box?.y }
            assertTrue("in order, apart: $boxes", boxes.sorted() == boxes.sorted().distinct())
        }
    }

    /** Saved as LibreOffice's formats and read back: the same text, look, lists, table and formulas. */
    @Test fun roundTripThroughOpenDocument() {
        val s = WordSession.createNew(); val c = s.read()
        s.apply(c.copy(blocks = listOf(WordBlock.Text(listOf(
            io.matita.engine.word.WordParagraph(-1, listOf(io.matita.engine.word.TextRun("Plan")), styleId = "Heading1", headingLevel = 1),
            io.matita.engine.word.WordParagraph(-1, listOf(io.matita.engine.word.TextRun("Muy "), io.matita.engine.word.TextRun("claro", io.matita.engine.word.RunStyle(bold = true, color = 0x1155CC))), Align.CENTER),
            io.matita.engine.word.WordParagraph(-1, listOf(io.matita.engine.word.TextRun("Paso uno")), isList = true, listKind = ListKind.DECIMAL, listId = -1),
            io.matita.engine.word.WordParagraph(-1, listOf(io.matita.engine.word.TextRun("Paso dos")), isList = true, listKind = ListKind.DECIMAL, listId = -1),
        )))))
        val odt = ByteArrayOutputStream().also { io.matita.engine.convert.OdfWriters.writeOdt(s.read(), it) }.toByteArray()
        WordSession.fromImport(OdtReader.read(odt.inputStream())).use { back ->
            val ps = back.read().blocks.filterIsInstance<WordBlock.Text>().flatMap { it.paragraphs }.filter { it.text.isNotBlank() }
            assertEquals("Plan", ps[0].text); assertEquals(1, ps[0].headingLevel)
            assertEquals(Align.CENTER, ps[1].align)
            val r = ps[1].runs.first { it.text == "claro" }; assertTrue(r.style.bold); assertEquals(0x1155CC, r.style.color)
            assertEquals(listOf("Paso uno", "Paso dos"), ps.filter { it.isList }.map { it.text })
        }
        val sheet = SheetSession.createNew("Datos", Locale.UK)
        sheet.workbook.getSheetAt(0).apply {
            createRow(0).apply { createCell(0).setCellValue("A"); createCell(1).setCellValue(2.0) }
            createRow(1).apply { createCell(0).setCellValue("B"); createCell(1).setCellValue(3.0) }
            createRow(2).apply { createCell(0).setCellValue("Total"); createCell(1).cellFormula = "SUM(B1:B2)" }
        }
        val ods = ByteArrayOutputStream().also { io.matita.engine.convert.OdfWriters.writeOds(sheet, it) }.toByteArray()
        SheetSession.importOds(ods.inputStream(), Locale.UK).use { back ->
            assertEquals("=SUM(B1:B2)", back.cell(0, 2, 1).input)
            assertEquals("5", back.cell(0, 2, 1).display)
        }
        assertEquals("of:=IF([.A1]>0;['Hoja 2'.B2];\"a,b\")", io.matita.engine.convert.OdfWriters.odfFormula("=IF(A1>0,'Hoja 2'!B2,\"a,b\")"))
    }
}
