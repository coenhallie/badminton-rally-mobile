package com.badmintontracker.shared.util

import com.russhwolf.settings.Settings

internal const val CORRUPT_BACKUP_SUFFIX = ":corrupt"

/**
 * Preserves an unreadable non-blank JSON payload under `<key>:corrupt` before
 * callers fall back to an empty collection, preventing silent total data loss
 * when the next mutation overwrites [key].
 */
internal fun Settings.backupCorrupt(key: String, raw: String) {
    if (raw.isNotBlank() && !key.endsWith(CORRUPT_BACKUP_SUFFIX)) {
        putString("$key$CORRUPT_BACKUP_SUFFIX", raw)
    }
}
