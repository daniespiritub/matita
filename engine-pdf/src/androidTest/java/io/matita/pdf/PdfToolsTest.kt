// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.pdf

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class PdfToolsTest {
    @Before fun init() = PdfTools.init(InstrumentationRegistry.getInstrumentation().targetContext)

    private fun textPdf(vararg pages: String): ByteArray = PdfTools.toBytes { out ->
        PdfTools.textToPdf(pages.joinToString("\n") { it }, out)
    }.let { single ->
        // one page per string: build separately and merge
        if (pages.size == 1) single
        else PdfTools.toBytes { o -> PdfTools.merge(pages.map { p -> { ByteArrayInputStream(PdfTools.toBytes { PdfTools.textToPdf(p, it) }) } }, o) }
    }

    private fun s(b: ByteArray) = ByteArrayInputStream(b)

    @Test fun mergeRearrangeRotate() {
        val pdf = textPdf("Página uno", "Página dos", "Página tres")
        assertEquals(3, PdfTools.pageCount(s(pdf)))
        val out = PdfTools.toBytes { PdfTools.rearrange(s(pdf), null, listOf(PagePlan(2), PagePlan(0, 90)), it) }
        assertEquals(2, PdfTools.pageCount(s(out)))
        val text = PdfTools.extractText(s(out), null)
        assertTrue(text.indexOf("tres") < text.indexOf("uno"))
        PdfTools.load(s(out)).use { assertEquals(90, it.getPage(1).rotation) }
    }

    @Test fun glyphsFollowText() {
        val pdf = textPdf("Hola mundo\nsegunda línea")
        val g = PdfTools.glyphs(s(pdf), null, 0)
        assertEquals("Holamundosegundalínea", g.joinToString("") { it.text })
        assertEquals(4, g.map { it.word }.distinct().size)
        assertEquals(2, g.map { it.line }.distinct().size)
        // Reading order: left to right, then the next line lower on the page.
        assertTrue(g[1].rect.x > g[0].rect.x)
        assertTrue(g.last().rect.y < g.first().rect.y)
        assertTrue(g.all { it.rect.w > 0f && it.rect.h in 5f..30f })
        assertTrue(PdfTools.glyphs(s(PdfTools.toBytes { PdfTools.imagesToPdf(listOf({ s(ByteArrayOutputStream().also { Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()) }), true, 0.8f, it) }), null, 0).isEmpty())
    }

    @Test fun protectAndUnlock() {
        val pdf = textPdf("Secreto ñandú")
        val locked = PdfTools.toBytes { PdfTools.protect(s(pdf), null, "clave123", null, true, false, it) }
        assertTrue(PdfTools.isEncrypted(s(locked)))
        try { PdfTools.extractText(s(locked), "mala"); fail("wrong password accepted") } catch (e: WrongPasswordException) {}
        val open = PdfTools.toBytes { PdfTools.unlock(s(locked), "clave123", it) }
        assertTrue(!PdfTools.isEncrypted(s(open)))
        assertTrue(PdfTools.extractText(s(open), null).contains("Secreto ñandú"))
    }

    /** Regression: merging with a protected PDF looped on the password dialog forever. */
    @Test fun mergeWithPasswords() {
        val open = textPdf("Libre")
        val locked = PdfTools.toBytes { PdfTools.protect(s(textPdf("Cerrado")), null, "clave1", null, true, true, it) }
        try {
            PdfTools.merge(listOf({ s(open) }, { s(locked) }), ByteArrayOutputStream())
            fail("a protected file needs its password")
        } catch (e: PasswordNeededException) { assertEquals(1, e.index) } // says which file
        try {
            PdfTools.merge(listOf({ s(open) }, { s(locked) }), ByteArrayOutputStream(), listOf(null, "mala"))
            fail("wrong password accepted")
        } catch (e: PasswordNeededException) { assertEquals(1, e.index) }
        val merged = PdfTools.toBytes { PdfTools.merge(listOf({ s(open) }, { s(locked) }), it, listOf(null, "clave1")) }
        assertEquals(2, PdfTools.pageCount(s(merged)))
        assertTrue(!PdfTools.isEncrypted(s(merged)))
        assertTrue(PdfTools.extractText(s(merged), null).contains("Cerrado"))
    }

    /** Only copies Matita marked are edited in place; a file that merely has the same name is not. */
    @Test fun copyTags() {
        val pdf = textPdf("Contrato")
        assertEquals(null, PdfTools.copyTag(s(pdf), null))
        val tagged = PdfTools.toBytes { PdfTools.tagCopy(s(pdf), null, "anotado", it) }
        assertEquals("anotado", PdfTools.copyTag(s(tagged), null))
        // The mark survives further edits of the copy.
        val edited = PdfTools.toBytes { PdfTools.addComment(s(tagged), null, 0, 100f, 100f, "Ok", "Ana", it) }
        assertEquals("anotado", PdfTools.copyTag(s(edited), null))
    }

    /** Compressing must not turn logos and drawings (flat colours, lossless) into blurry JPEG. */
    @Test fun compressKeepsLogos() {
        val logo = Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            android.graphics.Canvas(this).drawCircle(150f, 150f, 120f, android.graphics.Paint().apply { color = Color.BLUE })
        }
        val png = ByteArrayOutputStream().also { logo.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val withLogo = PdfTools.toBytes { PdfTools.stampImage(s(textPdf("Factura")), null, 0, PdfRect(50f, 600f, 200f, 100f), png, it) }
        val small = PdfTools.toBytes { PdfTools.compress(s(withLogo), null, 400, 0.5f, it) }
        PdfTools.load(s(small)).use { d ->
            val res = d.getPage(0).resources
            val img = res.xObjectNames.map { res.getXObject(it) }.filterIsInstance<com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject>().single()
            assertEquals("png", img.suffix) // still lossless
            assertEquals(600, img.width)
        }
    }

    @Test fun penStrokes() {
        val pdf = textPdf("Hola")
        val stroke = listOf(PdfRect(100f, 500f, 0f, 0f), PdfRect(150f, 520f, 0f, 0f), PdfRect(200f, 490f, 0f, 0f))
        val inked = PdfTools.toBytes { PdfTools.highlights(s(pdf), null, listOf(PdfHighlight(0, stroke, 0x1A237E, MarkStyle.INK)), emptyList(), null, it) }
        val idx = PdfTools.load(s(inked)).use { d ->
            val a = d.getPage(0).annotations.single()
            assertEquals("Ink", a.subtype)
            assertTrue("has an appearance other readers draw", a.appearance?.normalAppearance != null)
            val m = PdfTools.marks(d.getPage(0)).single()
            assertEquals(MarkStyle.INK, m.style)
            assertEquals(0x1A237E, m.rgb)
            assertEquals(stroke, m.rects)
            m.index
        }
        // Erasing a stroke removes the annotation.
        val erased = PdfTools.toBytes { PdfTools.highlights(s(inked), null, emptyList(), listOf(0 to idx), null, it) }
        PdfTools.load(s(erased)).use { assertEquals(0, it.getPage(0).annotations.size) }
    }

    @Test fun imagesSignatureAnnotations() {
        val bmp = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val png = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val pdf = PdfTools.toBytes { PdfTools.imagesToPdf(listOf({ s(png) }, { s(png) }), true, 0.85f, it) }
        assertEquals(2, PdfTools.pageCount(s(pdf)))
        var found = 0
        PdfTools.extractImages(s(pdf), null) { _, _, _ -> found++ }
        assertEquals(2, found)
        val signed = PdfTools.toBytes { PdfTools.stampImage(s(pdf), null, 0, PdfRect(50f, 50f, 120f, 60f), png, it) }
        val withText = PdfTools.toBytes { PdfTools.addText(s(signed), null, 1, 72f, 700f, "Firmado: Ana “Pérez” €", 14f, 0x000000, it) }
        assertTrue(PdfTools.extractText(s(withText), null).contains("Pérez"))
        val hl = PdfTools.toBytes { PdfTools.highlight(s(withText), null, 1, listOf(PdfRect(72f, 695f, 200f, 18f)), 0xFFFF00, "nota", it) }
        val cm = PdfTools.toBytes { PdfTools.addComment(s(hl), null, 0, 300f, 500f, "Revisar", "Ana", it) }
        PdfTools.load(s(cm)).use { d ->
            assertEquals(1, d.getPage(1).annotations.size)
            assertEquals("Revisar", d.getPage(0).annotations.first().contents)
            // The viewer draws these itself (PdfRenderer skips annotations): read them back.
            val hlMark = PdfTools.marks(d.getPage(1)).single()
            assertEquals(PdfMark.Kind.HIGHLIGHT, hlMark.kind)
            assertEquals(0xFFFF00, hlMark.rgb)
            assertEquals(PdfRect(72f, 695f, 200f, 18f), hlMark.rects.single())
            assertEquals(PdfMark.Kind.NOTE, PdfTools.marks(d.getPage(0)).single().kind)
        }
        // Remove the saved highlight and add a new one in the same save.
        val idx = PdfTools.load(s(cm)).use { PdfTools.marks(it.getPage(1)).single().index }
        val edited = PdfTools.toBytes { PdfTools.highlights(s(cm), null, listOf(1 to listOf(PdfRect(72f, 600f, 100f, 18f))), 0xFFFF00, null, it, remove = listOf(1 to idx)) }
        PdfTools.load(s(edited)).use { d ->
            assertEquals(PdfRect(72f, 600f, 100f, 18f), PdfTools.marks(d.getPage(1)).single().rects.single())
            assertEquals(1, d.getPage(0).annotations.size) // the note is untouched
        }
        // Each highlight keeps its own colour.
        val colored = PdfTools.toBytes { PdfTools.highlights(s(cm), null, listOf(PdfHighlight(0, listOf(PdfRect(72f, 500f, 50f, 18f)), 0x8EF0A0), PdfHighlight(0, listOf(PdfRect(72f, 450f, 50f, 18f)), 0xFF9ECF)), emptyList(), null, it) }
        PdfTools.load(s(colored)).use { d ->
            val hl = PdfTools.marks(d.getPage(0)).filter { it.kind == PdfMark.Kind.HIGHLIGHT }
            assertEquals(listOf(0x8EF0A0, 0xFF9ECF), hl.map { it.rgb })
        }
        // Photo-like content (noise) to exercise compression realistically.
        val rnd = java.util.Random(1)
        val noisy = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        val px = IntArray(1600 * 1200) { Color.rgb(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)) }
        noisy.setPixels(px, 0, 1600, 0, 0, 1600, 1200)
        val jpg = ByteArrayOutputStream().also { noisy.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        val photoPdf = PdfTools.toBytes { PdfTools.imagesToPdf(listOf({ s(jpg) }), true, 0.95f, it) }
        val small = PdfTools.toBytes { PdfTools.compress(s(photoPdf), null, 800, 0.5f, it) }
        assertTrue("compress should shrink a photo PDF (${photoPdf.size} -> ${small.size})", small.size < photoPdf.size / 2)
    }
}
