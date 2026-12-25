/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2022 Álvaro Brey <alvaro@alvarobrey.com>
 * SPDX-FileCopyrightText: 2022 Nextcloud GmbH
 * SPDX-License-Identifier: AGPL-3.0-or-later OR GPL-2.0-only
 */
package com.nextcloud.android.files

import com.owncloud.android.datamodel.OCFile
import com.owncloud.android.lib.resources.files.model.FileLockType

object FileLockingHelper {
    /**
     * Checks whether the server lets the given `userId` unlock the [OCFile]: a file's owner may remove any lock,
     * everybody else only the locks they hold themselves.
     */
    @JvmStatic
    fun canUserUnlockFile(userId: String?, file: OCFile): Boolean {
        if (!file.isLocked || userId == null) {
            return false
        }
        val holdsLock = file.lockOwnerId == userId && file.lockType != FileLockType.COLLABORATIVE
        return holdsLock || file.ownerId == userId
    }

    /**
     * Whether unlocking the [OCFile] takes the lock away from an app, a device or another user, rather than
     * releasing the lock `userId` set by hand.
     */
    @JvmStatic
    fun isForcedUnlock(userId: String?, file: OCFile): Boolean =
        file.isLocked && (file.lockType != FileLockType.MANUAL || file.lockOwnerId != userId)

    fun OCFile.copyLockFrom(other: OCFile) {
        isLocked = other.isLocked
        lockType = other.lockType
        lockOwnerId = other.lockOwnerId
        lockOwnerDisplayName = other.lockOwnerDisplayName
        lockOwnerEditor = other.lockOwnerEditor
        lockTimestamp = other.lockTimestamp
        lockTimeout = other.lockTimeout
        lockToken = other.lockToken
    }
}
