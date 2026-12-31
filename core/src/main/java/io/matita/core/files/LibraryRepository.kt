// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.core.files

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.text.Normalizer
import java.util.UUID

/** A document the user opened recently, inside or outside the app's own library. */
data class RecentDoc(
    /** content:// URI, or "lib:<relative path>" for files in the app library. */
    val uri: String,
    val name: String,
    val mime: String?,
    val lastOpened: Long,
    val favorite: Boolean,
)

data class LibEntry(
    val file: File,
    /** Path relative to the library root, using '/'. */
    val path: String,
    val isFolder: Boolean,
    val size: Long,
    val modified: Long,
) {
    val name: String get() = file.name
    val uri: String get() = "lib:$path"
}

data class TrashEntry(val id: String, val name: String, val originalPath: String, val deletedAt: Long, val size: Long, val isFolder: Boolean)

/**
 * "My documents": files the app creates, scans or imports live in app-private
 * storage, so they need no storage permission and other apps cannot read
 * them. External files are reached through the Storage Access Framework and
 * only remembered as URIs in the recents list.
 *
 * Deleting moves files to an internal trash, kept for [TRASH_DAYS] days.
 * A separate root ([private]) holds protected documents; the UI asks for the
 * device's biometric/PIN before showing it.
 */
class LibraryRepository(filesDir: File, private val rootName: String = "documents") {

    val root: File = File(filesDir, rootName).apply { mkdirs() }
    private val trashDir = File(filesDir, "trash-$rootName").apply { mkdirs() }
    private val trashIndex = File(trashDir, "index.json")
    // Each library keeps its own list: two repositories writing the same file
    // made one overwrite the other's recents and favourites.
    private val recentsFile = File(filesDir, if (rootName == "documents") "recents.json" else "recents-$rootName.json")
    private val lock = Any()

    private val _recents = MutableStateFlow(loadRecents())
    val recents: StateFlow<List<RecentDoc>> = _recents.asStateFlow()

    /** Bumped on every library change so lists can refresh. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun resolve(path: String): File {
        val f = File(root, path.trimStart('/')).canonicalFile
        require(f.path.startsWith(root.canonicalPath)) { "Path outside library" } // no ../ escapes
        return f
    }

    fun pathOf(file: File): String = file.canonicalPath.removePrefix(root.canonicalPath).replace('\\', '/').trimStart('/')

    suspend fun list(folder: String = ""): List<LibEntry> = withContext(Dispatchers.IO) {
        val dir = resolve(folder)
        (dir.listFiles() ?: emptyArray())
            .filterNot { it.name.startsWith(".") }
            .map { entry(it) }
            .sortedWith(compareByDescending<LibEntry> { it.isFolder }.thenByDescending { it.modified })
    }

    /** Every file in the library (recursively), for search and type filters. */
    suspend fun allFiles(): List<LibEntry> = withContext(Dispatchers.IO) {
        root.walkTopDown().filter { it.isFile && !it.name.startsWith(".") }.map { entry(it) }
            .sortedByDescending { it.modified }.toList()
    }

    suspend fun search(query: String): List<LibEntry> {
        val q = fold(query).trim()
        if (q.isBlank()) return emptyList()
        return allFiles().filter { fold(it.name).contains(q) }
    }

    private fun entry(f: File) = LibEntry(f, pathOf(f), f.isDirectory, if (f.isFile) f.length() else 0, f.lastModified())

    /** A name that does not collide with an existing file: "Informe.docx" → "Informe (2).docx". */
    fun uniqueName(folder: String, wanted: String): String {
        val dir = resolve(folder)
        val clean = sanitize(wanted)
        if (!File(dir, clean).exists()) return clean
        val base = clean.substringBeforeLast('.', clean)
        val ext = clean.substringAfterLast('.', "").let { if (it.isEmpty() || it == clean) "" else ".$it" }
        var i = 2
        while (File(dir, "$base ($i)$ext").exists()) i++
        return "$base ($i)$ext"
    }

    suspend fun createFile(folder: String, name: String, write: (java.io.OutputStream) -> Unit): LibEntry = withContext(Dispatchers.IO) {
        val target = File(resolve(folder).apply { mkdirs() }, uniqueName(folder, name))
        writeAtomically(target, write)
        changed()
        entry(target)
    }

    suspend fun import(folder: String, name: String, input: InputStream): LibEntry = createFile(folder, name) { out -> input.use { it.copyTo(out) } }

    suspend fun createFolder(parent: String, name: String): LibEntry = withContext(Dispatchers.IO) {
        val f = File(resolve(parent), uniqueName(parent, name))
        f.mkdirs(); changed(); entry(f)
    }

