package com.badmintontracker.shared.exercises.stage

import kotlin.math.sqrt
import kotlin.math.tan

enum class StageBlend {
    /** Writes depth, covers what is behind it. */
    SOLID,

    /** Colour already multiplied by alpha, laid over; tests depth, does not write it. */
    OVER,

    /** Added to what is there: light. */
    GLOW,
}

/**
 * One draw call. A painter goes through [StageFrame.draws] in order and skips those with no
 * triangles; the shadow pass takes the ones that cast one.
 */
class StageDraw internal constructor(
    /** Which 64-float block of [StageFrame.uniforms] belongs to this draw. */
    val slot: Int,
    /** Drawn from [StageFrame.marks], without an index buffer, rather than from the kit. */
    val isMark: Boolean,
    val blend: StageBlend,
    val castsShadow: Boolean,
) {
    /** First index in the kit's index buffer, or first vertex among the marks. */
    var first: Int = 0
        internal set
    var count: Int = 0
        internal set

    /** Positions in [StageKit.textures], -1 for none. */
    var paint: Int = -1
        internal set
    var normals: Int = -1
        internal set
}

/** One instant, ready to paint. The same object is filled again for every frame. */
class StageFrame internal constructor(joints: Int) {
    /** 32 `vec4`s: the block `s` in [StageShaders]. */
    val scene = FloatArray(32 * 4)

    /** Three `vec4` rows per joint: the block `b`. */
    val bones = FloatArray(joints * 12)

    /** 16 `vec4`s per draw: the block `d`. */
    var uniforms = FloatArray(0)
        internal set

    /** Position, texture coordinate, colour: [MARK_FLOATS] floats a vertex. */
    var marks = FloatArray(MARK_FLOATS * 1536)
        private set
    var markCount: Int = 0
        internal set

    val draws: List<StageDraw> get() = list
    internal val list = ArrayList<StageDraw>()

    internal fun draw(isMark: Boolean, blend: StageBlend, castsShadow: Boolean = false): StageDraw =
        StageDraw(list.size, isMark, blend, castsShadow).also(list::add)

    internal fun seal() {
        uniforms = FloatArray(list.size * DRAW_FLOATS)
    }

    internal fun vertex(x: Float, y: Float, z: Float, u: Float, v: Float, r: Float, g: Float, b: Float, a: Float) {
        val o = markCount * MARK_FLOATS
        if (o + MARK_FLOATS > marks.size) marks = marks.copyOf(marks.size * 2)
        marks[o] = x; marks[o + 1] = y; marks[o + 2] = z; marks[o + 3] = u; marks[o + 4] = v
        marks[o + 5] = r; marks[o + 6] = g; marks[o + 7] = b; marks[o + 8] = a
        markCount++
    }

    companion object {
        const val MARK_FLOATS = 9
        const val DRAW_FLOATS = 64
        const val SHADOW_SIZE = 2048
    }
}

internal fun unit(v: FloatArray) {
    val n = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
    if (n > 1e-9f) for (k in 0..2) v[k] /= n
}

internal fun cross(a: FloatArray, b: FloatArray, out: FloatArray) {
    val x = a[1] * b[2] - a[2] * b[1]
    val y = a[2] * b[0] - a[0] * b[2]
    val z = a[0] * b[1] - a[1] * b[0]
    out[0] = x; out[1] = y; out[2] = z
}

internal fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

/** Column-major view matrix rows from a right-handed frame, times a projection given by its diagonal terms. */
internal class Lens {
    val right = FloatArray(3)
    val up = FloatArray(3)
    val ahead = FloatArray(3)

    fun aim(from: FloatArray, to: FloatArray) {
        for (k in 0..2) ahead[k] = to[k] - from[k]
        unit(ahead)
        cross(ahead, UP, right)
        unit(right)
        cross(right, ahead, up)
    }

    /** Eye coordinates of the origin, which are the translation column. */
    private fun shift(axis: FloatArray, from: FloatArray) = -dot(axis, from)

    fun perspective(from: FloatArray, fovDegrees: Float, aspect: Float, near: Float, far: Float, out: FloatArray, o: Int) {
        val f = 1f / tan(fovDegrees * DEGREES / 2f)
        val a = (far + near) / (far - near)
        val b = 2f * far * near / (far - near)
        for (c in 0..2) {
            out[o + c * 4] = right[c] * f / aspect
            out[o + c * 4 + 1] = up[c] * f
            out[o + c * 4 + 2] = ahead[c] * a
            out[o + c * 4 + 3] = ahead[c]
        }
        out[o + 12] = shift(right, from) * f / aspect
        out[o + 13] = shift(up, from) * f
        out[o + 14] = shift(ahead, from) * a - b
        out[o + 15] = shift(ahead, from)
    }

    fun parallel(from: FloatArray, half: Float, depth: Float, out: FloatArray, o: Int) {
        // Moving in whole shadow texels keeps the shadow's edge from shimmering as the lamp follows the player.
        val texel = 2f * half / StageFrame.SHADOW_SIZE
        fun snapped(v: Float) = kotlin.math.round(v / texel) * texel
        for (c in 0..2) {
            out[o + c * 4] = right[c] / half
            out[o + c * 4 + 1] = up[c] / half
            out[o + c * 4 + 2] = ahead[c] * 2f / depth
            out[o + c * 4 + 3] = 0f
        }
        out[o + 12] = snapped(shift(right, from)) / half
        out[o + 13] = snapped(shift(up, from)) / half
        out[o + 14] = shift(ahead, from) * 2f / depth - 1f
        out[o + 15] = 1f
    }

    private companion object {
        val UP = floatArrayOf(0f, 0f, 1f)
    }
}
