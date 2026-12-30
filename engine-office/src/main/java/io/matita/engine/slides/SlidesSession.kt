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

/** How one paragraph looks (size in points, colour 0xRRGGBB, align 0 left · 1 centre · 2 right · 3 justified). */
data class ParaLook(
    val sizePt: Float?, val bold: Boolean, val italic: Boolean, val color: Int?, val align: Int, val level: Int,
    val bullet: String?, val font: String?, val underline: Boolean = false,
)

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
    /** Turn in degrees, clockwise; mirrored left-right / top-bottom. */
    val rotation: Float = 0f, val flipH: Boolean = false, val flipV: Boolean = false,
    /** Outline colour and width in points (0 = no outline). */
    val line: Int? = null, val lineWidthPt: Float = 0f,
    /** The look of each paragraph (sizes, colours, alignment and bullets as the theme gives them). */
    val looks: List<ParaLook> = emptyList(),
    /** Vertical position of the text: 0 top, 1 middle, 2 bottom. */
    val anchor: Int = 0,
    /** Inner margins in EMU: left, top, right, bottom. */
    val insets: LongArray = longArrayOf(91440, 45720, 91440, 45720),
    /** "Shrink text on overflow" scale. */
    val fontScale: Float = 1f,
    val wrap: Boolean = true,
    /** Picture cropping: fractions cut from the left, top, right and bottom. */
    val crop: FloatArray? = null,
    /** A table: the text of each cell, column widths and row heights (EMU). */
    val table: List<List<String>>? = null, val colWidths: List<Long>? = null, val rowHeights: List<Long>? = null,
    /** The table uses a style with a header row and banded rows (Office's default look). */
    val tableHeader: Boolean = false, val tableBands: Boolean = false,
    /** "chart" or "diagram" for objects shown as a labelled box. */
    val objectKind: String? = null,
    /** From the master or layout (design): drawn, never selected. */
    val decor: Boolean = false,
    /** A chart: its kind, title, categories and series, as the file stores them. */
    val chart: io.matita.engine.sheet.SheetChart? = null,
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
    /** Gradient background: colours from first to last stop, and its angle in degrees. */
    val gradient: IntArray? = null, val gradientAngle: Float = 90f,
    /** Picture background. */
    val backgroundImage: ByteArray? = null,
    /** Design from the master and layout (logos, bands, lines), drawn under the slide's own shapes. */
    val decor: List<SlideShape> = emptyList(),
    val hidden: Boolean = false,
    /** The theme's first accent colour (tables with Office's style take it). */
    val accent: Int? = null,
)

enum class NewSlideLayout { TITLE, TITLE_AND_CONTENT, TITLE_ONLY, BLANK }

/** How a slide comes in when presenting (PowerPoint's own transitions, so other apps show them too). */
enum class SlideTransition { NONE, FADE, PUSH, WIPE, COVER, ZOOM }

