// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** One page of the output of [PdfTools.rearrange]. */
data class PagePlan(val sourcePage: Int, val extraRotation: Int = 0)

/** A rectangle in PDF user space (points, origin bottom-left). */
data class PdfRect(val x: Float, val y: Float, val w: Float, val h: Float)

/** An annotation the viewer draws over the page: a highlight or a sticky note. */
/** [index] is the annotation's position in the page's annotation list (used to remove it). */
data class PdfMark(val kind: Kind, val rects: List<PdfRect>, val rgb: Int, val text: String?, val index: Int = -1) {
    enum class Kind { HIGHLIGHT, NOTE }
}

/** A highlight to add: one rectangle per line, in PDF user space, with its colour (0xRRGGBB). */
data class PdfHighlight(val page: Int, val rects: List<PdfRect>, val rgb: Int)

/** One character of a page's text: its box in PDF user space, and which word and line it belongs to (reading order). */
data class PdfGlyph(val text: String, val rect: PdfRect, val word: Int, val line: Int)

data class FormField(val name: String, val kind: Kind, val value: String, val readOnly: Boolean) {
    enum class Kind { TEXT, CHECKBOX, OTHER }
}

/** Merging needs the password of the file at [index]. */
class PasswordNeededException(val index: Int) : Exception("Password needed for file " + index)

class WrongPasswordException : Exception("Wrong or missing password")

/**
 * Real PDF operations over PdfBox-Android. Every function reads a whole
 * document and writes a new one: the source file is never modified in place,
 * so a failure cannot corrupt the user's original.
 *
 * Large documents use a temp-file backed buffer (see [memory]) instead of the
 * heap so low-end phones do not run out of memory.
 */
object PdfTools {

    private var cacheDir: File? = null

    /** Must be called once (Application.onCreate). */
    fun init(context: Context) {
        PDFBoxResourceLoader.init(context.applicationContext)
        cacheDir = File(context.cacheDir, "pdfbox").apply { mkdirs() }
    }

    private fun memory(): MemoryUsageSetting =
        cacheDir?.let { MemoryUsageSetting.setupMixed(32L * 1024 * 1024).setTempDir(it) }
            ?: MemoryUsageSetting.setupMainMemoryOnly()

    fun load(input: InputStream, password: String? = null): PDDocument = try {
        PDDocument.load(input, password ?: "", memory())
    } catch (e: InvalidPasswordException) {
        throw WrongPasswordException()
    }

    fun isEncrypted(input: InputStream): Boolean = try {
        PDDocument.load(input, "", memory()).use { it.isEncrypted }
    } catch (e: InvalidPasswordException) {
        true
    }

    fun pageCount(input: InputStream, password: String? = null): Int = load(input, password).use { it.numberOfPages }

    /**
     * Joins PDFs in order. A file with a password is opened with its entry in [passwords]
     * (same index); without the right one, [PasswordNeededException] says which file it is.
     */
    fun merge(inputs: List<() -> InputStream>, out: OutputStream, passwords: List<String?> = emptyList()) {
        val m = PDFMergerUtility()
        inputs.forEachIndexed { i, open ->
            val pw = passwords.getOrNull(i)
            val encrypted = isEncrypted(open())
            if (!encrypted) { m.addSource(open()); return@forEachIndexed }
            // Encrypted (even with an owner password only): open it and merge a plain copy.
            val plain = try {
                load(open(), pw).use { d -> d.isAllSecurityToBeRemoved = true; java.io.ByteArrayOutputStream().also { d.save(it) }.toByteArray() }
            } catch (e: WrongPasswordException) { throw PasswordNeededException(i) }
            m.addSource(java.io.ByteArrayInputStream(plain))
        }
        m.destinationStream = out
        m.mergeDocuments(memory())
    }

    /** Key in the document information that marks a copy Matita made for one kind of change. */
    private const val COPY_KEY = "MatitaCopy"

    /** The kind of change this PDF is a Matita copy for ("annotated"…), or null if it is not one. */
    fun copyTag(input: InputStream, password: String?): String? =
        load(input, password).use { it.documentInformation.getCustomMetadataValue(COPY_KEY) }

    /** Writes [input] again marked as a Matita copy for [tag]. */
    fun tagCopy(input: InputStream, password: String?, tag: String, out: OutputStream) {
        load(input, password).use { d -> d.documentInformation.setCustomMetadataValue(COPY_KEY, tag); d.save(out) }
    }

