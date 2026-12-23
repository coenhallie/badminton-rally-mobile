package com.badmintontracker.shared.exercises.stage

/** The athlete, once, and every drill's performance on demand. [files] reads from the `drill3d` folder in the app. */
class StageLibrary(private val files: StageFiles) {
    val kit: StageKit by lazy { StageKit(files) }

    fun stage(exerciseId: String, leftHanded: Boolean): DrillStage =
        DrillStage(kit, files.read("motion/$exerciseId.bin"), leftHanded)

    /** The WebP behind a position in [StageKit.textures]. */
    fun texture(index: Int): ByteArray = files.read("tex/${kit.textures[index]}.webp")
}
