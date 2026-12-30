// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine

import io.matita.engine.word.NewPicture
import io.matita.engine.word.RunStyle
import io.matita.engine.word.TextRun
import io.matita.engine.word.VertAlign
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordContent
import io.matita.engine.word.WordParagraph
import io.matita.engine.word.WordSession
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFHyperlinkRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Editing a paragraph keeps what the editor does not show: each run's format, marks, links. */
class WordFidelityTest {

    private fun bytes(build: (XWPFDocument) -> Unit): ByteArray = XWPFDocument().use { d ->
        build(d); ByteArrayOutputStream().also { d.write(it) }.toByteArray()
    }

    private fun session(b: ByteArray) = WordSession.open(ByteArrayInputStream(b))

    private fun saved(s: WordSession): XWPFDocument = XWPFDocument(ByteArrayInputStream(ByteArrayOutputStream().also { s.save(it) }.toByteArray()))

    /** Replaces the text of paragraph [i] of the first text block the way the editor would. */
    private fun edit(c: WordContent, f: (List<WordParagraph>) -> List<WordParagraph>): WordContent {
        val b = c.blocks.first() as WordBlock.Text
        return c.copy(blocks = listOf(WordBlock.Text(f(b.paragraphs))) + c.blocks.drop(1))
    }

    /** Style colours and paragraph spacing are read from the document (shown in the editor as in Word). */
    @Test fun styleColourAndSpacing() {
        val f = java.io.File("../testdata/fixtures/prueba.docx")
        WordSession.open(f.inputStream()).use { s ->
            val paras = s.read().blocks.filterIsInstance<WordBlock.Text>().flatMap { it.paragraphs }
            val title = paras.first { it.headingLevel == 1 }
            assertEquals(0x365F91, title.styleColor)
            assertEquals(24f, title.spaceBeforePt)
            assertEquals(0f, title.spaceAfterPt)
        }
    }

