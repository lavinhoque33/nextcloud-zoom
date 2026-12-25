/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Iram Tazim Hoque <14330893+lavinhoque33@users.noreply.github.com>
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.android.files

import android.accounts.AccountManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.nextcloud.android.files.FileLockingHelper.copyLockFrom
import com.nextcloud.android.lib.resources.files.ToggleFileLockRemoteOperation
import com.nextcloud.utils.SnackbarUtil
import com.owncloud.android.R
import com.owncloud.android.datamodel.OCFile
import com.owncloud.android.lib.common.accounts.AccountUtils
import com.owncloud.android.lib.common.operations.RemoteOperationResult.ResultCode
import com.owncloud.android.lib.common.utils.Log_OC
import com.owncloud.android.lib.resources.files.ReadFileRemoteOperation
import com.owncloud.android.lib.resources.files.model.FileLockType
import com.owncloud.android.lib.resources.files.model.RemoteFile
import com.owncloud.android.ui.activity.FileActivity
import com.owncloud.android.ui.activity.FileDisplayActivity
import com.owncloud.android.ui.dialog.ConfirmationDialogFragment
import com.owncloud.android.utils.FileStorageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Locks and unlocks a file from any screen, asking first when the lock isn't the user's own manual one.
 */
class FileLockToggle(private val activity: FileActivity) {

    fun toggle(file: OCFile, shouldBeLocked: Boolean) {
        if (file.isLocked == shouldBeLocked) return

        if (!shouldBeLocked && FileLockingHelper.isForcedUnlock(getUserId(), file)) {
            confirmForcedUnlock(file)
        } else {
            launchToggle(file, shouldBeLocked)
        }
    }

    private fun getUserId(): String? = activity.user.orElse(null)?.let { user ->
        AccountManager.get(activity).getUserData(user.toPlatformAccount(), AccountUtils.Constants.KEY_USER_ID)
    }

    private fun confirmForcedUnlock(file: OCFile) {
        val lockedBy = if (file.lockType == FileLockType.COLLABORATIVE) R.string.locked_by_app else R.string.locked_by
        val holder = file.lockOwnerDisplayName ?: file.lockOwnerId.orEmpty()

        ConfirmationDialogFragment.newInstance(
            R.string.force_unlock_dialog_description,
            arrayOf(activity.getString(lockedBy, holder)),
            R.string.force_unlock_dialog_title,
            R.drawable.ic_lock_open_white,
            R.string.force_unlock_file,
            R.string.common_cancel,
            NO_NEUTRAL_BUTTON
        ).apply {
            setOnConfirmationListener(object : ConfirmationDialogFragment.ConfirmationDialogFragmentListener {
                override fun onConfirmation(callerTag: String?) = launchToggle(file, shouldBeLocked = false)
                override fun onNeutral(callerTag: String?) = Unit
                override fun onCancel(callerTag: String?) = Unit
            })
        }.show(activity.supportFragmentManager, ConfirmationDialogFragment.FTAG_CONFIRMATION)
    }

    private fun launchToggle(file: OCFile, shouldBeLocked: Boolean) {
        activity.lifecycleScope.launch {
            val code = requestToggle(file, shouldBeLocked)
            if (code != ResultCode.OK) {
                Log_OC.e(TAG, "Cannot toggle lock for ${file.remotePath}: $code")
                val isRefused = !shouldBeLocked && code == ResultCode.LOCKED
                SnackbarUtil.show(activity, if (isRefused) R.string.error_unlock_refused else R.string.error_file_lock)
                return@launch
            }

            // A fresh OCFile has no lock. After locking, the server knows who holds the lock and until when.
            val lockSource = if (shouldBeLocked) readFromServer(file) else OCFile(file.remotePath)
            if (lockSource != null) {
                file.copyLockFrom(lockSource)
                saveLock(file)
            }

            if (!shouldBeLocked) {
                SnackbarUtil.show(activity, R.string.file_unlocked)
            }
            refreshVisibleList()
        }
    }

    private suspend fun requestToggle(file: OCFile, shouldBeLocked: Boolean): ResultCode {
        val client = activity.clientRepository.getNextcloudClient() ?: return ResultCode.ACCOUNT_NOT_FOUND
        val result = withContext(Dispatchers.IO) {
            ToggleFileLockRemoteOperation(shouldBeLocked, file.remotePath).execute(client)
        }
        return if (result.isSuccess) ResultCode.OK else result.code
    }

    private suspend fun readFromServer(file: OCFile): OCFile? {
        val client = activity.clientRepository.getOwncloudClient() ?: return null
        val result = withContext(Dispatchers.IO) { ReadFileRemoteOperation(file.remotePath).execute(client) }
        return if (result.isSuccess) FileStorageUtils.fillOCFile(result.data[0] as RemoteFile) else null
    }

    private suspend fun saveLock(file: OCFile) = withContext(Dispatchers.IO) {
        val storedFile = activity.storageManager.getFileById(file.fileId) ?: return@withContext
        storedFile.copyLockFrom(file)
        activity.storageManager.saveFile(storedFile)
    }

    /** A list that isn't on screen reads the stored file when it is shown again. */
    private fun refreshVisibleList() {
        (activity as? FileDisplayActivity)?.topFileListFragment
            ?.takeIf { it.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
            ?.onRefresh()
    }

    companion object {
        private val TAG = FileLockToggle::class.java.simpleName
        private const val NO_NEUTRAL_BUTTON = -1
    }
}
