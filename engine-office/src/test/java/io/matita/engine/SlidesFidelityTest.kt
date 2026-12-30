// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine

import io.matita.engine.slides.Box
import io.matita.engine.slides.DeckTheme
import io.matita.engine.slides.SlidesSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class SlidesFidelityTest {
    private fun reopen(s: SlidesSession) = SlidesSession.open(ByteArrayInputStream(ByteArrayOutputStream().also { s.save(it) }.toByteArray()))

    /** New decks are 16:9 with the chosen colours, and shapes take the theme's colours. */
    @Test fun newDeckThemeAndColours() {
        val theme = DeckTheme(0x1E2430, 0xF2F2F2, listOf(0xE07A5F, 0x3D405B, 0x81B29A, 0xF2CC8F, 0x5E81AC, 0xB48EAD))
        SlidesSession.createNew("Título", "Sub", theme = theme).use { s0 ->
            assertEquals(12192000L to 6858000L, s0.size)
            reopen(s0).use { s ->
                val v = s.slide(0)
                assertEquals(0x1E2430, v.background)
                // The title's text is the theme's text colour (light on the dark background).
                val title = v.shapes.first { it.isTitle }
                assertEquals(0xF2F2F2, title.looks.first().color)
                // Placeholders were widened with the slide: the title spans most of the width.
                assertTrue(title.box!!.w > 12192000L / 2)
                // A shape added now and coloured with accent 1 by its style shows that colour.
                val id = s.addShape(0, Box(100000, 100000, 2000000, 1000000), "ellipse", 0x123456)
                s.setTextStyle(0, title.id, sizePt = 50f, bold = true, color = 0x00FF00, align = 2)
                val t2 = s.slide(0).shapes.first { it.id == title.id }.looks.first()
                assertEquals(50f, t2.sizePt); assertTrue(t2.bold); assertEquals(0x00FF00, t2.color); assertEquals(2, t2.align)
                assertEquals(0x123456, s.slide(0).shapes.first { it.id == id }.fill)
            }
        }
    }

    @Test fun notesHiddenAndDuplicate() {
        SlidesSession.createNew("Uno", "x").use { s0 ->
            s0.setNotes(0, "Decir hola")
            s0.setHidden(0, true)
            val copy = s0.duplicateSlide(0)
            reopen(s0).use { s ->
                assertEquals("Decir hola", s.slide(0).notes)
                assertTrue(s.slide(0).hidden)
                assertEquals("Decir hola", s.slide(copy).notes)
                assertTrue(s.slide(copy).hidden)
                s.setHidden(0, false)
                assertTrue(!s.slide(0).hidden)
            }
        }
    }

    /** Charts on slides: PowerPoint's own (data kept inside the file), read back, and given new data. */
    @Test fun chartOnASlide() {
        val s = SlidesSession.createNew("Informe", "2026")
        val (w, h) = s.size
        val id = s.addChart(0, io.matita.engine.slides.Box(w / 10, h / 5, w * 8 / 10, h * 3 / 5), io.matita.engine.sheet.FileChartKind.BAR, "Ventas",
            listOf("Ene", "Feb", "Mar"), listOf("2025", "2026"), listOf(listOf(10.0, 12.0, 9.0), listOf(11.0, 15.0, 14.0)))
        fun check(x: SlidesSession) {
            val c = x.slide(0).shapes.first { it.chart != null }.chart!!
            org.junit.Assert.assertEquals(io.matita.engine.sheet.FileChartKind.BAR, c.kind)
            org.junit.Assert.assertEquals("Ventas", c.title)
            org.junit.Assert.assertEquals(listOf("Ene", "Feb", "Mar"), c.categories)
            org.junit.Assert.assertEquals(listOf("2025", "2026"), c.names)
            org.junit.Assert.assertEquals(listOf(listOf(10.0, 12.0, 9.0), listOf(11.0, 15.0, 14.0)), c.series)
        }
        check(s)
        val r = reopen(s)
        check(r)
        val bytes = ByteArrayOutputStream().also { r.save(it) }.toByteArray()
        val names = java.util.zip.ZipInputStream(ByteArrayInputStream(bytes)).use { z -> generateSequence { z.nextEntry }.map { it.name }.toList() }
        org.junit.Assert.assertTrue(names.toString(), names.any { it.startsWith("ppt/charts/chart") })
        org.junit.Assert.assertTrue(names.toString(), names.any { it.startsWith("ppt/embeddings/") })
        val shapeId = r.slide(0).shapes.first { it.chart != null }.id
        r.setChart(0, shapeId, io.matita.engine.sheet.FileChartKind.PIE, null, listOf("Sí", "No"), listOf("Votos"), listOf(listOf(7.0, 3.0)))
        val c2 = reopen(r).slide(0).shapes.single { it.chart != null }.chart!!
        org.junit.Assert.assertEquals(io.matita.engine.sheet.FileChartKind.PIE, c2.kind)
        org.junit.Assert.assertEquals(listOf(listOf(7.0, 3.0)), c2.series)
        org.junit.Assert.assertTrue(id > 0)
    }
}
