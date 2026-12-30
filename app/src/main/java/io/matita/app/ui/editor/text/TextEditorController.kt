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
    /** Ctrl + letter from a physical keyboard; true when handled. */
    var onShortcut: ((Char, Boolean) -> Boolean)? = null
    override fun onKeyShortcut(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val ch = event.getUnicodeChar(0).toChar().lowercaseChar()
        if (event.isCtrlPressed && onShortcut?.invoke(ch, event.isShiftPressed) == true) return true
        return super.onKeyShortcut(keyCode, event)
    }
    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onSelection?.invoke(selStart, selEnd)
    }

    /** Backspace at the very start (false) or Delete at the very end (true); true when handled. */
    var onEdgeDelete: ((Boolean) -> Boolean)? = null
    private fun edge(code: Int): Boolean = when {
        code == android.view.KeyEvent.KEYCODE_DEL && selectionStart == 0 && selectionEnd == 0 -> onEdgeDelete?.invoke(false) == true
        code == android.view.KeyEvent.KEYCODE_FORWARD_DEL && selectionStart == length() && selectionEnd == length() -> onEdgeDelete?.invoke(true) == true
        else -> false
    }
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean = edge(keyCode) || super.onKeyDown(keyCode, event)
    override fun onCreateInputConnection(outAttrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? {
        val ic = super.onCreateInputConnection(outAttrs) ?: return null
        // Some keyboards delete through the connection instead of sending the key.
        return object : android.view.inputmethod.InputConnectionWrapper(ic, true) {
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (beforeLength > 0 && afterLength == 0 && selectionStart == 0 && selectionEnd == 0 && onEdgeDelete?.invoke(false) == true) return true
                return super.deleteSurroundingText(beforeLength, afterLength)
            }
        }
    }

    // «Justify» on screen. Android only justifies a whole field, not one paragraph, so it is turned
    // on when that changes nothing else: every paragraph that is not justified fits on one line
    // (titles, short lines), and the last line of a paragraph is never stretched anyway.
    private val justify = Runnable { updateJustify() }
    fun scheduleJustify() { removeCallbacks(justify); postDelayed(justify, 120) }
    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        @Suppress("SENSELESS_COMPARISON") if (justify != null) scheduleJustify() // called by the super constructor, before the field exists
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); scheduleJustify() }
    /** Reading view: every paragraph justified (with hyphenation the lines stay even). */
    var readingJustify = false
        set(v) { field = v; scheduleJustify() }

    private fun updateJustify() {
        if (android.os.Build.VERSION.SDK_INT < 26) return
        if (readingJustify) { if (justificationMode != android.text.Layout.JUSTIFICATION_MODE_INTER_WORD) justificationMode = android.text.Layout.JUSTIFICATION_MODE_INTER_WORD; return }
        val l = layout ?: return
        val t = text ?: return
        var anyJustified = false
        var safe = true
        var start = 0
        while (start <= t.length && safe) {
            val end = t.indexOf('\n', start).let { if (it < 0) t.length else it }
            if (RichText.paraAt(t, start, end)?.align == Align.JUSTIFY) anyJustified = true
            else if (end > start && l.getLineForOffset(end) != l.getLineForOffset(start)) safe = false
            start = end + 1
        }
        val want = if (anyJustified && safe) android.text.Layout.JUSTIFICATION_MODE_INTER_WORD else android.text.Layout.JUSTIFICATION_MODE_NONE
        if (justificationMode != want) justificationMode = want
    }
}

/** The page's scroller: two fingers zoom the text (and are not taken as a tap or a scroll). */
class ZoomScrollView(context: Context, private val onScale: (Float) -> Unit) : ScrollView(context) {
    private val detector = android.view.ScaleGestureDetector(context, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: android.view.ScaleGestureDetector): Boolean { onScale(d.scaleFactor); return true }
    })
    private var scaling = false
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        detector.onTouchEvent(ev)
        if (ev.pointerCount >= 2 && !scaling) {
            scaling = true
            val cancel = android.view.MotionEvent.obtain(ev).apply { action = android.view.MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(cancel); cancel.recycle()
        }
        if (scaling) {
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) scaling = false
            return true
        }
        return super.dispatchTouchEvent(ev)
    }
}

/** One entry of the document-wide undo order; [withPrevious] steps are undone together with the one before. */
private class Step(val h: History, val withPrevious: Boolean)

/** One state of a field: its text with formatting, where the cursor was, and a number to recognise it. */
private class Snap(val text: SpannableStringBuilder, val cursor: Int, val version: Long)

/**
 * Snapshot-based undo/redo for one field (formatting changes are undoable too). The editor keeps
 * one order across all fields, so «Undo» takes back the last change wherever it was made.
 */
private class History(private val et: EditText, private val onStep: (History) -> Unit, private val onChange: () -> Unit, private val onRestored: () -> Unit) {
    private val undo = ArrayDeque<Snap>()
    private val redo = ArrayDeque<Snap>()
    private var last: Snap = snap(0)
    private var restoring = false
    private val handler = Handler(Looper.getMainLooper())
    private var commitPending = false
    private val commit = Runnable { commitPending = false; record() }
    private val limit get() = if (et.length() > 200_000) 8 else 40
    /** The version that is in the file (after opening or saving). */
    var savedVersion = 0L

    /** The field's text without the keyboard's own marks (word being composed, suggestions) or search marks. */
    private fun snap(version: Long) = Snap(SpannableStringBuilder(et.text).also { sb ->
        sb.getSpans(0, sb.length, Any::class.java).forEach {
            if (it is FindMark || (sb.getSpanFlags(it) and Spanned.SPAN_COMPOSING) != 0 || it is android.text.style.SuggestionSpan || it.javaClass.name.contains("SpellCheck")) sb.removeSpan(it)
        }
    }, et.selectionStart.coerceAtLeast(0), version)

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
        if (same(et.text, last.text)) return
        undo.addLast(last); if (undo.size > limit) undo.removeFirst()
        redo.clear()
        last = snap(nextVersion++)
        onStep(this)
    }

    /** Same text and same formatting — compared cheaply (no conversion of the whole document). */
    private fun same(a: CharSequence, b: SpannableStringBuilder): Boolean {
        if (a.length != b.length || a.toString() != b.toString()) return false
        if (a !is Spanned) return true
        // Each format object and where it is. Changing a paragraph's alignment puts a new object of the
        // same kind in the same place: comparing kinds only would miss it (no undo step, no "unsaved").
        fun sig(t: Spanned): Map<Any, Long> = t.getSpans(0, t.length, Any::class.java)
            .filter { it !is FindMark && it !is android.text.NoCopySpan && (t.getSpanFlags(it) and Spanned.SPAN_COMPOSING) == 0 && it !is android.text.style.SuggestionSpan && !it.javaClass.name.contains("SpellCheck") }
            .associateWith { (t.getSpanStart(it).toLong() shl 32) or t.getSpanEnd(it).toLong() }
        return sig(a) == sig(b)
    }

    val canUndo get() = undo.isNotEmpty() || commitPending
    val canRedo get() = redo.isNotEmpty()
    val atSaved get() = !commitPending && last.version == savedVersion

    fun markSaved() { record(); savedVersion = last.version }

    fun undo(): Boolean { record(); val prev = undo.removeLastOrNull() ?: return false; redo.addLast(last); restore(prev); return true }
    fun redo(): Boolean { val next = redo.removeLastOrNull() ?: return false; undo.addLast(last); restore(next); return true }

    private fun restore(s: Snap) {
        restoring = true
        val before = et.text.toString()
        // The keyboard may still hold the word being typed: let it go first, or it would type it back in.
        val imm = et.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        et.clearComposingText()
        imm.restartInput(et)
        val edge = et.text.getSpans(0, et.length(), PieceEdge::class.java).firstOrNull() // not part of the snapshot
        et.setText(SpannableStringBuilder(s.text))
        edge?.let { et.text.setSpan(it, 0, et.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE) }
        // The cursor goes back where the change was, not to the start of the text.
        val now = s.text.toString()
        var i = 0
        while (i < before.length && i < now.length && before[i] == now[i]) i++
        var j = 0
        while (j < before.length - i && j < now.length - i && before[before.length - 1 - j] == now[now.length - 1 - j]) j++
        et.requestFocus()
        et.setSelection((now.length - j).coerceIn(0, et.length()))
        imm.restartInput(et)
        last = s
        restoring = false
        onChange()
        onRestored()
    }

    companion object { private var nextVersion = 1L }
}

