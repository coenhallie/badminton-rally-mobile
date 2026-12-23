package com.badmintontracker.android.localanalysis

import android.content.Context
import android.net.Uri
import com.badmintontracker.analysis.player.PlayerTrack
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.rally.ClipWindow
import com.badmintontracker.shared.local.AnalysisMetric
import com.badmintontracker.shared.local.DeviceRunCopy
import com.badmintontracker.shared.local.DeviceRunLedger
import com.badmintontracker.shared.local.DeviceThroughputRepository
import com.badmintontracker.shared.local.LocalInferenceEngine
import com.badmintontracker.shared.local.RawCheckpoint
import com.badmintontracker.shared.local.SkeletonAction
import com.badmintontracker.shared.local.rawCheckpointKey
import com.badmintontracker.shared.local.skeletonAction
import com.badmintontracker.shared.local.LocalAnalysisCoordinator
import com.badmintontracker.shared.localvideo.DevicePhase
import com.badmintontracker.shared.localvideo.DeviceWork
import com.badmintontracker.shared.matchlist.DeviceRun
import com.badmintontracker.shared.matchlist.DeviceRunKind
import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.model.toAnalysis
import com.badmintontracker.shared.local.CloudPoseOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.InputStream
import java.net.URI

/**
 * Which handle the skeleton is played from, given what is on disk and what the
 * grant still allows.
 *
 * Pure, and separate from [LocalAnalysisRunner], so the rule can be tested
 * without an Android Context - the reason the cloud case went unnoticed is that
 * nothing could exercise this decision at all.
 *
 * Order matters and mirrors `materialise`: it returns the direct file when that
 * is readable and only copies otherwise, so the direct file is what a device
 * analysis decoded. The content grant comes last because only a cloud run
 * leaves nothing else.
 */
internal fun analysedSourceUri(
    entryUri: String,
    direct: File?,
    copy: File?,
    contentReadable: Boolean,
): String? = when {
    direct != null -> direct.toURI().toString()
    copy != null -> copy.toURI().toString()
    contentReadable -> entryUri
    else -> null
}

/** Where a local analysis has got to, per video. */
sealed interface LocalAnalysisState {
    data object Idle : LocalAnalysisState
    data class Preparing(val message: String) : LocalAnalysisState
    data class Analysing(val fraction: Float) : LocalAnalysisState
    data class Cutting(val done: Int, val total: Int) : LocalAnalysisState
    data class Done(
        val rallies: Int,
        val shuttleVisible: Int,
        val totalFrames: Int,
        val clips: List<ClipCutter.Clip>,
        val elapsedSeconds: Double,
        /** Empty unless a metric that needs pose was asked for. */
        val playerTrack: PlayerTrack,
        val fps: Double,
        /**
         * Whether this run stored a skeleton. Carried because the track can
         * be empty while the skeleton is not (the poses were found but the
         * near/far gate kept no player), and that is still a result.
         */
        val skeletonSaved: Boolean = false,
        val farTrack: PlayerTrack? = null,
    ) : LocalAnalysisState {
        /**
         * Whether the run left anything to show: a cut rally, a track or a
         * skeleton. A clips-only run on a clip with no rally in it finishes
         * with none, and must not be announced as analyzed over a row that
         * still says "Not analyzed". Decided from the run's own outcome, not
         * from the match list, which can lag a run.
         */
        val foundSomething: Boolean
            get() = clips.isNotEmpty() || playerTrack.samples.isNotEmpty() || farTrack?.samples?.isNotEmpty() == true || skeletonSaved
    }
    data class Failed(val message: String) : LocalAnalysisState
}

/**
 * Whether an on-device run is currently working on this video.
 *
 * A device run never moves LocalVideoEntry.stage, so the stage-based rules in
 * shared (isAnalysisRunning and friends) cannot see one. Any screen offering an
 * "Analyze" button has to ask this as well, or it leaves a live-looking button
 * over a run already in progress: pressing it walks the user through marking the
 * court again and then start() returns immediately, because the entry is already
 * in `running`. Twelve taps, no effect, no explanation.
 *
 * Written as an exhaustive `when` rather than a set membership test so that
 * adding a state to LocalAnalysisState fails to compile here and in
 * affordanceFor together, instead of quietly defaulting to "not running".
 */
