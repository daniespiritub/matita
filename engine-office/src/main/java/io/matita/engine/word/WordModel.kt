// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.word

/** Direct character formatting the editor can show and change. */
data class RunStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    /** Font size in points, or null when inherited from the paragraph style. */
    val sizePt: Float? = null,
    /** 0xRRGGBB, or null when inherited. */
    val color: Int? = null,
    val font: String? = null,
    /** 0xRRGGBB highlight / shading, or null. */
    val highlight: Int? = null,
    /** Raised (superscript) or lowered (subscript) text, as in 1st or H₂O. */
    val vertAlign: VertAlign = VertAlign.BASELINE,
    /** Web address (or "#bookmark") the text links to, or null. */
    val link: String? = null,
)

enum class VertAlign { BASELINE, SUPER, SUB }

data class TextRun(val text: String, val style: RunStyle = RunStyle())

enum class Align { START, CENTER, END, JUSTIFY }

/**
 * One paragraph as the editor sees it.
 * [sourceIndex] identifies the original paragraph (-1 for paragraphs created
 * in the editor); it lets the engine keep untouched paragraphs byte-identical.
 */
data class WordParagraph(
    val sourceIndex: Int,
    val runs: List<TextRun>,
    val align: Align = Align.START,
    val styleId: String? = null,
    /** 1–9 for headings resolved from the paragraph style, 0 otherwise. */
    val headingLevel: Int = 0,
    val isList: Boolean = false,
    /** True when the paragraph holds content the text editor cannot show (images, fields, links). */
    val hasObjects: Boolean = false,
    /**
     * Which pictures the paragraph keeps, in order: one [WordSession.pictureId] per
     * U+FFFC. Lets a save remove exactly the picture the user deleted. null = unknown
     * (then the last pictures are removed).
     */
    val pictureIds: List<Long>? = null,
) {
    val text: String get() = runs.joinToString("") { it.text }
}

sealed interface WordBlock {
    /** Consecutive paragraphs, edited together as one flowing text area. */
    data class Text(val paragraphs: List<WordParagraph>) : WordBlock

    /** A table; each cell is edited as plain text (cell formatting is preserved). */
    data class Table(val sourceIndex: Int, val cells: List<List<String>>) : WordBlock

    /** Body content kept untouched but not editable here (e.g. content controls). */
    data class Opaque(val sourceIndex: Int, val description: String) : WordBlock
}

data class WordContent(
    val blocks: List<WordBlock>,
    val header: String,
    val footer: String,
    val hasPageNumbers: Boolean,
    /** Styles the user can apply, as (styleId, display name). */
    val paragraphStyles: List<Pair<String, String>>,
    /**
     * Pictures shown inline, by paragraph sourceIndex, in order. In the text each
     * picture is the object character U+FFFC ([WordSession.PICTURE]).
     */
    val pictures: Map<Int, List<ByteArray>> = emptyMap(),
    /** Pictures added in the editor (not in the file yet), by [WordSession.pictureId]. */
    val newPictures: Map<Long, NewPicture> = emptyMap(),
)

/** A picture added in the editor: the image file and its size on the page, in points. */
class NewPicture(val bytes: ByteArray, val png: Boolean, val widthPt: Double, val heightPt: Double)

/** Something that could not be kept exactly, reported to the user after saving. */
data class SaveWarning(val code: String, val count: Int)
