// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine

import io.matita.engine.sheet.SheetSession
import org.apache.poi.ss.util.CellRangeAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale

class SheetSessionTest {
    private val es = Locale("es", "ES")

    private fun table(): SheetSession = SheetSession.createNew("Hoja", es).apply {
        listOf(
            listOf("Producto", "Cantidad", "Precio", "Total", "Fecha", "Código"),
            listOf("Peras", "3", "1,5", "=B2*C2", "15/03/2025", "007"),
            listOf("Manzanas", "10", "0,5", "=B3*C3", "01/01/2025", "012"),
            listOf("Uvas", "2", "4", "=B4*C4", "28/02/2025", "100"),
        ).forEachIndexed { r, row -> row.forEachIndexed { c, v -> setCell(0, r, c, v) } }
    }

    /** Regression: sorting rewrote cells from text, so formulas pointed to old rows and "007" became 7. */
    @Test fun sortKeepsFormulasDatesAndCodes() {
        val s = table()
        s.sort(0, CellRangeAddress(1, 3, 0, 5), 1, ascending = true) // by Cantidad
        assertEquals(listOf("Uvas", "Peras", "Manzanas"), (1..3).map { s.cell(0, it, 0).display })
        assertEquals("=B2*C2", s.cell(0, 1, 3).input)   // the formula followed its row
        assertEquals("8", s.cell(0, 1, 3).display)       // 2 × 4
        assertEquals("=B4*C4", s.cell(0, 3, 3).input)
        assertEquals("28/02/2025", s.cell(0, 1, 4).input) // still a date
        assertTrue(s.cell(0, 1, 4).isNumber)
        assertEquals("100", s.cell(0, 1, 5).input)
        assertEquals("007", s.cell(0, 2, 5).input)        // code kept its zeros
        s.sort(0, CellRangeAddress(1, 3, 0, 5), 0, ascending = false) // by name, accents-aware
        assertEquals(listOf("Uvas", "Peras", "Manzanas"), (1..3).map { s.cell(0, it, 0).display })
    }

    @Test fun blanksSortLast() {
        val s = SheetSession.createNew("H", es)
        listOf("b", "", "a").forEachIndexed { r, v -> s.setCell(0, r, 0, v) }
        s.sort(0, CellRangeAddress(0, 2, 0, 0), 0, ascending = false)
        assertEquals(listOf("b", "a", ""), (0..2).map { s.cell(0, it, 0).display })
    }

    /** Regression: editing a date turned it into text; "1.234" was stored as 1.234 in Spanish. */
    @Test fun editingRoundTrips() {
        val s = table()
        val date = s.cell(0, 1, 4)
        s.setCell(0, 1, 4, date.input) // the user opens the cell and confirms it
        assertTrue(s.cell(0, 1, 4).isNumber)
        assertEquals(date.display, s.cell(0, 1, 4).display)
        s.setCell(0, 5, 0, "1.234")
        assertEquals("1234", s.cell(0, 5, 0).input)
        s.setCell(0, 5, 1, "0,1")
        s.setCell(0, 5, 2, "=A6+B6")
        assertEquals("1234,1", s.cell(0, 5, 2).display.replace(".", ""))
        s.setCell(0, 6, 0, "15%")
        assertEquals("15%", s.cell(0, 6, 0).input)
        assertEquals("15%", s.cell(0, 6, 0).display)
        s.setCell(0, 7, 0, "'1.234") // text on purpose
        assertTrue(!s.cell(0, 7, 0).isNumber)
        assertEquals("'1.234", s.cell(0, 7, 0).input)
        s.setCell(0, 7, 0, "5") // and a number again
        assertTrue(s.cell(0, 7, 0).isNumber)
    }

    @Test fun csvFromSpanishExcel() {
        // Windows-1252, ';' separated, decimal comma, leading zeros and a long ID.
        val csv = "Nombre;Importe;CP;DNI;Fecha\r\nAna Muñoz;1.234,50;08001;12345678901234567;15/03/2025\r\n\"Pérez; José\";7,5;46001;1;01/02/2025\r\n"
        val s = SheetSession.openCsv(ByteArrayInputStream(csv.toByteArray(charset("windows-1252"))), es)
        assertEquals("Ana Muñoz", s.cell(0, 1, 0).display)
        assertEquals("Pérez; José", s.cell(0, 2, 0).display)
        assertEquals(1234.5, s.numbers(0, CellRangeAddress(1, 1, 1, 1))[0][0]!!, 0.0)
        assertEquals("08001", s.cell(0, 1, 2).display)
        assertEquals("12345678901234567", s.cell(0, 1, 3).display)
        assertTrue(s.cell(0, 1, 4).isNumber)
        val out = ByteArrayOutputStream().also { s.save(it) }.toByteArray()
        val text = String(out, Charsets.UTF_8)
        assertTrue(text.startsWith("﻿")) // Excel then reads the accents right
        assertTrue(text.contains("Nombre;Importe;CP;DNI;Fecha"))
        assertTrue(text.contains("\"Pérez; José\""))
        assertTrue(text.contains(";08001;"))
        // Reopening the saved file gives the same values.
        val again = SheetSession.openCsv(ByteArrayInputStream(out), es)
        assertEquals(1234.5, again.numbers(0, CellRangeAddress(1, 1, 1, 1))[0][0]!!, 0.0)
        assertEquals("08001", again.cell(0, 1, 2).display)
    }

