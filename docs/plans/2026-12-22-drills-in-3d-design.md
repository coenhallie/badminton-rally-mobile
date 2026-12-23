# Drills in 3D: design

**Date:** 2026-12-22, built 2026-12-23
**Status:** Approved by Coen in chat ("That looks beautiful, can we implement that in the app?"); sequencing and
architecture were delegated. Built on both platforms. Still owed: a check on real phones and a coach's look at the
movements.
**Replaces:** the 2D drawings of `2026-11-23-drill-visuals-design.md`

## What changes for the user

Every one of the 61 drills plays as a real 3D scene: the Volleya athlete, a court or gym floor, the equipment the
drill needs and the shuttle's real flight. The scene leads the screen instead of sitting in two small tiles.

- **Library:** each card opens with a wide 3D still of that drill at its key moment, not a 60 dp thumbnail.
- **Drill screen:** a tap opens a full screen. The stage fills the upper part, with the current cue on it, camera
  choices, a scrubber with a stop per cue, play/pause and speed. The steps below light up with the motion.
- **Session:** the same stage leads the setup page and stays on screen during a set.

## Approaches considered

| Approach | Trade-off | Verdict |
|---|---|---|
| Shared scene in Kotlin, thin GL ES 3 and Metal painters | Two small renderers to own; identical look; no dependency | **Chosen** |
| Filament on Android, SceneKit or RealityKit on iOS | Two engines, two material systems to match by eye; SceneKit is no longer developed | Rejected |
| three.js in a web view | Fastest to build; heavy per card, slow to start, not native | Rejected |
| Pre-rendered video loops | No orbit, no left-hander lettering, 60+ MB | Rejected |

This is the split the app already uses for the court replay: shared code decides what a frame
contains, the platforms paint it.

## Parts

1. **`tools/drill3d/`** authors and checks the 61 performances and writes the files below. See its README.
2. **`drill3d/`** (5.4 MB) is what both apps bundle: `kit.bin` (athlete, equipment, finger poses), 15 textures and one
   `motion/<id>.bin` per drill. A file is a JSON header followed by little-endian numbers. Android copies the folder
   into its assets, iOS bundles it as a folder.
3. **`shared/.../exercises/stage/`** does all the thinking. `DrillStage` holds the clock, the cues and the camera, and
   composes a `StageFrame`: bones, lights, camera and a list of draws. `StageShaders` holds one shader source that
   becomes GLSL and Metal, so the look cannot drift apart.
4. **The painters** pass a frame to the GPU and decide nothing: `StagePainter` in `androidApp/.../drillstage/` (OpenGL
   ES 3) and in `iosApp/Sources/DrillStage/` (Metal). Each app has one `StageEngine` that owns the mesh and textures
   for the live stage and the card pictures.

The 2D drawing code is gone. The app is not in production, so there is no fallback path.

## Decisions worth knowing

- **Card pictures are painted on the phone**, once, off the main thread, and kept while there is room. Shipping 61
  pictures twice (left- and right-handed) would cost more than the whole 3D set and could go out of date.
- **The camera fits the drill, not the other way round.** It takes the whole range of the movement, including racket
  tip and band ends, and stands as close as it can without the controls covering the athlete. Close work (wrist and
  finger drills) frames hands and head. A card frames its own instant.
- **Metal shaders are compiled when the engine starts**, from the shared source. Nothing extra to install to build.
- **Smooth edges everywhere.** Four samples per pixel. Android asks for a smooth window and paints to a smooth buffer
  of its own where the system has none, as the emulator does not.
- **It rests.** Nothing is painted while the drill is paused, hidden or in the background, and never more than 60
  frames a second or 1.6 million pixels.
- **Reduce motion** opens the drill paused on its key moment; playing it stays one tap away.
- **During a session** the athlete works when the player works and stands dimmed in the rests.

## Rules the motion must meet

`tools/drill3d/check.py` tests these for every drill, and `DrillStageTest` tests the files the apps really load.

- Follow the drill's own written steps, equipment and cue, in real time and real metres.
- Planted feet and hands do not slide. No limb over-reaches. Nothing sinks into the floor. The loop closes.
- Every shuttle flies under gravity and drag, meets the strings, and clears the tape.
- One-sided exercises show one side; alternating exercises show both.
- Left-handers see the whole scene mirrored, with readable lettering.
