// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.format

import java.io.InputStream

/** Family of editor that handles a format. */
enum class DocFamily { TEXT, SPREADSHEET, PRESENTATION, PDF, IMAGE, OTHER }

/**
 * Every format the suite recognises, with an honest statement of what the
 * current engines can do with it. [canOpen] / [canSave] are checked by the UI
 * before offering an action, so nothing is offered that does not work.
 */
enum class DocFormat(
    val family: DocFamily,
    val extension: String,
    val mime: String,
    val canOpen: Boolean,
    val canSave: Boolean,
) {
    DOCX(DocFamily.TEXT, "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", true, true),
    DOC(DocFamily.TEXT, "doc", "application/msword", true, false), // text-only import via HWPF
    ODT(DocFamily.TEXT, "odt", "application/vnd.oasis.opendocument.text", true, false), // opened as a Word copy; saved back with «Save as ODT»
    RTF(DocFamily.TEXT, "rtf", "application/rtf", true, false),
    TXT(DocFamily.TEXT, "txt", "text/plain", true, true),
    XLSX(DocFamily.SPREADSHEET, "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", true, true),
    XLS(DocFamily.SPREADSHEET, "xls", "application/vnd.ms-excel", true, true),
    ODS(DocFamily.SPREADSHEET, "ods", "application/vnd.oasis.opendocument.spreadsheet", true, false),
    CSV(DocFamily.SPREADSHEET, "csv", "text/csv", true, true),
    PPTX(DocFamily.PRESENTATION, "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", true, true),
    PPT(DocFamily.PRESENTATION, "ppt", "application/vnd.ms-powerpoint", true, false),
    ODP(DocFamily.PRESENTATION, "odp", "application/vnd.oasis.opendocument.presentation", true, false),
    PDF(DocFamily.PDF, "pdf", "application/pdf", true, true),
    JPEG(DocFamily.IMAGE, "jpg", "image/jpeg", true, false),
    PNG(DocFamily.IMAGE, "png", "image/png", true, false),
    UNKNOWN(DocFamily.OTHER, "", "application/octet-stream", false, false);

    companion object {
        private val byExt = entries.filter { it != UNKNOWN }.associateBy { it.extension } +
            mapOf("jpeg" to JPEG, "text" to TXT, "md" to TXT)

        fun fromName(name: String?): DocFormat {
            val ext = name?.substringAfterLast('.', "")?.lowercase().orEmpty()
            return byExt[ext] ?: UNKNOWN
        }

        fun fromMime(mime: String?): DocFormat =
            entries.firstOrNull { it != UNKNOWN && it.mime.equals(mime, ignoreCase = true) } ?: UNKNOWN

        /**
         * Detects the real format from the first bytes, so a renamed or
         * mislabelled file is not fed to the wrong parser. Falls back to the
         * name/MIME when the signature is ambiguous (e.g. every OOXML file is a ZIP).
         */
        fun detect(name: String?, mime: String?, head: ByteArray): DocFormat {
            val byName = fromName(name).takeIf { it != UNKNOWN } ?: fromMime(mime)
            return when {
                head.startsWith(0x25, 0x50, 0x44, 0x46) -> PDF // %PDF
                head.startsWith(0x89, 0x50, 0x4E, 0x47) -> PNG
                head.startsWith(0xFF, 0xD8, 0xFF) -> JPEG
                head.startsWith(0xD0, 0xCF, 0x11, 0xE0) -> // OLE2 container: legacy Office
                    if (byName in setOf(DOC, XLS, PPT)) byName else UNKNOWN
                head.startsWith(0x50, 0x4B, 0x03, 0x04) -> // ZIP: OOXML / ODF
                    if (byName in setOf(DOCX, XLSX, PPTX, ODT, ODS, ODP)) byName else UNKNOWN
                head.startsWith(0x7B, 0x5C, 0x72, 0x74) -> RTF // {\rt
                // Plain text has no signature; only trust the name for text-like formats.
                else -> if (byName == TXT || byName == CSV) byName else UNKNOWN
            }
        }

        fun readHead(input: InputStream, size: Int = 8): ByteArray {
            val buf = ByteArray(size)
            var n = 0
            while (n < size) {
                val r = input.read(buf, n, size - n)
                if (r < 0) break
                n += r
            }
            return buf.copyOf(n)
        }

        private fun ByteArray.startsWith(vararg b: Int): Boolean =
            size >= b.size && b.indices.all { (this[it].toInt() and 0xFF) == b[it] }
    }
}
