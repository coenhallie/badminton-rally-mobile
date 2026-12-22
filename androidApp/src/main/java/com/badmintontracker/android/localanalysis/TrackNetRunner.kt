package com.badmintontracker.android.localanalysis

import android.content.Context
import com.badmintontracker.analysis.shuttle.MAX_BACKGROUND_SAMPLES
import com.badmintontracker.analysis.shuttle.ShuttleSample
import com.badmintontracker.analysis.shuttle.heatmapToCoord
import com.badmintontracker.analysis.shuttle.medianBackgroundInto

/**
 * The shuttle track, produced the way production produces it.
 *
 * Port of `TrackNetInference.track_video` (`inference.py:145-192`). Three
 * stages, and design section 5.4 is explicit that an earlier draft omitted all
 * three and that none is optional:
 *
 *  1. A median background over sampled frames, not the first frame. A median
 *     removes everything that moves; one frame contains a player mid-swing.
 *  2. Blob detection with an area filter and a weighted centroid, not an
 *     argmax. That lives in `:analysis` as `heatmapToCoord`, ported and held
 *     to production by golden vectors.
 *  3. InpaintNet gap-filling over the finished trajectory. **Not run**, here
 *     or on iOS. It is trajectory-level rather than frame-level, so it would
 *     be a runner of its own; the pipeline design's section 6.3 records why
 *     there is not one - it filled zero frames on both measured videos, and
 *     production's own PyTorch path fills zero too. The graph is still exported
 *     and still tested, but not shipped: `testOnlyModels` in
 *     androidApp/build.gradle.kts says where it lives now.
 */
