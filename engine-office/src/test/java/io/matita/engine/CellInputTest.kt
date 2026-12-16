// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine

import io.matita.engine.sheet.CellInput
import io.matita.engine.sheet.Parsed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class CellInputTest {
    private val es = Locale("es", "ES"); private val it = Locale("it", "IT"); private val us = Locale.US; private val gb = Locale.UK

    private fun num(s: String, l: Locale) = (CellInput.parse(s, l) as? Parsed.Number)?.value

    @Test fun spanishNumbers() {
        assertEquals(1234.0, num("1.234", es)!!, 0.0)          // grouping, not 1.234
        assertEquals(1234.5, num("1.234,5", es)!!, 0.0)
        assertEquals(1234567.89, num("1.234.567,89", es)!!, 1e-9)
        assertEquals(1.5, num("1,5", es)!!, 0.0)
        assertEquals(2.5, num("2.5", es)!!, 0.0)              // phone keypad '.'
        assertEquals(-0.25, num("-0,25", es)!!, 0.0)
        assertEquals(1234.0, num("1.234", it)!!, 0.0)
    }

    @Test fun englishNumbers() {
        assertEquals(1234.0, num("1,234", us)!!, 0.0)
        assertEquals(1234.5, num("1,234.5", us)!!, 0.0)
        assertEquals(1.5, num("1.5", us)!!, 0.0)
        assertTrue(CellInput.parse("1,5", us) is Parsed.Text)
    }

    @Test fun codesStayText() {
        assertEquals(Parsed.Text("007"), CellInput.parse("007", es))
        assertEquals(Parsed.Text("4111111111111111"), CellInput.parse("4111111111111111", es)) // 16 digits
        assertEquals(Parsed.Text("123", forced = true), CellInput.parse("'123", es))
        assertEquals(0.0, num("0", es)!!, 0.0)
    }

    @Test fun percentAndMoney() {
        assertEquals(Parsed.Number(0.15, "0%"), CellInput.parse("15%", es))
        assertEquals(Parsed.Number(0.125, "0.00%"), CellInput.parse("12,5 %", es))
        val eur = CellInput.parse("12,50 €", es) as Parsed.Number
        assertEquals(12.5, eur.value, 0.0); assertTrue(eur.format!!.contains("€"))
        assertEquals(1200.0, (CellInput.parse("$1,200.00", us) as Parsed.Number).value, 0.0)
    }

    @Test fun dates() {
        val d = CellInput.parse("15/03/2025", es) as Parsed.DateTime
        assertEquals(45731.0, d.serial, 0.0); assertEquals("dd/mm/yyyy", d.format)
        assertEquals(45731.0, (CellInput.parse("3/15/2025", us) as Parsed.DateTime).serial, 0.0)
        assertEquals(45731.0, (CellInput.parse("15/03/2025", gb) as Parsed.DateTime).serial, 0.0)
        // Spanish as spoken in the US (and Latin America) writes the day first.
        assertEquals(45731.0, (CellInput.parse("15/03/2025", Locale("es", "US")) as Parsed.DateTime).serial, 0.0)
        assertEquals(1.234, (CellInput.parse("1.234", Locale("es", "US")) as Parsed.Number).value, 0.0) // '.' is the decimal there
        assertEquals(1234.5, (CellInput.parse("1,234.5", Locale("es", "MX")) as Parsed.Number).value, 0.0)
        assertEquals(45731.0, (CellInput.parse("2025-03-15", us) as Parsed.DateTime).serial, 0.0)
        assertEquals(45731.0, (CellInput.parse("15.03.2025", it) as Parsed.DateTime).serial, 0.0)
        assertEquals(45731.0, (CellInput.parse("15/3/25", es) as Parsed.DateTime).serial, 0.0)
        val t = CellInput.parse("14:30", es) as Parsed.DateTime
        assertEquals(14.5 / 24, t.serial, 1e-9); assertEquals("h:mm", t.format)
        val dt = CellInput.parse("15/03/2025 9:05", es) as Parsed.DateTime
        assertEquals(45731 + (9 * 60 + 5) / 1440.0, dt.serial, 1e-9)
        assertTrue(CellInput.parse("31/02/2025", es) is Parsed.Text) // no such day
        assertTrue(CellInput.parse("15/13/2025", es) is Parsed.Text)
    }

    @Test fun editingRoundTrips() {
        for (l in listOf(es, it, us, gb)) {
            for (v in listOf(1234.5, 0.1 + 0.2, -7.0, 1e20, 0.000000000012, 3.14159)) {
                val text = CellInput.numberText(v, l)
                assertEquals("$v in $l via '$text'", v, num(text, l)!!, Math.abs(v) * 1e-14)
            }
            val serial = 45731 + 0.75
            assertEquals(serial, (CellInput.parse(CellInput.dateText(serial, l), l) as Parsed.DateTime).serial, 1e-9)
            assertEquals(0.15, num(CellInput.percentText(0.15, l).dropLast(1), l)!! / 100, 1e-12)
        }
        assertEquals("0,3", CellInput.numberText(0.1 + 0.2, es))
        assertEquals("15/03/2025", CellInput.dateText(45731.0, es))
        assertEquals("3/15/2025", CellInput.dateText(45731.0, us))
    }

    @Test fun formulasAndBooleans() {
        assertEquals(Parsed.Formula("SUM(A1:A3)"), CellInput.parse("=SUM(A1:A3)", es))
        assertEquals(Parsed.Bool(true), CellInput.parse("verdadero", es))
        assertEquals(Parsed.Blank, CellInput.parse("", es))
        assertEquals(Parsed.Text("Hola"), CellInput.parse("Hola", es))
    }
}
