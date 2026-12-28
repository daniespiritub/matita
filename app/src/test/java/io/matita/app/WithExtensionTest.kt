// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app

import io.matita.app.ui.editor.withExtension
import org.junit.Assert.assertEquals
import org.junit.Test

class WithExtensionTest {
    /** Regression: "Documento 28 dic 2026 04.06 (anotado)" was saved as "Documento 28 dic 2026 04.pdf". */
    @Test fun onlyRealExtensionsAreReplaced() {
        assertEquals("Documento 28 dic 2026 04.06 (anotado).pdf", withExtension("Documento 28 dic 2026 04.06 (anotado)", "pdf"))
        assertEquals("Documento 28 dic 2026 04.06.pdf", withExtension("Documento 28 dic 2026 04.06.docx", "pdf"))
        assertEquals("informe v1.2.docx", withExtension("informe v1.2", "docx"))
        assertEquals("carta.pdf", withExtension("carta.PDF", "pdf"))
        assertEquals("sin extension.txt", withExtension("sin extension", "txt"))
    }
}
