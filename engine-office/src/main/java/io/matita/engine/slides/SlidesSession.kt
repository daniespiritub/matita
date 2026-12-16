// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.slides

import org.apache.poi.sl.usermodel.PictureData
import org.apache.poi.sl.usermodel.Placeholder
import org.apache.poi.xslf.usermodel.SlideLayout
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xslf.usermodel.XSLFAutoShape
import org.apache.poi.xslf.usermodel.XSLFGroupShape
import org.apache.poi.xslf.usermodel.XSLFPictureShape
import org.apache.poi.xslf.usermodel.XSLFRelation
import org.apache.poi.xslf.usermodel.XSLFShape
import org.apache.poi.xslf.usermodel.XSLFSheet
import org.apache.poi.xslf.usermodel.XSLFSlide
import org.apache.poi.xslf.usermodel.XSLFTextShape
import org.apache.xmlbeans.XmlCursor
import org.apache.xmlbeans.XmlObject
import org.openxmlformats.schemas.drawingml.x2006.main.STShapeType
import org.openxmlformats.schemas.presentationml.x2006.main.CTShape
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import javax.xml.namespace.QName

/** Position in EMU (914400 per inch), as stored in the file. */
data class Box(val x: Long, val y: Long, val w: Long, val h: Long)

enum class ShapeKind { TEXT, PICTURE, SHAPE, OTHER }

data class SlideShape(
    val id: Int,
    val kind: ShapeKind,
    val box: Box?,
    val paragraphs: List<String>,
    val fontSizePt: Float?,
    val bold: Boolean,
    /** 0xRRGGBB when the file states an explicit RGB colour. */
    val textColor: Int?,
    val fill: Int?,
    val isTitle: Boolean,
    val isBulleted: Boolean,
    val geometry: String?,
    val image: ByteArray? = null,
) {
    override fun equals(other: Any?) = other is SlideShape && other.id == id && other.paragraphs == paragraphs && other.box == box
    override fun hashCode() = id
}

data class SlideView(
    val index: Int,
    val shapes: List<SlideShape>,
    val background: Int?,
    val hasTransition: Boolean,
    val notes: String,
)

enum class NewSlideLayout { TITLE, TITLE_AND_CONTENT, TITLE_ONLY, BLANK }

/**
 * A PPTX presentation backed by Apache POI's XSLF model.
 *
 * POI renders slides through java.awt, which Android does not have, so this
 * class never calls POI's drawing or anchor APIs: geometry is read from and
 * written to the XML directly, and the app draws its own approximate preview.
 */
class SlidesSession private constructor(private var ppt: XMLSlideShow) : AutoCloseable {

    val slideCount: Int get() = ppt.slides.size

    /** Slide size in EMU. */
    val size: Pair<Long, Long>
        get() = ppt.ctPresentation.sldSz.let { it.cx.toLong() to it.cy.toLong() }

    fun slide(index: Int): SlideView {
        val s = ppt.slides[index]
        val shapes = mutableListOf<SlideShape>()
        s.shapes.forEach { collect(s, it, null, shapes) }
        return SlideView(
            index = index,
            shapes = shapes,
            background = backgroundOf(s.xmlObject) ?: backgroundOf(s.slideLayout.xmlObject) ?: backgroundOf(s.slideMaster.xmlObject),
            hasTransition = s.xmlObject.isSetTransition,
            notes = s.notes?.let { n -> n.placeholders.filter { it.textType == Placeholder.BODY }.joinToString("\n") { it.text } }.orEmpty(),
        )
    }

    /** Replaces the text of a shape; the first run of each paragraph keeps its formatting. */
    fun setText(slide: Int, shapeId: Int, text: String) {
        val shape = findShape(ppt.slides[slide].shapes, shapeId) as? XSLFTextShape ?: return
        val lines = text.split('\n')
        val paras = shape.textParagraphs
        lines.forEachIndexed { i, line ->
            val p = paras.getOrNull(i) ?: shape.addNewTextParagraph().also { np ->
                paras.lastOrNull()?.xmlObject?.pPr?.let { np.xmlObject.pPr = it.copy() as org.openxmlformats.schemas.drawingml.x2006.main.CTTextParagraphProperties }
            }
            if (p.text == line && i < paras.size) return@forEachIndexed
            val runs = p.textRuns
            val template = runs.firstOrNull() ?: paras.firstOrNull()?.textRuns?.firstOrNull()
            if (runs.isNotEmpty()) {
                runs.first().setText(line)
                runs.drop(1).forEach { p.removeTextRun(it) }
            } else {
                val r = p.addNewTextRun()
                template?.xmlObject?.let { t -> (t as? org.openxmlformats.schemas.drawingml.x2006.main.CTRegularTextRun)?.rPr?.let { rp -> (r.xmlObject as org.openxmlformats.schemas.drawingml.x2006.main.CTRegularTextRun).rPr = rp.copy() as org.openxmlformats.schemas.drawingml.x2006.main.CTTextCharacterProperties } }
                r.setText(line)
            }
        }
        for (i in paras.size - 1 downTo lines.size) shape.removeTextParagraph(paras[i])
    }

