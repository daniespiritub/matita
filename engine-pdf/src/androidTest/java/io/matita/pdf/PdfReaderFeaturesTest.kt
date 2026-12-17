// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.pdf

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PdfReaderFeaturesTest {
    @Before fun init() = PdfTools.init(InstrumentationRegistry.getInstrumentation().targetContext)
    private fun libro() = InstrumentationRegistry.getInstrumentation().context.assets.open("libro.pdf")

    @Test fun linksOutlineAndTexts() {
        PdfTools.load(libro()).use { d ->
            val links = PdfTools.links(d, d.getPage(0))
            assertEquals("web and internal link", 2, links.size)
            assertEquals("https://example.org/", links.first { it.uri != null }.uri)
            assertEquals(9, links.first { it.page != null }.page)
            assertEquals(listOf(0, 4, 9), PdfTools.outline(d).map { it.page })
        }
        val texts = PdfTools.pageTexts(libro(), null)
        assertEquals(12, texts.size)
        assertTrue(texts[3].contains("Capitulo 4"))
    }
}