    @Test fun csvPlainUtf8Comma() {
        val s = SheetSession.openCsv(ByteArrayInputStream("a,b\n1.5,=1+1\n".toByteArray()), Locale.US)
        assertEquals(1.5, s.numbers(0, CellRangeAddress(1, 1, 0, 0))[0][0]!!, 0.0)
        assertEquals("=1+1", s.cell(0, 1, 1).display) // a CSV field is never run as a formula
        val text = String(ByteArrayOutputStream().also { s.save(it) }.toByteArray(), Charsets.UTF_8)
        assertTrue(!text.startsWith("﻿") && text.startsWith("a,b"))
    }

    @Test fun spanishFormulas() {
        val s = SheetSession.createNew("H", es)
        s.setCell(0, 0, 0, "1,5"); s.setCell(0, 1, 0, "2,5")
        s.setCell(0, 2, 0, "=SUMA(A1:A2;1)")
        assertEquals("5", s.cell(0, 2, 0).display)
        assertEquals("=SUMA(A1:A2;1)", s.cell(0, 2, 0).input)
        s.setCell(0, 3, 0, "=SI(A3>4;\"sí\";\"no\")")
        assertEquals("sí", s.cell(0, 3, 0).display)
    }

    @Test fun copyPasteMovesReferences() {
        val s = table()
        val f = s.copyText(0, 1, 3) // "=B2*C2"
        s.paste(0, 5, 4, f, 1, 3)   // to E6
        assertEquals("=C6*D6", s.cell(0, 5, 4).input)
        s.setCell(0, 6, 0, "=\$B\$2*2")
        s.paste(0, 7, 1, s.copyText(0, 6, 0), 6, 0)
        assertEquals("=\$B\$2*2", s.cell(0, 7, 1).input) // absolute references stay
    }

    @Test fun columnsClearAndSnapshot() {
        val s = table()
        s.insertColumn(0, 1)
        assertEquals("Cantidad", s.cell(0, 0, 2).display)
        assertEquals("", s.cell(0, 0, 1).display)
        s.deleteColumn(0, 1)
        assertEquals("Cantidad", s.cell(0, 0, 1).display)
        val snap = s.snapshot()
        s.clear(0, CellRangeAddress(1, 3, 0, 0))
        assertEquals("", s.cell(0, 1, 0).display)
        val back = s.fromSnapshot(snap)
        assertEquals("Peras", back.cell(0, 1, 0).display)
        s.setTopRowFrozen(0, true)
        assertTrue(s.isTopRowFrozen(0))
    }

    private fun reopen(s: SheetSession) = SheetSession.open(ByteArrayInputStream(ByteArrayOutputStream().also { s.save(it) }.toByteArray()), es)

    /** Highlight rules are written into the file and shown on the cells that meet them. */
    @Test fun highlightsAreSavedAndShown() {
        val s = table()
        s.addHighlight(0, CellRangeAddress(1, 3, 1, 1), io.matita.engine.sheet.Highlight.Compare(io.matita.engine.sheet.Highlight.Op.GREATER, 2.5, fill = 0xF4CCCC, textColor = 0x990000))
        s.addHighlight(0, CellRangeAddress(1, 3, 3, 3), io.matita.engine.sheet.Highlight.Bars(0x638EC6))
        s.addHighlight(0, CellRangeAddress(1, 3, 2, 2), io.matita.engine.sheet.Highlight.Scale(0xFFFFFF, 0x57BB8A))
        val r = reopen(s)
        assertEquals(0xF4CCCC, r.cell(0, 1, 1).fill)   // 3 > 2,5
        assertEquals(0x990000, r.cell(0, 1, 1).textColor)
        assertEquals(null, r.cell(0, 3, 1).fill)        // 2 is not
        // Totals 4,5 · 5 · 8: the biggest has the longest bar.
        assertTrue(r.cell(0, 3, 3).bar!! > r.cell(0, 2, 3).bar!!)
        assertEquals(0x638EC6, r.cell(0, 3, 3).barColor)
        assertEquals(0x57BB8A, r.cell(0, 3, 2).fill)    // price 4 is the highest: full colour
        assertEquals(0xFFFFFF, r.cell(0, 2, 2).fill)    // 0,5 the lowest
        // Changing a value moves the highlight with it.
        r.setCell(0, 3, 1, "9")
        assertEquals(0xF4CCCC, r.cell(0, 3, 1).fill)
        assertTrue(r.hasHighlights(0, CellRangeAddress(1, 1, 1, 1)))
        assertEquals(1, r.clearHighlights(0, CellRangeAddress(1, 3, 1, 1)))
        assertEquals(null, r.cell(0, 3, 1).fill)
    }

