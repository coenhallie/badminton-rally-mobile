package com.badmintontracker.shared.exercises.stage

import kotlinx.serialization.Serializable

/** How a material uses the alpha of its texture. */
internal enum class Cutout { NONE, HAIR, BLEND, STRINGS, NET }

internal class StageMaterial(
    val rgb: List<Float>,
    val roughness: Float,
    val metal: Float,
    val surroundings: Float,
    val texture: Int,
    val leftTexture: Int,
    val normals: Int,
    val normalScale: Float,
    val normalTiling: Float,
    val cutout: Cutout,
)

/** A run of triangles in the shared index buffer that takes one material. */
internal class StagePart(val material: StageMaterial, val first: Int, val count: Int)

/**
 * Everything the drills have in common: the athlete, the racket and shuttle, the net and the
 * equipment, packed into one vertex and one index buffer that a painter uploads once.
 */
class StageKit(files: StageFiles) {
    private val file = StageFile(files.read("kit.bin"))
    private val head = StageFile.format.decodeFromString<KitHead>(file.json)

    /** The raw file. [vertexStart] and [indexStart] are byte positions in it. */
    val bytes: ByteArray get() = file.bytes
    val vertexStart: Int = file.at(head.vertices[0])
    val vertexCount: Int = head.vertices[1]
    val indexStart: Int = file.at(head.indices[0])
    val indexCount: Int = head.indices[1]

    /** Texture names, each `tex/<name>.webp`. Draws refer to them by position. */
    val textures: List<String> =
        head.materials.values.flatMap { listOfNotNull(it.tex, it.left, it.nrm) }.distinct()

    internal val jointNames = head.joints
    internal val parents = head.parents.toIntArray()
    internal val heads = FloatArray(head.joints.size * 3) { head.heads[it / 3][it % 3] }
    internal val halves = head.half.map { it[0] to it[1] }
    internal val fingers = head.fingers.toIntArray()
    internal val poses = head.poses.mapValues { (_, turns) -> FloatArray(turns.size * 4) { turns[it / 4][it % 4] } }
    internal val sweetSpot = head.sweet

    /** Garments whose authors ask for a credit wherever the athlete is shown. */
    val credits: String = head.credits

    private val materials = head.materials.mapValues { (_, m) ->
        fun index(name: String?) = if (name == null) -1 else textures.indexOf(name)
        StageMaterial(
            rgb = m.c, roughness = m.r, metal = m.m, surroundings = m.env,
            texture = index(m.tex), leftTexture = index(m.left ?: m.tex), normals = index(m.nrm),
            normalScale = m.ns, normalTiling = m.nt,
            cutout = when (m.a) {
                "hair" -> Cutout.HAIR
                "blend" -> Cutout.BLEND
                "strings" -> Cutout.STRINGS
                "net" -> Cutout.NET
                else -> Cutout.NONE
            },
        )
    }

    private val meshes = head.meshes.mapValues { (_, parts) ->
        parts.map { StagePart(materials.getValue(it.material), it.first, it.count) }
    }

    internal fun mesh(name: String): List<StagePart> = meshes.getValue(name)
    internal fun joint(name: String): Int = jointNames.indexOf(name).also { check(it >= 0) { "No joint $name" } }
}

@Serializable
private class KitHead(
    val vertices: List<Int>,
    val indices: List<Int>,
    val joints: List<String>,
    val parents: List<Int>,
    val heads: List<List<Float>>,
    val half: List<List<Int>>,
    val fingers: List<Int>,
    val poses: Map<String, List<List<Float>>>,
    val meshes: Map<String, List<KitPart>>,
    val materials: Map<String, KitMaterial>,
    val sweet: Float,
    val credits: String,
)

@Serializable
private class KitPart(val material: String, val first: Int, val count: Int)

@Serializable
private class KitMaterial(
    val c: List<Float> = listOf(1f, 1f, 1f),
    val r: Float = 0.6f,
    val m: Float = 0f,
    val env: Float = 1f,
    val tex: String? = null,
    val left: String? = null,
    val nrm: String? = null,
    val ns: Float = 1f,
    val nt: Float = 1f,
    val a: String? = null,
)
