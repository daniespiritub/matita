// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Document corners as fractions (0–1) of the image: top-left, top-right, bottom-right, bottom-left. */
data class Quad(val tl: PointF, val tr: PointF, val br: PointF, val bl: PointF) {
    val points get() = listOf(tl, tr, br, bl)
    fun area(): Float {
        val p = points
        var a = 0f
        for (i in p.indices) { val j = (i + 1) % 4; a += p[i].x * p[j].y - p[j].x * p[i].y }
        return kotlin.math.abs(a) / 2
    }
    fun distance(o: Quad) = points.zip(o.points).maxOf { (a, b) -> hypot(a.x - b.x, a.y - b.y) }

    companion object {
        val DEFAULT = Quad(PointF(0.06f, 0.06f), PointF(0.94f, 0.06f), PointF(0.94f, 0.94f), PointF(0.06f, 0.94f))
    }
}

enum class ScanFilter { ORIGINAL, ENHANCED, GRAY, BW }

/**
 * Image processing for the scanner, written without OpenCV (which would add
 * 30–40 MB per ABI). Detection assumes a sheet lighter than its background,
 * the usual case; when it fails the user adjusts the corners by hand.
 */
object ScanImage {

    /**
     * Finds the brightest large region (the paper) on a small luminance image
     * and returns its four extreme corners, or null when nothing convincing.
     */
    fun detect(lum: ByteArray, w: Int, h: Int, rowStride: Int = w): Quad? {
        // 1. downscale to ~160 px wide with box averaging
        val step = max(1, w / 160)
        val sw = w / step; val sh = h / step
        if (sw < 16 || sh < 16) return null
        val g = IntArray(sw * sh)
        for (y in 0 until sh) for (x in 0 until sw) {
            var sum = 0
            for (dy in 0 until step) for (dx in 0 until step) sum += lum[(y * step + dy) * rowStride + x * step + dx].toInt() and 0xFF
            g[y * sw + x] = sum / (step * step)
        }
        // 2. Otsu threshold
        val hist = IntArray(256); g.forEach { hist[it]++ }
        val total = g.size
        var sumAll = 0.0; for (i in 0..255) sumAll += i * hist[i].toDouble()
        var sumB = 0.0; var wB = 0; var best = 0.0; var t = 128
        for (i in 0..255) {
            wB += hist[i]; if (wB == 0) continue
            val wF = total - wB; if (wF == 0) break
            sumB += i * hist[i].toDouble()
            val mB = sumB / wB; val mF = (sumAll - sumB) / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > best) { best = between; t = i }
        }
        // 3. largest bright connected component
        val label = IntArray(total)
        val queue = IntArray(total)
        var bestLabel = 0; var bestSize = 0; var next = 1
        for (start in 0 until total) {
            if (g[start] <= t || label[start] != 0) continue
            var head = 0; var tail = 0
            queue[tail++] = start; label[start] = next
            while (head < tail) {
                val p = queue[head++]; val x = p % sw; val y = p / sw
                if (x > 0) { val q = p - 1; if (label[q] == 0 && g[q] > t) { label[q] = next; queue[tail++] = q } }
                if (x < sw - 1) { val q = p + 1; if (label[q] == 0 && g[q] > t) { label[q] = next; queue[tail++] = q } }
                if (y > 0) { val q = p - sw; if (label[q] == 0 && g[q] > t) { label[q] = next; queue[tail++] = q } }
                if (y < sh - 1) { val q = p + sw; if (label[q] == 0 && g[q] > t) { label[q] = next; queue[tail++] = q } }
            }
            if (tail > bestSize) { bestSize = tail; bestLabel = next }
            next++
        }
        if (bestSize < total * 0.12) return null
        // 4. extreme points of the component = corners
        var tl = 0; var tr = 0; var br = 0; var bl = 0
        var minS = Int.MAX_VALUE; var maxS = Int.MIN_VALUE; var minD = Int.MAX_VALUE; var maxD = Int.MIN_VALUE
        for (p in 0 until total) if (label[p] == bestLabel) {
            val x = p % sw; val y = p / sw
            val s = x + y; val d = x - y
            if (s < minS) { minS = s; tl = p }; if (s > maxS) { maxS = s; br = p }
            if (d > maxD) { maxD = d; tr = p }; if (d < minD) { minD = d; bl = p }
        }
        fun pt(p: Int) = PointF((p % sw + 0.5f) / sw, (p / sw + 0.5f) / sh)
        val q = Quad(pt(tl), pt(tr), pt(br), pt(bl))
        // reject degenerate shapes (whole frame bright, thin strips…)
        if (q.area() < 0.12f || q.area() > 0.98f) return null
        if (hypot(q.tl.x - q.tr.x, q.tl.y - q.tr.y) < 0.2f || hypot(q.tl.x - q.bl.x, q.tl.y - q.bl.y) < 0.2f) return null
        return q
    }

    fun detect(bmp: Bitmap): Quad? {
        val small = Bitmap.createScaledBitmap(bmp, 320, (320f * bmp.height / bmp.width).toInt().coerceAtLeast(16), true)
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        val lum = ByteArray(px.size) { i -> val c = px[i]; ((Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000).toByte() }
        return detect(lum, small.width, small.height).also { if (small !== bmp) small.recycle() }
    }

    /** Perspective correction: maps the quad to an upright rectangle. */
    fun warp(src: Bitmap, q: Quad, maxSide: Int = 2480): Bitmap {
        val w = src.width.toFloat(); val h = src.height.toFloat()
        val p = q.points.map { PointF(it.x * w, it.y * h) }
        val outW0 = max(hypot(p[1].x - p[0].x, p[1].y - p[0].y), hypot(p[2].x - p[3].x, p[2].y - p[3].y))
        val outH0 = max(hypot(p[3].x - p[0].x, p[3].y - p[0].y), hypot(p[2].x - p[1].x, p[2].y - p[1].y))
        val scale = min(1f, maxSide / max(outW0, outH0))
        val outW = (outW0 * scale).toInt().coerceAtLeast(1); val outH = (outH0 * scale).toInt().coerceAtLeast(1)
        val m = Matrix()
        m.setPolyToPoly(
            floatArrayOf(p[0].x, p[0].y, p[1].x, p[1].y, p[2].x, p[2].y, p[3].x, p[3].y), 0,
            floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat()), 0, 4,
        )
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    fun rotate(b: Bitmap, degrees: Int): Bitmap {
        if (degrees % 360 == 0) return b
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }

    fun apply(src: Bitmap, f: ScanFilter): Bitmap = when (f) {
        ScanFilter.ORIGINAL -> src
        ScanFilter.GRAY -> gray(src)
        ScanFilter.ENHANCED -> enhance(src)
        ScanFilter.BW -> blackWhite(src)
    }

    private fun lumOf(c: Int) = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000

    private fun gray(src: Bitmap): Bitmap {
        val px = pixels(src)
        for (i in px.indices) { val l = lumOf(px[i]); px[i] = Color.rgb(l, l, l) }
        return fromPixels(px, src.width, src.height)
    }

    /** Divides by an estimate of the lighting (heavily blurred copy): removes shadows and yellowish paper. */
    private fun enhance(src: Bitmap): Bitmap {
        val w = src.width; val h = src.height
        val bg = background(src)
        val px = pixels(src)
        for (i in px.indices) {
            val c = px[i]; val b = bg[i].coerceAtLeast(24)
            fun ch(v: Int) = (v * 245 / b).coerceIn(0, 255).let { x -> // gentle contrast curve
                if (x > 200) 255 else (x * 255 / 210).coerceAtMost(255) }
            px[i] = Color.rgb(ch(Color.red(c)), ch(Color.green(c)), ch(Color.blue(c)))
        }
        return fromPixels(px, w, h)
    }

    /** Adaptive (local mean) threshold: crisp black text on white, robust to uneven light. */
    private fun blackWhite(src: Bitmap): Bitmap {
        val w = src.width; val h = src.height
        val px = pixels(src)
        val g = IntArray(px.size) { lumOf(px[it]) }
        val integral = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0L
            for (x in 0 until w) { row += g[y * w + x]; integral[(y + 1) * (w + 1) + x + 1] = integral[y * (w + 1) + x + 1] + row }
        }
        val r = max(8, w / 32)
        for (y in 0 until h) for (x in 0 until w) {
            val x1 = max(0, x - r); val x2 = min(w - 1, x + r); val y1 = max(0, y - r); val y2 = min(h - 1, y + r)
            val count = (x2 - x1 + 1) * (y2 - y1 + 1)
            val sum = integral[(y2 + 1) * (w + 1) + x2 + 1] - integral[y1 * (w + 1) + x2 + 1] - integral[(y2 + 1) * (w + 1) + x1] + integral[y1 * (w + 1) + x1]
            px[y * w + x] = if (g[y * w + x] * count < sum * 0.86) Color.BLACK else Color.WHITE
        }
        return fromPixels(px, w, h)
    }

    private fun background(src: Bitmap): IntArray {
        val small = Bitmap.createScaledBitmap(src, max(1, src.width / 24), max(1, src.height / 24), true)
        // max-filter the small image so text strokes do not darken the estimate
        val sp = pixels(small); val sw = small.width; val sh = small.height
        val lum = IntArray(sp.size) { lumOf(sp[it]) }
        val dil = IntArray(sp.size)
        for (y in 0 until sh) for (x in 0 until sw) {
            var m = 0
            for (dy in -1..1) for (dx in -1..1) { val xx = (x + dx).coerceIn(0, sw - 1); val yy = (y + dy).coerceIn(0, sh - 1); m = max(m, lum[yy * sw + xx]) }
            dil[y * sw + x] = Color.rgb(m, m, m)
        }
        val big = Bitmap.createScaledBitmap(fromPixels(dil, sw, sh), src.width, src.height, true)
        val bp = pixels(big)
        return IntArray(bp.size) { Color.red(bp[it]) }
    }

    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
    private fun fromPixels(px: IntArray, w: Int, h: Int) = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}
