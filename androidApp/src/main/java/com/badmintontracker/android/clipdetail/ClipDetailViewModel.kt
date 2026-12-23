package com.badmintontracker.android.clipdetail

import com.badmintontracker.android.runSuspendCatching
import com.badmintontracker.shared.repo.userFacingMessage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.badmintontracker.android.cliplist.clipRowTitle
import com.badmintontracker.shared.matchlist.matchTitle
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.model.RallyAnnotation
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.repo.AnnotationLabelsRepository
import com.badmintontracker.shared.repo.AnnotationsRepository
import com.badmintontracker.shared.repo.AuthRepository
import com.badmintontracker.shared.repo.ClipsRepository
import com.badmintontracker.shared.repo.MediaRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ClipDetailState(
    val isLoading: Boolean = true,
    val clip: RallyClip? = null,
    /**
     * Header label: the clip's own title if the user renamed it, otherwise its
     * rally number. Resolved here rather than in the composable because it needs
     * the sibling clips to tell a per-clip rename from the shared match name.
     */
    val displayTitle: String? = null,
    val annotations: List<RallyAnnotation> = emptyList(),
    val signedClipUrl: String? = null,
    val error: String? = null,
    val actionError: String? = null,
    val isOwner: Boolean = false,
    val labels: List<AnnotationLabel> = emptyList(),
    /** Where the note in the open add-note sheet has got to. */
    val noteSave: NoteSave = NoteSave.Editing,
)

