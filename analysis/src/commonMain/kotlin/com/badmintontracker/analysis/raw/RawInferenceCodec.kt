package com.badmintontracker.analysis.raw

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample

/** A whole and valid stream, as far as this build can tell, from a writer that is ahead of it. */
class NewerRawInferenceException(version: Int) : IllegalArgumentException(
    "unsupported RawInference version $version, this build reads ${RawInferenceCodec.READABLE_VERSIONS}",
)

/**
 * The RawInference wire format: little-endian, fixed width, no framing.
 *
 * Byte order is pinned rather than left to the platform because the writer is
 * Swift and the reader is Kotlin. Kotlin multiplatform has no ByteBuffer and
 * reaching for a platform buffer through expect/actual would let the two
 * targets disagree, so the byte handling is explicit here and shared.
 *
 * Layout (version 1):
 *   magic        4 bytes  "RAWI"
 *   version      int32
 *   fps          float64
 *   totalFrames  int32
 *   videoWidth   int32
 *   videoHeight  int32
 *   modelVersion int32 length + UTF-8 bytes
 *   frameCount   int32
 *   per frame:   frame int32, timestamp float64, shuttleFlag int8,
 *                [shuttle], boxCount int32, [boxes], personCount int32,
 *                [persons]
 *
 * Version 2 appends a camera section after the frames:
 *   hasCamera         int8
 *   [if hasCamera]:
 *     referenceTimestamp float64
 *     count              int32
 *     per sample: timestamp float64, then h00 h01 h02 h10 h11 h12 h20 h21 as
 *       eight float64 (h22 is always 1.0 and is not written)
 *
 * Version 3 appends the content clock ([RawInference.contentTimes]):
 *   hasClock          int8
 *   [if hasClock]:    frameCount x float64
 *
 * `decode` reads every version and rejects any trailing bytes; `encode` always
 * writes version 3.
 */
object RawInferenceCodec {

    private val MAGIC = byteArrayOf('R'.code.toByte(), 'A'.code.toByte(), 'W'.code.toByte(), 'I'.code.toByte())
    const val VERSION: Int = 3
    val READABLE_VERSIONS: Set<Int> = setOf(1, 2, VERSION)

    const val VERSION_OFFSET: Int = 4
    const val TOTAL_FRAMES_OFFSET: Int = 16

    /** The whole stream in one array. For a match, prefer [write]: this is 42 to 81 MB of it. */
    fun encode(inference: RawInference): ByteArray {
        val total = validatedSize(inference)
        require(total <= Int.MAX_VALUE.toLong()) {
            "RawInference stream exceeds maximum array size ($total bytes)"
        }
        val out = Writer(ByteArray(total.toInt()))
        write(inference, out)
        return out.toByteArray()
    }

    /** The same stream handed to [sink] in pieces: the first `count` bytes of an array that is used again. */
    fun write(inference: RawInference, sink: (bytes: ByteArray, count: Int) -> Unit) {
        validatedSize(inference)
        val out = Writer(ByteArray(PIECE_BYTES), sink)
        write(inference, out)
        out.flush()
    }

    /** How long the stream will be. Throws on an inference that cannot be written. */
    private fun validatedSize(inference: RawInference): Long {
        val modelVersionBytes = inference.header.modelVersion.encodeToByteArray()
        var totalBytes = 4L + 4L + 8L + 4L + 4L + 4L + 4L + modelVersionBytes.size.toLong() + 4L
        for (f in inference.frames) {
            totalBytes += FRAME_MIN_BYTES.toLong()
            if (f.shuttle != null) totalBytes += SHUTTLE_BYTES.toLong()
            totalBytes += f.boxes.size.toLong() * BOX_BYTES.toLong()
            for (p in f.persons) {
                totalBytes += PERSON_MIN_BYTES.toLong() + p.keypoints.size.toLong() * KEYPOINT_BYTES.toLong()
            }
        }
        totalBytes += 2L
        val camera = inference.camera
        if (camera != null) {
            for (s in camera.samples) {
                val m = s.referenceToFrame
                require(m.size == 3 && m.all { it.size == 3 }) {
                    "CameraSample referenceToFrame must be 3x3"
                }
            }
            totalBytes += 8L + 4L + camera.samples.size.toLong() * CAMERA_SAMPLE_BYTES.toLong()
        }
        inference.contentTimes?.let {
            require(it.size == inference.frames.size) { "${it.size} content times for ${inference.frames.size} frames" }
            totalBytes += it.size.toLong() * 8L
        }
        return totalBytes
    }

