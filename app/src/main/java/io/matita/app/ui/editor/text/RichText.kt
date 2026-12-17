// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.text

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.AlignmentSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import io.matita.engine.word.Align
import io.matita.engine.word.RunStyle
import io.matita.engine.word.TextRun
import io.matita.engine.word.WordParagraph

/** Explicit font size in points (relative to the editor's 11 pt base, so 22 pt shows twice as big). */
class PtSizeSpan(val pt: Float) : RelativeSizeSpan(pt / BASE_PT)

/** Visual size of headings; not exported as a run size (the heading style carries it). */
class HeadingSizeSpan(val level: Int) : RelativeSizeSpan(
    when (level) { 1 -> 1.6f; 2 -> 1.35f; 3 -> 1.18f; else -> 1.08f },
)

/** Bold look for headings, separate from the user's own bold. */
class HeadingWeightSpan : MetricAffectingSpan() {
    override fun updateMeasureState(p: TextPaint) { p.isFakeBoldText = true }
    override fun updateDrawState(p: TextPaint) { p.isFakeBoldText = true }
}

/** A picture in the text, with the identity of its content so a save removes exactly the one deleted. */
class PictureSpan(d: android.graphics.drawable.Drawable, val id: Long) : android.text.style.ImageSpan(d, ALIGN_BOTTOM)

/** Temporary mark on the current search result; never saved, never part of undo. */
class FindMark(private val color: Int) : android.text.style.CharacterStyle(), android.text.style.UpdateAppearance {
    override fun updateDrawState(tp: TextPaint) { tp.bgColor = color }
}

/** Raised (superscript) or lowered (subscript) text: smaller and off the baseline, as on paper. */
class VertSpan(val sup: Boolean) : MetricAffectingSpan() {
    private fun shift(p: TextPaint) {
        val asc = p.ascent()
        p.textSize *= 0.7f
        p.baselineShift += if (sup) (asc * 0.42f).toInt() else (-asc * 0.2f).toInt()
    }
    override fun updateMeasureState(p: TextPaint) = shift(p)
    override fun updateDrawState(p: TextPaint) = shift(p)
}

/** A link: shown in link colour and underlined; the address travels with the text. */
class LinkSpan(val url: String) : android.text.style.CharacterStyle(), android.text.style.UpdateAppearance {
    override fun updateDrawState(tp: TextPaint) { tp.color = 0xFF1A56C9.toInt(); tp.isUnderlineText = true }
}

/** A page break (FORM FEED in the text): a labelled dashed line, so it can be seen and deleted. */
class PageBreakSpan(private val label: String) : android.text.style.ReplacementSpan() {
    override fun getSize(p: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        fm?.let { p.getFontMetricsInt(it) }
        return (p.measureText(label) * 0.8f + p.textSize * 6).toInt()
    }
    override fun draw(c: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, p: Paint) {
        val old = p.color; val oldSize = p.textSize; val oldStyle = p.style
        p.textSize = oldSize * 0.8f
        val w = p.measureText(label)
        val total = w + oldSize * 6
        val mid = (top + bottom) / 2f
        p.color = 0xFF8A8F98.toInt()
        p.style = Paint.Style.STROKE; p.strokeWidth = oldSize / 12
        val dash = oldSize / 3
        var xx = x
        while (xx < x + oldSize * 2.6f) { c.drawLine(xx, mid, xx + dash, mid, p); xx += dash * 2 }
        xx = x + oldSize * 3.4f + w
        while (xx < x + total) { c.drawLine(xx, mid, minOf(xx + dash, x + total), mid, p); xx += dash * 2 }
        p.style = Paint.Style.FILL
        c.drawText(label, x + oldSize * 3f, y.toFloat() - oldSize * 0.1f, p)
        p.color = old; p.textSize = oldSize; p.style = oldStyle
    }

    companion object {
        /** Set by the editor from the app's resources ("Page break" in the user's language). */
        var LABEL = "Page break"
    }
}