class TrackNetRunner(
    private val context: Context,
    private val source: VideoFrameSource,
    private val useCpuArena: Boolean = true,
) {
    companion object {
        const val WIDTH = 512
        const val HEIGHT = 288

        /** 8 sequence frames plus one background frame, 3 channels each. */
        const val SEQ_LEN = 8
        const val CHANNELS = (SEQ_LEN + 1) * 3

        private const val PLANE = WIDTH * HEIGHT

        /**
         * The ceiling this pass reports, never 1.0.
         *
         * `LocalInferenceEngine.run` takes a fraction in [0, 1) because
         * completion is the coordinator's to report after the analysis that
         * FOLLOWS inference. Reaching 1.0 on the last full sequence left the
         * bar sitting finished through rally detection and clip cutting;
         * `LocalAnalysisCoordinator`'s own `coerceAtMost` hid it from the
         * screen but not from any other caller of this runner. iOS's
         * `TrackNetRunner.mainPassProgress` clamps at the same number, so the
         * two platforms agree on the value and not only on the behaviour.
         */
        private const val MAX_PROGRESS = 0.999f

        /**
         * The median background plane, already scaled to [0,1] and in CHW.
         *
         * Sampled into one contiguous flat [ByteArray] and reduced via
         * [medianBackgroundInto] (eliminating 300 boxed per-frame arrays and
         * matching iOS). Computed before native ONNX sessions are loaded so
         * the temporary sample buffer can be reclaimed before model weights
         * and arenas are allocated.
         */
        fun computeBackground(
            source: VideoFrameSource,
            maxSamples: Int = MAX_BACKGROUND_SAMPLES,
            isCancelled: () -> Boolean = { false },
        ): FloatArray {
            val total = source.frameCount()
            val planned = minOf(total, maxSamples)
            require(planned > 0) { "no frames sampled for the background" }
            val frameLength = PLANE * 3
            val flatSamples = ByteArray(planned * frameLength)
            var sampledCount = 0
            var rgb = ByteArray(0)
            var pixels = IntArray(0)
            source.forEachBackgroundSample(maxSamples = maxSamples, isCancelled = isCancelled) { bitmap ->
                if (sampledCount >= planned) return@forEachBackgroundSample
                val count = bitmap.width * bitmap.height
                if (pixels.size < count) pixels = IntArray(count)
                if (rgb.size < count * 3) rgb = ByteArray(count * 3)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                for (i in 0 until count) {
                    val p = pixels[i]
                    rgb[i * 3] = ((p shr 16) and 0xFF).toByte()
                    rgb[i * 3 + 1] = ((p shr 8) and 0xFF).toByte()
                    rgb[i * 3 + 2] = (p and 0xFF).toByte()
                }
                FramePreprocessor.resize(
                    src = rgb,
                    srcW = bitmap.width,
                    srcH = bitmap.height,
                    dst = flatSamples,
                    dstW = WIDTH,
                    dstH = HEIGHT,
                    dstOffset = sampledCount * frameLength,
                )
                sampledCount++
            }
            require(sampledCount > 0) { "no frames sampled for the background" }
            return reduceFlatBackground(flatSamples, sampledCount, WIDTH, HEIGHT)
        }
    }

    /**
     * @param sourceWidth source-video pixels, used only to scale the result
     *   back out of model space (`inference.py:154-155`, 178-180).
     */
    fun track(
        sourceWidth: Int,
        sourceHeight: Int,
        maxFrames: Int = Int.MAX_VALUE,
        onProgress: (Float) -> Unit = {},
        precomputedBackground: FloatArray? = null,
        isCancelled: () -> Boolean = { false },
        /**
         * Called for every decoded frame, before it is consumed, with its
         * container presentation time in seconds and the image.
         *
         * The detector runs here rather than in its own pass: decode and the
         * colour conversion are 30% of the per-frame cost, and paying them
         * twice to run a second model on the same pixels would be careless.
         */
        onFrame: (Int, Double, android.media.Image) -> Unit = { _, _, _ -> },
    ): Map<Int, ShuttleSample> {
        val background = precomputedBackground ?: computeBackground(source, isCancelled = isCancelled)
        val session = OnnxSession(ModelCatalog.path(context, Model.TRACKNET), useCpuArena = useCpuArena)
        val positions = HashMap<Int, ShuttleSample>()

        val wScale = sourceWidth.toDouble() / WIDTH
        val hScale = sourceHeight.toDouble() / HEIGHT

        // One sequence's input, reused. 27 planes at 512x288 is 15.2 MiB as
        // floats, and allocating that per sequence would churn the heap
        // thousands of times over a match.
        val input = FloatArray(CHANNELS * PLANE)
        background.copyInto(input, 0)

        val resized = ByteArray(PLANE * 3)
        // Work directly on each plane of the sequence output. These buffers
        // belong to the run, so concurrent videos never share their flood fill.
        val labels = IntArray(PLANE)
        val queue = IntArray(PLANE)
        val seqIndices = IntArray(SEQ_LEN)
        var inSeq = 0
        val total = source.frameCount()

        fun flush() {
            if (inSeq == 0) return
            // Pad a short trailing sequence by repeating its last frame, as
            // production does. The padded planes are computed but their
            // outputs are discarded below: emitting them would fabricate
            // shuttle positions past the end of the video.
            for (i in inSeq until SEQ_LEN) {
                val src = (1 + inSeq - 1) * 3 * PLANE
                input.copyInto(input, (1 + i) * 3 * PLANE, src, src + 3 * PLANE)
            }
            val out = session.run(input, longArrayOf(1, CHANNELS.toLong(), HEIGHT.toLong(), WIDTH.toLong()))
            for (i in 0 until inSeq) {
                val c = heatmapToCoord(out, WIDTH, HEIGHT, offset = i * PLANE, labels = labels, queue = queue)
                positions[seqIndices[i]] =
                    if (c.visible) ShuttleSample(c.x * wScale, c.y * hScale, visible = true)
                    else ShuttleSample.INVISIBLE
            }
            inSeq = 0
        }

        session.use {
            source.forEachFrame(maxFrames, isCancelled = isCancelled) { index, seconds, image ->
                onFrame(index, seconds, image)
                FramePreprocessor.toRgbResized(image, resized, WIDTH, HEIGHT)
                // Background occupies planes 0..2, so frame i starts at
                // (1 + i) * 3. Ordering matters: production concatenates
                // [background, frames], and reversing it feeds the model a
                // sequence where the background is where a frame should be.
                FramePreprocessor.toChwTensorAt(resized, WIDTH, HEIGHT, input, (1 + inSeq) * 3 * PLANE)
                seqIndices[inSeq] = index
                inSeq++
                if (inSeq == SEQ_LEN) {
                    flush()
                    if (total > 0) {
                        onProgress(((index + 1).toFloat() / total).coerceAtMost(MAX_PROGRESS))
                    }
                }
            }
            flush()
        }
        return positions
    }
}

/**
 * Reduces a contiguous flat RGB sample buffer (`frameCount` frames of
 * `width * height * 3` bytes) into a CHW `[0, 1]` median background tensor.
 */
internal fun reduceFlatBackground(
    samples: ByteArray,
    frameCount: Int,
    width: Int,
    height: Int,
): FloatArray {
    require(frameCount > 0) { "no frames sampled for the background" }
    val plane = width * height
    val frameLength = plane * 3
    require(samples.size >= frameCount * frameLength) {
        "sample buffer shorter than frameCount * frameLength"
    }
    val median = ByteArray(frameLength)
    medianBackgroundInto(median, frameCount, frameLength) { frame, index ->
        samples[frame * frameLength + index].toInt() and 0xFF
    }
    val out = FloatArray(3 * plane)
    FramePreprocessor.toChwTensor(median, width, height, out)
    return out
}
