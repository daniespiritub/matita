// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.text

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * An index on the page, as it will print: its title, then one line per heading with a dotted
 * leader to the page number (when the file knows it). It follows the headings as they are written,
 * and each line takes you to its heading.
 */
class TocView(context: Context, private val dp: Float) : LinearLayout(context) {
    private val title = TextView(context).apply {
        setTextColor(0xFF202124.toInt()); typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val lines = LinearLayout(context).apply { orientation = VERTICAL }
    private val caption = TextView(context).apply { setTextColor(0xFF5F6368.toInt()) }

    init {
        orientation = VERTICAL
        addView(title)
        addView(lines)
        addView(caption)
        // Set apart from the text by hairlines above and below, like a block on the page.
        background = GradientDrawable().apply { setColor(Color.WHITE); setStroke(0, 0) }
        layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = (10 * dp).toInt(); bottomMargin = (14 * dp).toInt() }
    }

    private val rule = Paint().apply { color = 0xFFDADCE0.toInt(); strokeWidth = 1f }
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        canvas.drawLine(0f, 0.5f, width.toFloat(), 0.5f, rule)
        canvas.drawLine(0f, height - 0.5f, width.toFloat(), height - 0.5f, rule)
    }

    data class Line(val level: Int, val text: String, val page: String?, val go: () -> Unit)

    fun show(heading: String, entries: List<Line>, sp: Float, hint: String, empty: String) {
        title.text = heading
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * 1.25f)
        title.setPadding(0, (14 * dp).toInt(), 0, (8 * dp).toInt())
        lines.removeAllViews()
        if (entries.isEmpty()) lines.addView(TextView(context).apply {
            text = empty; setTextColor(0xFF5F6368.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * 0.9f)
            setPadding(0, (4 * dp).toInt(), 0, (4 * dp).toInt())
        })
        entries.forEach { e -> lines.addView(Row(context, e, sp)) }
        caption.text = hint
        caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, (sp * 0.72f).coerceAtLeast(11f))
        caption.setPadding(0, (8 * dp).toInt(), 0, (12 * dp).toInt())
    }

    /** One entry: indented by its level, the heading's text, dots, the page number. */
    private inner class Row(context: Context, private val e: Line, sp: Float) : View(context) {
        private val major = e.level <= 1
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (major) 0xFF202124.toInt() else 0xFF3C4043.toInt()
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp * (if (major) 1f else 0.95f), resources.displayMetrics)
            typeface = if (major) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
        }
        private val dots = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9AA0A6.toInt() }
        private val num = TextPaint(text).apply { typeface = Typeface.DEFAULT; color = 0xFF3C4043.toInt(); fontFeatureSettings = "tnum" }
        private val indent = (e.level - 1).coerceIn(0, 5) * 18 * dp

        init {
            isClickable = true; isFocusable = true
            contentDescription = e.text + (e.page?.let { ", $it" } ?: "")
            background = RippleDrawable(ColorStateList.valueOf(0x1F3451D1), null, GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = 6 * dp })
            setOnClickListener { e.go() }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val fm = text.fontMetrics
            // Tight like a printed index, still a comfortable tap; a chapter gets a little air above it.
            val h = maxOf((fm.descent - fm.ascent + (if (major) 16 else 8) * dp).toInt(), ((if (major) 40 else 34) * dp).toInt())
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
        }

        override fun onDraw(c: Canvas) {
            val fm = text.fontMetrics
            val base = height / 2f - (fm.ascent + fm.descent) / 2f + (if (major) 3 * dp else 0f)
            val page = e.page.orEmpty()
            val pw = if (page.isEmpty()) 0f else num.measureText(page)
            val gap = 8 * dp
            val avail = width - indent - pw - (if (page.isEmpty()) 0f else gap * 3)
            val shown = TextUtils.ellipsize(e.text, text, avail.coerceAtLeast(24 * dp), TextUtils.TruncateAt.END).toString()
            c.drawText(shown, indent, base, text)
            if (page.isEmpty()) return
            c.drawText(page, width - pw, base, num)
            // The dotted leader, on a regular pitch so the dots line up from row to row.
            val from = indent + text.measureText(shown) + gap
            val to = width - pw - gap
            val pitch = 5 * dp
            var x = (kotlin.math.ceil(from / pitch) * pitch)
            val r = 0.9f * dp
            while (x <= to) { c.drawCircle(x, base - r, r, dots); x += pitch }
        }
    }
}
