package com.badmintontracker.android.drillstage

import android.opengl.EGL14
import android.opengl.EGLSurface
import android.view.Choreographer
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.badmintontracker.shared.exercises.stage.DrillStage
import com.badmintontracker.shared.exercises.stage.StageCamera
import com.badmintontracker.shared.exercises.stage.StageCue

/**
 * A drill that is playing on screen. The clock and camera run on the engine's thread; what the
 * controls show is copied back here as Compose state, and what they ask for is posted across.
 */
internal class LiveStage(
    private val engine: StageEngine,
    exerciseId: String,
    leftHanded: Boolean,
    playing: Boolean,
) {
    /** What the controls need to know that never changes. Null until the drill is read. */
    class Outline(val seconds: Float, val cues: List<StageCue>, val cameras: List<StageCamera>)

    var outline: Outline? by mutableStateOf(null)
        private set
    var time by mutableFloatStateOf(0f)
        private set
    var cueIndex by mutableIntStateOf(0)
        private set
    var playing by mutableStateOf(playing)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var camera by mutableStateOf(StageCamera.COACH)
        private set

    /** True once there is a picture, so the stage can fade in instead of flashing empty. */
    var painted by mutableStateOf(false)
        private set

    // The engine's thread only.
    private lateinit var stage: DrillStage
    private var target: EGLSurface = EGL14.EGL_NO_SURFACE
    private var width = 0
    private var height = 0
    private var visible = true
    private var waiting = false
    private var stale = true
    private var last = 0L
    private val tick = Choreographer.FrameCallback(::onFrame)

    init {
        engine.post {
            stage = engine.library.stage(exerciseId, leftHanded)
            stage.playing = playing
            if (playing) stage.seek(0f)
            outline = Outline(stage.seconds, stage.cues, stage.cameras)
            report()
            wake()
        }
    }

    fun attach(surface: Surface, width: Int, height: Int) = engine.post {
        target = engine.window(surface)
        this.width = width
        this.height = height
        stale = true
        wake()
    }

    fun resize(width: Int, height: Int) = engine.post {
        this.width = width
        this.height = height
        stale = true
        wake()
    }

    /** Fractions of the height that controls or system bars lie over; see [DrillStage.cover]. */
    fun cover(top: Float, bottom: Float) = engine.post {
        stage.cover(top, bottom)
        wake()
    }

    /** Returns only when nothing can draw to the surface any more, as its owner is about to free it. */
    fun detach() = engine.postAndWait {
        engine.cancelFrame(tick)
        waiting = false
        if (target != EGL14.EGL_NO_SURFACE) engine.release(target)
        target = EGL14.EGL_NO_SURFACE
    }

    fun show(visible: Boolean) = engine.post {
        this.visible = visible
        last = 0L
        wake()
    }

    fun togglePlaying() = play(!playing)

    fun play(on: Boolean) = ask { it.playing = on }

    fun cycleSpeed() = ask { it.speed = if (it.speed == 1f) 0.5f else if (it.speed == 0.5f) 0.25f else 1f }

    fun seek(seconds: Float) = ask {
        it.playing = false
        it.seek(seconds)
    }

    fun showCue(index: Int) = ask { it.showCue(index) }

    fun stepBy(cues: Int) = ask { it.showCue(it.cueIndex + cues) }

    fun choose(camera: StageCamera) = ask { it.choose(camera) }

    fun orbit(dx: Float, dy: Float) = ask { it.orbit(dx, dy) }

    fun zoom(by: Float) = ask { it.zoom(by) }

    private fun ask(change: (DrillStage) -> Unit) = engine.post {
        change(stage)
        report()
        wake()
    }

    private fun wake() {
        if (waiting || !visible || target == EGL14.EGL_NO_SURFACE || !::stage.isInitialized) return
        waiting = true
        engine.onNextFrame(tick)
    }

    private fun onFrame(nanos: Long) {
        waiting = false
        if (!visible || target == EGL14.EGL_NO_SURFACE) return
        val elapsed = if (last == 0L) 0f else (nanos - last) / 1e9f
        // Sixty pictures a second are plenty, also on a faster screen.
        if (last != 0L && elapsed < 0.013f) {
            wake()
            return
        }
        last = nanos
        val moving = stage.advance(elapsed)
        if (moving || stale) {
            stale = false
            engine.show(target, stage.compose(width, height), width, height)
            report()
            painted = true
            wake()
        } else {
            // At rest: no more frames until something is asked for.
            last = 0L
        }
    }

    private fun report() {
        time = stage.time
        cueIndex = stage.cueIndex
        playing = stage.playing
        speed = stage.speed
        camera = stage.camera
    }
}
