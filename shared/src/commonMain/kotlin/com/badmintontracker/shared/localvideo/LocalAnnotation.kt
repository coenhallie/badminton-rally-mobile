package com.badmintontracker.shared.localvideo

import com.badmintontracker.shared.model.LabelColor
import kotlinx.serialization.Serializable

/** A timestamped note on a local (on-phone) video. Stored on-device only. */
@Serializable
data class LocalAnnotation(
    val id: String,
    val timestampSeconds: Float,
    val body: String,                 // may be blank when only a label is set
    val labelName: String? = null,
    val labelColor: String? = null,
    val createdAtEpochMs: Long,
    /**
     * Where this note sits in the whole video, in seconds.
     *
     * [timestampSeconds] is relative to whatever the note is filed under - the
     * video itself, or one cut rally - and that is what every player seeks to.
     * This is the anchor that survives re-analysis: a re-run overwrites the clip
     * sidecar with new windows, so the clip start the timestamp was relative to
     * is gone, and the partition would have nothing exact to normalize through.
     *
     * Null on every note written before this field existed. Those are all filed
     * under the video, where [timestampSeconds] already is video time, so the
     * null case reads correctly rather than needing a migration.
     *
     * Last in the parameter list on purpose: Swift constructs this type with
     * every argument spelled out, so appending is a one-line change there.
     */
    val videoTimestampSeconds: Float? = null,
) {
    val color: LabelColor? get() = LabelColor.from(labelColor)
}
