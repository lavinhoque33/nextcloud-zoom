/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.operations

import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshThumbnailsRequestTest {
    private fun ocs(data: String) = """{"ocs":{"meta":{"status":"ok"},"data":$data}}"""

    @Test
    fun `reads the number of refreshed files`() {
        assertEquals(
            ThumbnailRefreshOutcome.Refreshed(24),
            RefreshThumbnailsRequest.parse(200, ocs("""{"files":24,"previews":52}"""))
        )
    }

    @Test
    fun `tells a missing folder from a server without the app`() {
        assertEquals(
            ThumbnailRefreshOutcome.NotFound,
            RefreshThumbnailsRequest.parse(404, ocs("""{"error":"not-found"}"""))
        )
        assertEquals(ThumbnailRefreshOutcome.Unsupported, RefreshThumbnailsRequest.parse(404, ocs("[]")))
        assertEquals(ThumbnailRefreshOutcome.Unsupported, RefreshThumbnailsRequest.parse(404, "<html>Not found</html>"))
    }

    @Test
    fun `reports a running scan and other failures`() {
        assertEquals(ThumbnailRefreshOutcome.Busy, RefreshThumbnailsRequest.parse(423, ocs("""{"error":"busy"}""")))
        assertEquals(ThumbnailRefreshOutcome.Failed, RefreshThumbnailsRequest.parse(500, null))
        assertEquals(ThumbnailRefreshOutcome.Failed, RefreshThumbnailsRequest.parse(200, "<html>Login</html>"))
    }
}