/** Font family name from the file; carried through editing, not substituted. */
class FontNameSpan(val name: String) : MetricAffectingSpan() {
    override fun updateMeasureState(p: TextPaint) {}
    override fun updateDrawState(p: TextPaint) {}
}

/**
 * Paragraph-level format (style, list, alignment). Spans are kept on whole
 * paragraphs; when a paragraph is split with Enter both halves share it,
 * the same behaviour as word processors.
 */
class ParaSpan(val styleId: String?, val heading: Int, val list: Boolean, val align: Align) :
    AlignmentSpan, LeadingMarginSpan {
    override fun getAlignment(): Layout.Alignment = when (align) {
        Align.CENTER -> Layout.Alignment.ALIGN_CENTER
        Align.END -> Layout.Alignment.ALIGN_OPPOSITE
        else -> Layout.Alignment.ALIGN_NORMAL
    }
    override fun getLeadingMargin(first: Boolean) = if (list) BULLET_MARGIN else 0
    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int, text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {
        if (!list || !first || text !is Spanned || text.getSpanStart(this) != start) return
        val r = p.textSize / 5
        val style = p.style
        p.style = Paint.Style.FILL
        c.drawCircle(x + dir * (BULLET_MARGIN / 2f), (top + bottom) / 2f, r, p)
        p.style = style
    }
    fun with(styleId: String? = this.styleId, heading: Int = this.heading, list: Boolean = this.list, align: Align = this.align) =
        ParaSpan(styleId, heading, list, align)

    companion object {
        var BULLET_MARGIN = 48
    }
}

const val BASE_PT = 11f
private const val CHAR_FLAGS = Spanned.SPAN_EXCLUSIVE_INCLUSIVE
private const val PARA_FLAGS = Spanned.SPAN_PARAGRAPH

object RichText {

