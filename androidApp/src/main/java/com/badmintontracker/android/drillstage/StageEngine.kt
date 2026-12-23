package com.badmintontracker.android.drillstage

import android.content.Context
import android.graphics.Bitmap
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.LruCache
import android.view.Choreographer
import android.view.Surface
import com.badmintontracker.shared.exercises.stage.StageFrame
import com.badmintontracker.shared.exercises.stage.StageLibrary
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * The one place that owns the GPU for drills: a thread, a GL context and the painter on it. The live
 * stage and the stills on library cards share the athlete's mesh and textures this way, and none of
 * it touches the main thread.
 */
internal class StageEngine private constructor(context: Context) {
    private val assets = context.applicationContext.assets
    private val thread = HandlerThread("drill-stage", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val stills = object : LruCache<StillKey, Bitmap>(STILL_BYTES) {
        override fun sizeOf(key: StillKey, value: Bitmap) = value.allocationByteCount
    }

    // Everything below belongs to the thread.
    val library = StageLibrary { path -> assets.open("drill3d/$path").use { it.readBytes() } }
    private val display: EGLDisplay by lazy {
        eglGetDisplay(EGL_DEFAULT_DISPLAY).also { check(eglInitialize(it, IntArray(2), 0, IntArray(2), 1)) { "EGL: ${eglGetError()}" } }
    }
    private val config: EGLConfig by lazy { configure(4) ?: configure(0) ?: error("No OpenGL ES 3 surface on this device") }
    private var context: EGLContext = EGL_NO_CONTEXT
    private var painter: StagePainter? = null
    private var idle: EGLSurface = EGL_NO_SURFACE

    data class StillKey(val exerciseId: String, val leftHanded: Boolean, val width: Int, val height: Int)

    fun cachedStill(key: StillKey): Bitmap? = stills.get(key)

    /** A picture of the drill's key moment. Drawn once, then kept while there is room. */
    suspend fun still(key: StillKey): Bitmap = cachedStill(key) ?: suspendCancellableCoroutine { waiting ->
        handler.post {
            // Scrolled past before its turn came: do not draw it.
            if (!waiting.isActive) return@post
            val picture = stills.get(key) ?: draw(key).also { stills.put(key, it) }
            waiting.resume(picture)
        }
    }

    fun post(work: () -> Unit) {
        handler.post(work)
    }

    /** For a surface that is about to go: nothing may draw to it once this returns. */
    fun postAndWait(work: () -> Unit) {
        val done = CountDownLatch(1)
        handler.post {
            work()
            done.countDown()
        }
        done.await(2, TimeUnit.SECONDS)
    }

    fun onNextFrame(callback: Choreographer.FrameCallback) = Choreographer.getInstance().postFrameCallback(callback)

    fun cancelFrame(callback: Choreographer.FrameCallback) = Choreographer.getInstance().removeFrameCallback(callback)

    fun window(surface: Surface): EGLSurface {
        prepare()
        return eglCreateWindowSurface(display, config, surface, intArrayOf(EGL_NONE), 0)
            .also { check(it != EGL_NO_SURFACE) { "EGL: ${eglGetError()}" } }
    }

    fun release(surface: EGLSurface) {
        eglMakeCurrent(display, idle, idle, context)
        eglDestroySurface(display, surface)
    }

    /** Paints to [surface] and shows it. */
    fun show(surface: EGLSurface, frame: StageFrame, width: Int, height: Int) {
        val painter = prepare()
        // A surface whose window has just closed cannot be made current; its owner is told in a moment.
        if (!eglMakeCurrent(display, surface, surface, context)) return
        painter.paint(frame, width, height)
        eglSwapBuffers(display, surface)
    }

    private fun prepare(): StagePainter {
        painter?.let { return it }
        context = eglCreateContext(display, config, EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0)
        check(context != EGL_NO_CONTEXT) { "EGL: ${eglGetError()}" }
        idle = eglCreatePbufferSurface(display, config, intArrayOf(EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE), 0)
        check(eglMakeCurrent(display, idle, idle, context)) { "EGL: ${eglGetError()}" }
        return StagePainter(library).also { painter = it }
    }

    private fun draw(key: StillKey): Bitmap {
        val painter = prepare()
        val (id, leftHanded, width, height) = key
        val surface = eglCreatePbufferSurface(display, config, intArrayOf(EGL_WIDTH, width, EGL_HEIGHT, height, EGL_NONE), 0)
        check(eglMakeCurrent(display, surface, surface, context)) { "EGL: ${eglGetError()}" }
        painter.paint(library.stage(id, leftHanded).compose(width, height, still = true), width, height)
        val pixels = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
        GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
        release(surface)
        // GL's first row is the bottom one.
        val upright = ByteBuffer.allocateDirect(pixels.capacity())
        val row = ByteArray(width * 4)
        for (y in height - 1 downTo 0) {
            pixels.position(y * row.size)
            pixels.get(row)
            upright.put(row)
        }
        upright.rewind()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            copyPixelsFromBuffer(upright)
            setHasAlpha(false)
        }
    }

    private fun configure(samples: Int): EGLConfig? {
        val wanted = intArrayOf(
            EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT or EGL_PBUFFER_BIT,
            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
            EGL_DEPTH_SIZE, 24,
            EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL_SAMPLES, samples,
            EGL_NONE,
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        return if (eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) && count[0] > 0) found[0] else null
    }

    companion object {
        private const val STILL_BYTES = 28 * 1024 * 1024

        @Volatile
        private var shared: StageEngine? = null

        fun get(context: Context): StageEngine =
            shared ?: synchronized(this) { shared ?: StageEngine(context).also { shared = it } }
    }
}