    fun addSlide(layout: NewSlideLayout, after: Int = slideCount - 1): Int {
        val master = ppt.slideMasters.first()
        val wanted = when (layout) {
            NewSlideLayout.TITLE -> SlideLayout.TITLE
            NewSlideLayout.TITLE_AND_CONTENT -> SlideLayout.TITLE_AND_CONTENT
            NewSlideLayout.TITLE_ONLY -> SlideLayout.TITLE_ONLY
            NewSlideLayout.BLANK -> SlideLayout.BLANK
        }
        val l = master.getLayout(wanted) ?: master.slideLayouts.first()
        val s = ppt.createSlide(l)
        // POI copies the layout's prompt text ("Click to edit…") into the new
        // placeholders; real editors show it only as a hint, so clear it.
        s.placeholders.forEach { it.clearText() }
        val target = (after + 1).coerceIn(0, slideCount - 1)
        ppt.setSlideOrder(s, target)
        return target
    }

    fun duplicateSlide(index: Int): Int {
        val src = ppt.slides[index]
        val s = ppt.createSlide(src.slideLayout)
        s.importContent(src)
        ppt.setSlideOrder(s, index + 1)
        return index + 1
    }

    fun deleteSlide(index: Int) {
        if (slideCount > 1) ppt.removeSlide(index)
    }

    fun moveSlide(from: Int, to: Int) {
        ppt.setSlideOrder(ppt.slides[from], to.coerceIn(0, slideCount - 1))
    }

    fun setBackground(slide: Int, rgb: Int) {
        val cSld = ppt.slides[slide].xmlObject.cSld
        if (cSld.isSetBg) cSld.unsetBg()
        val bgPr = cSld.addNewBg().addNewBgPr()
        bgPr.addNewSolidFill().addNewSrgbClr().`val` = rgbBytes(rgb)
        bgPr.addNewEffectLst()
    }

    /**
     * Adds a text box at [box] (EMU) and returns its shape id. POI's createTextBox() sets the
     * anchor through java.awt, which Android lacks, so the XML is written directly.
     */
    fun addTextBox(slide: Int, box: Box, text: String): Int {
        val id = newShapeId(ppt.slides[slide])
        val sp = ppt.slides[slide].xmlObject.cSld.spTree.addNewSp()
        sp.addNewNvSpPr().apply {
            addNewCNvPr().apply { this.id = id.toLong(); name = "TextBox $id" }
            addNewCNvSpPr().txBox = true
            addNewNvPr()
        }
        writeXfrm(sp, box)
        sp.spPr.addNewPrstGeom().apply { prst = STShapeType.RECT; addNewAvLst() }
        sp.spPr.addNewNoFill()
        sp.addNewTxBody().apply {
            addNewBodyPr().apply { wrap = org.openxmlformats.schemas.drawingml.x2006.main.STTextWrappingType.SQUARE; addNewSpAutoFit() }
            addNewLstStyle()
            text.split('\n').forEach { line -> addNewP().apply { if (line.isNotEmpty()) addNewR().apply { addNewRPr(); t = line } } }
        }
        reload()
        return id
    }

    /** Adds a filled shape (rect, roundRect, ellipse…) that can also hold centred text. Written as XML (see [addTextBox]). */
    fun addShape(slide: Int, box: Box, geometry: String, fill: Int): Int {
        val id = newShapeId(ppt.slides[slide])
        val sp = ppt.slides[slide].xmlObject.cSld.spTree.addNewSp()
        sp.addNewNvSpPr().apply {
            addNewCNvPr().apply { this.id = id.toLong(); name = "Shape $id" }
            addNewCNvSpPr()
            addNewNvPr()
        }
        writeXfrm(sp, box)
        sp.spPr.addNewPrstGeom().apply { prst = STShapeType.Enum.forString(geometry) ?: STShapeType.RECT; addNewAvLst() }
        sp.spPr.addNewSolidFill().addNewSrgbClr().`val` = rgbBytes(fill)
        sp.addNewTxBody().apply {
            addNewBodyPr().apply { anchor = org.openxmlformats.schemas.drawingml.x2006.main.STTextAnchoringType.CTR }
            addNewLstStyle()
            addNewP().addNewPPr().algn = org.openxmlformats.schemas.drawingml.x2006.main.STTextAlignType.CTR
        }
        reload()
        return id
    }