    @Test fun duplicatesAndTextHighlights() {
        val s = table()
        s.setCell(0, 4, 0, "peras")
        s.addHighlight(0, CellRangeAddress(1, 4, 0, 0), io.matita.engine.sheet.Highlight.Duplicates(0xFCE8B2))
        s.addHighlight(0, CellRangeAddress(1, 4, 0, 0), io.matita.engine.sheet.Highlight.Contains("zan", 0xC9DAF8))
        assertEquals(0xFCE8B2, s.cell(0, 1, 0).fill)
        assertEquals(0xFCE8B2, s.cell(0, 4, 0).fill)
        assertEquals(0xC9DAF8, s.cell(0, 2, 0).fill)   // Manzanas
        assertEquals(null, s.cell(0, 3, 0).fill)        // Uvas
    }

    /** «Remove duplicates» keeps the first row of each, closes up the rest and keeps formulas right. */
    @Test fun removeDuplicatesKeepsTheFirst() {
        val s = table()
        listOf("Peras", "3", "1,5", "=B5*C5", "15/03/2025", "007").forEachIndexed { c, v -> s.setCell(0, 4, c, v) }
        s.setCell(0, 5, 0, "Kiwis"); s.setCell(0, 5, 1, "1"); s.setCell(0, 5, 2, "2"); s.setCell(0, 5, 3, "=B6*C6")
        assertEquals(1, s.removeDuplicates(0, CellRangeAddress(0, 5, 0, 5), header = true))
        assertEquals(listOf("Producto", "Peras", "Manzanas", "Uvas", "Kiwis", ""), (0..5).map { s.cell(0, it, 0).display })
        assertEquals("=B5*C5", s.cell(0, 4, 3).input)
        assertEquals("2", s.cell(0, 4, 3).display)
        assertEquals(0, s.removeDuplicates(0, CellRangeAddress(0, 5, 0, 5), header = true))
    }

    @Test fun cellRulesAreSavedAndChecked() {
        val s = table()
        s.setRule(0, CellRangeAddress(1, 10, 0, 0), io.matita.engine.sheet.CellRule.OneOf(listOf("Peras", "Manzanas", "Uvas")))
        s.setRule(0, CellRangeAddress(1, 10, 1, 1), io.matita.engine.sheet.CellRule.Number(org.apache.poi.ss.usermodel.DataValidationConstraint.OperatorType.BETWEEN, 1.0, 100.0, whole = true))
        val r = reopen(s)
        assertEquals(io.matita.engine.sheet.CellRule.OneOf(listOf("Peras", "Manzanas", "Uvas")), r.ruleAt(0, 5, 0))
        assertTrue(r.accepts(0, 5, 0, "uvas"))
        assertTrue(!r.accepts(0, 5, 0, "Kiwis"))
        assertTrue(r.accepts(0, 5, 1, "50"))
        assertTrue(!r.accepts(0, 5, 1, "2,5"))   // whole numbers only
        assertTrue(!r.accepts(0, 5, 1, "500"))
        assertTrue(r.accepts(0, 5, 1, ""))
        assertEquals(null, r.ruleAt(0, 0, 0))
        r.setRule(0, CellRangeAddress(1, 10, 0, 0), null)
        assertEquals(null, r.ruleAt(0, 5, 0))
        assertTrue(r.ruleAt(0, 5, 1) != null)
    }

