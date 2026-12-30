// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.app.ui.nav

import io.matita.app.data.DocRef
import io.matita.engine.format.DocFamily

enum class PdfToolKind { MERGE, ORGANIZE, PROTECT, UNLOCK, COMPRESS, WATERMARK, IMAGES_TO_PDF, PDF_TO_IMAGES, EXTRACT_TEXT, EXTRACT_IMAGES, TO_PDF, PDF_TO_WORD }

enum class GuideKind { SIGN_AND_SEND, SCAN_AND_SEND, MERGE_PDFS, PHOTOS_TO_PDF, PRINT, SEND_FILE }

/** Every destination. Kept as plain data so the back stack is trivial to reason about. */
sealed interface Screen {
    data object Home : Screen
    data class Library(val privateDocs: Boolean = false, val family: DocFamily? = null, val favorites: Boolean = false, val folder: String = "", val focusSearch: Boolean = false) : Screen
    data class Trash(val privateDocs: Boolean = false) : Screen
    data object Settings : Screen
    data object About : Screen
    data class Editor(val ref: DocRef, val readOnlyHint: Boolean = false, val page: Int = 0, /** Changes to open the document afresh (after a version is brought back). */ val reload: Long = 0) : Screen
    data class PdfTool(val kind: PdfToolKind, val refs: List<DocRef> = emptyList(), val password: String? = null) : Screen
    data class Sign(val ref: DocRef, val guided: Boolean = false) : Screen
    data class Scanner(val sendAfter: Boolean = false, val images: List<DocRef> = emptyList()) : Screen
    data class Ocr(val refs: List<DocRef> = emptyList()) : Screen
    /** «New»: the gallery of blank documents, templates and slide styles. */
    data class Templates(val family: io.matita.engine.format.DocFamily) : Screen
    /** «My details» for filling in forms. */
    data object MyData : Screen
    data object Guides : Screen
    data class Guide(val kind: GuideKind) : Screen
}
