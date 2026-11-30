/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.ui.preview.pdf

import android.accounts.AuthenticatorException
import android.accounts.OperationCanceledException
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.client.account.User
import com.owncloud.android.datamodel.OCFile
import com.owncloud.android.lib.common.OwnCloudClientManagerFactory
import com.owncloud.android.lib.common.utils.Log_OC
import com.owncloud.android.lib.resources.files.DownloadFileRemoteOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Opens a PDF that is not on the device from [PdfReadingCache], downloading it there first when the cache has no copy of
 * its current version. The file stays "not downloaded": nothing is written to the app's storage folder or its database.
 */
internal class PdfReadingCopyViewModel(application: Application) : AndroidViewModel(application) {
    sealed interface State {
        /** Looking for a cached copy; no progress is shown, so opening a cached copy doesn't flash a progress bar. */
        data object Opening : State

        /** [percent] is null while the size is unknown. */
        data class Downloading(val percent: Int?) : State

        data class Ready(val path: String) : State

        data object Failed : State
    }

    private val cache = PdfReadingCache.inCache(application)
    private val _state = MutableStateFlow<State>(State.Opening)
    val state: StateFlow<State> = _state.asStateFlow()

    private var started = false
    private val cleared = AtomicBoolean(false)

    @Volatile
    private var operation: DownloadFileRemoteOperation? = null

    fun load(user: User, file: OCFile) {
        if (started) return
        started = true
        viewModelScope.launch {
            // The transfer cannot be interrupted, so this always returns and cleans up, even after onCleared.
            val path = withContext(Dispatchers.IO) { cache.get(keyOf(user, file))?.path ?: download(user, file) }
            _state.value = path?.let(State::Ready) ?: State.Failed
        }
    }

    private fun download(user: User, file: OCFile): String? {
        val dir = cache.stage()
        _state.value = State.Downloading(null)
        try {
            val transfer = DownloadFileRemoteOperation(file.remotePath, dir.absolutePath, file.fileLength)
            transfer.addProgressListener { _, transferred, total, _ ->
                val percent = if (total > 0) (transferred * PERCENT / total).toInt() else null
                if ((_state.value as? State.Downloading)?.percent != percent) _state.value = State.Downloading(percent)
            }
            operation = transfer
            if (cleared.get()) return null

            val client = OwnCloudClientManagerFactory.getDefaultSingleton()
                .getNextcloudClientFor(user.toOwnCloudAccount(), getApplication())
            val result = transfer.execute(client)
            val copy = File(dir.path + file.remotePath).takeIf { result.isSuccess && it.isFile }
            if (copy != null) return cache.put(keyOf(user, file), copy)?.path
            if (!cleared.get()) Log_OC.e(TAG, "Download of ${file.remotePath} for reading failed: ${result.logMessage}")
        } catch (e: IOException) {
            Log_OC.e(TAG, "No client to download ${file.remotePath} for reading", e)
        } catch (e: AuthenticatorException) {
            Log_OC.e(TAG, "No client to download ${file.remotePath} for reading", e)
        } catch (e: OperationCanceledException) {
            Log_OC.e(TAG, "No client to download ${file.remotePath} for reading", e)
        } finally {
            cache.discard(dir)
        }
        return null
    }

    /** The file's ID survives renames and moves; its server ETag, date and size change with its content. */
    private fun keyOf(user: User, file: OCFile) = PdfReadingCache.Key(
        file = "${user.accountName}\n${file.remoteId ?: file.remotePath}",
        version = "${file.etagOnServer}\n${file.modificationTimestamp}\n${file.fileLength}"
    )

    override fun onCleared() {
        cleared.set(true)
        operation?.cancel()
    }

    private companion object {
        const val PERCENT = 100
        val TAG: String = PdfReadingCopyViewModel::class.java.simpleName
    }
}
