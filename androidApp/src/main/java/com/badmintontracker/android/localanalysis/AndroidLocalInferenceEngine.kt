package com.badmintontracker.android.localanalysis

import android.app.ActivityManager
import android.content.Context
import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.player.FarCourtRecovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraMotionTracker
import com.badmintontracker.analysis.raw.RawBox
import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.raw.RawHeader
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.raw.RawInferenceCodec
import com.badmintontracker.analysis.raw.RawKeypoint
import com.badmintontracker.analysis.raw.RawPerson
import com.badmintontracker.analysis.raw.RawShuttle
import com.badmintontracker.shared.local.LocalInferenceEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// The three CPU sessions run sequentially on each batch, but their arenas
// retain the high-water allocation concurrently. Release temporary storage
// between calls on constrained devices, at the cost of extra allocator work.
internal fun useInferenceArena(lowRam: Boolean, totalBytes: Long): Boolean =
    !lowRam && totalBytes > 3L * 1024 * 1024 * 1024

/**
 * The Android platform layer: decode, run models, emit raw output.
 *
 * Satisfies the whole of section 5.1's contract and nothing beyond it. It
 * computes no metric, assigns no player_id and decides no rally boundary -
 * those live in `:analysis`, which this device calls directly because
 * `androidApp` is Kotlin.
 *
 * What it emits is section 5.2's contract exactly: the **unfiltered** TrackNet
 * peak per frame, plus the detector's boxes. Not a filtered or fused track -
 * the cloud derives two different tracks from these, its filtered track from
 * raw TrackNet and its fusion track from TrackNet with YOLO as fallback, and
 * collapsing them here would make one of the two rally detectors read the
 * wrong input.
 *
 * The initial full-frame models share one decode pass. Decode and colour conversion are about
 * a third of the per-frame cost, so running any of them separately would pay
 * that again.
 */