    private fun write(inference: RawInference, out: Writer) {
        val modelVersionBytes = inference.header.modelVersion.encodeToByteArray()
        val camera = inference.camera
        out.bytes(MAGIC)
        out.int(VERSION)
        out.double(inference.header.fps)
        out.int(inference.header.totalFrames)
        out.int(inference.header.videoWidth)
        out.int(inference.header.videoHeight)
        out.int(modelVersionBytes.size)
        out.bytes(modelVersionBytes)
        out.int(inference.frames.size)
        for (f in inference.frames) {
            out.int(f.frame)
            out.double(f.timestamp)
            val s = f.shuttle
            out.byte(if (s == null) 0 else 1)
            if (s != null) {
                out.float(s.x); out.float(s.y); out.float(s.confidence)
                out.byte(if (s.visible) 1 else 0)
            }
            out.int(f.boxes.size)
            for (b in f.boxes) out.box(b)
            out.int(f.persons.size)
            for (p in f.persons) {
                out.box(p.box)
                out.int(p.keypoints.size)
                for (k in p.keypoints) { out.float(k.x); out.float(k.y); out.float(k.confidence) }
            }
        }
        out.byte(if (camera == null) 0 else 1)
        if (camera != null) {
            out.double(camera.referenceTimestamp)
            out.int(camera.samples.size)
            for (s in camera.samples) {
                out.double(s.timestamp)
                val m = s.referenceToFrame
                out.double(m[0][0]); out.double(m[0][1]); out.double(m[0][2])
                out.double(m[1][0]); out.double(m[1][1]); out.double(m[1][2])
                out.double(m[2][0]); out.double(m[2][1])
            }
        }
        val clock = inference.contentTimes
        out.byte(if (clock == null) 0 else 1)
        clock?.forEach(out::double)
    }

    fun decode(bytes: ByteArray): RawInference = decode(Reader(bytes))

    /**
     * [decode] for a stream of [size] bytes that is not in memory: [source] puts up
     * to `count` more of them into the array at `offset` and says how many it put.
     * Zero or less means there are no more.
     */
    fun read(size: Long, source: (into: ByteArray, offset: Int, count: Int) -> Int): RawInference =
        decode(Reader(size, source))