/**
 * Builds the native editing surface for a [WordContent]: a ScrollView with
 * one EditText per run of paragraphs, editable tables, header and footer.
 * Native views give real IME behaviour, the system spell checker and full
 * TalkBack support for free.
 */
/** Paragraphs and characters per piece of a long text (see blockChunks). */
// Each key press re-lays out its whole piece: small pieces keep typing fast in long documents.
private const val PIECE = 10
private const val PIECE_CHARS = 3_000

class TextEditorController(
    private val context: Context,
    private val original: WordContent,
    private val plainOnly: Boolean,
    zoom: Float,
    private val labels: Labels,
) {
    data class Labels(
        val header: String, val footer: String, val opaque: String, val body: String,
        val addRow: String = "+", val removeRow: String = "−", val pageBreak: String = "Page break",
    )

    val dirty = MutableStateFlow(false)
    /** Grows with every change; a save only clears [dirty] if nothing changed while it was writing. */
    @Volatile var edits = 0L; private set
    /** A destructive step waiting for the person's confirmation (shown by the screen). */
    val confirmRemoveRow = MutableStateFlow<(() -> Unit)?>(null)
    /** Bumped when the toolbar should re-read the current style. */
    val selectionTick = MutableStateFlow(0)

    private val textBlocks = mutableListOf<DocEditText>()
    /**
     * The fields of each text block. A long text is shown in several fields ("pieces") one under
     * the other: Android lays out again every styled word after the cursor at each key press, so one
     * field with a whole book in it would take seconds per letter. The pieces look like one text.
     */
    private val blockChunks = mutableListOf<MutableList<DocEditText>>()
    /** One table on the page: its cells, where its rows and columns came from, and whether it was deleted. */
    private inner class TableView(val block: WordBlock.Table) {
        val rows = mutableListOf<MutableList<EditText>>()
        val rowOrigin = MutableList(block.cells.size) { it }
        val colOrigin = MutableList(block.cells.firstOrNull()?.size ?: 0) { it }
        var deleted = false
        var reshaped = false
        val table = TableLayout(context)
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        /** «Add row» under the table (hidden while reading). */
        var bar: View? = null
        fun texts() = rows.map { r -> r.map { it.text.toString() } }
    }
    private val tables = mutableListOf<TableView>()
    private val tableCells: List<List<List<EditText>>> get() = tables.filterNot { it.deleted }.map { it.rows }
    /** Save (Ctrl+S) and find (Ctrl+F), handled by the screen. */
    var shortcut: ((Char) -> Boolean)? = null

    /** Short messages for the person (e.g. why a column cannot be added). */
    val notice = MutableStateFlow<String?>(null)
    private val histories = HashMap<EditText, History>()
    /** Which field each recorded step belongs to, newest last (one «Undo» for the whole document). */
    private val undoOrder = ArrayDeque<Step>()
    private val redoOrder = ArrayDeque<Step>()
    /** While > 0, new steps join the previous one (one «Undo» takes back the whole change). */
    private var grouping = 0
    private var groupStarted = false
    private fun grouped(block: () -> Unit) { grouping++; groupStarted = false; try { block() } finally { grouping-- } }
    /** Changes that cannot be undone (rows, page numbers): the document stays unsaved until saved. */
    private var structuralSinceSave = false
    var header: EditText? = null; private set
    var footer: EditText? = null; private set
    var focused: DocEditText? = null; private set
    /** The field with the cursor: the text, a table cell, the header or the footer. */
    var active: EditText? = null; private set
    /** Formatting applies to the document text; header, footer and cells are plain text. */
    val activeIsText: Boolean get() = active == null || active is DocEditText
    /** Pictures added while editing, by their content id; written into the file on save. */
    private val newPictures = HashMap<Long, io.matita.engine.word.NewPicture>()
    private var pending: RunStyle? = null
    var pageNumbers: Boolean = original.hasPageNumbers
        set(v) { field = v; structuralSinceSave = true; markDirty() }
    /** Page width and height (twips), as in the document. */
    val pageSize: IntArray? get() = original.pageSize
    /** Page margins (twips: top, right, bottom, left). */
    var margins: IntArray? = original.margins
        set(v) { field = v; structuralSinceSave = true; markDirty() }
    /** Text columns of the page (1 = none); shown in the page view, printed and saved. */
    var columns: Int = original.columns
        set(v) { if (v != field) { field = v; structuralSinceSave = true; markDirty() } }
    val columnGapTwips: Int get() = original.columnGapTwips

    private val dp = context.resources.displayMetrics.density
    /** Indexes on the page, with what the file says about them (title, page numbers). */
    private val tocs = ArrayList<Pair<TocView, WordBlock.Opaque>>()
    private val tocRefresh = Runnable { refreshToc() }
    private var baseSp = 17f * zoom

    /** Current zoom; changes with a pinch (the screen keeps it for next time). */
    val zoomLevel = MutableStateFlow(zoom)

    val root: ScrollView = ZoomScrollView(context) { f ->
        val z = (zoomLevel.value * f).coerceIn(0.6f, 2.5f)
        if (kotlin.math.abs(z - zoomLevel.value) > 0.005f) { zoomLevel.value = z; applyZoom(z) }
    }.apply {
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

    private fun track(et: EditText) {
        histories[et] = History(et, onStep = { h ->
                val link = grouping > 0 && groupStarted
                if (grouping > 0) groupStarted = true
                undoOrder.addLast(Step(h, link))
                while (undoOrder.size > 200 || undoOrder.firstOrNull()?.withPrevious == true) undoOrder.removeFirst()
                redoOrder.clear()
            },
            onChange = { markDirty() }, onRestored = { recheckSaved() })
        et.setOnFocusChangeListener { v, has ->
            if (!has) return@setOnFocusChangeListener
            active = v as EditText
            if (v is DocEditText) focused = v
            selectionTick.value++
        }
    }

    init {
        ParaSpan.BULLET_MARGIN = (22 * dp).toInt()
        ParaSpan.PX_PER_PT = pxPerPt()
        PageBreakSpan.LABEL = labels.pageBreak
        root.addView(paper, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (!plainOnly) header = smallField(original.header, labels.header).also { paper.addView(it) }
        original.blocks.forEach { b ->
            when (b) {
                is WordBlock.Text -> {
                    val parts = pieces(b).map { part -> textArea(part, chunked = true).also { paper.addView(it) } }
                    val list = parts.toMutableList()
                    blockChunks += list
                    if (parts.size > 1) parts.forEach { piece(it) }
                    // Space between paragraphs is kept where one piece ends and the next begins.
                    if (parts.size > 1) parts.forEach { et -> et.text.setSpan(PieceEdge(list, et), 0, et.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE) }
                }
                is WordBlock.Table -> paper.addView(table(b))
                is WordBlock.Opaque -> if (b.isToc) paper.addView(TocView(context, dp).also { tocs += it to b }) else paper.addView(TextView(context).apply {
                    // Not editable here, but readable: its text in grey on a light band, with what it is.
                    val title = labels.opaque
                    val sb = SpannableStringBuilder(title)
                    sb.setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if (b.text.isNotEmpty()) sb.append("\n").append(b.text)
                    text = sb
                    setTextColor(0xFF555555.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * 0.8f)
                    background = GradientDrawable().apply { setColor(0xFFF3F4F6.toInt()); cornerRadius = 4 * dp }
                    val pad = (10 * dp).toInt(); setPadding(pad, pad, pad, pad)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (6 * dp).toInt(); bottomMargin = (6 * dp).toInt() }
                })
            }
        }
        if (!plainOnly) footer = smallField(original.footer, labels.footer).also { paper.addView(it) }
        // When the keyboard opens (or the phone turns) the visible area shrinks: keep the line
        // being typed on screen, not just the top of its text area.
        root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) root.post { revealCursor() }
        }
        renumber()
        if (tocs.isNotEmpty()) root.post { refreshToc() }
        // A new, empty document: the cursor waits in the text, not in the header above it.
        if (textBlocks.size == 1 && textBlocks[0].length() == 0) textBlocks[0].post { textBlocks[0].requestFocus() }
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

    /** Splits a long text block into pieces of about [PIECE] paragraphs (short texts stay whole). */
    private fun pieces(b: WordBlock.Text): List<WordBlock.Text> {
        if (plainOnly || b.paragraphs.size <= PIECE * 3 / 2 && b.paragraphs.sumOf { it.text.length } <= PIECE_CHARS * 3 / 2) return listOf(b)
        val out = mutableListOf<MutableList<io.matita.engine.word.WordParagraph>>(mutableListOf())
        var chars = 0
        for (p in b.paragraphs) {
            if (out.last().size >= PIECE || chars >= PIECE_CHARS) { out += mutableListOf<io.matita.engine.word.WordParagraph>(); chars = 0 }
            out.last() += p; chars += p.text.length
        }
        // No tiny last piece.
        if (out.size > 1 && out.last().size < PIECE / 4) { val tail = out.removeAt(out.size - 1); out.last() += tail }
        return out.map { WordBlock.Text(it) }
    }

    /** A piece of a long text: no gap around it, hidden while empty, and Backspace/Delete at its edges join it to its neighbour. */
    private fun piece(et: DocEditText) {
        et.minLines = 1
        et.setPadding(0, 0, 0, 0)
        fun refresh() {
            val group = blockChunks.firstOrNull { et in it } ?: return
            et.visibility = if (et.length() == 0 && group.indexOf(et) > 0 && !et.hasFocus()) View.GONE else View.VISIBLE
        }
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { refresh() }
        })
        val old = et.onFocusChangeListener
        et.setOnFocusChangeListener { v, has -> old?.onFocusChange(v, has); refresh() }
        et.onEdgeDelete = { forward -> joinPieces(et, forward) }
    }

    /**
     * Backspace at the start of a piece joins its first paragraph to the last one of the piece above;
     * Delete at the end of a piece does the same with the piece below. One «Undo» takes it back.
     */
    private fun joinPieces(et: DocEditText, forward: Boolean): Boolean {
        val group = blockChunks.firstOrNull { et in it } ?: return false
        val k = group.indexOf(et)
        val (upper, lower) = if (forward) { group.getOrNull(k + 1)?.let { et to it } ?: return false } else { group.getOrNull(k - 1)?.let { it to et } ?: return false }
        grouped {
            val hl = histories[lower]; val hu = histories[upper]
            hl?.record(); hu?.record()
            val el = lower.text
            val cut = el.indexOf('\n').let { if (it < 0) el.length else it }
            val para = SpannableStringBuilder(el.subSequence(0, cut))
            internalEdit = true
            try { el.delete(0, if (cut < el.length) cut + 1 else cut) } finally { internalEdit = false }
            hl?.record()
            val eu = upper.text
            val at = eu.length
            internalEdit = true
            try { eu.append("\n"); eu.append(para) } finally { internalEdit = false }
            // The join itself is an ordinary Backspace inside one text (lists, headings behave the same).
            eu.delete(at, at + 1)
            upper.visibility = View.VISIBLE
            upper.requestFocus()
            upper.setSelection(at.coerceIn(0, eu.length))
            hu?.record()
        }
        renumber()
        return true
    }

    private fun textArea(b: WordBlock.Text, chunked: Boolean = false): DocEditText {
        val et = DocEditText(context)
        et.background = null
        et.setTextColor(Color.BLACK)
        et.setHintTextColor(0xFF767676.toInt())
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
        track(et)
        val h = histories.getValue(et)
        et.addTextChangedListener(object : TextWatcher {
            /** Backspace that joins a list item to the paragraph above: take the bullet off instead (as Word does). */
            private var unlistAt = -1
            /** The change adds or removes a paragraph break: list numbers may move. */
            private var structural = false
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                unlistAt = -1
                structural = s != null && count > 0 && (start until minOf(start + count, s.length)).any { s[it] == '\n' }
                if (internalEdit || plainOnly || s !is Spanned || count != 1 || after != 0 || s[start] != '\n' || start + 1 > s.length) return
                val next = RichText.paraAt(s, start + 1, start + 1)
                if (next?.list == true) unlistAt = start
            }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (s != null && count > 0 && (start until minOf(start + count, s.length)).any { s[it] == '\n' }) structural = true
                val p = pending
                if (p != null && count > 0 && !plainOnly) {
                    val ed = et.text
                    et.post { if (start + count <= ed.length) RichText.rewrite(ed, start, start + count) { p } }
                }
                if (!internalEdit && !plainOnly && count == 1 && before == 0 && s is Spanned && start < s.length && s[start] == '\n') {
                    val at = start
                    mainHandler.post { afterEnter(et, at) }
                }
            }
            override fun afterTextChanged(s: Editable?) {
                val at = unlistAt
                if (at >= 0 && s != null) {
                    unlistAt = -1
                    mainHandler.post {
                        val ed = et.text
                        if (at > ed.length) return@post
                        internalEdit = true
                        try { ed.insert(at, "\n") } finally { internalEdit = false }
                        RichText.setParagraph(ed, at + 1, at + 1) { it.with(list = false) }
                        et.setSelection(at + 1)
                        renumber()
                    }
                }
                h.touched()
                // Numbering is document-wide: only redone when paragraphs come or go, not on every letter.
                if (!plainOnly && structural) renumber()
            }
        })
        et.onSelection = { _, _ -> pending = null; selectionTick.value++ }
        et.onShortcut = { ch, shift ->
            when (ch) {
                'b' -> { toggle(RichText.Toggle.BOLD); true }
                'i' -> { toggle(RichText.Toggle.ITALIC); true }
                'u' -> { toggle(RichText.Toggle.UNDERLINE); true }
                'z' -> { if (shift) redo() else undo(); true }
                'y' -> { redo(); true }
                's', 'f' -> shortcut?.invoke(ch) ?: false
                else -> false
            }
        }
        if (focused == null) focused = et
        textBlocks += et
        return et
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /** True while the editor itself changes the text (not the person typing). */
    private var internalEdit = false

    /** Numbers of numbered items, across the whole document. */
    fun renumber() {
        if (RichText.renumber(textBlocks.map { it.text })) textBlocks.forEach { it.invalidate() }
    }

    /**
     * After Enter: on an empty list item the list ends (the item becomes a normal paragraph),
     * and after a heading the new paragraph is normal text.
     */
    private fun afterEnter(et: DocEditText, at: Int) {
        val ed = et.text
        if (at >= ed.length || ed[at] != '\n') return
        val prevRange = RichText.paragraphRange(ed, at, at)
        val prev = RichText.paraAt(ed, prevRange.first, at) ?: return
        if (prev.list && prevRange.first == at) {
            // Enter on an empty item: no new item, the list ends here.
            internalEdit = true
            try { ed.delete(at, at + 1) } finally { internalEdit = false }
            RichText.setParagraph(ed, at, at) { it.with(list = false) }
            et.setSelection(at.coerceAtMost(ed.length))
            renumber()
            return
        }
        if (prev.heading > 0 && at + 1 <= ed.length) {
            val nextEnd = ed.indexOf('\n', at + 1).let { if (it < 0) ed.length else it }
            if (nextEnd == at + 1 || at + 1 == ed.length) {
                val normal = original.styleInfo.firstOrNull { it.name.equals("Normal", true) }
                RichText.setParagraph(ed, at + 1, at + 1) { it.with(styleId = normal?.id, heading = 0, styleSizePt = normal?.sizePt) }
                pending = null
            }
        }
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
        val block = blockChunks.indexOfFirst { et in it }.coerceAtLeast(0)
        val before = blockChunks.getOrNull(block).orEmpty().takeWhile { it !== et }.filter { it.length() > 0 }.sumOf { it.text.count { c -> c == '\n' } + 1 }
        return block to before + et.text.subSequence(0, pos).count { it == '\n' }
    }

    /** A heading of the document, for the navigation list: its text, level (1–9) and where it is. */
    data class OutlineEntry(val title: String, val level: Int, val block: Int, val para: Int, val isTitle: Boolean = false)


    /** Lists the headings as they are now in each index (titles of the document left out, levels 1–3). */
    private fun refreshToc() {
        if (tocs.isEmpty()) return
        val heads = outline().filter { !it.isTitle && it.level <= 3 }
        for ((v, b) in tocs) {
            // Word's page numbers, while the heading reads the same as when Word numbered it.
            val pages = b.tocEntries.associate { it.text.trim() to it.page }
            v.show(b.tocTitle ?: context.getString(io.matita.app.R.string.toc_title),
                heads.map { h -> TocView.Line(h.level, h.title, pages[h.title.trim()]) { goToParagraph(h.block, h.para) } },
                baseSp * 0.82f, context.getString(io.matita.app.R.string.toc_live_hint), context.getString(io.matita.app.R.string.toc_no_headings))
        }
    }

    /** The headings in reading order (titles and headings 1–9), as Word's navigation pane lists them. */
    fun outline(): List<OutlineEntry> {
        val out = ArrayList<OutlineEntry>()
        blockChunks.forEachIndexed { b, parts ->
            var para = 0
            for (et in parts.filter { it.length() > 0 || parts.size == 1 }) {
                val t = et.text
                var start = 0
                while (start <= t.length) {
                    val end = t.indexOf('\n', start).let { if (it < 0) t.length else it }
                    // The paragraph's own mark starts where it starts (the one before ends there too).
                    val ps = t.getSpans(start, maxOf(start, end), ParaSpan::class.java).firstOrNull { t.getSpanStart(it) == start }
                    val level = ps?.heading ?: 0
                    val title = t.subSequence(start, end).toString().replace(io.matita.engine.word.WordSession.PICTURE.toString(), "").trim()
                    if (level > 0 && title.isNotEmpty()) out += OutlineEntry(title, level, b, para, ps?.styleId.equals("title", ignoreCase = true))
                    para++
                    if (end >= t.length) break
                    start = end + 1
                }
            }
        }
        return out
    }

    /** Selects the text of a comment ([comment]) or a tracked change and scrolls to it. */
    fun goToMark(id: String, comment: Boolean): Boolean {
        for (parts in blockChunks) for (et in parts) {
            val t = et.text
            val sp: Any? = if (comment) t.getSpans(0, t.length, CommentMarkSpan::class.java).firstOrNull { it.id == id }
                else t.getSpans(0, t.length, RevisionMarkSpan::class.java).firstOrNull { it.id == id } ?: t.getSpans(0, t.length, DeletionMarkSpan::class.java).firstOrNull { it.id == id }
            if (sp != null) {
                val a = t.getSpanStart(sp).coerceAtLeast(0); val b = t.getSpanEnd(sp).coerceAtLeast(a)
                et.requestFocus(); if (b > a) et.setSelection(a, b) else et.setSelection(a)
                et.post {
                    // Shown, not typed into: the keyboard stays down until the person taps the text.
                    (context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                        .hideSoftInputFromWindow(et.windowToken, 0)
                    root.postDelayed({
                        et.layout?.let { l -> root.smoothScrollTo(0, (et.top + paper.top + l.getLineTop(l.getLineForOffset(a)) - 120 * dp).toInt().coerceAtLeast(0)) }
                    }, 80)
                }
                return true
            }
        }
        return false
    }

    /** The selected text as (text block, paragraph, start, end) inside its first paragraph; null when nothing is selected. */
    fun selectionInParagraph(): IntArray? {
        val et = focused ?: return null
        if (!et.hasSelection()) return null
        val s = minOf(et.selectionStart, et.selectionEnd); val e = maxOf(et.selectionStart, et.selectionEnd)
        val t = et.text.toString()
        val pStart = t.lastIndexOf('\n', (s - 1).coerceAtLeast(0)).let { if (s == 0) 0 else it + 1 }
        val pEnd = t.indexOf('\n', s).let { if (it < 0) t.length else it }
        et.setSelection(s) // so cursorParagraph() reads the paragraph where the selection starts
        val (block, para) = cursorParagraph()
        et.setSelection(s, e)
        return intArrayOf(block, para, s - pStart, minOf(e, pEnd) - pStart)
    }

    /** Puts the cursor at the start of paragraph [para] of text block [block] and brings it to the top of the screen. */
    fun goToParagraph(block: Int, para: Int) {
        var rest = para
        val parts = blockChunks.getOrNull(block) ?: return
        val et = parts.filter { it.length() > 0 || parts.size == 1 }.firstOrNull { p ->
            val n = p.text.count { it == '\n' } + 1
            if (rest < n) true else { rest -= n; false }
        } ?: parts.lastOrNull() ?: return
        val text = et.text.toString()
        var pos = 0
        repeat(rest) { pos = text.indexOf('\n', pos).let { if (it < 0) text.length else it + 1 } }
        pos = pos.coerceIn(0, et.length())
        et.post {
            et.requestFocus(); et.setSelection(pos)
            // After the field's own "keep the cursor in view" scroll, which would leave the heading at the bottom.
            root.postDelayed({
                et.layout?.let { l -> root.smoothScrollTo(0, (et.top + paper.top + l.getLineTop(l.getLineForOffset(pos)) - 24 * dp).toInt().coerceAtLeast(0)) }
            }, 80)
        }
    }

    /** Scrolls to the first picture after paragraph [para] of text block [block] (after an insertion). */
    fun reveal(block: Int, para: Int) {
        // The piece that holds paragraph [para] of the block, and the paragraph inside it.
        var rest = para
        val et = blockChunks.getOrNull(block)?.filter { it.length() > 0 || blockChunks[block].size == 1 }?.firstOrNull { p ->
            val n = p.text.count { it == '\n' } + 1
            if (rest < n) true else { rest -= n; false }
        } ?: blockChunks.getOrNull(block)?.lastOrNull() ?: return
        val text = et.text.toString()
        var line = 0; var pos = 0
        while (line < rest + 1 && pos >= 0) { pos = text.indexOf('\n', pos).let { if (it < 0) -1 else it + 1 }; line++ }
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
            override fun afterTextChanged(s: Editable?) { histories[this@apply]?.touched() ?: markDirty() }
        })
        track(this)
    }

    private fun table(b: WordBlock.Table): View {
        val tv = TableView(b)
        tables += tv
        val t = tv.table
        t.isStretchAllColumns = true
        t.setPadding(0, (8 * dp).toInt(), 0, (4 * dp).toInt())
        b.cells.forEach { addRow(tv, tv.rows.size, it) }
        // Wide tables scroll sideways instead of squeezing every column to a sliver.
        val scroll = android.widget.HorizontalScrollView(context).apply { isFillViewport = true; addView(t, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        tv.box.addView(scroll)
        fitWidth(tv)
        if (!plainOnly) {
            val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
            bar.addView(android.widget.Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                text = labels.addRow; isAllCaps = false; setTextColor(0xFF3451D1.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                minHeight = (48 * dp).toInt()
                setOnClickListener { addRow(tv, tv.rows.size, null); tv.rows.last().firstOrNull()?.requestFocus() }
            })
            tv.box.addView(bar)
            tv.bar = bar
        }
        return tv.box
    }

    /** Every column at least 96 dp wide; wider tables scroll. */
    private fun fitWidth(tv: TableView) { tv.table.minimumWidth = (tv.colOrigin.size * 96 * dp).toInt() }

    /** A row at [index]: the given texts, or a new empty row (which counts as a change). */
    private fun addRow(tv: TableView, index: Int, texts: List<String>?) {
        val tr = TableRow(context)
        val fields = (texts ?: List(tv.colOrigin.size) { "" }).mapIndexed { c, t -> cell(t).also { describe(it, index, c) } }
        fields.forEach { tr.addView(it, TableRow.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
        tv.table.addView(tr, index)
        tv.rows.add(index, fields.toMutableList())
        if (texts == null) { tv.rowOrigin.add(index, -1); reshaped(tv) }
        relabel(tv)
    }

    /** TalkBack says where a cell is. */
    private fun describe(et: EditText, r: Int, c: Int) { et.contentDescription = context.getString(io.matita.app.R.string.cell_at, r + 1, c + 1) }
    private fun relabel(tv: TableView) = tv.rows.forEachIndexed { r, row -> row.forEachIndexed { c, et -> describe(et, r, c) } }

    private fun reshaped(tv: TableView) { tv.reshaped = true; structuralSinceSave = true; markDirty() }

    /** Fields that go away: their undo steps go too. */
    private fun forget(fields: List<EditText>) {
        val gone = fields.mapNotNull { histories.remove(it) }.toSet()
        undoOrder.removeAll { it.h in gone }; redoOrder.removeAll { it.h in gone }
    }

    /** The table and cell (row, column) with the cursor. */
    private fun cellAt(): Triple<TableView, Int, Int>? {
        val et = active ?: return null
        for (tv in tables) {
            if (tv.deleted) continue
            tv.rows.forEachIndexed { r, row -> val c = row.indexOf(et); if (c >= 0) return Triple(tv, r, c) }
        }
        return null
    }

    val inTable: Boolean get() = cellAt() != null

    fun tableRow(below: Boolean) {
        val (tv, r, c) = cellAt() ?: return
        val at = if (below) r + 1 else r
        addRow(tv, at, null)
        tv.rows[at].getOrNull(c)?.requestFocus()
    }

    fun tableDeleteRow() {
        val (tv, r, _) = cellAt() ?: return
        if (tv.rows.size <= 1) { tableDelete(); return }
        val drop: () -> Unit = {
            forget(tv.rows[r]); tv.rows.removeAt(r); tv.rowOrigin.removeAt(r); tv.table.removeViewAt(r)
            relabel(tv); reshaped(tv)
            tv.rows.getOrNull(r.coerceAtMost(tv.rows.size - 1))?.firstOrNull()?.requestFocus()
        }
        if (tv.rows[r].all { it.text.isBlank() }) drop() else confirmRemoveRow.value = drop
    }

    fun tableColumn(right: Boolean) {
        val (tv, r, c) = cellAt() ?: return
        if (tv.block.merged) { notice.value = context.getString(io.matita.app.R.string.table_merged_columns); return }
        val at = if (right) c + 1 else c
        tv.colOrigin.add(at, -1)
        tv.rows.forEachIndexed { ri, row ->
            val et = cell("")
            row.add(at, et)
            (tv.table.getChildAt(ri) as TableRow).addView(et, at, TableRow.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        relabel(tv); fitWidth(tv); reshaped(tv)
        tv.rows[r][at].requestFocus()
    }

    fun tableDeleteColumn() {
        val (tv, r, c) = cellAt() ?: return
        if (tv.block.merged) { notice.value = context.getString(io.matita.app.R.string.table_merged_columns); return }
        if (tv.colOrigin.size <= 1) { tableDelete(); return }
        val drop: () -> Unit = {
            val gone = tv.rows.map { it.removeAt(c) }
            forget(gone)
            tv.rows.forEachIndexed { ri, _ -> (tv.table.getChildAt(ri) as TableRow).removeViewAt(c) }
            tv.colOrigin.removeAt(c)
            relabel(tv); fitWidth(tv); reshaped(tv)
            tv.rows.getOrNull(r)?.getOrNull(c.coerceAtMost(tv.colOrigin.size - 1))?.requestFocus()
        }
        if (tv.rows.all { it[c].text.isBlank() }) drop() else confirmRemoveRow.value = drop
    }

    fun tableDelete() {
        val (tv, _, _) = cellAt() ?: return
        val drop: () -> Unit = {
            forget(tv.rows.flatten()); tv.deleted = true; tv.box.visibility = View.GONE
            reshaped(tv); active = null; (focused ?: textBlocks.firstOrNull())?.requestFocus(); selectionTick.value++
        }
        if (tv.rows.flatten().all { it.text.isBlank() }) drop() else confirmRemoveTable.value = drop
    }
    val confirmRemoveTable = MutableStateFlow<(() -> Unit)?>(null)

    /** True when a table was deleted: after saving, the editor is built again from the file. */
    val structureChanged: Boolean get() = tables.any { it.deleted }

    /** Puts the cursor in the first cell of table number [ordinal] (after inserting it). */
    fun focusTable(ordinal: Int) {
        val tv = tables.getOrNull(ordinal) ?: return
        val et = tv.rows.firstOrNull()?.firstOrNull() ?: return
        et.post { et.requestFocus(); root.smoothScrollTo(0, (yIn(et) - 120 * dp).toInt().coerceAtLeast(0)) }
    }

    private fun smallField(text: String, hint: String) = EditText(context).apply {
        setText(text)
        this.hint = hint
        contentDescription = hint
        setTextColor(0xFF555555.toInt()); setHintTextColor(0xFF767676.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * 0.8f)
        background = null
        imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
        gravity = Gravity.CENTER_HORIZONTAL
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { histories[this@apply]?.touched() ?: markDirty() }
        })
        track(this)
    }

    private fun markDirty() {
        edits++; dirty.value = true
        // An index follows the headings, a moment after typing stops.
        if (tocs.isNotEmpty()) { root.removeCallbacks(tocRefresh); root.postDelayed(tocRefresh, 700) }
    }
    /** Clears the unsaved mark only if the document is still as it was when [at] was read. */
    fun markSaved(at: Long = edits) {
        if (edits != at) return
        histories.values.forEach { it.markSaved() }
        structuralSinceSave = false
        dirty.value = false
    }

    /** Undoing back to what is in the file: nothing is unsaved any more. */
    private fun recheckSaved() {
        if (!structuralSinceSave && newPicturesSinceSave == 0 && histories.values.all { it.atSaved }) dirty.value = false
    }
    private var newPicturesSinceSave = 0

    fun setZoom(z: Float) { zoomLevel.value = z; applyZoom(z) }

    // ----------------------------------------------------------- reading view

    enum class ReadLook(val page: Int, val ink: Int) { PAPER(0xFFFFFF, 0x000000), SEPIA(0xF6EEDC, 0x4B3A2A), NIGHT(0x1C1B1F, 0xE6E1E5) }

    /** True while the document is shown for reading (nothing can be typed; Edit brings the editor back). */
    val reading = MutableStateFlow(false)
    private val inputTypes = HashMap<EditText, Int>()

    /**
     * The reading view, as on an e-reader: no keyboard, text justified with hyphenation and better
     * line breaks, in paper, sepia or night colours. Colours are changed on the text itself (every
     * coloured word keeps its relative look), pictures keep theirs. Nothing in the file changes.
     */
    fun setReading(on: Boolean, look: ReadLook) {
        reading.value = on
        val fields: List<EditText> = textBlocks + tableCells.flatten().flatten() + listOfNotNull(header, footer)
        if (on) (context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(root.windowToken, 0)
        val ink: ((Int) -> Int)? = if (on && look != ReadLook.PAPER) readMatrix(look).let { m -> { c: Int -> mapColor(m, c) } } else null
        ParaSpan.INK = ink
        for (et in fields) {
            if (on) {
                if (!inputTypes.containsKey(et)) inputTypes[et] = et.inputType
                et.clearFocus()
                et.keyListener = null
                et.isCursorVisible = false
            } else inputTypes.remove(et)?.let { t -> et.inputType = t; et.isCursorVisible = true; et.isFocusable = true; et.isFocusableInTouchMode = true }
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                et.hyphenationFrequency = if (on) android.text.Layout.HYPHENATION_FREQUENCY_FULL else android.text.Layout.HYPHENATION_FREQUENCY_NONE
                et.breakStrategy = if (on) android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY else android.text.Layout.BREAK_STRATEGY_SIMPLE
            }
            // Each colour of the text, passed through the look (pictures keep theirs).
            val t = et.text
            t.getSpans(0, t.length, ReadInkSpan::class.java).forEach { t.removeSpan(it) }
            if (ink != null) t.setSpan(ReadInkSpan(ink), 0, t.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            (et.background as? GradientDrawable)?.setColor(0xFF000000.toInt() or (if (on) look.page else if (et in tableCells.flatten().flatten()) 0xFFFFFF else 0xF3F4F6))
            et.invalidate()
        }
        tables.forEach { it.bar?.visibility = if (on) View.GONE else View.VISIBLE }
        textBlocks.forEach { it.readingJustify = on }
        (paper.background as? GradientDrawable)?.setColor(0xFF000000.toInt() or (if (on) look.page else 0xFFFFFF))
    }

    private fun mapColor(m: android.graphics.ColorMatrix, c: Int): Int {
        val a = m.array
        val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
        fun ch(i: Int) = (a[i] * r + a[i + 1] * g + a[i + 2] * b + a[i + 4]).toInt().coerceIn(0, 255)
        return (c and 0xFF000000.toInt()) or (ch(0) shl 16) or (ch(5) shl 8) or ch(10)
    }

    /** Maps the document's colours to the look: black to its ink, white to its page, hues kept (night inverts lightness). */
    private fun readMatrix(look: ReadLook): android.graphics.ColorMatrix {
        fun ch(c: Int, sh: Int) = ((c shr sh) and 255).toFloat()
        val m = android.graphics.ColorMatrix()
        if (look == ReadLook.NIGHT) {
            // Invert, then turn the hues half a circle: dark text becomes light, red stays reddish.
            m.set(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))
            m.postConcat(android.graphics.ColorMatrix(floatArrayOf(-0.574f, 1.43f, 0.144f, 0f, 0f, 0.426f, 0.43f, 0.144f, 0f, 0f, 0.426f, 1.43f, -0.856f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
        }
        // Black → ink, white → page (for night, after inverting: black page, white text).
        val lo = if (look == ReadLook.NIGHT) look.page else look.ink
        val hi = if (look == ReadLook.NIGHT) look.ink else look.page
        val scale = android.graphics.ColorMatrix(floatArrayOf(
            (ch(hi, 16) - ch(lo, 16)) / 255f, 0f, 0f, 0f, ch(lo, 16),
            0f, (ch(hi, 8) - ch(lo, 8)) / 255f, 0f, 0f, ch(lo, 8),
            0f, 0f, (ch(hi, 0) - ch(lo, 0)) / 255f, 0f, ch(lo, 0),
            0f, 0f, 0f, 1f, 0f))
        m.postConcat(scale)
        return m
    }

    private fun applyZoom(z: Float) {
        baseSp = 17f * z
        textBlocks.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp) }
        ParaSpan.PX_PER_PT = pxPerPt()
        tableCells.flatten().flatten().forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * 0.9f) }
        header?.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * 0.8f)
        footer?.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * 0.8f)
        refreshToc()
    }

    // ----------------------------------------------------------- content

    /** Current content in the engine's model, blocks in the original order. */
    fun content(): WordContent {
        var ti = 0; var tbi = 0
        val blocks = original.blocks.map { b ->
            when (b) {
                is WordBlock.Text -> {
                    val parts = blockChunks[ti++]
                    // Empty pieces (all their text joined away) add nothing; an empty text is still one empty paragraph.
                    val kept = parts.filter { it.length() > 0 }.ifEmpty { listOf(parts.first()) }
                    WordBlock.Text(kept.flatMap { et ->
                        if (plainOnly) et.text.toString().split('\n').map { io.matita.engine.word.WordParagraph(-1, listOf(io.matita.engine.word.TextRun(it))) }
                        else RichText.fromSpannable(et.text)
                    })
                }
                is WordBlock.Table -> tables[tbi++].let { tv ->
                    if (tv.deleted) b.copy(deleted = true)
                    else if (tv.reshaped) b.copy(cells = tv.texts(), rowOrigins = tv.rowOrigin.toList(), colOrigins = tv.colOrigin.toList())
                    else b.copy(cells = tv.texts())
                }
                is WordBlock.Opaque -> b
            }
        }
        return original.copy(blocks = blocks, header = header?.text?.toString().orEmpty(), footer = footer?.text?.toString().orEmpty(), hasPageNumbers = pageNumbers,
            newPictures = HashMap(newPictures), margins = margins, columns = columns)
    }

    fun plainText(): String = textBlocks.joinToString("\n") { it.text.toString() }

    /** Text areas for PDF export / printing. */
    fun areas(): List<Any> {
        var ti = 0; var tbi = 0
        return original.blocks.mapNotNull { b ->
            when (b) {
                is WordBlock.Text -> blockChunks[ti++].let { parts ->
                    if (parts.size == 1) parts[0].text
                    else SpannableStringBuilder().apply { parts.filter { it.length() > 0 }.forEachIndexed { i, p -> if (i > 0) append("\n"); append(p.text) } }
                }
                is WordBlock.Table -> tables[tbi++].takeUnless { it.deleted }?.texts()
                is WordBlock.Opaque -> if (b.isToc) PdfExport.TocArea(b.tocTitle ?: context.getString(io.matita.app.R.string.toc_title)) else null
            }
        }
    }

    // ----------------------------------------------------------- commands

    private fun target(): Triple<DocEditText, Int, Int>? {
        if (!activeIsText) return null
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

    private fun toggleAtCursor(t: RichText.Toggle) = charCommand { st -> RichText.set(st, t, !RichText.isOn(st, t)) }

    /** Link of the text at the cursor (or selection), if any. */
    fun currentLink(): String? = currentStyle().link

    /** Makes the selection a link to [url], or removes the link with null; with no selection, types the address as a link. */
    fun setLink(url: String?) {
        val (et, s0, e0) = target() ?: return
        val h = histories[et]
        h?.record()
        var s = minOf(s0, e0); var e = maxOf(s0, e0)
        if (s == e) {
            // On a link with no selection: the whole link; otherwise insert the address itself.
            et.text.getSpans(s, s, LinkSpan::class.java).firstOrNull()?.let { s = et.text.getSpanStart(it); e = et.text.getSpanEnd(it) }
        }
        if (s == e && url != null) {
            et.text.insert(s, url); e = s + url.length
        }
        // A link takes the link look (the document's link style), not the colour of the text around it.
        if (s < e) RichText.rewrite(et.text, s, e) { it.copy(link = url, underline = false, color = if (url != null) null else it.color) }
        h?.record(); markDirty(); selectionTick.value++
    }

    /** A page break at the cursor: what follows starts on a new page. */
    fun insertPageBreak() {
        val (et, s, e) = target() ?: return
        val h = histories[et]
        h?.record()
        val text = et.text
        val atLineStart = s == 0 || text[s - 1] == '\n'
        val piece = (if (atLineStart) "" else "\n") + io.matita.engine.word.WordSession.PAGE_BREAK + "\n"
        text.replace(s, e, piece)
        RichText.markPageBreaks(text, s, s + piece.length)
        et.setSelection((s + piece.length).coerceAtMost(et.length()))
        h?.record(); markDirty()
    }

    /**
     * Adds a picture after the paragraph with the cursor, right here in the text: no rebuild,
     * so what was being typed and the undo history stay.
     */
    fun insertPicture(pic: io.matita.engine.word.NewPicture): Boolean {
        val et = focused ?: textBlocks.firstOrNull() ?: return false
        val id = WordSession.pictureId(pic.bytes)
        newPictures[id] = pic
        newPicturesSinceSave++
        val h = histories[et]
        h?.record()
        val text = et.text
        val pos = text.indexOf('\n', et.selectionEnd.coerceAtLeast(0)).let { if (it < 0) text.length else it }
        text.insert(pos, "\n" + WordSession.PICTURE)
        val maxW = (context.resources.displayMetrics.widthPixels - 80 * dp).toInt().coerceAtLeast(200)
        text.setSpan(PictureSpan(pictureDrawable(pic.bytes, maxW), id), pos + 1, pos + 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        // A picture is a paragraph of its own, centred, as when inserting one in Word.
        RichText.setParagraph(text, pos + 1, pos + 2) { it.with(align = Align.CENTER, list = false, heading = 0, styleId = null) }
        et.requestFocus(); et.setSelection((pos + 2).coerceAtMost(et.length()))
        h?.record(); markDirty()
        et.post { revealCursor() }
        return true
    }

    fun setSize(pt: Float?) = charCommand { it.copy(sizePt = pt) }
    fun growSize(delta: Float) { val base = shownSize(); charCommand { it.copy(sizePt = ((it.sizePt ?: base) + delta).coerceIn(6f, 96f)) } }
    fun setColor(rgb: Int?) = charCommand { it.copy(color = rgb) }
    fun setHighlight(rgb: Int?) = charCommand { it.copy(highlight = rgb) }
    fun clearFormatting() = charCommand { RunStyle(font = it.font) }

    /** Format being copied with «Copy format» (null = not copying). */
    val copiedFormat = MutableStateFlow<RunStyle?>(null)

    /**
     * «Copy format», as in Word: first tap copies the look of the text at the cursor; select other
     * text and tap again to give it that look. Tapped again with nothing selected, it stops.
     */
    fun formatPainter(): Boolean {
        val held = copiedFormat.value
        if (held == null) { copiedFormat.value = currentStyle().copy(link = null); return true }
        val (_, s, e) = target() ?: run { copiedFormat.value = null; return false }
        if (s != e) charCommand { held.copy(link = it.link) }
        copiedFormat.value = null
        return false
    }

    private fun paraCommand(f: (ParaSpan) -> ParaSpan) {
        val (et, s, e) = target() ?: return
        val h = histories[et]
        h?.record()
        RichText.setParagraph(et.text, s, e, f)
        (et as? DocEditText)?.scheduleJustify()
        h?.record(); markDirty(); selectionTick.value++
    }

    fun setAlign(a: Align) = paraCommand { it.with(align = a) }
    fun toggleList() = toggleList(io.matita.engine.word.ListKind.BULLET)

    /**
     * Bullets or numbers on the paragraphs with the cursor; pressed again with the same look,
     * the list goes. A numbered item right after another one continues that list.
     */
    fun toggleList(kind: io.matita.engine.word.ListKind) {
        val (et, s, _) = target() ?: return
        val cur = currentParagraph()
        // Numbers in any style (1., a., i.) count as "numbered": the button takes them off.
        fun family(k: io.matita.engine.word.ListKind?) = (k ?: io.matita.engine.word.ListKind.BULLET) == io.matita.engine.word.ListKind.BULLET
        val on = cur?.list == true && family(cur.listKind) == family(kind)
        val r = RichText.paragraphRange(et.text, s, s)
        val above = if (r.first > 0) RichText.paraAt(et.text, RichText.paragraphRange(et.text, r.first - 1, r.first - 1).first, r.first - 1) else null
        val e = et.selectionEnd.coerceAtLeast(s)
        val endPara = RichText.paragraphRange(et.text, e, e)
        val below = if (endPara.last + 2 <= et.length()) RichText.paraAt(et.text, endPara.last + 2, endPara.last + 2) else null
        val id = when {
            above?.list == true && family(above.listKind) == family(kind) -> above.listId
            below?.list == true && family(below.listKind) == family(kind) -> below.listId
            cur?.list == true && family(cur.listKind) == family(kind) -> cur.listId
            else -> -(++newListIds)
        }
        paraCommand { if (on) it.with(list = false) else it.with(list = true, listKind = kind, listId = id, listText = null, indentTwips = null) }
        renumber()
    }
    private var newListIds = 0

    /** One step right or left: a list item changes level, other paragraphs are indented by 1.27 cm. */
    fun indent(step: Int) {
        paraCommand {
            if (it.list) {
                val l = (it.level + step).coerceIn(0, 8)
                // Numbered lists go 1. → a. → i. by level, as in Word (and as the saved file numbers them).
                val k = it.listKind
                val nk = if (k == io.matita.engine.word.ListKind.DECIMAL || k == io.matita.engine.word.ListKind.LOWER_LETTER || k == io.matita.engine.word.ListKind.LOWER_ROMAN)
                    listOf(io.matita.engine.word.ListKind.DECIMAL, io.matita.engine.word.ListKind.LOWER_LETTER, io.matita.engine.word.ListKind.LOWER_ROMAN)[l % 3] else k
                it.with(level = l, listKind = nk, listText = if (nk != k) null else it.listText)
            }
            else it.with(indentTwips = (((it.indentTwips ?: 0) / 720 + step) * 720).coerceIn(0, 720 * 8).takeIf { v -> v > 0 })
        }
        renumber()
    }

    fun setLineSpacing(k: Float?) = paraCommand { it.with(lineSpacing = k) }

    /** A paragraph style of the document (headings, quote, list styles…). */
    fun setStyle(st: io.matita.engine.word.StyleInfo?) = paraCommand {
        val normal = original.styleInfo.firstOrNull { s -> s.name.equals("Normal", true) }
        val s0 = st ?: normal
        // The new style's look (size, colour, spacing) shows at once, as in Word.
        if (st == null) it.with(styleId = null, heading = 0, styleSizePt = normal?.sizePt, styleColor = normal?.color, spaceBefore = normal?.spaceBeforePt, spaceAfter = normal?.spaceAfterPt)
        else it.with(styleId = st.id, heading = st.headingLevel, styleSizePt = st.sizePt, styleColor = s0?.color, spaceBefore = s0?.spaceBeforePt, spaceAfter = s0?.spaceAfterPt)
    }

    /** Pixels per document point at the current zoom: the text size shows [BASE_PT] points. */
    private fun pxPerPt(): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, baseSp, context.resources.displayMetrics) / BASE_PT

    fun setFont(name: String?) = charCommand { it.copy(font = name) }

    /** Size shown for the text at the cursor: its own, or the one its style gives it. */
    fun shownSize(): Float = currentStyle().sizePt ?: currentParagraph()?.let { p -> p.styleSizePt } ?: BASE_PT
    /** level 0 = normal paragraph. [styleId] must exist in the document (see WordContent.paragraphStyles). */
    fun setHeading(level: Int, styleId: String?) = paraCommand { it.with(styleId = styleId, heading = level) }

    /** Dictated words: a space before them if needed, and a capital letter when a sentence starts. */
    fun dictate(said: String) {
        if (said.isBlank()) return
        val et = active ?: focused ?: textBlocks.firstOrNull() ?: return
        val s = minOf(et.selectionStart, et.selectionEnd).coerceAtLeast(0)
        val before = et.text.subSequence(0, s).toString()
        val last = before.lastOrNull()
        val lastNonSpace = before.trimEnd().lastOrNull()
        val sentenceStart = lastNonSpace == null || lastNonSpace in ".!?¡¿\n:" || before.endsWith("\n")
        var t = said.trim()
        if (sentenceStart) t = t.replaceFirstChar { it.titlecase() }
        if (last != null && !last.isWhitespace() && t.first() !in ".,;:!?)") t = " $t"
        insertAtCursor(t)
    }

    /** Types [text] where the cursor is, in whichever field it is (dictation). */
    fun insertAtCursor(text: String) {
        val et = active ?: focused ?: textBlocks.firstOrNull() ?: return
        val s = et.selectionStart.coerceAtLeast(0); val e = et.selectionEnd.coerceAtLeast(0)
        histories[et]?.record()
        et.text.replace(minOf(s, e), maxOf(s, e), text)
        histories[et]?.record()
    }

    fun undo() {
        // The field with an unfinished change first, then the most recent change anywhere.
        active?.let { histories[it] }?.takeIf { it.canUndo && undoOrder.lastOrNull()?.h !== it && it.undo() }?.let { redoOrder.addLast(Step(it, false)); selectionTick.value++; return }
        while (true) {
            val st = undoOrder.removeLastOrNull() ?: break
            if (!st.h.undo()) continue
            redoOrder.addLast(st)
            // Steps made as one change (joining two pieces of a long text) go back together.
            if (!st.withPrevious) break
        }
        selectionTick.value++
    }
    fun redo() {
        var first = true
        while (true) {
            val st = redoOrder.lastOrNull() ?: break
            if (!first && !st.withPrevious) break
            redoOrder.removeLast()
            if (st.h.redo()) undoOrder.addLast(st)
            first = false
        }
        selectionTick.value++
    }
    fun canUndo() = undoOrder.isNotEmpty() || (active?.let { histories[it]?.canUndo } ?: false)
    fun canRedo() = redoOrder.isNotEmpty()

    // ----------------------------------------------------------- find & replace

    data class Match(val block: Int, val start: Int, val end: Int)

    /** Every place with text, in reading order: header, the text and its tables, footer. */
    private fun searchFields(): List<EditText> {
        val out = mutableListOf<EditText>()
        header?.let { out += it }
        var ti = 0; var tbi = 0
        original.blocks.forEach { b ->
            when (b) {
                is WordBlock.Text -> out += blockChunks[ti++]
                is WordBlock.Table -> tables[tbi++].takeUnless { it.deleted }?.let { out += it.rows.flatten() }
                else -> {}
            }
        }
        footer?.let { out += it }
        return out
    }

    fun findAll(query: String, matchCase: Boolean): List<Match> {
        if (query.isEmpty()) return emptyList()
        val out = mutableListOf<Match>()
        searchFields().forEachIndexed { bi, et ->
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
        val et = searchFields().getOrNull(m.block) ?: return
        if (m.end > et.length()) return
        if (focus) { et.requestFocus(); et.setSelection(m.start, m.end) }
        else et.text.setSpan(FindMark(0xFFFFD54F.toInt()), m.start, m.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        et.post { et.layout?.let { l -> root.smoothScrollTo(0, (yIn(et) + l.getLineTop(l.getLineForOffset(m.start)) - 80 * dp).toInt().coerceAtLeast(0)) } }
    }

    /** Top of [v] inside the scrolling page (cells sit inside rows and tables). */
    private fun yIn(v: View): Int {
        var y = 0; var cur: View? = v
        while (cur != null && cur !== root) { y += cur.top; cur = cur.parent as? View }
        return y
    }

    fun clearFindMark() = searchFields().forEach { et -> et.text.getSpans(0, et.length(), FindMark::class.java).forEach { et.text.removeSpan(it) } }

    fun replace(m: Match, with: String) {
        val et = searchFields()[m.block]
        histories[et]?.record()
        et.text.replace(m.start, m.end, with)
        histories[et]?.record()
    }

    /** Replaces every match; returns how many were replaced. */
    fun replaceAll(query: String, with: String, matchCase: Boolean): Int {
        val matches = findAll(query, matchCase)
        val fields = searchFields()
        matches.groupBy { it.block }.forEach { (bi, ms) ->
            val et = fields[bi]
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
