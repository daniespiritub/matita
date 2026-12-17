package io.matita.app.ui.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PageRangeTest {
    @Test fun rangesAsPeopleWriteThem() {
        assertEquals(setOf(0, 1, 2, 6), parseRanges("1-3, 7", 10))
        assertEquals(setOf(7, 8, 9), parseRanges("8-", 10))
        assertEquals(setOf(0, 1), parseRanges("-2", 10))
        assertEquals(setOf(4, 5, 6, 7, 9), parseRanges("5 - 8; 10", 10))
        assertEquals(emptySet<Int>(), parseRanges("0, 11, abc", 10))
        assertEquals(setOf(8, 9), parseRanges("9-40", 10))
    }
}
