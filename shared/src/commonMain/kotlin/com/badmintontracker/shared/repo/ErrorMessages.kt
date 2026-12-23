package com.badmintontracker.shared.repo

import io.github.jan.supabase.auth.exception.SessionRequiredException
import io.github.jan.supabase.auth.exception.TokenExpiredException
import io.github.jan.supabase.exceptions.RestException

/**
 * A message safe to show in a dialog/snackbar. Keeps short meaningful messages
 * ("Not signed in"), but replaces unusable or internal server errors with
 * [fallback]: supabase-kt transport errors (the full request URL), raw
 * PostgREST/Postgres constraint or schema details, and RestException's
 * multi-line Code/Hint/Details/URL/Headers dump.
 */
fun Throwable.userFacingMessage(fallback: String): String {
    if (this is RestException) return "$fallback (HTTP $statusCode)"
    if (isWaitingForToken()) return fallback
    val m = message?.trim()
    if (m.isNullOrEmpty() || '\n' in m || m.startsWith("HTTP request to") || looksInternal(m)) {
        return fallback
    }
    return m
}

/**
 * The request was not sent, because the access token has expired and could not be
 * refreshed. To the coach that is no connection: it goes away with a signal.
 */
internal fun Throwable.isWaitingForToken(): Boolean =
    this is SessionRequiredException || this is TokenExpiredException

private fun looksInternal(message: String): Boolean {
    val lower = message.lowercase()
    return "pgrst" in lower ||
        "violates " in lower ||
        "constraint" in lower ||
        "relation \"" in lower ||
        "column \"" in lower ||
        "syntax error" in lower ||
        "row-level security" in lower ||
        "<html" in lower ||
        "<!doctype" in lower
}
