// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.pdf

import io.matita.app.AppViewModel
import io.matita.app.data.DocRef
import io.matita.app.ui.editor.withExtension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

/**
 * Every PDF change produces a new file in My documents ("Contract (signed).pdf");
 * the original is never overwritten, so a mistake can always be undone by
 * going back to it.
 */
suspend fun pdfCopy(vm: AppViewModel, source: DocRef, suffix: String, op: (InputStream, OutputStream) -> Unit): DocRef =
    withContext(Dispatchers.IO) {
        val base = source.name.substringBeforeLast('.', source.name).replace(Regex("""\s\([^)]*\)$"""), "")
        val name = withExtension("$base ($suffix)", "pdf")
        val e = vm.library.createFile("", name) { out -> vm.io.open(source).use { input -> op(input, out) } }
        DocRef(e.uri, e.name, "application/pdf")
    }

/**
 * Like [pdfCopy], but when [source] is already a copy Matita made for the same
 * kind of change ("Contract (annotated).pdf" in My documents), further changes
 * go into that copy instead of creating "(annotated) (2)", "(annotated) (3)"…
 * The user's original file is still never touched.
 * @return the changed document and whether it was updated in place
 */
suspend fun pdfEdit(vm: AppViewModel, source: DocRef, suffix: String, op: (InputStream, OutputStream) -> Unit): Pair<DocRef, Boolean> =
    if (isCopyFor(source, suffix)) withContext(Dispatchers.IO) {
        vm.io.save(source) { out -> vm.io.open(source).use { input -> op(input, out) } }
        source to true
    } else pdfCopy(vm, source, suffix, op) to false

/** Whether [ref] is a My documents copy named "… (suffix).pdf" or "… (suffix) (2).pdf". */
fun isCopyFor(ref: DocRef, suffix: String): Boolean =
    ref.isInternal && Regex("""\s\(${Regex.escape(suffix)}\)(\s\(\d+\))?\.pdf$""", RegexOption.IGNORE_CASE).containsMatchIn(ref.name)
