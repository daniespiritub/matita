// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.convert

import io.matita.engine.word.Align
import io.matita.engine.word.ListKind
import io.matita.engine.word.RunStyle
import io.matita.engine.word.TextRun
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.InputStream
import java.util.zip.ZipInputStream

/** A text document read from another format, ready to be written as a Word file. */
class ImportDoc(val items: List<Item>) {
    sealed interface Item
    class Para(val runs: List<TextRun>, val align: Align = Align.START, val heading: Int = 0, val title: Boolean = false,
               val list: ListKind? = null, val listLevel: Int = 0, val listId: Int = 0) : Item
    class Table(val rows: List<List<String>>) : Item
    class Image(val bytes: ByteArray, val png: Boolean, val widthPt: Double, val heightPt: Double) : Item
}

/** The parts of an OpenDocument file (a zip): content.xml, styles.xml and the pictures. */
internal class OdfPackage(input: InputStream) {
    val files = HashMap<String, ByteArray>()
    init {
        ZipInputStream(input).use { z ->
            var e = z.nextEntry
            while (e != null) { if (!e.isDirectory) files[e.name] = z.readBytes(); e = z.nextEntry }
        }
        require(files.containsKey("content.xml")) { "Not an OpenDocument file" }
    }
    fun xml(name: String): Element? = files[name]?.let { bytes ->
        val f = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } }
        f.newDocumentBuilder().parse(bytes.inputStream()).documentElement
    }
}

internal object Ns {
    const val OFFICE = "urn:oasis:names:tc:opendocument:xmlns:office:1.0"
    const val STYLE = "urn:oasis:names:tc:opendocument:xmlns:style:1.0"
    const val TEXT = "urn:oasis:names:tc:opendocument:xmlns:text:1.0"
    const val TABLE = "urn:oasis:names:tc:opendocument:xmlns:table:1.0"
    const val FO = "urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0"
    const val DRAW = "urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
    const val XLINK = "http://www.w3.org/1999/xlink"
    const val SVG = "urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0"
    const val PRES = "urn:oasis:names:tc:opendocument:xmlns:presentation:1.0"
}

internal fun Element.kids(): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
internal fun Element.kids(ns: String, local: String) = kids().filter { it.namespaceURI == ns && it.localName == local }
internal fun Element.attr(ns: String, local: String): String? = getAttributeNS(ns, local).takeIf { it.isNotEmpty() }
internal fun Element.deep(ns: String, local: String): List<Element> {
    val out = ArrayList<Element>()
    fun walk(e: Element) { for (k in e.kids()) { if (k.namespaceURI == ns && k.localName == local) out += k; walk(k) } }
    walk(this); return out
}

/** Lengths as ODF writes them ("2.5cm", "12pt", "1in", "10mm") in points. */
internal fun odfPt(v: String?): Double? {
    if (v == null) return null
    val m = Regex("([-0-9.]+)\\s*(cm|mm|in|pt|pc|px)?").find(v) ?: return null
    val n = m.groupValues[1].toDoubleOrNull() ?: return null
    return when (m.groupValues[2]) { "cm" -> n * 72 / 2.54; "mm" -> n * 72 / 25.4; "in" -> n * 72; "pc" -> n * 12; "px" -> n * 0.75; else -> n }
}

internal fun hexColor(v: String?): Int? = v?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16)

