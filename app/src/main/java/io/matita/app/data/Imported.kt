// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.data

import android.content.Context
import io.matita.app.AppViewModel
import io.matita.engine.format.DocFormat

/** Word/Excel/PowerPoint copies made from LibreOffice, RTF and old PowerPoint files, remembered by source. */
object Imported {
    private const val PREFS = "imported_copies"

    /** The copy for [ref] (made now, or the one made before if the source has not changed); true when new. */
    fun copyFor(ctx: Context, vm: AppViewModel, ref: DocRef, f: DocFormat): Pair<DocRef, Boolean> {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stamp = runCatching { vm.io.size(ref) }.getOrDefault(-1L).toString() + "|" + (vm.io.fileOf(ref)?.lastModified() ?: 0L)
        prefs.getString(ref.uri, null)?.split('\n')?.takeIf { it.size == 3 && it[1] == stamp }?.let { (path, _, name) ->
            if (vm.library.resolve(path).isFile) return DocRef(DocRef.LIB + path, name) to false
        }
        val base = ref.name.substringBeforeLast('.')
        val bytes = vm.io.open(ref).use { input ->
            val out = java.io.ByteArrayOutputStream()
            when (f) {
                DocFormat.ODT -> io.matita.engine.word.WordSession.fromImport(io.matita.engine.convert.OdtReader.read(input)).use { it.save(out) }
                DocFormat.RTF -> io.matita.engine.word.WordSession.fromImport(io.matita.engine.convert.RtfReader.read(input)).use { it.save(out) }
                DocFormat.ODS -> io.matita.engine.sheet.SheetSession.importOds(input).use { it.save(out) }
                DocFormat.ODP -> io.matita.engine.convert.OdpReader.read(input).let { (size, slides) -> io.matita.engine.slides.SlidesSession.fromImport(size, slides).use { it.save(out) } }
                DocFormat.PPT -> io.matita.engine.convert.PptReader.read(input).let { (size, slides) -> io.matita.engine.slides.SlidesSession.fromImport(size, slides).use { it.save(out) } }
                else -> error("Not importable")
            }
            out.toByteArray()
        }
        val ext = when (f.family) { io.matita.engine.format.DocFamily.SPREADSHEET -> "xlsx"; io.matita.engine.format.DocFamily.PRESENTATION -> "pptx"; else -> "docx" }
        val e = kotlinx.coroutines.runBlocking { vm.library.createFile("", "$base.$ext") { it.write(bytes) } }
        prefs.edit().putString(ref.uri, e.path + "\n" + stamp + "\n" + e.name).apply()
        return DocRef(e.uri, e.name) to true
    }
}
