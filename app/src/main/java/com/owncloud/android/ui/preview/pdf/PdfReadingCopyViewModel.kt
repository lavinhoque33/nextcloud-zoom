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
 * Downloads a PDF that is not on the device into a temporary copy for the reader, and deletes the copy once the reader
 * is gone. The file stays "not downloaded": nothing is written to the app's storage folder or its database.
 */
internal class PdfReadingCopyViewModel(application: Application) : AndroidViewModel(application) {
    sealed interface State {
        /** [percent] is null while the size is unknown. */
        data class Downloading(val percent: Int?) : State

        data class Ready(val path: String) : State

        data object Failed : State
    }

    private val copies = PdfReadingCopies.inCache(application)
    private val _state = MutableStateFlow<State>(State.Downloading(null))
    val state: StateFlow<State> = _state.asStateFlow()

    private var started = false
    private val cleared = AtomicBoolean(false)

    @Volatile
    private var copyDir: File? = null

    @Volatile
    private var operation: DownloadFileRemoteOperation? = null

    fun load(user: User, file: OCFile) {
        if (started) return
        started = true
        viewModelScope.launch {
            // The transfer cannot be interrupted, so this always returns and cleans up, even after onCleared.
            val path = withContext(Dispatchers.IO) { download(user, file) }
            _state.value = path?.let(State::Ready) ?: State.Failed
        }
    }

    private fun download(user: User, file: OCFile): String? {
        val dir = copies.acquire().also { copyDir = it }
        var copy: File? = null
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
            copy = File(dir.path + file.remotePath).takeIf { result.isSuccess && it.isFile }
            if (copy == null && !cleared.get()) {
                Log_OC.e(TAG, "Download of ${file.remotePath} for reading failed: ${result.logMessage}")
            }
        } catch (e: IOException) {
            Log_OC.e(TAG, "No client to download ${file.remotePath} for reading", e)
        } catch (e: AuthenticatorException) {
            Log_OC.e(TAG, "No client to download ${file.remotePath} for reading", e)
        } catch (e: OperationCanceledException) {
            Log_OC.e(TAG, "No client to download ${file.remotePath} for reading", e)
        } finally {
            if (copy == null || cleared.get()) copies.release(dir)
        }
        return copy?.path
    }

    override fun onCleared() {
        cleared.set(true)
        operation?.cancel()
        copyDir?.let(copies::release)
    }

    private companion object {
        const val PERCENT = 100
        val TAG: String = PdfReadingCopyViewModel::class.java.simpleName
    }
}
