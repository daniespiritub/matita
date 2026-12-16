// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.text

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.Spanned
import android.text.style.ImageSpan
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import io.matita.engine.word.Align
import io.matita.engine.word.RunStyle
import io.matita.engine.word.WordBlock
import io.matita.engine.word.WordContent
import io.matita.engine.word.WordSession
import kotlinx.coroutines.flow.MutableStateFlow

/** EditText that reports selection changes (to reset the pending style and update the toolbar). */
@SuppressLint("AppCompatCustomView")
class DocEditText(context: Context) : EditText(context) {
    var onSelection: ((Int, Int) -> Unit)? = null
    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onSelection?.invoke(selStart, selEnd)
    }
}

/** Snapshot-based undo/redo for one text area (formatting changes are undoable too). */
private class History(private val et: EditText, private val onChange: () -> Unit) {
    private val undo = ArrayDeque<Pair<SpannableStringBuilder, Int>>()
    private val redo = ArrayDeque<Pair<SpannableStringBuilder, Int>>()
    private var last: Pair<SpannableStringBuilder, Int> = snap()
    private var restoring = false
    private val handler = Handler(Looper.getMainLooper())
    private var commitPending = false
    private val commit = Runnable { commitPending = false; record() }
    private val limit get() = if (et.length() > 200_000) 8 else 40

    private fun snap() = SpannableStringBuilder(et.text).also { sb -> sb.getSpans(0, sb.length, FindMark::class.java).forEach { sb.removeSpan(it) } } to et.selectionStart.coerceAtLeast(0)

    /** Called after every edit; typing is grouped into one step per pause. */
    fun touched() {
        if (restoring) return
        handler.removeCallbacks(commit)
        handler.postDelayed(commit, 700)
        commitPending = true
        onChange()
    }

    /** Immediate step boundary (before/after a formatting command). */
    fun record() {
        if (restoring) return
        handler.removeCallbacks(commit)
        commitPending = false
        val now = snap()
        if (now.first.toString() == last.first.toString() && sameSpans(now.first, last.first)) return
        undo.addLast(last); if (undo.size > limit) undo.removeFirst()
        redo.clear()
        last = now
    }

    private fun sameSpans(a: SpannableStringBuilder, b: SpannableStringBuilder) =
        a.getSpans(0, a.length, Any::class.java).size == b.getSpans(0, b.length, Any::class.java).size &&
            RichText.fromSpannable(a) == RichText.fromSpannable(b)

    val canUndo get() = undo.isNotEmpty() || commitPending
    val canRedo get() = redo.isNotEmpty()

    fun undo() { record(); val prev = undo.removeLastOrNull() ?: return; redo.addLast(last); restore(prev) }
    fun redo() { val next = redo.removeLastOrNull() ?: return; undo.addLast(last); restore(next) }

    private fun restore(s: Pair<SpannableStringBuilder, Int>) {
        restoring = true
        et.setText(SpannableStringBuilder(s.first))
        et.setSelection(s.second.coerceIn(0, et.length()))
        last = s
        restoring = false
        onChange()
    }
}

/**
 * Builds the native editing surface for a [WordContent]: a ScrollView with
 * one EditText per run of paragraphs, editable tables, header and footer.
 * Native views give real IME behaviour, the system spell checker and full
 * TalkBack support for free.
 */
