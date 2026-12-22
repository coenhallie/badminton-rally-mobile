package com.badmintontracker.shared.auth

import com.badmintontracker.shared.util.SyncLock
import com.badmintontracker.shared.util.withLock
import com.russhwolf.settings.Settings

/**
 * The key supabase-kt's `SettingsSessionManager` persists the session under
 * (`SettingsSessionManager.SETTINGS_KEY`). Duplicated rather than referenced
 * because that constant lives behind the auth module's internal settings source set.
 */
const val SESSION_KEY: String = "session"

/**
 * One-way move of a persisted Supabase session from an insecure store into a
 * secure one, run once at startup before the client reads its session.
 *
 * Verify-then-delete: the source copy is dropped only after the value is read
 * back intact from the destination. A keychain add can fail (for example
 * `errSecInteractionNotAllowed` before the device's first unlock), and deleting
 * the only readable copy at that point would sign the user out permanently with
 * no way back. On any failure the source is left alone and the next launch retries.
 */
fun migrateSession(from: Settings, to: Settings, key: String = SESSION_KEY) {
    // Destination already holds a session: it is the live one. Drop any leftover
    // plaintext copy - keeping it around is the very thing this migration removes.
    if (to.getStringOrNull(key) != null) {
        from.remove(key)
        return
    }
    val session = from.getStringOrNull(key) ?: return
    to.putString(key, session)
    if (to.getStringOrNull(key) == session) from.remove(key)
}

/** Written and removed by the probe in [resolveSessionStore]; never holds real data. */
private const val PROBE_KEY = "__store_probe"

/**
 * Decides where the auth session lives, once, at startup.
 *
 * Returns [secure] when a write-read-delete round trip against it actually works,
 * having first moved any existing session over. Otherwise invokes [onFallback]:
 * - When [allowPlaintextFallback] is `true`, returns [fallback] with its session untouched.
 * - When [allowPlaintextFallback] is `false`, returns an ephemeral in-memory store so
 *   live refresh tokens are never written to plaintext preferences.
 */
fun resolveSessionStore(
    secure: Settings,
    fallback: Settings,
    /** Called with the reason when [secure] is unusable. Diagnosing -34018 on someone
     *  else's device is impossible from a bare boolean. */
    onFallback: (String) -> Unit = {},
    allowPlaintextFallback: Boolean = true,
): Settings = runCatching {
    secure.putString(PROBE_KEY, PROBE_VALUE)
    check(secure.getStringOrNull(PROBE_KEY) == PROBE_VALUE) { "secure store did not retain a write" }
    secure.remove(PROBE_KEY)
    migrateSession(from = fallback, to = secure)
    secure
}.getOrElse { e ->
    onFallback(e.message ?: e.toString())
    if (allowPlaintextFallback) fallback else EphemeralSettings()
}

private const val PROBE_VALUE = "1"

/**
 * Thread-safe, memory-only [Settings] used when secure storage is unavailable and
 * plaintext fallback is disallowed. Never persists tokens to disk.
 */
private class EphemeralSettings : Settings {
    private val lock = SyncLock()
    private val data = mutableMapOf<String, Any>()

    override val keys: Set<String> get() = lock.withLock { data.keys.toSet() }
    override val size: Int get() = lock.withLock { data.size }

    override fun clear() = lock.withLock { data.clear() }
    override fun remove(key: String) { lock.withLock { data.remove(key) } }
    override fun hasKey(key: String): Boolean = lock.withLock { key in data }

    override fun putInt(key: String, value: Int) { lock.withLock { data[key] = value } }
    override fun getInt(key: String, defaultValue: Int): Int = getIntOrNull(key) ?: defaultValue
    override fun getIntOrNull(key: String): Int? = lock.withLock { data[key] as? Int }

    override fun putLong(key: String, value: Long) { lock.withLock { data[key] = value } }
    override fun getLong(key: String, defaultValue: Long): Long = getLongOrNull(key) ?: defaultValue
    override fun getLongOrNull(key: String): Long? = lock.withLock { data[key] as? Long }

    override fun putString(key: String, value: String) { lock.withLock { data[key] = value } }
    override fun getString(key: String, defaultValue: String): String = getStringOrNull(key) ?: defaultValue
    override fun getStringOrNull(key: String): String? = lock.withLock { data[key] as? String }

    override fun putFloat(key: String, value: Float) { lock.withLock { data[key] = value } }
    override fun getFloat(key: String, defaultValue: Float): Float = getFloatOrNull(key) ?: defaultValue
    override fun getFloatOrNull(key: String): Float? = lock.withLock { data[key] as? Float }

    override fun putDouble(key: String, value: Double) { lock.withLock { data[key] = value } }
    override fun getDouble(key: String, defaultValue: Double): Double = getDoubleOrNull(key) ?: defaultValue
    override fun getDoubleOrNull(key: String): Double? = lock.withLock { data[key] as? Double }

    override fun putBoolean(key: String, value: Boolean) { lock.withLock { data[key] = value } }
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = getBooleanOrNull(key) ?: defaultValue
    override fun getBooleanOrNull(key: String): Boolean? = lock.withLock { data[key] as? Boolean }
}