    suspend fun rename(path: String, newName: String): LibEntry = withContext(Dispatchers.IO) {
        val f = resolve(path)
        val parent = pathOf(f.parentFile!!)
        val clean = sanitize(newName)
        if (clean == f.name) return@withContext entry(f) // nothing changed: no "(2)"
        // Only the capitals change ("carta" → "Carta"): same file, rename through a temporary name.
        val target = if (clean.equals(f.name, ignoreCase = true)) File(f.parentFile, clean) else File(f.parentFile, uniqueName(parent, newName))
        if (clean.equals(f.name, ignoreCase = true)) {
            val tmp = File(f.parentFile, ".rename.${System.nanoTime()}")
            check(f.renameTo(tmp) && tmp.renameTo(target)) { "Rename failed" }
        } else check(f.renameTo(target)) { "Rename failed" }
        renameRecent("lib:$path", "lib:${pathOf(target)}", target.name)
        changed(); entry(target)
    }

    suspend fun duplicate(path: String): LibEntry = withContext(Dispatchers.IO) {
        val f = resolve(path)
        val parent = pathOf(f.parentFile!!)
        val target = File(f.parentFile, uniqueName(parent, f.name))
        if (f.isDirectory) f.copyRecursively(target) else f.copyTo(target)
        changed(); entry(target)
    }

    suspend fun move(path: String, toFolder: String): LibEntry = withContext(Dispatchers.IO) {
        val f = resolve(path)
        val dest = resolve(toFolder)
        require(!dest.canonicalPath.startsWith(f.canonicalPath + File.separator) && dest != f) { "Cannot move a folder into itself" }
        val target = File(dest, uniqueName(toFolder, f.name))
        if (!f.renameTo(target)) { f.copyRecursively(target); f.deleteRecursively() }
        renameRecent("lib:$path", "lib:${pathOf(target)}", target.name)
        changed(); entry(target)
    }

    /** Moves to the internal trash (recoverable). */
    suspend fun delete(path: String) = withContext(Dispatchers.IO) {
        val f = resolve(path)
        val id = UUID.randomUUID().toString()
        val size = if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length()
        val dest = File(trashDir, id)
        if (!f.renameTo(dest)) { f.copyRecursively(dest); f.deleteRecursively() }
        synchronized(lock) {
            val idx = readTrash()
            idx.put(JSONObject().put("id", id).put("name", f.name).put("path", path)
                .put("at", System.currentTimeMillis()).put("size", size).put("folder", dest.isDirectory))
            trashIndex.writeText(idx.toString())
        }
        removeRecent("lib:$path")
        changed()
    }

    /** Immediate deletion without trash (used when moving a file into the protected area). */
    suspend fun deleteNow(path: String) = withContext(Dispatchers.IO) {
        resolve(path).deleteRecursively(); removeRecent("lib:$path"); changed()
    }

    /** Folders (recursively) for the "Move to…" picker. */
    suspend fun folders(): List<String> = withContext(Dispatchers.IO) {
        listOf("") + root.walkTopDown().filter { it.isDirectory && it != root && !it.name.startsWith(".") }.map { pathOf(it) }.sorted().toList()
    }

