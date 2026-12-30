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
data class PagePlan(val sourcePage: Int, val extraRotation: Int = 0, val crop: PageCrop? = null)

/**
 * The part of a page to keep, as fractions (0..1) of the page exactly as it is seen on screen
 * (its own turn and its current crop applied; origin top-left). Cropping only narrows what
 * readers show (CropBox): nothing is thrown away, so it can be undone with another crop.
 */
data class PageCrop(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val isWhole get() = left <= 0.001f && top <= 0.001f && right >= 0.999f && bottom >= 0.999f
}

/** A rectangle in PDF user space (points, origin bottom-left). */
data class PdfRect(val x: Float, val y: Float, val w: Float, val h: Float)

/** An annotation the viewer draws over the page: a highlight or a sticky note. */
/** [index] is the annotation's position in the page's annotation list (used to remove it). */
data class PdfMark(val kind: Kind, val rects: List<PdfRect>, val rgb: Int, val text: String?, val index: Int = -1, val style: MarkStyle = MarkStyle.HIGHLIGHT) {
    enum class Kind { HIGHLIGHT, NOTE }
}

/** How marked text looks: a marker over it, a line under it, or a line through it. */
enum class MarkStyle { HIGHLIGHT, UNDERLINE, STRIKE,
    /** Freehand pen: the "rects" are the points of one stroke (x, y; zero size), in PDF user space. */
    INK,
    /** Shapes drawn with a finger: the rect is the box (an arrow: two zero-size rects, start and end). */
    SQUARE, CIRCLE, ARROW,
    /** A white box over something (a corrector). It covers; it does not delete what is underneath. */
    COVER,
    /** Marks for filling in a paper form: the rect is the mark's square. */
    CHECK, CROSS, DOT, BOX,
    /** A rubber stamp (its text, e.g. "APROBADO\n30/12/2026") and a plain date. */
    STAMP, DATE;

    /** Drawn by dragging from one corner to the other (or from start to end). */
    val isShape get() = this == SQUARE || this == CIRCLE || this == ARROW || this == COVER
    /** Placed with a tap. */
    val isPlaced get() = this == CHECK || this == CROSS || this == DOT || this == BOX || this == STAMP || this == DATE
}

/** Line width of shapes, in points. */
const val SHAPE_WIDTH_PT = 1.6f

/** Width of the pen line, in points (about a ballpoint pen). */
const val INK_WIDTH_PT = 1.8f

/** A highlight to add: one rectangle per line, in PDF user space, with its colour (0xRRGGBB). */
data class PdfHighlight(val page: Int, val rects: List<PdfRect>, val rgb: Int, val style: MarkStyle = MarkStyle.HIGHLIGHT, val text: String? = null)

/** A link on a page: to a web address or to another page of the document. */
data class PdfLink(val rect: PdfRect, val uri: String?, val page: Int?)

/** An entry of the document's table of contents (bookmarks). */
data class OutlineItem(val title: String, val page: Int, val level: Int)

/** One character of a page's text: its box in PDF user space, and which word and line it belongs to (reading order). */
data class PdfGlyph(val text: String, val rect: PdfRect, val word: Int, val line: Int)

