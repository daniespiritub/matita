// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 The Matita authors
package io.matita.engine.sheet

/**
 * Highlight rules people can add to a range. They are written as real conditional formatting,
 * so Excel, LibreOffice and Google Sheets show them the same way, and they follow the data.
 */
sealed interface Highlight {
    enum class Op { GREATER, LESS, BETWEEN, EQUAL }
    data class Compare(val op: Op, val a: Double, val b: Double? = null, val fill: Int, val textColor: Int? = null) : Highlight
    data class Contains(val text: String, val fill: Int, val textColor: Int? = null) : Highlight
    data class Duplicates(val fill: Int, val textColor: Int? = null) : Highlight
    data class Top(val n: Int, val bottom: Boolean, val fill: Int, val textColor: Int? = null) : Highlight
    /** Colour scale from the lowest value to the highest. */
    data class Scale(val low: Int, val high: Int) : Highlight
    /** Bars inside the cells, as long as their value. */
    data class Bars(val color: Int) : Highlight
}

/** What a cell accepts (Excel's data validation): written into the file, checked when typing. */
sealed interface CellRule {
    /** One of these values, chosen from a list. */
    data class OneOf(val items: List<String>) : CellRule
    /**
     * A number compared as Excel does: [op] is one of DataValidationConstraint.OperatorType
     * (BETWEEN, GREATER_OR_EQUAL…); [b] is the second bound for (NOT_)BETWEEN.
     */
    data class Number(val op: Int, val a: Double, val b: Double? = null, val whole: Boolean = false) : CellRule
}

enum class FileChartKind { BAR, LINE, PIE }

/** A chart stored in the file, with the values its cells hold now. */
data class SheetChart(
    val kind: FileChartKind,
    val title: String?,
    val categories: List<String>,
    val names: List<String>,
    val series: List<List<Double?>>,
)
