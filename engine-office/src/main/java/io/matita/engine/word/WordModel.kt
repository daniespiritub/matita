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

/** How a list item is marked: a bullet, or a number in one of the usual styles. */
enum class ListKind { BULLET, DECIMAL, LOWER_LETTER, UPPER_LETTER, LOWER_ROMAN, UPPER_ROMAN }

/** A paragraph style of the document, as the style menu shows it. */
data class StyleInfo(val id: String, val name: String, val headingLevel: Int, val sizePt: Float?, val bold: Boolean, val italic: Boolean,
    /** Text colour the style gives (0xRRGGBB), space before and after its paragraphs (points). */
    val color: Int? = null, val spaceBeforePt: Float? = null, val spaceAfterPt: Float? = null)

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
    /** Bullet or numbering style of the list item (null: bullet when [isList]). */
    val listKind: ListKind? = null,
    /** List level, 0 = outermost. */
    val listLevel: Int = 0,
    /**
     * Which list the item belongs to: the document's numbering id (positive), a list made
     * in the editor (negative, one number per list), or 0 when not known.
     */
    val listId: Int = 0,
    /** The number's pattern in the file, e.g. "%1." or "%1)"; null = "%1.". */
    val listText: String? = null,
    /** Left indent of a non-list paragraph, in twentieths of a point (720 = 1.27 cm); null = from the style. */
    val indentTwips: Int? = null,
    /** Line spacing as a multiple of single (1.0, 1.15, 1.5, 2.0); null = from the style. */
    val lineSpacing: Float? = null,
    /** Font size the paragraph's style gives its text (shown when a run has no size of its own). */
    val styleSizePt: Float? = null,
    /** Shown, not written back: the colour the paragraph style gives its text (0xRRGGBB), and the space before/after the paragraph (points). */
    val styleColor: Int? = null, val spaceBeforePt: Float? = null, val spaceAfterPt: Float? = null,
    /** True when the paragraph holds content the text editor cannot show (images, fields, links). */
    val hasObjects: Boolean = false,
    /**
     * Which pictures the paragraph keeps, in order: one [WordSession.pictureId] per
     * U+FFFC. Lets a save remove exactly the picture the user deleted. null = unknown
     * (then the last pictures are removed).
     */
    val pictureIds: List<Long>? = null,
    /** Shown, not written back (the file keeps them): comment anchors and tracked changes in this paragraph. */
    val marks: List<TextMark> = emptyList(),
) {
    val text: String get() = runs.joinToString("") { it.text }
}

sealed interface WordBlock {
    /** Consecutive paragraphs, edited together as one flowing text area. */
    data class Text(val paragraphs: List<WordParagraph>) : WordBlock

    /**
     * A table; each cell is edited as plain text (cell formatting is preserved).
     * [rowOrigins] / [colOrigins] say where each row / column came from in the file (-1 = added
     * in the editor), so rows and columns can be added or removed anywhere; null = unchanged
     * layout. [merged] tables (joined cells) only take row changes.
     */
    data class Table(
        val sourceIndex: Int, val cells: List<List<String>>,
        val rowOrigins: List<Int>? = null, val colOrigins: List<Int>? = null,
        val deleted: Boolean = false, val merged: Boolean = false,
    ) : WordBlock

    /** Body content kept untouched but not editable here (e.g. content controls). */
    data class Opaque(
        val sourceIndex: Int, val description: String, val text: String = "", val isToc: Boolean = false,
        /** For an index: its own title and its entries as the file keeps them. */
        val tocTitle: String? = null, val tocEntries: List<TocEntry> = emptyList(),
    ) : WordBlock

    /** One line of an index: heading level (1…), its text and, when the file has it, the page. */
    data class TocEntry(val level: Int, val text: String, val page: String?)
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
    /** Every paragraph style of the document, for the style menu. */
    val styleInfo: List<StyleInfo> = emptyList(),
    /** Page margins in twentieths of a point: top, right, bottom, left (null = unknown). */
    val margins: IntArray? = null,
    /** Page width and height in twentieths of a point (null = unknown, A4 is used). */
    val pageSize: IntArray? = null,
    /** Pictures added in the editor (not in the file yet), by [WordSession.pictureId]. */
    val newPictures: Map<Long, NewPicture> = emptyMap(),
    /** Text columns of the page (1 = none), and the space between them in twentieths of a point. */
    val columns: Int = 1,
    val columnGapTwips: Int = 720,
)

/** A picture added in the editor: the image file and its size on the page, in points. */
class NewPicture(val bytes: ByteArray, val png: Boolean, val widthPt: Double, val heightPt: Double)

/** Where a comment or a tracked change sits in a paragraph's text ([start] until [end]; a deletion has no length). */
data class TextMark(val kind: Kind, val id: String, val start: Int, val end: Int) {
    enum class Kind { COMMENT, INSERT, DELETE }
}

/** A comment of the document: who wrote it and when (epoch ms, or null), what it says and the text it is about. */
data class WordComment(val id: String, val author: String, val date: Long?, val text: String, val quote: String)

/** A tracked change (Word's «Track changes»): text added or deleted, by whom and when. */
data class WordRevision(val id: String, val insert: Boolean, val author: String, val date: Long?, val text: String)

/** Something that could not be kept exactly, reported to the user after saving. */
data class SaveWarning(val code: String, val count: Int)