internal fun isDeviceRunInFlight(state: LocalAnalysisState): Boolean = when (state) {
    is LocalAnalysisState.Preparing,
    is LocalAnalysisState.Analysing,
    is LocalAnalysisState.Cutting -> true
    // Failed and Done are outcomes, not work. Idle covers both "never started"
    // and "finished and forgotten after a process death".
    is LocalAnalysisState.Failed,
    is LocalAnalysisState.Done,
    LocalAnalysisState.Idle -> false
}

/**
 * This state as the shared code's own model of a run, or null when nothing is
 * happening: `Idle` and `Done` both stay in the runner's map after a run and
 * must not keep an indicator lit or a row spinning.
 *
 * The one reduction from the device pipeline's state to [DeviceWork], so the
 * chrome indicator and a list row cannot disagree about what a run is doing or
 * what it is called (shared `deviceWorkLabel` turns one into words).
 *
 * `Cutting` reports no fraction on purpose. Its `done/total` counts clips, not
 * frames, so rendering it as the analysis percentage would show the bar
 * restarting near the end of a run.
 */
internal fun toDeviceWork(entryId: String, state: LocalAnalysisState): DeviceWork? = when (state) {
    is LocalAnalysisState.Idle -> null
    is LocalAnalysisState.Done -> null
    is LocalAnalysisState.Preparing -> DeviceWork(entryId, DevicePhase.PREPARING, null, false)
    is LocalAnalysisState.Analysing -> DeviceWork(entryId, DevicePhase.ANALYSING, state.fraction, false)
    is LocalAnalysisState.Cutting -> DeviceWork(entryId, DevicePhase.CUTTING, null, false)
    is LocalAnalysisState.Failed -> DeviceWork(entryId, DevicePhase.ANALYSING, null, failed = true)
}

/**
 * A run as the match list sees it, or null when idle or done: a finished run
 * speaks through the files it left (the track, the skeleton, the clips), which
 * the list reads for itself, so a Done kept here would only say it twice.
 *
 * Exhaustive over [LocalAnalysisState] for the same reason [isDeviceRunInFlight]
 * is: a new state must fail to compile here rather than quietly vanish from the
 * list. Android has no paused run; only iOS's runner can report one.
 */
internal fun toDeviceRun(state: LocalAnalysisState): DeviceRun? = when (state) {
    is LocalAnalysisState.Preparing -> DeviceRun(DeviceRunKind.RUNNING, DevicePhase.PREPARING)
    is LocalAnalysisState.Analysing -> DeviceRun(DeviceRunKind.RUNNING, DevicePhase.ANALYSING)
    is LocalAnalysisState.Cutting -> DeviceRun(DeviceRunKind.RUNNING, DevicePhase.CUTTING)
    is LocalAnalysisState.Failed -> DeviceRun(DeviceRunKind.FAILED, message = state.message)
    is LocalAnalysisState.Idle, is LocalAnalysisState.Done -> null
}

/**
 * Runs the on-device pipeline for one video and keeps its progress.
 *
 * Held by the application rather than a ViewModel because an analysis outlives
 * the screen that starts it - at roughly 235ms a frame a one-minute clip takes
 * about seven minutes, and navigating away must not cancel it.
 *
 * Deliberately not merged into `AnalyzeCoordinator`. That drives the cloud
 * path, and the whole point of running both is that they stay separable enough
 * to compare.
 */
