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

    /** Shapes, corrector, form marks, stamps and dates: real annotations, read back with their kind, and erasable. */
    @Test fun shapesMarksAndStamps() {
        val pdf = textPdf("Hola")
        val box = PdfRect(100f, 500f, 60f, 40f)
        val items = listOf(
            PdfHighlight(0, listOf(box), 0xC62828, MarkStyle.SQUARE),
            PdfHighlight(0, listOf(box), 0xC62828, MarkStyle.CIRCLE),
            PdfHighlight(0, listOf(PdfRect(50f, 50f, 0f, 0f), PdfRect(200f, 120f, 0f, 0f)), 0x1565C0, MarkStyle.ARROW),
            PdfHighlight(0, listOf(box), 0xFFFFFF, MarkStyle.COVER),
            PdfHighlight(0, listOf(PdfRect(300f, 300f, 14f, 14f)), 0x1565C0, MarkStyle.CHECK),
            PdfHighlight(0, listOf(PdfRect(320f, 300f, 14f, 14f)), 0x1565C0, MarkStyle.CROSS),
            PdfHighlight(0, listOf(PdfRect(340f, 300f, 14f, 14f)), 0x1565C0, MarkStyle.DOT),
            PdfHighlight(0, listOf(PdfRect(360f, 300f, 14f, 14f)), 0x1565C0, MarkStyle.BOX),
            PdfHighlight(0, listOf(PdfRect(100f, 200f, 130f, 50f)), 0xC62828, MarkStyle.STAMP, "APROBADO\n30/12/2026"),
            PdfHighlight(0, listOf(PdfRect(100f, 150f, 70f, 14f)), 0x1A237E, MarkStyle.DATE, "30/12/2026"),
        )
        val out = PdfTools.toBytes { PdfTools.highlights(s(pdf), null, items, emptyList(), null, it) }
        val marks = PdfTools.load(s(out)).use { d ->
            assertTrue(d.getPage(0).annotations.all { it.appearance?.normalAppearance != null })
            PdfTools.marks(d.getPage(0))
        }
        assertEquals(items.map { it.style }, marks.map { it.style })
        assertEquals("APROBADO\n30/12/2026", marks.first { it.style == MarkStyle.STAMP }.text)
        assertEquals(listOf(PdfRect(50f, 50f, 0f, 0f), PdfRect(200f, 120f, 0f, 0f)), marks.first { it.style == MarkStyle.ARROW }.rects)
        // Everything can be erased again.
        val erased = PdfTools.toBytes { PdfTools.highlights(s(out), null, emptyList(), marks.map { 0 to it.index }, null, it) }
        PdfTools.load(s(erased)).use { assertEquals(0, it.getPage(0).annotations.size) }
    }

    /** The watermark is written into every page (its text can be found in the page). */
    @Test fun watermarkOnEveryPage() {
        val two = PdfTools.toBytes { PdfTools.textToPdf("unodos", it) }
        val pages = PdfTools.pageCount(s(two))
        val out = PdfTools.toBytes { PdfTools.watermark(s(two), null, "CONFIDENCIAL", 0xC62828, 0.2f, it) }
        val texts = PdfTools.pageTexts(s(out), null)
        assertEquals(pages, texts.size)
        // Diagonal text comes out letter by letter: compare without spaces and line breaks.
        assertTrue(texts.toString(), texts.all { t -> t.filter { !it.isWhitespace() }.contains("CONFIDENCIAL") })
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

    /** Text view: lines of a page flow back into paragraphs; titles and split words come out right. */
    @Test fun linesBecomeParagraphs() {
        val page = "Capítulo 1: El comienzo\n" +
            "La canción del pájaro suena en la mañana y se oye por todo el va-\n" +
            "lle mientras el sol sube despacio sobre las montañas del norte.\n" +
            "Fin del párrafo.\n" +
            "\n" +
            "Otro párrafo que empieza aquí y sigue en una segunda línea de\n" +
            "texto normal, sin nada especial que comentar más que esto."
        val p = PdfTools.paragraphs(page)
        org.junit.Assert.assertEquals("Capítulo 1: El comienzo", p[0])
        org.junit.Assert.assertTrue(p[1], p[1].contains(" valle mientras "))
        org.junit.Assert.assertTrue(p[1], p[1].endsWith("Fin del párrafo."))
        org.junit.Assert.assertEquals(3, p.size)
        org.junit.Assert.assertTrue(p[2].startsWith("Otro párrafo que empieza aquí y sigue en una segunda línea de texto normal"))
    }

    /** Crop: the kept part is measured on the page as seen, also on a page that is turned. */
    @Test fun cropKeepsThePartSeen() {
        val box = com.tom_roush.pdfbox.pdmodel.common.PDRectangle(0f, 0f, 600f, 800f)
        val c = PageCrop(0.1f, 0.25f, 0.5f, 1f)
        val r0 = PdfTools.cropBox(box, 0, c)
        org.junit.Assert.assertEquals(60f, r0.lowerLeftX, 0.01f); org.junit.Assert.assertEquals(0f, r0.lowerLeftY, 0.01f)
        org.junit.Assert.assertEquals(240f, r0.width, 0.01f); org.junit.Assert.assertEquals(600f, r0.height, 0.01f)
        // Turned a quarter: the screen's width is the page's height.
        val r90 = PdfTools.cropBox(box, 90, c)
        org.junit.Assert.assertEquals(150f, r90.lowerLeftX, 0.01f); org.junit.Assert.assertEquals(80f, r90.lowerLeftY, 0.01f)
        org.junit.Assert.assertEquals(450f, r90.width, 0.01f); org.junit.Assert.assertEquals(320f, r90.height, 0.01f)
        // Through rearrange: the file carries the crop box.
        val pdf = PdfTools.toBytes { o -> com.tom_roush.pdfbox.pdmodel.PDDocument().use { d -> d.addPage(com.tom_roush.pdfbox.pdmodel.PDPage(box)); d.save(o) } }
        val out = PdfTools.toBytes { PdfTools.rearrange(pdf.inputStream(), null, listOf(PagePlan(0, 0, c)), it) }
        PdfTools.load(out.inputStream()).use { d ->
            val cb = d.getPage(0).cropBox
            org.junit.Assert.assertEquals(240f, cb.width, 0.01f); org.junit.Assert.assertEquals(600f, cb.height, 0.01f)
            org.junit.Assert.assertEquals(800f, d.getPage(0).mediaBox.height, 0.01f)
        }
    }

    /** Both sides of an ID card on one A4 page, each the card's real size; an upright photo is turned. */
    @Test fun idCardOnOnePage() {
        fun jpeg(w: Int, h: Int, color: Int) = java.io.ByteArrayOutputStream().also { o -> android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, o) }.toByteArray()
        val front = jpeg(856, 540, 0xFF3366CC.toInt()); val back = jpeg(540, 856, 0xFFCC3333.toInt())
        val out = PdfTools.toBytes { PdfTools.idCardPdf({ front.inputStream() }, { back.inputStream() }, it) }
        PdfTools.load(out.inputStream()).use { d ->
            org.junit.Assert.assertEquals(1, d.numberOfPages)
            org.junit.Assert.assertEquals(595f, d.getPage(0).mediaBox.width, 1f)
            val names = d.getPage(0).resources.xObjectNames.toList()
            org.junit.Assert.assertEquals(2, names.size)
            // Both pictures stored landscape (the upright back was turned).
            names.forEach { n -> val img = d.getPage(0).resources.getXObject(n) as com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject; org.junit.Assert.assertTrue(img.width > img.height) }
        }
    }

    /** Editing printed text: the old words leave the file, the new ones take their place and look. */
    @Test fun editTextInPlace() {
        val pdf = PdfTools.toBytes { o ->
            com.tom_roush.pdfbox.pdmodel.PDDocument().use { d ->
                val p = com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle.A4); d.addPage(p)
                com.tom_roush.pdfbox.pdmodel.PDPageContentStream(d, p).use { cs ->
                    cs.beginText(); cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.TIMES_BOLD, 18f); cs.setNonStrokingColor(0.8f, 0f, 0f)
                    cs.newLineAtOffset(72f, 700f); cs.showText("Contrato de alquiler"); cs.endText()
                    cs.beginText(); cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12f); cs.setNonStrokingColor(0f, 0f, 0f)
                    cs.newLineAtOffset(72f, 660f); cs.showText("Fecha: 3 de marzo de 2026"); cs.endText()
                }
                d.save(o)
            }
        }
        val lines = PdfTextEdit.lines(pdf.inputStream(), null, 0)
        org.junit.Assert.assertEquals(lines.toString(), 2, lines.size)
        val title = lines.first { it.text.startsWith("Contrato") }
        org.junit.Assert.assertTrue(title.toString(), title.bold && title.serif && title.sizePt in 17.5f..18.5f)
        org.junit.Assert.assertTrue("red " + Integer.toHexString(title.rgb), (title.rgb shr 16) > 0xB0 && (title.rgb and 0xFFFF) < 0x2020)
        val date = lines.first { it.text.startsWith("Fecha") }
        val out = PdfTools.toBytes { r -> org.junit.Assert.assertTrue(PdfTextEdit.replace(pdf.inputStream(), null, 0, date.index, "Fecha: 15 de abril de 2026", r).removed) }
        val text = PdfTools.extractText(out.inputStream(), null)
        org.junit.Assert.assertTrue(text, text.contains("15 de abril de 2026"))
        org.junit.Assert.assertFalse(text, text.contains("3 de marzo"))
        org.junit.Assert.assertTrue(text, text.contains("Contrato de alquiler"))
        // In the same place: the new line is found where the old one was.
        val again = PdfTextEdit.lines(out.inputStream(), null, 0).first { it.text.startsWith("Fecha") }
        org.junit.Assert.assertEquals(date.rect.x, again.rect.x, 1f); org.junit.Assert.assertEquals(date.rect.y, again.rect.y, 1.5f)
        org.junit.Assert.assertEquals(12f, again.sizePt, 0.5f)
    }

    /** On a cropped page the letters are still found where they are drawn (highlighting and search). */
    @Test fun glyphsOnACroppedPage() {
        val pdf = PdfTools.toBytes { o ->
            com.tom_roush.pdfbox.pdmodel.PDDocument().use { d ->
                val p = com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(600f, 800f)); d.addPage(p)
                com.tom_roush.pdfbox.pdmodel.PDPageContentStream(d, p).use { cs ->
                    cs.beginText(); cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 20f); cs.newLineAtOffset(100f, 700f); cs.showText("Hola"); cs.endText()
                }
                p.cropBox = com.tom_roush.pdfbox.pdmodel.common.PDRectangle(50f, 400f, 500f, 400f)
                d.save(o)
            }
        }
        val g = PdfTools.glyphs(pdf.inputStream(), null, 0)
        assertEquals("H", g.first().text)
        assertTrue(g.first().rect.toString(), kotlin.math.abs(g.first().rect.x - 100f) < 3f)
        assertTrue(g.first().rect.toString(), g.first().rect.y in 690f..705f)
    }
}
