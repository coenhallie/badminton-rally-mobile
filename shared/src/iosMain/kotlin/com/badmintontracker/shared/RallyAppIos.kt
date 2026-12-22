package com.badmintontracker.shared

import com.badmintontracker.shared.auth.resolveSessionStore
import com.badmintontracker.shared.localvideo.LocalVideoRemoval
import com.russhwolf.settings.ExperimentalSettingsApi
import com.russhwolf.settings.ExperimentalSettingsImplementation
import com.russhwolf.settings.KeychainSettings
import com.russhwolf.settings.NSUserDefaultsSettings
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSUserDefaults
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrService

/** Keychain service name for the auth session. Changing it signs every user out. */
private const val SESSION_KEYCHAIN_SERVICE = "com.badmintontracker.ios.session"

/**
 * iOS entry point (backwards-compatible 4-argument overload for Swift).
 * Defaults to disallowing plaintext session fallback and suppressing stdout debug logs.
 */
@OptIn(ExperimentalForeignApi::class, ExperimentalSettingsImplementation::class, ExperimentalSettingsApi::class)
fun createRallyApp(
    url: String,
    anonKey: String,
    deleteLocalVideoFile: (String) -> Unit,
    deleteLocalAnalysis: (String, LocalVideoRemoval) -> Unit,
): RallyApp = createRallyApp(
    url = url,
    anonKey = anonKey,
    deleteLocalVideoFile = deleteLocalVideoFile,
    deleteLocalAnalysis = deleteLocalAnalysis,
    allowPlaintextFallback = false,
    debugLog = false,
)

/**
 * iOS entry point. App preferences stay in NSUserDefaults; the auth session goes
 * in the Keychain - encrypted at rest, non-migrating (this device only), available
 * after first unlock, and out of unencrypted backups.
 *
 * When the Keychain is unavailable (e.g. unsigned builds raising OSStatus -34018),
 * [allowPlaintextFallback] controls whether sessions fall back to NSUserDefaults
 * (debug/unsigned only) or stay in ephemeral memory (production default).
 */
@OptIn(ExperimentalForeignApi::class, ExperimentalSettingsImplementation::class, ExperimentalSettingsApi::class)
fun createRallyApp(
    url: String,
    anonKey: String,
    /**
     * Deletes the file behind a removed local video, given its Documents-relative
     * path. Supplied by Swift because the file store lives there; passing it in
     * keeps every removal path cleaning up, not just the ones that remember to.
     */
    deleteLocalVideoFile: (String) -> Unit,
    /**
     * Deletes what an analysis of that video produced - its track, its skeleton
     * and its cut clips - given the entry id they are filed under, and how much
     * of it to take.
     */
    deleteLocalAnalysis: (String, LocalVideoRemoval) -> Unit,
    allowPlaintextFallback: Boolean,
    debugLog: Boolean,
): RallyApp {
    val prefs = NSUserDefaultsSettings(NSUserDefaults.standardUserDefaults)
    val session = resolveSessionStore(
        secure = KeychainSettings(
            kSecAttrService to CFBridgingRetain(SESSION_KEYCHAIN_SERVICE),
            kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ),
        fallback = prefs,
        onFallback = { reason ->
            if (debugLog) {
                val target = if (allowPlaintextFallback) "NSUserDefaults" else "ephemeral memory"
                println("RallyApp: Keychain unavailable ($reason) - session stays in $target")
            }
        },
        allowPlaintextFallback = allowPlaintextFallback,
    )
    return RallyApp(
        config = SupabaseConfig(url = url, anonKey = anonKey),
        settings = prefs,
        sessionSettings = session,
        onLocalVideoRemoved = { entry, reason ->
            deleteLocalVideoFile(entry.uri)
            deleteLocalAnalysis(entry.id, reason)
        },
    )
}
