// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine

import io.matita.engine.sheet.SheetSession
import io.matita.engine.templates.Templates
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class TemplatesTest {
    /** Every starting document opens again in Matita, in each language, with its example text. */
    @Test fun everyTemplateOpens() {
        for (loc in listOf(Locale("es", "PE"), Locale.ITALY, Locale.UK)) for (id in Templates.Id.values()) {
            val bytes = Templates.build(id, loc)
            assertTrue("$id $loc empty", bytes.size > 1000)
            if (id.family == Templates.Family.TEXT) WordSession.open(bytes.inputStream()).use { s ->
                val text = s.read().blocks.filterIsInstance<WordBlock.Text>().flatMap { it.paragraphs }
                assertTrue("$id $loc has text", text.count { it.text.isNotBlank() } >= 8)
            } else SheetSession.open(bytes.inputStream(), loc).use { s ->
                assertTrue("$id $loc title", s.cell(0, 0, 0).display.isNotBlank())
            }
        }
    }

    /** The invoice and the budget add up by themselves, with formulas Excel understands. */
    @Test fun sheetsCalculate() {
        SheetSession.open(Templates.build(Templates.Id.INVOICE, Locale("es", "PE")).inputStream(), Locale("es", "PE")).use { s ->
            val found = (0..30).flatMap { r -> (0..4).map { c -> s.cell(0, r, c) } }
            assertTrue(found.any { it.input.startsWith("=SUM(") || it.input.startsWith("=SUMA(") })
            // 2 × 45 + 120 + 3 × 15,50 = 256,50; with 18 % tax: 302,67
            assertTrue(found.joinToString { it.display }, found.any { it.display.replace(" ", "").contains("302,67") || it.display.contains("302.67") })
        }
        SheetSession.open(Templates.build(Templates.Id.BUDGET, Locale.UK).inputStream(), Locale.UK).use { s ->
            val found = (0..30).flatMap { r -> (0..3).map { c -> s.cell(0, r, c) } }
            assertTrue(found.joinToString { it.display }, found.any { it.display.contains("490.00") })
        }
        assertEquals(Templates.Id.values().size, 8)
    }
}
