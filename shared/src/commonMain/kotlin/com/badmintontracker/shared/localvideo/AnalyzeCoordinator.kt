package com.badmintontracker.shared.localvideo

import com.badmintontracker.shared.players.matchPlayers
import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.repo.ClipsRepository
import com.badmintontracker.shared.repo.UploadState
import com.badmintontracker.shared.repo.VideoStatus
import com.badmintontracker.shared.repo.VideosRepository
import com.badmintontracker.shared.repo.userFacingMessage
import com.badmintontracker.shared.util.SyncLock
import com.badmintontracker.shared.util.runSuspendCatching
import com.badmintontracker.shared.util.withLock
import io.github.jan.supabase.exceptions.RestException
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Transient per-entry progress; durable state lives in [LocalVideoRepository]. */
data class AnalyzeProgress(
    val entryId: String,
    val uploadProgress: Float? = null,
    val pipelineProgress: Float? = null,
)

/**
 * Application-scoped orchestrator for the local-video analyze pipeline:
 * UPLOAD -> CREATE_ROW -> KEYPOINTS -> TRIGGER -> PROCESSING.
 * Runs in an app-scoped coroutine so it survives navigation (not process death;
 * persisted stages let a relaunch resume via [retry]/[reattachToProcessing]).
 */
class AnalyzeCoordinator(
    private val localVideos: LocalVideoRepository,
    private val videos: VideosRepository,
    private val clips: ClipsRepository,
    private val scope: CoroutineScope,
    private val openChannel: suspend (uri: String, offset: Long) -> ByteReadChannel,
    private val log: (String) -> Unit = {},
    private val localAnnotations: LocalAnnotationsRepository,
    /**
     * Called once the videos row for this entry is known to exist, and before the
     * entry is removed. Deliberately an entry id and a moment rather than anything
     * about matches: this class is a pipeline over one video and must not grow a
     * dependency on scoring.
     */
    private val onVideoRowReady: (entryId: String) -> Unit = {},
    /**
     * Fetch this video's cloud pose artifact and store it, if there is one.
     *
     * Injected the way [openChannel] is: the stores are platform types, so the
     * platform supplies the capability and this owns the sequencing. The
     * default is a no-op, which is what every test that does not care about
     * Phase 2 gets.
     *
     * Must not throw. A Phase 2 that produced nothing is not a Phase 1
     * failure, and the caller below deliberately does not treat it as one.
     */
    private val installCloudPoses: suspend (videoId: String, onProgress: (Float) -> Unit) -> Unit =
        { _, _ -> },
    /**
     * Returns once the stored session has been restored, whether or not it turned
     * out to hold anyone.
     *
     * [reattachToProcessing] runs at launch and supabase-kt restores the session
     * asynchronously, so without this the first run of a cold start talks to the
     * backend as nobody: an interrupted upload fails with "Not signed in", and
     * [onVideoRowReady] reaches a scoring store that has not read its cache yet.
     *
     * On Android it also waits while the app is off the screen, where supabase-kt
     * puts the session away until the app is back.
     */
    private val awaitSession: suspend () -> Unit = {},
    /**
     * Current signed-in owner ID, used to verify the same account remains signed in
     * across every asynchronous step so a sign-out or account switch mid-upload
     * can never register User A's video under User B.
     */
    private val currentOwnerId: () -> String? = { null },
) {
    private val _progress = MutableStateFlow<Map<String, AnalyzeProgress>>(emptyMap())
    val progress: StateFlow<Map<String, AnalyzeProgress>> = _progress.asStateFlow()

    private val _hasActiveUpload = MutableStateFlow(false)
    val hasActiveUpload: StateFlow<Boolean> = _hasActiveUpload.asStateFlow()

    private val _finishedRuns = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Cloud runs that have finished successfully, for the announcement rule a
     * device run already goes through.
     */
    val finishedRuns: StateFlow<Set<String>> = _finishedRuns.asStateFlow()

    // Guarded by itself: mutated from concurrent pipeline coroutines on scope.
    private val activeLock = SyncLock()
    private val activeJobs = mutableMapOf<String, Job>()
    private var reattachJob: Job? = null

    // Uploads can overlap across entries; the keep-awake flag must only drop
    // when the LAST one finishes, so track the set and derive the boolean.
    private val uploadingLock = SyncLock()
    private val uploading = mutableSetOf<String>()

    private fun setUploading(entryId: String, isUploading: Boolean) {
        uploadingLock.withLock {
            if (isUploading) uploading.add(entryId) else uploading.remove(entryId)
            _hasActiveUpload.value = uploading.isNotEmpty()
        }
    }

    /**
     * Cancels every in-flight pipeline and cold-start reattach job and clears all
     * transient progress/announcement state (called on sign-out or account switch).
     */
    fun cancelAll() {
        val jobs = activeLock.withLock {
            buildList {
                reattachJob?.let { add(it) }
                addAll(activeJobs.values)
            }.also {
                reattachJob = null
                activeJobs.clear()
            }
        }
        jobs.forEach { it.cancel() }
        uploadingLock.withLock {
            uploading.clear()
            _hasActiveUpload.value = false
        }
        _progress.value = emptyMap()
        _finishedRuns.value = emptySet()
    }

    fun startAnalysis(entryId: String, keypoints: CourtKeypoints) {
        localVideos.setKeypoints(entryId, keypoints)
        launchPipeline(entryId, AnalyzeStep.UPLOAD)
    }

    fun retry(entryId: String) {
        when (val failed = localVideos.get(entryId)?.failedStep) {
            AnalyzeStep.PROCESSING, AnalyzeStep.TRIGGER -> launch(entryId) { retryProcessing(entryId) }
            null -> launchPipeline(entryId, AnalyzeStep.UPLOAD)
            else -> launchPipeline(entryId, failed)
        }
    }

    private suspend fun retryProcessing(entryId: String) {
        awaitSession()
        val initiatingOwner = currentOwnerId()
        if (currentOwnerId() != initiatingOwner) return
        // Spinning before the read rather than after: with no signal the read
        // takes as long to give up as the poll did, and a Retry that leaves the
        // row looking untouched for three minutes reads as a dead button.
        localVideos.update(entryId) {
            it.copy(stage = AnalyzeStage.PROCESSING, failedStep = null, failureMessage = null)
        }
        val row = videos.observeProcessing(entryId).first()
        if (currentOwnerId() != initiatingOwner) return
        val backendFailed = row.isFailure && row.status != VideoStatus.FAILED_CONNECTION
        val startFrom =
            if (row.status == VideoStatus.UPLOADED || backendFailed) AnalyzeStep.TRIGGER
            else AnalyzeStep.PROCESSING
        runPipeline(entryId, startFrom, initiatingOwner)
    }

    /**
     * Re-attach to backend jobs that kept running while the app was dead.
     * Awaits session restoration and reloads [localVideos] for the restored owner
     * before inspecting entries so cold starts never miss persisted runs.
     */
    fun reattachToProcessing() {
        lateinit var job: Job
        activeLock.withLock {
            reattachJob?.cancel()
            job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    awaitSession()
                    localVideos.reloadForCurrentOwner()
                    localVideos.entries.value.forEach { entry ->
                        when (entry.stage) {
                            AnalyzeStage.PROCESSING -> launchPipeline(entry.id, AnalyzeStep.PROCESSING)
                            // Process died before the trigger succeeded; the upload itself is
                            // resumable and the later steps tolerate re-runs, so restart the
                            // pipeline instead of leaving the entry stuck on a spinner.
                            AnalyzeStage.UPLOADING -> launchPipeline(entry.id, AnalyzeStep.UPLOAD)
                            // Phase 1 is done and its clips exist; only the movement pass was
                            // cut short. MEASURING counts as running, so an entry left here can
                            // be neither removed nor retried, and nothing else would ever move
                            // it on.
                            AnalyzeStage.MEASURING -> launch(entry.id) { resumeMeasuring(entry.id) }
                            else -> Unit
                        }
                    }
                } finally {
                    activeLock.withLock {
                        if (reattachJob === job) reattachJob = null
                    }
                }
            }
            reattachJob = job
        }
        job.start()
    }

    private fun launchPipeline(entryId: String, startFrom: AnalyzeStep) =
        launch(entryId) { runPipeline(entryId, startFrom) }

    /** One run per entry at a time, whichever kind of run it is. */
    private fun launch(entryId: String, run: suspend () -> Unit) {
        lateinit var job: Job
        val registered = activeLock.withLock {
            if (entryId in activeJobs) return@withLock false
            job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    run()
                } finally {
                    activeLock.withLock {
                        if (activeJobs[entryId] === job) activeJobs.remove(entryId)
                    }
                    _progress.update { it - entryId }
                }
            }
            activeJobs[entryId] = job
            true
        }
        if (registered) job.start()
    }

    private suspend fun runPipeline(
        entryId: String,
        startFrom: AnalyzeStep,
        knownOwner: String? = UNSET_OWNER,
    ) {
        awaitSession()
        val initiatingOwner = if (knownOwner === UNSET_OWNER) currentOwnerId() else knownOwner
        fun sameOwner(): Boolean = currentOwnerId() == initiatingOwner

        if (!sameOwner()) return
        val entry = localVideos.get(entryId) ?: return
        val keypoints = entry.keypoints
            ?: return fail(entryId, AnalyzeStep.KEYPOINTS, "No court points saved", initiatingOwner)

        if (startFrom <= AnalyzeStep.UPLOAD) {
            if (!sameOwner()) return
            // Said here and not at intake for a recording: it is the only copy, so
            // the phone keeps it whatever its size, and analyses it itself.
            LocalVideoLimits.oversizeMessage(entry.sizeBytes)?.let {
                return fail(entryId, AnalyzeStep.UPLOAD, it, initiatingOwner)
            }
            localVideos.update(entryId) {
                it.copy(stage = AnalyzeStage.UPLOADING, failedStep = null, failureMessage = null)
            }
            setUploading(entryId, true)
            var failure: String? = null
            try {
                videos.uploadVideo(entry.id, entry.sizeBytes) { offset -> openChannel(entry.uri, offset) }
                    .collect { state ->
                        if (!sameOwner()) return@collect
                        when (state) {
                            is UploadState.InProgress ->
                                setProgress(entryId) { it.copy(uploadProgress = state.progress) }
                            is UploadState.Failed -> failure = state.message
                            UploadState.Done -> Unit
                        }
                    }
            } finally {
                setUploading(entryId, false)
            }
            if (!sameOwner()) return
            failure?.let { return fail(entryId, AnalyzeStep.UPLOAD, it, initiatingOwner) }
        }

        if (startFrom <= AnalyzeStep.CREATE_ROW) {
            if (!sameOwner()) return
            // Read again: the upload can take minutes, and the entry may have been
            // updated (player forgotten), removed, or cleared by an account switch.
            // Never fall back to the pre-upload copy if the entry is gone.
            val current = localVideos.get(entryId) ?: return
            val error = videos.createVideo(
                current.id, current.displayName, current.sizeBytes, current.title, current.description,
                current.matchPlayers, current.nearSide,
            ).exceptionOrNull()
            if (!sameOwner()) return
            if (error != null && !error.isDuplicateKey()) {
                return fail(
                    entryId,
                    AnalyzeStep.CREATE_ROW,
                    error.userFacingMessage("Couldn't register video"),
                    initiatingOwner,
                )
            }
        }

        // Unconditional, not inside the branch above: retry() resumes from the
        // failed step, so a run that failed at TRIGGER never re-enters CREATE_ROW,
        // and the row exists on every path that reaches here.
        if (!sameOwner()) return
        onVideoRowReady(entry.id)

        if (startFrom <= AnalyzeStep.KEYPOINTS) {
            if (!sameOwner()) return
            videos.setCourtKeypoints(entry.id, keypoints).onFailure {
                return fail(
                    entryId,
                    AnalyzeStep.KEYPOINTS,
                    it.userFacingMessage("Couldn't save court points"),
                    initiatingOwner,
                )
            }
        }

        if (startFrom <= AnalyzeStep.TRIGGER) {
            if (!sameOwner()) return
            videos.startProcessing(entry.id).onFailure {
                return fail(
                    entryId,
                    AnalyzeStep.TRIGGER,
                    it.userFacingMessage("Couldn't start analysis"),
                    initiatingOwner,
                )
            }
        }

        if (!sameOwner()) return
        localVideos.update(entryId) {
            it.copy(stage = AnalyzeStage.PROCESSING, failedStep = null, failureMessage = null)
        }
        var pipelineError: String? = null
        var terminalStatus = ""
        videos.observeProcessing(entry.id).collect { update ->
            if (!sameOwner()) return@collect
            terminalStatus = update.status
            setProgress(entryId) { it.copy(pipelineProgress = update.progress) }
            if (update.isFailure) pipelineError = update.error ?: "Analysis failed"
        }
        if (!sameOwner()) return
        pipelineError?.let {
            log("video ${entry.id} pipeline failed ($terminalStatus): $it")
            return fail(entryId, AnalyzeStep.PROCESSING, it, initiatingOwner)
        }

        // Count the clips directly on the server: the local cache can miss them when
        // its refresh fails, and the clip rows can lag the terminal status flip. A
        // zero is only trusted after retries, and a count that never succeeded proves
        // nothing — then the pipeline's own success verdict wins over a false failure.
        var clipCount: Int? = null
        for (attempt in 1..CLIP_COUNT_ATTEMPTS) {
            if (!sameOwner()) return
            clipCount = clips.countClipsForVideo(entry.id).getOrNull() ?: clipCount
            if ((clipCount ?: 0) > 0) break
            if (attempt < CLIP_COUNT_ATTEMPTS) delay(CLIP_COUNT_RETRY_MS)
        }
        if (!sameOwner()) return
        runSuspendCatching { clips.refresh() }
        if (!sameOwner()) return
        log("video ${entry.id} terminal=$terminalStatus clips=${clipCount ?: "unknown"}")
        if (clipCount == 0) {
            // Pipeline succeeded but detected no rallies — don't vanish silently.
            return fail(
                entryId,
                AnalyzeStep.PROCESSING,
                "Analysis finished but found no rallies in this video.",
                initiatingOwner,
            )
        }
        measureMovement(entryId, terminalStatus, initiatingOwner)
        if (!sameOwner()) return
        finish(entryId, initiatingOwner)
    }

    /**
     * Picks a run up from MEASURING after the process died in it.
     */
    private suspend fun resumeMeasuring(entryId: String) {
        awaitSession()
        val initiatingOwner = currentOwnerId()
        if (currentOwnerId() != initiatingOwner) return
        if (localVideos.get(entryId) == null) return
        val status = videos.observeProcessing(entryId).first().status
        if (currentOwnerId() != initiatingOwner) return
        measureMovement(entryId, status, initiatingOwner)
        if (currentOwnerId() != initiatingOwner) return
        finish(entryId, initiatingOwner)
    }

    private fun finish(entryId: String, initiatingOwner: String?) {
        if (currentOwnerId() != initiatingOwner) return
        // Before the update below, and about the RUN, not about whether its
        // video happened to survive.
        _finishedRuns.update { it + entryId }

        localVideos.update(entryId) {
            it.copy(stage = AnalyzeStage.ANALYZED, failedStep = null, failureMessage = null)
        }
    }

    private suspend fun measureMovement(entryId: String, rowStatus: String, initiatingOwner: String?) {
        if (currentOwnerId() != initiatingOwner) return
        localVideos.update(entryId) { it.copy(stage = AnalyzeStage.MEASURING) }
        setProgress(entryId) { it.copy(pipelineProgress = null) }

        when (rowStatus) {
            VideoStatus.COMPLETED -> Unit
            VideoStatus.PROCESSING_PHASE2 -> if (!awaitPhaseTwo(entryId, initiatingOwner)) return
            VideoStatus.PHASE1_COMPLETE, FAILED_PHASE2 -> {
                // Again, because this is asked only once: a refusal ends the run without
                // its movement, and the app may have left the screen since the last step.
                awaitSession()
                if (currentOwnerId() != initiatingOwner) return
                videos.startAnalytics(entryId).onFailure {
                    log("video $entryId phase 2 not started: ${it.message}")
                    return
                }
                if (!awaitPhaseTwo(entryId, initiatingOwner)) return
            }
            else -> {
                log("video $entryId phase 2 skipped: row is $rowStatus")
                return
            }
        }

        if (currentOwnerId() != initiatingOwner) return
        runSuspendCatching {
            installCloudPoses(entryId) { p ->
                if (currentOwnerId() == initiatingOwner) {
                    setProgress(entryId) { s -> s.copy(pipelineProgress = p) }
                }
            }
        }.onFailure { log("video $entryId pose artifact not installed: ${it.message}") }
    }

    /** False when Phase 2 ended in a failure, which is logged and goes no further. */
    private suspend fun awaitPhaseTwo(entryId: String, initiatingOwner: String?): Boolean {
        var failed: String? = null
        videos.observeProcessing(entryId, awaitAnalytics = true).collect { update ->
            if (currentOwnerId() != initiatingOwner) return@collect
            setProgress(entryId) { it.copy(pipelineProgress = update.progress) }
            if (update.isFailure) failed = update.error ?: "Phase 2 failed"
        }
        if (currentOwnerId() != initiatingOwner) return false
        failed?.let { log("video $entryId phase 2 failed: $it") }
        return failed == null
    }

    private fun fail(entryId: String, step: AnalyzeStep, message: String, initiatingOwner: String?) {
        if (currentOwnerId() != initiatingOwner) return
        localVideos.update(entryId) {
            // resultSeen = false so the UI shows the result dialog for this new failure.
            it.copy(stage = AnalyzeStage.FAILED, failedStep = step, failureMessage = message, resultSeen = false)
        }
    }

    private fun setProgress(entryId: String, transform: (AnalyzeProgress) -> AnalyzeProgress) {
        _progress.update { it + (entryId to transform(it[entryId] ?: AnalyzeProgress(entryId))) }
    }
}

private fun Throwable.isDuplicateKey(): Boolean =
    generateSequence(this) { it.cause?.takeIf { c -> c !== it } }
        .any { t ->
            listOfNotNull(
                t.message,
                (t as? RestException)?.error,
                (t as? RestException)?.description,
            ).any { text ->
                text.contains("23505", ignoreCase = true) ||
                    text.contains("duplicate key", ignoreCase = true)
            }
        }

// Sentinel distinct from null so runPipeline can tell "not passed" from "signed-out null owner".
private val UNSET_OWNER: String = "\u0000__UNSET_OWNER__"

// The status start-analytics leaves behind when Phase 2 fails, and one of the two
// it accepts a (re)start from.
private const val FAILED_PHASE2 = "failed_phase2"
private const val CLIP_COUNT_ATTEMPTS = 3
private const val CLIP_COUNT_RETRY_MS = 2_000L