    private fun decode(r: Reader): RawInference {
        val magic = r.bytes(4)
        require(magic.contentEquals(MAGIC)) {
            "not a RawInference stream: expected magic RAWI, got ${magic.decodeToString()}"
        }
        val version = r.int()
        if (version > VERSION) throw NewerRawInferenceException(version)
        require(version in READABLE_VERSIONS) {
            "unsupported RawInference version $version, this build reads $READABLE_VERSIONS"
        }
        val fps = r.double()
        val totalFrames = r.int()
        val videoWidth = r.int()
        val videoHeight = r.int()
        require(fps.isFinite() && fps >= 0.0) { "invalid RawInference fps: $fps" }
        require(totalFrames >= 0) { "invalid RawInference totalFrames: $totalFrames" }
        require(videoWidth > 0 && videoHeight > 0) {
            "invalid RawInference video dimensions: ${videoWidth}x$videoHeight"
        }
        val header = RawHeader(
            version = version,
            fps = fps,
            totalFrames = totalFrames,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            modelVersion = r.string(),
        )
        val frameCount = r.count(FRAME_MIN_BYTES)
        val frames = ArrayList<RawFrame>(frameCount)
        repeat(frameCount) {
            val frame = r.int()
            val timestamp = r.double()
            require(timestamp.isFinite()) { "non-finite RawFrame timestamp: $timestamp" }
            val shuttle = if (r.byte().toInt() == 0) null else run {
                val sx = r.float()
                val sy = r.float()
                val sc = r.float()
                val visible = r.byte().toInt() != 0
                require(sx.isFinite() && sy.isFinite() && sc.isFinite()) {
                    "non-finite RawShuttle value at frame $frame"
                }
                RawShuttle(x = sx, y = sy, confidence = sc, visible = visible)
            }
            val boxes = List(r.count(BOX_BYTES)) { r.box() }
            val persons = List(r.count(PERSON_MIN_BYTES)) {
                val box = r.box()
                RawPerson(
                    box,
                    List(r.count(KEYPOINT_BYTES)) {
                        val kx = r.float()
                        val ky = r.float()
                        val kc = r.float()
                        require(kx.isFinite() && ky.isFinite() && kc.isFinite()) {
                            "non-finite RawKeypoint value at frame $frame"
                        }
                        RawKeypoint(kx, ky, kc)
                    },
                )
            }
            frames.add(RawFrame(frame, timestamp, shuttle, boxes, persons))
        }
        var camera: CameraMotion? = null
        if (version >= 2) {
            val hasCamera = r.byte().toInt() != 0
            if (hasCamera) {
                val referenceTimestamp = r.double()
                require(referenceTimestamp.isFinite()) { "non-finite camera referenceTimestamp: $referenceTimestamp" }
                val sampleCount = r.count(CAMERA_SAMPLE_BYTES)
                val samples = List(sampleCount) {
                    val timestamp = r.double()
                    val h00 = r.double(); val h01 = r.double(); val h02 = r.double()
                    val h10 = r.double(); val h11 = r.double(); val h12 = r.double()
                    val h20 = r.double(); val h21 = r.double()
                    require(
                        timestamp.isFinite() &&
                            h00.isFinite() && h01.isFinite() && h02.isFinite() &&
                            h10.isFinite() && h11.isFinite() && h12.isFinite() &&
                            h20.isFinite() && h21.isFinite(),
                    ) { "non-finite CameraSample value" }
                    CameraSample(
                        timestamp,
                        listOf(
                            listOf(h00, h01, h02),
                            listOf(h10, h11, h12),
                            listOf(h20, h21, 1.0),
                        ),
                    )
                }
                camera = CameraMotion(referenceTimestamp, samples)
            }
        }
        val contentTimes = if (version >= 3 && r.byte().toInt() != 0) {
            List(frames.size) { r.double() }.also { clock ->
                require(clock.all { it.isFinite() } && (1 until clock.size).all { clock[it] >= clock[it-1] }) {
                    "content times must be finite and never decrease"
                }
            }
        } else null
        require(r.remaining() == 0L) { "trailing bytes after RawInference stream" }
        return RawInference(header, frames, camera, contentTimes)
    }


    // The least each record can occupy, for [Reader.count] and [encode] presizing.
    private const val SHUTTLE_BYTES = 3 * 4 + 1
    private const val BOX_BYTES = 4 + 5 * 4
    private const val KEYPOINT_BYTES = 3 * 4
    /** A box and a keypoint count. */
    private const val PERSON_MIN_BYTES = BOX_BYTES + 4
    /** Frame index, timestamp, the shuttle flag, and the two counts. */
    private const val FRAME_MIN_BYTES = 4 + 8 + 1 + 4 + 4
    /** A camera sample: timestamp plus the eight written homography entries, all float64. */
    private const val CAMERA_SAMPLE_BYTES = 8 + 8 * 8

    /** How much of a stream is held at a time by [write] and [read]. */
    private const val PIECE_BYTES = 64 * 1024

    /** Fills [buf], and empties it into [sink] when it is full. Without a sink it has to be exactly large enough. */
    private class Writer(private val buf: ByteArray, private val sink: ((ByteArray, Int) -> Unit)? = null) {
        private var size = 0

        private fun room(n: Int) {
            if (sink != null && size + n > buf.size) flush()
        }

        fun flush() {
            if (size > 0) sink?.invoke(buf, size)
            size = 0
        }

        fun byte(v: Int) {
            room(1)
            buf[size++] = v.toByte()
        }

        fun bytes(v: ByteArray) = v.forEach { byte(it.toInt()) }

        fun int(v: Int) {
            room(4)
            for (i in 0 until 4) buf[size++] = ((v ushr (8 * i)) and 0xFF).toByte()
        }

