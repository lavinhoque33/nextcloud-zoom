/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.preview.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

@Suppress("MagicNumber")
class PdfScrollPositionsTest {
    @Test
    fun pageAtMapsRowBoundariesToTheRowStartingThere() {
        val positions = PdfScrollPositions(intArrayOf(100, 200, 300))

        assertEquals(0, positions.pageAt(-5))
        assertEquals(0, positions.pageAt(99))
        assertEquals(1, positions.pageAt(100))
        assertEquals(1, positions.pageAt(299))
        assertEquals(2, positions.pageAt(300))
        assertEquals(2, positions.pageAt(10_000))
    }

    @Test
    fun shortPagesStillReportFirstAndLastPageAtTheEnds() {
        // Ten landscape pages, three of which fit in the viewport at once.
        val positions = PdfScrollPositions(IntArray(10) { 300 })
        val viewport = 1000

        assertEquals(0, positions.currentPage(0, viewport))
        assertEquals(9, positions.currentPage(positions.maxScroll(viewport), viewport))
    }

    @Test
    fun currentPageFollowsTheScrollInTheMiddle() {
        val positions = PdfScrollPositions(IntArray(10) { 1000 })
        val viewport = 1000

        // Halfway (offset 4500 of 9000) the probe sits mid-viewport, at content offset 5000.
        assertEquals(5, positions.currentPage(4500, viewport))
    }

    @Test
    fun documentShorterThanTheViewportHasNoScrollRange() {
        val positions = PdfScrollPositions(intArrayOf(300, 300))

        assertEquals(0L, positions.maxScroll(1000))
        assertEquals(0, positions.currentPage(0, 1000))
    }
}
