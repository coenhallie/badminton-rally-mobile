package com.badmintontracker.shared.util

import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
internal fun randomUuid(): String = Uuid.random().toString()

internal fun nowEpochMs(): Long = Clock.System.now().toEpochMilliseconds()

private val dashedUuid = Regex("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")

/** iOS stores UUIDs in uppercase and the database returns lowercase.
 * Compare just these identifiers case-insensitively. Keep native keys for I/O. */
internal fun String.videoJoinKey(): String =
    if (length == 36 && any { it in 'A'..'F' } && dashedUuid.matches(this)) lowercase() else this
