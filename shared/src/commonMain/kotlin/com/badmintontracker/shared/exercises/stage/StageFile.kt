package com.badmintontracker.shared.exercises.stage

import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Reads the files under `drill3d/`: `kit.bin`, `motion/<id>.bin`. Called off the main thread. */
fun interface StageFiles {
    fun read(path: String): ByteArray
}

/**
 * One `.bin` written by `tools/drill3d/export.py`: a length, that many bytes of JSON, then
 * little-endian arrays the JSON points into by byte offset.
 */
internal class StageFile(val bytes: ByteArray) {
    private val start = 4 + int(0)
    val json: String get() = bytes.decodeToString(4, start)

    fun at(offset: Int) = start + offset

    private fun u8(i: Int) = bytes[i].toInt() and 0xFF
    private fun int(i: Int) = u8(i) or (u8(i + 1) shl 8) or (u8(i + 2) shl 16) or (u8(i + 3) shl 24)

    fun shorts(offset: Int, count: Int) = IntArray(count) { at(offset + it * 2).let { i -> u8(i) or (u8(i + 1) shl 8) } }
    fun floats(offset: Int, count: Int) = FloatArray(count) { Float.fromBits(int(at(offset + it * 4))) }

    companion object {
        val format = Json { ignoreUnknownKeys = true }
    }
}

internal const val DEGREES = (PI / 180).toFloat()

internal fun smooth(x: Float): Float = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Quaternions are four floats, w first, at an offset in a larger array. */
internal object Turn {
    fun identity(out: FloatArray, o: Int) {
        out[o] = 1f; out[o + 1] = 0f; out[o + 2] = 0f; out[o + 3] = 0f
    }

    fun times(a: FloatArray, i: Int, b: FloatArray, j: Int, out: FloatArray, o: Int) {
        val aw = a[i]; val ax = a[i + 1]; val ay = a[i + 2]; val az = a[i + 3]
        val bw = b[j]; val bx = b[j + 1]; val by = b[j + 2]; val bz = b[j + 3]
        out[o] = aw * bw - ax * bx - ay * by - az * bz
        out[o + 1] = aw * bx + ax * bw + ay * bz - az * by
        out[o + 2] = aw * by - ax * bz + ay * bw + az * bx
        out[o + 3] = aw * bz + ax * by - ay * bx + az * bw
    }

    fun slerp(a: FloatArray, i: Int, b: FloatArray, j: Int, t: Float, out: FloatArray, o: Int) {
        var d = 0f
        for (k in 0..3) d += a[i + k] * b[j + k]
        val sign = if (d < 0f) -1f else 1f
        d = abs(d)
        var u = 1f - t
        var v = t
        if (d < 0.9995f) {
            val angle = acos(d)
            val s = sin(angle)
            u = sin(u * angle) / s
            v = sin(v * angle) / s
        }
        var n = 0f
        for (k in 0..3) (a[i + k] * u + b[j + k] * v * sign).let { out[o + k] = it; n += it * it }
        n = 1f / sqrt(n)
        for (k in 0..3) out[o + k] *= n
    }

    /** Rotates (x, y, z) and adds it to three floats of [out], scaled by [scale]. */
    fun add(q: FloatArray, i: Int, x: Float, y: Float, z: Float, out: FloatArray, o: Int, scale: Float = 1f) {
        val w = q[i]; val a = q[i + 1]; val b = q[i + 2]; val c = q[i + 3]
        val tx = 2f * (b * z - c * y); val ty = 2f * (c * x - a * z); val tz = 2f * (a * y - b * x)
        out[o] += scale * (x + w * tx + b * tz - c * ty)
        out[o + 1] += scale * (y + w * ty + c * tx - a * tz)
        out[o + 2] += scale * (z + w * tz + a * ty - b * tx)
    }

