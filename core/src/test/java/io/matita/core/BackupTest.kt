// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.core

import io.matita.core.files.Backup
import io.matita.core.files.LibraryRepository
import io.matita.core.files.NotABackupException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun backupAndRestoreOnANewPhone() = runBlocking {
        val oldPhone = tmp.newFolder("old")
        val lib = LibraryRepository(oldPhone); val priv = LibraryRepository(oldPhone, "private")
        lib.createFolder("", "Clase")
        lib.createFile("Clase", "Canción.docx") { it.write(byteArrayOf(1, 2, 3)) }
        lib.createFile("", "Factura.pdf") { it.write(ByteArray(5000) { 7 }) }
        priv.createFile("", "Banco.pdf") { it.write(byteArrayOf(9)) }
        lib.delete(lib.createFile("", "borrado.txt") { it.write(1) }.path) // the bin is not backed up

        val zip = ByteArrayOutputStream()
        val c = Backup.write(zip, mapOf("documents" to lib, "private" to priv), "1.0")
        assertEquals(3, c.files)

        val newPhone = tmp.newFolder("new")
        val lib2 = LibraryRepository(newPhone); val priv2 = LibraryRepository(newPhone, "private")
        val r = Backup.restore(ByteArrayInputStream(zip.toByteArray()), mapOf("documents" to lib2, "private" to priv2))
        assertEquals(3, r.added)
        assertTrue(File(lib2.root, "Clase/Canción.docx").readBytes().contentEquals(byteArrayOf(1, 2, 3)))
        assertEquals(1, priv2.allFiles().size)
        assertEquals(0, lib2.trash().size)

        // Restoring twice adds nothing; a changed document with the same name comes back as "(2)".
        File(lib2.root, "Factura.pdf").writeBytes(byteArrayOf(1))
        val again = Backup.restore(ByteArrayInputStream(zip.toByteArray()), mapOf("documents" to lib2))
        assertEquals(1, again.added); assertEquals(1, again.alreadyThere)
        assertTrue(File(lib2.root, "Factura (2).pdf").exists())
        assertEquals(0, Backup.restore(ByteArrayInputStream(zip.toByteArray()), mapOf("documents" to lib2)).added)
    }

    @Test fun ignoresEscapesAndForeignZips() {
        val lib = LibraryRepository(tmp.root)
        val evil = ByteArrayOutputStream().also { b ->
            ZipOutputStream(b).use { z ->
                z.putNextEntry(ZipEntry(Backup.MARKER)); z.closeEntry()
                z.putNextEntry(ZipEntry("documents/../../evil.txt")); z.write(1); z.closeEntry()
            }
        }.toByteArray()
        assertEquals(0, Backup.restore(ByteArrayInputStream(evil), mapOf("documents" to lib)).added)
        assertTrue(!File(tmp.root.parentFile, "evil.txt").exists())
        val foreign = ByteArrayOutputStream().also { b -> ZipOutputStream(b).use { z -> z.putNextEntry(ZipEntry("x.txt")); z.write(1); z.closeEntry() } }.toByteArray()
        try { Backup.restore(ByteArrayInputStream(foreign), mapOf("documents" to lib)); throw AssertionError() } catch (_: NotABackupException) {}
    }

    @Test fun privateLibraryKeepsItsOwnRecents() = runBlocking {
        val lib = LibraryRepository(tmp.root); val priv = LibraryRepository(tmp.root, "private")
        lib.recordOpened("lib:a.docx", "a.docx", null)
        lib.setFavorite("lib:a.docx", "a.docx", null, true)
        val p = priv.createFile("", "x.pdf") { it.write(1) }
        priv.delete(p.path) // used to rewrite recents.json with the private (empty) list
        assertEquals(1, LibraryRepository(tmp.root).recents.value.size)
    }
}
