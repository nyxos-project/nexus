package io.github.design_nexus.nexus.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationAndPlaybackTest {
    @Test fun seekClampingBounds() {
        fun clampSeek(absMs: Long, dur: Long): Long =
            if (dur > 1_000L) absMs.coerceIn(0L, dur - 1_000L) else absMs.coerceAtLeast(0L)

        assertEquals(0L, clampSeek(-5_000L, 120_000L))
        assertEquals(119_000L, clampSeek(200_000L, 120_000L))
        assertEquals(45_000L, clampSeek(45_000L, 120_000L))
        assertEquals(500L, clampSeek(500L, 0L))
    }

    @Test fun gridPartialLastRowTarget() {
        fun nextDownIndex(pos: Int, cols: Int, last: Int): Int? {
            if (last < 0) return null
            val myRow = pos / cols
            val lastRow = last / cols
            if (myRow >= lastRow) return null
            return if (pos + cols > last) last else pos + cols
        }

        // 8 items in 6 columns: row 0 = 0..5, row 1 = 6..7
        assertEquals(6, nextDownIndex(0, 6, 7))
        assertEquals(7, nextDownIndex(1, 6, 7))
        assertEquals(7, nextDownIndex(4, 6, 7)) // above empty slot -> clamps to last item (7)
        assertEquals(null, nextDownIndex(6, 6, 7)) // already on last row
        assertEquals(null, nextDownIndex(7, 6, 7))
    }

    @Test fun horizontalRowAndGridEdgeClamping() {
        fun stepRow(pos: Int, delta: Int, count: Int): Int {
            val next = pos + delta
            return if (next in 0 until count) next else pos
        }

        assertEquals(0, stepRow(0, -1, 10))
        assertEquals(1, stepRow(0, 1, 10))
        assertEquals(9, stepRow(9, 1, 10))
        assertEquals(8, stepRow(9, -1, 10))

        fun stepGridHorizontal(pos: Int, delta: Int, cols: Int, count: Int): Int {
            if (pos < 0 || pos >= count) return pos
            if (delta < 0) return if (pos % cols == 0) pos else pos - 1
            return if (pos % cols == cols - 1 || pos >= count - 1) pos else pos + 1
        }

        // 7-col grid, 10 items: row 0 = 0..6, row 1 = 7..9
        assertEquals(0, stepGridHorizontal(0, -1, 7, 10))
        assertEquals(6, stepGridHorizontal(6, 1, 7, 10)) // stops at col 6 edge
        assertEquals(7, stepGridHorizontal(7, -1, 7, 10)) // stops at col 0 edge on row 1
        assertEquals(9, stepGridHorizontal(9, 1, 7, 10)) // stops at last item
        assertEquals(8, stepGridHorizontal(7, 1, 7, 10))
    }
}