/** How a named ODF style looks, following its parents. */
internal class OdfStyles(vararg roots: Element?) {
    class Look(val bold: Boolean?, val italic: Boolean?, val underline: Boolean?, val strike: Boolean?, val color: Int?, val size: Float?, val align: Align?, val parent: String?, val display: String?)
    private val looks = HashMap<String, Look>()
    val listKinds = HashMap<String, ListKind>()
    init {
        for (r in roots) if (r != null) {
            for (s in r.deep(Ns.STYLE, "style")) {
                val name = s.attr(Ns.STYLE, "name") ?: continue
                val t = s.kids(Ns.STYLE, "text-properties").firstOrNull()
                val p = s.kids(Ns.STYLE, "paragraph-properties").firstOrNull()
                looks[name] = Look(
                    t?.attr(Ns.FO, "font-weight")?.let { it == "bold" || (it.toIntOrNull() ?: 0) >= 600 },
                    t?.attr(Ns.FO, "font-style")?.let { it == "italic" || it == "oblique" },
                    t?.attr(Ns.STYLE, "text-underline-style")?.let { it != "none" },
                    t?.attr(Ns.STYLE, "text-line-through-style")?.let { it != "none" },
                    hexColor(t?.attr(Ns.FO, "color")),
                    odfPt(t?.attr(Ns.FO, "font-size"))?.toFloat(),
                    when (p?.attr(Ns.FO, "text-align")) { "center" -> Align.CENTER; "end", "right" -> Align.END; "justify" -> Align.JUSTIFY; null -> null; else -> Align.START },
                    s.attr(Ns.STYLE, "parent-style-name"), s.attr(Ns.STYLE, "display-name"))
            }
            for (l in r.deep(Ns.TEXT, "list-style")) {
                val name = l.attr(Ns.STYLE, "name") ?: continue
                val first = l.kids().firstOrNull()
                listKinds[name] = if (first?.localName == "list-level-style-number") ListKind.DECIMAL else ListKind.BULLET
            }
        }
    }
    private fun chain(name: String?): List<Look> {
        val out = ArrayList<Look>(); var n = name; var guard = 0
        while (n != null && guard++ < 12) { val l = looks[n] ?: break; out += l; n = l.parent }
        return out
    }
    fun style(name: String?): RunStyle {
        val c = chain(name)
        return RunStyle(bold = c.firstNotNullOfOrNull { it.bold } ?: false, italic = c.firstNotNullOfOrNull { it.italic } ?: false,
            underline = c.firstNotNullOfOrNull { it.underline } ?: false, strike = c.firstNotNullOfOrNull { it.strike } ?: false,
            color = c.firstNotNullOfOrNull { it.color }?.takeIf { it != 0 }, sizePt = c.firstNotNullOfOrNull { it.size })
    }
    fun align(name: String?) = chain(name).firstNotNullOfOrNull { it.align } ?: Align.START
    /** Heading level from the style's name ("Heading 2", "Heading_20_2"); 0 when not a heading; -1 for a title. */
    fun headingOf(name: String?): Int {
        for (n in generateSequence(name) { looks[it]?.parent }.take(12)) {
            val label = (looks[n]?.display ?: n).replace("_20_", " ").lowercase()
            if (label == "title" || label == "título" || label == "titolo") return -1
            Regex("(heading|título|titolo|encabezado)\\s*(\\d)").find(label)?.let { return it.groupValues[2].toInt() }
        }
        return 0
    }
}

