/*
 * Nextcloud - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.owncloud.android.operations

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nextcloud.utils.AppConstants.DEFAULT_CONNECTION_TIMEOUT_MS
import com.owncloud.android.lib.common.OwnCloudClient
import com.owncloud.android.lib.common.operations.RemoteOperation
import com.owncloud.android.lib.common.utils.Log_OC
import org.apache.commons.httpclient.HttpStatus
import org.apache.commons.httpclient.methods.PostMethod
import org.apache.commons.httpclient.methods.StringRequestEntity
import java.io.IOException

sealed interface ThumbnailRefreshOutcome {
    data class Refreshed(val files: Int) : ThumbnailRefreshOutcome

    /** Another scan of these files is running on the server. */
    data object Busy : ThumbnailRefreshOutcome

    data object NotFound : ThumbnailRefreshOutcome

    /** The server doesn't have the Preview Refresh app. */
    data object Unsupported : ThumbnailRefreshOutcome

    data object Failed : ThumbnailRefreshOutcome
}

/**
 * Asks the server's Preview Refresh app (`server/previewrefresh` in this repository) to rescan a folder and delete
 * every thumbnail in it and its subfolders, so the server makes them again from the current files.
 */
object RefreshThumbnailsRequest {
    private val TAG = RefreshThumbnailsRequest::class.java.simpleName
    private const val URL = "/ocs/v2.php/apps/previewrefresh/api/v1/refresh?format=json"

    // The server rescans the whole folder tree before it answers.
    private const val READ_TIMEOUT_MS = 5 * 60 * 1000
    private const val HTTP_LOCKED = 423

    fun execute(client: OwnCloudClient, remotePath: String): ThumbnailRefreshOutcome {
        val body = JsonObject().apply {
            addProperty("path", remotePath)
            addProperty("force", true)
        }
        val post = PostMethod(client.baseUri.toString() + URL).apply {
            addRequestHeader(RemoteOperation.OCS_API_HEADER, RemoteOperation.OCS_API_HEADER_VALUE)
            requestEntity = StringRequestEntity(body.toString(), "application/json", "UTF-8")
        }

        return try {
            val status = client.executeMethod(post, READ_TIMEOUT_MS, DEFAULT_CONNECTION_TIMEOUT_MS)
            parse(status, post.responseBodyAsString)
        } catch (e: IOException) {
            Log_OC.e(TAG, "Refreshing the thumbnails of $remotePath failed", e)
            ThumbnailRefreshOutcome.Failed
        } finally {
            post.releaseConnection()
        }
    }

    internal fun parse(status: Int, body: String?): ThumbnailRefreshOutcome {
        val data = runCatching {
            JsonParser.parseString(body).asJsonObject.getAsJsonObject("ocs").get("data").asJsonObject
        }.getOrNull()

        return when {
            status == HttpStatus.SC_OK && data?.has("files") == true ->
                ThumbnailRefreshOutcome.Refreshed(data.get("files").asInt)

            status == HTTP_LOCKED -> ThumbnailRefreshOutcome.Busy

            // The app answers a missing folder with an error code; without the app the route itself is missing.
            status == HttpStatus.SC_NOT_FOUND && data?.has("error") == true -> ThumbnailRefreshOutcome.NotFound

            status == HttpStatus.SC_NOT_FOUND -> ThumbnailRefreshOutcome.Unsupported

            else -> ThumbnailRefreshOutcome.Failed
        }
    }
}
