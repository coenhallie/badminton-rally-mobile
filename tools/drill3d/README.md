# The 3D drills

These scripts author the 61 drills the apps play in 3D, check them, and write `drill3d/` at the repo root, which
Android and iOS both bundle. How the apps draw them: `docs/plans/2026-12-22-drills-in-3d-design.md`.

    ./go.sh            # check every drill and write everything (about half a minute)
    ./go.sh <id> ...   # only these drills
    ./go.sh kit        # only the athlete, equipment, textures and finger poses

`go.sh` stops with an error when a drill breaks a rule in `check.py`: a planted foot that slides, a limb that
over-reaches, something under the floor, a loop that does not close, a shuttle that misses the strings or the net's
far side.

| File | What it does |
|---|---|
| `drills_court.py`, `drills_floor.py` | The performances: key poses, footsteps, hands, cues, camera. Start here to change a drill |
| `smash.py` | The jump smash, hand-keyed. Its swing is the source of every other overhead |
| `court.py` | What on-court drills share: strokes, footwork, shuttle feeds |
| `rig.py`, `hands.py` | Turns a performance into joint rotations; finger poses, with the solved thumbs cached in `thumb.json` and `fist.json` |
| `gear.py`, `props.py` | Racket, shuttle, net, bands, bench and the rest |
| `bake.py`, `check.py` | Builds one drill and tests it |
| `export.py` | Writes `kit.bin`, `tex/` and `motion/<id>.bin` |
| `look.py`, `montage.py` | Preview sheets from Blender |
| `test_smash.py` | The solver still gives the approved jump smash |
| `build_human.py`, `finalize.py`, `paint_kit.py` | The athlete: body, clothes, paint. Needed only to change the look |

Needs Blender 5.2; changing the body also needs the MPFB extension and its asset packs.

The scripts read `output/drill3d/` (`stage1.blend`, `player.blend`, `drill.json` and the source textures), which is not
in git. Keep it: without it the athlete has to be built again. The files in `drill3d/` are generated, so change the
scripts and run `go.sh` instead of editing them.

Two garments need credit, which the drill screen shows (`ExercisesCopy.STAGE_CREDITS`): shorts "Male swimming trunks
01" by Mindfront (CC BY 4.0) and "Tennis shoes" by punkduck (CC BY 3.0), both adapted. The rest of the body, hair and
kit is CC0.
