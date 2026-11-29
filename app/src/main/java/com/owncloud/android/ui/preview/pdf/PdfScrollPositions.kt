/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.preview.pdf

/**
 * Scroll geometry of the PDF page list, built from the height of every row (page plus its margins), so a scroll
 * offset can be mapped to a page and back without laying out the pages.
 */
internal class PdfScrollPositions(rowHeights: IntArray) {
    val pageCount = rowHeights.size

    /** `rowTops[i]` is the content offset of row `i`; the last entry is the content height. */
    private val rowTops = LongArray(pageCount + 1).also { tops ->
        rowHeights.forEachIndexed { index, height -> tops[index + 1] = tops[index] + height }
    }

    val contentHeight: Long
        get() = rowTops[pageCount]

    fun rowTop(page: Int): Long = rowTops[page]

    fun maxScroll(viewportHeight: Int): Long = (contentHeight - viewportHeight).coerceAtLeast(0)

    /** Page whose row contains the content offset [offset]; offsets outside the content clamp to the ends. */
    fun pageAt(offset: Long): Int {
        if (pageCount == 0) return 0
        var low = 0
        var high = pageCount - 1
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            if (rowTops[middle] <= offset) low = middle else high = middle - 1
        }
        return low
    }

    /**
     * Page to report for a viewport scrolled to [offset]. The probe line slides from the viewport's top at the
     * document start to its bottom at the end, so the first and last pages are reported even when several short
     * pages fit on screen.
     */
    fun currentPage(offset: Long, viewportHeight: Int): Int {
        val maxScroll = maxScroll(viewportHeight)
        if (maxScroll == 0L) return 0
        val clamped = offset.coerceIn(0, maxScroll)
        val probe = clamped + viewportHeight * clamped / maxScroll
        return pageAt(probe.coerceAtMost(contentHeight - 1))
    }
}
