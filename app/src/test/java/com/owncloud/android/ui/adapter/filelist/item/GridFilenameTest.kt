/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.adapter.filelist.item

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GridFilenameTest {
    @Test
    fun `drops the pdf extension in any case`() {
        assertEquals("MikaylaTG-Some Low Level Dungeon", gridFilename("MikaylaTG-Some Low Level Dungeon.pdf", false))
        assertEquals("Scan", gridFilename("Scan.PDF", false))
    }

    @Test
    fun `keeps other extensions, folders and a bare pdf extension`() {
        assertEquals("cover.png", gridFilename("cover.png", false))
        assertEquals("Books.pdf", gridFilename("Books.pdf", true))
        assertEquals(".pdf", gridFilename(".pdf", false))
        assertEquals("notes.pdf.txt", gridFilename("notes.pdf.txt", false))
        assertNull(gridFilename(null, false))
    }

    @Test
    fun `adds break points after dashes, underscores and dots only`() {
        assertEquals("MikaylaTG-\u200BSome Low", withNameBreaks("MikaylaTG-Some Low"))
        assertEquals("a_\u200Bb.\u200Bpng", withNameBreaks("a_b.png"))
        assertEquals("Plain name", withNameBreaks("Plain name"))
        assertNull(withNameBreaks(null))
    }
}
