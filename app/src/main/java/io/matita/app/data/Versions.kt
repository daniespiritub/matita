// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.data

import android.content.Context
import java.io.File
import java.io.InputStream

/**
 * Earlier versions of a document: before each save the file as it was is kept aside (at most
 * one every ten minutes, the last twenty, for sixty days), so any of them can be opened or
 * brought back. Kept privately on the phone.
 */
object Versions {
    data class Version(val file: File, val time: Long, val size: Long)

    private const val KEEP = 20
    private const val GAP_MS = 10 * 60_000L
    private const val MAX_AGE_MS = 60L * 24 * 3600_000L

    private fun root(ctx: Context) = File(ctx.filesDir, ".versions")
    private fun dirFor(ctx: Context, uri: String): File {
        val h = java.security.MessageDigest.getInstance("SHA-1").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(root(ctx), h)
    }

    fun list(ctx: Context, uri: String): List<Version> = dirFor(ctx, uri).listFiles()
        ?.mapNotNull { f -> f.name.substringBefore('.').toLongOrNull()?.let { Version(f, it, f.length()) } }
        ?.sortedByDescending { it.time }.orEmpty()

    /**
     * Keeps the document as it is now, before it is overwritten. Skipped when a version was kept
     * less than ten minutes ago (unless [force]), so frequent automatic saves don't crowd the list.
     */
    fun keep(ctx: Context, uri: String, name: String, force: Boolean = false, open: () -> InputStream?) {
        runCatching {
            val now = System.currentTimeMillis()
            val existing = list(ctx, uri)
            if (!force && existing.firstOrNull()?.let { now - it.time < GAP_MS } == true) return
            val dir = dirFor(ctx, uri).apply { mkdirs() }
            val ext = name.substringAfterLast('.', "bin")
            val target = File(dir, "$now.$ext")
            val input = open() ?: return
            input.use { i -> target.outputStream().use { i.copyTo(it) } }
            if (target.length() == 0L) { target.delete(); return }
            // Old ones go: beyond twenty, or older than sixty days.
            list(ctx, uri).drop(KEEP).forEach { it.file.delete() }
            list(ctx, uri).filter { now - it.time > MAX_AGE_MS }.forEach { it.file.delete() }
        }
    }

    /** Forgets the versions of documents that no longer exist (called rarely, in the background). */
    fun prune(ctx: Context, liveUris: Set<String>) {
        val keep = liveUris.map { dirFor(ctx, it).name }.toSet()
        root(ctx).listFiles()?.forEach { if (it.isDirectory && it.name !in keep) it.deleteRecursively() }
    }
}
