// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.common

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import io.matita.app.data.DocRef
import io.matita.app.data.DocumentIO
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/** Printing through Android's print framework (any installed print service, or "Save as PDF"). */
object Printing {
    fun printPdf(ctx: Context, ref: DocRef, io: DocumentIO) = print(ctx, ref.name) { io.open(ref) }

    fun printFile(ctx: Context, file: File, jobName: String) = print(ctx, jobName) { file.inputStream() }

    private fun print(ctx: Context, name: String, open: () -> InputStream) {
        val pm = ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
        pm.print(name, object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, cb: LayoutResultCallback, extras: Bundle?) {
                if (cancel.isCanceled) { cb.onLayoutCancelled(); return }
                cb.onLayoutFinished(PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
            }
            override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal, cb: WriteResultCallback) {
                // Reading a big document (or one from the cloud) must not freeze the screen: copy on a worker thread.
                val main = android.os.Handler(android.os.Looper.getMainLooper())
                Thread {
                    try {
                        open().use { input ->
                            FileOutputStream(dest.fileDescriptor).use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    if (cancel.isCanceled) { main.post { cb.onWriteCancelled() }; return@Thread }
                                    val n = input.read(buf); if (n < 0) break
                                    out.write(buf, 0, n)
                                }
                            }
                        }
                        main.post { cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }
                    } catch (e: Exception) {
                        main.post { cb.onWriteFailed(e.message) }
                    }
                }.start()
            }
        }, null)
    }
}
