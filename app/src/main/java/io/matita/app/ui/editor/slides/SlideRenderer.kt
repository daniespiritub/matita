// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.slides

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.AlignmentSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.LruCache
import io.matita.engine.slides.ShapeKind
import io.matita.engine.slides.SlideShape
import io.matita.engine.slides.SlideView

/**
 * Draws a slide from the engine's model with Android's Canvas: theme colours, backgrounds
 * (plain, gradient, picture), the master's design, shapes with their outlines, turns and
 * common geometries, cropped pictures, tables and text with each paragraph's look.
 * Charts and SmartArt are shown as labelled boxes (they are kept untouched in the file).
 */
object SlideRenderer {
    private const val EMU_PER_PT = 12700f

    /** Labels for objects that are not drawn (set from the app's resources). */
    var chartLabel = "Chart"
    var diagramLabel = "SmartArt"
    var objectLabel = "Object"

    /**
     * Decoded pictures, keyed by their content and the size they are drawn at, never by
     * shape number (numbers repeat across slides and documents) and bounded by memory.
     */
    /** Screen density: marks drawn for editing (not the slide itself) keep their size on any phone. */
    private val DENSITY = android.content.res.Resources.getSystem().displayMetrics.density

    private val images = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    /**
     * A chart with the same look as in Sheets (round-number scale, soft grid, donut with
     * percentages), its title above. Kept drawn at the size it is shown, not drawn again each frame.
     */
    private fun drawChart(c: Canvas, ch: io.matita.engine.sheet.SheetChart, r: RectF) {
        if (r.width() < 8f || r.height() < 8f) return
        val titleH = if (ch.title != null) (r.height() * 0.13f).coerceIn(14f, 64f) else 0f
        // Drawn at one comfortable size and scaled to the box: a thumbnail looks like the slide, small.
        val w = 900; val h = (900f * (r.height() - titleH) / r.width()).toInt().coerceIn(180, 1400)
        // …and drawn at the box's own pixels, so its text is as crisp as the rest of the slide.
        val k = (r.width() / w).coerceIn(0.25f, 3f)
        val key = "chart:" + ch.hashCode() + ":" + w + "x" + h + "@" + (k * 100).toInt()
        val bmp = images.get(key) ?: runCatching {
            io.matita.app.ui.editor.sheet.render(when (ch.kind) {
                io.matita.engine.sheet.FileChartKind.BAR -> io.matita.app.ui.editor.sheet.ChartKind.BAR
                io.matita.engine.sheet.FileChartKind.LINE -> io.matita.app.ui.editor.sheet.ChartKind.LINE
                io.matita.engine.sheet.FileChartKind.PIE -> io.matita.app.ui.editor.sheet.ChartKind.PIE
            }, ch.categories, ch.series, ch.names, w, h, k)
        }.getOrNull()?.also { images.put(key, it) }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.FILL; p.color = Color.WHITE; c.drawRect(r, p)
        ch.title?.let { t ->
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF202124.toInt(); textSize = titleH * 0.62f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
            val shown = android.text.TextUtils.ellipsize(t, tp, r.width() - 8f, android.text.TextUtils.TruncateAt.END).toString()
            c.drawText(shown, r.centerX(), r.top + titleH * 0.75f, tp)
        }
        bmp?.let { c.drawBitmap(it, null, RectF(r.left, r.top + titleH, r.right, r.bottom), Paint(Paint.FILTER_BITMAP_FLAG)) }
    }

    private fun contentKey(bytes: ByteArray): String {
        val crc = java.util.zip.CRC32()
        val n = minOf(bytes.size, 8192)
        crc.update(bytes, 0, n)
        if (bytes.size > n) crc.update(bytes, bytes.size - n, n)
        return "${bytes.size}:${crc.value}"
    }

    private fun rgb(c: Int) = Color.rgb(c shr 16 and 255, c shr 8 and 255, c and 255)