class LocalAnalysisRunner internal constructor(
    private val context: Context?,
    private val scope: CoroutineScope,
    private val throughput: DeviceThroughputRepository,
    private val log: (String) -> Unit = {},
    /** Signed-in account ID for shared-phone isolation; null in legacy/test wiring uses `filesDir` directly. */
    private val ownerId: (() -> String?)? = null,
    private val allowDirectFilePaths: Boolean = false,
    private val filesDirProvider: () -> File = { requireNotNull(context).filesDir },
    private val cacheDirProvider: () -> File = { requireNotNull(context).cacheDir },
    private val startService: (String) -> Unit = { text -> LocalAnalysisService.start(requireNotNull(context), text) },
    private val updateServiceText: (String) -> Unit = { text -> LocalAnalysisService.updateText(requireNotNull(context), text) },
    private val stopService: () -> Unit = { LocalAnalysisService.stop(requireNotNull(context)) },
    private val openContentStream: (String) -> InputStream? = { uri ->
        requireNotNull(context).contentResolver.openInputStream(Uri.parse(uri))
    },
    private val engineFactory: (CourtKeypoints, Boolean) -> LocalInferenceEngine = { keypoints, wantsPose ->
        val ctx = requireNotNull(context)
        AndroidLocalInferenceEngine(
            context = ctx,
            marks = keypoints.toAnalysis(),
            // Loaded only when asked for: pose roughly doubles the
            // run, so a user who wanted clips must not pay for it.
            poseModelPath = if (wantsPose) ModelCatalog.path(ctx, Model.POSE) else null,
            log = log,
        )
    },
    private val clipCutter: (File, List<ClipWindow>, File, () -> Boolean) -> List<ClipCutter.Clip> =
        { source, windows, stage, isCancelled ->
            ClipCutter().cut(source, windows, stage, isCancelled)
        },
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** Which runs are going, for the next start of the app. Null in tests that do not ask. */
    private val ledger: DeviceRunLedger? = null,
    /** Part of what a kept inference was made with, see `rawCheckpointKey`. */
    private val appBuild: String = "",
    /** Says that a run waits for the app to be opened, and takes that back. */
    private val showPaused: () -> Unit = { LocalAnalysisService.showPaused(requireNotNull(context)) },
    private val hidePaused: () -> Unit = { LocalAnalysisService.hidePaused(requireNotNull(context)) },
) {
    constructor(
        context: Context,
        scope: CoroutineScope,
        throughput: DeviceThroughputRepository,
        log: (String) -> Unit = {},
        ownerId: (() -> String?)? = null,
        allowDirectFilePaths: Boolean = false,
        ledger: DeviceRunLedger,
        appBuild: String,
    ) : this(
        context = context,
        scope = scope,
        throughput = throughput,
        log = log,
        ownerId = ownerId,
        allowDirectFilePaths = allowDirectFilePaths,
        filesDirProvider = { context.filesDir },
        cacheDirProvider = { context.cacheDir },
        ledger = ledger,
        appBuild = appBuild,
    )

    private val jobsLock = Any()

    /** One run of one video. [job] is set before the run can be found. */
    private class Run(val owner: String?) {
        lateinit var job: Job
    }

    /**
     * Which analyses are in flight, by entry.
     *
     * Tracked separately from [states] because the state is what the UI reads
     * and it moves through Preparing, Analysing and Cutting; "is anything
     * running" is a different question and the service's lifetime depends on
     * getting it right rather than on matching a particular state.
     *
     * A run that is no longer the one listed here was stopped, or its account
     * signed out. It may take seconds to notice, and must not write a state or
     * a file in that time: the entry may already be another run's.
     */
    private val runs = mutableMapOf<String, Run>()

    /** Android ended the service under a run, which waits for the app to be opened. See [onServiceTimeout]. */
    private var outOfServiceTime = false

    /**
     * Serializes queued device runs so multiple videos never compete for RAM,
     * ONNX sessions, and hardware MediaCodec instances simultaneously.
     */
    private val runMutex = Mutex()

    private fun currentRootFor(owner: String?): File? =
        if (ownerId == null) filesDirProvider()
        else AnalysisFiles.accountRoot(filesDirProvider(), owner)

    private fun currentRoot(): File? = currentRootFor(ownerId?.invoke())

    private fun isOwnerStillCurrent(runOwner: String?): Boolean =
        ownerId == null || ownerId.invoke() == runOwner

    private fun isRunValid(entryId: String, run: Run): Boolean =
        synchronized(jobsLock) { runs[entryId] === run } && isOwnerStillCurrent(run.owner)

    private fun tracksStore(): PlayerTrackStore? = currentRoot()?.let(::PlayerTrackStore)
    private fun skeletonsStore(): SkeletonStore? = currentRoot()?.let(::SkeletonStore)

    /**
     * The track to draw for this entry: the cloud's if there is one, else this
     * phone's.
     *
     * Cloud wins, and silently. It comes from a large model on a GPU and
     * carries both players, so it is strictly the better track; a picker
     * between the two would be a third selector on a screen that already has
     * panel tabs and a player toggle. See the design's 3 and 10.
     */
    fun storedTrack(entryId: String): PlayerTrackStore.Stored? {
        val tracks = tracksStore() ?: return null
        return tracks.load(entryId, TrackSource.CLOUD) ?: tracks.load(entryId, TrackSource.LOCAL)
    }

    fun hasStoredTrack(entryId: String): Boolean {
        val tracks = tracksStore() ?: return false
        return tracks.has(entryId, TrackSource.CLOUD) || tracks.has(entryId, TrackSource.LOCAL)
    }

    /** The clips from an earlier run, for the same reason. */
    fun storedClips(entryId: String): List<ClipCutter.Clip> =
        tracksStore()?.loadClips(entryId).orEmpty()

    /** The cloud's skeleton if there is one, else this phone's. See [storedTrack]. */
    fun storedSkeleton(entryId: String, source: TrackSource? = null): SkeletonStore.Stored? {
        val skeletons = skeletonsStore() ?: return null
        if (source != null) return skeletons.load(entryId, source)
        return skeletons.load(entryId, TrackSource.CLOUD) ?: skeletons.load(entryId, TrackSource.LOCAL)
    }

    fun hasStoredSkeleton(entryId: String): Boolean {
        val skeletons = skeletonsStore() ?: return false
        return skeletons.has(entryId, TrackSource.CLOUD) || skeletons.has(entryId, TrackSource.LOCAL)
    }

    /**
     * Store what a cloud analysis produced for this entry.
     *
     * Writes into [TrackSource.CLOUD], which is what keeps `skeletonAction` -
     * "a completed run is the new truth for its entry" - from being able to
     * delete it on the next rally-only device run.
     *
     * The caller has already decoded and selected off the main thread; this is
     * two file writes.
     */
    fun saveCloudAnalysis(entryId: String, outcome: CloudPoseOutcome): Boolean {
        val currentOwner = ownerId?.invoke()
        val root = currentRootFor(currentOwner) ?: return false
        return saveCloudAnalysisIntoRoot(root, currentOwner, entryId, outcome)
    }

    /**
     * Store what a cloud analysis produced for [entryId] under [ownerId]'s
     * storage root, refusing to write if [ownerId] is no longer the active
     * account so an in-flight download can never cross-contaminate another user.
     */
    fun saveCloudAnalysis(ownerId: String, entryId: String, outcome: CloudPoseOutcome): Boolean {
        if (!isOwnerStillCurrent(ownerId)) return false
        val root = currentRootFor(ownerId) ?: return false
        return saveCloudAnalysisIntoRoot(root, ownerId, entryId, outcome)
    }

    private fun saveCloudAnalysisIntoRoot(
        root: File,
        expectedOwner: String?,
        entryId: String,
        outcome: CloudPoseOutcome,
    ): Boolean = runCatching {
        if (!isOwnerStillCurrent(expectedOwner)) return false
        if (outcome.selections.none { it.track.samples.isNotEmpty() }) return false
        SkeletonStore(root).saveAll(
            entryId = entryId,
            source = TrackSource.CLOUD,
            selections = outcome.selections,
            fps = outcome.fps,
            videoWidth = outcome.videoWidth,
            videoHeight = outcome.videoHeight,
            marks = outcome.marks,
        )
        if (!isOwnerStillCurrent(expectedOwner)) return false
        val tracks = PlayerTrackStore(root)
        tracks.saveAll(entryId, TrackSource.CLOUD, outcome.selections, outcome.fps, outcome.replayData)
        if (!isOwnerStillCurrent(expectedOwner)) return false
        tracks.load(entryId, TrackSource.CLOUD) != null
    }.getOrDefault(false)

    /**
     * The video the analysis actually decoded, as a URI the player can open, or
     * null when it is genuinely not reachable any more.
     *
     * A skeleton is indexed by the frames of ONE file, so this is not "find any
     * copy of the video". A copy made by another app may be re-encoded and
     * would not share the analysed frames.
     *
     * Returns a URI rather than a File because the two pipelines leave
     * different handles. A device run copies a gallery pick into `local-sources`
     * and decodes that. A CLOUD run copies nothing - it streams the upload
     * straight from the gallery grant - so its only handle is the entry's own
     * `content://` URI, which is not a File at all. Resolving to a File
     * therefore always failed for a cloud analysis, and the panel told the
     * coach the video was "no longer on this phone" while it sat in their
     * gallery. ExoPlayer opens either scheme.
     */
    fun analysedSource(entryId: String, videoUri: String): String? {
        val root = currentRoot()
        return analysedSourceUri(
            entryUri = videoUri,
            direct = resolveAllowedDirectFile(videoUri, root)?.takeIf { it.isFile && it.canRead() },
            copy = if (isSafeEntryId(entryId)) {
                root?.let {
                    resolveContainedChild(File(it, "local-sources"), "$entryId.mp4")
                        .takeIf { f -> f.isFile && f.length() > 0 }
                }
            } else {
                null
            },
            contentReadable = canOpenContent(videoUri),
        )
    }

    /**
     * Whether the picker's grant on [videoUri] still opens.
     *
     * Asked rather than assumed: `VideoIntake` takes a persistable read
     * permission, but the user can revoke it, and the gallery item itself can
     * be deleted. Opening a descriptor is the only honest test, and it is one
     * cheap call on a screen that is being opened, not per frame.
     */
    private fun canOpenContent(videoUri: String): Boolean = runCatching {
        val ctx = context ?: return@runCatching false
        val uri = Uri.parse(videoUri)
        if (uri.scheme != "content") return@runCatching false
        ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

    private val states = MutableStateFlow<Map<String, LocalAnalysisState>>(emptyMap())
    val state: StateFlow<Map<String, LocalAnalysisState>> = states

    fun stateFor(entryId: String): LocalAnalysisState =
        states.value[entryId] ?: LocalAnalysisState.Idle

    fun start(
        entryId: String,
        videoUri: String,
        keypoints: CourtKeypoints,
        metrics: Set<AnalysisMetric> = setOf(AnalysisMetric.RALLY_CLIPS),
    ) {
        requireSafeEntryId(entryId)
        val runOwner = ownerId?.invoke()
        val runRoot = currentRootFor(runOwner)
        if (runRoot == null) {
            set(entryId, LocalAnalysisState.Failed("Sign in to analyze videos on this device"))
            return
        }
        val run = Run(runOwner)
        val shouldStartService: Boolean
        synchronized(jobsLock) {
            if (entryId in runs) return
            shouldStartService = runs.isEmpty()
            run.job = scope.launch(workDispatcher, start = CoroutineStart.LAZY) {
                try {
                    runMutex.withLock {
                        ensureActive()
                        if (!isRunValid(entryId, run)) return@withLock

                        val tracks = PlayerTrackStore(runRoot)
                        val skeletons = SkeletonStore(runRoot)

                        val started = System.currentTimeMillis()
                        setIfValid(entryId, run, LocalAnalysisState.Preparing("Copying video"))
                        if (isRunValid(entryId, run)) updateServiceText("Preparing")
                        // MediaExtractor and MediaMetadataRetriever both want a real
                        // path, and a gallery pick is a content:// URI whose backing
                        // file the app cannot open directly.
                        val local = materialise(videoUri, entryId, runRoot)

                        ensureActive()
                        if (!isRunValid(entryId, run)) return@withLock

                        setIfValid(entryId, run, LocalAnalysisState.Analysing(0f))
                        if (isRunValid(entryId, run)) updateServiceText("Analyzing")
                        val wantsPose = metrics.any { it.needsPose }
                        val inferenceStarted = System.currentTimeMillis()
                        val checkpoint = RawCheckpoint(
                            file = RawCheckpointFile(AnalysisFiles.checkpoint(runRoot, entryId)),
                            key = rawCheckpointKey(
                                keypoints, wantsPose, local.length(), ModelCatalog.VERSION, appBuild,
                            ),
                            log = log,
                        )
                        val outcome = LocalAnalysisCoordinator(
                            engine = engineFactory(keypoints, wantsPose),
                            log = log,
                            checkpoint = checkpoint,
                        ).analyze(local.path, keypoints) { f ->
                            setIfValid(entryId, run, LocalAnalysisState.Analysing(f))
                        }
                        ensureActive()
                        if (!isRunValid(entryId, run)) return@withLock

                        val inferenceMs = (System.currentTimeMillis() - inferenceStarted).toDouble()
                        val result = outcome.getOrElse { err ->
                            if (err is CancellationException) throw err
                            setIfValid(entryId, run, LocalAnalysisState.Failed(failureMessage(err)))
                            return@withLock
                        }

                        // What this phone actually managed, so the next estimate is
                        // its own rather than a reference device's. Not when an earlier
                        // run's inference was read back, which took a second.
                        val frames = result.result.totalFrames
                        if (frames > 0 && !result.inferenceReused && isRunValid(entryId, run)) {
                            val perFrame = inferenceMs / frames
                            throughput.record(
                                // Pose and base share one decode pass, so the split is
                                // the ratio the two models were measured at rather than
                                // something this run can separate.
                                baseMsPerFrame = if (wantsPose) perFrame * BASE_SHARE else perFrame,
                                poseMsPerFrame = if (wantsPose) perFrame * (1 - BASE_SHARE) else null,
                                cutMsPerClipSecond = null,
                            )
                        }

                        ensureActive()
                        if (!isRunValid(entryId, run)) return@withLock

                        // Written before the clips are cut, which is minutes of work:
                        // a track that survived the analysis should not be lost to a
                        // failure in the step after it.
                        if (result.selections.any { it.track.samples.isNotEmpty() }) {
                            tracks.saveAll(entryId, TrackSource.LOCAL, result.selections, result.result.fps, result.replayData)
                        }

                        // Kept only for the latest run that asked for it: a run that
                        // did not ask for a skeleton, or asked but found nobody,
                        // removes the previous one, so what the detail offers always
                        // belongs to the latest run and a coach who declined it stops
                        // paying for it. Unlike the track above, which overwrites but
                        // never deletes, a skeleton this run does not want is deleted
                        // outright - see skeletonAction's KDoc for why. Written here,
                        // before the clips, for the same reason the track is. If the
                        // save throws, the outer catch turns it into Failed: a skeleton
                        // the coach asked for that could not be written is a failed
                        // run, not a silent omission.
                        val skeleton = skeletonAction(metrics, result.selections.firstOrNull { it.poses.isNotEmpty() }?.poses.orEmpty())
                        when (skeleton) {
                            SkeletonAction.SAVE ->
                                skeletons.saveAll(
                                    entryId, TrackSource.LOCAL, result.selections, result.result.fps,
                                    result.videoWidth, result.videoHeight, keypoints.toAnalysis(),
                                )
                            SkeletonAction.DELETE -> skeletons.delete(entryId)
                        }

                        ensureActive()
                        if (!isRunValid(entryId, run)) return@withLock

                        val windows = if (AnalysisMetric.RALLY_CLIPS in metrics) result.clipWindows else emptyList()
                        setIfValid(entryId, run, LocalAnalysisState.Cutting(0, windows.size))
                        if (windows.isNotEmpty() && isRunValid(entryId, run)) {
                            updateServiceText("Cutting ${windows.size} clips")
                        }
                        val clips = if (AnalysisMetric.RALLY_CLIPS in metrics) {
                            tracks.replaceClips(entryId) { stage ->
                                val cut = if (windows.isEmpty()) {
                                    emptyList()
                                } else {
                                    clipCutter(local, windows, stage) {
                                        !coroutineContext.isActive || !isRunValid(entryId, run)
                                    }
                                }
                                if (!coroutineContext.isActive || !isRunValid(entryId, run)) {
                                    throw CancellationException("local analysis cancelled")
                                }
                                cut
                            }
                        } else emptyList()

                        ensureActive()
                        if (!isRunValid(entryId, run)) return@withLock

                        // Everything made of it is on disk now.
                        checkpoint.clear()

                        setIfValid(
                            entryId,
                            run,
                            LocalAnalysisState.Done(
                                rallies = result.result.rallies.size,
                                shuttleVisible = result.result.shuttlePositions.count { it.value.visible },
                                totalFrames = result.result.totalFrames,
                                clips = clips,
                                elapsedSeconds = (System.currentTimeMillis() - started) / 1000.0,
                                playerTrack = result.playerTrack,
                                fps = result.result.fps,
                                skeletonSaved = skeleton == SkeletonAction.SAVE,
                                farTrack = result.selections.firstOrNull { it.side == CourtSide.FAR }?.track,
                            ),
                        )
                        log("local analysis done: ${clips.size} clips in ${(System.currentTimeMillis() - started) / 1000}s")
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Throwable) {
                    // Errors too. Running out of memory is the likely one here, and
                    // it unwinds to a run that has let go of everything it held;
                    // uncaught it would end the app, and any other run with it.
                    setIfValid(entryId, run, LocalAnalysisState.Failed(failureMessage(e)))
                    log("local analysis failed: $e")
                } finally {
                    release(entryId, run)
                }
            }
            runs[entryId] = run
            ledger?.begin(runOwner, entryId)
        }

        setIfValid(entryId, run, LocalAnalysisState.Preparing("Queued"))
        // Held for as long as anything is in flight, and released in a finally
        // so a crash cannot strand a wake lock until reboot. Only start the
        // service on the empty -> non-empty transition so queuing a second
        // video never resets the active notification back to "Preparing".
        if (shouldStartService && isRunValid(entryId, run)) {
            try {
                startService("Preparing")
            } catch (e: Throwable) {
                run.job.cancel()
                if (e is CancellationException) {
                    clearState(entryId, run)
                    release(entryId, run)
                    throw e
                }
                setIfValid(entryId, run, LocalAnalysisState.Failed(failureMessage(e)))
                log("local analysis service start failed: $e")
                release(entryId, run)
                return
            }
        }

        if (isRunValid(entryId, run)) {
            run.job.start()
        } else {
            // Stopped while the service was starting. An unstarted LAZY job never
            // runs its finally block, so what it would have released is released
            // here.
            run.job.cancel()
            clearState(entryId, run)
            release(entryId, run)
        }
    }

    /**
     * Takes [run] off the list, if it is still on it, and lets the phone sleep when
     * no other is left: two videos analysed back to back share one service, and
     * stopping on the first would drop the wake lock under the second.
     */
    private fun release(entryId: String, run: Run) {
        val nothingLeft = synchronized(jobsLock) {
            if (runs[entryId] === run) {
                runs.remove(entryId)
                ledger?.end(run.owner, entryId)
            }
            runs.isEmpty()
        }
        if (nothingLeft) endService()
    }

    private fun endService() {
        val wasPaused = synchronized(jobsLock) { outOfServiceTime.also { outOfServiceTime = false } }
        if (wasPaused) hidePaused()
        stopService()
    }

    /**
     * Stops this video's run at once, as far as anyone can see: the work itself ends
     * at the next frame it looks up from. An inference that was already complete is
     * kept, so analyzing the video again picks it up.
     */
    fun cancel(entryId: String) {
        val run: Run
        val nothingLeft: Boolean
        synchronized(jobsLock) {
            run = runs.remove(entryId) ?: return
            ledger?.end(run.owner, entryId)
            states.update { it - entryId }
            nothingLeft = runs.isEmpty()
        }
        run.job.cancel()
        if (nothingLeft) endService()
    }

    /** Cancels all active on-device runs and drops in-memory state (sign-out, account switch). */
    fun cancelAll() {
        val toCancel: List<Job>
        synchronized(jobsLock) {
            toCancel = runs.values.map { it.job }
            runs.forEach { (entryId, run) -> ledger?.end(run.owner, entryId) }
            runs.clear()
            states.value = emptyMap()
        }
        toCancel.forEach { it.cancel() }
        endService()
    }

    /**
     * Android allows this work six hours a day in the background, then ends the
     * service that holds the phone awake.
     *
     * Nothing is cancelled. The system freezes the app some time after this and
     * thaws it, on the frame it was on, when it is opened. That is what the notice
     * asks for: opening the app is also what gives the service its hours back.
     */
    fun onServiceTimeout() {
        val waiting = synchronized(jobsLock) { runs.isNotEmpty().also { outOfServiceTime = it } }
        stopService()
        if (waiting) showPaused()
        log("local analysis: out of background time${if (waiting) ", waiting for the app to be opened" else ""}")
    }

    /** The app is on screen again: a run that [onServiceTimeout] left waiting gets its service back. */
    fun onAppForegrounded() {
        val waiting = synchronized(jobsLock) {
            (outOfServiceTime && runs.isNotEmpty()).also { outOfServiceTime = false }
        }
        if (!waiting) return
        hidePaused()
        // Without it the run still goes on, for as long as the app is on screen.
        runCatching { startService("Analyzing") }
            .onFailure { log("local analysis: could not get the service back: $it") }
    }

    /**
     * Says which of [entryIds] an earlier start of the app was analyzing when it was
     * closed. Otherwise the match reads as if it had never been asked for.
     */
    fun reportInterrupted(entryIds: Set<String>) {
        val owner = ownerId?.invoke()
        if (ownerId != null && owner == null) return
        val lost = ledger?.takeInterrupted(owner, entryIds).orEmpty()
        if (lost.isEmpty()) return
        log("local analysis: ${lost.size} runs were lost with the app")
        states.update { now ->
            lost.filter { it !in now }.associateWith { LocalAnalysisState.Failed(DeviceRunCopy.INTERRUPTED) } + now
        }
    }

    private fun failureMessage(e: Throwable): String =
        if (e is OutOfMemoryError) DeviceRunCopy.OUT_OF_MEMORY
        else e.message ?: e::class.simpleName ?: "analysis failed"

    /** Drops settled (done/failed) in-memory states on sign-out so a later account never sees them. */
    fun clearSettled() = states.update { map -> map.filterValues(::isDeviceRunInFlight) }

    private companion object {
        /**
         * Base's share of a combined run, from the measured 235ms against
         * pose's 230ms. One timer cannot separate two models sharing a decode
         * pass, so the split is applied rather than observed.
         */
        const val BASE_SHARE = 0.51
    }

    private fun set(entryId: String, s: LocalAnalysisState) =
        states.update { it + (entryId to s) }

    private fun setIfValid(entryId: String, run: Run, s: LocalAnalysisState) {
        synchronized(jobsLock) {
            if (runs[entryId] === run && isOwnerStillCurrent(run.owner)) {
                states.update { it + (entryId to s) }
            }
        }
    }

    private fun clearState(entryId: String, run: Run) {
        synchronized(jobsLock) {
            if (runs[entryId] === run) states.update { it - entryId }
        }
    }

    /**
     * Resolves a direct local file path if [videoUri] is a `file:` URI or plain
     * absolute path AND is canonically contained within [root] or the app cache
     * directory (unless [allowDirectFilePaths] is enabled for tests).
     */
    private fun resolveAllowedDirectFile(videoUri: String, root: File?): File? {
        val path = when {
            videoUri.startsWith("file:", ignoreCase = true) -> {
                val parsed = runCatching { URI(videoUri) }.getOrNull()
                if (parsed != null) {
                    if (!parsed.authority.isNullOrEmpty()) return null
                    parsed.path?.takeIf { it.isNotBlank() } ?: return null
                } else {
                    videoUri.substringAfter(':').removePrefix("//").takeIf { it.startsWith("/") }
                        ?: return null
                }
            }
            videoUri.startsWith("/") && !videoUri.contains("://") && !videoUri.contains(':') -> videoUri
            else -> return null
        }
        val direct = runCatching { File(path).canonicalFile }.getOrNull() ?: return null
        val allowed = allowDirectFilePaths ||
            (root != null && isAllowedInRoot(direct, root)) ||
            isContainedIn(direct, cacheDirProvider())
        return if (allowed) direct else null
    }

    private fun isAllowedInRoot(direct: File, root: File): Boolean {
        if (!isContainedIn(direct, root)) return false
        if (ownerId != null && root.canonicalFile == filesDirProvider().canonicalFile) {
            if (isContainedIn(direct, File(filesDirProvider(), "users"))) return false
        }
        return true
    }

    /**
     * Resolves a video handle for media APIs.
     *
     * Only `content://` URIs (copied into `root/local-sources`) and `file://`
     * paths canonically inside [root] or the app's cache directory are accepted
     * in production. Arbitrary direct file paths require the explicit
     * [allowDirectFilePaths] test seam.
     */
    internal fun materialise(videoUri: String, entryId: String, root: File): File {
        requireSafeEntryId(entryId)
        if (!videoUri.startsWith("content://", ignoreCase = true)) {
            val direct = resolveAllowedDirectFile(videoUri, root)
                ?: throw SecurityException("Direct file path outside app storage or unsupported URI scheme")
            require(direct.isFile && direct.canRead()) { "Video file is missing or unreadable" }
            return direct
        }
        val out = resolveContainedChild(File(root, "local-sources"), "$entryId.mp4")
        // Present means whole: copyAtomicallyFrom is the only thing that creates
        // it. "Exists and is not empty" used to be the test, and a copy of a 2GB
        // match killed partway passed it, so every later run analysed the first
        // part of the match without complaint. The length is still checked for
        // the one case that predates this: a build before it could leave an empty
        // file behind, and that one at least is recognisable.
        if (out.isFile && out.length() > 0) return out
        openContentStream(videoUri)
            ?.use { out.copyAtomicallyFrom(it) }
            ?: error("Video file is missing or access was revoked")
        return out
    }

    private fun isContainedIn(candidate: File, dir: File): Boolean {
        val basePath = dir.canonicalFile.path
        val prefix = if (basePath.endsWith(File.separator)) basePath else basePath + File.separator
        return candidate.canonicalFile.path.startsWith(prefix)
    }
}
