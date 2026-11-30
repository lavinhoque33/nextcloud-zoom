/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.preview.pdf

import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Copies of PDFs that were read without being downloaded, kept in the app's cache so reopening them needs no download.
 * Each file keeps only its latest version, and the cache is trimmed to [maxBytes] by deleting the copies read longest
 * ago. Android may also clear it when storage runs low.
 */
internal class PdfReadingCache(private val root: File, private val maxBytes: Long = MAX_BYTES) {
    /**
     * A version of a file: [file] identifies it across renames and moves, [version] changes when its content does.
     */
    data class Key(val file: String, val version: String)

    /** The cached copy of this version of the file, or null. Marks it as read now. */
    fun get(key: Key): File? = copyOf(key).takeIf { it.isFile }?.also { it.setLastModified(System.currentTimeMillis()) }

    /** A new directory to download into. Deletes the directories left by downloads whose process was killed. */
    fun stage(): File {
        val staging = File(root, STAGING)
        staging.listFiles()?.filterNot { it.absolutePath in inProgress }?.forEach { it.deleteRecursively() }
        return File(staging, UUID.randomUUID().toString()).also { inProgress.add(it.absolutePath) }
    }

    fun discard(stagingDir: File) {
        stagingDir.deleteRecursively()
        inProgress.remove(stagingDir.absolutePath)
    }

    /**
     * Moves a downloaded copy into the cache, deletes the older versions of the file and trims the cache. Returns the
     * cached copy, or null when the move failed.
     */
    fun put(key: Key, download: File): File? {
        val copy = copyOf(key)
        val dir = copy.parentFile ?: return null
        if (!dir.isDirectory && !dir.mkdirs()) return null
        if (!download.renameTo(copy)) return null
        copy.setLastModified(System.currentTimeMillis())
        dir.listFiles()?.filter { it.path != copy.path }?.forEach { it.delete() }
        trim(keep = copy)
        return copy
    }

    /**
     * Deletes the copies read longest ago until the cache fits [maxBytes]; [keep] stays even when it alone is larger.
     * Directories where copies belong, such as those left by 35.1.0-zoom.11, are deleted too.
     */
    private fun trim(keep: File) {
        val (files, strays) = root.listFiles()
            .orEmpty()
            .filter { it.name != STAGING }
            .flatMap { it.listFiles().orEmpty().asList() }
            .partition { it.isFile }
        strays.forEach {
            it.deleteRecursively()
            it.parentFile?.delete()
        }
        val copies = files.map { it to it.lastModified() }.sortedBy { it.second }.map { it.first }
        var total = copies.sumOf { it.length() }
        for (copy in copies) {
            if (total <= maxBytes) break
            if (copy.path == keep.path) continue
            total -= copy.length()
            copy.delete()
            copy.parentFile?.delete()
        }
    }

    private fun copyOf(key: Key) = File(root, "${sha256(key.file)}/${sha256(key.version).take(VERSION_CHARS)}.pdf")

    companion object {
        private const val DIRECTORY = "pdf-reading"
        private const val STAGING = ".downloading"
        private const val MAX_BYTES = 1024L * 1024 * 1024
        private const val VERSION_CHARS = 16

        /** Staging directories of the downloads running in this process, shared by every instance. */
        private val inProgress: MutableSet<String> = ConcurrentHashMap.newKeySet()

        fun inCache(context: Context) = PdfReadingCache(File(context.cacheDir, DIRECTORY))

        private fun sha256(text: String) = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