class ClipDetailViewModel(
    private val clipId: String,
    private val clips: ClipsRepository,
    private val annotations: AnnotationsRepository,
    private val media: MediaRepository,
    private val auth: AuthRepository,
    private val labels: AnnotationLabelsRepository,
) : ViewModel() {

    val state  = MutableStateFlow(ClipDetailState())
    val seekTo = MutableSharedFlow<Long>(extraBufferCapacity = 1)

    private var resignAttempts = 0

    init {
        viewModelScope.launch {
            // Clip-scoped subset: a label made purely for the courtside board
            // has no business cluttering the note picker here.
            labels.clipLabels.collect { list -> state.update { it.copy(labels = list) } }
        }
        // Result deliberately discarded: AnnotationLabelsRepository already
        // seeds `labels` from its own on-disk cache, so a failed refresh here
        // still leaves a usable (if possibly stale) picker. Unlike a clip or
        // annotation load failure, this has no snackbar of its own - a label
        // refresh failing is not worth interrupting clip playback over. Contrast
        // LocalPlayerViewModel, which has no other error-reporting path for
        // labels and so surfaces this same failure through errorMessage.
        viewModelScope.launch { labels.refresh() }
        load()
    }

    private fun load() {
        viewModelScope.launch {
            state.update { it.copy(isLoading = true, error = null) }
            val cached = clips.observeClips().first()
            var refreshFailure: Throwable? = null
            val clip = cached.firstOrNull { it.id == clipId } ?: run {
                refreshFailure = runSuspendCatching { clips.refresh() }.exceptionOrNull()
                clips.observeClips().first().firstOrNull { it.id == clipId }
            } ?: run {
                val cause = refreshFailure
                state.update {
                    it.copy(
                        isLoading = false,
                        error = if (cause != null) {
                            "Couldn't load clip: ${cause.userFacingMessage("connection failed")}"
                        } else {
                            "Clip not found"
                        },
                    )
                }
                return@launch
            }

            // Annotations aren't required for playback; a failure here is a
            // snackbar, not the full-screen player error.
            val ann = runSuspendCatching { annotations.list(clipId) }.getOrElse { e ->
                state.update { it.copy(actionError = e.userFacingMessage("Couldn't load notes")) }
                emptyList()
            }
            val url = runSuspendCatching { media.signedClipUrl(clip) }.getOrElse { e ->
                state.update { it.copy(error = e.userFacingMessage("Couldn't sign clip URL")) }
                null
            }
            val isOwner = clip.ownerId == auth.currentUserId()
            // Siblings tell a per-clip rename apart from the match name that the
            // web app stamps onto every clip of the video.
            val siblings = clips.observeClips().first().filter { it.videoId == clip.videoId }
            state.update {
                it.copy(
                    isLoading = false,
                    clip = clip,
                    displayTitle = clipRowTitle(clip, siblings.matchTitle()),
                    annotations = ann,
                    signedClipUrl = url,
                    isOwner = isOwner,
                )
            }
        }
    }

    fun onAnnotationTap(a: RallyAnnotation) {
        seekTo.tryEmit((a.timestampSeconds * 1000).toLong())
    }

    fun onPlayerError() {
        viewModelScope.launch {
            if (resignAttempts >= 1) {
                state.update { it.copy(error = "Couldn't load video") }
                return@launch
            }
            resignAttempts++
            val clip = state.value.clip ?: return@launch
            runSuspendCatching { media.signedClipUrl(clip) }
                .onSuccess { url -> state.update { it.copy(signedClipUrl = url, error = null) } }
                .onFailure { e -> state.update { it.copy(error = e.userFacingMessage("Couldn't load video")) } }
        }
    }

    /** A quick tag: one tap, no sheet to say anything in. */
    fun addAnnotation(timestampSeconds: Float, body: String, label: AnnotationLabel?) =
        add(timestampSeconds, body, label, onFailed = { message -> state.update { it.copy(actionError = message) } })

    private fun add(
        timestampSeconds: Float,
        body: String,
        label: AnnotationLabel?,
        onStart: () -> Unit = {},
        onSaved: () -> Unit = {},
        onFailed: (String) -> Unit,
    ) {
        if (!state.value.isOwner) return
        val trimmed = body.trim()
        if (trimmed.isEmpty() && label == null) return
        val ts = timestampSeconds.coerceAtLeast(0f)
        onStart()
        viewModelScope.launch {
            annotations.add(clipId, ts, trimmed, label)
                .onSuccess { row ->
                    state.update {
                        it.copy(
                            annotations = (it.annotations + row).sortedBy { a -> a.timestampSeconds },
                            actionError = null,
                        )
                    }
                    onSaved()
                }
                .onFailure { e -> onFailed(e.userFacingMessage("Couldn't add note")) }
        }
    }

    /**
     * The add-note sheet's save. The sheet stays open on the text until the server
     * has it, so a failure is said there, where it can be tried again.
     */
    fun saveNote(timestampSeconds: Float, body: String, label: AnnotationLabel?) {
        if (state.value.noteSave == NoteSave.Saving) return
        add(
            timestampSeconds, body, label,
            onStart = { state.update { it.copy(noteSave = NoteSave.Saving) } },
            onSaved = { state.update { if (it.noteSave == NoteSave.Saving) it.copy(noteSave = NoteSave.Saved) else it } },
            onFailed = { message ->
                state.update {
                    // Closed meanwhile: only the screen under it is left to say so.
                    if (it.noteSave == NoteSave.Saving) it.copy(noteSave = NoteSave.Failed(message))
                    else it.copy(actionError = message)
                }
            },
        )
    }

    /** The add-note sheet has gone, saved or not. */
    fun closeNote() {
        state.update { it.copy(noteSave = NoteSave.Editing) }
    }

    fun deleteAnnotation(id: String) {
        if (!state.value.isOwner) return
        viewModelScope.launch {
            annotations.delete(id)
                .onSuccess {
                    state.update {
                        it.copy(
                            annotations = it.annotations.filterNot { a -> a.id == id },
                            actionError = null,
                        )
                    }
                }
                .onFailure { e ->
                    state.update { it.copy(actionError = e.userFacingMessage("Couldn't delete note")) }
                }
        }
    }

    fun clearActionError() {
        state.update { it.copy(actionError = null) }
    }

    fun onManualRetry() {
        resignAttempts = 0
        viewModelScope.launch {
            val clip = state.value.clip ?: run {
                load()   // the clip itself never loaded — retry the whole load
                return@launch
            }
            runSuspendCatching { media.signedClipUrl(clip) }
                .onSuccess { url -> state.update { it.copy(signedClipUrl = url, error = null) } }
                .onFailure { e -> state.update { it.copy(error = e.userFacingMessage("Couldn't load video")) } }
        }
    }
}
