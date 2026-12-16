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
}
