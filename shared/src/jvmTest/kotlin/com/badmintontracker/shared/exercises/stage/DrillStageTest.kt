package com.badmintontracker.shared.exercises.stage

import com.badmintontracker.shared.exercises.ExerciseCatalog
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Runs every drill the apps ship, from the very files they ship. */
class DrillStageTest {
    private val root = File("../drill3d")
    private val library = StageLibrary { File(root, it).readBytes() }
    private val drills = ExerciseCatalog.all

    private fun stage(id: String, leftHanded: Boolean = false) = library.stage(id, leftHanded)

    @Test
    fun `every drill has a performance and nothing else is shipped`() {
        assertEquals(drills.map { it.id }.sorted(), File(root, "motion").list()!!.map { it.removeSuffix(".bin") }.sorted())
        assertEquals(library.kit.textures.sorted(), File(root, "tex").list()!!.map { it.removeSuffix(".webp") }.sorted())
    }

    @Test
    fun `cues name the drill's own steps in order`() {
        for (drill in drills) {
            val cues = stage(drill.id).cues
            assertTrue(cues.size >= 3, drill.id)
            assertEquals(0f, cues.first().seconds, drill.id)
            assertEquals(cues.map { it.seconds }, cues.map { it.seconds }.distinct().sorted(), drill.id)
            assertTrue(cues.all { it.step in 1..drill.steps.size }, drill.id)
            assertTrue(cues.all { it.label.isNotBlank() && it.label.length <= 28 }, "${drill.id} ${cues.map { it.label }}")
        }
    }

    @Test
    fun `stopping on a cue shows that cue`() {
        for (drill in drills) {
            val stage = stage(drill.id)
            stage.playing = true
            for (i in stage.cues.indices) {
                stage.showCue(i)
                assertEquals(i, stage.cueIndex, "${drill.id} $i")
                assertEquals(stage.cues[i].seconds, stage.time, 1e-4f)
                assertFalse(stage.playing)
            }
            stage.showCue(-1)
            assertEquals(stage.cues.lastIndex, stage.cueIndex)
        }
    }

    @Test
    fun `the last frame runs into the first`() {
        for (drill in drills) {
            val stage = stage(drill.id)
            stage.seek(0f)
            val start = stage.compose(800, 600).bones.copyOf()
            stage.seek(stage.seconds - 1e-4f)
            val end = stage.compose(800, 600).bones
            // The fourth number of a row is a distance; the others are parts of a rotation.
            for (i in start.indices) assertTrue(abs(start[i] - end[i]) < if (i % 4 == 3) 0.012f else 0.05f, "${drill.id} joint ${i / 12}: ${start[i]} ${end[i]}")
        }
    }

    @Test
    fun `every frame can be drawn`() {
        val kit = library.kit
        assertEquals(kit.vertexCount * 32, kit.indexStart - kit.vertexStart)
        for (drill in drills) for (left in listOf(false, true)) {
            val stage = stage(drill.id, left)
            var t = 0f
            while (t < stage.seconds) {
                stage.seek(t)
                val frame = stage.compose(1080, 1200)
                assertEquals(frame.draws.size * StageFrame.DRAW_FLOATS, frame.uniforms.size)
                assertEquals(kit.parents.size * 12, frame.bones.size)
                assertTrue(frame.scene.all(Float::isFinite) && frame.bones.all(Float::isFinite) && frame.uniforms.all(Float::isFinite), drill.id)
                assertTrue((0 until frame.markCount * StageFrame.MARK_FLOATS).all { frame.marks[it].isFinite() }, drill.id)
                for (draw in frame.draws) {
                    assertTrue(draw.first >= 0 && draw.count % 3 == 0)
                    assertTrue(draw.first + draw.count <= if (draw.isMark) frame.markCount else kit.indexCount)
                    assertTrue(draw.paint < kit.textures.size && draw.normals < kit.textures.size)
                }
                t += 0.21f
            }
        }
    }

