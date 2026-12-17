// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.core

import io.matita.core.files.LibraryRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun createRenameTrashRestore() = runBlocking {
        val repo = LibraryRepository(tmp.root)
        val a = repo.createFile("", "Informe.docx") { it.write(byteArrayOf(1, 2, 3)) }
        val b = repo.createFile("", "Informe.docx") { it.write(byteArrayOf(4)) }
        assertEquals("Informe (2).docx", b.name)
        repo.recordOpened(a.uri, a.name, null)
        val renamed = repo.rename(a.path, "Carta.docx")
        assertEquals("lib:Carta.docx", repo.recents.value.first().uri) // recents follow renames
        repo.delete(renamed.path)
        assertFalse(renamed.file.exists())
        val t = repo.trash().single()
        val back = repo.restore(t.id)!!
        assertTrue(back.file.exists())
        assertEquals(3L, back.size)
        assertTrue(repo.trash().isEmpty())
    }

    /** Regression: PDFBox closes the stream it writes to; saving must still succeed. */
    @Test fun writerThatClosesStream() = runBlocking {
        val repo = LibraryRepository(tmp.root)
        val e = repo.createFile("", "x.pdf") { out -> out.write(byteArrayOf(1, 2)); out.close() }
        assertEquals(2L, e.file.length())
    }

    @Test fun searchIsAccentInsensitive() = runBlocking {
        val repo = LibraryRepository(tmp.root)
        repo.createFolder("", "Clase")
        repo.createFile("Clase", "Canción.txt") { it.write(1) }
        assertEquals(1, repo.search("cancion").size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun noPathEscape() { LibraryRepository(tmp.root).resolve("../../etc/passwd"); Unit }

    @Test fun recentsPersist() {
        val r1 = LibraryRepository(tmp.root)
        r1.recordOpened("content://x/1", "a.pdf", "application/pdf")
        r1.setFavorite("content://x/1", "a.pdf", null, true)
        val r2 = LibraryRepository(tmp.root)
        assertTrue(r2.recents.value.single().favorite)
    }

    @Test fun renameEdgeCases() = runBlocking {
        val repo = LibraryRepository(tmp.root)
        val a = repo.createFile("", "carta.docx") { it.write(1) }
        assertEquals("carta.docx", repo.rename(a.path, "carta.docx").name) // unchanged: no "(2)"
        assertEquals("Carta.docx", repo.rename("carta.docx", "Carta.docx").name) // only capitals
        repo.createFolder("", "Clase")
        val f = repo.createFile("Clase", "apuntes.docx") { it.write(1) }
        repo.recordOpened(f.uri, f.name, null)
        repo.rename("Clase", "Curso")
        assertEquals("lib:Curso/apuntes.docx", repo.recents.value.first().uri) // files inside a renamed folder stay in recents
    }
}
