// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.matita.app.data.DocRef
import io.matita.app.data.DocumentIO
import io.matita.core.files.LibraryRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DocumentIOTest {
    /**
     * Regression (found comparing with WPS, 0.2.0): saving a document opened from outside My documents
     * (Downloads, another app) always failed, because the temporary file had a one-letter prefix.
     */
    @Test fun savingADocumentOutsideTheLibraryWorks() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val io = DocumentIO(ctx, LibraryRepository(java.io.File(ctx.cacheDir, "iotest")))
        val outside = java.io.File(ctx.getExternalFilesDir(null), "fuera.txt").apply { writeText("antes") }
        val ref = DocRef(Uri.fromFile(outside).toString(), outside.name, "text/plain")
        io.save(ref) { it.write("después".toByteArray()) }
        assertEquals("después", outside.readText())
        assertEquals(true, io.tempFile("pdf").delete())
    }
}