/** OpenDocument text (.odt): paragraphs, headings, lists, tables and pictures with their look. */
object OdtReader {
    fun read(input: InputStream): ImportDoc {
        val pkg = OdfPackage(input)
        val content = pkg.xml("content.xml")!!
        val styles = OdfStyles(pkg.xml("styles.xml"), content)
        val body = content.kids(Ns.OFFICE, "body").firstOrNull()?.kids(Ns.OFFICE, "text")?.firstOrNull() ?: return ImportDoc(emptyList())
        val out = ArrayList<ImportDoc.Item>()
        var listNo = -100

        fun runsOf(p: Element, base: RunStyle): List<TextRun> {
            val runs = ArrayList<TextRun>()
            fun add(t: String, s: RunStyle) { if (t.isEmpty()) return; val l = runs.lastOrNull(); if (l != null && l.style == s) runs[runs.lastIndex] = TextRun(l.text + t, s) else runs += TextRun(t, s) }
            fun walk(n: Node, s: RunStyle) {
                for (i in 0 until n.childNodes.length) {
                    val c = n.childNodes.item(i)
                    when {
                        c.nodeType == Node.TEXT_NODE -> add(c.nodeValue.replace(Regex("[\\r\\n\\t]+"), " ").replace(Regex(" {2,}"), " "), s)
                        c is Element && c.namespaceURI == Ns.TEXT -> when (c.localName) {
                            "span" -> { val own = styles.style(c.attr(Ns.TEXT, "style-name")); walk(c, merge(s, own)) }
                            "s" -> add(" ".repeat(c.attr(Ns.TEXT, "c")?.toIntOrNull() ?: 1), s)
                            "tab" -> add("\t", s)
                            "line-break" -> add("\u000B", s)
                            "a" -> walk(c, s)
                            "note", "bookmark", "bookmark-start", "bookmark-end", "soft-page-break", "sequence-decls", "annotation" -> {}
                            else -> walk(c, s)
                        }
                        c is Element -> {}
                    }
                }
            }
            walk(p, base)
            return runs.map { TextRun(it.text.replace('\u000B', '\n'), it.style) }
        }

        fun images(p: Element) {
            for (f in p.deep(Ns.DRAW, "frame")) {
                val img = f.kids(Ns.DRAW, "image").firstOrNull() ?: continue
                val href = img.attr(Ns.XLINK, "href") ?: continue
                val bytes = pkg.files[href] ?: continue
                val png = href.lowercase().endsWith(".png")
                if (!png && !href.lowercase().let { it.endsWith(".jpg") || it.endsWith(".jpeg") }) continue
                out += ImportDoc.Image(bytes, png, odfPt(f.attr(Ns.SVG, "width")) ?: 200.0, odfPt(f.attr(Ns.SVG, "height")) ?: 150.0)
            }
        }

        fun block(e: Element, listKind: ListKind? = null, level: Int = 0, listId: Int = 0) {
            when (e.namespaceURI to e.localName) {
                Ns.TEXT to "p", Ns.TEXT to "h" -> {
                    val sn = e.attr(Ns.TEXT, "style-name")
                    var h = if (e.localName == "h") (e.attr(Ns.TEXT, "outline-level")?.toIntOrNull() ?: 1) else styles.headingOf(sn)
                    val title = h == -1 || styles.headingOf(sn) == -1
                    if (h < 0) h = 1
                    val base = styles.style(sn)
                    val runs = runsOf(e, if (h > 0) base.copy(bold = false, sizePt = null) else base)
                    out += ImportDoc.Para(runs.ifEmpty { listOf(TextRun("")) }, styles.align(sn), heading = h.coerceIn(0, 9), title = title,
                        list = listKind, listLevel = level, listId = listId)
                    images(e)
                }
                Ns.TEXT to "list" -> {
                    val kind = e.attr(Ns.TEXT, "style-name")?.let { styles.listKinds[it] } ?: listKind ?: ListKind.BULLET
                    val id = if (level == 0) listNo-- else listId
                    for (item in e.kids(Ns.TEXT, "list-item") + e.kids(Ns.TEXT, "list-header"))
                        for (k in item.kids()) if (k.localName == "list") block(k, kind, level + 1, id) else block(k, kind, level, id)
                }
                Ns.TABLE to "table" -> {
                    val rows = e.deep(Ns.TABLE, "table-row").map { r -> r.kids(Ns.TABLE, "table-cell").flatMap { c ->
                        val t = c.kids().filter { it.localName == "p" || it.localName == "h" }.joinToString("\n") { p -> runsOf(p, RunStyle()).joinToString("") { it.text } }
                        List((c.attr(Ns.TABLE, "number-columns-repeated")?.toIntOrNull() ?: 1).coerceAtMost(50)) { t }
                    } }.filter { it.isNotEmpty() }
                    if (rows.isNotEmpty()) out += ImportDoc.Table(rows)
                }
                Ns.TEXT to "section", Ns.TEXT to "index-body", Ns.TEXT to "table-of-content" -> e.kids().forEach { block(it) }
                else -> {}
            }
        }
        for (e in body.kids()) block(e)
        return ImportDoc(out)
    }

    private fun merge(a: RunStyle, b: RunStyle) = RunStyle(bold = a.bold || b.bold, italic = a.italic || b.italic, underline = a.underline || b.underline,
        strike = a.strike || b.strike, color = b.color ?: a.color, sizePt = b.sizePt ?: a.sizePt)
}

/**
 * Rich Text Format (.rtf): text with bold, italics, underline, sizes, colours, alignment and
 * paragraphs. Pictures, fields and other embedded objects are skipped.
 */
