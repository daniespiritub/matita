// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import io.matita.app.data.DocRef
import io.matita.app.data.DocumentIO
import io.matita.pdf.PdfRect
import io.matita.pdf.PdfTools
import java.io.Closeable
import java.io.File

class NeedsPasswordException : Exception()

/** Geometry of a page as stored in the PDF (needed to map taps to PDF coordinates). */
data class PageGeom(val x: Float, val y: Float, val w: Float, val h: Float, val rotation: Int)

/**
 * Read-only rendering handle. Encrypted PDFs are decrypted with the user's
 * password into a private temp file that is deleted on [close].
 */
class PdfDoc private constructor(
    private val pfd: ParcelFileDescriptor,
    private val tempPlain: File?,
    val geometry: List<PageGeom>,
) : Closeable {
    private val renderer = PdfRenderer(pfd)
    val pageCount: Int get() = renderer.pageCount
    private val cache = LruCache<String, Bitmap>(8)
    /** The PDF actually rendered (decrypted copy when the source has a password). */
    val plainFile: File? get() = tempPlain

    /** Displayed size ratio (height / width) of a page, rotation applied. */
    fun ratio(i: Int): Float = geometry.getOrNull(i)?.let { g -> if (g.rotation % 180 == 0) g.h / g.w else g.w / g.h } ?: 1.414f

    @Synchronized
    fun render(i: Int, widthPx: Int): Bitmap {
        val key = "$i/$widthPx"
        cache.get(key)?.let { if (!it.isRecycled) return it }
        renderer.openPage(i).use { p ->
            val w = widthPx.coerceIn(1, 3000)
            val h = (w * p.height / p.width.toFloat()).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            cache.put(key, bmp)
            return bmp
        }
    }

    /** Maps a point given as fractions (0–1) of the displayed page to PDF user space. */
    fun toPdf(page: Int, u: Float, v: Float): Pair<Float, Float> {
        val g = geometry[page]
        val (xn, ytn) = when (((g.rotation % 360) + 360) % 360) {
            90 -> v to 1 - u
            180 -> (1 - u) to (1 - v)
            270 -> (1 - v) to u
            else -> u to v
        }
        return (g.x + xn * g.w) to (g.y + (1 - ytn) * g.h)
    }

    fun toPdfRect(page: Int, u1: Float, v1: Float, u2: Float, v2: Float): PdfRect {
        val (ax, ay) = toPdf(page, u1, v1); val (bx, by) = toPdf(page, u2, v2)
        return PdfRect(minOf(ax, bx), minOf(ay, by), kotlin.math.abs(bx - ax), kotlin.math.abs(by - ay))
    }

    override fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
        tempPlain?.delete()
        cache.evictAll()
    }

    companion object {
        /** @throws NeedsPasswordException when the file is encrypted and no (or a wrong) password is given. */
        fun open(io: DocumentIO, ref: DocRef, password: String?): PdfDoc {
            val geometry = runCatching {
                PdfTools.load(io.open(ref), password).use { d ->
                    d.pages.map { p -> val b = p.cropBox; PageGeom(b.lowerLeftX, b.lowerLeftY, b.width, b.height, p.rotation) }
                }
            }.getOrElse { if (it is io.matita.pdf.WrongPasswordException) throw NeedsPasswordException() else throw it }
            val encrypted = runCatching { PdfTools.isEncrypted(io.open(ref)) }.getOrDefault(false)
            if (encrypted) {
                val tmp = io.tempFile("pdf")
                tmp.outputStream().use { out -> PdfTools.unlock(io.open(ref), password ?: "", out) }
                return PdfDoc(ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY), tmp, geometry)
            }
            val file = io.fileOf(ref)
            val pfd = if (file != null) ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            else runCatching { io.contextResolver().openFileDescriptor(Uri.parse(ref.uri), "r") }.getOrNull()
            // Some providers give non-seekable streams: fall back to a private copy.
            if (pfd != null && runCatching { android.system.Os.lseek(pfd.fileDescriptor, 0, android.system.OsConstants.SEEK_SET) }.isSuccess) return PdfDoc(pfd, null, geometry)
            pfd?.close()
            val tmp = io.tempFile("pdf")
            io.open(ref).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            return PdfDoc(ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY), tmp, geometry)
        }
    }
}
