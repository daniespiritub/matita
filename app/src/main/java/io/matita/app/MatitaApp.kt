// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app

import io.matita.app.data.ContentIndex
import io.matita.engine.PoiLimits
import android.app.Application
import io.matita.app.data.DocumentIO
import io.matita.app.ui.editor.cleanOriginals
import io.matita.core.files.LibraryRepository
import io.matita.core.settings.SettingsRepository
import io.matita.pdf.PdfTools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Manual dependency container. The app is small enough that a DI framework
 * would add build time and APK size without a real benefit.
 */
class MatitaApp : Application() {
    lateinit var settings: SettingsRepository; private set
    lateinit var library: LibraryRepository; private set
    lateinit var privateLibrary: LibraryRepository; private set
    lateinit var io: DocumentIO; private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        PoiLimits.ensure()
        instance = this
        settings = SettingsRepository(this)
        library = LibraryRepository(filesDir)
        privateLibrary = LibraryRepository(filesDir, "private")
        io = DocumentIO(this, library)
        PdfTools.init(this)
        appScope.launch(Dispatchers.IO) {
            library.purgeOlderThan()
            library.pruneMissing()
            privateLibrary.purgeOlderThan()
            cleanTemp()
            cleanOriginals(this@MatitaApp)
            // Search inside documents: read ahead, quietly, once the app has settled.
            kotlinx.coroutines.delay(8_000)
            runCatching { val files = library.allFiles(); ContentIndex.prune(this@MatitaApp, files); ContentIndex.warm(this@MatitaApp, files) }
        }
    }

    /** Temporary copies (decrypted PDFs, share exports) never outlive a day. */
    private fun cleanTemp() {
        val limit = System.currentTimeMillis() - 24 * 3600_000L
        listOf(File(cacheDir, "tmp"), File(cacheDir, "share"), File(cacheDir, "pdfbox")).forEach { dir ->
            dir.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.deleteRecursively() }
        }
    }

    companion object {
        lateinit var instance: MatitaApp; private set
    }
}
