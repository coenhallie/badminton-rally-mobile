package com.badmintontracker.shared.local

/** What the two apps say about an on-device run that did not simply finish. */
object DeviceRunCopy {
    /** Why a run failed, after "Analysis failed: ". */
    const val INTERRUPTED = "The app was closed before it finished."
    const val OUT_OF_MEMORY = "This phone ran out of memory. Close other apps and try again."

    const val STOP = "Stop"
    const val STOP_TITLE = "Stop this analysis?"
    const val STOP_CANCEL = "Cancel"
    /** True of a first run and of one over a video that already has results, which stay. */
    fun stopMessage(video: String) = "\"$video\" gets no results from this run. You can analyze it again later."

    /** The button to a screen reader, which reads it apart from the row it is in. */
    fun stopDescription(video: String) = "Stop analyzing $video"

    /** Android ends long work in the background. The run waits for the app to be opened. */
    const val PAUSED_TITLE = "Analysis paused"
    const val PAUSED_TEXT = "Open the app to continue. Android limits how long an app may work in the background."
}
