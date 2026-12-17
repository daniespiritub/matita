// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine

import io.matita.engine.sheet.FormulaLocale
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class FormulaLocaleTest {
    private val es = Locale("es", "ES"); private val esUS = Locale("es", "US"); private val it = Locale("it", "IT"); private val en = Locale.US

    @Test fun spanishFromSpain() {
        assertEquals("SUM(A1:A3,2.5)", FormulaLocale.toEngine("SUMA(A1:A3;2,5)", es))
        assertEquals("IF(B2>1,\"sí; no\",FALSE)", FormulaLocale.toEngine("SI(B2>1;\"sí; no\";FALSO)", es))
        assertEquals("SUMA(A1:A3;2,5)", FormulaLocale.fromEngine("SUM(A1:A3,2.5)", es))
        assertEquals("SUM(A1,B1)", FormulaLocale.toEngine("sum(A1;B1)".uppercase(), es))
        assertEquals("YEAR(TODAY())", FormulaLocale.toEngine("AÑO(HOY())", es))
        assertEquals("VLOOKUP(A2,'Hoja 2'!A:B,2,FALSE)", FormulaLocale.toEngine("BUSCARV(A2;'Hoja 2'!A:B;2;FALSO)", es))
    }

    @Test fun spanishWithDecimalPoint() { // Latin America and the US: ',' separates, '.' is decimal
        assertEquals("SUM(A1:A3,2.5)", FormulaLocale.toEngine("SUMA(A1:A3,2.5)", esUS))
        assertEquals("SUMA(A1:A3,2.5)", FormulaLocale.fromEngine("SUM(A1:A3,2.5)", esUS))
    }

    @Test fun italianAndEnglish() {
        assertEquals("COUNTIF(A:A,\">5\")", FormulaLocale.toEngine("CONTA.SE(A:A;\">5\")", it))
        assertEquals("SOMMA.PIÙ.SE(C:C;A:A;1,5)", FormulaLocale.fromEngine("SUMIFS(C:C,A:A,1.5)", it))
        assertEquals("SUM(A1,B$2)*1E-3", FormulaLocale.toEngine("SUM(A1,B$2)*1E-3", en))
        assertEquals("SUM(A1,B$2)*1E-3", FormulaLocale.fromEngine("SUM(A1,B$2)*1E-3", en))
    }

    @Test fun suggestions() {
        assertEquals(listOf("SUMA", "SUMAR.SI", "SUMAR.SI.CONJUNTO"), FormulaLocale.matching("sum", es).map { it.name(es) })
        assertEquals("SUMA(número1; [número2]; …)", FormulaLocale.signature(FormulaLocale.FUNCTIONS.first(), es))
    }
}
