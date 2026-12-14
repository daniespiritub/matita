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
