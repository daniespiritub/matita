// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.editor.slides

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import io.matita.engine.slides.ShapeKind
import io.matita.engine.slides.SlideShape
import io.matita.engine.slides.SlideView

/**
 * Draws a slide from the engine's model with Android's Canvas.
 * This is an approximation: theme colours, effects, gradients, SmartArt,
 * charts and animations are not reproduced (they are kept in the file).
 */
object SlideRenderer {
    private const val EMU_PER_PT = 12700f
    /**
     * Decoded pictures, keyed by their content and the size they are drawn at, never by
     * shape number (numbers repeat across slides and documents) and bounded by memory.
     */
    private val images = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private fun contentKey(bytes: ByteArray): String {
        val crc = java.util.zip.CRC32()
        val n = minOf(bytes.size, 8192)
        crc.update(bytes, 0, n)
        if (bytes.size > n) crc.update(bytes, bytes.size - n, n)
        return "${bytes.size}:${crc.value}"
    }

    fun draw(
        c: Canvas, v: SlideView, slideW: Long, slideH: Long, w: Int, h: Int,
        selected: Int? = null, editing: Boolean = false, hint: String = "", key: String = "",
        dragId: Int? = null, dragDx: Float = 0f, dragDy: Float = 0f,
    ) {
        val sx = w / slideW.toFloat(); val sy = h / slideH.toFloat()
        val bg = v.background?.let { Color.rgb(it shr 16 and 255, it shr 8 and 255, it and 255) } ?: Color.WHITE
        // drawRect, not drawColor: Compose canvases are not clipped, drawColor would paint the whole screen.
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { color = bg })
        c.save(); c.clipRect(0f, 0f, w.toFloat(), h.toFloat())
        val dark = Color.luminance(bg) < 0.35f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (s in v.shapes) {
            val b = s.box ?: continue
            var r = RectF(b.x * sx, b.y * sy, (b.x + b.w) * sx, (b.y + b.h) * sy)
            if (s.id == dragId) r = RectF(r.left + dragDx, r.top + dragDy, r.right + dragDx, r.bottom + dragDy)
            when (s.kind) {
                ShapeKind.PICTURE -> s.image?.let { bytes ->
                    // Size bucket: thumbnails and the big slide each get a sharp copy.
                    val bucket = Integer.highestOneBit(r.width().toInt().coerceAtLeast(1)) * 2
                    val k = "${contentKey(bytes)}@$bucket"
                    val bmp = images.get(k) ?: runCatching { decode(bytes, bucket, (bucket * r.height() / r.width().coerceAtLeast(1f)).toInt()) }.getOrNull()?.also { images.put(k, it) }
                    if (bmp != null) c.drawBitmap(bmp, null, r, p)
                }
                ShapeKind.SHAPE, ShapeKind.OTHER, ShapeKind.TEXT -> {
                    s.fill?.let { f ->
                        p.style = Paint.Style.FILL; p.color = Color.rgb(f shr 16 and 255, f shr 8 and 255, f and 255)
                        when (s.geometry) {
                            "ellipse" -> c.drawOval(r, p)
                            "roundRect" -> c.drawRoundRect(r, r.height() * 0.15f, r.height() * 0.15f, p)
                            else -> c.drawRect(r, p)
                        }
                    }
                    drawText(c, s, r, sx, dark, editing, hint)
                }
            }
            if (editing && s.id == selected) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFF14403B.toInt(); p.pathEffect = null
                c.drawRect(r, p)
                p.style = Paint.Style.FILL
                for ((x, y) in listOf(r.left to r.top, r.right to r.top, r.left to r.bottom, r.right to r.bottom)) c.drawCircle(x, y, 10f, p)
            }
        }
        c.restore()
    }

    private fun drawText(c: Canvas, s: SlideShape, r: RectF, scale: Float, darkBg: Boolean, editing: Boolean, hint: String) {
        val text = s.paragraphs.mapIndexed { i, t -> if (s.isBulleted && t.isNotBlank() && s.paragraphs.size >= 1) "•  $t" else t }.joinToString("\n")
        val empty = s.paragraphs.all { it.isBlank() }
        if (empty && s.kind == ShapeKind.TEXT) {
            if (editing) {
                val dp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = 0x66000000; pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f) }
                c.drawRect(r, dp)
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt(); textSize = (r.height() / 4).coerceIn(14f, 36f) }
                c.drawText(hint, r.left + 12, r.centerY() + tp.textSize / 3, tp)
            }
            return
        }
        if (text.isEmpty()) return
        val pt = s.fontSizePt ?: if (s.isTitle) 40f else 20f
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = pt * EMU_PER_PT * scale
            color = s.textColor?.let { Color.rgb(it shr 16 and 255, it shr 8 and 255, it and 255) } ?: if (darkBg) Color.WHITE else 0xFF1B1D1B.toInt()
            isFakeBoldText = s.bold
        }
        val inset = 7.2f * EMU_PER_PT * scale
        val width = (r.width() - 2 * inset).toInt().coerceAtLeast(1)
        val align = if (s.isTitle && !s.isBulleted) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, width).setAlignment(align).setLineSpacing(0f, 1.05f).build()
        val top = if (s.isTitle || s.kind == ShapeKind.SHAPE) r.top + (r.height() - layout.height) / 2 else r.top + inset
        c.save()
        c.translate(r.left + inset, top)
        layout.draw(c)
        c.restore()
    }

    private fun decode(bytes: ByteArray, w: Int, h: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= w.coerceAtLeast(1) && o.outHeight / (sample * 2) >= h.coerceAtLeast(1)) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }


    /** Which shape is under a tap (topmost first). */
    fun hit(v: SlideView, slideW: Long, slideH: Long, w: Int, h: Int, x: Float, y: Float): SlideShape? {
        val sx = w / slideW.toFloat(); val sy = h / slideH.toFloat()
        return v.shapes.lastOrNull { s -> s.box?.let { b -> x >= b.x * sx && x <= (b.x + b.w) * sx && y >= b.y * sy && y <= (b.y + b.h) * sy } == true }
    }
}