/** Colours of a new presentation: background, text and the six accents (0xRRGGBB). */
data class DeckTheme(val background: Int, val text: Int, val accents: List<Int>)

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
        val th = theme(s)
        val shapes = mutableListOf<SlideShape>()
        s.shapes.forEach { collect(s, it, null, shapes, th) }
        // The design behind the slide: the master's and the layout's own shapes (not their placeholders).
        val decor = mutableListOf<SlideShape>()
        val layout = s.slideLayout
        if (runCatching { s.followMasterGraphics }.getOrDefault(true)) {
            if (runCatching { layout.followMasterGraphics }.getOrDefault(true))
                s.slideMaster.shapes.filter { phOf(it.xmlObject) == null }.forEach { collect(s, it, null, decor, th, decor = true) }
            layout.shapes.filter { phOf(it.xmlObject) == null }.forEach { collect(s, it, null, decor, th, decor = true) }
        }
        val bg = listOf<XSLFSheet>(s, layout, s.slideMaster).firstNotNullOfOrNull { sheet -> backgroundOf(sheet, th) }
        return SlideView(
            index = index,
            shapes = shapes,
            background = bg?.color ?: th.scheme("bg1"),
            hasTransition = s.xmlObject.isSetTransition,
            notes = s.notes?.let { n -> n.placeholders.filter { it.textType == Placeholder.BODY }.joinToString("\n") { it.text } }.orEmpty(),
            gradient = bg?.gradient, gradientAngle = bg?.angle ?: 90f, backgroundImage = bg?.image,
            decor = decor,
            hidden = s.xmlObject.isSetShow && !s.xmlObject.show,
            accent = th.scheme("accent1"),
        )
    }

    // ----------------------------------------------------------- theme

    /** The theme's colours and the master's colour map (bg1 → lt1, tx1 → dk1…). */
    private class Theme(val colors: Map<String, Int>, val map: Map<String, String>) {
        fun scheme(name: String?): Int? {
            if (name == null) return null
            val real = map[name] ?: when (name) { "bg1" -> "lt1"; "tx1" -> "dk1"; "bg2" -> "lt2"; "tx2" -> "dk2"; else -> name }
            return colors[real]
        }
    }

    private val themes = HashMap<Any, Theme>()

    private fun theme(slide: XSLFSlide): Theme {
        val master = slide.slideMaster
        return themes.getOrPut(master) {
            val colors = HashMap<String, Int>()
            runCatching {
                val clr = master.theme?.xmlObject?.let { sel(it, "./a:themeElements/a:clrScheme") }
                clr?.newCursor()?.let { c ->
                    try {
                        if (c.toFirstChild()) do {
                            val name = c.name.localPart
                            c.push()
                            if (c.toFirstChild()) {
                                val v = when (c.name.localPart) {
                                    "srgbClr" -> c.getAttributeText(QName("val"))?.toIntOrNull(16)
                                    "sysClr" -> c.getAttributeText(QName("lastClr"))?.toIntOrNull(16) ?: if (c.getAttributeText(QName("val")) == "window") 0xFFFFFF else 0
                                    else -> null
                                }
                                if (v != null) colors[name] = v
                            }
                            c.pop()
                        } while (c.toNextSibling())
                    } finally { c.dispose() }
                }
            }
            val map = HashMap<String, String>()
            runCatching {
                sel(master.xmlObject, "./p:clrMap")?.newCursor()?.let { c ->
                    try {
                        if (c.toFirstAttribute()) do { map[c.name.localPart] = c.textValue } while (c.toNextAttribute())
                    } finally { c.dispose() }
                }
            }
            Theme(colors, map)
        }
    }

    private fun sel(o: XmlObject, path: String): XmlObject? = runCatching { o.selectPath("$NSDECL $path").firstOrNull() }.getOrNull()

    /** The colour inside [holder] (srgbClr, schemeClr, sysClr, prstClr) with its changes (lighter, darker…). */
    private fun colorOf(holder: XmlObject?, th: Theme): Int? {
        holder ?: return null
        val c = holder.newCursor()
        try {
            if (!c.toFirstChild()) return null
            do {
                val base: Int = when (c.name?.localPart) {
                    "srgbClr" -> c.getAttributeText(QName("val"))?.toIntOrNull(16)
                    "schemeClr" -> th.scheme(c.getAttributeText(QName("val")))
                    "sysClr" -> c.getAttributeText(QName("lastClr"))?.toIntOrNull(16) ?: if (c.getAttributeText(QName("val")) == "window") 0xFFFFFF else 0
                    "prstClr" -> PRESET[c.getAttributeText(QName("val"))]
                    "scrgbClr" -> listOf("r", "g", "b").map { ((c.getAttributeText(QName(it))?.toIntOrNull() ?: 0) / 100000f * 255).toInt().coerceIn(0, 255) }.let { (r, g, b) -> (r shl 16) or (g shl 8) or b }
                    else -> null
                } ?: continue
                return withMods(base, c)
            } while (c.toNextSibling())
            return null
        } finally { c.dispose() }
    }

    /** lumMod / lumOff (in HSL), tint (towards white) and shade (towards black), as Office applies them. */
    private fun withMods(rgb: Int, c: XmlCursor): Int {
        var r = (rgb shr 16 and 255) / 255f; var g = (rgb shr 8 and 255) / 255f; var b = (rgb and 255) / 255f
        c.push()
        if (c.toFirstChild()) do {
            val v = (c.getAttributeText(QName("val"))?.toFloatOrNull() ?: 100000f) / 100000f
            when (c.name.localPart) {
                "lumMod", "lumOff" -> {
                    val hsl = hsl(r, g, b)
                    val l = if (c.name.localPart == "lumMod") hsl[2] * v else hsl[2] + v
                    val back = rgbOf(hsl[0], hsl[1], l.coerceIn(0f, 1f)); r = back[0]; g = back[1]; b = back[2]
                }
                "tint" -> { r += (1 - r) * (1 - v); g += (1 - g) * (1 - v); b += (1 - b) * (1 - v) }
                "shade" -> { r *= v; g *= v; b *= v }
            }
        } while (c.toNextSibling())
        c.pop()
        fun i(x: Float) = (x.coerceIn(0f, 1f) * 255 + 0.5f).toInt()
        return (i(r) shl 16) or (i(g) shl 8) or i(b)
    }

    private fun hsl(r: Float, g: Float, b: Float): FloatArray {
        val max = maxOf(r, g, b); val min = minOf(r, g, b); val l = (max + min) / 2
        if (max == min) return floatArrayOf(0f, 0f, l)
        val d = max - min
        val s = if (l > 0.5f) d / (2 - max - min) else d / (max + min)
        val h = when (max) { r -> (g - b) / d + (if (g < b) 6 else 0); g -> (b - r) / d + 2; else -> (r - g) / d + 4 } / 6
        return floatArrayOf(h, s, l)
    }

    private fun rgbOf(h: Float, s: Float, l: Float): FloatArray {
        if (s == 0f) return floatArrayOf(l, l, l)
        fun hue(p: Float, q: Float, t0: Float): Float { var t = t0; if (t < 0) t += 1; if (t > 1) t -= 1
            return when { t < 1f / 6 -> p + (q - p) * 6 * t; t < 0.5f -> q; t < 2f / 3 -> p + (q - p) * (2f / 3 - t) * 6; else -> p } }
        val q = if (l < 0.5f) l * (1 + s) else l + s - l * s; val p = 2 * l - q
        return floatArrayOf(hue(p, q, h + 1f / 3), hue(p, q, h), hue(p, q, h - 1f / 3))
    }

    private class Bg(val color: Int?, val gradient: IntArray?, val angle: Float, val image: ByteArray?)

    /** A sheet's own background: plain, gradient, picture, or a theme background reference. */
    private fun backgroundOf(sheet: XSLFSheet, th: Theme): Bg? {
        val bg = sel(sheet.xmlObject, "./p:cSld/p:bg") ?: return null
        sel(bg, "./p:bgPr/a:solidFill")?.let { return Bg(colorOf(it, th), null, 90f, null) }
        sel(bg, "./p:bgPr/a:gradFill")?.let { gf ->
            val stops = runCatching { gf.selectPath("$NSDECL ./a:gsLst/a:gs").mapNotNull { colorOf(it, th) } }.getOrDefault(emptyList())
            val ang = sel(gf, "./a:lin")?.newCursor()?.let { c -> try { c.getAttributeText(QName("ang"))?.toFloatOrNull()?.div(60000f) } finally { c.dispose() } } ?: 90f
            if (stops.isNotEmpty()) return Bg(stops.first(), stops.toIntArray(), ang, null)
        }
        sel(bg, "./p:bgPr/a:blipFill/a:blip")?.let { blip ->
            val id = blip.newCursor().let { c -> try { c.getAttributeText(QName(NS_R, "embed")) } finally { c.dispose() } }
            val data = runCatching { (sheet.getRelationById(id) as? org.apache.poi.xslf.usermodel.XSLFPictureData)?.data }.getOrNull()
            if (data != null) return Bg(null, null, 90f, data)
        }
        sel(bg, "./p:bgRef")?.let { return Bg(colorOf(it, th), null, 90f, null) }
        return null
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
        // The copy keeps the speaker notes and whether it is hidden.
        val notes = slide(index).notes
        if (notes.isNotBlank()) setNotes(index + 1, notes)
        if (src.xmlObject.isSetShow) ppt.slides[index + 1].xmlObject.show = src.xmlObject.show
        return index + 1
    }

    /** Speaker notes of a slide (created when the slide has none yet). */
    fun setNotes(slide: Int, text: String) {
        val notes = ppt.getNotesSlide(ppt.slides[slide])
        val body = notes.placeholders.firstOrNull { it.textType == Placeholder.BODY }
        if (body != null) { body.text = text; return }
        // A notes page without a body placeholder: a text box holds them.
        notes.createTextBox().text = text
    }

    /** Hidden slides stay in the file but are skipped when presenting. */
    /** Whether a slide is skipped when presenting, without reading the whole slide. */
    fun isHidden(index: Int): Boolean = ppt.slides.getOrNull(index)?.xmlObject?.let { it.isSetShow && !it.show } ?: false

    fun setHidden(slide: Int, hidden: Boolean) {
        val x = ppt.slides[slide].xmlObject
        if (hidden) x.show = false else if (x.isSetShow) x.unsetShow()
    }

    /**
     * The look of a shape's whole text: size (points), bold, italic, colour and alignment
     * (0 left, 1 centre, 2 right); null leaves that property as it is.
     */
    fun setTextStyle(slide: Int, shapeId: Int, sizePt: Float? = null, bold: Boolean? = null, italic: Boolean? = null, color: Int? = null, align: Int? = null) {
        val shape = findShape(ppt.slides[slide].shapes, shapeId) as? XSLFTextShape ?: return
        for (p in shape.textParagraphs) {
            if (align != null) p.textAlign = when (align) { 1 -> org.apache.poi.sl.usermodel.TextParagraph.TextAlign.CENTER; 2 -> org.apache.poi.sl.usermodel.TextParagraph.TextAlign.RIGHT; else -> org.apache.poi.sl.usermodel.TextParagraph.TextAlign.LEFT }
            for (r in p.textRuns) {
                if (sizePt != null) r.fontSize = sizePt.toDouble()
                if (bold != null) r.isBold = bold
                if (italic != null) r.isItalic = italic
                if (color != null) {
                    // Written as XML: POI's colour setter goes through java.awt.
                    val rPr = (r.xmlObject as? org.openxmlformats.schemas.drawingml.x2006.main.CTRegularTextRun)?.let { it.rPr ?: it.addNewRPr() } ?: continue
                    if (rPr.isSetSolidFill) rPr.unsetSolidFill()
                    rPr.addNewSolidFill().addNewSrgbClr().`val` = rgbBytes(color)
                }
            }
        }
    }

    /** Text style of a shape (for the editor's format bar): size, bold, italic, colour, alignment of its first run. */
    fun textStyle(slide: Int, shapeId: Int): ParaLook? = slide(slide).shapes.firstOrNull { it.id == shapeId }?.looks?.firstOrNull()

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

    /**
     * Adds a shape to the deck's design (the slide master): drawn behind every slide, never
     * selected or moved by mistake, as PowerPoint's own themes do. Takes effect once the file is
     * read again (save and open).
     */
    fun addDesignShape(box: Box, geometry: String, fill: Int) {
        val master = ppt.slideMasters.first()
        val tree = master.xmlObject.cSld.spTree
        val id = (master.shapes.maxOfOrNull { it.shapeId } ?: 1) + 100 + tree.sizeOfSpArray()
        val sp = tree.addNewSp()
        sp.addNewNvSpPr().apply {
            addNewCNvPr().apply { this.id = id.toLong(); name = "Design $id" }
            addNewCNvSpPr()
            addNewNvPr()
        }
        writeXfrm(sp, box)
        sp.spPr.addNewPrstGeom().apply { prst = STShapeType.Enum.forString(geometry) ?: STShapeType.RECT; addNewAvLst() }
        sp.spPr.addNewSolidFill().addNewSrgbClr().`val` = rgbBytes(fill)
        sp.spPr.addNewLn().addNewNoFill()
        // Behind the title and the text: first in the tree.
        val src = sp.newCursor(); val dst = tree.newCursor()
        try {
            dst.toFirstChild() // nvGrpSpPr
            dst.toNextSibling() // grpSpPr
            dst.toEndToken(); dst.toNextToken()
            src.moveXml(dst)
        } finally { src.dispose(); dst.dispose() }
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

    // ----------------------------------------------------------- transitions

    // p:transition's schema type is not in poi-ooxml-lite, so XPath (which loads it) cannot be used:
    // the slide's children are walked with a cursor instead.
    private val MC = "http://schemas.openxmlformats.org/markup-compatibility/2006"

    /** The p:transition elements of a slide: its own, or inside mc:AlternateContent (Choice/Fallback). */
    private fun transitionElements(x: XmlObject): List<XmlCursor> {
        val out = mutableListOf<XmlCursor>()
        val c = x.newCursor()
        try {
            if (!c.toFirstChild()) return out
            do {
                val n = c.name
                if (n.namespaceURI == NS_P && n.localPart == "transition") out += c.newCursor()
                else if (n.namespaceURI == MC && n.localPart == "AlternateContent") {
                    val a = c.newCursor()
                    if (a.toFirstChild()) do {
                        val b = a.newCursor()
                        if (b.toFirstChild()) do { if (b.name.namespaceURI == NS_P && b.name.localPart == "transition") out += b.newCursor() } while (b.toNextSibling())
                        b.dispose()
                    } while (a.toNextSibling())
                    a.dispose()
                }
            } while (c.toNextSibling())
        } finally { c.dispose() }
        return out
    }

    /** The slide's transition (also read from PowerPoint 2010+ effects, by their classic fallback). */
    fun transition(index: Int): SlideTransition {
        val x = ppt.slides.getOrNull(index)?.xmlObject ?: return SlideTransition.NONE
        val found = transitionElements(x)
        try {
            for (c in found.asReversed()) {
                if (!c.toFirstChild()) continue
                do {
                    val n = c.name
                    if (n.namespaceURI != NS_P) continue
                    return when (n.localPart) {
                        "fade", "dissolve", "cut" -> SlideTransition.FADE
                        "push", "pull" -> SlideTransition.PUSH
                        "cover" -> SlideTransition.COVER
                        "zoom", "circle", "diamond", "plus", "newsflash" -> SlideTransition.ZOOM
                        "wipe", "split", "strips", "blinds", "wedge", "wheel", "randomBar", "comb", "checker" -> SlideTransition.WIPE
                        else -> SlideTransition.FADE
                    }
                } while (c.toNextSibling())
            }
        } finally { found.forEach { it.dispose() } }
        return SlideTransition.NONE
    }

    /** Sets the transition of slide [index] (written as PowerPoint writes it, so other apps play it). */
    fun setTransition(index: Int, t: SlideTransition) {
        val x = ppt.slides[index].xmlObject
        // Out with the old one, and any newer-effect wrapper holding one.
        val c = x.newCursor()
        var insertAt: XmlCursor? = null
        try {
            if (c.toFirstChild()) while (true) {
                val n = c.name
                val drop = (n.namespaceURI == NS_P && n.localPart == "transition") ||
                    (n.namespaceURI == MC && n.localPart == "AlternateContent" && c.xmlText().let { it.contains(":transition") || it.contains("<transition") })
                if (drop) {
                    c.removeXml()
                    if (!c.isStart) break // nothing after it
                    continue
                }
                if (insertAt == null && n.namespaceURI == NS_P && (n.localPart == "timing" || n.localPart == "extLst")) insertAt = c.newCursor()
                if (!c.toNextSibling()) break
            }
        } finally { c.dispose() }
        if (t == SlideTransition.NONE) { insertAt?.dispose(); return }
        // Its place: after the colour map, before p:timing / p:extLst.
        val w = insertAt ?: x.newCursor().also { it.toEndToken() }
        try {
            w.beginElement(QName(NS_P, "transition", "p"))
            w.insertAttributeWithValue("spd", "med")
            val child = when (t) {
                SlideTransition.FADE -> "fade"; SlideTransition.PUSH -> "push"; SlideTransition.WIPE -> "wipe"
                SlideTransition.COVER -> "cover"; SlideTransition.ZOOM -> "zoom"; SlideTransition.NONE -> "fade"
            }
            w.beginElement(QName(NS_P, child, "p"))
            if (t == SlideTransition.PUSH || t == SlideTransition.WIPE || t == SlideTransition.COVER) w.insertAttributeWithValue("dir", "l")
        } finally { w.dispose() }
    }

    // ----------------------------------------------------------- rotation

    /** Turns a shape or picture to [degrees] clockwise (0 = upright). */
    fun rotateShape(slide: Int, shapeId: Int, degrees: Float) {
        val (shape, _) = findWithGroup(ppt.slides[slide].shapes, shapeId, null) ?: return
        val obj = shape.xmlObject
        val d = ((degrees % 360f) + 360f) % 360f
        val xfrm = when (obj) {
            is CTShape -> obj.spPr?.xfrm ?: run {
                // A placeholder that takes its place from the layout: write that place first.
                slide(slide).shapes.firstOrNull { it.id == shapeId }?.box?.let { writeXfrm(obj, it) }
                obj.spPr?.xfrm
            }
            is org.openxmlformats.schemas.presentationml.x2006.main.CTPicture -> obj.spPr?.xfrm
            else -> null
        } ?: return
        if (d < 0.05f || d > 359.95f) { if (xfrm.isSetRot) xfrm.unsetRot() } else xfrm.rot = Math.round(d * 60000f)
    }

    // ----------------------------------------------------------- tables

    /**
     * Inserts a table of [rows] × [cols] with Office's default style (header row, bands), which
     * PowerPoint, Keynote, LibreOffice and Google Slides show the same. Written as XML: POI's
     * createTable() places it through java.awt, which Android lacks.
     */
    fun addTable(slide: Int, box: Box, rows: Int, cols: Int): Int {
        require(rows in 1..50 && cols in 1..20)
        val s = ppt.slides[slide]
        val id = newShapeId(s)
        val colW = box.w / cols; val rowH = box.h / rows
        // As POI builds its own (typed), but placed by hand.
        val frame = s.xmlObject.cSld.spTree.addNewGraphicFrame()
        frame.addNewNvGraphicFramePr().apply {
            addNewCNvPr().apply { this.id = id.toLong(); name = "Table $id" }
            addNewCNvGraphicFramePr().addNewGraphicFrameLocks().noGrp = true
            addNewNvPr()
        }
        frame.addNewXfrm().apply {
            addNewOff().apply { x = box.x; y = box.y }
            addNewExt().apply { cx = colW * cols; cy = rowH * rows }
        }
        val gr = frame.addNewGraphic().addNewGraphicData()
        val tbl = org.openxmlformats.schemas.drawingml.x2006.main.CTTable.Factory.newInstance()
        tbl.addNewTblPr().apply { firstRow = true; bandRow = true; tableStyleId = "{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}" }
        val grid = tbl.addNewTblGrid()
        repeat(cols) { grid.addNewGridCol().w = colW }
        repeat(rows) { val tr = tbl.addNewTr(); tr.h = rowH; repeat(cols) { emptyCell(tr.addNewTc()) } }
        val gc = gr.newCursor(); gc.toNextToken()
        gc.beginElement(QName(NS_A, "tbl", "a"))
        val tc = tbl.newCursor(); tc.moveXmlContents(gc); tc.dispose(); gc.dispose()
        gr.uri = "http://schemas.openxmlformats.org/drawingml/2006/table"
        reload()
        return id
    }

    /** What a chart shows, from the values the file keeps with it (so it reads the same in any app). */
    private fun chartData(ch: org.apache.poi.xddf.usermodel.chart.XDDFChart): io.matita.engine.sheet.SheetChart? {
        val data = ch.chartSeries.firstOrNull() ?: return null
        val kind = when (data) {
            is org.apache.poi.xddf.usermodel.chart.XDDFPieChartData, is org.apache.poi.xddf.usermodel.chart.XDDFDoughnutChartData -> io.matita.engine.sheet.FileChartKind.PIE
            is org.apache.poi.xddf.usermodel.chart.XDDFLineChartData, is org.apache.poi.xddf.usermodel.chart.XDDFScatterChartData -> io.matita.engine.sheet.FileChartKind.LINE
            else -> io.matita.engine.sheet.FileChartKind.BAR
        }
        val series = (0 until data.seriesCount).map { data.getSeries(it) }
        fun points(src: org.apache.poi.xddf.usermodel.chart.XDDFDataSource<*>?) = src?.let { s -> (0 until s.pointCount).map { runCatching { s.getPointAt(it) }.getOrNull() } }.orEmpty()
        val cats = points(series.firstOrNull()?.categoryData).map { v -> when (v) { null -> ""; is Double -> java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString(); else -> v.toString() } }
        val values = series.map { ser -> points(ser.valuesData).map { (it as? Number)?.toDouble() ?: (it as? String)?.toDoubleOrNull() } }
        val names = series.mapIndexed { i, ser ->
            runCatching {
                val m = generateSequence<Class<*>>(ser.javaClass) { it.superclass }.firstNotNullOf { k -> runCatching { k.getDeclaredMethod("getSeriesText") }.getOrNull() }
                m.isAccessible = true
                (m.invoke(ser) as? org.openxmlformats.schemas.drawingml.x2006.chart.CTSerTx)?.let { tx -> if (tx.isSetV) tx.v else tx.strRef?.strCache?.ptList?.firstOrNull()?.v }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "${i + 1}"
        }
        val title = runCatching {
            ch.ctChart.takeIf { it.isSetTitle }?.title?.tx?.rich?.pArray?.joinToString(" ") { p -> p.rArray.joinToString("") { it.t } }
        }.getOrNull()?.trim()?.takeIf { it.isNotBlank() }
        return io.matita.engine.sheet.SheetChart(kind, title, cats, names, values)
    }

    /**
     * Inserts a real chart (PowerPoint's own, with its data in an embedded sheet, so «Edit data» works
     * there too). [values] has one list per series, one value per category. Placed by hand: POI's
     * addChart() goes through java.awt, which Android lacks.
     * @return the new shape's id.
     */
    fun addChart(slide: Int, box: Box, kind: io.matita.engine.sheet.FileChartKind, title: String?, categories: List<String>, names: List<String>, values: List<List<Double?>>): Int {
        require(categories.isNotEmpty() && values.isNotEmpty())
        val s = ppt.slides[slide]
        val chart = ppt.createChart(s)
        val rid = s.getRelationId(chart)
        // The data, in a small sheet inside the file (as PowerPoint keeps it).
        val wb = org.apache.poi.xssf.usermodel.XSSFWorkbook()
        val sh = wb.createSheet("Sheet1")
        sh.createRow(0).also { r -> r.createCell(0).setCellValue(""); names.forEachIndexed { j, n -> r.createCell(1 + j).setCellValue(n) } }
        categories.forEachIndexed { i, cat ->
            val r = sh.createRow(1 + i); r.createCell(0).setCellValue(cat)
            values.forEachIndexed { j, ser -> ser.getOrNull(i)?.let { v -> r.createCell(1 + j).setCellValue(v) } }
        }
        chart.setWorkbook(wb)
        val n = categories.size
        val cats = org.apache.poi.xddf.usermodel.chart.XDDFDataSourcesFactory.fromStringCellRange(sh, org.apache.poi.ss.util.CellRangeAddress(1, n, 0, 0))
        val data = if (kind == io.matita.engine.sheet.FileChartKind.PIE) chart.createData(org.apache.poi.xddf.usermodel.chart.ChartTypes.PIE, null, null)
        else {
            val bottom = chart.createCategoryAxis(org.apache.poi.xddf.usermodel.chart.AxisPosition.BOTTOM)
            val left = chart.createValueAxis(org.apache.poi.xddf.usermodel.chart.AxisPosition.LEFT)
            left.setCrosses(org.apache.poi.xddf.usermodel.chart.AxisCrosses.AUTO_ZERO)
            chart.createData(if (kind == io.matita.engine.sheet.FileChartKind.LINE) org.apache.poi.xddf.usermodel.chart.ChartTypes.LINE else org.apache.poi.xddf.usermodel.chart.ChartTypes.BAR, bottom, left)
        }
        val seriesCount = if (kind == io.matita.engine.sheet.FileChartKind.PIE) 1 else values.size
        for (j in 0 until seriesCount) {
            val vals = org.apache.poi.xddf.usermodel.chart.XDDFDataSourcesFactory.fromNumericCellRange(sh, org.apache.poi.ss.util.CellRangeAddress(1, n, 1 + j, 1 + j))
            val ser = data.addSeries(cats, vals)
            ser.setTitle(names.getOrNull(j) ?: "${j + 1}", org.apache.poi.ss.util.CellReference(0, 1 + j))
            (ser as? org.apache.poi.xddf.usermodel.chart.XDDFLineChartData.Series)?.let { it.setMarkerStyle(org.apache.poi.xddf.usermodel.chart.MarkerStyle.CIRCLE); it.setSmooth(false) }
        }
        when (data) {
            is org.apache.poi.xddf.usermodel.chart.XDDFBarChartData -> { data.barDirection = org.apache.poi.xddf.usermodel.chart.BarDirection.COL; data.setVaryColors(false) }
            is org.apache.poi.xddf.usermodel.chart.XDDFPieChartData -> data.setVaryColors(true)
            is org.apache.poi.xddf.usermodel.chart.XDDFLineChartData -> data.setVaryColors(false)
        }
        chart.plot(data)
        if (!title.isNullOrBlank()) { chart.setTitleText(title); chart.titleOverlay = false }
        if (seriesCount > 1 || kind == io.matita.engine.sheet.FileChartKind.PIE) chart.orAddLegend.position = org.apache.poi.xddf.usermodel.chart.LegendPosition.BOTTOM
        runCatching { chart.saveWorkbook(wb) }
        val id = newShapeId(s)
        val frame = s.xmlObject.cSld.spTree.addNewGraphicFrame()
        frame.addNewNvGraphicFramePr().apply {
            addNewCNvPr().apply { this.id = id.toLong(); name = "Chart $id" }
            addNewCNvGraphicFramePr()
            addNewNvPr()
        }
        frame.addNewXfrm().apply { addNewOff().apply { x = box.x; y = box.y }; addNewExt().apply { cx = box.w; cy = box.h } }
        val gr = frame.addNewGraphic().addNewGraphicData()
        val gc = gr.newCursor(); gc.toNextToken()
        gc.beginElement(QName("http://schemas.openxmlformats.org/drawingml/2006/chart", "chart", "c"))
        gc.insertAttributeWithValue(QName("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id", "r"), rid)
        gc.dispose()
        gr.uri = "http://schemas.openxmlformats.org/drawingml/2006/chart" // after the content: an attribute first would be in the cursor's way
        reload()
        return id
    }

    /** Puts new data in a chart: it is made again in the same place and size. @return the shape's new id. */
    fun setChart(slide: Int, shapeId: Int, kind: io.matita.engine.sheet.FileChartKind, title: String?, categories: List<String>, names: List<String>, values: List<List<Double?>>): Int {
        val old = slide(slide).shapes.firstOrNull { it.id == shapeId }?.box ?: throw IllegalArgumentException("No chart")
        deleteShape(slide, shapeId)
        return addChart(slide, old, kind, title, categories, names, values)
    }

    private fun emptyCell(tc: org.openxmlformats.schemas.drawingml.x2006.main.CTTableCell) {
        tc.addNewTxBody().apply { addNewBodyPr(); addNewLstStyle(); addNewP() }
        tc.addNewTcPr()
    }

    private fun tableOf(slide: Int, shapeId: Int) = findShape(ppt.slides[slide].shapes, shapeId) as? org.apache.poi.xslf.usermodel.XSLFTable

    /** Writes the text of one cell (lines separated by \n). */
    fun setTableCell(slide: Int, shapeId: Int, row: Int, col: Int, text: String) {
        val table = tableOf(slide, shapeId) ?: return
        val cell = table.getCell(row, col) ?: return
        val body = cell.textBody?.xmlObject as? org.openxmlformats.schemas.drawingml.x2006.main.CTTextBody ?: return
        while (body.sizeOfPArray() > 0) body.removeP(0)
        text.split('\n').forEach { line -> body.addNewP().apply { if (line.isNotEmpty()) addNewR().apply { addNewRPr(); t = line } } }
        reload()
    }

    /**
     * Writes a whole table at once (one change for undo): rows and columns are added or removed
     * at the end to match [grid], new rows as tall as the last, columns sharing the width.
     */
    fun setTable(slide: Int, shapeId: Int, grid: List<List<String>>) {
        val t = tableOf(slide, shapeId) ?: return
        val tbl = t.ctTable
        val rows = grid.size.coerceAtLeast(1); val cols = grid.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        val width = (0 until tbl.tblGrid.sizeOfGridColArray()).sumOf { tbl.tblGrid.getGridColArray(it).w.toString().toLong() }
        val colsBefore = tbl.tblGrid.sizeOfGridColArray()
        while (tbl.tblGrid.sizeOfGridColArray() < cols) {
            tbl.tblGrid.addNewGridCol()
            for (r in 0 until tbl.sizeOfTrArray()) emptyCell(tbl.getTrArray(r).addNewTc())
        }
        while (tbl.tblGrid.sizeOfGridColArray() > cols) {
            val last = tbl.tblGrid.sizeOfGridColArray() - 1
            tbl.tblGrid.removeGridCol(last)
            for (r in 0 until tbl.sizeOfTrArray()) tbl.getTrArray(r).let { if (it.sizeOfTcArray() > last) it.removeTc(last) }
        }
        if (cols != colsBefore) for (i in 0 until cols) tbl.tblGrid.getGridColArray(i).w = width / cols
        while (tbl.sizeOfTrArray() < rows) {
            val model = tbl.getTrArray(tbl.sizeOfTrArray() - 1)
            val tr = tbl.addNewTr(); tr.h = model.h
            repeat(cols) { emptyCell(tr.addNewTc()) }
        }
        while (tbl.sizeOfTrArray() > rows) tbl.removeTr(tbl.sizeOfTrArray() - 1)
        for (r in 0 until rows) for (c in 0 until cols) {
            val body = tbl.getTrArray(r).getTcArray(c).let { it.txBody ?: it.addNewTxBody().apply { addNewBodyPr(); addNewLstStyle() } }
            val text = grid.getOrNull(r)?.getOrNull(c).orEmpty()
            val old = (0 until body.sizeOfPArray()).joinToString("\n") { i -> body.getPArray(i).rList.joinToString("") { it.t } }
            if (old == text) continue
            // The first run's look (size, colour, bold) stays with the new text.
            val look = body.pList.firstNotNullOfOrNull { p -> p.rList.firstOrNull()?.rPr?.copy() }
            while (body.sizeOfPArray() > 0) body.removeP(0)
            text.split('\n').forEach { line -> body.addNewP().apply { if (line.isNotEmpty()) addNewR().apply { if (look != null) addNewRPr().set(look) else addNewRPr(); this.t = line } } }
        }
        fitFrame(t)
        reload()
    }

    /** Adds a row under [after] (-1: at the end), as tall as its neighbour; the table grows. */
    fun addTableRow(slide: Int, shapeId: Int, after: Int = -1) {
        val t = tableOf(slide, shapeId) ?: return
        val tbl = t.ctTable
        val n = tbl.sizeOfTrArray()
        val at = if (after < 0 || after >= n - 1) n else after + 1
        val model = tbl.getTrArray((at - 1).coerceAtLeast(0))
        val tr = tbl.insertNewTr(at)
        tr.h = model.h
        repeat(tbl.tblGrid.sizeOfGridColArray()) { emptyCell(tr.addNewTc()) }
        fitFrame(t)
        reload()
    }

    /** Adds a column right of [after] (-1: at the end); the columns share the table's width. */
    fun addTableColumn(slide: Int, shapeId: Int, after: Int = -1) {
        val t = tableOf(slide, shapeId) ?: return
        val tbl = t.ctTable
        val n = tbl.tblGrid.sizeOfGridColArray()
        val at = if (after < 0 || after >= n - 1) n else after + 1
        val width = (0 until n).sumOf { tbl.tblGrid.getGridColArray(it).w.toString().toLong() }
        tbl.tblGrid.insertNewGridCol(at)
        for (r in 0 until tbl.sizeOfTrArray()) emptyCell(tbl.getTrArray(r).insertNewTc(at))
        val each = width / (n + 1)
        for (i in 0..n) tbl.tblGrid.getGridColArray(i).w = each
        fitFrame(t)
        reload()
    }

    /** Removes a row (the last one stays). */
    fun deleteTableRow(slide: Int, shapeId: Int, row: Int) {
        val t = tableOf(slide, shapeId) ?: return
        if (t.ctTable.sizeOfTrArray() <= 1) return
        t.ctTable.removeTr(row)
        fitFrame(t); reload()
    }

    /** Removes a column (the last one stays); the others widen to keep the table's width. */
    fun deleteTableColumn(slide: Int, shapeId: Int, col: Int) {
        val t = tableOf(slide, shapeId) ?: return
        val tbl = t.ctTable
        val n = tbl.tblGrid.sizeOfGridColArray()
        if (n <= 1) return
        val width = (0 until n).sumOf { tbl.tblGrid.getGridColArray(it).w.toString().toLong() }
        tbl.tblGrid.removeGridCol(col)
        for (r in 0 until tbl.sizeOfTrArray()) tbl.getTrArray(r).let { if (it.sizeOfTcArray() > col) it.removeTc(col) }
        val each = width / (n - 1)
        for (i in 0 until n - 1) tbl.tblGrid.getGridColArray(i).w = each
        fitFrame(t); reload()
    }

    /** The frame around a table follows its rows and columns. */
    private fun fitFrame(t: org.apache.poi.xslf.usermodel.XSLFTable) {
        val frame = t.xmlObject as? org.openxmlformats.schemas.presentationml.x2006.main.CTGraphicalObjectFrame ?: return
        val tbl = t.ctTable
        val w = (0 until tbl.tblGrid.sizeOfGridColArray()).sumOf { tbl.tblGrid.getGridColArray(it).w.toString().toLong() }
        val h = (0 until tbl.sizeOfTrArray()).sumOf { tbl.getTrArray(it).h.toString().toLong() }
        frame.xfrm?.ext?.let { it.cx = w; it.cy = h }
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

    private fun collect(slide: XSLFSlide, shape: XSLFShape, group: GroupMap?, out: MutableList<SlideShape>, th: Theme = theme(slide), decor: Boolean = false) {
        if (shape is XSLFGroupShape) {
            val gx = readXfrm(shape.xmlObject, child = true)
            val map = readXfrm(shape.xmlObject)?.let { outer -> gx?.let { GroupMap(outer, it, group) } } ?: group
            shape.shapes.forEach { collect(slide, it, map, out, th, decor) }
            return
        }
        val raw = readXfrm(shape.xmlObject) ?: inheritedXfrm(slide, shape)
        val box = raw?.let { group?.map(it) ?: it }
        val x = shape.xmlObject
        val (rot, fh, fv) = rotationOf(x)
        val (lineColor, lineW) = lineOf(x, th)
        when (shape) {
            is XSLFTextShape -> {
                val firstRun = shape.textParagraphs.firstOrNull()?.textRuns?.firstOrNull()
                val ph = shape.textType
                val fontRefColor = colorOf(sel(x, "./p:style/a:fontRef"), th)
                val inherited = inheritedTextColor(slide, x, ph, th)
                val looks = shape.textParagraphs.map { p ->
                    val r = p.textRuns.firstOrNull { it.rawText.isNotEmpty() } ?: p.textRuns.firstOrNull()
                    val explicit = r?.xmlObject?.let { colorOf(sel(it, "./a:rPr/a:solidFill"), th) }
                    ParaLook(
                        sizePt = runCatching { r?.fontSize?.toFloat() }.getOrNull(),
                        bold = runCatching { r?.isBold ?: false }.getOrDefault(false),
                        italic = runCatching { r?.isItalic ?: false }.getOrDefault(false),
                        color = explicit ?: fontRefColor ?: inherited,
                        align = runCatching { when (p.textAlign) { org.apache.poi.sl.usermodel.TextParagraph.TextAlign.CENTER -> 1; org.apache.poi.sl.usermodel.TextParagraph.TextAlign.RIGHT -> 2
                            org.apache.poi.sl.usermodel.TextParagraph.TextAlign.JUSTIFY, org.apache.poi.sl.usermodel.TextParagraph.TextAlign.JUSTIFY_LOW -> 3; else -> 0 } }.getOrDefault(0),
                        level = runCatching { p.indentLevel }.getOrDefault(0),
                        bullet = runCatching { if (p.isBullet && p.text.isNotBlank()) (p.bulletCharacter ?: "•") else null }.getOrNull(),
                        font = runCatching { r?.fontFamily }.getOrNull(),
                        underline = runCatching { r?.isUnderlined ?: false }.getOrDefault(false),
                    )
                }
                val anchor = runCatching { when (shape.verticalAlignment) { org.apache.poi.sl.usermodel.VerticalAlignment.MIDDLE -> 1; org.apache.poi.sl.usermodel.VerticalAlignment.BOTTOM -> 2; else -> 0 } }.getOrDefault(0)
                val insets = runCatching { longArrayOf((shape.leftInset * 12700).toLong(), (shape.topInset * 12700).toLong(), (shape.rightInset * 12700).toLong(), (shape.bottomInset * 12700).toLong()) }.getOrNull()
                val scale = sel(x, "./p:txBody/a:bodyPr/a:normAutofit")?.newCursor()?.let { c -> try { c.getAttributeText(QName("fontScale"))?.toFloatOrNull()?.div(100000f) } finally { c.dispose() } } ?: 1f
                val wrap = sel(x, "./p:txBody/a:bodyPr")?.newCursor()?.let { c -> try { c.getAttributeText(QName("wrap")) != "none" } finally { c.dispose() } } ?: true
                out += SlideShape(
                    id = shape.shapeId,
                    kind = if (shape is XSLFAutoShape && geometry(x) !in setOf(null, "rect")) ShapeKind.SHAPE else ShapeKind.TEXT,
                    box = box,
                    paragraphs = shape.textParagraphs.map { it.text },
                    fontSizePt = runCatching { firstRun?.fontSize?.toFloat() }.getOrNull(),
                    bold = runCatching { firstRun?.isBold ?: false }.getOrDefault(false),
                    textColor = looks.firstOrNull()?.color,
                    fill = fillOf(x, th),
                    isTitle = ph == Placeholder.TITLE || ph == Placeholder.CENTERED_TITLE,
                    isBulleted = ph == Placeholder.BODY || ph == Placeholder.CONTENT,
                    geometry = geometry(x),
                    rotation = rot, flipH = fh, flipV = fv, line = lineColor, lineWidthPt = lineW,
                    looks = looks, anchor = anchor, insets = insets ?: longArrayOf(91440, 45720, 91440, 45720), fontScale = scale, wrap = wrap,
                    decor = decor,
                )
            }
            is XSLFPictureShape -> out += SlideShape(
                shape.shapeId, ShapeKind.PICTURE, box, emptyList(), null, false, null, null, false, false, null,
                image = runCatching { shape.pictureData?.data }.getOrNull(),
                rotation = rot, flipH = fh, flipV = fv, line = lineColor, lineWidthPt = lineW,
                crop = sel(x, "./p:blipFill/a:srcRect")?.newCursor()?.let { c ->
                    try { arrayOf("l", "t", "r", "b").let { k -> FloatArray(4) { i -> (c.getAttributeText(QName(k[i]))?.toFloatOrNull() ?: 0f) / 100000f } } } finally { c.dispose() }
                },
                decor = decor,
            )
            is org.apache.poi.xslf.usermodel.XSLFTable -> {
                val rows = runCatching { shape.rows.map { r -> r.cells.map { it.text } } }.getOrDefault(emptyList())
                out += SlideShape(shape.shapeId, ShapeKind.OTHER, box, rows.flatten(), null, false, null, null, false, false, null,
                    table = rows,
                    colWidths = runCatching { (0 until shape.numberOfColumns).map { (shape.getColumnWidth(it) * 12700).toLong() } }.getOrNull(),
                    rowHeights = runCatching { shape.rows.map { (it.height * 12700).toLong() } }.getOrNull(),
                    tableHeader = runCatching { shape.ctTable.tblPr?.firstRow == true }.getOrDefault(false),
                    tableBands = runCatching { shape.ctTable.tblPr?.bandRow == true }.getOrDefault(false),
                    decor = decor)
            }
            is org.apache.poi.xslf.usermodel.XSLFGraphicFrame -> {
                val xml = x.xmlText()
                val kind = when { "drawingml/2006/chart" in xml -> "chart"; "drawingml/2006/diagram" in xml -> "diagram"; else -> "object" }
                val chart = if (kind == "chart") runCatching { shape.chart?.let { chartData(it) } }.getOrNull() else null
                out += SlideShape(shape.shapeId, ShapeKind.OTHER, box, emptyList(), null, false, null, null, false, false, null, objectKind = kind, decor = decor, chart = chart)
            }
            else -> {
                // Lines and connectors: a line from corner to corner (the flips say which corners).
                val isLine = shape is org.apache.poi.xslf.usermodel.XSLFConnectorShape
                out += SlideShape(shape.shapeId, if (isLine) ShapeKind.SHAPE else ShapeKind.OTHER, box, emptyList(), null, false, null,
                    fillOf(x, th), false, false, if (isLine) "line" else geometry(x), rotation = rot, flipH = fh, flipV = fv,
                    line = lineColor ?: if (isLine) th.scheme("tx1") else null, lineWidthPt = if (isLine && lineW == 0f) 1f else lineW, decor = decor)
            }
        }
    }

    /** Fill: the shape's own (solid, or the first colour of a gradient), else the one its style refers to. */
    private fun fillOf(x: XmlObject, th: Theme): Int? {
        val spPr = sel(x, "./p:spPr") ?: return null
        if (sel(spPr, "./a:noFill") != null) return null
        sel(spPr, "./a:solidFill")?.let { return colorOf(it, th) }
        sel(spPr, "./a:gradFill/a:gsLst/a:gs")?.let { return colorOf(it, th) }
        if (sel(spPr, "./a:blipFill") != null || sel(spPr, "./a:pattFill") != null) return null
        val ref = sel(x, "./p:style/a:fillRef") ?: return null
        val idx = ref.newCursor().let { c -> try { c.getAttributeText(QName("idx"))?.toIntOrNull() ?: 0 } finally { c.dispose() } }
        return if (idx > 0) colorOf(ref, th) else null
    }

    /** Outline colour and width (points): the shape's own line, else its style's. */
    private fun lineOf(x: XmlObject, th: Theme): Pair<Int?, Float> {
        val ln = sel(x, "./p:spPr/a:ln")
        if (ln != null) {
            if (sel(ln, "./a:noFill") != null) return null to 0f
            val w = ln.newCursor().let { c -> try { c.getAttributeText(QName("w"))?.toFloatOrNull()?.div(12700f) } finally { c.dispose() } }
            val color = colorOf(sel(ln, "./a:solidFill"), th)
            if (color != null) return color to (w ?: 0.75f)
        }
        val ref = sel(x, "./p:style/a:lnRef") ?: return null to 0f
        val idx = ref.newCursor().let { c -> try { c.getAttributeText(QName("idx"))?.toIntOrNull() ?: 0 } finally { c.dispose() } }
        return if (idx > 0) colorOf(ref, th) to 0.75f * idx else null to 0f
    }

    /** Turn (degrees) and mirroring from the shape's xfrm. */
    private fun rotationOf(x: XmlObject): Triple<Float, Boolean, Boolean> {
        val xfrm = sel(x, "./p:spPr/a:xfrm") ?: sel(x, "./p:xfrm") ?: return Triple(0f, false, false)
        return xfrm.newCursor().let { c ->
            try { Triple((c.getAttributeText(QName("rot"))?.toFloatOrNull() ?: 0f) / 60000f, c.getAttributeText(QName("flipH")) in setOf("1", "true"), c.getAttributeText(QName("flipV")) in setOf("1", "true")) }
            finally { c.dispose() }
        }
    }

    /** Text colour a placeholder gets from its layout, the master's text styles, or the theme. */
    private fun inheritedTextColor(slide: XSLFSlide, x: XmlObject, ph: Placeholder?, th: Theme): Int? {
        val key = phOf(x)
        if (key != null) {
            slide.slideLayout.shapes.firstOrNull { phOf(it.xmlObject)?.first == key.first }?.let { l ->
                colorOf(sel(l.xmlObject, "./p:txBody/a:lstStyle/a:lvl1pPr/a:defRPr/a:solidFill"), th)?.let { return it }
                colorOf(sel(l.xmlObject, "./p:txBody/a:p/a:r/a:rPr/a:solidFill"), th)?.let { return it }
            }
        }
        val style = when {
            ph == Placeholder.TITLE || ph == Placeholder.CENTERED_TITLE -> "p:titleStyle"
            key != null -> "p:bodyStyle"
            else -> "p:otherStyle"
        }
        colorOf(sel(slide.slideMaster.xmlObject, "./p:txStyles/$style/a:lvl1pPr/a:defRPr/a:solidFill"), th)?.let { return it }
        return th.scheme("tx1")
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
        init { io.matita.engine.PoiLimits.ensure() }
        private const val NS_A = "http://schemas.openxmlformats.org/drawingml/2006/main"
        private const val NS_P = "http://schemas.openxmlformats.org/presentationml/2006/main"
        private const val NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        private const val NSDECL = "declare namespace a='$NS_A' declare namespace p='$NS_P' declare namespace r='$NS_R'"
        private val PRESET = mapOf("black" to 0x000000, "white" to 0xFFFFFF, "red" to 0xFF0000, "green" to 0x008000, "blue" to 0x0000FF,
            "yellow" to 0xFFFF00, "gray" to 0x808080, "grey" to 0x808080, "orange" to 0xFFA500, "darkBlue" to 0x00008B, "darkRed" to 0x8B0000)

        private fun rgbBytes(rgb: Int) = byteArrayOf((rgb shr 16).toByte(), (rgb shr 8).toByte(), rgb.toByte())

        fun open(input: InputStream): SlidesSession = SlidesSession(XMLSlideShow(input))

        /**
         * New deck in 16:9 (as PowerPoint and Google Slides make them today) with a title slide.
         * [theme] sets the theme's colours, so every new slide, shape and text follows it.
         */
        /**
         * A presentation from one read in another format (OpenDocument, old PowerPoint): every
         * slide's texts and pictures, scaled from its page to a 16:9 slide and placed as they were.
         */
        fun fromImport(size: Pair<Double, Double>, slides: List<io.matita.engine.convert.ImportSlide>): SlidesSession {
            val s = createNew("", "")
            val (pw, ph) = size
            val k = minOf(960.0 / pw, 540.0 / ph)
            val ox = (960.0 - pw * k) / 2; val oy = (540.0 - ph * k) / 2
            fun box(x: Double, y: Double, w: Double, h: Double) = Box(((ox + x * k) * 12700).toLong(), ((oy + y * k) * 12700).toLong(), (w * k * 12700).toLong().coerceAtLeast(12700), (h * k * 12700).toLong().coerceAtLeast(12700))
            for (sl in slides) {
                val i = s.addSlide(NewSlideLayout.BLANK)
                for (p in sl.pictures) runCatching { s.addPicture(i, p.bytes, p.png, box(p.x, p.y, p.w, p.h)) }
                for (t in sl.texts) {
                    val id = s.addTextBox(i, box(t.x, t.y, t.w, t.h), t.text)
                    val size = (t.sizePt ?: if (t.title) 36f else 20f) * k.toFloat()
                    runCatching { s.setTextStyle(i, id, sizePt = size.coerceIn(8f, 96f), bold = if (t.title || t.bold) true else null) }
                }
            }
            if (s.slideCount > 1) s.deleteSlide(0)
            return s
        }

        fun createNew(title: String, subtitle: String, background: Int? = null, theme: DeckTheme? = null): SlidesSession {
            val ppt = XMLSlideShow()
            widen(ppt)
            val s = SlidesSession(ppt)
            theme?.let { s.applyTheme(it) }
            val layout = ppt.slideMasters.first().getLayout(SlideLayout.TITLE)
            val slide = ppt.createSlide(layout)
            slide.placeholders.getOrNull(0)?.text = title
            slide.placeholders.getOrNull(1)?.text = subtitle
            if (background != null && theme == null) s.setBackground(0, background)
            return s
        }

        /** POI's template is 4:3: the slide and every master and layout position become 16:9. */
        private fun widen(ppt: XMLSlideShow) {
            val sz = ppt.ctPresentation.sldSz
            val k = 12192000.0 / sz.cx.toDouble()
            sz.cx = 12192000; sz.cy = 6858000
            val sheets = ppt.slideMasters.flatMap { m -> listOf<XSLFSheet>(m) + m.slideLayouts.toList() }
            for (sheet in sheets) {
                val c = sheet.xmlObject.newCursor()
                try {
                    while (c.hasNextToken()) {
                        if (c.toNextToken() == XmlCursor.TokenType.START && c.name?.localPart in setOf("off", "ext", "chOff", "chExt")) {
                            for (attr in listOf("x", "cx")) c.getAttributeText(QName(attr))?.toLongOrNull()?.let { c.setAttributeText(QName(attr), (it * k).toLong().toString()) }
                        }
                    }
                } finally { c.dispose() }
            }
        }
    }

    /** Writes [t] into the theme's colour scheme and the master's background. */
    fun applyTheme(t: DeckTheme) {
        val master = ppt.slideMasters.first()
        val clr = master.theme?.xmlObject?.let { sel(it, "./a:themeElements/a:clrScheme") } ?: return
        fun set(name: String, rgb: Int) {
            val node = sel(clr, "./a:$name") ?: return
            // Replace whatever colour is there with an explicit one.
            node.newCursor().let { c -> try { while (c.toFirstChild()) c.removeXml() } finally { c.dispose() } }
            node.newCursor().let { c ->
                try { c.toEndToken(); c.beginElement(QName(NS_A, "srgbClr", "a")); c.insertAttributeWithValue("val", "%06X".format(rgb and 0xFFFFFF)) } finally { c.dispose() }
            }
        }
        set("dk1", t.text); set("lt1", t.background); set("dk2", t.text); set("lt2", t.background)
        t.accents.take(6).forEachIndexed { i, a -> set("accent${i + 1}", a) }
        themes.clear()
        val cSld = master.xmlObject.cSld
        if (cSld.isSetBg) cSld.unsetBg()
        cSld.addNewBg().addNewBgPr().apply { addNewSolidFill().addNewSrgbClr().`val` = rgbBytes(t.background); addNewEffectLst() }
    }
}
