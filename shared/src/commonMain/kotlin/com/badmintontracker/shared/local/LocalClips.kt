package com.badmintontracker.shared.local

import com.badmintontracker.shared.model.RallyClip

/**
 * One cut rally as it exists on this phone.
 *
 * The platform's own clip store speaks `File` (Android) or `URL` (iOS), so this
 * is what crosses into shared: the numbers, and a URL as a string.
 *
 * [durationSeconds] is deliberately independent of the bounds. A run recovered
 * by filename has no sidecar and therefore no position within the source video,
 * but its own length is one cheap probe away, and without it every recovered
 * rally would render as "0.0s" in a list the coach is scanning.
 */
data class LocalClipFile(
    val index: Int,
    val startSeconds: Double,
    val endSeconds: Double,
    val durationSeconds: Double,
    val url: String,
) {
    /** Whether this clip's position in the source video is known. */
    val hasBounds: Boolean get() = endSeconds > startSeconds
}

/**
 * What marks a synthesized clip id.
 *
 * Cloud ids are bare UUIDs from postgres, which contain no colon, so the two
 * namespaces cannot collide. Every composite repository routes on this prefix.
 */
const val LOCAL_CLIP_PREFIX = "local:"

/**
 * The owner stamped on a synthesized clip.
 *
 * Never compared to an account id. A clip on this phone belongs to whoever is
 * holding the phone, and routing that through `auth.currentUserId()` - which is
 * null until supabase-kt restores the session - would render a coach's own
 * rallies read-only for the length of that window. See the design, §4.3.
 */
const val LOCAL_CLIP_OWNER = "local"

/** `local:<entryId>:<rallyIndex>`, 1-based like every other rally number here. */
fun localClipId(entryId: String, index: Int): String = "$LOCAL_CLIP_PREFIX$entryId:$index"

fun isLocalClipId(id: String): Boolean = id.startsWith(LOCAL_CLIP_PREFIX)

/**
 * The entry a local clip id belongs to, or null if this is not one.
 *
 * Splits on the LAST colon: the entry id is a UUID today and contains none, but
 * reading from the right costs nothing and cannot be broken by an id format that
 * later does.
 */
fun localEntryIdOf(clipId: String): String? {
    if (!isLocalClipId(clipId)) return null
    val body = clipId.removePrefix(LOCAL_CLIP_PREFIX)
    val cut = body.lastIndexOf(':')
    if (cut <= 0) return null
    if (body.substring(cut + 1).toIntOrNull() == null) return null
    return body.substring(0, cut)
}

/**
 * The prefix every clip id of one entry starts with, and no other entry's does.
 *
 * The trailing colon is load-bearing: `LocalAnnotationsRepository.removeAllFor`
 * sweeps note keys on this, and without it removing "e1" would take "e12" with it.
 */
fun localClipKeyPrefix(entryId: String): String = "$LOCAL_CLIP_PREFIX$entryId:"

/**
 * Whether these rallies are ones this phone cut.
 *
 * Asked of the clips rather than of the video id, because a local match and the
 * cloud match of the same video share an id - the entry id becomes videos.id.
 * Empty is not local: a match page with no rallies yet is a cloud match that has
 * not finished, and treating it as local would hide its share button.
 */
fun List<RallyClip>.isLocalMatch(): Boolean = isNotEmpty() && all { isLocalClipId(it.id) }

/**
 * Whether [clip] belongs to the coach looking at it right now.
 *
 * A clip on this phone belongs to whoever is holding the phone - checked
 * first and OR'd in, never folded into the [currentUserId] comparison,
 * because `currentUserId()` is null in the window before supabase-kt restores
 * the session, and comparing against it there would render a coach's own
 * local rallies read-only: no Add note, no delete. The single definition
 * both `ClipDetailViewModel` and `ClipDetailModel` call, so there is exactly
 * one place this rule can drift.
 */
fun isOwnedBy(clip: RallyClip, currentUserId: String?): Boolean =
    isLocalClipId(clip.id) || clip.ownerId == currentUserId
