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
suspend fun pdfEdit(vm: AppViewModel, source: DocRef, suffix: String, password: String?, op: (InputStream, OutputStream) -> Unit): Pair<DocRef, Boolean> =
    if (isCopyFor(vm, source, suffix, password)) withContext(Dispatchers.IO) {
        vm.io.save(source) { out -> vm.io.open(source).use { input -> op(input, out) } }
        source to true
    } else pdfCopy(vm, source, suffix) { input, out ->
        // The new copy carries Matita's mark, so later changes may go into it (see isCopyFor).
        val changed = java.io.ByteArrayOutputStream().also { op(input, it) }.toByteArray()
        val tagged = runCatching {
            java.io.ByteArrayOutputStream().also { io.matita.pdf.PdfTools.tagCopy(java.io.ByteArrayInputStream(changed), password, suffix, it) }.toByteArray()
        }.getOrNull()
        out.write(tagged ?: changed)
    } to false

/**
 * Whether [ref] is a copy Matita itself made in My documents for this kind of change.
 * The name alone is not enough: a file someone sent you called "Contract (annotated).pdf"
 * must never be overwritten, so the copy also has to carry Matita's mark inside.
 */
suspend fun isCopyFor(vm: AppViewModel, ref: DocRef, suffix: String, password: String?): Boolean =
    ref.isInternal && Regex("""\s\(${Regex.escape(suffix)}\)(\s\(\d+\))?\.pdf$""", RegexOption.IGNORE_CASE).containsMatchIn(ref.name) &&
        withContext(Dispatchers.IO) { runCatching { vm.io.open(ref).use { io.matita.pdf.PdfTools.copyTag(it, password) } == suffix }.getOrDefault(false) }