    /** A shape id not used on the slide, groups included. */
    private fun newShapeId(s: XSLFSlide): Int {
        fun maxIn(shapes: List<XSLFShape>): Int = shapes.maxOfOrNull { if (it is XSLFGroupShape) maxOf(it.shapeId, maxIn(it.shapes)) else it.shapeId } ?: 1
        return maxIn(s.shapes) + 1
    }

    /** [box] is in slide coordinates, as [slide] reports it; shapes inside groups are converted back. */
    fun moveShape(slide: Int, shapeId: Int, box0: Box) {
        val (shape, group) = findWithGroup(ppt.slides[slide].shapes, shapeId, null) ?: return
        val box = group?.unmap(box0) ?: box0
        val obj = shape.xmlObject
        if (obj is CTShape) writeXfrm(obj, box)
        else if (obj is org.openxmlformats.schemas.presentationml.x2006.main.CTPicture) {
            val x = obj.spPr.xfrm ?: obj.spPr.addNewXfrm()
            (x.off ?: x.addNewOff()).apply { this.x = box.x; y = box.y }
            (x.ext ?: x.addNewExt()).apply { cx = box.w; cy = box.h }
        }
    }

    fun deleteShape(slide: Int, shapeId: Int) {
        val s = ppt.slides[slide]
        findShape(s.shapes, shapeId)?.let { s.removeShape(it) }
    }

    /**
     * Inserts a PNG/JPEG picture. POI's createPicture() resizes through java.awt,
     * so the p:pic element is written by hand and the deck is reloaded.
     */
    fun addPicture(slide: Int, data: ByteArray, isPng: Boolean, box: Box): Int {
        val pd = ppt.addPicture(data, if (isPng) PictureData.PictureType.PNG else PictureData.PictureType.JPEG)
        val s = ppt.slides[slide]
        val rel = s.addRelation(null, XSLFRelation.IMAGES, pd).relationship.id
        val tree = s.xmlObject.cSld.spTree
        val id = newShapeId(s)
        val pic = tree.addNewPic()
        pic.addNewNvPicPr().apply {
            addNewCNvPr().apply { this.id = id.toLong(); name = "Picture $id" }
            addNewCNvPicPr().addNewPicLocks().noChangeAspect = true
            addNewNvPr()
        }
        pic.addNewBlipFill().apply {
            addNewBlip().embed = rel
            addNewStretch().addNewFillRect()
        }
        pic.addNewSpPr().apply {
            addNewXfrm().apply {
                addNewOff().apply { x = box.x; y = box.y }
                addNewExt().apply { cx = box.w; cy = box.h }
            }
            addNewPrstGeom().apply { prst = STShapeType.RECT; addNewAvLst() }
        }
        reload()
        return id
    }

    fun save(out: OutputStream) = ppt.write(out)

    fun plainText(): String = ppt.slides.joinToString("\n\n") { s ->
        s.shapes.filterIsInstance<XSLFTextShape>().joinToString("\n") { it.text }
    }

    override fun close() = ppt.close()

    // ----------------------------------------------------------- internals

    private fun reload() {
        val bytes = ByteArrayOutputStream().also { ppt.write(it) }.toByteArray()
        ppt.close()
        ppt = XMLSlideShow(ByteArrayInputStream(bytes))
    }

    private fun findShape(shapes: List<XSLFShape>, id: Int): XSLFShape? {
        for (s in shapes) {
            if (s.shapeId == id) return s
            if (s is XSLFGroupShape) findShape(s.shapes, id)?.let { return it }
        }
        return null
    }

    /** The shape and the coordinate mapping of the groups it sits in. */
    private fun findWithGroup(shapes: List<XSLFShape>, id: Int, group: GroupMap?): Pair<XSLFShape, GroupMap?>? {
        for (s in shapes) {
            if (s.shapeId == id) return s to group
            if (s is XSLFGroupShape) {
                val gx = readXfrm(s.xmlObject, child = true)
                val map = readXfrm(s.xmlObject)?.let { outer -> gx?.let { GroupMap(outer, it, group) } } ?: group
                findWithGroup(s.shapes, id, map)?.let { return it }
            }
        }
        return null
    }