    fun toSpannable(paragraphs: List<WordParagraph>): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        if (paragraphs.isEmpty()) {
            sb.setSpan(ParaSpan(null, 0, false, Align.START), 0, 0, PARA_FLAGS)
            return sb
        }
        // Text first, spans afterwards: an INCLUSIVE span set while text is still being
        // appended would grow over every following paragraph.
        val runs = mutableListOf<Triple<Int, Int, RunStyle>>()
        val paras = mutableListOf<Triple<Int, Int, WordParagraph>>()
        paragraphs.forEachIndexed { i, p ->
            val start = sb.length
            for (r in p.runs) {
                val s = sb.length
                sb.append(r.text)
                runs += Triple(s, sb.length, r.style)
            }
            if (i < paragraphs.lastIndex) sb.append('\n')
            paras += Triple(start, sb.length, p)
        }
        runs.forEach { (s, e, st) -> applyRun(sb, s, e, st) }
        markPageBreaks(sb)
        paras.forEach { (start, end, p) ->
            sb.setSpan(ParaSpan(p.styleId, p.headingLevel, p.isList, p.align), start, end, PARA_FLAGS)
            if (p.headingLevel > 0 && end > start) {
                sb.setSpan(HeadingSizeSpan(p.headingLevel), start, end, PARA_FLAGS)
                sb.setSpan(HeadingWeightSpan(), start, end, PARA_FLAGS)
            }
        }
        return sb
    }

    private fun applyRun(sb: SpannableStringBuilder, s: Int, e: Int, st: RunStyle) {
        if (s >= e) return
        if (st.bold && st.italic) sb.setSpan(StyleSpan(Typeface.BOLD_ITALIC), s, e, CHAR_FLAGS)
        else if (st.bold) sb.setSpan(StyleSpan(Typeface.BOLD), s, e, CHAR_FLAGS)
        else if (st.italic) sb.setSpan(StyleSpan(Typeface.ITALIC), s, e, CHAR_FLAGS)
        if (st.underline) sb.setSpan(UnderlineSpan(), s, e, CHAR_FLAGS)
        if (st.strike) sb.setSpan(StrikethroughSpan(), s, e, CHAR_FLAGS)
        st.sizePt?.let { sb.setSpan(PtSizeSpan(it), s, e, CHAR_FLAGS) }
        st.color?.let { sb.setSpan(ForegroundColorSpan(0xFF000000.toInt() or it), s, e, CHAR_FLAGS) }
        st.highlight?.let { sb.setSpan(BackgroundColorSpan(0xFF000000.toInt() or it), s, e, CHAR_FLAGS) }
        st.font?.let { sb.setSpan(FontNameSpan(it), s, e, CHAR_FLAGS) }
        if (st.vertAlign != io.matita.engine.word.VertAlign.BASELINE) sb.setSpan(VertSpan(st.vertAlign == io.matita.engine.word.VertAlign.SUPER), s, e, CHAR_FLAGS)
        st.link?.let { sb.setSpan(LinkSpan(it), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    /** Page breaks in [sb] get their visible mark. */
    fun markPageBreaks(sb: android.text.Spannable, from: Int = 0, to: Int = sb.length) {
        for (i in from until to) if (sb[i] == io.matita.engine.word.WordSession.PAGE_BREAK && sb.getSpans(i, i + 1, PageBreakSpan::class.java).isEmpty())
            sb.setSpan(PageBreakSpan(PageBreakSpan.LABEL), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Back to the engine model. IME composing/spell-check spans are ignored. */
    fun fromSpannable(text: Spanned): List<WordParagraph> {
        val out = mutableListOf<WordParagraph>()
        var start = 0
        while (start <= text.length) {
            var end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val para = paraAt(text, start, end)
            out += WordParagraph(
                sourceIndex = -1,
                runs = runs(text, start, end),
                align = para?.align ?: Align.START,
                styleId = para?.styleId,
                headingLevel = para?.heading ?: 0,
                isList = para?.list ?: false,
                pictureIds = pictureIds(text, start, end),
            )
            if (end >= text.length) break
            start = end + 1
        }
        return out
    }

    /** The identity of each picture in [start, end), or null if one cannot be identified. */
    private fun pictureIds(text: Spanned, start: Int, end: Int): List<Long>? {
        val ids = mutableListOf<Long>()
        for (i in start until end) {
            if (text[i] != io.matita.engine.word.WordSession.PICTURE) continue
            val span = text.getSpans(i, i + 1, PictureSpan::class.java).firstOrNull { text.getSpanStart(it) == i } ?: return null
            if (span.id < 0) return null
            ids += span.id
        }
        return ids
    }

    fun paraAt(text: Spanned, start: Int, end: Int): ParaSpan? =
        text.getSpans(start, maxOf(start, end), ParaSpan::class.java)
            .filter { text.getSpanStart(it) <= start }
            .maxByOrNull { text.getSpanStart(it) }
            ?: text.getSpans(start, maxOf(start, end), ParaSpan::class.java).firstOrNull()

    private fun isEditorSpan(text: Spanned, span: Any) = (text.getSpanFlags(span) and Spanned.SPAN_COMPOSING) == 0

    private fun runs(text: Spanned, start: Int, end: Int): List<TextRun> {
        val out = mutableListOf<TextRun>()
        var i = start
        while (i < end) {
            val next = text.nextSpanTransition(i, end, android.text.style.CharacterStyle::class.java)
            val st = styleAt(text, i, next)
            val s = text.subSequence(i, next).toString()
            val last = out.lastOrNull()
            if (last != null && last.style == st) out[out.lastIndex] = TextRun(last.text + s, st) else out += TextRun(s, st)
            i = next
        }
        return out
    }

    fun styleAt(text: Spanned, s: Int, e: Int): RunStyle {
        fun <T> has(c: Class<T>, pred: (T) -> Boolean = { true }) =
            text.getSpans(s, e, c).any { isEditorSpan(text, it!!) && text.getSpanStart(it) <= s && text.getSpanEnd(it) >= e && pred(it) }
        fun <T> find(c: Class<T>) = text.getSpans(s, e, c).lastOrNull { isEditorSpan(text, it!!) && text.getSpanStart(it) <= s && text.getSpanEnd(it) >= e }
        val bold = has(StyleSpan::class.java) { it.style == Typeface.BOLD || it.style == Typeface.BOLD_ITALIC }
        val italic = has(StyleSpan::class.java) { it.style == Typeface.ITALIC || it.style == Typeface.BOLD_ITALIC }
        return RunStyle(
            bold = bold, italic = italic,
            underline = text.getSpans(s, e, UnderlineSpan::class.java).any { isEditorSpan(text, it) && it.javaClass == UnderlineSpan::class.java && text.getSpanStart(it) <= s && text.getSpanEnd(it) >= e },
            strike = has(StrikethroughSpan::class.java),
            sizePt = find(PtSizeSpan::class.java)?.pt,
            color = find(ForegroundColorSpan::class.java)?.foregroundColor?.and(0xFFFFFF),
            font = find(FontNameSpan::class.java)?.name,
            highlight = find(BackgroundColorSpan::class.java)?.backgroundColor?.and(0xFFFFFF),
            vertAlign = find(VertSpan::class.java)?.let { if (it.sup) io.matita.engine.word.VertAlign.SUPER else io.matita.engine.word.VertAlign.SUB } ?: io.matita.engine.word.VertAlign.BASELINE,
            link = find(LinkSpan::class.java)?.url,
        )
    }

    // ------------------------------------------------------------ editing helpers

    enum class Toggle { BOLD, ITALIC, UNDERLINE, STRIKE, SUPER, SUB }

    /** Toggles a character style on [s, e). Applies to the whole range if any part lacks it. */
    fun toggle(ed: Editable, s: Int, e: Int, t: Toggle) {
        if (s >= e) return
        val allHave = (s until e).all { i ->
            val st = styleAt(ed, i, i + 1)
            isOn(st, t)
        }
        rewrite(ed, s, e) { st -> set(st, t, !allHave) }
    }

    fun isOn(st: RunStyle, t: Toggle) = when (t) {
        Toggle.BOLD -> st.bold; Toggle.ITALIC -> st.italic; Toggle.UNDERLINE -> st.underline; Toggle.STRIKE -> st.strike
        Toggle.SUPER -> st.vertAlign == io.matita.engine.word.VertAlign.SUPER
        Toggle.SUB -> st.vertAlign == io.matita.engine.word.VertAlign.SUB
    }

    fun set(st: RunStyle, t: Toggle, on: Boolean): RunStyle = when (t) {
        Toggle.BOLD -> st.copy(bold = on)
        Toggle.ITALIC -> st.copy(italic = on)
        Toggle.UNDERLINE -> st.copy(underline = on)
        Toggle.STRIKE -> st.copy(strike = on)
        Toggle.SUPER -> st.copy(vertAlign = if (on) io.matita.engine.word.VertAlign.SUPER else io.matita.engine.word.VertAlign.BASELINE)
        Toggle.SUB -> st.copy(vertAlign = if (on) io.matita.engine.word.VertAlign.SUB else io.matita.engine.word.VertAlign.BASELINE)
    }

    /** Rewrites the run styles of [s, e) with [f], splitting spans at the edges. */
    fun rewrite(ed: Editable, s: Int, e: Int, f: (RunStyle) -> RunStyle) {
        if (s >= e) return
        // Capture per-segment styles first, then clear and re-apply.
        val segments = mutableListOf<Triple<Int, Int, RunStyle>>()
        var i = s
        while (i < e) {
            val n = ed.nextSpanTransition(i, e, android.text.style.CharacterStyle::class.java)
            segments += Triple(i, n, f(styleAt(ed, i, n)))
            i = n
        }
        clearCharSpans(ed, s, e)
        segments.forEach { (a, b, st) -> applyRunTo(ed, a, b, st) }
    }

    fun applyRunTo(ed: Editable, s: Int, e: Int, st: RunStyle) {
        val tmp = SpannableStringBuilder(" ".repeat(e - s))
        applyRun(tmp, 0, e - s, st)
        tmp.getSpans(0, tmp.length, Any::class.java).forEach { ed.setSpan(it, s, e, tmp.getSpanFlags(it)) }
    }

    /** Removes our character spans from [s, e), re-adding the parts outside the range. */
    private fun clearCharSpans(ed: Editable, s: Int, e: Int) {
        val kinds = listOf(StyleSpan::class.java, UnderlineSpan::class.java, StrikethroughSpan::class.java, PtSizeSpan::class.java,
            ForegroundColorSpan::class.java, BackgroundColorSpan::class.java, FontNameSpan::class.java, VertSpan::class.java, LinkSpan::class.java)
        for (k in kinds) for (span in ed.getSpans(s, e, k)) {
            if (!isEditorSpan(ed, span)) continue
            if (k == UnderlineSpan::class.java && span.javaClass != UnderlineSpan::class.java) continue
            val a = ed.getSpanStart(span); val b = ed.getSpanEnd(span); val flags = ed.getSpanFlags(span)
            ed.removeSpan(span)
            if (a < s) ed.setSpan(clone(span), a, s, flags)
            if (b > e) ed.setSpan(clone(span), e, b, flags)
        }
    }

    private fun clone(span: Any): Any = when (span) {
        is PtSizeSpan -> PtSizeSpan(span.pt)
        is StyleSpan -> StyleSpan(span.style)
        is ForegroundColorSpan -> ForegroundColorSpan(span.foregroundColor)
        is BackgroundColorSpan -> BackgroundColorSpan(span.backgroundColor)
        is FontNameSpan -> FontNameSpan(span.name)
        is StrikethroughSpan -> StrikethroughSpan()
        is VertSpan -> VertSpan(span.sup)
        is LinkSpan -> LinkSpan(span.url)
        else -> UnderlineSpan()
    }

    /** Paragraph bounds [start, end) containing the selection (end excludes the '\n'). */
    fun paragraphRange(text: CharSequence, s: Int, e: Int): IntRange {
        val a = text.lastIndexOf('\n', (s - 1).coerceAtLeast(0)).let { if (s == 0 || it < 0) 0 else it + 1 }
        val b = text.indexOf('\n', e).let { if (it < 0) text.length else it }
        return a until b
    }

    /** Applies a paragraph format to every paragraph touched by [s, e). */
    fun setParagraph(ed: Editable, s: Int, e: Int, f: (ParaSpan) -> ParaSpan) {
        val range = paragraphRange(ed, s, e)
        var start = range.first
        while (start <= range.last + 1 && start <= ed.length) {
            val end = ed.indexOf('\n', start).let { if (it < 0) ed.length else it }
            val endIncl = if (end < ed.length) end + 1 else end
            val old = paraAt(ed, start, end) ?: ParaSpan(null, 0, false, Align.START)
            replaceParagraphSpan(ed, start, endIncl, f(old))
            if (end >= ed.length || end >= range.last + 1) break
            start = end + 1
        }
    }

    private fun replaceParagraphSpan(ed: Editable, pStart: Int, pEnd: Int, new: ParaSpan) {
        for (kind in listOf(ParaSpan::class.java, HeadingSizeSpan::class.java, HeadingWeightSpan::class.java)) {
            for (span in ed.getSpans(pStart, maxOf(pStart, pEnd), kind)) {
                val a = ed.getSpanStart(span); val b = ed.getSpanEnd(span)
                if (b < pStart || a > pEnd || (b == pStart && pEnd > pStart)) continue
                ed.removeSpan(span)
                // keep the parts of the span that belong to other paragraphs
                if (a < pStart) ed.setSpan(copyPara(span), a, pStart, PARA_FLAGS)
                if (b > pEnd) ed.setSpan(copyPara(span), pEnd, b, PARA_FLAGS)
            }
        }
        ed.setSpan(new, pStart, pEnd, PARA_FLAGS)
        if (new.heading > 0 && pEnd > pStart) {
            ed.setSpan(HeadingSizeSpan(new.heading), pStart, pEnd, PARA_FLAGS)
            ed.setSpan(HeadingWeightSpan(), pStart, pEnd, PARA_FLAGS)
        }
    }

    private fun copyPara(span: Any): Any = when (span) {
        is ParaSpan -> span.with()
        is HeadingSizeSpan -> HeadingSizeSpan(span.level)
        else -> HeadingWeightSpan()
    }
}