    /** A long, very repetitive document (like a generated report) compresses more than 100:1 and must still open. */
    @Test fun repetitiveLongDocumentOpens() {
        val out = ByteArrayOutputStream()
        XWPFDocument().use { d -> repeat(20000) { d.createParagraph().createRun().setText("Linea repetida del informe generado automaticamente.") }; d.write(out) }
        val bytes = out.toByteArray()
        // How much document.xml shrinks in the zip (what POI's guard looks at).
        val ratio = java.util.zip.ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            generateSequence { z.nextEntry }.first { it.name == "word/document.xml" }
            val raw = z.readBytes().size
            raw
        }.let { raw -> java.util.zip.ZipFile(java.io.File.createTempFile("rep", ".docx").apply { writeBytes(bytes); deleteOnExit() }).use { zf -> zf.getEntry("word/document.xml").compressedSize.toDouble() / raw } }
        assertTrue("the test file must be past POI's default 1% ratio ($ratio)", ratio < 0.01)
        WordSession.open(ByteArrayInputStream(bytes)).use { s -> assertEquals(20000, (s.read().blocks.first() as WordBlock.Text).paragraphs.size) }
    }

    @Test fun typingKeepsEachRunsOwnFormatAndMarks() {
        val src = bytes { d ->
            val p = d.createParagraph()
            p.createRun().apply { setText("1"); setVerticalAlignment("superscript") }
            p.createRun().setText("er puesto en la carrera")
            d.createFootnotes()
            val fn = d.createFootnote(); fn.createParagraph().createRun().setText("Nota")
            p.addFootnoteReference(fn)
            p.createRun().setText(" y ")
            p.createHyperlinkRun("https://example.org/").setText("el enlace")
            p.createRun().setText(".")
        }
        session(src).use { s ->
            val c = s.read()
            // The editor model: superscript is now visible to the editor, links too.
            val runs = (c.blocks.first() as WordBlock.Text).paragraphs.first().runs
            assertEquals(VertAlign.SUPER, runs.first().style.vertAlign)
            assertEquals("https://example.org/", runs.first { it.text == "el enlace" }.style.link)
            // Type a letter in the second word (as the editor sends it back: the paragraph's runs).
            s.apply(edit(c) { ps -> ps.map { p -> p.copy(runs = p.runs.map { r -> if (r.text.startsWith("er puesto")) r.copy(text = r.text.replace("carrera", "carreras")) else r }) } })
            saved(s).use { d ->
                val p = d.paragraphs.first()
                // Reading and saving never leaves invalid empty properties behind (Word would call the file damaged).
                assertTrue("no empty vertAlign", !d.document.xmlText().contains(Regex("""<w:vertAlign\s*/>""")))
                assertEquals("superscript", p.runs.first().ctr.rPr.getVertAlignArray(0).`val`.toString())
                // Only the "1" is raised: the edit did not spread it over the paragraph.
                assertTrue(p.runs.drop(1).none { r -> r.ctr.rPr?.vertAlignList?.any { it.`val`?.toString() == "superscript" } == true && r.text().isNotEmpty() })
                assertTrue(p.text.startsWith("1er puesto en la carreras"))
                // The footnote mark stays right after the edited word, the link keeps its address.
                val xml = p.ctp.xmlText()
                assertTrue("footnote kept: " + xml, xml.indexOf("footnoteReference") in xml.indexOf("carreras")..xml.indexOf(" y "))
                val link = p.runs.filterIsInstance<XWPFHyperlinkRun>().single()
                assertEquals("el enlace", link.text())
                assertEquals("https://example.org/", link.getHyperlink(d).url)
            }
        }
    }

    @Test fun formatInsideARunSplitsOnlyThere() {
        val src = bytes { d -> d.createParagraph().createRun().apply { setText("H2O es agua"); fontFamily = "Georgia" } }
        session(src).use { s ->
            val c = s.read()
            s.apply(edit(c) { ps ->
                val st = ps.first().runs.first().style
                listOf(ps.first().copy(runs = listOf(TextRun("H", st), TextRun("2", st.copy(vertAlign = VertAlign.SUB)), TextRun("O es agua", st))))
            })
            saved(s).use { d ->
                val runs = d.paragraphs.first().runs.filter { it.text().isNotEmpty() }
                assertEquals(listOf("H", "2", "O es agua"), runs.map { it.text() })
                assertEquals("subscript", runs[1].ctr.rPr.getVertAlignArray(0).`val`.toString())
                // The new runs keep the original run's own properties.
                assertTrue(runs.all { it.fontFamily == "Georgia" })
            }
        }
    }

    @Test fun linksPageBreaksAndNewPictures() {
        val src = bytes { d -> d.createParagraph().createRun().setText("Visita la web del proyecto") }
        session(src).use { s ->
            val c = s.read()
            val png = TINY_PNG
            val id = WordSession.pictureId(png)
            s.apply(edit(c) { ps ->
                val st = ps.first().runs.first().style
                listOf(
                    ps.first().copy(runs = listOf(TextRun("Visita ", st), TextRun("la web", st.copy(link = "https://matita.example/")), TextRun(" del proyecto", st))),
                    WordParagraph(-1, listOf(TextRun("${WordSession.PAGE_BREAK}Segunda página"))),
                    WordParagraph(-1, listOf(TextRun(WordSession.PICTURE.toString())), pictureIds = listOf(id)),
                )
            }.copy(newPictures = mapOf(id to NewPicture(png, true, 20.0, 20.0))))
            saved(s).use { d ->
                val link = d.paragraphs[0].runs.filterIsInstance<XWPFHyperlinkRun>().single()
                assertEquals("la web", link.text()); assertEquals("https://matita.example/", link.getHyperlink(d).url)
                assertTrue(d.paragraphs[1].ctp.xmlText().contains("type=\"page\""))
                assertEquals(1, d.allPictures.size)
            }
            // And read back the same way.
            val again = s.read()
            val paras = (again.blocks.first() as WordBlock.Text).paragraphs
            assertEquals(WordSession.PAGE_BREAK, paras[1].text.first())
            assertEquals("https://matita.example/", paras[0].runs.first { it.text == "la web" }.style.link)
        }
    }

    @Test fun headerEditKeepsItsLogo() {
        val png = TINY_PNG
        val src = bytes { d ->
            d.createParagraph().createRun().setText("Cuerpo")
            val h = d.createHeaderFooterPolicy().createHeader(org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy.DEFAULT)
            val p = h.paragraphs.firstOrNull() ?: h.createParagraph()
            p.createRun().addPicture(ByteArrayInputStream(png), org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG, "logo.png", 9525 * 20, 9525 * 20)
            p.createRun().setText("Empresa S.A.")
        }
        session(src).use { s ->
            val c = s.read()
            assertEquals("Empresa S.A.", c.header)
            s.apply(c.copy(header = "Empresa S.L."))
            saved(s).use { d ->
                val h = d.headerFooterPolicy.defaultHeader
                assertEquals(1, h.allPictures.size)
                assertTrue(h.text.contains("Empresa S.L."))
            }
        }
    }

    @Test fun deletedTextBetweenRunsKeepsTheRest() {
        val src = bytes { d ->
            val p = d.createParagraph()
            p.createRun().apply { setText("Negrita "); isBold = true }
            p.createRun().apply { setText("normal "); }
            p.createRun().apply { setText("cursiva"); isItalic = true }
        }
        session(src).use { s ->
            val c = s.read()
            // Delete "normal " entirely.
            s.apply(edit(c) { ps -> listOf(ps.first().copy(runs = ps.first().runs.filterNot { it.text == "normal " })) })
            saved(s).use { d ->
                val runs = d.paragraphs.first().runs.filter { it.text().isNotEmpty() }
                assertEquals(listOf("Negrita ", "cursiva"), runs.map { it.text() })
                assertTrue(runs[0].isBold && !runs[0].isItalic)
                assertTrue(runs[1].isItalic && !runs[1].isBold)
            }
        }
    }

    @Test fun numberedListsLevelsIndentSpacingMargins() {
        val src = bytes { d -> listOf("Uno", "Dos", "Dos punto uno", "Texto", "Otra lista").forEach { d.createParagraph().createRun().setText(it) } }
        session(src).use { s ->
            val c = s.read()
            s.apply(edit(c) { ps -> ps.mapIndexed { i, p -> when (i) {
                0, 1 -> p.copy(isList = true, listKind = io.matita.engine.word.ListKind.DECIMAL, listId = -1)
                2 -> p.copy(isList = true, listKind = io.matita.engine.word.ListKind.DECIMAL, listId = -1, listLevel = 1)
                3 -> p.copy(indentTwips = 1440, lineSpacing = 1.5f)
                else -> p.copy(isList = true, listKind = io.matita.engine.word.ListKind.DECIMAL, listId = -2)
            } } }.copy(margins = intArrayOf(720, 720, 720, 720)))
            val again = (s.read().blocks.first() as WordBlock.Text).paragraphs
            assertEquals(listOf(io.matita.engine.word.ListKind.DECIMAL, io.matita.engine.word.ListKind.DECIMAL, io.matita.engine.word.ListKind.LOWER_LETTER, null, io.matita.engine.word.ListKind.DECIMAL),
                again.map { it.listKind })
            assertEquals(listOf(0, 0, 1, 0, 0), again.map { it.listLevel })
            // One list for the first three items, another one (starting at 1 again) for the last.
            assertEquals(again[0].listId, again[2].listId)
            assertTrue(again[0].listId != again[4].listId)
            assertEquals(1440, again[3].indentTwips)
            assertEquals(1.5f, again[3].lineSpacing)
            assertTrue(s.read().margins!!.contentEquals(intArrayOf(720, 720, 720, 720)))
            saved(s).use { d -> assertTrue(!d.document.xmlText().contains(Regex("""<w:vertAlign\s*/>"""))) }
        }
    }

    @Test fun tableRowsColumnsAnywhereInsertAndDelete() {
        val src = bytes { d ->
            d.createParagraph().createRun().setText("Antes")
            val t = d.createTable(2, 2)
            t.getRow(0).getCell(0).text = "A1"; t.getRow(0).getCell(1).text = "B1"
            t.getRow(1).getCell(0).text = "A2"; t.getRow(1).getCell(1).text = "B2"
            t.getRow(0).getCell(0).color = "FFC000" // a shaded cell: its look must travel with it
            d.createParagraph().createRun().setText("Después")
        }
        session(src).use { s ->
            val c = s.read()
            val tb = c.blocks.filterIsInstance<WordBlock.Table>().single()
            // Rows: second, a new one, first. Columns: first, a new one, second.
            val cells = listOf(listOf("A2", "", "B2"), listOf("nuevo", "", ""), listOf("A1", "", "B1"))
            s.apply(c.copy(blocks = c.blocks.map { if (it is WordBlock.Table) tb.copy(cells = cells, rowOrigins = listOf(1, -1, 0), colOrigins = listOf(0, -1, 1)) else it }))
            saved(s).use { d ->
                val t = d.tables.single()
                assertEquals(listOf(listOf("A2", "", "B2"), listOf("nuevo", "", ""), listOf("A1", "", "B1")), t.rows.map { r -> r.tableCells.map { it.text } })
                assertEquals("FFC000", t.getRow(2).getCell(0).color)
                assertEquals(3, t.ctTbl.tblGrid.sizeOfGridColArray())
            }
            // A new table after the first paragraph, then the old one deleted.
            s.insertTable(0, 0, 2, 3)
            val again = s.read()
            assertEquals(2, again.blocks.count { it is WordBlock.Table })
            val first = again.blocks.filterIsInstance<WordBlock.Table>().first()
            assertEquals(2, first.cells.size); assertEquals(3, first.cells[0].size)
            var seen = 0
            s.apply(again.copy(blocks = again.blocks.map { if (it is WordBlock.Table && seen++ == 1) it.copy(deleted = true) else it }))
            saved(s).use { d -> assertEquals(1, d.tables.size); assertEquals(3, d.tables[0].getRow(0).tableCells.size) }
        }
    }

    companion object {
        /** A 1×1 PNG. */
        val TINY_PNG: ByteArray = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFBQIAX8jx0gAAAABJRU5ErkJggg==")
    }

    /** Table of contents: Word's own form (field in a content control), entries linking to bookmarks on the headings. */
    @Test fun insertedTableOfContents() {
        val s = WordSession.createNew()
        val c = s.read()
        fun p(text: String, style: String?, level: Int) = WordParagraph(-1, listOf(TextRun(text)), styleId = style, headingLevel = level)
        s.apply(c.copy(blocks = listOf(WordBlock.Text(listOf(
            p("Introducción breve", null, 0), p("Capítulo uno", "Heading1", 1), p("Texto del capítulo.", null, 0),
            p("Parte A", "Heading2", 2), p("Más texto.", null, 0), p("Capítulo dos", "Heading1", 1),
        )))))
        s.read()
        val t = s.insertToc(0, 0, "Índice")!!
        val r = t.read()
        val toc = r.blocks.filterIsInstance<WordBlock.Opaque>().single()
        assertTrue(toc.toString(), toc.isToc)
        assertTrue(toc.text, toc.text.contains("Capítulo uno") && toc.text.contains("Parte A") && toc.text.contains("Capítulo dos"))
        // Read back line by line, with its title and levels (no page numbers until Word fills them in).
        assertEquals("Índice", toc.tocTitle)
        assertEquals(listOf(WordBlock.TocEntry(1, "Capítulo uno", null), WordBlock.TocEntry(2, "Parte A", null), WordBlock.TocEntry(1, "Capítulo dos", null)), toc.tocEntries)
        // Right after the first paragraph, before the first heading.
        val first = r.blocks.first() as WordBlock.Text
        assertEquals(listOf("Introducción breve"), first.paragraphs.map { it.text })
        val d = saved(t)
        val xml = d.document.xmlText()
        assertTrue(xml.contains("TOC \\o"))
        assertEquals(3, Regex("w:anchor=\"(_Toc\\d+)\"").findAll(xml).count())
        Regex("w:anchor=\"(_Toc\\d+)\"").findAll(xml).forEach { m -> assertTrue(xml.contains("w:name=\"" + m.groupValues[1] + "\"")) }
        assertTrue(d.settings.ctSettings.isSetUpdateFields)
        // Nothing to list: no table of contents.
        assertEquals(null, WordSession.createNew().also { it.read() }.insertToc(0, 0, "Índice"))
    }

    /** Columns: set on the section as Word does, read back, and taken away again. */
    @Test fun textColumns() {
        val s = WordSession.createNew()
        val c = s.read()
        assertEquals(1, c.columns)
        s.apply(c.copy(columns = 2))
        val d = saved(s)
        assertEquals("2", d.document.body.sectPr.cols.num.toString())
        val r = session(ByteArrayOutputStream().also { d.write(it) }.toByteArray())
        val c2 = r.read()
        assertEquals(2, c2.columns)
        assertEquals(720, c2.columnGapTwips)
        r.apply(c2.copy(columns = 1))
        assertEquals(false, saved(r).document.body.sectPr.isSetCols)
    }

    private fun paraXml(inner: String) = org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP.Factory.parse(
        "<w:p xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" + inner + "</w:p>",
        org.apache.xmlbeans.XmlOptions().setLoadReplaceDocumentElement(null))

    /** Comments: one on a word lands exactly on it, is listed with its text, and goes away again. */
    @Test fun commentOnAWord() {
        val s = session(bytes { d -> d.createParagraph().createRun().setText("Hola mundo bonito.") })
        s.read()
        val r = s.addComment(0, 0, 5, 10, "¿Seguro?", "Ana López")
        val c = r.read()
        val p = (c.blocks.first() as WordBlock.Text).paragraphs.first()
        assertEquals("Hola mundo bonito.", p.text)
        val m = p.marks.single()
        assertEquals(io.matita.engine.word.TextMark.Kind.COMMENT, m.kind)
        assertEquals(5 to 10, m.start to m.end)
        val cm = r.comments().single()
        assertEquals("¿Seguro?", cm.text); assertEquals("Ana López", cm.author); assertEquals("mundo", cm.quote)
        // Kept through a save, then removed.
        val again = session(ByteArrayOutputStream().also { r.save(it) }.toByteArray())
        again.read()
        assertEquals("mundo", again.comments().single().quote)
        val gone = again.deleteComment(cm.id)
        val g = gone.read()
        assertTrue(gone.comments().isEmpty())
        assertEquals("Hola mundo bonito.", (g.blocks.first() as WordBlock.Text).paragraphs.first().text)
        assertTrue((g.blocks.first() as WordBlock.Text).paragraphs.first().marks.isEmpty())
        assertTrue(!saved(gone).document.xmlText().contains("comment"))
    }

    /** Tracked changes from Word: shown where they are, listed, and accepted or rejected. */
    @Test fun trackedChangesAcceptAndReject() {
        val xml = "<w:r><w:t xml:space=\"preserve\">Texto </w:t></w:r>" +
            "<w:ins w:id=\"1\" w:author=\"Luis\" w:date=\"2026-12-01T10:00:00Z\"><w:r><w:t>nuevo</w:t></w:r></w:ins>" +
            "<w:r><w:t xml:space=\"preserve\"> y </w:t></w:r>" +
            "<w:del w:id=\"2\" w:author=\"Luis\"><w:r><w:delText>viejo</w:delText></w:r></w:del>" +
            "<w:r><w:t xml:space=\"preserve\"> fin</w:t></w:r>"
        val b = bytes { d -> d.createParagraph().ctp.set(paraXml(xml)) }
        val s = session(b)
        val p = (s.read().blocks.first() as WordBlock.Text).paragraphs.first()
        assertEquals("Texto nuevo y  fin", p.text)
        assertEquals(listOf(io.matita.engine.word.TextMark(io.matita.engine.word.TextMark.Kind.INSERT, "1", 6, 11),
            io.matita.engine.word.TextMark(io.matita.engine.word.TextMark.Kind.DELETE, "2", 14, 14)), p.marks)
        assertEquals(listOf(true to "nuevo", false to "viejo"), s.revisions().map { it.insert to it.text })
        assertEquals("Luis", s.revisions().first().author)
        assertTrue(s.revisions().first().date != null)
        fun text(x: WordSession) = (x.read().blocks.first() as WordBlock.Text).paragraphs.first().text
        val acc = session(b).also { it.read() }.resolveRevisions(null, accept = true)
        assertEquals("Texto nuevo y  fin", text(acc)); assertTrue(acc.revisions().isEmpty())
        val rej = session(b).also { it.read() }.resolveRevisions(null, accept = false)
        assertEquals("Texto  y viejo fin", text(rej)); assertTrue(rej.revisions().isEmpty())
        // One at a time: only that one.
        val one = session(b).also { it.read() }.resolveRevisions(setOf("2"), accept = false)
        assertEquals("Texto nuevo y viejo fin", text(one)); assertEquals(listOf("1"), one.revisions().map { it.id })
    }

    /** Matita's own edits as tracked changes: accepted they give the new text, rejected the old one. */
    @Test fun ownEditsAreTracked() {
        fun p(t: String) = WordParagraph(-1, listOf(TextRun(t)))
        val s0 = WordSession.createNew(); val c0 = s0.read()
        s0.apply(c0.copy(blocks = listOf(WordBlock.Text(listOf(p("El viaje dura dos horas."), p("Salimos a las ocho."), p("Hasta pronto."))))))
        val start = ByteArrayOutputStream().also { s0.save(it) }.toByteArray()
        val s = session(start)
        val c = s.read()
        val paras = (c.blocks.first() as WordBlock.Text).paragraphs.filter { it.text.isNotEmpty() }
        s.trackAuthor = "Ana"
        s.apply(c.copy(blocks = listOf(WordBlock.Text(listOf(
            paras[0].copy(runs = listOf(TextRun("El viaje dura tres horas y media."))),
            p("Llevad agua."),
            paras[2],
        )))))
        val edited = ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        val back = session(edited).also { it.read() }
        val revs = back.revisions()
        assertTrue(revs.toString(), revs.all { it.author == "Ana" })
        val shown = revs.map { (if (it.insert) "+" else "-") + it.text }.toString()
        assertTrue(shown, revs.any { it.insert && it.text.contains("tres") } && revs.any { !it.insert && it.text.contains("dos") })
        assertTrue(shown, revs.any { !it.insert && it.text.contains("Salimos") } && revs.any { it.insert && it.text.contains("Llevad agua") })
        fun texts(x: WordSession) = (x.read().blocks.first() as WordBlock.Text).paragraphs.map { it.text }.filter { it.isNotBlank() }
        assertEquals(listOf("El viaje dura tres horas y media.", "Llevad agua.", "Hasta pronto."), texts(session(edited).also { it.read() }.resolveRevisions(null, accept = true)))
        assertEquals(listOf("El viaje dura dos horas.", "Salimos a las ocho.", "Hasta pronto."), texts(session(edited).also { it.read() }.resolveRevisions(null, accept = false)))
    }
}
