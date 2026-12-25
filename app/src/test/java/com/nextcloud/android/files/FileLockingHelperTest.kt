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
import org.junit.Assert
import org.junit.Test

class FileLockingHelperTest {

    @Test
    fun fileNotLocked_cannotUnlock() {
        val file = OCFile("/foo.md").apply {
            isLocked = false
            lockOwnerId = USER_NAME
            lockType = FileLockType.MANUAL
        }
        Assert.assertFalse(FileLockingHelper.canUserUnlockFile(USER_NAME, file))
    }

    @Test
    fun ownerNotUser_cannotUnlock() {
        val file = OCFile("/foo.md").apply {
            isLocked = true
            lockOwnerId = "bloop"
            lockType = FileLockType.MANUAL
        }
        Assert.assertFalse(FileLockingHelper.canUserUnlockFile(USER_NAME, file))
    }

    @Test
    fun typeNotManual_cannotUnlock() {
        val file = OCFile("/foo.md").apply {
            isLocked = true
            lockOwnerId = USER_NAME
            lockType = FileLockType.COLLABORATIVE
        }
        Assert.assertFalse(FileLockingHelper.canUserUnlockFile(USER_NAME, file))
    }

    @Test
    fun canUnlock() {
        val file = OCFile("/foo.md").apply {
            isLocked = true
            lockOwnerId = USER_NAME
            lockType = FileLockType.MANUAL
        }
        Assert.assertTrue(FileLockingHelper.canUserUnlockFile(USER_NAME, file))
    }

    @Test
    fun ownTokenLock_canUnlockByForce() {
        val file = lockedFile(FileLockType.TOKEN, lockHolder = USER_NAME, fileOwner = OTHER_USER)
        Assert.assertTrue(FileLockingHelper.canUserUnlockFile(USER_NAME, file))
        Assert.assertTrue(FileLockingHelper.isForcedUnlock(USER_NAME, file))
    }

    @Test
    fun ownFileLockedByOthers_canUnlockByForce() {
        listOf(
            lockedFile(FileLockType.COLLABORATIVE, lockHolder = "text", fileOwner = USER_NAME),
            lockedFile(FileLockType.MANUAL, lockHolder = OTHER_USER, fileOwner = USER_NAME),
            lockedFile(FileLockType.TOKEN, lockHolder = OTHER_USER, fileOwner = USER_NAME)
        ).forEach { file ->
            Assert.assertTrue("${file.lockType}", FileLockingHelper.canUserUnlockFile(USER_NAME, file))
            Assert.assertTrue("${file.lockType}", FileLockingHelper.isForcedUnlock(USER_NAME, file))
        }
    }

    @Test
    fun otherUsersFileLockedByOthers_cannotUnlock() {
        FileLockType.entries.forEach { type ->
            val file = lockedFile(type, lockHolder = OTHER_USER, fileOwner = OTHER_USER)
            Assert.assertFalse("$type", FileLockingHelper.canUserUnlockFile(USER_NAME, file))
        }
    }

    @Test
    fun appNamedLikeUser_cannotUnlockOtherUsersFile() {
        val file = lockedFile(FileLockType.COLLABORATIVE, lockHolder = USER_NAME, fileOwner = OTHER_USER)
        Assert.assertFalse(FileLockingHelper.canUserUnlockFile(USER_NAME, file))
    }

    @Test
    fun ownManualLock_isNotForced() {
        val file = lockedFile(FileLockType.MANUAL, lockHolder = USER_NAME, fileOwner = USER_NAME)
        Assert.assertFalse(FileLockingHelper.isForcedUnlock(USER_NAME, file))
    }

    private fun lockedFile(type: FileLockType, lockHolder: String, fileOwner: String) = OCFile("/foo.md").apply {
        isLocked = true
        lockType = type
        lockOwnerId = lockHolder
        ownerId = fileOwner
    }

    companion object {
        private const val USER_NAME = "user"
        private const val OTHER_USER = "bloop"
    }
}