    /** The shortest turn that takes direction (ax, ay, az) to (bx, by, bz), both of length one. */
    fun between(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, out: FloatArray, o: Int) {
        val d = ax * bx + ay * by + az * bz
        if (d < -0.9999f) {
            // Opposite directions: half a turn about anything square to them.
            val x = if (abs(ax) < 0.9f) 1f else 0f
            val nx = ay * 0f - az * (1f - x); val ny = az * x; val nz = ax * (1f - x) - ay * x
            val n = 1f / sqrt(nx * nx + ny * ny + nz * nz)
            out[o] = 0f; out[o + 1] = nx * n; out[o + 2] = ny * n; out[o + 3] = nz * n
            return
        }
        val w = 1f + d
        val x = ay * bz - az * by; val y = az * bx - ax * bz; val z = ax * by - ay * bx
        val n = 1f / sqrt(w * w + x * x + y * y + z * z)
        out[o] = w * n; out[o + 1] = x * n; out[o + 2] = y * n; out[o + 3] = z * n
    }

    fun about(x: Float, y: Float, z: Float, angle: Float, out: FloatArray, o: Int) {
        val s = sin(angle / 2f)
        out[o] = cos(angle / 2f); out[o + 1] = x * s; out[o + 2] = y * s; out[o + 3] = z * s
    }

    /**
     * Three rows of a matrix that turns about [pivot] and moves the pivot to [to]:
     * the form the shaders read, for joints and for rigid gear alike.
     */
    fun rows(q: FloatArray, i: Int, to: FloatArray, t: Int, pivot: FloatArray?, p: Int, scale: Float, out: FloatArray, o: Int) {
        val w = q[i]; val x = q[i + 1]; val y = q[i + 2]; val z = q[i + 3]
        out[o] = scale * (1f - 2f * (y * y + z * z)); out[o + 1] = scale * 2f * (x * y - w * z); out[o + 2] = scale * 2f * (x * z + w * y)
        out[o + 4] = scale * 2f * (x * y + w * z); out[o + 5] = scale * (1f - 2f * (x * x + z * z)); out[o + 6] = scale * 2f * (y * z - w * x)
        out[o + 8] = scale * 2f * (x * z - w * y); out[o + 9] = scale * 2f * (y * z + w * x); out[o + 10] = scale * (1f - 2f * (x * x + y * y))
        for (r in 0..2) {
            val k = o + r * 4
            val back = if (pivot == null) 0f else out[k] * pivot[p] + out[k + 1] * pivot[p + 1] + out[k + 2] * pivot[p + 2]
            out[k + 3] = to[t + r] - back
        }
    }
}

/**
 * Keys of one moving value, four floats (a turn) or three (a place), at whole
 * frames. The exporter keeps only the frames that straight interpolation needs.
 */
internal class Track(private val frames: IntArray, private val keys: FloatArray, private val turn: Boolean) {
    private val width = if (turn) 4 else 3

    fun read(frame: Float, out: FloatArray, o: Int) {
        var lo = 0
        var hi = frames.lastIndex
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (frames[mid] <= frame) lo = mid else hi = mid - 1
        }
        if (lo == frames.lastIndex) {
            keys.copyInto(out, o, lo * width, lo * width + width)
            return
        }
        val t = ((frame - frames[lo]) / (frames[lo + 1] - frames[lo])).coerceIn(0f, 1f)
        val a = lo * width
        if (turn) Turn.slerp(keys, a, keys, a + 4, t, out, o)
        else for (k in 0..2) out[o + k] = mix(keys[a + k], keys[a + 3 + k], t)
    }

    companion object {
        /** [ref] is key count, byte offset of the frames, byte offset of the keys. */
        fun place(file: StageFile, ref: List<Int>) = Track(file.shorts(ref[1], ref[0]), file.floats(ref[2], ref[0] * 3), false)

        fun turn(file: StageFile, ref: List<Int>): Track {
            val raw = file.shorts(ref[2], ref[0] * 4)
            val keys = FloatArray(raw.size) { raw[it].toShort() / 32767f }
            for (i in keys.indices step 4) {
                val n = 1f / sqrt(keys[i] * keys[i] + keys[i + 1] * keys[i + 1] + keys[i + 2] * keys[i + 2] + keys[i + 3] * keys[i + 3])
                for (k in 0..3) keys[i + k] *= n
            }
            return Track(file.shorts(ref[1], ref[0]), keys, true)
        }
    }
}