class AndroidLocalInferenceEngine(
    private val context: Context,
    /**
     * Stop after this many frames. For bounded measurement on a device only:
     * a partial track silently produces rallies for part of a match, so
     * production must never set it.
     */
    private val maxFrames: Int = Int.MAX_VALUE,
    /**
     * Pose model path, or null for Phase 1 only.
     *
     * Opt-in because
     * it roughly triples the per-frame cost: 235ms for Phase 1 against about
     * 230ms more for `yolo26n-pose` at 960. A caller that only wants rallies
     * must not pay for a player track it will not read.
     */
    private val poseModelPath: String? = null,
    private val marks: CourtKeypoints? = null,
    /** Where the pass says what it did beyond its result, for logcat. */
    private val log: (String) -> Unit = {},
) : LocalInferenceEngine {

    override suspend fun run(
        videoPath: String,
        markingTimeS: Double?,
        onProgress: (Float) -> Unit,
    ): RawInference = withContext(Dispatchers.Default) {
        val file = File(videoPath)
        require(file.isFile) { "no such video: $videoPath" }

        val source = VideoFrameSource(file)
        val meta = source.metadata()

        val detections = HashMap<Int, List<com.badmintontracker.analysis.shuttle.ShuttleDetection>>()
        val people = HashMap<Int, List<RawPerson>>()
        // The container's presentation time per frame. RawFrame.timestamp used
        // to be i / fps, which VideoFrameSource's own KDoc says is wrong on a
        // variable-frame-rate source; a skeleton drawn over playback is where
        // that would show.
        val timestamps = HashMap<Int, Double>()
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
        val useArena = useInferenceArena(manager.isLowRamDevice, memory.totalMem)
        val isCancelled: () -> Boolean = { !coroutineContext.isActive }
        // Compute TrackNet's median background BEFORE loading any ONNX sessions
        // so the ~130 MB flat sample buffer can be GC'd before native weights
        // and execution arenas are allocated.
        val background = TrackNetRunner.computeBackground(source, isCancelled = isCancelled)
        ensureActive()
        poseModelPath?.let { PoseRunner(it, useCpuArena = useArena) }.use { pose ->
            val share = if (pose != null && marks != null) .7f else 1f
            // Design 2026-09-27-camera-motion-design.md §5.5: follow the camera only
            // when there is a player track for it to correct, and only when the
            // marks' moment is known, since the tracker's reference frame is the
            // one the marks were drawn on.
            val camera = if (pose != null && markingTimeS != null) {
                CameraMotionTracker(markingTimeS, meta.width, meta.height)
            } else {
                null
            }
            val luma = LumaPlane()
            // Cleared on the first failure. A tracker failure never fails the run
            // (§5.5): the frames it did not reach read as camera lost, and a pass
            // that never reached the marking frame keeps the fixed marks.
            var following = camera != null
            val track = DetectorRunner(context, useCpuArena = useArena).use { detector ->
                TrackNetRunner(context, source, useCpuArena = useArena).track(
                    sourceWidth = meta.width,
                    sourceHeight = meta.height,
                    maxFrames = maxFrames,
                    onProgress = { onProgress(it * share) },
                    precomputedBackground = background,
                    isCancelled = isCancelled,
                    onFrame = { index, seconds, image ->
                        timestamps[index] = seconds
                        if (camera != null && following && camera.wants(seconds)) {
                            following = follow(camera, luma, seconds, image, meta)
                        }
                        val found = detector.detect(image)
                        if (found.isNotEmpty()) detections[index] = found
                        // Same frame, same decode. Emitted raw: which person is
                        // the near player, and where they stand on the court,
                        // are :analysis decisions.
                        pose?.detect(index, image)?.people?.let { found ->
                            if (found.isNotEmpty()) {
                                people[index] = found.map { person ->
                                    RawPerson(
                                        box = RawBox(
                                            classId = 0,
                                            confidence = person.boxConfidence,
                                            x1 = 0f, y1 = 0f, x2 = 0f, y2 = 0f,
                                        ),
                                        keypoints = person.keypoints.mapIndexed { k, point ->
                                            RawKeypoint(
                                                point.x.toFloat(),
                                                point.y.toFloat(),
                                                person.keypointConfidence[k],
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
            val frameCount = minOf(meta.frameCount, if (maxFrames == Int.MAX_VALUE) meta.frameCount else maxFrames)

            // Every decoded frame gets a record, present or absent. A sparse frame
            // list would make the rally detectors' frame arithmetic wrong, since
            // they index by position rather than by key.
            val frames = (0 until frameCount).map { i ->
                val s = track[i]
                RawFrame(
                    frame = i,
                    timestamp = timestamps[i] ?: if (meta.fps > 0) i / meta.fps else 0.0,
                    shuttle = s?.let {
                        RawShuttle(it.x.toFloat(), it.y.toFloat(), if (it.visible) 1f else 0f, it.visible)
                    },
                    // class 2 is the shuttle, the only class the fusion reads.
                    boxes = detections[i].orEmpty().map {
                        RawBox(
                            classId = 2,
                            confidence = it.confidence.toFloat(),
                            x1 = it.x.toFloat(), y1 = it.y.toFloat(),
                            x2 = it.x.toFloat(), y2 = it.y.toFloat(),
                        )
                    },
                    persons = people[i].orEmpty(),
                )
            }

            val raw = RawInference(
                header = RawHeader(
                    version = RawInferenceCodec.VERSION,
                    fps = meta.fps,
                    totalFrames = frameCount,
                    videoWidth = meta.width,
                    videoHeight = meta.height,
                    modelVersion = ModelCatalog.VERSION,
                ),
                frames = frames,
                camera = camera?.let { finish(it) },
            )
            if (pose == null || marks == null) return@use raw
            val recovery = FarCourtRecovery(raw, marks)
            if (!recovery.needed) return@use raw
            try {
                source.forEachFrame(frameCount, isCancelled = isCancelled) { index, seconds, image ->
                    ensureActive()
                    if (index % 10 == 0) onProgress(share + .299f * index / frameCount)
                    val crop = recovery.cropFor(index, seconds) ?: return@forEachFrame
                    recovery.accept(index, seconds, pose.detect(index, image, crop).people)
                }
                recovery.result()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Far-court pass failed, keeping full-frame poses: $e")
                raw
            }
        }
    }

    /**
     * Offers one sampled frame to [camera]; false once following has to stop.
     *
     * The frame is the decoder's visible picture of the container's size
     * (`visibleRegion`): a 1920x1088 buffer holding 1080p is followed, and a
     * picture of some other size stops following rather than being rescaled.
     */
    private fun follow(
        camera: CameraMotionTracker,
        luma: LumaPlane,
        seconds: Double,
        image: android.media.Image,
        meta: VideoFrameSource.Metadata,
    ): Boolean = try {
        camera.offer(
            seconds,
            luma.downsample(image, meta.width, meta.height, camera.trackerWidth, camera.trackerHeight),
        )
        true
    } catch (e: Exception) {
        log("camera: stopped following at ${seconds}s: $e")
        false
    }

    private fun finish(camera: CameraMotionTracker): CameraMotion? {
        val motion = try {
            camera.finish()
        } catch (e: Exception) {
            log("camera: could not finish: $e")
            null
        }
        log(
            "camera: ${camera.acceptedSamples} samples followed, ${camera.droppedSamples} dropped" +
                if (motion == null) ", no marking frame followed, the fixed marks apply" else "",
        )
        return motion
    }
}