    private fun collect(slide: XSLFSlide, shape: XSLFShape, group: GroupMap?, out: MutableList<SlideShape>) {
        if (shape is XSLFGroupShape) {
            val gx = readXfrm(shape.xmlObject, child = true)
            val map = readXfrm(shape.xmlObject)?.let { outer -> gx?.let { GroupMap(outer, it, group) } } ?: group
            shape.shapes.forEach { collect(slide, it, map, out) }
            return
        }
        val raw = readXfrm(shape.xmlObject) ?: inheritedXfrm(slide, shape)
        val box = raw?.let { group?.map(it) ?: it }
        when (shape) {
            is XSLFTextShape -> {
                val firstRun = shape.textParagraphs.firstOrNull()?.textRuns?.firstOrNull()
                val ph = shape.textType
                out += SlideShape(
                    id = shape.shapeId,
                    kind = if (shape is XSLFAutoShape && geometry(shape.xmlObject) !in setOf(null, "rect")) ShapeKind.SHAPE else ShapeKind.TEXT,
                    box = box,
                    paragraphs = shape.textParagraphs.map { it.text },
                    fontSizePt = runCatching { firstRun?.fontSize?.toFloat() }.getOrNull(),
                    bold = runCatching { firstRun?.isBold ?: false }.getOrDefault(false),
                    textColor = firstRun?.xmlObject?.let { srgbIn(it, "rPr") },
                    fill = srgbIn(shape.xmlObject, "spPr"),
                    isTitle = ph == Placeholder.TITLE || ph == Placeholder.CENTERED_TITLE,
                    isBulleted = ph == Placeholder.BODY || ph == Placeholder.CONTENT,
                    geometry = geometry(shape.xmlObject),
                )
            }
            is XSLFPictureShape -> out += SlideShape(
                shape.shapeId, ShapeKind.PICTURE, box, emptyList(), null, false, null, null, false, false, null,
                image = runCatching { shape.pictureData?.data }.getOrNull(),
            )
            else -> out += SlideShape(shape.shapeId, ShapeKind.OTHER, box, emptyList(), null, false, null,
                srgbIn(shape.xmlObject, "spPr"), false, false, geometry(shape.xmlObject))
        }
    }

    private class GroupMap(val outer: Box, val child: Box, val parent: GroupMap?) {
        fun map(b: Box): Box {
            val sx = if (child.w == 0L) 1.0 else outer.w.toDouble() / child.w
            val sy = if (child.h == 0L) 1.0 else outer.h.toDouble() / child.h
            val m = Box(
                outer.x + ((b.x - child.x) * sx).toLong(), outer.y + ((b.y - child.y) * sy).toLong(),
                (b.w * sx).toLong(), (b.h * sy).toLong(),
            )
            return parent?.map(m) ?: m
        }

        /** The inverse of [map]: slide coordinates back to the group's own child coordinates. */
        fun unmap(b0: Box): Box {
            val b = parent?.unmap(b0) ?: b0
            val sx = if (child.w == 0L) 1.0 else outer.w.toDouble() / child.w
            val sy = if (child.h == 0L) 1.0 else outer.h.toDouble() / child.h
            return Box(
                child.x + ((b.x - outer.x) / sx).toLong(), child.y + ((b.y - outer.y) / sy).toLong(),
                (b.w / sx).toLong(), (b.h / sy).toLong(),
            )
        }
    }

    /** Placeholders usually take their position from the layout or master. */
    private fun inheritedXfrm(slide: XSLFSlide, shape: XSLFShape): Box? {
        val ph = phOf(shape.xmlObject) ?: return null
        for (sheet in listOf<XSLFSheet>(slide.slideLayout, slide.slideMaster)) {
            val match = sheet.shapes.firstOrNull { phOf(it.xmlObject)?.let { o -> o.first == ph.first && (ph.second == null || o.second == ph.second) } == true }
                ?: sheet.shapes.firstOrNull { phOf(it.xmlObject)?.first == ph.first }
                ?: sheet.shapes.firstOrNull { ph.second != null && phOf(it.xmlObject)?.second == ph.second }
            match?.let { m -> readXfrm(m.xmlObject)?.let { return it } }
        }
        return null
    }

