package com.badmintontracker.android.drillstage

import android.graphics.BitmapFactory
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.badmintontracker.shared.exercises.stage.StageBlend
import com.badmintontracker.shared.exercises.stage.StageDraw
import com.badmintontracker.shared.exercises.stage.StageFrame
import com.badmintontracker.shared.exercises.stage.StageLibrary
import com.badmintontracker.shared.exercises.stage.StageProgram
import com.badmintontracker.shared.exercises.stage.StageShaders
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Paints a [StageFrame] with OpenGL ES 3 into whatever surface is current. Everything about what is
 * drawn, where and in which colour is decided in shared code; this only passes it on.
 *
 * Lives and dies on the thread that holds the GL context.
 */
internal class StagePainter(private val library: StageLibrary) {
    private val kit = library.kit
    private val programs = StageProgram.entries.associateWith(::link)
    private val textures = IntArray(kit.textures.size)
    private val white = texture { glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, ByteBuffer.allocateDirect(4).apply { putInt(-1).rewind() }) }

    private val buffers = IntArray(6).also { glGenBuffers(it.size, it, 0) }
    private val arrays = IntArray(2).also { glGenVertexArrays(it.size, it, 0) }
    private val shadowMap = IntArray(1)
    private val shadowTarget = IntArray(1)
    private var scratch: ByteBuffer = direct(64 * 1024)
    private val smooth = if (smoothSurface()) null else SmoothTarget()

    init {
        glBindVertexArray(arrays[KIT])
        glBindBuffer(GL_ARRAY_BUFFER, buffers[VERTICES])
        glBufferData(GL_ARRAY_BUFFER, kit.vertexCount * KIT_STRIDE, slice(kit.vertexStart, kit.vertexCount * KIT_STRIDE), GL_STATIC_DRAW)
        for (i in 0..4) glEnableVertexAttribArray(i)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, KIT_STRIDE, 0)
        glVertexAttribPointer(1, 3, GL_BYTE, true, KIT_STRIDE, 12)
        glVertexAttribPointer(2, 2, GL_FLOAT, false, KIT_STRIDE, 16)
        glVertexAttribIPointer(3, 4, GL_UNSIGNED_BYTE, KIT_STRIDE, 24)
        glVertexAttribPointer(4, 4, GL_UNSIGNED_BYTE, true, KIT_STRIDE, 28)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[INDICES])
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, kit.indexCount * 2, slice(kit.indexStart, kit.indexCount * 2), GL_STATIC_DRAW)

        glBindVertexArray(arrays[MARKS])
        glBindBuffer(GL_ARRAY_BUFFER, buffers[MARK_VERTICES])
        val stride = StageFrame.MARK_FLOATS * 4
        for (i in 0..2) glEnableVertexAttribArray(i)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, 0)
        glVertexAttribPointer(1, 2, GL_FLOAT, false, stride, 12)
        glVertexAttribPointer(2, 4, GL_FLOAT, false, stride, 20)
        glBindVertexArray(0)

        glGenTextures(1, shadowMap, 0)
        glBindTexture(GL_TEXTURE_2D, shadowMap[0])
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_DEPTH_COMPONENT24, StageFrame.SHADOW_SIZE, StageFrame.SHADOW_SIZE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_MODE, GL_COMPARE_REF_TO_TEXTURE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_FUNC, GL_LEQUAL)
        glGenFramebuffers(1, shadowTarget, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, shadowTarget[0])
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, shadowMap[0], 0)
        glDrawBuffers(1, intArrayOf(GL_NONE), 0)
        glReadBuffer(GL_NONE)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "The shadow map cannot be drawn to" }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        check(glGetError() == GL_NO_ERROR) { "The stage could not be set up" }
    }

    fun paint(frame: StageFrame, width: Int, height: Int) {
        // Textures are loaded on first use, before any state below is set.
        for (draw in frame.draws) if (draw.count > 0) {
            load(draw.paint)
            load(draw.normals)
        }
        upload(GL_UNIFORM_BUFFER, SCENE, frame.scene, frame.scene.size)
        upload(GL_UNIFORM_BUFFER, BONES, frame.bones, frame.bones.size)
        upload(GL_UNIFORM_BUFFER, DRAWS, frame.uniforms, frame.uniforms.size)
        upload(GL_ARRAY_BUFFER, MARK_VERTICES, frame.marks, frame.markCount * StageFrame.MARK_FLOATS)
        glBindBufferBase(GL_UNIFORM_BUFFER, 0, buffers[SCENE])
        glBindBufferBase(GL_UNIFORM_BUFFER, 1, buffers[BONES])
        glDisable(GL_CULL_FACE)
        glEnable(GL_DEPTH_TEST)

        glBindFramebuffer(GL_FRAMEBUFFER, shadowTarget[0])
        glViewport(0, 0, StageFrame.SHADOW_SIZE, StageFrame.SHADOW_SIZE)
        glDisable(GL_BLEND)
        glDepthMask(true)
        glDepthFunc(GL_LEQUAL)
        glClear(GL_DEPTH_BUFFER_BIT)
        glEnable(GL_POLYGON_OFFSET_FILL)
        glPolygonOffset(2.5f, 2f)
        for (draw in frame.draws) if (draw.castsShadow && draw.count > 0) {
            issue(draw, if (draw.isMark) StageProgram.MARK_SHADOW else StageProgram.SURFACE_SHADOW)
        }
        glDisable(GL_POLYGON_OFFSET_FILL)

        if (smooth == null) glBindFramebuffer(GL_FRAMEBUFFER, 0) else smooth.bind(width, height)
        glViewport(0, 0, width, height)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        glActiveTexture(GL_TEXTURE2)
        glBindTexture(GL_TEXTURE_2D, shadowMap[0])
        glDepthFunc(GL_ALWAYS)
        glUseProgram(programs.getValue(StageProgram.ROOM))
        glBindVertexArray(arrays[KIT])
        glDrawArrays(GL_TRIANGLES, 0, 3)
        glDepthFunc(GL_LEQUAL)
        for (draw in frame.draws) if (draw.count > 0) {
            if (draw.blend == StageBlend.SOLID) glDisable(GL_BLEND) else {
                glEnable(GL_BLEND)
                glBlendFunc(GL_ONE, if (draw.blend == StageBlend.OVER) GL_ONE_MINUS_SRC_ALPHA else GL_ONE)
            }
            glDepthMask(draw.blend == StageBlend.SOLID)
            if (!draw.isMark) {
                glActiveTexture(GL_TEXTURE0)
                glBindTexture(GL_TEXTURE_2D, if (draw.paint < 0) white else textures[draw.paint])
                glActiveTexture(GL_TEXTURE1)
                glBindTexture(GL_TEXTURE_2D, if (draw.normals < 0) white else textures[draw.normals])
            }
            issue(draw, if (draw.isMark) StageProgram.MARK else StageProgram.SURFACE)
        }
        glDepthMask(true)
        glBindVertexArray(0)
        // A tiled GPU need not write the depth out to memory.
        if (smooth == null) glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, intArrayOf(GL_DEPTH), 0) else smooth.resolve()
    }

    /** Whether the surface itself smooths edges. Asked once: every surface of the engine has the same configuration. */
    private fun smoothSurface(): Boolean {
        val samples = IntArray(1)
        glGetIntegerv(GL_SAMPLES, samples, 0)
        return samples[0] > 1
    }

    /**
     * Smooth edges where the system offers no smooth surfaces: paint to four samples a pixel off
     * screen, which every OpenGL ES 3 device can, and bring that together on the surface.
     */
    private class SmoothTarget {
        private val target = IntArray(1).also { glGenFramebuffers(1, it, 0) }
        private val stores = IntArray(2).also { glGenRenderbuffers(2, it, 0) }
        private var width = 0
        private var height = 0

        fun bind(width: Int, height: Int) {
            glBindFramebuffer(GL_FRAMEBUFFER, target[0])
            if (this.width == width && this.height == height) return
            this.width = width
            this.height = height
            store(stores[0], GL_RGBA8, GL_COLOR_ATTACHMENT0)
            store(stores[1], GL_DEPTH_COMPONENT24, GL_DEPTH_ATTACHMENT)
            check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "The smooth target cannot be drawn to" }
        }

        private fun store(buffer: Int, format: Int, attachment: Int) {
            glBindRenderbuffer(GL_RENDERBUFFER, buffer)
            glRenderbufferStorageMultisample(GL_RENDERBUFFER, 4, format, width, height)
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, attachment, GL_RENDERBUFFER, buffer)
        }

        fun resolve() {
            glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, intArrayOf(GL_DEPTH_ATTACHMENT), 0)
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0)
            glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL_COLOR_BUFFER_BIT, GL_NEAREST)
            glInvalidateFramebuffer(GL_READ_FRAMEBUFFER, 1, intArrayOf(GL_COLOR_ATTACHMENT0), 0)
            // A still is read back from the surface.
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
        }
    }

    private fun issue(draw: StageDraw, program: StageProgram) {
        glUseProgram(programs.getValue(program))
        glBindBufferRange(GL_UNIFORM_BUFFER, 2, buffers[DRAWS], draw.slot * DRAW_BYTES, DRAW_BYTES)
        glBindVertexArray(arrays[if (draw.isMark) MARKS else KIT])
        if (draw.isMark) glDrawArrays(GL_TRIANGLES, draw.first, draw.count)
        else glDrawElements(GL_TRIANGLES, draw.count, GL_UNSIGNED_SHORT, draw.first * 2)
    }

    private fun upload(target: Int, buffer: Int, data: FloatArray, count: Int) {
        glBindBuffer(target, buffers[buffer])
        if (count == 0) return
        if (scratch.capacity() < count * 4) scratch = direct(count * 8)
        scratch.clear()
        scratch.asFloatBuffer().put(data, 0, count)
        glBufferData(target, count * 4, scratch, GL_STREAM_DRAW)
    }

    private fun load(index: Int) {
        if (index < 0 || textures[index] != 0) return
        val file = library.texture(index)
        // Decoded with alpha multiplied in, which is what the shaders expect and what mipmaps need.
        val bitmap = checkNotNull(BitmapFactory.decodeByteArray(file, 0, file.size)) { "Texture ${kit.textures[index]} is unreadable" }
        textures[index] = texture {
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)
            glGenerateMipmap(GL_TEXTURE_2D)
        }
        bitmap.recycle()
    }

    private fun texture(fill: () -> Unit): Int {
        val id = IntArray(1)
        glGenTextures(1, id, 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, id[0])
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        fill()
        return id[0]
    }

    private fun link(which: StageProgram): Int {
        val source = StageShaders.gles.getValue(which)
        val program = glCreateProgram()
        for ((type, text) in listOf(GL_VERTEX_SHADER to source.vertex, GL_FRAGMENT_SHADER to source.fragment)) {
            val shader = glCreateShader(type)
            glShaderSource(shader, text)
            glCompileShader(shader)
            val ok = IntArray(1)
            glGetShaderiv(shader, GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "$which: ${glGetShaderInfoLog(shader)}" }
            glAttachShader(program, shader)
            glDeleteShader(shader)
        }
        glLinkProgram(program)
        val ok = IntArray(1)
        glGetProgramiv(program, GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "$which: ${glGetProgramInfoLog(program)}" }
        for ((block, point) in listOf("Scene" to 0, "Bones" to 1, "Draw" to 2)) {
            val index = glGetUniformBlockIndex(program, block)
            if (index != GL_INVALID_INDEX) glUniformBlockBinding(program, index, point)
        }
        glUseProgram(program)
        for ((name, unit) in listOf("uPaint" to 0, "uBump" to 1, "uShadow" to 2)) glUniform1i(glGetUniformLocation(program, name), unit)
        return program
    }

    private fun slice(start: Int, count: Int): ByteBuffer = direct(count).apply { put(kit.bytes, start, count).rewind() }

    private companion object {
        const val KIT_STRIDE = 32
        const val DRAW_BYTES = StageFrame.DRAW_FLOATS * 4
        const val KIT = 0
        const val MARKS = 1
        const val VERTICES = 0
        const val INDICES = 1
        const val MARK_VERTICES = 2
        const val SCENE = 3
        const val BONES = 4
        const val DRAWS = 5

        fun direct(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
    }
}
