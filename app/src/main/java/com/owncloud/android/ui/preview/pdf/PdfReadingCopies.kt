/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.preview.pdf

import android.content.Context
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Temporary copies of PDFs that are read without being downloaded. Each open reader owns one directory under [root].
 * [acquire] deletes the directories no open reader owns, including those left behind when the app was killed.
 */
internal class PdfReadingCopies(private val root: File) {
    fun acquire(): File {
        root.listFiles()?.filterNot { it.absolutePath in inUse }?.forEach { it.deleteRecursively() }
        return File(root, UUID.randomUUID().toString()).also { inUse.add(it.absolutePath) }
    }

    fun release(dir: File) {
        dir.deleteRecursively()
        inUse.remove(dir.absolutePath)
    }

    companion object {
        private const val DIRECTORY = "pdf-reading"

        /** Directories of the readers open in this process, shared by every instance. */
        private val inUse: MutableSet<String> = ConcurrentHashMap.newKeySet()

        fun inCache(context: Context) = PdfReadingCopies(File(context.cacheDir, DIRECTORY))
    }
}
