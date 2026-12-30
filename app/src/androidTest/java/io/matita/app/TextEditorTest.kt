// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.matita.app.ui.editor.text.RichText
import io.matita.app.ui.editor.text.TextEditorController
import io.matita.engine.word.RunStyle
import io.matita.engine.word.TextRun
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordContent
import io.matita.engine.word.WordParagraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TextEditorTest {
    private fun controller(vararg runs: TextRun): TextEditorController {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val content = WordContent(listOf(WordBlock.Text(listOf(WordParagraph(0, runs.toList())))), "", "", false, emptyList())
        var c: TextEditorController? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            c = TextEditorController(ctx, content, false, 1f, TextEditorController.Labels("h", "f", "o", "b"))
        }
        return c!!
    }

    private fun runsOf(c: TextEditorController) = (c.content().blocks.first() as WordBlock.Text).paragraphs.first().runs

    /** Regression: Bold on a half-bold selection flipped each piece instead of making all of it bold. */
    @Test fun boldOnMixedSelectionMakesItAllBold() {
        val c = controller(TextRun("uno ", RunStyle(bold = true)), TextRun("dos", RunStyle()))
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            c.root.findFocus() // no-op; the first text area is the target without focus
            val et = c.focused!!
            et.setSelection(0, et.length())
            c.toggle(RichText.Toggle.BOLD)
        }
        assertEquals(listOf(TextRun("uno dos", RunStyle(bold = true))), runsOf(c))
        // Pressed again on an all-bold selection: bold goes away.
        InstrumentationRegistry.getInstrumentation().runOnMainSync { c.toggle(RichText.Toggle.BOLD) }
        assertTrue(runsOf(c).none { it.style.bold })
    }

    /** Regression: typing while a save was running was then marked as saved. */
    @Test fun editsDuringSaveStayUnsaved() {
        val c = controller(TextRun("hola", RunStyle()))
        var at = 0L
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            c.focused!!.append(" a")
            at = c.edits // the save starts here...
            c.focused!!.append("b") // ...and the user keeps typing
            c.markSaved(at)
        }
        assertTrue(c.dirty.value)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { c.markSaved(c.edits) }
        assertFalse(c.dirty.value)
    }

    private fun main(f: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(f)

    /** A picture goes in as a paragraph of its own, without rebuilding the editor: typing and undo stay. */
    @Test fun pictureInsertedInPlace() {
        val c = controller(TextRun("Hola", RunStyle()))
        val png = java.io.ByteArrayOutputStream().also {
            android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val et0 = c.focused!!
        main { et0.setSelection(4); c.insertPicture(io.matita.engine.word.NewPicture(png, true, 10.0, 10.0)) }
        val paras = (c.content().blocks.first() as WordBlock.Text).paragraphs
        assertEquals(listOf("Hola", io.matita.engine.word.WordSession.PICTURE.toString()), paras.map { it.text })
        val id = io.matita.engine.word.WordSession.pictureId(png)
        assertEquals(listOf(id), paras[1].pictureIds)
        assertTrue(c.content().newPictures.containsKey(id))
        // Same text area as before (no rebuild), and the insertion can be undone.
        assertTrue(c.focused === et0)
        main { c.undo() }
        assertEquals("Hola", c.focused!!.text.toString())
    }

    /** Superscript and links travel to the document model. */
    @Test fun superscriptAndLink() {
        val c = controller(TextRun("H2O web", RunStyle()))
        main {
            val et = c.focused!!
            et.setSelection(1, 2); c.toggle(RichText.Toggle.SUB)
            et.setSelection(4, 7); c.setLink("https://matita.example/")
        }
        val runs = runsOf(c)
        assertEquals(io.matita.engine.word.VertAlign.SUB, runs.first { it.text == "2" }.style.vertAlign)
        assertEquals("https://matita.example/", runs.first { it.text == "web" }.style.link)
        // Typing right after a link does not extend it.
        main { val et = c.focused!!; et.setSelection(7); et.text.insert(7, "!") }
        assertEquals(null, runsOf(c).last().style.link)
    }

    /** Undo works across the document and, back at what is in the file, nothing is unsaved. */
    @Test fun undoBackToSavedIsSaved() {
        val c = controller(TextRun("uno", RunStyle()))
        main {
            val et = c.focused!!
            et.setSelection(3); c.insertAtCursor(" dos")
        }
        assertTrue(c.dirty.value)
        main { c.undo() }
        assertEquals("uno", c.focused!!.text.toString())
        assertFalse(c.dirty.value)
        // The cursor is where the change was, not at the start.
        assertEquals(3, c.focused!!.selectionStart)
    }

    private fun controllerOf(vararg paras: String): TextEditorController {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val content = WordContent(listOf(WordBlock.Text(paras.mapIndexed { i, t -> WordParagraph(i, listOf(TextRun(t))) })), "", "", false, emptyList())
        var c: TextEditorController? = null
        main { c = TextEditorController(ctx, content, false, 1f, TextEditorController.Labels("h", "f", "o", "b")) }
        return c!!
    }

    private fun paras(c: TextEditorController) = (c.content().blocks.first() as WordBlock.Text).paragraphs

    /** Numbered lists: numbers, levels, Enter on an empty item ends the list, Backspace takes the number off first. */
    @Test fun numberedListsBehaveLikeWord() {
        val c = controllerOf("Uno", "Dos", "Tres")
        main { val et = c.focused!!; et.setSelection(0, et.length()); c.toggleList(io.matita.engine.word.ListKind.DECIMAL) }
        var ps = paras(c)
        assertTrue(ps.all { it.isList && it.listKind == io.matita.engine.word.ListKind.DECIMAL })
        assertEquals(1, ps.map { it.listId }.toSet().size)
        fun labels() = c.focused!!.text.let { t -> t.getSpans(0, t.length, io.matita.app.ui.editor.text.ParaSpan::class.java).sortedBy { t.getSpanStart(it) }.map { it.label } }
        assertEquals(listOf("1.", "2.", "3."), labels())
        // "Dos" one level in: it becomes a., and "Tres" goes on as 2.
        main { val et = c.focused!!; et.setSelection(5); c.indent(1) }
        assertEquals(listOf("1.", "a.", "2."), labels())
        // Enter at the end of "Tres", then Enter again on the empty item: the list ends there.
        main { val et = c.focused!!; et.setSelection(et.length()); et.text.insert(et.length(), "\n") }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertEquals(4, paras(c).size)
        assertTrue(paras(c)[3].isList)
        main { val et = c.focused!!; et.text.insert(et.length(), "\n") }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        ps = paras(c)
        assertEquals(4, ps.size)
        assertFalse(ps[3].isList)
        // Backspace at the start of "Tres": the number goes, the paragraph stays.
        main { val et = c.focused!!; val at = et.text.indexOf("Tres"); et.text.delete(at - 1, at) }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        ps = paras(c)
        assertEquals("Tres", ps[2].text)
        assertFalse(ps[2].isList)
    }

    /** Dictated words get a space before them and a capital letter at the start of a sentence. */
    @Test fun dictationSpacesAndCapitals() {
        val c = controllerOf("Hola.")
        main { val et = c.focused!!; et.setSelection(et.length()); c.dictate("buenos días") }
        assertEquals("Hola. Buenos días", c.focused!!.text.toString())
        main { c.dictate("y más") }
        assertEquals("Hola. Buenos días y más", c.focused!!.text.toString())
    }

    /** Rows and columns can be added and removed where the cursor is, and the model says where each came from. */
    @Test fun tableRowsAndColumnsWhereTheCursorIs() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val content = WordContent(listOf(WordBlock.Text(listOf(WordParagraph(0, listOf(TextRun("x"))))),
            WordBlock.Table(1, listOf(listOf("A1", "B1"), listOf("A2", "B2")))), "", "", false, emptyList())
        var c: TextEditorController? = null
        main { c = TextEditorController(ctx, content, false, 1f, TextEditorController.Labels("h", "f", "o", "b")) }
        val cells = c!!.root.let { root ->
            val out = mutableListOf<android.widget.EditText>()
            fun walk(v: android.view.View) { if (v is android.widget.EditText && v.contentDescription?.toString()?.contains(",") == true) out += v; if (v is android.view.ViewGroup) for (k in 0 until v.childCount) walk(v.getChildAt(k)) }
            walk(root); out
        }
        // Cursor in B1 (row 1, column 2): a column to its left and a row above.
        main {
            val b1 = cells.first { it.text.toString() == "B1" }
            b1.requestFocus(); b1.onFocusChangeListener?.onFocusChange(b1, true)
            c!!.tableColumn(false); c!!.tableRow(false)
        }
        val t = c!!.content().blocks.filterIsInstance<WordBlock.Table>().single()
        assertEquals(listOf(-1, 0, 1), t.rowOrigins)
        assertEquals(listOf(0, -1, 1), t.colOrigins)
        assertEquals(listOf(listOf("", "", ""), listOf("A1", "", "B1"), listOf("A2", "", "B2")), t.cells)
    }
    /** A long text is shown in pieces (typing stays fast); they look and save as one text, and join like one. */
    @Test fun longTextInPiecesBehavesAsOne() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val paras = (0 until 200).map { i -> WordParagraph(i, listOf(TextRun("P$i ", RunStyle()), TextRun("negrita", RunStyle(bold = true)))) }
        val content = WordContent(listOf(WordBlock.Text(paras)), "", "", false, emptyList())
        var c: TextEditorController? = null
        main { c = TextEditorController(ctx, content, false, 1f, TextEditorController.Labels("h", "f", "o", "b")) }
        val ctl = c!!
        fun pieces(): List<io.matita.app.ui.editor.text.DocEditText> {
            val out = mutableListOf<io.matita.app.ui.editor.text.DocEditText>()
            fun walk(v: android.view.View) { if (v is io.matita.app.ui.editor.text.DocEditText) out += v; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
            walk(ctl.root); return out
        }
        fun texts() = (ctl.content().blocks.first() as WordBlock.Text).paragraphs.map { it.text }
        assertTrue("a 200-paragraph text is split", pieces().size > 1)
        assertEquals(paras.map { it.text }, texts())
        main { ctl.markSaved(ctl.edits) }
        // Backspace at the start of the second piece joins its first paragraph to the last one above.
        val second = pieces()[1]
        val firstOfSecond = second.text.toString().substringBefore('\n')
        val lastAbove = pieces()[0].text.toString().substringAfterLast('\n')
        main { second.requestFocus(); second.setSelection(0); assertTrue(second.onEdgeDelete!!.invoke(false)) }
        val joined = texts()
        assertEquals(199, joined.size)
        assertTrue(joined.contains(lastAbove + firstOfSecond))
        assertTrue(ctl.dirty.value)
        // One «Undo» takes the whole join back, and the document is as saved again.
        main { ctl.undo() }
        assertEquals(paras.map { it.text }, texts())
        assertFalse(ctl.dirty.value)
        // Redo joins again in one step.
        main { ctl.redo() }
        assertEquals(joined, texts())
    }
    /** Saving as PDF keeps each paragraph's alignment (centred, justified) and the page of the document. */
    @Test fun pdfKeepsAlignmentAndPageSize() {
        val paras = listOf(
            WordParagraph(0, listOf(TextRun("Normal", RunStyle()))),
            WordParagraph(1, listOf(TextRun("Centrado", RunStyle())), align = io.matita.engine.word.Align.CENTER),
        )
        val sb = RichText.toSpannable(paras)
        val out = java.io.ByteArrayOutputStream()
        io.matita.app.ui.editor.text.PdfExport.write(listOf(sb), "", "", false, out, page = io.matita.app.ui.editor.text.PdfExport.page(intArrayOf(12240, 15840), null))
        val pdf = java.io.File.createTempFile("align", ".pdf", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir).apply { writeBytes(out.toByteArray()) }
        val pfd = android.os.ParcelFileDescriptor.open(pdf, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        android.graphics.pdf.PdfRenderer(pfd).use { r ->
            r.openPage(0).use { p ->
                assertEquals(612, p.width); assertEquals(792, p.height) // Letter, as in the document
                val bmp = android.graphics.Bitmap.createBitmap(p.width, p.height, android.graphics.Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.WHITE)
                p.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                // Leftmost dark pixel of each text line: the centred one starts well to the right.
                fun leftInk(y0: Int, y1: Int): Int { for (x in 0 until bmp.width) for (y in y0 until y1) if (android.graphics.Color.red(bmp.getPixel(x, y)) < 128) return x; return -1 }
                val rows = (0 until bmp.height).filter { y -> (0 until bmp.width).any { x -> android.graphics.Color.red(bmp.getPixel(x, y)) < 128 } }
                val bands = rows.fold(mutableListOf<IntRange>()) { acc, y -> if (acc.isNotEmpty() && acc.last().last == y - 1) acc[acc.size - 1] = acc.last().first..y else acc += y..y; acc }
                assertTrue("two lines of text", bands.size >= 2)
                val a = leftInk(bands[0].first, bands[0].last + 1); val b = leftInk(bands[1].first, bands[1].last + 1)
                assertTrue("centred line starts to the right ($a vs $b)", b > a + 150)
            }
        }
        pfd.close()
    }
    /** Regression: changing only a paragraph's alignment was not an undo step (same span class and place). */
    @Test fun alignmentCanBeUndone() {
        val c = controller(TextRun("Hola mundo", RunStyle()))
        fun align() = (c.content().blocks.first() as WordBlock.Text).paragraphs.first().align
        main { c.focused!!.setSelection(2); c.markSaved(c.edits) }
        main { c.setAlign(io.matita.engine.word.Align.JUSTIFY) }
        assertEquals(io.matita.engine.word.Align.JUSTIFY, align())
        assertTrue(c.canUndo())
        main { c.markSaved(c.edits) } // saved while justified (autosave)
        main { c.undo() }
        assertEquals(io.matita.engine.word.Align.START, align())
        assertTrue("the file still has the justified text", c.dirty.value)
        main { c.redo() }
        assertEquals(io.matita.engine.word.Align.JUSTIFY, align())
        assertFalse(c.dirty.value)
    }
    /** The style's colour and spacing are shown, kept, and never turned into a colour of the text itself. */
    @Test fun styleColourIsShownNotWritten() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val p = WordParagraph(0, listOf(TextRun("Informe", RunStyle())), styleId = "Heading1", headingLevel = 1, styleColor = 0x365F91, spaceBeforePt = 24f, spaceAfterPt = 0f)
        var c: TextEditorController? = null
        main { c = TextEditorController(ctx, WordContent(listOf(WordBlock.Text(listOf(p))), "", "", false, emptyList()), false, 1f, TextEditorController.Labels("h", "f", "o", "b")) }
        val back = (c!!.content().blocks.first() as WordBlock.Text).paragraphs.first()
        assertEquals(null, back.runs.first().style.color)
        assertEquals(0x365F91, back.styleColor)
        assertEquals(24f, back.spaceBeforePt)
    }

    /** «Copy format»: the look of the text at the cursor goes to the next selection, as in Word. */
    @Test fun copyFormatPaintsTheNextSelection() {
        val c = controller(TextRun("rojo", RunStyle(color = 0xC00000, bold = true)), TextRun(" normal", RunStyle()))
        main {
            val et = c.focused!!
            et.setSelection(1)
            assertTrue(c.formatPainter())
            et.setSelection(5, 11)
            assertFalse(c.formatPainter())
        }
        assertEquals(listOf(TextRun("rojo", RunStyle(color = 0xC00000, bold = true)), TextRun(" ", RunStyle()), TextRun("normal", RunStyle(color = 0xC00000, bold = true))), runsOf(c))
        assertEquals(null, c.copiedFormat.value)
    }

    /** Reading view: nothing can be typed, the document stays saved, and editing comes back as it was. */
    @Test fun readingViewIsReadOnlyAndReversible() {
        val c = controller(TextRun("Hola ", RunStyle(color = 0xC00000)), TextRun("mundo", RunStyle()))
        main { c.setReading(true, TextEditorController.ReadLook.NIGHT) }
        main {
            val et = c.focused!!
            assertEquals(null, et.keyListener)
            assertTrue(et.text.getSpans(0, et.length(), io.matita.app.ui.editor.text.ReadInkSpan::class.java).isNotEmpty())
        }
        assertFalse(c.dirty.value)
        main { c.setReading(false, TextEditorController.ReadLook.NIGHT) }
        main {
            val et = c.focused!!
            assertTrue(et.keyListener != null)
            assertTrue(et.inputType and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0)
            assertTrue(et.text.getSpans(0, et.length(), io.matita.app.ui.editor.text.ReadInkSpan::class.java).isEmpty())
        }
        assertFalse(c.dirty.value)
        // The file's colours are untouched.
        assertEquals(listOf(TextRun("Hola ", RunStyle(color = 0xC00000)), TextRun("mundo", RunStyle())), runsOf(c))
    }

    /** Headings list and review marks: titles found where they are; comment and change marks shown, and found again. */
    @Test fun outlineAndReviewMarks() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val paras = listOf(
            WordParagraph(0, listOf(TextRun("Capítulo uno")), styleId = "Heading1", headingLevel = 1),
            WordParagraph(1, listOf(TextRun("Texto con una nota y algo nuevo.")), marks = listOf(
                io.matita.engine.word.TextMark(io.matita.engine.word.TextMark.Kind.COMMENT, "7", 14, 18),
                io.matita.engine.word.TextMark(io.matita.engine.word.TextMark.Kind.INSERT, "3", 21, 31))),
            WordParagraph(2, listOf(TextRun("Parte A")), styleId = "Heading2", headingLevel = 2),
        )
        val content = WordContent(listOf(WordBlock.Text(paras)), "", "", false, emptyList())
        var c: TextEditorController? = null
        main { c = TextEditorController(ctx, content, false, 1f, TextEditorController.Labels("h", "f", "o", "b")) }
        val e = c!!
        main {
            assertEquals(listOf("Capítulo uno" to 1, "Parte A" to 2), e.outline().map { it.title to it.level })
            assertEquals(listOf(0, 2), e.outline().map { it.para })
            assertTrue(e.goToMark("7", comment = true))
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync() // the selection is set on the next turn
        main {
            val et = e.focused!!
            assertEquals("nota", et.text.substring(et.selectionStart, et.selectionEnd))
            assertTrue(e.goToMark("3", comment = false))
            assertFalse(e.goToMark("99", comment = true))
        }
        // Marks are not written back: the text and its runs stay as they were.
        assertEquals("Texto con una nota y algo nuevo.", (e.content().blocks.first() as WordBlock.Text).paragraphs[1].text)
        assertFalse(e.dirty.value)
    }
}