    fun draw(
        c: Canvas, v: SlideView, slideW: Long, slideH: Long, w: Int, h: Int,
        selected: Int? = null, editing: Boolean = false, hint: String = "", key: String = "",
        dragId: Int? = null, dragDx: Float = 0f, dragDy: Float = 0f,
        /** While resizing: the shape's new box in screen pixels. */
        resizeId: Int? = null, resizeBox: RectF? = null,
        /** While turning: the shape's new angle (degrees). */
        rotateId: Int? = null, rotateDeg: Float = 0f,
    ) {
        val sx = w / slideW.toFloat(); val sy = h / slideH.toFloat()
        val bg = v.background?.let { rgb(it) } ?: Color.WHITE
        val full = RectF(0f, 0f, w.toFloat(), h.toFloat())
        // drawRect, not drawColor: Compose canvases are not clipped, drawColor would paint the whole screen.
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg }
        v.gradient?.takeIf { it.size >= 2 }?.let { g ->
            val a = Math.toRadians(v.gradientAngle.toDouble())
            val dx = (Math.cos(a) * w / 2).toFloat(); val dy = (Math.sin(a) * h / 2).toFloat()
            bgPaint.shader = LinearGradient(w / 2f - dx, h / 2f - dy, w / 2f + dx, h / 2f + dy, g.map { rgb(it) }.toIntArray(), null, Shader.TileMode.CLAMP)
        }
        c.drawRect(full, bgPaint)
        c.save(); c.clipRect(full)
        v.backgroundImage?.let { bytes -> picture(bytes, w, h)?.let { c.drawBitmap(it, null, full, Paint(Paint.FILTER_BITMAP_FLAG)) } }
        val dark = Color.luminance(bg) < 0.35f
        // The design first (never selectable), then the slide's own shapes.
        accent = v.accent ?: 0x4472C4
        for (s in v.decor) drawShape(c, s, sx, sy, dark, false, "", null)
        // The selection is drawn last and outside the slide's clip, so the turn handle shows above it.
        var selection: (() -> Unit)? = null
        for (s in v.shapes) {
            val b = s.box ?: continue
            var r = RectF(b.x * sx, b.y * sy, (b.x + b.w) * sx, (b.y + b.h) * sy)
            if (s.id == dragId) r = RectF(r.left + dragDx, r.top + dragDy, r.right + dragDx, r.bottom + dragDy)
            if (s.id == resizeId && resizeBox != null) r = RectF(resizeBox)
            val rot = if (s.id == rotateId) rotateDeg else s.rotation
            drawShape(c, s, sx, sy, dark, editing, hint, r, rot)
            if (editing && s.id == selected) selection = {
                // Sizes in dp (the same on every screen); a light edge under a dark line shows on any background.
                val d = DENSITY
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                // The frame and its handles turn with the shape.
                c.save(); if (rot != 0f) c.rotate(rot, r.centerX(), r.centerY())
                if (s.table == null) {
                    // Turn handle: a stalk above the top edge with a round grip.
                    val hx = r.centerX(); val hy = r.top - ROT_HANDLE_DP * d
                    p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f * d; p.color = Color.WHITE; c.drawLine(hx, r.top, hx, hy, p)
                    p.strokeWidth = 1.75f * d; p.color = 0xFF14403B.toInt(); c.drawLine(hx, r.top, hx, hy, p)
                    p.style = Paint.Style.FILL; p.color = Color.WHITE; c.drawCircle(hx, hy, 9f * d, p)
                    p.style = Paint.Style.STROKE; p.color = 0xFF14403B.toInt(); p.strokeWidth = 1.75f * d; c.drawCircle(hx, hy, 9f * d, p)
                    // A small turning arrow inside the grip.
                    c.drawArc(RectF(hx - 4.5f * d, hy - 4.5f * d, hx + 4.5f * d, hy + 4.5f * d), -60f, 270f, false, p)
                }
                p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f * d; p.color = Color.WHITE
                c.drawRect(r, p)
                p.strokeWidth = 1.75f * d; p.color = 0xFF14403B.toInt()
                c.drawRect(r, p)
                // Corner handles: drag them to change the size.
                for ((x, y) in listOf(r.left to r.top, r.right to r.top, r.left to r.bottom, r.right to r.bottom)) {
                    p.style = Paint.Style.FILL; p.color = Color.WHITE; c.drawCircle(x, y, 7f * d, p)
                    p.style = Paint.Style.STROKE; p.color = 0xFF14403B.toInt(); p.strokeWidth = 1.75f * d; c.drawCircle(x, y, 7f * d, p)
                }
                c.restore()
                // While turning: the angle, in a pill beside the shape.
                if (s.id == rotateId) {
                    val label = "${Math.round(((rotateDeg % 360) + 360) % 360)}°"
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14f * d; color = Color.WHITE; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
                    val tw = tp.measureText(label) + 16f * d
                    val cy = r.top - (ROT_HANDLE_DP + 30f) * d
                    p.style = Paint.Style.FILL; p.color = 0xE614403B.toInt()
                    c.drawRoundRect(RectF(r.centerX() - tw / 2, cy - 12f * d, r.centerX() + tw / 2, cy + 12f * d), 12f * d, 12f * d, p)
                    c.drawText(label, r.centerX(), cy + 5f * d, tp)
                }
            }
        }
        c.restore()
        selection?.invoke()
    }

    private fun drawShape(c: Canvas, s: SlideShape, sx: Float, sy: Float, dark: Boolean, editing: Boolean, hint: String, box: RectF?, rotation: Float = s.rotation) {
        val b = s.box ?: return
        val r = box ?: RectF(b.x * sx, b.y * sy, (b.x + b.w) * sx, (b.y + b.h) * sy)
        c.save()
        if (rotation != 0f) c.rotate(rotation, r.centerX(), r.centerY())
        if (s.flipH || s.flipV) c.scale(if (s.flipH) -1f else 1f, if (s.flipV) -1f else 1f, r.centerX(), r.centerY())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when {
            s.kind == ShapeKind.PICTURE -> s.image?.let { bytes ->
                val bmp = picture(bytes, r.width().toInt(), r.height().toInt())
                if (bmp != null) {
                    val crop = s.crop
                    val src = if (crop != null) Rect((bmp.width * crop[0]).toInt(), (bmp.height * crop[1]).toInt(), (bmp.width * (1 - crop[2])).toInt(), (bmp.height * (1 - crop[3])).toInt()) else null
                    c.drawBitmap(bmp, src?.takeIf { it.width() > 0 && it.height() > 0 }, r, Paint(Paint.FILTER_BITMAP_FLAG))
                }
                outline(c, s, r, sx)
            }
            s.table != null -> drawTable(c, s, r, sx, sy, dark)
            s.chart != null -> drawChart(c, s.chart!!, r)
            s.objectKind != null -> {
                // A chart or diagram we cannot draw: a visible, labelled box (it stays in the file as it is).
                p.style = Paint.Style.FILL; p.color = 0x1A607080; c.drawRoundRect(r, 4 * DENSITY, 4 * DENSITY, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = DENSITY; p.color = 0x66607080; p.pathEffect = DashPathEffect(floatArrayOf(4 * DENSITY, 3 * DENSITY), 0f); c.drawRoundRect(r, 4 * DENSITY, 4 * DENSITY, p)
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF505A66.toInt(); textSize = (minOf(r.width(), r.height()) / 8).coerceIn(12f, 40f); textAlign = Paint.Align.CENTER }
                c.drawText(when (s.objectKind) { "chart" -> chartLabel; "diagram" -> diagramLabel; else -> objectLabel }, r.centerX(), r.centerY() + tp.textSize / 3, tp)
            }
            else -> {
                val path = geometryPath(s.geometry, r)
                s.fill?.let { f -> p.style = Paint.Style.FILL; p.color = rgb(f); if (path != null) c.drawPath(path, p) }
                if (s.geometry == "line" || s.geometry?.contains("Connector") == true || s.geometry == "straightConnector1") {
                    val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
                        color = rgb(s.line ?: 0); strokeWidth = (s.lineWidthPt.coerceAtLeast(0.75f) * EMU_PER_PT * sx).coerceAtLeast(1.5f) }
                    c.drawLine(r.left, r.top, r.right, r.bottom, lp)
                } else if (path != null) outline(c, s, r, sx, path)
                drawText(c, s, r, sx, dark || (s.fill?.let { Color.luminance(rgb(it)) < 0.35f } ?: false), editing, hint)
            }
        }
        c.restore()
    }

    private fun outline(c: Canvas, s: SlideShape, r: RectF, sx: Float, path: Path? = null) {
        val color = s.line ?: return
        if (s.lineWidthPt <= 0f) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; this.color = rgb(color); strokeWidth = (s.lineWidthPt * EMU_PER_PT * sx).coerceAtLeast(1f) }
        if (path != null) c.drawPath(path, p) else c.drawRect(r, p)
    }

    /** The outline of the common preset shapes; anything else is drawn as its box. */
    private fun geometryPath(g: String?, r: RectF): Path? {
        val p = Path()
        val l = r.left; val t = r.top; val rr = r.right; val bb = r.bottom; val w = r.width(); val h = r.height(); val cx = r.centerX(); val cy = r.centerY()
        fun poly(vararg pts: Float) { p.moveTo(pts[0], pts[1]); var i = 2; while (i < pts.size) { p.lineTo(pts[i], pts[i + 1]); i += 2 }; p.close() }
        when (g) {
            "ellipse", "circle" -> p.addOval(r, Path.Direction.CW)
            "roundRect", "flowChartAlternateProcess" -> p.addRoundRect(r, minOf(w, h) * 0.166f, minOf(w, h) * 0.166f, Path.Direction.CW)
            "triangle", "flowChartExtract" -> poly(cx, t, rr, bb, l, bb)
            "rtTriangle" -> poly(l, t, rr, bb, l, bb)
            "diamond", "flowChartDecision" -> poly(cx, t, rr, cy, cx, bb, l, cy)
            "parallelogram", "flowChartInputOutput" -> poly(l + w * 0.25f, t, rr, t, rr - w * 0.25f, bb, l, bb)
            "trapezoid" -> poly(l + w * 0.25f, t, rr - w * 0.25f, t, rr, bb, l, bb)
            "pentagon", "homePlate" -> if (g == "homePlate") poly(l, t, rr - w * 0.2f, t, rr, cy, rr - w * 0.2f, bb, l, bb)
                else poly(cx, t, rr, t + h * 0.38f, rr - w * 0.19f, bb, l + w * 0.19f, bb, l, t + h * 0.38f)
            "hexagon" -> poly(l + w * 0.25f, t, rr - w * 0.25f, t, rr, cy, rr - w * 0.25f, bb, l + w * 0.25f, bb, l, cy)
            "octagon" -> { val k = 0.29f; poly(l + w * k, t, rr - w * k, t, rr, t + h * k, rr, bb - h * k, rr - w * k, bb, l + w * k, bb, l, bb - h * k, l, t + h * k) }
            "chevron" -> poly(l, t, rr - w * 0.25f, t, rr, cy, rr - w * 0.25f, bb, l, bb, l + w * 0.25f, cy)
            "rightArrow" -> poly(l, t + h * 0.25f, rr - w * 0.35f, t + h * 0.25f, rr - w * 0.35f, t, rr, cy, rr - w * 0.35f, bb, rr - w * 0.35f, bb - h * 0.25f, l, bb - h * 0.25f)
            "leftArrow" -> poly(rr, t + h * 0.25f, l + w * 0.35f, t + h * 0.25f, l + w * 0.35f, t, l, cy, l + w * 0.35f, bb, l + w * 0.35f, bb - h * 0.25f, rr, bb - h * 0.25f)
            "upArrow" -> poly(l + w * 0.25f, bb, l + w * 0.25f, t + h * 0.35f, l, t + h * 0.35f, cx, t, rr, t + h * 0.35f, rr - w * 0.25f, t + h * 0.35f, rr - w * 0.25f, bb)
            "downArrow" -> poly(l + w * 0.25f, t, l + w * 0.25f, bb - h * 0.35f, l, bb - h * 0.35f, cx, bb, rr, bb - h * 0.35f, rr - w * 0.25f, bb - h * 0.35f, rr - w * 0.25f, t)
            "star5" -> {
                val pts = FloatArray(20)
                for (i in 0 until 10) {
                    val a = Math.toRadians((-90 + i * 36).toDouble())
                    val k = if (i % 2 == 0) 1f else 0.38f
                    pts[i * 2] = cx + (Math.cos(a) * w / 2 * k).toFloat(); pts[i * 2 + 1] = cy + (Math.sin(a) * h / 2 * k).toFloat()
                }
                poly(*pts)
            }
            "plus", "flowChartSummingJunction" -> { val k = 0.3f; poly(l + w * k, t, rr - w * k, t, rr - w * k, t + h * k, rr, t + h * k, rr, bb - h * k, rr - w * k, bb - h * k, rr - w * k, bb, l + w * k, bb, l + w * k, bb - h * k, l, bb - h * k, l, t + h * k, l + w * k, t + h * k) }
            "line", "straightConnector1" -> return null
            else -> p.addRect(r, Path.Direction.CW)
        }
        return p
    }

    private fun drawTable(c: Canvas, s: SlideShape, r: RectF, sx: Float, sy: Float, dark: Boolean) {
        val rows = s.table ?: return
        if (rows.isEmpty()) return
        val cols = rows.maxOf { it.size }.coerceAtLeast(1)
        val widths = s.colWidths?.takeIf { it.size == cols }?.map { it * sx } ?: List(cols) { r.width() / cols }
        val heights0 = s.rowHeights?.takeIf { it.size == rows.size }?.map { it * sy } ?: List(rows.size) { r.height() / rows.size }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.75f * DENSITY; color = if (dark) 0x99FFFFFF.toInt() else 0x99404040.toInt() }
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = if (dark) Color.WHITE else 0xFF1B1D1B.toInt(); textSize = (18 * EMU_PER_PT * sx).coerceAtLeast(6f) }
        // Office's default table style (header row in the accent colour, light bands, white lines).
        val styled = s.tableHeader || s.tableBands
        val head = Paint().apply { color = rgb(accent) }
        val band1 = Paint().apply { color = rgb(mix(accent, 0xFFFFFF, 0.72f)) }
        val band2 = Paint().apply { color = rgb(mix(accent, 0xFFFFFF, 0.86f)) }
        if (styled) { p.color = Color.WHITE; p.strokeWidth = 1.5f * DENSITY }
        var y = r.top
        rows.forEachIndexed { ri, row ->
            val hRow = heights0[ri]
            val isHead = styled && s.tableHeader && ri == 0
            if (styled) c.drawRect(r.left, y, r.right, y + hRow, when { isHead -> head; s.tableBands && (ri - (if (s.tableHeader) 1 else 0)) % 2 == 0 -> band1; else -> band2 })
            // Header row on a band, as Office's default table style shows it.
            else if (ri == 0) c.drawRect(r.left, y, r.right, y + hRow, Paint().apply { color = if (dark) 0x33FFFFFF else 0x224472C4 })
            tp.color = if (isHead) Color.WHITE else if (styled) 0xFF1B1D1B.toInt() else if (dark) Color.WHITE else 0xFF1B1D1B.toInt()
            tp.isFakeBoldText = isHead
            var x = r.left
            for (ci in 0 until cols) {
                val cw = widths[ci]
                c.drawRect(x, y, x + cw, y + hRow, p)
                val text = row.getOrNull(ci).orEmpty()
                if (text.isNotEmpty()) {
                    val pad = 4f * EMU_PER_PT * sx
                    val lay = StaticLayout.Builder.obtain(text, 0, text.length, tp, (cw - 2 * pad).toInt().coerceAtLeast(1)).build()
                    c.save(); c.clipRect(x, y, x + cw, y + hRow); c.translate(x + pad, y + pad); lay.draw(c); c.restore()
                }
                x += cw
            }
            y += hRow
        }
    }

    private fun drawText(c: Canvas, s: SlideShape, r: RectF, scale: Float, darkBg: Boolean, editing: Boolean, hint: String) {
        val empty = s.paragraphs.all { it.isBlank() }
        if (empty && s.kind == ShapeKind.TEXT) {
            if (editing && !s.decor) {
                // Light marks on a dark slide, dark ones on a light slide; the hint never runs out of its box.
                val dp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = DENSITY; color = if (darkBg) 0x99FFFFFF.toInt() else 0x66000000; pathEffect = DashPathEffect(floatArrayOf(4 * DENSITY, 3 * DENSITY), 0f) }
                c.drawRect(r, dp)
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = if (darkBg) 0xBBFFFFFF.toInt() else 0x99000000.toInt(); textSize = (r.height() / 4).coerceIn(14f, 36f) }
                val shown = android.text.TextUtils.ellipsize(hint, tp, (r.width() - 24).coerceAtLeast(0f), android.text.TextUtils.TruncateAt.END)
                c.drawText(shown, 0, shown.length, r.left + 12, r.centerY() + tp.textSize / 3, tp)
            }
            return
        }
        if (empty) return
        val defaultPt = s.fontSizePt ?: if (s.isTitle) 40f else 18f
        val defaultColor = s.textColor?.let { rgb(it) } ?: if (darkBg) Color.WHITE else 0xFF1B1D1B.toInt()
        val px = EMU_PER_PT * scale * s.fontScale
        // Each paragraph with its own size, weight, colour, alignment, level and bullet.
        val sb = SpannableStringBuilder()
        s.paragraphs.forEachIndexed { i, t ->
            val look = s.looks.getOrNull(i)
            val start = sb.length
            val bullet = look?.bullet ?: if (s.looks.isEmpty() && s.isBulleted && t.isNotBlank()) "•" else null
            if (bullet != null) sb.append(bullet).append("  ")
            sb.append(t)
            val end = sb.length
            if (i < s.paragraphs.lastIndex) sb.append('\n')
            val pEnd = sb.length
            val pt = look?.sizePt ?: defaultPt
            sb.setSpan(AbsoluteSizeSpan((pt * px).toInt().coerceAtLeast(1)), start, end.coerceAtLeast(start), Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            look?.color?.let { sb.setSpan(ForegroundColorSpan(rgb(it)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            val style = (if (look?.bold ?: s.bold) Typeface.BOLD else 0) or (if (look?.italic == true) Typeface.ITALIC else 0)
            if (style != 0) sb.setSpan(StyleSpan(style), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (look?.underline == true) sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            familyOf(look?.font)?.let { f -> sb.setSpan(android.text.style.TypefaceSpan(f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            val align = when (look?.align ?: if (s.isTitle && !s.isBulleted) 1 else 0) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
            sb.setSpan(AlignmentSpan.Standard(align), start, pEnd, Spanned.SPAN_PARAGRAPH)
            val level = look?.level ?: 0
            if (level > 0) sb.setSpan(LeadingMarginSpan.Standard((level * 0.5f * 72 * px).toInt()), start, pEnd, Spanned.SPAN_PARAGRAPH)
        }
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = defaultPt * px; color = defaultColor }
        val ins = s.insets
        val left = ins[0] * scale; val top = ins[1] * scale; val right = ins[2] * scale; val bottom = ins[3] * scale
        val width = if (s.wrap) (r.width() - left - right).toInt().coerceAtLeast(1) else 100_000
        val layout = StaticLayout.Builder.obtain(sb, 0, sb.length, tp, width).setLineSpacing(0f, 1.0f).setIncludePad(false).build()
        val avail = r.height() - top - bottom
        val y = when (s.anchor) {
            1 -> r.top + top + (avail - layout.height) / 2
            2 -> r.bottom - bottom - layout.height
            else -> r.top + top
        }
        c.save()
        c.translate(r.left + left, y)
        layout.draw(c)
        c.restore()
    }

    private fun familyOf(name: String?): String? {
        val n = name?.lowercase() ?: return null
        return when {
            listOf("courier", "consolas", "mono").any { it in n } -> "monospace"
            listOf("times", "georgia", "garamond", "cambria", "serif", "palatino", "baskerville", "constantia").any { it in n } && "sans" !in n -> "serif"
            else -> null
        }
    }

    /** A picture decoded at about the size it is drawn at, cached by content. */
    private fun picture(bytes: ByteArray, w: Int, h: Int): Bitmap? {
        val bucket = Integer.highestOneBit(w.coerceAtLeast(1)) * 2
        val k = "${contentKey(bytes)}@$bucket"
        return images.get(k) ?: runCatching { decode(bytes, bucket, (bucket * h / w.coerceAtLeast(1).toFloat()).toInt()) }.getOrNull()?.also { images.put(k, it) }
    }

    private fun decode(bytes: ByteArray, w: Int, h: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= w.coerceAtLeast(1) && o.outHeight / (sample * 2) >= h.coerceAtLeast(1)) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Which of the slide's own shapes is under a tap (topmost first); the design is never picked. */
    fun hit(v: SlideView, slideW: Long, slideH: Long, w: Int, h: Int, x: Float, y: Float): SlideShape? {
        val sx = w / slideW.toFloat(); val sy = h / slideH.toFloat()
        return v.shapes.lastOrNull { s -> s.box?.let { b ->
            // A turned shape is hit where it is drawn: the tap is turned back into its own frame.
            val (px, py) = unturn(s, b, sx, sy, x, y)
            px >= b.x * sx && px <= (b.x + b.w) * sx && py >= b.y * sy && py <= (b.y + b.h) * sy } == true }
    }

    private fun unturn(s: SlideShape, b: io.matita.engine.slides.Box, sx: Float, sy: Float, x: Float, y: Float): Pair<Float, Float> {
        if (s.rotation == 0f) return x to y
        val cx = (b.x + b.w / 2f) * sx; val cy = (b.y + b.h / 2f) * sy
        val a = Math.toRadians(-s.rotation.toDouble()); val dx = x - cx; val dy = y - cy
        return (cx + dx * Math.cos(a) - dy * Math.sin(a)).toFloat() to (cy + dx * Math.sin(a) + dy * Math.cos(a)).toFloat()
    }

    /** Height of the turn handle's stalk above the shape (dp). */
    const val ROT_HANDLE_DP = 28f

    /** Office's default accent, replaced by the theme's while drawing a slide. */
    private var accent = 0x4472C4

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(x: Int, sh: Int) = (x shr sh) and 255
        fun m(sh: Int) = (ch(a, sh) + (ch(b, sh) - ch(a, sh)) * t).toInt()
        return (m(16) shl 16) or (m(8) shl 8) or m(0)
    }

    /** Which corner handle of [s] is under the finger (0 top-left, 1 top-right, 2 bottom-left, 3 bottom-right), or -1. */
    fun handleAt(s: SlideShape, slideW: Long, slideH: Long, w: Int, h: Int, x0: Float, y0: Float, radius: Float): Int {
        val b = s.box ?: return -1
        val sx = w / slideW.toFloat(); val sy = h / slideH.toFloat()
        val (x, y) = unturn(s, b, sx, sy, x0, y0)
        // 4: the turn handle above the top edge (tables do not turn, as in PowerPoint).
        if (s.table == null) {
            val hx = (b.x + b.w / 2f) * sx; val hy = b.y * sy - ROT_HANDLE_DP * DENSITY
            if ((hx - x) * (hx - x) + (hy - y) * (hy - y) <= radius * radius) return 4
        }
        val pts = listOf(b.x * sx to b.y * sy, (b.x + b.w) * sx to b.y * sy, b.x * sx to (b.y + b.h) * sy, (b.x + b.w) * sx to (b.y + b.h) * sy)
        return pts.indexOfFirst { (px, py) -> (px - x) * (px - x) + (py - y) * (py - y) <= radius * radius }
    }
}
