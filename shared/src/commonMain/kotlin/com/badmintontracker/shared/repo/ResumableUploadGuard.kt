package com.badmintontracker.shared.repo

import io.github.jan.supabase.auth.exception.SessionRequiredException
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.statement.request
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.encodedPath
import io.ktor.http.isSuccess
import kotlinx.io.IOException

private const val RESUMABLE_UPLOADS = "/storage/v1/upload/resumable"

/**
 * supabase-kt's resumable uploads send their requests past the rest of its
 * storage client, and three things go wrong there.
 *
 * Without a valid token they go out with the public key, `requireValidSession`
 * or not. And a piece of the file that the server refuses is skipped: the next
 * one takes its place, the video ends up with a hole in it, and the upload still
 * reports that it is done. Both are thrown as a failed request here. The library
 * answers one of those the right way: it waits, asks the server how much it has
 * and goes on from there.
 *
 * That needs a refusal to be about the moment. A video the server already has is
 * refused for good, unless every piece says that it may be replaced. The library
 * says so only when it opens the upload, and every upload of this app may.
 */
internal fun resumableUploadGuard(anonKey: String) = createClientPlugin("ResumableUploadGuard") {
    onRequest { request, _ ->
        if (RESUMABLE_UPLOADS !in request.url.encodedPath) return@onRequest
        if (request.headers[HttpHeaders.Authorization] == "Bearer $anonKey") {
            throw SessionRequiredException(request.url.buildString())
        }
        request.headers["x-upsert"] = "true"
    }
    onResponse { response ->
        val sent = response.request
        if (sent.method == HttpMethod.Patch && RESUMABLE_UPLOADS in sent.url.encodedPath && !response.status.isSuccess()) {
            throw IOException("A piece of the upload was refused: HTTP ${response.status.value}")
        }
    }
}
