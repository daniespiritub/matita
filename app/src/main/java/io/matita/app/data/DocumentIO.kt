// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import io.matita.core.files.LibraryRepository
import io.matita.engine.format.DocFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Where a document lives. "lib:" = My documents, "priv:" = protected
 * documents, anything else is a content:// URI granted through the Storage
 * Access Framework or by the app that shared it.
 */
data class DocRef(val uri: String, val name: String, val mime: String? = null) {
    val isLibrary get() = uri.startsWith(LIB)
    val isPrivate get() = uri.startsWith(PRIV)
    val isInternal get() = isLibrary || isPrivate
    val format: DocFormat get() = DocFormat.fromName(name).takeIf { it != DocFormat.UNKNOWN } ?: DocFormat.fromMime(mime)

    companion object {
        const val LIB = "lib:"
        const val PRIV = "priv:"
    }
}

class DocumentIO(private val context: Context, private val library: LibraryRepository) {
    private val resolver: ContentResolver = context.contentResolver
    private val privateLibrary by lazy { io.matita.app.MatitaApp.instance.privateLibrary }

    fun fileOf(ref: DocRef): File? = when {
        ref.isLibrary -> library.resolve(ref.uri.removePrefix(DocRef.LIB))
        ref.isPrivate -> privateLibrary.resolve(ref.uri.removePrefix(DocRef.PRIV))
        ref.uri.startsWith("file:") -> File(Uri.parse(ref.uri).path!!)
        else -> null
    }

    fun contextResolver(): ContentResolver = resolver

    fun open(ref: DocRef): InputStream =
        fileOf(ref)?.inputStream() ?: resolver.openInputStream(Uri.parse(ref.uri)) ?: error("Cannot open ${ref.name}")

    /** Real format from the file signature (a renamed or mislabelled file is not misparsed). */
    suspend fun detect(ref: DocRef): DocFormat = withContext(Dispatchers.IO) {
        val head = runCatching { open(ref).use { DocFormat.readHead(it) } }.getOrDefault(ByteArray(0))
        DocFormat.detect(ref.name, ref.mime, head)
    }

    fun size(ref: DocRef): Long = fileOf(ref)?.length() ?: runCatching {
        resolver.query(Uri.parse(ref.uri), arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L
    }.getOrDefault(-1L)

    /** Whether saving back to the same place is possible (files shared by WhatsApp etc. are read-only). */
    fun canWrite(ref: DocRef): Boolean {
        if (fileOf(ref) != null) return true
        val uri = Uri.parse(ref.uri)
        if (resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }) return true
        return runCatching {
            if (!DocumentsContract.isDocumentUri(context, uri)) return false
            resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { c ->
                c.moveToFirst() && (c.getInt(0) and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0
            } ?: false
        }.getOrDefault(false)
    }

    /**
     * Saves through a temp file: the document is fully generated first, so a
     * crash or exception while writing never truncates the user's file.
     */
    suspend fun save(ref: DocRef, keepVersion: Boolean = true, write: (OutputStream) -> Unit) = withContext(Dispatchers.IO) {
        val file = fileOf(ref)
        // The file as it was becomes an earlier version (at most one every ten minutes).
        if (keepVersion && (file == null || file.exists()))
            Versions.keep(context, ref.uri, ref.name) { runCatching { if (file != null) file.inputStream() else open(ref) }.getOrNull() }
        if (file != null) {
            LibraryRepository.writeAtomically(file, write)
            return@withContext
        }
        val tmp = tempFile(ref.name.substringAfterLast('.', "bin"))
        try {
            tmp.outputStream().use(write)
            (resolver.openOutputStream(Uri.parse(ref.uri), "wt") ?: error("Not writable")).use { out ->
                tmp.inputStream().use { it.copyTo(out) }
            }
        } finally {
            tmp.delete()
        }
    }

    fun displayName(uri: Uri): String = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: context.getString(io.matita.app.R.string.default_doc_name)

    fun refFor(uri: Uri): DocRef = DocRef(uri.toString(), displayName(uri), resolver.getType(uri))

    /** Whether Android keeps our access to [uri] after a restart (a picked file, not a one-off share). */
    fun hasLastingAccess(uri: Uri): Boolean = resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }

    /**
     * A file shared once by WhatsApp, Gmail… can only be read while that app allows it.
     * A copy goes into My documents › [folder] (an identical earlier copy is reused), so it
     * opens again from Recents tomorrow and changes are never lost.
     */
    suspend fun keepReceived(uri: Uri, folder: String): DocRef = withContext(Dispatchers.IO) {
        val name = LibraryRepository.sanitize(displayName(uri))
        val size = runCatching { resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L } }.getOrNull() ?: -1L
        val dir = library.resolve(folder)
        val same = File(dir, name).takeIf { it.isFile && size >= 0 && it.length() == size }
        val e = if (same != null) library.list(folder).first { it.file == same }
        else library.import(folder, name, resolver.openInputStream(uri) ?: error("Unreadable"))
        DocRef(e.uri, e.name, resolver.getType(uri))
    }

    /** Keeps access to a picked file across restarts (for the recents list). */
    fun persist(uri: Uri, write: Boolean) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or (if (write) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        runCatching { resolver.takePersistableUriPermission(uri, flags) }
            .recoverCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    fun tempFile(ext: String): File {
        val dir = File(context.cacheDir, "tmp").apply { mkdirs() }
        return File.createTempFile("matita-", ".$ext", dir) // Java needs a prefix of 3 characters or more
    }

    /** A content URI other apps can read (FileProvider for internal files). */
    fun shareUri(ref: DocRef): Uri {
        val f = fileOf(ref)
        return if (f != null) FileProvider.getUriForFile(context, context.packageName + ".files", f, ref.name) else Uri.parse(ref.uri)
    }

    fun shareIntent(refs: List<DocRef>, targetPackage: String? = null): Intent {
        val uris = ArrayList(refs.map { shareUri(it) })
        val mime = refs.map { it.format.mime }.distinct().singleOrNull() ?: "*/*"
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        send.type = mime
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(refs.first().name, uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
        if (targetPackage != null) send.setPackage(targetPackage)
        return send
    }

    /** WhatsApp or WhatsApp Business package if installed. */
    fun whatsappPackage(): String? = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull {
        runCatching { context.packageManager.getPackageInfo(it, 0); true }.getOrDefault(false)
    }

    /** Copies any document into My documents (used for read-only files shared by other apps). */
    suspend fun copyToLibrary(ref: DocRef, folder: String = ""): DocRef {
        val e = library.import(folder, ref.name, open(ref))
        return DocRef(e.uri, e.name, ref.mime)
    }

    fun isInstalled(pkg: String) = runCatching { context.packageManager.getPackageInfo(pkg, PackageManager.GET_META_DATA); true }.getOrDefault(false)
}