object RtfReader {
    fun read(input: InputStream): ImportDoc {
        val src = input.readBytes().toString(Charsets.ISO_8859_1)
        val out = ArrayList<ImportDoc.Item>()
        class State(var bold: Boolean = false, var italic: Boolean = false, var underline: Boolean = false, var strike: Boolean = false,
                    var size: Float? = null, var color: Int = 0, var skip: Boolean = false, var uc: Int = 1) {
            fun copy() = State(bold, italic, underline, strike, size, color, skip, uc)
        }
        val stack = ArrayDeque<State>()
        var st = State()
        val colors = ArrayList<Int?>()
        var align = Align.START
        var codepage = "windows-1252"
        val runs = ArrayList<TextRun>()
        val text = StringBuilder()
        var inColorTable = false; var r = 0; var g = 0; var b = 0
        var skipChars = 0

        fun flushText() {
            if (text.isEmpty()) return
            val style = RunStyle(st.bold, st.italic, st.underline, st.strike, st.size, colors.getOrNull(st.color))
            val l = runs.lastOrNull()
            if (l != null && l.style == style) runs[runs.lastIndex] = TextRun(l.text + text, style) else runs += TextRun(text.toString(), style)
            text.clear()
        }
        fun par() {
            flushText()
            // Spaces at the very start of a paragraph come from how the file was laid out, not from the text.
            while (runs.isNotEmpty() && runs[0].text.isBlank()) runs.removeAt(0)
            if (runs.isNotEmpty()) runs[0] = TextRun(runs[0].text.trimStart(), runs[0].style)
            out += ImportDoc.Para(runs.toList().ifEmpty { listOf(TextRun("")) }, align); runs.clear()
        }
        fun emit(s: String) { if (st.skip) return; if (skipChars > 0) { val n = minOf(skipChars, s.length); skipChars -= n; if (n < s.length) emit(s.substring(n)); return }; text.append(s) }
        fun restyle(change: () -> Unit) { flushText(); change() }

        var i = 0
        while (i < src.length) {
            val c = src[i]
            when (c) {
                '{' -> { flushText(); stack.addLast(st); st = st.copy(); i++ }
                '}' -> { flushText(); if (inColorTable && !st.skip) inColorTable = false; st = stack.removeLastOrNull() ?: State(); i++ }
                '\\' -> {
                    val next = src.getOrNull(i + 1) ?: break
                    when {
                        next == '\'' -> { // a byte in the document's code page
                            val hex = src.substring(i + 2, minOf(i + 4, src.length))
                            hex.toIntOrNull(16)?.let { emit(String(byteArrayOf(it.toByte()), charset(codepage))) }
                            i += 4
                        }
                        next == '*' -> { st.skip = true; i += 2 }
                        !next.isLetter() -> {
                            when (next) { '\\', '{', '}' -> emit(next.toString()); '~' -> emit(" "); '-' -> {}; '_' -> emit("‑")
                                '\n', '\r' -> if (!st.skip) par() }
                            i += 2
                        }
                        else -> {
                            var j = i + 1
                            while (j < src.length && src[j].isLetter()) j++
                            val word = src.substring(i + 1, j)
                            var k = j
                            if (k < src.length && (src[k] == '-' || src[k].isDigit())) { k++; while (k < src.length && src[k].isDigit()) k++ }
                            val param = src.substring(j, k).toIntOrNull()
                            if (k < src.length && src[k] == ' ') k++
                            i = k
                            when (word) {
                                "fonttbl", "stylesheet", "info", "pict", "object", "header", "footer", "headerl", "headerr", "footerl", "footerr", "footnote", "listtable", "listoverridetable", "rsidtbl", "xmlnstbl", "themedata", "colorschememapping", "latentstyles", "datastore", "generator", "fldinst" -> st.skip = true
                                "colortbl" -> { inColorTable = true; colors.clear(); r = 0; g = 0; b = 0 }
                                "red" -> r = param ?: 0
                                "green" -> g = param ?: 0
                                "blue" -> b = param ?: 0
                                "ansicpg" -> codepage = when (param) { 1252 -> "windows-1252"; 1250 -> "windows-1250"; 1251 -> "windows-1251"; 65001 -> "UTF-8"; else -> codepage }
                                "par" -> if (!st.skip) par()
                                "line" -> emit("\n")
                                "tab" -> emit("\t")
                                "pard" -> align = Align.START
                                "qc" -> align = Align.CENTER
                                "qr" -> align = Align.END
                                "qj" -> align = Align.JUSTIFY
                                "ql" -> align = Align.START
                                "plain" -> restyle { st.bold = false; st.italic = false; st.underline = false; st.strike = false; st.size = null; st.color = 0 }
                                "b" -> restyle { st.bold = param != 0 }
                                "i" -> restyle { st.italic = param != 0 }
                                "ul" -> restyle { st.underline = param != 0 }
                                "ulnone" -> restyle { st.underline = false }
                                "strike" -> restyle { st.strike = param != 0 }
                                "fs" -> restyle { st.size = param?.let { it / 2f } }
                                "cf" -> restyle { st.color = param ?: 0 }
                                "uc" -> st.uc = param ?: 1
                                "u" -> { param?.let { emit(String(Character.toChars(if (it < 0) it + 65536 else it))) }; skipChars = st.uc }
                                "emdash" -> emit("—"); "endash" -> emit("–"); "bullet" -> emit("•")
                                "lquote" -> emit("‘"); "rquote" -> emit("’"); "ldblquote" -> emit("“"); "rdblquote" -> emit("”")
                                "cell" -> emit("\t"); "row" -> if (!st.skip) par()
                            }
                        }
                    }
                }
                ';' -> { if (inColorTable && !st.skip) { colors += if (colors.isEmpty() && r == 0 && g == 0 && b == 0) null else (r shl 16) or (g shl 8) or b; r = 0; g = 0; b = 0 } else emit(";"); i++ }
                '\r', '\n' -> i++
                else -> { emit(c.toString()); i++ }
            }
        }
        flushText()
        if (runs.isNotEmpty()) par()
        return ImportDoc(out)
    }
}
