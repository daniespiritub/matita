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
}
