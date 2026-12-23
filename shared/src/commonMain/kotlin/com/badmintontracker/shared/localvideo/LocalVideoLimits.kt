package com.badmintontracker.shared.localvideo

/**
 * What the app says about a video's size, shared so Android and iOS cannot
 * drift apart on either the numbers or the wording: the file size above which
 * it is not taken in or not uploaded, and the resolution below which an analysis is warned about.
 */
object LocalVideoLimits {

    /**
     * 10 GiB. An import over it is refused before an entry is created: the
     * original stays where it was picked from, and so does an Android recording,
     * which the camera leaves in the gallery. An iOS recording is never refused,
     * because the file the camera hands over is the only copy there is; its
     * upload is, by AnalyzeCoordinator.
     *
     * The cap only bounds what the client will attempt. Supabase Storage
     * applies its own per-project upload limit at TUS session creation, and an
     * upload above that fails there regardless of what this says.
     */
    const val MAX_SIZE_BYTES: Long = 10_737_418_240L

    /**
     * The user-facing rejection for [sizeBytes], or null when intake may proceed.
     *
     * A [sizeBytes] of 0 means the picker reported no size rather than an empty
     * file, and passes: there is nothing to compare against.
     */
    fun oversizeMessage(sizeBytes: Long): String? =
        if (sizeBytes > MAX_SIZE_BYTES) {
            "Video is larger than 10GB. Please use a shorter recording."
        } else {
            null
        }

    /**
     * The shorter side, in pixels, below which the far player gets too small
     * to find. On one scene they were found in 94% of the frames at 1080p and
     * 88% at 720p; a 640x368 match kept 21 positions of them in nine minutes.
     */
    const val CLEAR_SHORT_SIDE_PX: Int = 720

    /**
     * What to say before analysing a video of [width] x [height] pixels, or
     * null when it is large enough. A note and not a gate: rally clips do not
     * need the players.
     *
     * A size of 0 means it is not known, and says nothing.
     */
    fun lowResolutionNote(width: Int, height: Int): String? =
        if (minOf(width, height) in 1 until CLEAR_SHORT_SIDE_PX) {
            "This video is $width x $height. Players and the shuttle are small at that size and can be missed. " +
                "Use the original recording if you have it."
        } else {
            null
        }
}