/** [label] is what the form shows the person (its tooltip), not its internal name; [options] for lists and radio groups. */
data class FormField(val name: String, val kind: Kind, val value: String, val readOnly: Boolean, val label: String = name.substringAfterLast('.'), val options: List<String> = emptyList()) {
    enum class Kind { TEXT, CHECKBOX, CHOICE, RADIO, OTHER }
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
                    p.crop?.takeUnless { it.isWhole }?.let { imported.cropBox = cropBox(imported.cropBox, imported.rotation, it) }
                    imported.rotation = ((imported.rotation + p.extraRotation) % 360 + 360) % 360
                }
                dst.save(out)
            }
        }
    }

    /** The new crop box, in user space, for [c] given as fractions of the page as seen (its own turn [rotation] applied). */
    fun cropBox(box: PDRectangle, rotation: Int, c: PageCrop): PDRectangle {
        val cx = box.lowerLeftX; val cy = box.lowerLeftY; val cw = box.width; val ch = box.height
        // Screen fraction (u right, v down) to user space, for each way the page can be turned.
        fun user(u: Float, v: Float): Pair<Float, Float> = when (((rotation % 360) + 360) % 360) {
            90 -> Pair(cx + v * cw, cy + u * ch)
            180 -> Pair(cx + (1 - u) * cw, cy + v * ch)
            270 -> Pair(cx + (1 - v) * cw, cy + (1 - u) * ch)
            else -> Pair(cx + u * cw, cy + (1 - v) * ch)
        }
        val a = user(c.left.coerceIn(0f, 1f), c.top.coerceIn(0f, 1f)); val b = user(c.right.coerceIn(0f, 1f), c.bottom.coerceIn(0f, 1f))
        val x0 = minOf(a.first, b.first); val y0 = minOf(a.second, b.second)
        return PDRectangle(x0, y0, maxOf(1f, maxOf(a.first, b.first) - x0), maxOf(1f, maxOf(a.second, b.second) - y0))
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
            // Without its own owner password the permissions would mean nothing (opening = owning):
            // a random one keeps "no printing" / "no copying" in force.
            val owner = ownerPassword?.takeIf { it.isNotEmpty() } ?: java.util.UUID.randomUUID().toString()
            val policy = StandardProtectionPolicy(owner, userPassword, ap)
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

    /**
     * Lines of a page joined back into paragraphs, as the text flows: a line break inside a sentence
     * becomes a space, a word split with a hyphen at the end of a line is joined, and a paragraph
     * ends after a blank line or a line that closes a sentence well short of the others.
     */
    fun paragraphs(pageText: String): List<String> {
        val lines = pageText.replace("\r", "").split('\n').map { it.trimEnd() }
        val full = lines.filter { it.isNotBlank() }.map { it.length }.sorted().let { if (it.isEmpty()) 0 else it[it.size * 3 / 4] }
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        fun flush() { if (cur.isNotBlank()) out += cur.toString().trim(); cur.setLength(0) }
        var prevShort = false
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) { flush(); prevShort = false; continue }
            // A short line without a full stop, followed by one starting with a capital: a title on its own.
            if (cur.isNotEmpty() && prevShort && line.first().isUpperCase() && cur.last() !in ",-") flush()
            prevShort = full > 0 && raw.length < full * 0.75 && line.last() !in ".,;:!?"
            if (cur.isNotEmpty()) {
                if (cur.endsWith("-") && cur.length > 1 && cur[cur.length - 2].isLetter() && line.first().isLowerCase()) cur.setLength(cur.length - 1)
                else cur.append(' ')
            }
            cur.append(line)
            val ends = line.last() in ".!?:;»\")”"
            if (ends && full > 0 && raw.length < full * 0.8) flush()
        }
        flush()
        return out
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
                // On a rotated page the picture is turned too, so it reads upright on screen.
                val rot = ((p.rotation % 360) + 360) % 360
                if (rot == 0) cs.drawImage(img, rect.x, rect.y, rect.w, rect.h)
                else {
                    val cx = rect.x + rect.w / 2; val cy = rect.y + rect.h / 2
                    val (w, h) = if (rot == 90 || rot == 270) rect.h to rect.w else rect.w to rect.h
                    cs.saveGraphicsState()
                    cs.transform(com.tom_roush.pdfbox.util.Matrix.getTranslateInstance(cx, cy))
                    cs.transform(com.tom_roush.pdfbox.util.Matrix.getRotateInstance(Math.toRadians(rot.toDouble()), 0f, 0f))
                    cs.drawImage(img, -w / 2, -h / 2, w, h)
                    cs.restoreGraphicsState()
                }
            }
            d.save(out)
        }
    }

    /**
     * Both sides of an ID card on one A4 page, each at the card's real size (85.6 × 54 mm, ID-1),
     * one above the other, as offices ask for a «copy of both sides». Photos taken upright are turned.
     */
    fun idCardPdf(front: () -> InputStream, back: () -> InputStream, out: OutputStream) {
        PDDocument().use { d ->
            val page = PDPage(PDRectangle.A4); d.addPage(page)
            val w = 85.6f / 25.4f * 72f; val h = 54f / 25.4f * 72f
            val x = (PDRectangle.A4.width - w) / 2
            val gap = 36f
            val top = PDRectangle.A4.height - 110f
            PDPageContentStream(d, page).use { cs ->
                listOf(front, back).forEachIndexed { i, open ->
                    var bmp = decodeBounded(open, 2000) ?: return@forEachIndexed
                    if (bmp.height > bmp.width) {
                        val m = android.graphics.Matrix().apply { postRotate(-90f) }
                        bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                    }
                    val img = JPEGFactory.createFromImage(d, bmp, 0.9f)
                    // Fitted inside the card's size, keeping the photo's shape.
                    val k = minOf(w / bmp.width, h / bmp.height)
                    val iw = bmp.width * k; val ih = bmp.height * k
                    val y = top - h - i * (h + gap)
                    cs.drawImage(img, x + (w - iw) / 2, y + (h - ih) / 2, iw, ih)
                }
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
                // Rotated pages: the text turns with the page so it reads upright on screen.
                val rot = ((d.getPage(page).rotation % 360) + 360) % 360
                if (rot == 0) cs.newLineAtOffset(x, y)
                else cs.setTextMatrix(com.tom_roush.pdfbox.util.Matrix.getRotateInstance(Math.toRadians(rot.toDouble()), x, y))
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
                for (idx in list.distinct().sortedDescending()) if (idx in annots.indices && removable(annots[idx])) annots.removeAt(idx)
                d.getPage(page).annotations = annots
            }
            for (it in items) {
                val page = it.page; val rects = it.rects; val rgb = it.rgb
                if (rects.isEmpty()) continue
                if (it.style == MarkStyle.INK) { d.getPage(page).annotations.add(inkAnnotation(d, rects, rgb, note)); continue }
                if (it.style.isShape || it.style.isPlaced) { d.getPage(page).annotations.add(markAnnotation(d, it)); continue }
                val a = PDAnnotationTextMarkup(when (it.style) {
                    MarkStyle.UNDERLINE -> PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE
                    MarkStyle.STRIKE -> PDAnnotationTextMarkup.SUB_TYPE_STRIKEOUT
                    else -> PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT
                })
                val minX = rects.minOf { it.x }; val minY = rects.minOf { it.y }
                val maxX = rects.maxOf { it.x + it.w }; val maxY = rects.maxOf { it.y + it.h }
                a.rectangle = PDRectangle(minX, minY, maxX - minX, maxY - minY)
                a.quadPoints = rects.flatMap { r -> listOf(r.x, r.y + r.h, r.x + r.w, r.y + r.h, r.x, r.y, r.x + r.w, r.y) }.toFloatArray()
                a.color = com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor(
                    floatArrayOf((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f),
                    com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE,
                )
                if (it.style == MarkStyle.HIGHLIGHT) a.constantOpacity = 0.4f
                if (note != null) a.contents = note
                a.constructAppearances(d)
                d.getPage(page).annotations.add(a)
            }
            d.save(out)
        }
    }

    private const val SUBTYPE_INK = "Ink"
    /** Which Matita mark an annotation is (other readers ignore this key). */
    private val MATITA_MARK = com.tom_roush.pdfbox.cos.COSName.getPDFName("MatitaMark")

    private fun removable(a: com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation) =
        a is PDAnnotationTextMarkup || a.subtype == SUBTYPE_INK || a is com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle ||
            a is com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLine || a is com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationRubberStamp

    private fun pdColor(rgb: Int) = com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor(
        floatArrayOf((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f),
        com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE,
    )

    /**
     * Shapes, a corrector box, form marks and stamps as real annotations: other PDF readers show them
     * (each carries its own appearance) and can move or delete them.
     */
    private fun markAnnotation(d: PDDocument, h: PdfHighlight): com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation {
        val r = h.rects.first()
        val border = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary().apply { width = SHAPE_WIDTH_PT }
        val a: com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation = when (h.style) {
            MarkStyle.SQUARE, MarkStyle.CIRCLE, MarkStyle.COVER -> {
                val sc = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle(
                    if (h.style == MarkStyle.CIRCLE) com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle.SUB_TYPE_CIRCLE
                    else com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle.SUB_TYPE_SQUARE)
                sc.rectangle = PDRectangle(r.x, r.y, r.w, r.h)
                if (h.style == MarkStyle.COVER) { sc.color = pdColor(0xFFFFFF); sc.interiorColor = pdColor(0xFFFFFF) } else sc.color = pdColor(h.rgb)
                sc.borderStyle = border
                sc.constructAppearances(d)
                sc
            }
            MarkStyle.ARROW -> {
                val e = h.rects.getOrElse(1) { r }
                val ln = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLine()
                ln.line = floatArrayOf(r.x, r.y, e.x, e.y)
                ln.endPointEndingStyle = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLine.LE_OPEN_ARROW
                val pad = 10f
                ln.rectangle = PDRectangle(minOf(r.x, e.x) - pad, minOf(r.y, e.y) - pad, kotlin.math.abs(e.x - r.x) + 2 * pad, kotlin.math.abs(e.y - r.y) + 2 * pad)
                ln.color = pdColor(h.rgb)
                ln.borderStyle = border
                ln.constructAppearances(d)
                ln
            }
            else -> {
                val st = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationRubberStamp()
                st.rectangle = PDRectangle(r.x, r.y, r.w, r.h)
                st.color = pdColor(h.rgb)
                if (h.text != null) st.contents = h.text
                st.appearance = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary().apply { setNormalAppearance(markAppearance(d, h, r.w, r.h)) }
                st
            }
        }
        a.cosObject.setName(MATITA_MARK, h.style.name)
        a.annotationFlags = 4 // printed
        return a
    }

    /** How a form mark, a stamp or a date looks, drawn in a box of [w] × [h] points. */
    private fun markAppearance(d: PDDocument, h: PdfHighlight, w: Float, h0: Float): com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream {
        val ap = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream(d)
        ap.bBox = PDRectangle(w, h0)
        ap.resources = com.tom_roush.pdfbox.pdmodel.PDResources()
        val r = (h.rgb shr 16 and 255) / 255f; val g = (h.rgb shr 8 and 255) / 255f; val b = (h.rgb and 255) / 255f
        PDPageContentStream(d, ap).use { cs ->
            cs.setStrokingColor(r, g, b); cs.setNonStrokingColor(r, g, b)
            val lw = (minOf(w, h0) * 0.12f).coerceIn(1.2f, 2.6f)
            cs.setLineWidth(lw); cs.setLineCapStyle(1); cs.setLineJoinStyle(1)
            when (h.style) {
                MarkStyle.CHECK -> { cs.moveTo(w * 0.15f, h0 * 0.5f); cs.lineTo(w * 0.4f, h0 * 0.2f); cs.lineTo(w * 0.88f, h0 * 0.85f); cs.stroke() }
                MarkStyle.CROSS -> { cs.moveTo(w * 0.18f, h0 * 0.18f); cs.lineTo(w * 0.82f, h0 * 0.82f); cs.moveTo(w * 0.18f, h0 * 0.82f); cs.lineTo(w * 0.82f, h0 * 0.18f); cs.stroke() }
                MarkStyle.DOT -> { circle(cs, w / 2, h0 / 2, minOf(w, h0) * 0.28f); cs.fill() }
                MarkStyle.BOX -> { cs.addRect(w * 0.12f, h0 * 0.12f, w * 0.76f, h0 * 0.76f); cs.stroke() }
                MarkStyle.DATE -> {
                    val size = h0 * 0.72f
                    cs.beginText(); cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, size)
                    cs.newLineAtOffset(1f, h0 * 0.24f); cs.showText(winAnsi(h.text.orEmpty())); cs.endText()
                }
                else -> { // STAMP: a frame with the words, and smaller lines under them (the date)
                    cs.setLineWidth(2f)
                    cs.addRect(1.5f, 1.5f, w - 3f, h0 - 3f); cs.stroke()
                    val lines = h.text.orEmpty().split('\n')
                    val big = stampTitleSize(h0, lines.size)
                    var y = h0 - 6f - big * 0.82f
                    lines.forEachIndexed { k, line ->
                        val size = if (k == 0) big else big * 0.55f
                        val font = if (k == 0) com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD else com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA
                        val tw = font.getStringWidth(winAnsi(line)) / 1000f * size
                        cs.beginText(); cs.setFont(font, size); cs.newLineAtOffset((w - tw) / 2, y); cs.showText(winAnsi(line)); cs.endText()
                        y -= (if (k == 0) size * 0.95f else size * 1.25f)
                    }
                }
            }
        }
        return ap
    }

    /** Size of a stamp's main word for a stamp [h] points tall with [lines] lines. */
    fun stampTitleSize(h: Float, lines: Int): Float = if (lines <= 1) h * 0.58f else h * 0.42f

    /** Box size (points) of a stamp with [text] whose main word is [titlePt] points. */
    fun stampSize(text: String, titlePt: Float = 16f): PdfRect {
        val lines = text.split('\n')
        val wTitle = com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(winAnsi(lines.first())) / 1000f * titlePt
        val wRest = lines.drop(1).maxOfOrNull { com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA.getStringWidth(winAnsi(it)) / 1000f * titlePt * 0.55f } ?: 0f
        val h = if (lines.size <= 1) titlePt / 0.58f else titlePt / 0.42f
        return PdfRect(0f, 0f, maxOf(wTitle, wRest) + 16f, h)
    }

    /** Width (points) of a date written at [sizePt]. */
    fun dateWidth(text: String, sizePt: Float): Float = com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA.getStringWidth(winAnsi(text)) / 1000f * sizePt + 2f

    /** Only characters the standard PDF fonts can write (accents of Spanish and Italian are fine). */
    private fun winAnsi(t: String) = t.map { c -> if (c.code < 256 || c == '€') c else '?' }.joinToString("")

    private fun circle(cs: PDPageContentStream, cx: Float, cy: Float, r: Float) {
        val k = 0.5523f * r
        cs.moveTo(cx + r, cy)
        cs.curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
        cs.curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
        cs.curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r)
        cs.curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
    }

    /**
     * A text watermark on every page (diagonal, light, written into the pages themselves so it
     * cannot be removed as easily as an annotation).
     */
    fun watermark(input: InputStream, password: String?, text: String, rgb: Int, opacity: Float, out: OutputStream) {
        load(input, password).use { d ->
            val font = com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD
            val t = winAnsi(text)
            for (page in d.pages) {
                val box = page.cropBox
                val diag = kotlin.math.hypot(box.width, box.height)
                val size = (diag * 0.75f / (font.getStringWidth(t) / 1000f).coerceAtLeast(1f)).coerceIn(18f, 160f)
                val tw = font.getStringWidth(t) / 1000f * size
                val gs = com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = opacity.coerceIn(0.05f, 1f) }
                PDPageContentStream(d, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.setGraphicsStateParameters(gs)
                    cs.setNonStrokingColor((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f)
                    val angle = kotlin.math.atan2(box.height, box.width)
                    val cx = box.lowerLeftX + box.width / 2; val cy = box.lowerLeftY + box.height / 2
                    val m = com.tom_roush.pdfbox.util.Matrix.getRotateInstance(angle.toDouble(), cx, cy)
                    m.translate(-tw / 2, -size * 0.35f)
                    cs.beginText(); cs.setFont(font, size); cs.setTextMatrix(m); cs.showText(t); cs.endText()
                }
            }
            d.save(out)
        }
    }

    /** A real Ink annotation (a pen stroke other PDF readers show and can delete). */
    private fun inkAnnotation(d: PDDocument, points: List<PdfRect>, rgb: Int, note: String?): com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup {
        val a = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup()
        a.cosObject.setName(com.tom_roush.pdfbox.cos.COSName.SUBTYPE, SUBTYPE_INK)
        a.setInkList(arrayOf(points.flatMap { listOf(it.x, it.y) }.toFloatArray()))
        val pad = INK_WIDTH_PT
        val minX = points.minOf { it.x } - pad; val minY = points.minOf { it.y } - pad
        a.rectangle = PDRectangle(minX, minY, points.maxOf { it.x } + pad - minX, points.maxOf { it.y } + pad - minY)
        a.color = com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor(
            floatArrayOf((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f),
            com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE,
        )
        a.borderStyle = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary().apply { width = INK_WIDTH_PT }
        if (note != null) a.contents = note
        a.constructAppearances(d)
        return a
    }

    /** The points of every stroke of an Ink annotation. */
    private fun inkStrokes(a: com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation): List<List<PdfRect>> {
        val list = a.cosObject.getDictionaryObject(com.tom_roush.pdfbox.cos.COSName.getPDFName("InkList")) as? com.tom_roush.pdfbox.cos.COSArray ?: return emptyList()
        return (0 until list.size()).mapNotNull { k ->
            val arr = list.getObject(k) as? com.tom_roush.pdfbox.cos.COSArray ?: return@mapNotNull null
            val nums = arr.toFloatArray()
            (0 until nums.size / 2).map { j -> PdfRect(nums[j * 2], nums[j * 2 + 1], 0f, 0f) }.takeIf { it.isNotEmpty() }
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
                val style = when (a.subtype) {
                    PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT -> MarkStyle.HIGHLIGHT
                    PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE -> MarkStyle.UNDERLINE
                    PDAnnotationTextMarkup.SUB_TYPE_STRIKEOUT -> MarkStyle.STRIKE
                    else -> return@mapNotNull null
                }
                val q = a.quadPoints
                val rects = if (q != null && q.size >= 8) (0 until q.size / 8).map { k ->
                    val xs = (0 until 4).map { q[k * 8 + it * 2] }; val ys = (0 until 4).map { q[k * 8 + it * 2 + 1] }
                    PdfRect(xs.min(), ys.min(), xs.max() - xs.min(), ys.max() - ys.min())
                } else listOfNotNull(a.rectangle?.let { PdfRect(it.lowerLeftX, it.lowerLeftY, it.width, it.height) })
                PdfMark(PdfMark.Kind.HIGHLIGHT, rects, rgb ?: 0xFFFF00, a.contents, index, style)
            }
            is PDAnnotationText -> a.rectangle?.let { r ->
                PdfMark(PdfMark.Kind.NOTE, listOf(PdfRect(r.lowerLeftX, r.lowerLeftY, r.width, r.height)), rgb ?: 0xFFD54F, a.contents, index)
            }
            is com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle -> a.rectangle?.let { r ->
                val cover = a.cosObject.getNameAsString(MATITA_MARK) == MarkStyle.COVER.name
                val style = if (cover) MarkStyle.COVER else if (a.subtype == com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle.SUB_TYPE_CIRCLE) MarkStyle.CIRCLE else MarkStyle.SQUARE
                PdfMark(PdfMark.Kind.HIGHLIGHT, listOf(PdfRect(r.lowerLeftX, r.lowerLeftY, r.width, r.height)), rgb ?: 0xC62828, a.contents, index, style)
            }
            is com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLine -> a.line?.takeIf { it.size >= 4 }?.let { l ->
                PdfMark(PdfMark.Kind.HIGHLIGHT, listOf(PdfRect(l[0], l[1], 0f, 0f), PdfRect(l[2], l[3], 0f, 0f)), rgb ?: 0xC62828, a.contents, index, MarkStyle.ARROW)
            }
            is com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationRubberStamp -> a.rectangle?.let { r ->
                val style = a.cosObject.getNameAsString(MATITA_MARK)?.let { n -> MarkStyle.entries.firstOrNull { it.name == n } } ?: MarkStyle.STAMP
                PdfMark(PdfMark.Kind.HIGHLIGHT, listOf(PdfRect(r.lowerLeftX, r.lowerLeftY, r.width, r.height)), rgb ?: 0xC62828,
                    a.contents ?: a.cosObject.getNameAsString(com.tom_roush.pdfbox.cos.COSName.NAME), index, style)
            }
            // Pen strokes (Matita's and other apps'): one mark per stroke, same annotation index so erasing removes the whole drawing.
            else -> if (a.subtype == SUBTYPE_INK) inkStrokes(a).map { pts -> PdfMark(PdfMark.Kind.HIGHLIGHT, pts, rgb ?: 0x1565C0, a.contents, index, MarkStyle.INK) } else null
        }
    }.flatMap { if (it is List<*>) it.filterIsInstance<PdfMark>() else listOf(it as PdfMark) }

    /** Links of a page: web addresses and jumps to other pages (internal destinations). */
    fun links(d: PDDocument, page: PDPage): List<PdfLink> = runCatching { page.annotations }.getOrDefault(emptyList())
        .filterIsInstance<com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink>().mapNotNull { a ->
            val r = a.rectangle ?: return@mapNotNull null
            val rect = PdfRect(r.lowerLeftX, r.lowerLeftY, r.width, r.height)
            runCatching {
                when (val act = a.action) {
                    is com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI -> PdfLink(rect, act.uri, null)
                    is com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo -> destPage(d, act.destination)?.let { PdfLink(rect, null, it) }
                    else -> destPage(d, a.destination)?.let { PdfLink(rect, null, it) }
                }
            }.getOrNull()
        }

    private fun destPage(d: PDDocument, dest: com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination?): Int? {
        val pd = when (dest) {
            is com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination -> dest
            is com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination ->
                d.documentCatalog.findNamedDestinationPage(dest)
            else -> null
        } ?: return null
        return pd.retrievePageNumber().takeIf { it >= 0 } ?: pd.page?.let { d.pages.indexOf(it) }?.takeIf { it >= 0 }
    }

    /** The document's bookmarks (table of contents), flattened with their depth. */
    fun outline(d: PDDocument): List<OutlineItem> {
        val out = mutableListOf<OutlineItem>()
        fun walk(node: com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode, level: Int) {
            for (item in node.children()) {
                val page = runCatching { destPage(d, item.destination) ?: (item.action as? com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo)?.let { destPage(d, it.destination) } }.getOrNull()
                if (page != null) out += OutlineItem(item.title.orEmpty().trim(), page, level)
                if (level < 4) walk(item, level + 1)
            }
        }
        runCatching { d.documentCatalog.documentOutline?.let { walk(it, 0) } }
        return out
    }

    /** The text of every page, reading the file once (for search). */
    fun pageTexts(input: InputStream, password: String?): List<String> = load(input, password).use { d ->
        val s = PDFTextStripper()
        (0 until d.numberOfPages).map { i -> runCatching { s.startPage = i + 1; s.endPage = i + 1; s.getText(d) }.getOrDefault("") }
    }

    /**
     * The characters of one page in reading order with their boxes, so the
     * viewer can highlight text like a marker (whole words, line by line)
     * instead of a rectangle. Empty for scanned pages without a text layer.
     */
    fun glyphs(input: InputStream, password: String?, page: Int): List<PdfGlyph> = load(input, password).use { d ->
        val out = ArrayList<PdfGlyph>()
        var word = 0; var line = 0
        // The text engine counts from the corner of the crop box; the viewer works in page space.
        val crop = d.getPage(page).cropBox
        val ox = crop.lowerLeftX; val oy = crop.lowerLeftY
        val stripper = object : PDFTextStripper() {
            override fun writeString(text: String, positions: MutableList<com.tom_roush.pdfbox.text.TextPosition>) {
                for (tp in positions) {
                    val t = tp.unicode ?: continue
                    if (t.isBlank()) { word++; continue }
                    glyphBox(tp)?.let { out += PdfGlyph(t, it.copy(x = it.x + ox, y = it.y + oy), word, line) }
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
            // The label a person reads: the field's tooltip, else its own name (not "form1[0].page1[0].field3").
            val label = f.alternateFieldName?.takeIf { it.isNotBlank() } ?: f.partialName?.takeIf { it.isNotBlank() } ?: f.fullyQualifiedName
            when (f) {
                is PDTextField -> FormField(f.fullyQualifiedName, FormField.Kind.TEXT, f.value.orEmpty(), f.isReadOnly, label)
                is PDCheckBox -> FormField(f.fullyQualifiedName, FormField.Kind.CHECKBOX, if (f.isChecked) "true" else "false", f.isReadOnly, label)
                is com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice ->
                    FormField(f.fullyQualifiedName, FormField.Kind.CHOICE, f.value.firstOrNull().orEmpty(), f.isReadOnly, label, f.optionsDisplayValues.ifEmpty { f.optionsExportValues })
                is com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton ->
                    FormField(f.fullyQualifiedName, FormField.Kind.RADIO, f.value.orEmpty(), f.isReadOnly, label, f.onValues.toList())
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
                    is com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice -> f.setValue(v)
                    is com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton -> f.setValue(v)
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
