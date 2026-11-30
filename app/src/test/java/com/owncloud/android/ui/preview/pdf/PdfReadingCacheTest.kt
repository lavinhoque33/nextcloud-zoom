/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.preview.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PdfReadingCacheTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun PdfReadingCache.download(key: PdfReadingCache.Key, content: String): File {
        val dir = stage()
        val file = File(dir, "Books/Doc.pdf").apply { parentFile!!.mkdirs() }
        file.writeText(content)
        return put(key, file)!!.also { discard(dir) }
    }

    @Test
    fun aNewVersionReplacesTheCachedOne() {
        val cache = PdfReadingCache(temp.newFolder("pdf-reading"))
        val first = PdfReadingCache.Key("account\nfile-1", "etag-1")
        val second = first.copy(version = "etag-2")

        val old = cache.download(first, "old")
        assertEquals("old", cache.get(first)!!.readText())

        cache.download(second, "new")
        assertNull(cache.get(first))
        assertFalse(old.exists())
        assertEquals("new", cache.get(second)!!.readText())
    }

    @Test
    fun trimmingDeletesTheCopiesReadLongestAgo() {
        val cache = PdfReadingCache(temp.newFolder("pdf-reading"), maxBytes = 10)
        val readRecently = PdfReadingCache.Key("a", "1")
        val readLongAgo = PdfReadingCache.Key("b", "1")
        cache.download(readRecently, "aaaa").setLastModified(2_000_000)
        cache.download(readLongAgo, "bbbb").setLastModified(1_000_000)

        cache.download(PdfReadingCache.Key("c", "1"), "cccc")

        assertNull(cache.get(readLongAgo))
        assertNotNull(cache.get(readRecently))
    }

    @Test
    fun theCopyJustDownloadedStaysEvenWhenLargerThanTheLimit() {
        val cache = PdfReadingCache(temp.newFolder("pdf-reading"), maxBytes = 2)

        cache.download(PdfReadingCache.Key("a", "1"), "aaaa")

        assertNotNull(cache.get(PdfReadingCache.Key("a", "1")))
    }

    @Test
    fun stagingDeletesDownloadsLeftByEarlierProcessesButKeepsRunningOnes() {
        val root = temp.newFolder("pdf-reading")
        val leftOver = File(root, ".downloading/left-over").apply { mkdirs() }
        val cache = PdfReadingCache(root)

        val running = cache.stage().apply { mkdirs() }
        assertFalse(leftOver.exists())

        cache.stage()
        assertTrue(running.isDirectory)
    }
}