    @Test fun protectionWithPassword() {
        val s = table()
        s.protect(0, "clave")
        val r = reopen(s)
        assertTrue(r.isProtected(0))
        assertTrue(!r.canEdit(0, 1, 1))
        assertTrue(!r.unprotect(0, "otra"))
        assertTrue(r.isProtected(0))
        assertTrue(r.unprotect(0, "clave"))
        assertTrue(!reopen(r).isProtected(0))
        val n = table(); n.protect(0, ""); assertTrue(reopen(n).isProtected(0)); assertTrue(n.unprotect(0, ""))
    }

    /** A chart Matita inserts is a real one: read back from the file with the values its cells hold now. */
    @Test fun chartsInTheFile() {
        val s = table()
        s.insertChart(0, CellRangeAddress(0, 3, 0, 2), io.matita.engine.sheet.FileChartKind.BAR, "Ventas")
        val r = reopen(s)
        val ch = r.charts(0).single()
        assertEquals(io.matita.engine.sheet.FileChartKind.BAR, ch.kind)
        assertEquals("Ventas", ch.title)
        assertEquals(listOf("Peras", "Manzanas", "Uvas"), ch.categories)
        assertEquals(listOf("Cantidad", "Precio"), ch.names)
        assertEquals(listOf(3.0, 10.0, 2.0), ch.series[0])
        r.setCell(0, 1, 1, "7")
        assertEquals(7.0, r.charts(0).single().series[0][0])
        r.insertChart(0, CellRangeAddress(0, 3, 0, 1), io.matita.engine.sheet.FileChartKind.PIE, null)
        assertEquals(io.matita.engine.sheet.FileChartKind.PIE, reopen(r).charts(0)[1].kind)
    }

    /** Summary (pivot table): the preview and the formulas written on the new sheet agree, and follow the data. */
    @Test fun pivotSummaryWithFormulas() {
        val s = SheetSession.createNew("Ventas", es)
        listOf(
            listOf("Zona", "Mes", "Importe"),
            listOf("Norte", "Enero", "100"),
            listOf("Sur", "Enero", "50"),
            listOf("norte", "Febrero", "25"),
            listOf("Sur", "Febrero", "75"),
            listOf("", "Enero", "10"),
        ).forEachIndexed { r, row -> row.forEachIndexed { c, v -> if (v.isNotEmpty()) s.setCell(0, r, c, v) } }
        val range = CellRangeAddress(0, 5, 0, 2)
        val keys = s.pivotKeys(0, range, 0).map { it.label }
        assertEquals(listOf("Norte", "Sur", ""), keys)   // capitals don't split a group; the empty one last
        for (calc in io.matita.engine.sheet.PivotCalc.values()) {
            val spec = io.matita.engine.sheet.PivotSpec(range, 0, 1, 2, calc)
            val p = s.pivotPreview(0, spec)
            assertEquals(listOf("Enero", "Febrero").sorted(), p.colLabels!!.sorted())
            val idx = s.createPivot(0, spec, "Resumen", "Resumen", "(vacío)", "Total", "Suma")
            val sheetRows = p.rowLabels.size
            // Every number on the sheet equals the preview's.
            for (i in 0 until sheetRows) for (j in 0..p.colLabels!!.size) {
                val want = p.values[i][j]
                val got = s.cell(idx, 3 + i, 1 + j)
                if (want == null) assertEquals("", got.display) else assertEquals(calc.name + " r$i c$j " + got.input, want, got.display.replace(".", "").replace(',', '.').toDouble(), 0.01)
            }
            for (j in 0..p.colLabels!!.size) {
                val want = p.totals[j]!!
                assertEquals(calc.name + " total $j", want, s.cell(idx, 3 + sheetRows, 1 + j).display.replace(".", "").replace(',', '.').toDouble(), 0.01)
            }
            s.deleteSheet(idx)
        }
        val spec = io.matita.engine.sheet.PivotSpec(range, 0, null, 2, io.matita.engine.sheet.PivotCalc.SUM)
        val idx = s.createPivot(0, spec, "Resumen", "Resumen", "(vacío)", "Total", "Suma de Importe")
        assertEquals("125", s.cell(idx, 3, 1).display)   // Norte + norte
        assertEquals("(vacío)", s.cell(idx, 5, 0).display)
        assertEquals("10", s.cell(idx, 5, 1).display)
        assertEquals("260", s.cell(idx, 6, 1).display)
        s.setCell(0, 1, 2, "200")                          // the data changes: the summary follows
        assertEquals("225", s.cell(idx, 3, 1).display)
        val r = reopen(s)
        assertEquals("225", r.cell(1, 3, 1).display)
        assertTrue(r.workbook.getSheetAt(1).getRow(3).getCell(1).cellFormula.startsWith("SUMIFS("))   // shown as SUMAR.SI.CONJUNTO in Spanish
    }
}