        fun long(v: Long) {
            room(8)
            for (i in 0 until 8) buf[size++] = ((v ushr (8 * i)) and 0xFF).toByte()
        }

        fun float(v: Float) = int(v.toRawBits())
        fun double(v: Double) = long(v.toRawBits())

        fun box(b: RawBox) {
            int(b.classId); float(b.confidence)
            float(b.x1); float(b.y1); float(b.x2); float(b.y2)
        }

        fun toByteArray(): ByteArray {
            check(size == buf.size) { "RawInference encode size mismatch: wrote $size of ${buf.size} bytes" }
            return buf
        }
    }

    /** Reads [total] bytes: all of them in [buf] already, or a piece at a time from [source]. */
    private class Reader private constructor(
        private val buf: ByteArray,
        private var limit: Int,
        private val total: Long,
        private val source: ((ByteArray, Int, Int) -> Int)?,
    ) {
        constructor(bytes: ByteArray) : this(bytes, bytes.size, bytes.size.toLong(), null)
        constructor(size: Long, source: (ByteArray, Int, Int) -> Int) :
            this(ByteArray(minOf(size, PIECE_BYTES.toLong()).toInt()), 0, size, source)

        private var pos = 0

        /** Bytes of the stream not consumed yet, whether they are in [buf] or not. */
        private var left = total

        // Every read goes through this. A truncated stream must fail loudly:
        // decoding a half-written file into a plausible shorter video would
        // move every rally boundary with nothing reporting why.
        private fun take(n: Int): Int {
            // n against what is LEFT, not the position + n against the size: that
            // sum wraps negative for a large n, and a wrapped sum passes.
            require(n >= 0 && n <= left) { truncated("wanted $n bytes") }
            if (limit - pos < n) refill(n)
            val at = pos
            pos += n
            left -= n
            return at
        }

        /** Moves the unread rest to the front of [buf] and reads on until [n] bytes are there. */
        private fun refill(n: Int) {
            buf.copyInto(buf, 0, pos, limit)
            limit -= pos
            pos = 0
            while (limit < n) {
                val got = source?.invoke(buf, limit, buf.size - limit) ?: 0
                require(got > 0) { truncated("the source ended") }
                limit += got
            }
        }

        private fun truncated(what: String) =
            "truncated RawInference stream: $what at ${total - left}, have $total"

        /**
         * A count of records that follow, each at least [minRecordBytes] long.
         *
         * Checked against the bytes that are actually left BEFORE anyone sizes a
         * list by it. These streams come off the network, and an unchecked count
         * reaches an allocation: a flipped one asked for two billion slots, and
         * the app died of OutOfMemoryError before [take] could call it truncated.
         */
        fun count(minRecordBytes: Int): Int {
            val n = int()
            require(n >= 0 && n.toLong() * minRecordBytes <= left) {
                truncated("$n records of at least $minRecordBytes bytes claimed")
            }
            return n
        }

        fun byte(): Byte = buf[take(1)]

        fun bytes(n: Int): ByteArray {
            require(n in 0..left) { truncated("wanted $n bytes") }
            // One at a time: the one text in a stream may be longer than a piece.
            return ByteArray(n) { byte() }
        }

        fun int(): Int {
            val at = take(4)
            var v = 0
            for (i in 0 until 4) v = v or ((buf[at + i].toInt() and 0xFF) shl (8 * i))
            return v
        }

        fun long(): Long {
            val at = take(8)
            var v = 0L
            for (i in 0 until 8) v = v or ((buf[at + i].toLong() and 0xFF) shl (8 * i))
            return v
        }

        fun float(): Float = Float.fromBits(int())
        fun double(): Double = Double.fromBits(long())

        fun string(): String = bytes(int()).decodeToString()

        fun box(): RawBox {
            val classId = int()
            val confidence = float()
            val x1 = float()
            val y1 = float()
            val x2 = float()
            val y2 = float()
            require(confidence.isFinite() && x1.isFinite() && y1.isFinite() && x2.isFinite() && y2.isFinite()) {
                "non-finite RawBox value"
            }
            return RawBox(classId, confidence, x1, y1, x2, y2)
        }

        /** Bytes not yet consumed, for the trailing-bytes check at the end of [decode]. */
        fun remaining(): Long = left
    }
}
