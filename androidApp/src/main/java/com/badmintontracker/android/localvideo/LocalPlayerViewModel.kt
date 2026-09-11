package com.badmintontracker.android.localvideo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.badmintontracker.shared.local.LocalClipsRepository
import com.badmintontracker.shared.local.noteMovedNotice
import com.badmintontracker.shared.localvideo.LocalAnnotation
import com.badmintontracker.shared.localvideo.LocalAnnotationsRepository
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.repo.AnnotationLabelsRepository
import com.badmintontracker.shared.repo.userFacingMessage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LocalPlayerViewModel(
    private val videoId: String,
    private val annotations: LocalAnnotationsRepository,
    private val labels: AnnotationLabelsRepository,
    /**
     * So a note added here on an analysed entry is re-filed against its rally
     * at once, rather than sitting in this player's own list and nowhere else
     * until the next cold start. See [LocalClipsRepository.repartition].
     */
    private val localClips: LocalClipsRepository,
) : ViewModel() {

    val state: StateFlow<List<LocalAnnotation>> = annotations.byVideoId
        .map { it[videoId].orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, annotations.annotationsFor(videoId))

    // Clip-scoped subset: a label made purely for the courtside board has no
    // business cluttering the note picker here.
    val labelOptions: StateFlow<List<AnnotationLabel>> = labels.clipLabels
        .stateIn(viewModelScope, SharingStarted.Eagerly, labels.clipLabels.value)

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun errorShown() { _errorMessage.value = null }

    /**
     * Where a note the coach just wrote went, when it did not stay here.
     *
     * Separate from [errorMessage] because it is not one: the add succeeded. See
     * [addAnnotation] for why the screen cannot stay silent about it.
     */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun noticeShown() { _notice.value = null }

    private val _seekTo = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    val seekTo: SharedFlow<Long> = _seekTo

    init {
        viewModelScope.launch {
            labels.refresh().onFailure { e ->
                _errorMessage.value = e.userFacingMessage("Couldn't load labels")
            }
        }
    }

    fun onAnnotationTap(a: LocalAnnotation) {
        _seekTo.tryEmit((a.timestampSeconds * 1000).toLong())
    }

    /**
     * Writes a note against the whole video, and says where it ended up.
     *
     * The re-filing below is also a disappearance: [state] reads the entry key
     * alone, so a note that falls inside a rally's window leaves this screen's
     * list the instant it is written. With nothing said, a successful add that
     * vanishes looks exactly like a failed one, and the obvious response is to
     * write it again - and again. [noteMovedNotice] is the confirmation, shared
     * so both platforms word it the same way.
     */
    fun addAnnotation(timestampSeconds: Float, body: String, label: AnnotationLabel?) {
        val trimmed = body.trim()
        if (trimmed.isEmpty() && label == null) return
        val added = annotations.add(videoId, timestampSeconds.coerceAtLeast(0f), trimmed, label)
        // On an analysed entry the new note may fall inside a rally's window;
        // without this it stays filed under the whole video until the next
        // cold start re-partitions everything.
        val moved = localClips.repartition(videoId).firstOrNull { it.noteId == added.id }
        _notice.value = moved?.let { noteMovedNotice(it) }
    }

    fun deleteAnnotation(id: String) = annotations.delete(videoId, id)
}