    /**
     * Builds a new PDF from pages of the source: covers deleting, reordering,
     * rotating, extracting and duplicating pages with one primitive.
     */
    fun rearrange(input: InputStream, password: String?, plan: List<PagePlan>, out: OutputStream) {
        require(plan.isNotEmpty()) { "A PDF needs at least one page" }
        load(input, password).use { src ->
            PDDocument(memory()).use { dst ->
                dst.documentInformation = src.documentInformation
                for (p in plan) {
                    val imported = dst.importPage(src.getPage(p.sourcePage))
                    imported.rotation = ((imported.rotation + p.extraRotation) % 360 + 360) % 360
                }
                dst.save(out)
            }
        }
    }

    /** One output document per page. */
    fun split(input: InputStream, password: String?, outFor: (page: Int) -> OutputStream) {
        load(input, password).use { src ->
            for (i in 0 until src.numberOfPages) {
                PDDocument().use { d ->
                    d.importPage(src.getPage(i))
                    outFor(i).use { d.save(it) }
                }
            }
        }
    }

    /** AES-256 encryption. [allowPrint]/[allowCopy] are honoured by compliant readers only. */
    fun protect(input: InputStream, currentPassword: String?, userPassword: String, ownerPassword: String?, allowPrint: Boolean, allowCopy: Boolean, out: OutputStream) {
        load(input, currentPassword).use { d ->
            if (d.isEncrypted) d.isAllSecurityToBeRemoved = true
            val ap = AccessPermission().apply {
                setCanPrint(allowPrint)
                setCanExtractContent(allowCopy)
            }
            val policy = StandardProtectionPolicy(ownerPassword?.takeIf { it.isNotEmpty() } ?: userPassword, userPassword, ap)
            policy.encryptionKeyLength = 256
            d.protect(policy)
            d.save(out)
        }
    }

    /** Removes encryption. Requires the real password: this is not a password cracker. */
    fun unlock(input: InputStream, password: String, out: OutputStream) {
        load(input, password).use { d ->
            d.isAllSecurityToBeRemoved = true
            d.save(out)
        }
    }

    fun extractText(input: InputStream, password: String?, pages: IntRange? = null): String =
        load(input, password).use { d ->
            val s = PDFTextStripper()
            if (pages != null) { s.startPage = pages.first + 1; s.endPage = pages.last + 1 }
            s.getText(d)
        }

    /** Embedded raster images, in page order. */
    fun extractImages(input: InputStream, password: String?, onImage: (page: Int, index: Int, bitmap: Bitmap) -> Unit): Int {
        var count = 0
        load(input, password).use { d ->
            d.pages.forEachIndexed { pi, page -> collectImages(page.resources, mutableSetOf()) { img -> onImage(pi, count++, img) } }
        }
        return count
    }

    private fun collectImages(res: PDResources?, seen: MutableSet<COSName>, onImage: (Bitmap) -> Unit) {
        res ?: return
        for (name in res.xObjectNames) {
            val x = runCatching { res.getXObject(name) }.getOrNull() ?: continue
            when (x) {
                is PDImageXObject -> runCatching { x.image }.getOrNull()?.let(onImage)
                is com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject ->
                    if (seen.add(name)) collectImages(x.resources, seen, onImage)
            }
        }
    }