    fun trash(): List<TrashEntry> = synchronized(lock) {
        val a = readTrash()
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            TrashEntry(it.getString("id"), it.getString("name"), it.getString("path"), it.getLong("at"), it.optLong("size"), it.optBoolean("folder"))
        }.filter { File(trashDir, it.id).exists() }.sortedByDescending { it.deletedAt }
    }

    suspend fun restore(id: String): LibEntry? = withContext(Dispatchers.IO) {
        val e = trash().firstOrNull { it.id == id } ?: return@withContext null
        val parent = e.originalPath.substringBeforeLast('/', "").let { p -> if (runCatching { resolve(p) }.isSuccess) p else "" }
        resolve(parent).mkdirs()
        val target = File(resolve(parent), uniqueName(parent, e.name))
        val src = File(trashDir, id)
        if (!src.renameTo(target)) { src.copyRecursively(target); src.deleteRecursively() }
        dropTrash(id); changed(); entry(target)
    }

    /** Permanent deletion; the UI confirms first and says it cannot be undone. */
    suspend fun purge(id: String) = withContext(Dispatchers.IO) {
        File(trashDir, id).deleteRecursively(); dropTrash(id); changed()
    }

    suspend fun emptyTrash() = withContext(Dispatchers.IO) { trash().forEach { purge(it.id) } }

    suspend fun purgeOlderThan(days: Int = TRASH_DAYS) = withContext(Dispatchers.IO) {
        val limit = System.currentTimeMillis() - days * 86_400_000L
        trash().filter { it.deletedAt < limit }.forEach { purge(it.id) }
    }

    private fun readTrash(): JSONArray = runCatching { JSONArray(trashIndex.readText()) }.getOrElse { JSONArray() }

    private fun dropTrash(id: String) = synchronized(lock) {
        val a = readTrash(); val out = JSONArray()
        for (i in 0 until a.length()) if (a.getJSONObject(i).getString("id") != id) out.put(a.getJSONObject(i))
        trashIndex.writeText(out.toString())
    }

    // ------------------------------------------------------------- recents

    fun recordOpened(uri: String, name: String, mime: String?) = updateRecents { list ->
        val old = list.firstOrNull { it.uri == uri }
        listOf(RecentDoc(uri, name, mime, System.currentTimeMillis(), old?.favorite ?: false)) +
            list.filter { it.uri != uri }.take(MAX_RECENTS - 1)
    }

    fun setFavorite(uri: String, name: String, mime: String?, favorite: Boolean) = updateRecents { list ->
        if (list.any { it.uri == uri }) list.map { if (it.uri == uri) it.copy(favorite = favorite) else it }
        else list + RecentDoc(uri, name, mime, 0, favorite)
    }

    fun removeRecent(uri: String) = updateRecents { list -> list.filter { it.uri != uri } }

    /** Drops recents of library files that no longer exist (deleted outside the app, or long gone). */
    fun pruneMissing() = updateRecents { list ->
        list.filter { r -> !r.uri.startsWith("lib:") || runCatching { resolve(r.uri.removePrefix("lib:")).exists() }.getOrDefault(false) }
    }

    fun clearRecents(keepFavorites: Boolean = true) = updateRecents { list -> if (keepFavorites) list.filter { it.favorite }.map { it.copy(lastOpened = 0) } else emptyList() }

    /** A renamed or moved file keeps its place in recents; so do the files inside a renamed or moved folder. */
    private fun renameRecent(old: String, new: String, name: String) = updateRecents { list ->
        list.map {
            when {
                it.uri == old -> it.copy(uri = new, name = name)
                it.uri.startsWith("$old/") -> it.copy(uri = new + it.uri.removePrefix(old))
                else -> it
            }
        }
    }

    private fun updateRecents(f: (List<RecentDoc>) -> List<RecentDoc>) = synchronized(lock) {
        val next = f(_recents.value)
        _recents.value = next
        val a = JSONArray()
        next.forEach { a.put(JSONObject().put("uri", it.uri).put("name", it.name).put("mime", it.mime ?: "").put("t", it.lastOpened).put("fav", it.favorite)) }
        writeAtomically(recentsFile) { it.write(a.toString().toByteArray()) }
    }

    private fun loadRecents(): List<RecentDoc> = runCatching {
        val a = JSONArray(recentsFile.readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            RecentDoc(it.getString("uri"), it.getString("name"), it.optString("mime").ifEmpty { null }, it.optLong("t"), it.optBoolean("fav"))
        }
    }.getOrElse { emptyList() }

    /** Deletes every document, the trash and the recents list (used by "erase all data"). */
    suspend fun wipe() = withContext(Dispatchers.IO) {
        root.deleteRecursively(); root.mkdirs()
        trashDir.deleteRecursively(); trashDir.mkdirs()
        recentsFile.delete()
        synchronized(lock) { _recents.value = emptyList() }
        changed()
    }

    private fun changed() { _version.value++ }

    /** For changes made directly in [root] (restoring a backup). */
    fun notifyChanged() = changed()

    companion object {
        const val TRASH_DAYS = 30
        const val MAX_RECENTS = 60

        /** Writes to a temp file then renames, so a crash never leaves a half-written document. */
        fun writeAtomically(target: File, write: (java.io.OutputStream) -> Unit) {
            val tmp = File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
            try {
                tmp.outputStream().use { out ->
                    // Writers such as PDFBox close the stream they are given; keep ours open so it
                    // can still be flushed and synced to disk before the rename.
                    val guard = object : java.io.FilterOutputStream(out) {
                        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
                        override fun close() = flush()
                    }
                    write(guard); out.flush(); out.fd.sync()
                }
                if (!tmp.renameTo(target)) {
                    target.delete()
                    check(tmp.renameTo(target)) { "Could not replace ${target.name}" }
                }
            } finally {
                tmp.delete()
            }
        }

        fun sanitize(name: String): String {
            val n = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_").trim().trimStart('.')
            return n.ifEmpty { "file" }.take(120)
        }

        /** Accent- and case-insensitive key ("Canción" matches "cancion"). */
        fun fold(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
    }
}