class TextEditorController(
    private val context: Context,
    private val original: WordContent,
    private val plainOnly: Boolean,
    zoom: Float,
    private val labels: Labels,
) {
    data class Labels(
        val header: String, val footer: String, val opaque: String, val body: String,
        val addRow: String = "+", val removeRow: String = "−",
    )

    val dirty = MutableStateFlow(false)
    /** Grows with every change; a save only clears [dirty] if nothing changed while it was writing. */
    @Volatile var edits = 0L; private set
    /** A destructive step waiting for the person's confirmation (shown by the screen). */
    val confirmRemoveRow = MutableStateFlow<(() -> Unit)?>(null)
    /** Bumped when the toolbar should re-read the current style. */
    val selectionTick = MutableStateFlow(0)

    private val textBlocks = mutableListOf<DocEditText>()
    private val tableCells = mutableListOf<MutableList<List<EditText>>>()
    private val histories = HashMap<EditText, History>()
    var header: EditText? = null; private set
    var footer: EditText? = null; private set
    var focused: DocEditText? = null; private set
    private var pending: RunStyle? = null
    var pageNumbers: Boolean = original.hasPageNumbers
        set(v) { field = v; markDirty() }

    private val dp = context.resources.displayMetrics.density
    private var baseSp = 17f * zoom

    val root: ScrollView = ScrollView(context).apply {
        isFillViewport = true
        clipToPadding = false
        setPadding((12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt(), (120 * dp).toInt())
    }
    private val paper = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = 6 * dp; setStroke(1, 0x22000000) }
        val p = (20 * dp).toInt()
        setPadding(p, p, p, p)
        elevation = 2 * dp
    }

    init {
        ParaSpan.BULLET_MARGIN = (22 * dp).toInt()
        root.addView(paper, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (!plainOnly) header = smallField(original.header, labels.header).also { paper.addView(it) }
        original.blocks.forEach { b ->
            when (b) {
                is WordBlock.Text -> paper.addView(textArea(b))
                is WordBlock.Table -> paper.addView(table(b))
                is WordBlock.Opaque -> paper.addView(TextView(context).apply {
                    text = labels.opaque; setTextColor(0xFF777777.toInt()); setTypeface(typeface, Typeface.ITALIC)
                    setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
                })
            }
        }
        if (!plainOnly) footer = smallField(original.footer, labels.footer).also { paper.addView(it) }
        // When the keyboard opens (or the phone turns) the visible area shrinks: keep the line
        // being typed on screen, not just the top of its text area.
        root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) root.post { revealCursor() }
        }
    }

    /** Scrolls just enough to show the cursor's line, with a little room around it. */
    fun revealCursor() {
        val et = focused?.takeIf { it.hasFocus() } ?: return
        val l = et.layout ?: return
        val line = l.getLineForOffset(et.selectionEnd.coerceIn(0, et.length()))
        val y0 = paper.top + et.top + l.getLineTop(line)
        val y1 = paper.top + et.top + l.getLineBottom(line)
        val margin = (24 * dp).toInt()
        when {
            y1 > root.scrollY + root.height - margin -> root.scrollTo(0, y1 - root.height + margin)
            y0 < root.scrollY + margin -> root.scrollTo(0, (y0 - margin).coerceAtLeast(0))
        }
    }

    private fun textArea(b: WordBlock.Text): DocEditText {
        val et = DocEditText(context)
        et.background = null
        et.setTextColor(Color.BLACK)
        et.setHintTextColor(0xFF888888.toInt())
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp)
        et.setLineSpacing(0f, 1.2f)
        et.gravity = Gravity.TOP or Gravity.START
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        et.isSingleLine = false
        // Keep the document and the format bar visible with the keyboard open (no full-screen IME in landscape).
        et.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
        et.minLines = 3
        et.contentDescription = labels.body
        et.setText(if (plainOnly) SpannableStringBuilder(b.paragraphs.joinToString("\n") { it.text }) else RichText.toSpannable(b.paragraphs).also { showPictures(it, b) }, TextView.BufferType.EDITABLE)
        et.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val h = History(et) { markDirty() }
        histories[et] = h
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val p = pending
                if (p != null && count > 0 && !plainOnly) {
                    val ed = et.text
                    et.post { if (start + count <= ed.length) RichText.rewrite(ed, start, start + count) { p } }
                }
            }
            override fun afterTextChanged(s: Editable?) { h.touched() }
        })
        et.onSelection = { _, _ -> pending = null; selectionTick.value++ }
        et.setOnFocusChangeListener { v, has -> if (has) { focused = v as DocEditText; selectionTick.value++ } }
        if (focused == null) focused = et
        textBlocks += et
        return et
    }

    /** Shows the document's pictures in place of their object characters (U+FFFC). */
    private fun showPictures(sb: SpannableStringBuilder, b: WordBlock.Text) {
        if (original.pictures.isEmpty()) return
        val maxW = (context.resources.displayMetrics.widthPixels - 80 * dp).toInt().coerceAtLeast(200)
        var offset = 0
        b.paragraphs.forEach { p ->
            val pics = original.pictures[p.sourceIndex].orEmpty()
            var k = 0
            p.text.forEachIndexed { i, ch ->
                if (ch == WordSession.PICTURE) {
                    val bytes = pics.getOrNull(k++)
                    val d = pictureDrawable(bytes, maxW)
                    sb.setSpan(PictureSpan(d, bytes?.let { WordSession.pictureId(it) } ?: -1L), offset + i, offset + i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            offset += p.text.length + 1
        }
    }

    private fun pictureDrawable(data: ByteArray?, maxW: Int): Drawable {
        val bmp = data?.let { bytes ->
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var sample = 1
            while (o.outWidth / sample > maxW * 2) sample *= 2
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) }.getOrNull()
        }
        if (bmp == null) {
            // Formats Android cannot draw (EMF/WMF): a neutral box, the picture itself is kept in the file.
            return GradientDrawable().apply { setColor(0xFFEDEFF3.toInt()); setStroke(1, 0xFFC4C8D0.toInt()); setBounds(0, 0, maxW / 2, (64 * dp).toInt()) }
        }
        // As wide as it would be on the page, but never taller than ~60 % of the screen (landscape).
        val dm = context.resources.displayMetrics
        val maxH = (minOf(dm.widthPixels, dm.heightPixels) * 0.6f).toInt()
        var w = minOf(maxW, (bmp.width * dp / 2).toInt().coerceAtLeast(bmp.width.coerceAtMost(maxW / 3)))
        var h = (w.toFloat() * bmp.height / bmp.width).toInt().coerceAtLeast(1)
        if (h > maxH) { w = (w.toFloat() * maxH / h).toInt().coerceAtLeast(1); h = maxH }
        return BitmapDrawable(context.resources, bmp).apply { setBounds(0, 0, w, h) }
    }

    /** Where the cursor is: (text block index, paragraph index inside it). */
    fun cursorParagraph(): Pair<Int, Int> {
        val et = focused ?: textBlocks.firstOrNull() ?: return 0 to 0
        val pos = et.selectionStart.coerceAtLeast(0)
        return textBlocks.indexOf(et).coerceAtLeast(0) to et.text.subSequence(0, pos).count { it == '\n' }
    }

    /** Scrolls to the first picture after paragraph [para] of text block [block] (after an insertion). */
    fun reveal(block: Int, para: Int) {
        val et = textBlocks.getOrNull(block) ?: return
        val text = et.text.toString()
        var line = 0; var pos = 0
        while (line < para + 1 && pos >= 0) { pos = text.indexOf('\n', pos).let { if (it < 0) -1 else it + 1 }; line++ }
        if (pos < 0) pos = text.length
        et.post {
            et.requestFocus(); et.setSelection(pos.coerceIn(0, et.length()))
            et.layout?.let { l -> root.smoothScrollTo(0, (et.top + paper.top + l.getLineTop(l.getLineForOffset(pos.coerceIn(0, et.length()))) - 80 * dp).toInt().coerceAtLeast(0)) }
        }
    }

    private fun cell(text: String) = EditText(context).apply {
        setText(text)
        setTextColor(Color.BLACK)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * 0.9f)
        background = GradientDrawable().apply { setColor(Color.WHITE); setStroke(1, 0xFF9E9E9E.toInt()) }
        setPadding((6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt())
        minHeight = (44 * dp).toInt()
        imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { markDirty() }
        })
    }

    private fun table(b: WordBlock.Table): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val t = TableLayout(context)
        t.isStretchAllColumns = true
        t.setPadding(0, (8 * dp).toInt(), 0, (4 * dp).toInt())
        val cells = mutableListOf<List<EditText>>()
        fun addRow(texts: List<String>) {
            val tr = TableRow(context)
            val fields = texts.map { cell(it) }
            fields.forEach { tr.addView(it, TableRow.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
            t.addView(tr)
            cells += fields
        }
        b.cells.forEach { addRow(it) }
        tableCells += cells
        box.addView(t)
        if (!plainOnly) {
            val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
            fun button(label: String, onClick: () -> Unit) = android.widget.Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                text = label; isAllCaps = false; setTextColor(0xFF3451D1.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                minHeight = (48 * dp).toInt()
                setOnClickListener { onClick() }
            }
            val remove = button(labels.removeRow) {}
            fun refresh() { remove.isEnabled = cells.size > 1; remove.alpha = if (cells.size > 1) 1f else 0.4f }
            remove.setOnClickListener {
                if (cells.size <= 1) return@setOnClickListener
                val drop = { cells.removeAt(cells.lastIndex); t.removeViewAt(t.childCount - 1); refresh(); markDirty() }
                if (cells.last().all { it.text.isBlank() }) drop() else confirmRemoveRow.value = drop
            }
            bar.addView(button(labels.addRow) {
                addRow(List(cells.lastOrNull()?.size ?: 1) { "" })
                refresh(); markDirty()
                cells.last().firstOrNull()?.requestFocus()
            })
            bar.addView(remove)
            refresh()
            box.addView(bar)
        }
        return box
    }

    private fun smallField(text: String, hint: String) = EditText(context).apply {
        setText(text)
        this.hint = hint
        contentDescription = hint
        setTextColor(0xFF555555.toInt()); setHintTextColor(0xFFAAAAAA.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * 0.8f)
        background = null
        imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
        gravity = Gravity.CENTER_HORIZONTAL
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { markDirty() }
        })
    }

    private fun markDirty() { edits++; dirty.value = true }
    /** Clears the unsaved mark only if the document is still as it was when [at] was read. */
    fun markSaved(at: Long = edits) { if (edits == at) dirty.value = false }

    fun setZoom(z: Float) {
        baseSp = 17f * z
        textBlocks.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp) }
        tableCells.flatten().flatten().forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * 0.9f) }
    }

    // ----------------------------------------------------------- content

    /** Current content in the engine's model, blocks in the original order. */
    fun content(): WordContent {
        var ti = 0; var tbi = 0
        val blocks = original.blocks.map { b ->
            when (b) {
                is WordBlock.Text -> {
                    val et = textBlocks[ti++]
                    WordBlock.Text(if (plainOnly) et.text.toString().split('\n').map { io.matita.engine.word.WordParagraph(-1, listOf(io.matita.engine.word.TextRun(it))) }
                    else RichText.fromSpannable(et.text))
                }
                is WordBlock.Table -> b.copy(cells = tableCells[tbi++].map { r -> r.map { it.text.toString() } })
                is WordBlock.Opaque -> b
            }
        }
        return original.copy(blocks = blocks, header = header?.text?.toString().orEmpty(), footer = footer?.text?.toString().orEmpty(), hasPageNumbers = pageNumbers)
    }

    fun plainText(): String = textBlocks.joinToString("\n") { it.text.toString() }

    /** Text areas for PDF export / printing. */
    fun areas(): List<Any> {
        var ti = 0; var tbi = 0
        return original.blocks.mapNotNull { b ->
            when (b) {
                is WordBlock.Text -> textBlocks[ti++].text
                is WordBlock.Table -> tableCells[tbi++].map { r -> r.map { it.text.toString() } }
                else -> null
            }
        }
    }

    // ----------------------------------------------------------- commands

    private fun target(): Triple<DocEditText, Int, Int>? {
        val et = focused ?: textBlocks.firstOrNull() ?: return null
        return Triple(et, et.selectionStart.coerceAtLeast(0), et.selectionEnd.coerceAtLeast(0))
    }

    /** Style at the cursor, for the toolbar's on/off states. */
    fun currentStyle(): RunStyle {
        pending?.let { return it }
        val (et, s, e) = target() ?: return RunStyle()
        if (et.length() == 0) return RunStyle()
        val a = if (s == e) (s - 1).coerceAtLeast(0) else s
        val b = if (s == e) (a + 1).coerceAtMost(et.length()) else e
        return RichText.styleAt(et.text, a, b)
    }

    fun currentParagraph(): ParaSpan? {
        val (et, s, e) = target() ?: return null
        val r = RichText.paragraphRange(et.text, s, e)
        return RichText.paraAt(et.text, r.first, r.last + 1)
    }

    private fun charCommand(f: (RunStyle) -> RunStyle) {
        val (et, s, e) = target() ?: return
        val h = histories[et]
        if (s == e) { pending = f(currentStyle()); selectionTick.value++; return }
        h?.record()
        RichText.rewrite(et.text, s, e, f)
        h?.record(); markDirty(); selectionTick.value++
    }

    fun toggle(t: RichText.Toggle) {
        val (et, s, e) = target() ?: return
        if (s != e) {
            // Mixed selection: if any part lacks the style, the whole selection gets it (as Word does).
            val h = histories[et]
            h?.record(); RichText.toggle(et.text, minOf(s, e), maxOf(s, e), t); h?.record()
            markDirty(); selectionTick.value++
            return
        }
        toggleAtCursor(t)
    }

    private fun toggleAtCursor(t: RichText.Toggle) = charCommand { st ->
        val on = when (t) { RichText.Toggle.BOLD -> st.bold; RichText.Toggle.ITALIC -> st.italic; RichText.Toggle.UNDERLINE -> st.underline; RichText.Toggle.STRIKE -> st.strike }
        when (t) {
            RichText.Toggle.BOLD -> st.copy(bold = !on)
            RichText.Toggle.ITALIC -> st.copy(italic = !on)
            RichText.Toggle.UNDERLINE -> st.copy(underline = !on)
            RichText.Toggle.STRIKE -> st.copy(strike = !on)
        }
    }

    fun setSize(pt: Float?) = charCommand { it.copy(sizePt = pt) }
    fun growSize(delta: Float) = charCommand { it.copy(sizePt = ((it.sizePt ?: BASE_PT) + delta).coerceIn(6f, 96f)) }
    fun setColor(rgb: Int?) = charCommand { it.copy(color = rgb) }
    fun setHighlight(rgb: Int?) = charCommand { it.copy(highlight = rgb) }
    fun clearFormatting() = charCommand { RunStyle(font = it.font) }

    private fun paraCommand(f: (ParaSpan) -> ParaSpan) {
        val (et, s, e) = target() ?: return
        val h = histories[et]
        h?.record()
        RichText.setParagraph(et.text, s, e, f)
        h?.record(); markDirty(); selectionTick.value++
    }

    fun setAlign(a: Align) = paraCommand { it.with(align = a) }
    fun toggleList() = paraCommand { it.with(list = !it.list) }
    /** level 0 = normal paragraph. [styleId] must exist in the document (see WordContent.paragraphStyles). */
    fun setHeading(level: Int, styleId: String?) = paraCommand { it.with(styleId = styleId, heading = level) }

    fun insertAtCursor(text: String) {
        val (et, s, e) = target() ?: return
        histories[et]?.record()
        et.text.replace(s, e, text)
        histories[et]?.record()
    }

    fun undo() { focused?.let { histories[it]?.undo() } }
    fun redo() { focused?.let { histories[it]?.redo() } }
    fun canUndo() = focused?.let { histories[it]?.canUndo } ?: false
    fun canRedo() = focused?.let { histories[it]?.canRedo } ?: false

    // ----------------------------------------------------------- find & replace

    data class Match(val block: Int, val start: Int, val end: Int)

    fun findAll(query: String, matchCase: Boolean): List<Match> {
        if (query.isEmpty()) return emptyList()
        val out = mutableListOf<Match>()
        textBlocks.forEachIndexed { bi, et ->
            val text = et.text.toString()
            var i = text.indexOf(query, 0, !matchCase)
            while (i >= 0) { out += Match(bi, i, i + query.length); i = text.indexOf(query, i + query.length, !matchCase) }
        }
        return out
    }

    /**
     * Shows a search result. While the search field is being typed in ([focus] false) the
     * result is only marked and scrolled to: the keyboard keeps writing in the search field.
     */
    fun select(m: Match, focus: Boolean = true) {
        clearFindMark()
        val et = textBlocks.getOrNull(m.block) ?: return
        if (m.end > et.length()) return
        if (focus) { et.requestFocus(); et.setSelection(m.start, m.end) }
        else et.text.setSpan(FindMark(0xFFFFD54F.toInt()), m.start, m.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        et.post { et.layout?.let { l -> root.smoothScrollTo(0, (et.top + paper.top + l.getLineTop(l.getLineForOffset(m.start)) - 80 * dp).toInt().coerceAtLeast(0)) } }
    }

    fun clearFindMark() = textBlocks.forEach { et -> et.text.getSpans(0, et.length(), FindMark::class.java).forEach { et.text.removeSpan(it) } }

    fun replace(m: Match, with: String) {
        val et = textBlocks[m.block]
        histories[et]?.record()
        et.text.replace(m.start, m.end, with)
        histories[et]?.record()
    }

    /** Replaces every match; returns how many were replaced. */
    fun replaceAll(query: String, with: String, matchCase: Boolean): Int {
        val matches = findAll(query, matchCase)
        matches.groupBy { it.block }.forEach { (bi, ms) ->
            val et = textBlocks[bi]
            histories[et]?.record()
            ms.sortedByDescending { it.start }.forEach { et.text.replace(it.start, it.end, with) }
            histories[et]?.record()
        }
        return matches.size
    }

    data class Counts(val words: Int, val chars: Int, val charsNoSpaces: Int, val paragraphs: Int)

    fun counts(): Counts {
        val t = plainText() + "\n" + tableCells.flatten().flatten().joinToString("\n") { it.text }
        val words = Regex("""[\p{L}\p{N}][\p{L}\p{N}'’\-]*""").findAll(t).count()
        return Counts(words, t.count { it != '\n' }, t.count { !it.isWhitespace() }, plainText().split('\n').count { it.isNotBlank() })
    }
}