    /**
     * Creates a PDF with one page per image, each fitted on an A4 page (or the
     * image's own size when [fitA4] is false). JPEGs are embedded as-is.
     */
    fun imagesToPdf(images: List<() -> InputStream>, fitA4: Boolean, jpegQuality: Float, out: OutputStream) {
        PDDocument(memory()).use { d ->
            for (open in images) {
                val bmp = decodeBounded(open, 2480) ?: continue // ~300 dpi on A4
                val img = JPEGFactory.createFromImage(d, bmp, jpegQuality)
                bmp.recycle()
                val page = if (fitA4) {
                    if (img.width > img.height) PDPage(PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width)) else PDPage(PDRectangle.A4)
                } else PDPage(PDRectangle(img.width * 72f / 150f, img.height * 72f / 150f))
                d.addPage(page)
                val box = page.mediaBox
                val scale = minOf(box.width / img.width, box.height / img.height)
                val w = img.width * scale; val h = img.height * scale
                PDPageContentStream(d, page).use { cs -> cs.drawImage(img, (box.width - w) / 2, (box.height - h) / 2, w, h) }
            }
            d.save(out)
        }
    }

    /**
     * Re-encodes embedded images as smaller JPEGs. Only helps PDFs whose size
     * comes from images (scans, photos); text-only PDFs barely change, and the
     * UI reports the real before/after sizes.
     */
    fun compress(input: InputStream, password: String?, maxImageSide: Int, quality: Float, out: OutputStream) {
        load(input, password).use { d ->
            for (page in d.pages) recompress(d, page.resources, maxImageSide, quality, mutableSetOf())
            d.save(out)
        }
    }

    private fun recompress(d: PDDocument, res: PDResources?, maxSide: Int, quality: Float, seen: MutableSet<COSName>) {
        res ?: return
        for (name in res.xObjectNames.toList()) {
            val x = runCatching { res.getXObject(name) }.getOrNull() ?: continue
            if (x is com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject) {
                if (seen.add(name)) recompress(d, x.resources, maxSide, quality, seen)
                continue
            }
            if (x !is PDImageXObject) continue
            if (x.isStencil || x.cosObject.containsKey(COSName.SMASK)) continue // keep transparency intact
            val bmp = runCatching { x.image }.getOrNull() ?: continue
            // Logos, drawings and screenshots (few flat colours, stored losslessly) would come out
            // blurred as JPEG: leave them as they are. Only photos are recompressed.
            if (x.suffix != "jpg" && isGraphic(bmp)) { bmp.recycle(); continue }
            val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
            val scaled = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
            val replacement = JPEGFactory.createFromImage(d, scaled, quality)
            if (replacement.cosObject.length < x.cosObject.length) res.put(name, replacement)
            if (scaled !== bmp) scaled.recycle()
            bmp.recycle()
        }
    }

    /** True for flat-colour artwork (logos, diagrams): at most 64 colours in a 64×64 sample. */
    private fun isGraphic(bmp: Bitmap): Boolean {
        val s = Bitmap.createScaledBitmap(bmp, 64, 64, false)
        val px = IntArray(64 * 64).also { s.getPixels(it, 0, 64, 0, 0, 64, 64) }
        if (s !== bmp) s.recycle()
        return px.toSet().size <= 64
    }

    /**
     * Places a picture (a drawn handwritten signature, a stamp or a photo) on a
     * page. This is a visual signature, not a cryptographic digital signature.
     */
    fun stampImage(input: InputStream, password: String?, page: Int, rect: PdfRect, png: ByteArray, out: OutputStream) {
        load(input, password).use { d ->
            val p = d.getPage(page)
            val bmp = BitmapFactory.decodeByteArray(png, 0, png.size) ?: error("Unreadable image")
            val img = LosslessFactory.createFromImage(d, bmp) // keeps transparency
            bmp.recycle()
            PDPageContentStream(d, p, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                cs.drawImage(img, rect.x, rect.y, rect.w, rect.h)
            }
            d.save(out)
        }
    }

    /** Adds new text on top of a page (it does not edit text already in the PDF). */
    fun addText(input: InputStream, password: String?, page: Int, x: Float, y: Float, text: String, sizePt: Float, rgb: Int, out: OutputStream) {
        load(input, password).use { d ->
            val font = unicodeFont(d)
            PDPageContentStream(d, d.getPage(page), PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                cs.beginText()
                cs.setFont(font, sizePt)
                cs.setNonStrokingColor((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f)
                cs.setLeading(sizePt * 1.2f)
                cs.newLineAtOffset(x, y)
                text.split('\n').forEachIndexed { i, line ->
                    if (i > 0) cs.newLine()
                    cs.showText(line)
                }
                cs.endText()
            }
            d.save(out)
        }
    }

    /** A real highlight annotation (visible and removable in any PDF reader). */
    fun highlight(input: InputStream, password: String?, page: Int, rects: List<PdfRect>, rgb: Int, note: String?, out: OutputStream) =
        highlights(input, password, listOf(page to rects), rgb, note, out)

    /** Several highlights (one per page/rectangle list) saved in one go. */
    fun highlights(input: InputStream, password: String?, items: List<Pair<Int, List<PdfRect>>>, rgb: Int, note: String?, out: OutputStream,
                   remove: List<Pair<Int, Int>> = emptyList()) =
        highlights(input, password, items.map { (p, r) -> PdfHighlight(p, r, rgb) }, remove, note, out)

    /** Adds highlights (each with its own colour) and removes others, in one save. */
    fun highlights(input: InputStream, password: String?, items: List<PdfHighlight>, remove: List<Pair<Int, Int>>, note: String?, out: OutputStream) {
        load(input, password).use { d ->
            // Removals first, by (page, annotation index) as read by [marks]; highest index first per page.
            for ((page, list) in remove.groupBy({ it.first }, { it.second })) {
                val annots = d.getPage(page).annotations
                for (idx in list.distinct().sortedDescending()) if (idx in annots.indices && annots[idx] is PDAnnotationTextMarkup) annots.removeAt(idx)
                d.getPage(page).annotations = annots
            }
            for ((page, rects, rgb) in items) {
                if (rects.isEmpty()) continue
                val a = PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT)
                val minX = rects.minOf { it.x }; val minY = rects.minOf { it.y }
                val maxX = rects.maxOf { it.x + it.w }; val maxY = rects.maxOf { it.y + it.h }
                a.rectangle = PDRectangle(minX, minY, maxX - minX, maxY - minY)
                a.quadPoints = rects.flatMap { r -> listOf(r.x, r.y + r.h, r.x + r.w, r.y + r.h, r.x, r.y, r.x + r.w, r.y) }.toFloatArray()
                a.color = com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor(
                    floatArrayOf((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f),
                    com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE,
                )
                a.constantOpacity = 0.4f
                if (note != null) a.contents = note
                a.constructAppearances(d)
                d.getPage(page).annotations.add(a)
            }
            d.save(out)
        }
    }

    /**
     * Highlights and sticky notes of a page, in PDF user space. Android's
     * PdfRenderer does not draw annotations, so the viewer paints these itself.
     */
    fun marks(page: PDPage): List<PdfMark> = runCatching { page.annotations }.getOrDefault(emptyList()).withIndex().mapNotNull { (index, a) ->
        val rgb = a.color?.let { c -> runCatching { c.toRGB() }.getOrNull() }
        when (a) {
            is PDAnnotationTextMarkup -> {
                if (a.subtype != PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT) return@mapNotNull null
                val q = a.quadPoints
                val rects = if (q != null && q.size >= 8) (0 until q.size / 8).map { k ->
                    val xs = (0 until 4).map { q[k * 8 + it * 2] }; val ys = (0 until 4).map { q[k * 8 + it * 2 + 1] }
                    PdfRect(xs.min(), ys.min(), xs.max() - xs.min(), ys.max() - ys.min())
                } else listOfNotNull(a.rectangle?.let { PdfRect(it.lowerLeftX, it.lowerLeftY, it.width, it.height) })
                PdfMark(PdfMark.Kind.HIGHLIGHT, rects, rgb ?: 0xFFFF00, a.contents, index)
            }
            is PDAnnotationText -> a.rectangle?.let { r ->
                PdfMark(PdfMark.Kind.NOTE, listOf(PdfRect(r.lowerLeftX, r.lowerLeftY, r.width, r.height)), rgb ?: 0xFFD54F, a.contents, index)
            }
            else -> null
        }
    }

    /**
     * The characters of one page in reading order with their boxes, so the
     * viewer can highlight text like a marker (whole words, line by line)
     * instead of a rectangle. Empty for scanned pages without a text layer.
     */
    fun glyphs(input: InputStream, password: String?, page: Int): List<PdfGlyph> = load(input, password).use { d ->
        val out = ArrayList<PdfGlyph>()
        var word = 0; var line = 0
        val stripper = object : PDFTextStripper() {
            override fun writeString(text: String, positions: MutableList<com.tom_roush.pdfbox.text.TextPosition>) {
                for (tp in positions) {
                    val t = tp.unicode ?: continue
                    if (t.isBlank()) { word++; continue }
                    glyphBox(tp)?.let { out += PdfGlyph(t, it, word, line) }
                }
            }
            override fun writeWordSeparator() { word++ }
            override fun writeLineSeparator() { word++; line++ }
        }
        stripper.startPage = page + 1; stripper.endPage = page + 1
        stripper.getText(d)
        out
    }

    /** Box of a glyph from its rendering matrix (works for rotated text too). */
    private fun glyphBox(tp: com.tom_roush.pdfbox.text.TextPosition): PdfRect? {
        val m = tp.textMatrix
        val a = m.getValue(0, 0); val b = m.getValue(0, 1)
        val len = kotlin.math.hypot(a, b).takeIf { it > 0f } ?: return null
        val ux = a / len; val uy = b / len; val vx = -uy; val vy = ux
        val size = tp.fontSizeInPt.takeIf { it > 0f } ?: (tp.heightDir * 1.4f)
        val w = tp.widthDirAdj.takeIf { it > 0f } ?: (size * 0.5f)
        if (size <= 0f || !size.isFinite()) return null
        val ox = m.translateX + vx * (-0.22f * size); val oy = m.translateY + vy * (-0.22f * size)
        val xs = floatArrayOf(ox, ox + ux * w, ox + vx * size, ox + ux * w + vx * size)
        val ys = floatArrayOf(oy, oy + uy * w, oy + vy * size, oy + uy * w + vy * size)
        return PdfRect(xs.min(), ys.min(), xs.max() - xs.min(), ys.max() - ys.min())
    }

    /** A sticky-note comment at a point. */
    fun addComment(input: InputStream, password: String?, page: Int, x: Float, y: Float, text: String, author: String?, out: OutputStream) {
        load(input, password).use { d ->
            val a = PDAnnotationText()
            a.rectangle = PDRectangle(x, y, 20f, 20f)
            a.contents = text
            if (author != null) a.titlePopup = author
            a.name = PDAnnotationText.NAME_COMMENT
            a.constructAppearances(d)
            d.getPage(page).annotations.add(a)
            d.save(out)
        }
    }

    fun formFields(input: InputStream, password: String?): List<FormField> = load(input, password).use { d ->
        val form = d.documentCatalog.acroForm ?: return emptyList()
        form.fieldTree.mapNotNull { f: PDField ->
            when (f) {
                is PDTextField -> FormField(f.fullyQualifiedName, FormField.Kind.TEXT, f.value.orEmpty(), f.isReadOnly)
                is PDCheckBox -> FormField(f.fullyQualifiedName, FormField.Kind.CHECKBOX, if (f.isChecked) "true" else "false", f.isReadOnly)
                else -> null
            }
        }
    }

    fun fillForm(input: InputStream, password: String?, values: Map<String, String>, out: OutputStream) {
        load(input, password).use { d ->
            val form = d.documentCatalog.acroForm ?: error("No form")
            for ((name, v) in values) {
                when (val f = form.getField(name)) {
                    is PDTextField -> f.value = v
                    is PDCheckBox -> if (v == "true") f.check() else f.unCheck()
                }
            }
            d.save(out)
        }
    }

    /** Text document → simple PDF (used for TXT export; DOCX uses the app's layout renderer). */
    fun textToPdf(text: String, out: OutputStream, sizePt: Float = 11f) {
        PDDocument().use { d ->
            val font = unicodeFont(d)
            val margin = 56f
            val box = PDRectangle.A4
            val maxW = box.width - 2 * margin
            val lines = text.split('\n').flatMap { wrap(it, font, sizePt, maxW) }
            val perPage = ((box.height - 2 * margin) / (sizePt * 1.3f)).toInt()
            lines.chunked(perPage.coerceAtLeast(1)).ifEmpty { listOf(listOf("")) }.forEach { chunk ->
                val page = PDPage(box); d.addPage(page)
                PDPageContentStream(d, page).use { cs ->
                    cs.beginText(); cs.setFont(font, sizePt); cs.setLeading(sizePt * 1.3f)
                    cs.newLineAtOffset(margin, box.height - margin - sizePt)
                    chunk.forEach { cs.showText(it); cs.newLine() }
                    cs.endText()
                }
            }
            d.save(out)
        }
    }

    private fun wrap(line: String, font: PDFont, size: Float, maxW: Float): List<String> {
        if (line.isEmpty()) return listOf("")
        val out = mutableListOf<String>(); var cur = StringBuilder()
        for (word in line.split(' ')) {
            val trial = if (cur.isEmpty()) word else "$cur $word"
            if (font.getStringWidth(trial) / 1000 * size <= maxW) { cur = StringBuilder(trial) }
            else { if (cur.isNotEmpty()) out += cur.toString(); cur = StringBuilder(word) }
        }
        out += cur.toString()
        return out
    }

    /** A system TrueType font so non-Latin-1 text (e.g. “ ” € ő) can be written; Helvetica as fallback. */
    private fun unicodeFont(d: PDDocument): PDFont {
        val candidates = listOf("/system/fonts/Roboto-Regular.ttf", "/system/fonts/NotoSans-Regular.ttf", "/system/fonts/DroidSans.ttf")
        for (path in candidates) {
            val f = File(path)
            if (f.canRead()) runCatching { return PDType0Font.load(d, f) }
        }
        return PDType1Font.HELVETICA
    }

    private fun decodeBounded(open: () -> InputStream, maxSide: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0) return null
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > maxSide) sample *= 2
        val bmp = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val exif = runCatching { open().use { androidx.exifinterface.media.ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        if (exif == 0) return bmp
        val m = android.graphics.Matrix().apply { postRotate(exif.toFloat()) }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true).also { if (it !== bmp) bmp.recycle() }
    }

    fun toBytes(block: (OutputStream) -> Unit): ByteArray = ByteArrayOutputStream().also(block).toByteArray()
}
