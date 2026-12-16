// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.core.files

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** The file is a ZIP, but not one Matita wrote. */
class NotABackupException : Exception("Not a Matita backup")

/**
 * Backup of "My documents" (and, if the user asks, the protected ones) as a
 * plain ZIP the user keeps wherever they want: a USB stick, the computer, a
 * cloud drive of their choice. Nothing leaves the phone unless the user moves
 * the file themselves.
 *
 * Inside the ZIP, documents keep their folders under `documents/`, protected
 * ones under `private/`, and `matita-backup.json` marks it as ours. Because it
 * is a normal ZIP, the documents can also be taken out on any computer.
 */
object Backup {
    const val MARKER = "matita-backup.json"

    data class Counts(val files: Int, val bytes: Long)
    data class RestoreResult(val added: Int, val alreadyThere: Int)

    /** How much a backup of [libs] would hold (for the confirmation text). */
    fun count(libs: Map<String, LibraryRepository>): Counts {
        var n = 0; var b = 0L
        libs.values.forEach { lib -> files(lib).forEach { n++; b += it.length() } }
        return Counts(n, b)
    }

    /**
     * Writes every document of [libs] (key = folder name inside the ZIP) to [out].
     * Documents are already compressed formats (DOCX, PDF, JPEG…), so they are
     * stored with light compression to keep it fast on old phones.
     */
    fun write(out: OutputStream, libs: Map<String, LibraryRepository>, appVersion: String, progress: (Int, Int) -> Unit = { _, _ -> }): Counts {
        val all = libs.flatMap { (key, lib) -> files(lib).map { Triple(key, lib, it) } }
        var bytes = 0L
        ZipOutputStream(out.buffered()).use { zip ->
            zip.setLevel(1)
            zip.putNextEntry(ZipEntry(MARKER))
            zip.write(JSONObject().put("app", "Matita").put("format", 1).put("version", appVersion)
                .put("created", System.currentTimeMillis()).put("files", all.size).toString(2).toByteArray())
            zip.closeEntry()
            all.forEachIndexed { i, (key, lib, f) ->
                zip.putNextEntry(ZipEntry("$key/${lib.pathOf(f)}").apply { time = f.lastModified() })
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                bytes += f.length()
                progress(i + 1, all.size)
            }
        }
        return Counts(all.size, bytes)
    }

    /**
     * Puts the documents of a backup back. Never overwrites: a document that is
     * already there with the same content is skipped, one with the same name but
     * different content comes back as "Name (2)". Entries that try to escape
     * the library ("../") are ignored.
     */
    fun restore(input: InputStream, libs: Map<String, LibraryRepository>, progress: (Int) -> Unit = {}): RestoreResult {
        var added = 0; var same = 0; var ours = false; var seen = 0
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == MARKER) { ours = true; continue }
                if (e.isDirectory) continue
                if (!ours) throw NotABackupException() // Matita writes the marker first: nothing is copied from foreign ZIPs
                val key = e.name.substringBefore('/')
                val lib = libs[key] ?: continue
                val rel = e.name.substringAfter('/')
                val target = runCatching { lib.resolve(rel) }.getOrNull() ?: continue
                if (target.name.startsWith(".") || rel.isBlank()) continue
                target.parentFile!!.mkdirs()
                val tmp = File(target.parentFile, ".restore.${System.nanoTime()}.tmp")
                try {
                    val hash = tmp.outputStream().use { o -> copyHashing(zip, o) }
                    if (e.time > 0) tmp.setLastModified(e.time)
                    val twin = target.parentFile!!.listFiles()?.firstOrNull { f ->
                        f.isFile && !f.name.startsWith(".") && sameName(f.name, target.name) && f.length() == tmp.length() && hashOf(f).contentEquals(hash)
                    }
                    if (twin != null) same++
                    else {
                        val folder = lib.pathOf(target.parentFile!!)
                        val dest = File(target.parentFile, lib.uniqueName(folder, target.name))
                        check(tmp.renameTo(dest)) { "Could not restore ${target.name}" }
                        added++
                    }
                } finally { tmp.delete() }
                progress(++seen)
            }
        }
        if (!ours) throw NotABackupException()
        libs.values.forEach { it.notifyChanged() }
        return RestoreResult(added, same)
    }

    private fun files(lib: LibraryRepository): List<File> =
        lib.root.walkTopDown().onEnter { it == lib.root || !it.name.startsWith(".") }
            .filter { it.isFile && !it.name.startsWith(".") }.toList()

    /** "Carta.docx" also matches an earlier restore that became "Carta (2).docx". */
    private fun sameName(existing: String, wanted: String): Boolean {
        if (existing == wanted) return true
        val base = wanted.substringBeforeLast('.', wanted)
        val ext = wanted.removePrefix(base)
        return Regex(Regex.escape(base) + """ \(\d+\)""" + Regex.escape(ext)).matches(existing)
    }

    private fun copyHashing(input: InputStream, out: OutputStream): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf); if (n < 0) break
            md.update(buf, 0, n); out.write(buf, 0, n)
        }
        return md.digest()
    }

    private fun hashOf(f: File): ByteArray = f.inputStream().use { copyHashing(it, object : OutputStream() { override fun write(b: Int) {}; override fun write(b: ByteArray, off: Int, len: Int) {} }) }
}
