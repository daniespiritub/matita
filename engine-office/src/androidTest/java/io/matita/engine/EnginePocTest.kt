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

    /** Regression: adding a text box or a shape crashed on Android (POI positions them through java.awt). */
    @Test
    fun addTextBoxAndShape() {
        val bytes = SlidesSession.open(ByteArrayInputStream(asset("prueba.pptx"))).use { s ->
            val (sw, sh) = s.size
            val box = io.matita.engine.slides.Box(sw / 6, sh / 3, sw / 2, sh / 6)
            val tb = s.addTextBox(0, box, "Hola\nmundo")
            val shape = s.addShape(0, box.copy(y = sh / 2), "ellipse", 0x7FC4B8)
            assertTrue(tb != shape)
            s.setText(0, shape, "Dentro")
            ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        }
        SlidesSession.open(ByteArrayInputStream(bytes)).use { r ->
            val shapes = r.slide(0).shapes
            val t = shapes.single { it.paragraphs == listOf("Hola", "mundo") }
            assertEquals(io.matita.engine.slides.ShapeKind.TEXT, t.kind)
            val e = shapes.single { it.paragraphs == listOf("Dentro") }
            assertEquals("ellipse", e.geometry)
            assertEquals(0x7FC4B8, e.fill)
            assertTrue(shapes.map { it.id }.distinct().size == shapes.size) // ids stay unique
        }
    }

    /** Regression: dragging a shape that sits inside a (scaled) group made it jump elsewhere. */
    @Test
    fun moveShapeInsideGroup() {
        val src = ByteArrayOutputStream().also { out ->
            org.apache.poi.xslf.usermodel.XMLSlideShow().use { ppt ->
                val tree = ppt.createSlide().xmlObject.cSld.spTree
                val g = tree.addNewGrpSp()
                g.addNewNvGrpSpPr().apply { addNewCNvPr().apply { id = 10; name = "Group" }; addNewCNvGrpSpPr(); addNewNvPr() }
                // Outer box at (1 000 000, 1 000 000), 2 000 000 wide; children use a space half that size (scale ×2).
                g.addNewGrpSpPr().addNewXfrm().apply {
                    addNewOff().apply { x = 1_000_000; y = 1_000_000 }; addNewExt().apply { cx = 2_000_000; cy = 2_000_000 }
                    addNewChOff().apply { x = 0; y = 0 }; addNewChExt().apply { cx = 1_000_000; cy = 1_000_000 }
                }
                val sp = g.addNewSp()
                sp.addNewNvSpPr().apply { addNewCNvPr().apply { id = 11; name = "Child" }; addNewCNvSpPr(); addNewNvPr() }
                sp.addNewSpPr().addNewXfrm().apply { addNewOff().apply { x = 100_000; y = 100_000 }; addNewExt().apply { cx = 200_000; cy = 200_000 } }
                ppt.write(out)
            }
        }.toByteArray()
        SlidesSession.open(ByteArrayInputStream(src)).use { s ->
            val before = s.slide(0).shapes.single { it.id == 11 }.box!!
            assertEquals(io.matita.engine.slides.Box(1_200_000, 1_200_000, 400_000, 400_000), before) // mapped to the slide
            s.moveShape(0, 11, before.copy(x = before.x + 500_000))
            val after = s.slide(0).shapes.single { it.id == 11 }.box!!
            assertEquals(before.copy(x = before.x + 500_000), after) // moved exactly as far as the finger
        }
    }

    @Test
    fun csvParse() {
        val rows = SheetSession.parseCsv("a;\"b;c\";\"d\"\"e\"\n1;2;3\n", ';')
        assertEquals(listOf(listOf("a", "b;c", "d\"e"), listOf("1", "2", "3")), rows)
    }

    /** Pictures: insert, survive a save, show as object characters, and go away when deleted in the editor. */
    @Test
    fun docxPicturesAndTableRows() {
        val bmp = android.graphics.Bitmap.createBitmap(40, 20, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        val png = ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

        val s = WordSession.open(ByteArrayInputStream(asset("prueba.docx")))
        s.read()
        s.insertPicture(0, 0, png, true, 120.0, 60.0)
        val c = s.read()
        val withPic = c.blocks.filterIsInstance<WordBlock.Text>().first().paragraphs
        val picPara = withPic.first { it.text.contains(WordSession.PICTURE) }
        assertEquals(1, c.pictures[picPara.sourceIndex]?.size)

        // Add two rows to the first table, fill one cell of the new last row.
        val table = c.blocks.filterIsInstance<WordBlock.Table>().first()
        val rows0 = table.cells.size
        val cols = table.cells.last().size
        val cells = table.cells + listOf(List(cols) { "" }, List(cols) { if (it == 0) "Fila nueva" else "" })
        s.apply(c.copy(blocks = c.blocks.map { if (it === table) table.copy(cells = cells) else it }))
        val saved = ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        s.close()

        val r = WordSession.open(ByteArrayInputStream(saved))
        val rc = r.read()
        assertEquals(1, rc.pictures.values.sumOf { it.size })
        val rt = rc.blocks.filterIsInstance<WordBlock.Table>().first()
        assertEquals(rows0 + 2, rt.cells.size)
        assertEquals("Fila nueva", rt.cells.last()[0])
        assertEquals(table.cells[0][0], rt.cells[0][0])

        // Delete the picture and one of the new rows, as the editor would.
        val paras = rc.blocks.filterIsInstance<WordBlock.Text>().first().paragraphs.map {
            if (it.text.contains(WordSession.PICTURE)) it.copy(runs = it.runs.map { run -> run.copy(text = run.text.replace(WordSession.PICTURE.toString(), "")) }) else it
        }
        val first = rc.blocks.filterIsInstance<WordBlock.Text>().first()
        r.apply(rc.copy(blocks = rc.blocks.map { when { it === first -> WordBlock.Text(paras); it === rt -> rt.copy(cells = rt.cells.dropLast(1)); else -> it } }))
        val saved2 = ByteArrayOutputStream().also { r.save(it) }.toByteArray()
        r.close()
        export("imagenes-filas.docx", saved2)

        val r2 = WordSession.open(ByteArrayInputStream(saved2))
        val c2 = r2.read()
        assertTrue(c2.pictures.isEmpty())
        assertEquals(rows0 + 1, c2.blocks.filterIsInstance<WordBlock.Table>().first().cells.size)
        r2.close()
    }

    /** Regression: deleting the first of two pictures in a paragraph removed the second one. */
    @Test
    fun deletesTheRightPicture() {
        fun png(color: Int) = ByteArrayOutputStream().also {
            android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
                .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val red = png(android.graphics.Color.RED); val blue = png(android.graphics.Color.BLUE)
        val src = ByteArrayOutputStream().also { out ->
            org.apache.poi.xwpf.usermodel.XWPFDocument().use { d ->
                val p = d.createParagraph()
                p.createRun().setText("A")
                p.createRun().addPicture(ByteArrayInputStream(red), org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG, "r.png", 100000, 100000)
                p.createRun().setText("B")
                p.createRun().addPicture(ByteArrayInputStream(blue), org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG, "b.png", 100000, 100000)
                p.createRun().setText("C")
                d.write(out)
            }
        }.toByteArray()
        val pic = WordSession.PICTURE
        val edited = WordSession.open(ByteArrayInputStream(src)).use { s ->
            val c = s.read()
            val para = c.blocks.filterIsInstance<WordBlock.Text>().first().paragraphs.first()
            assertEquals("A${pic}B${pic}C", para.text)
            // The editor deletes the red picture and types after the blue one.
            val after = para.copy(runs = listOf(TextRun("AB$pic", RunStyle()), TextRun("C!", RunStyle())), pictureIds = listOf(WordSession.pictureId(blue)))
            s.apply(c.copy(blocks = listOf(WordBlock.Text(listOf(after)))))
            // A second save in the same session keeps working on the new state.
            s.apply(s.read())
            ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        }
        WordSession.open(ByteArrayInputStream(edited)).use { s ->
            val c = s.read()
            val para = c.blocks.filterIsInstance<WordBlock.Text>().first().paragraphs.first()
            assertEquals("AB${pic}C!", para.text)
            val kept = c.pictures.values.single()
            assertEquals(1, kept.size)
            assertTrue("the blue picture must remain", kept.single().contentEquals(blue))
        }
    }

    /** Lists that come from the paragraph style (Word's "List Bullet") are seen as lists and can be switched off and on. */
    @Test
    fun docxStyleLists() {
        val d = org.apache.poi.xwpf.usermodel.XWPFDocument()
        val styles = d.createStyles()
        val numbering = d.createNumbering()
        val abs = org.openxmlformats.schemas.wordprocessingml.x2006.main.CTAbstractNum.Factory.newInstance().apply {
            abstractNumId = java.math.BigInteger.ONE
            addNewLvl().apply { ilvl = java.math.BigInteger.ZERO; addNewNumFmt().`val` = org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat.BULLET; addNewLvlText().`val` = "•" }
        }
        val numId = numbering.addNum(numbering.addAbstractNum(org.apache.poi.xwpf.usermodel.XWPFAbstractNum(abs)))
        val st = org.openxmlformats.schemas.wordprocessingml.x2006.main.CTStyle.Factory.newInstance().apply {
            styleId = "ListBullet"; type = org.openxmlformats.schemas.wordprocessingml.x2006.main.STStyleType.PARAGRAPH
            addNewName().`val` = "List Bullet"
            addNewPPr().addNewNumPr().addNewNumId().`val` = numId
        }
        styles.addStyle(org.apache.poi.xwpf.usermodel.XWPFStyle(st))
        d.createParagraph().apply { style = "ListBullet"; createRun().setText("uno") }
        d.createParagraph().apply { style = "ListBullet"; createRun().setText("dos") }
        val bytes = ByteArrayOutputStream().also { d.write(it) }.toByteArray()

        fun paras(b: ByteArray) = WordSession.open(ByteArrayInputStream(b)).use { it.read().blocks.filterIsInstance<WordBlock.Text>().first().paragraphs }
        fun edit(b: ByteArray, f: (List<WordParagraph>) -> List<WordParagraph>): ByteArray = WordSession.open(ByteArrayInputStream(b)).use { s ->
            val c = s.read()
            s.apply(c.copy(blocks = c.blocks.map { if (it is WordBlock.Text) WordBlock.Text(f(it.paragraphs)) else it }))
            ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        }
        assertEquals(listOf(true, true), paras(bytes).map { it.isList })
        val off = edit(bytes) { ps -> ps.mapIndexed { i, p -> if (i == 0) p.copy(isList = false) else p } }
        assertEquals(listOf(false, true), paras(off).map { it.isList })
        assertEquals(listOf("ListBullet", "ListBullet"), paras(off).map { it.styleId })
        val on = edit(off) { ps -> ps.map { it.copy(isList = true) } }
        assertEquals(listOf(true, true), paras(on).map { it.isList })
    }
}
