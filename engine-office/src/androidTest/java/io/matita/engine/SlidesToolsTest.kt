// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.matita.engine.sheet.FileChartKind
import io.matita.engine.sheet.Highlight
import io.matita.engine.sheet.SheetSession
import io.matita.engine.slides.Box
import io.matita.engine.slides.NewSlideLayout
import io.matita.engine.slides.SlideTransition
import io.matita.engine.slides.SlidesSession
import org.apache.poi.ss.util.CellRangeAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale

/** The new slide and sheet tools on Android itself (no java.awt here: anything POI places through it would fail). */
@RunWith(AndroidJUnit4::class)
class SlidesToolsTest {
    private fun reopen(s: SlidesSession) = SlidesSession.open(ByteArrayInputStream(ByteArrayOutputStream().also { s.save(it) }.toByteArray()))

    @Test fun transitionsAreWrittenAndRead() {
        val s = SlidesSession.createNew("Título", "Sub")
        s.addSlide(NewSlideLayout.TITLE_AND_CONTENT)
        s.setTransition(0, SlideTransition.PUSH)
        s.setTransition(1, SlideTransition.FADE)
        s.setTransition(1, SlideTransition.ZOOM) // replaces, never two
        val r = reopen(s)
        assertEquals(SlideTransition.PUSH, r.transition(0))
        assertEquals(SlideTransition.ZOOM, r.transition(1))
        assertTrue(r.slide(1).hasTransition)
        r.setTransition(0, SlideTransition.NONE)
        assertEquals(SlideTransition.NONE, reopen(r).transition(0))
    }

    @Test fun tablesAreInsertedAndEdited() {
        val s = SlidesSession.createNew("Título", "Sub")
        val i = s.addSlide(NewSlideLayout.BLANK)
        val (sw, sh) = s.size
        val id = s.addTable(i, Box(sw / 10, sh / 4, sw * 8 / 10, sh / 2), 3, 4)
        s.setTableCell(i, id, 0, 0, "Producto")
        s.setTableCell(i, id, 1, 2, "12,5")
        s.addTableRow(i, id)
        s.addTableColumn(i, id)
        val r = reopen(s)
        val t = r.slide(i).shapes.first { it.id == id }
        assertEquals(4, t.table!!.size)
        assertEquals(5, t.table!!.first().size)
        assertEquals("Producto", t.table!![0][0])
        assertEquals("12,5", t.table!![1][2])
        assertTrue(t.tableHeader && t.tableBands)
        assertTrue(kotlin.math.abs(sw * 8 / 10 - t.colWidths!!.sum()) < 50)
        r.deleteTableRow(i, id, 0); r.deleteTableColumn(i, id, 0)
        val t2 = reopen(r).slide(i).shapes.first { it.id == id }
        assertEquals(3, t2.table!!.size); assertEquals(4, t2.table!!.first().size)
        assertEquals("12,5", t2.table!![0][1])
        // The whole table at once (the editor's «Done»): grows, shrinks, writes every cell.
        r.setTable(i, id, listOf(listOf("Mes", "Ventas"), listOf("Enero", "120"), listOf("Febrero", "150"), listOf("Marzo", "")))
        val t3 = reopen(r).slide(i).shapes.first { it.id == id }
        assertEquals(listOf(listOf("Mes", "Ventas"), listOf("Enero", "120"), listOf("Febrero", "150"), listOf("Marzo", "")), t3.table)
        assertTrue(kotlin.math.abs(sw * 8 / 10 - t3.colWidths!!.sum()) < 50)
    }

    @Test fun shapesTurn() {
        val s = SlidesSession.createNew("Título", "Sub")
        val (sw, sh) = s.size
        val id = s.addShape(0, Box(sw / 3, sh / 3, sw / 4, sh / 4), "rect", 0x4472C4)
        s.rotateShape(0, id, 45f)
        assertEquals(45f, reopen(s).slide(0).shapes.first { it.id == id }.rotation, 0.01f)
        s.rotateShape(0, id, 360f)
        assertEquals(0f, reopen(s).slide(0).shapes.first { it.id == id }.rotation, 0.01f)
        // A placeholder without its own position (it takes the layout's) can turn too.
        val title = s.slide(0).shapes.first { it.isTitle }
        s.rotateShape(0, title.id, 10f)
        assertEquals(10f, reopen(s).slide(0).shapes.first { it.id == title.id }.rotation, 0.01f)
    }

    @Test fun sheetChartsAndRulesOnAndroid() {
        val s = SheetSession.createNew("Hoja", Locale("es", "ES"))
        listOf(listOf("Mes", "Ventas"), listOf("Ene", "10"), listOf("Feb", "14")).forEachIndexed { r, row -> row.forEachIndexed { c, v -> s.setCell(0, r, c, v) } }
        s.insertChart(0, CellRangeAddress(0, 2, 0, 1), FileChartKind.LINE, "Ventas")
        s.addHighlight(0, CellRangeAddress(1, 2, 1, 1), Highlight.Bars(0x638EC6))
        val r = SheetSession.open(ByteArrayInputStream(ByteArrayOutputStream().also { s.save(it) }.toByteArray()), Locale("es", "ES"))
        assertEquals(listOf(10.0, 14.0), r.charts(0).single().series[0])
        assertTrue(r.cell(0, 2, 1).bar!! > r.cell(0, 1, 1).bar!!)
    }
}