    private fun phOf(obj: XmlObject): Pair<String, String?>? {
        val c = obj.newCursor()
        try {
            if (!c.toFirstChild()) return null // nvSpPr / nvPicPr / ...
            if (!c.toChild(NS_P, "nvPr")) return null
            if (!c.toChild(NS_P, "ph")) return null
            val type = c.getAttributeText(QName("type")) ?: "body"
            val idx = c.getAttributeText(QName("idx"))
            return type.let { if (it == "ctrTitle") "title" else it } to idx
        } finally {
            c.dispose()
        }
    }

    private fun readXfrm(obj: XmlObject, child: Boolean = false): Box? {
        val c = obj.newCursor()
        try {
            if (!c.toFirstChild()) return null
            do {
                val n = c.name?.localPart
                if (n == "spPr" || n == "grpSpPr") {
                    if (!c.toChild(NS_A, "xfrm")) return null
                    return boxAt(c, child)
                }
                if (n == "xfrm") return boxAt(c, child)
            } while (c.toNextSibling())
            return null
        } finally {
            c.dispose()
        }
    }

    private fun boxAt(c: XmlCursor, child: Boolean): Box? {
        val off = if (child) "chOff" else "off"
        val ext = if (child) "chExt" else "ext"
        c.push()
        val x: Long; val y: Long
        if (!c.toChild(NS_A, off)) { c.pop(); return null }
        x = c.getAttributeText(QName("x"))?.toLongOrNull() ?: 0
        y = c.getAttributeText(QName("y"))?.toLongOrNull() ?: 0
        c.pop()
        if (!c.toChild(NS_A, ext)) return null
        val w = c.getAttributeText(QName("cx"))?.toLongOrNull() ?: 0
        val h = c.getAttributeText(QName("cy"))?.toLongOrNull() ?: 0
        return Box(x, y, w, h)
    }

    private fun writeXfrm(ct: CTShape, box: Box) {
        val spPr = ct.spPr ?: ct.addNewSpPr()
        val x = spPr.xfrm ?: spPr.addNewXfrm()
        (x.off ?: x.addNewOff()).apply { this.x = box.x; y = box.y }
        (x.ext ?: x.addNewExt()).apply { cx = box.w; cy = box.h }
    }

    private fun geometry(obj: XmlObject): String? {
        val c = obj.newCursor()
        try {
            if (!c.toFirstChild()) return null
            do {
                if (c.name?.localPart == "spPr" && c.toChild(NS_A, "prstGeom")) return c.getAttributeText(QName("prst"))
            } while (c.toNextSibling())
            return null
        } finally {
            c.dispose()
        }
    }

    /** Reads <container><a:solidFill><a:srgbClr val=.../> directly under [container]. */
    private fun srgbIn(obj: XmlObject, container: String): Int? {
        val c = obj.newCursor()
        try {
            if (!c.toFirstChild()) return null
            do {
                if (c.name?.localPart == container &&
                    c.toChild(NS_A, "solidFill") && c.toChild(NS_A, "srgbClr")
                ) return c.getAttributeText(QName("val"))?.toIntOrNull(16)
            } while (c.toNextSibling())
            return null
        } finally {
            c.dispose()
        }
    }

    private fun backgroundOf(sheetXml: XmlObject): Int? {
        val c = sheetXml.newCursor()
        try {
            if (!c.toChild(NS_P, "cSld") || !c.toChild(NS_P, "bg") || !c.toChild(NS_P, "bgPr")) return null
            if (!c.toChild(NS_A, "solidFill") || !c.toChild(NS_A, "srgbClr")) return null
            return c.getAttributeText(QName("val"))?.toIntOrNull(16)
        } finally {
            c.dispose()
        }
    }

    companion object {
        private const val NS_A = "http://schemas.openxmlformats.org/drawingml/2006/main"
        private const val NS_P = "http://schemas.openxmlformats.org/presentationml/2006/main"

        private fun rgbBytes(rgb: Int) = byteArrayOf((rgb shr 16).toByte(), (rgb shr 8).toByte(), rgb.toByte())

        fun open(input: InputStream): SlidesSession = SlidesSession(XMLSlideShow(input))

        /** New deck (POI default 4:3 master) with a title slide; optional background colour as a simple template. */
        fun createNew(title: String, subtitle: String, background: Int? = null): SlidesSession {
            val ppt = XMLSlideShow()
            val s = SlidesSession(ppt)
            val layout = ppt.slideMasters.first().getLayout(SlideLayout.TITLE)
            val slide = ppt.createSlide(layout)
            slide.placeholders.getOrNull(0)?.text = title
            slide.placeholders.getOrNull(1)?.text = subtitle
            if (background != null) s.setBackground(0, background)
            return s
        }
    }
}
