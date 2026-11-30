/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.preview.pdf

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PdfReadingCopiesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun File.withCopy(): File = also {
        File(it, "Books/Doc.pdf").apply { parentFile!!.mkdirs() }.writeText("pdf")
    }

    @Test
    fun acquireDeletesCopiesLeftByEarlierProcessesButKeepsOpenReaders() {
        val root = temp.newFolder("pdf-reading")
        val leftOver = File(root, "left-over").withCopy()
        val copies = PdfReadingCopies(root)

        val open = copies.acquire().withCopy()
        assertFalse(leftOver.exists())

        copies.acquire()
        assertTrue(File(open, "Books/Doc.pdf").isFile)
    }

    @Test
    fun releaseDeletesTheCopy() {
        val copies = PdfReadingCopies(temp.newFolder("pdf-reading"))
        val dir = copies.acquire().withCopy()

        copies.release(dir)

        assertFalse(dir.exists())
    }
}