    /** Hands, feet and head through the frame's own matrices, so this checks what will be on screen. */
    @Test
    fun `the athlete stays in the picture whatever its shape`() {
        val kit = library.kit
        val joints = listOf("Head", "LeftHandMiddle3", "RightHandMiddle3").map(kit::joint)
        for (drill in drills) for ((w, h) in listOf(1080 to 1000, 900 to 1600, 1600 to 900)) for (left in listOf(false, true)) {
            val stage = stage(drill.id, left)
            stage.cover(top = 0.08f, bottom = 0.14f)
            var t = 0f
            while (t < stage.seconds) {
                stage.seek(t)
                val frame = stage.compose(w, h)
                for (j in joints) {
                    val p = FloatArray(3) { row -> (0..2).sumOf { (frame.bones[j * 12 + row * 4 + it] * kit.heads[j * 3 + it]).toDouble() }.toFloat() + frame.bones[j * 12 + row * 4 + 3] }
                    p[0] = p[0] * frame.scene[48] + frame.scene[49]
                    val clip = FloatArray(4) { row -> frame.scene[row] * p[0] + frame.scene[4 + row] * p[1] + frame.scene[8 + row] * p[2] + frame.scene[12 + row] }
                    assertTrue(clip[3] > 0.1f, drill.id)
                    assertTrue(abs(clip[0] / clip[3]) < 1f && clip[1] / clip[3] in -0.72f..0.84f, "${drill.id} $w x $h at $t: ${clip[0] / clip[3]} ${clip[1] / clip[3]}")
                }
                t += 0.13f
            }
        }
    }

    @Test
    fun `playing moves on, pausing holds, and time slows through a contact`() {
        val stage = stage("jump-smash-and-follow")
        val smash = stage.cues.first { it.label == "Smash" }.seconds
        stage.seek(1f)
        assertTrue(stage.advance(0f), "a new position needs a picture")
        assertFalse(stage.advance(0.016f), "a still one does not")
        stage.playing = true
        assertTrue(stage.advance(0.016f))
        val normal = stage.time - 1f
        stage.seek(smash)
        stage.advance(0.016f)
        assertTrue(stage.time - smash < normal * 0.5f)
        stage.speed = 0.25f
        stage.seek(1f)
        stage.advance(0.016f)
        assertEquals(normal * 0.25f, stage.time - 1f, 1e-3f)
        stage.speed = 1f
        repeat(600) { stage.advance(0.016f); assertTrue(stage.time in 0f..stage.seconds) }
    }

    @Test
    fun `a chosen camera arrives and then rests`() {
        val stage = stage("jump-smash-and-follow")
        val before = stage.compose(900, 900).scene.copyOf()
        for (camera in stage.cameras.drop(1)) {
            stage.choose(camera)
            assertEquals(camera, stage.camera)
            var frames = 0
            while (stage.advance(0.016f)) assertTrue(++frames < 240, "$camera never rests")
            assertNotEquals(before.toList(), stage.compose(900, 900).scene.toList())
        }
        stage.orbit(0.1f, 0.1f)
        assertEquals(StageCamera.AROUND, stage.camera)
        assertTrue(StageCamera.FRONT !in stage("wall-shuttle-drive-rally").cameras, "a wall would hide the athlete")
        assertTrue(StageCamera.COURT !in stage("dead-bug-core-control").cameras)
    }

    @Test
    fun `a left-hander is the mirror image in a shirt that still reads`() {
        val kit = library.kit
        val right = stage("jump-smash-and-follow").compose(900, 900)
        val left = stage("jump-smash-and-follow", leftHanded = true).compose(900, 900)
        assertEquals(1f, right.scene[48])
        assertEquals(-1f, left.scene[48])
        fun painted(frame: StageFrame) = frame.draws.filter { it.count > 0 && it.paint >= 0 }.map { kit.textures[it.paint] }.toSet()
        assertTrue("jersey" in painted(right) && "jersey_left" !in painted(right))
        assertTrue("jersey_left" in painted(left) && "jersey" !in painted(left))
        assertEquals(right.scene[8 * 4 + 1], left.scene[8 * 4 + 1], 1e-3f)
        assertEquals(right.scene[8 * 4] + left.scene[8 * 4], 6.1f, 1e-3f)
    }

    @Test
    fun `shaders agree with the blocks they read`() {
        for ((_, program) in StageShaders.gles) {
            assertTrue("void main()" in program.vertex && "void main()" in program.fragment)
            if ("Bones {" in program.vertex) assertTrue("vec4 b[${library.kit.parents.size * 3}]" in program.vertex)
        }
        for (program in StageProgram.entries) assertTrue("${StageShaders.metalName(program)}Vertex" in StageShaders.metal)
    }
}
