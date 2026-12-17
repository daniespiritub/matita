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
        fun sig(t: Spanned) = t.getSpans(0, t.length, Any::class.java).filter { it !is FindMark && it !is android.text.NoCopySpan && (t.getSpanFlags(it) and Spanned.SPAN_COMPOSING) == 0 && it !is android.text.style.SuggestionSpan && !it.javaClass.name.contains("SpellCheck") }
            .map { Triple(it.javaClass, t.getSpanStart(it), t.getSpanEnd(it)) }.sortedWith(compareBy({ it.first.name }, { it.second }, { it.third }))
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
        et.setText(SpannableStringBuilder(s.text))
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
    private val tableCells = mutableListOf<MutableList<List<EditText>>>()
    private val histories = HashMap<EditText, History>()
    /** Which field each recorded step belongs to, newest last (one «Undo» for the whole document). */
    private val undoOrder = ArrayDeque<History>()
    private val redoOrder = ArrayDeque<History>()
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
    /** Page margins (twips: top, right, bottom, left). */
    var margins: IntArray? = original.margins
        set(v) { field = v; structuralSinceSave = true; markDirty() }

    private val dp = context.resources.displayMetrics.density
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
        histories[et] = History(et, onStep = { h -> undoOrder.addLast(h); if (undoOrder.size > 200) undoOrder.removeFirst(); redoOrder.clear() },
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
        PageBreakSpan.LABEL = labels.pageBreak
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
        renumber()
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
        track(et)
        val h = histories.getValue(et)
        et.addTextChangedListener(object : TextWatcher {
            /** Backspace that joins a list item to the paragraph above: take the bullet off instead (as Word does). */
            private var unlistAt = -1
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                unlistAt = -1
                if (internalEdit || plainOnly || s !is Spanned || count != 1 || after != 0 || s[start] != '\n' || start + 1 > s.length) return
                val next = RichText.paraAt(s, start + 1, start + 1)
                if (next?.list == true) unlistAt = start
            }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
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
                if (!plainOnly) renumber()
            }
        })
        et.onSelection = { _, _ -> pending = null; selectionTick.value++ }
        if (focused == null) focused = et
        textBlocks += et
        return et
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /** True while the editor itself changes the text (not the person typing). */
    private var internalEdit = false

    /** Numbers of numbered items, across the whole document. */
    fun renumber() {
        RichText.renumber(textBlocks.map { it.text })
        textBlocks.forEach { it.invalidate() }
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
            override fun afterTextChanged(s: Editable?) { histories[this@apply]?.touched() ?: markDirty() }
        })
        track(this)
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
                val drop = { cells.removeAt(cells.lastIndex).forEach { histories.remove(it) }; t.removeViewAt(t.childCount - 1); refresh(); structuralSinceSave = true; markDirty() }
                if (cells.last().all { it.text.isBlank() }) drop() else confirmRemoveRow.value = drop
            }
            bar.addView(button(labels.addRow) {
                addRow(List(cells.lastOrNull()?.size ?: 1) { "" })
                refresh(); structuralSinceSave = true; markDirty()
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
            override fun afterTextChanged(s: Editable?) { histories[this@apply]?.touched() ?: markDirty() }
        })
        track(this)
    }

    private fun markDirty() { edits++; dirty.value = true }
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

    private fun applyZoom(z: Float) {
        baseSp = 17f * z
        textBlocks.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp) }
        tableCells.flatten().flatten().forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * 0.9f) }
        header?.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * 0.8f)
        footer?.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * 0.8f)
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
        return original.copy(blocks = blocks, header = header?.text?.toString().orEmpty(), footer = footer?.text?.toString().orEmpty(), hasPageNumbers = pageNumbers,
            newPictures = HashMap(newPictures), margins = margins)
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

    private fun paraCommand(f: (ParaSpan) -> ParaSpan) {
        val (et, s, e) = target() ?: return
        val h = histories[et]
        h?.record()
        RichText.setParagraph(et.text, s, e, f)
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
        if (st == null) it.with(styleId = null, heading = 0, styleSizePt = original.styleInfo.firstOrNull { s -> s.name.equals("Normal", true) }?.sizePt)
        else it.with(styleId = st.id, heading = st.headingLevel, styleSizePt = st.sizePt)
    }

    fun setFont(name: String?) = charCommand { it.copy(font = name) }

    /** Size shown for the text at the cursor: its own, or the one its style gives it. */
    fun shownSize(): Float = currentStyle().sizePt ?: currentParagraph()?.let { p -> p.styleSizePt } ?: BASE_PT
    /** level 0 = normal paragraph. [styleId] must exist in the document (see WordContent.paragraphStyles). */
    fun setHeading(level: Int, styleId: String?) = paraCommand { it.with(styleId = styleId, heading = level) }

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
        active?.let { histories[it] }?.takeIf { it.canUndo && undoOrder.lastOrNull() !== it && it.undo() }?.let { redoOrder.addLast(it); selectionTick.value++; return }
        while (true) {
            val h = undoOrder.removeLastOrNull() ?: break
            if (h.undo()) { redoOrder.addLast(h); break }
        }
        selectionTick.value++
    }
    fun redo() {
        val h = redoOrder.removeLastOrNull() ?: return
        if (h.redo()) undoOrder.addLast(h)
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
                is WordBlock.Text -> out += textBlocks[ti++]
                is WordBlock.Table -> out += tableCells[tbi++].flatten()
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
