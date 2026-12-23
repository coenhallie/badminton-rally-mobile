# Tracking accuracy: second sweep, plan

2026-12-22. Follows the joint flight solver (`feat/joint-shuttle-flights`, `docs/3d-replay.md`).
Everything below was measured on five labelled clips before it was planned; the numbers are the
evidence, not targets to tune towards.

**Finding that sets the order.** The detector already has the right shuttle position among its
candidates in 263 of 266 labelled frames. What is lost is lost later: the far player in the
worker, where the feet stand, and the last shot of the rally.

## Global constraints

- Never write an em dash in code, comments, docs or commit messages: use a plain "-".
- No agent attribution anywhere: no `Co-Authored-By`, no "Generated with".
- Commit on the task's own branch only. No push, no deploy, no merge, no bare `git stash`.
- Test first: write the failing test, see it fail for the right reason, then the change.
- Quality, simplicity and maintainability decide. No fallback or compatibility layer for old
  builds or stored formats: the app is not in production.
- One implementation: a decision that lives in `:analysis` is not repeated in Swift, Compose or
  Python.
- Constants come with the reason or measurement behind them, in the surrounding comment style.
- Comments and docs are plain and short, and describe the code as it is, not its history.
- Do not hand-edit generated files. Do not edit CHANGELOG.md in a task: it is written once at the end.
- Benchmark: `~/shuttl-corpus/shuttle-3d/bench.sh <worktree> <suffix>` after
  `./gradlew :analysis:compileKotlinJvm :shared:compileKotlinJvm`. Read its README. Its labels were
  made by an AI and verify picture positions, never depth. Wrong positions must stay 0 and
  "dead" must not rise.
- Do not tune against the labels frame by frame. A rule needs a physical reason.

### Task 1: The worker keeps the far player (badminton-tracker)

Branch `fix/far-player-slot`, worktree `/Users/coenhallie/projects/badminton-tracker-far-player`.

**Defect A, reproduced.** `PlayerIdentityTracker` (`backend/modal_supabase_processor.py`), while
`calibration_complete` is false, hands every player id the skeleton nearest to that id's last
position. Once the far player has been seen (`positions[0]` filled) and then drops out for one
frame, the only skeleton left, the near player, is returned for BOTH ids. Then:

- `_run_calibration` returns early with one skeleton, and `_complete_calibration_from_net_line`
  returns because both ids have been seen, so calibration never ends while one person is visible;
- `PlayerZoom.observe` is told slot 0 was emitted, at the near player's box, so the follow window
  sits on the wrong person and the far half is never searched again.

Trace on a 640x368 copy: frame 4 in `[near, far]` out `[(0, far), (1, near)]`; frame 5 in
`[near]` out `[(0, near), (1, near)]`; the same on every later frame.

**Required behaviour.**

1. With a net line, a skeleton is only ever handed to the player who owns its side of the net,
   from the first frame on, under the same rule as after calibration (`_claimable_skeletons`,
   including the net band). The fixed-sides invariant in the class docstring already says so.
   Prefer removing the special case over adding one: with a net line the sides are known, so
   there is nothing to calibrate. Keep "Both players stayed on one side of the net line ...
   ignoring the net line" working if it still can occur, or show in the report why it cannot or
   must not (read the invariants suite and `docs/2026-07-25-metric-pipeline-audit.md` first).
2. With or without a net line, one skeleton is never returned for two player ids in one frame.
3. A lone player is still emitted from the start when the net line says which side they are on
   (the IMG_4795 fix, commit df8dede).

**Defect B, reproduced.** `player_zoom.search_imgsz` enlarges the searched half by a fixed 1.5.
In a 640x368 video the far player is about 48 px tall, so the model sees 72 px and finds nobody:
0 of 39 searches. At 3.0 it finds them.

4. The search enlarges the region so that a standing player at the half's FAR edge is tall enough
   for the pose model, computed from the marks (the height of 1.7 m there in pixels, from the
   same metres-to-pixels the headroom uses), not from a fixed factor. Aim for the size at which
   the searches above succeed (about 145 px at the model input at scale 3.0). It never searches
   more coarsely than today's 1.5, still rounds up to 32 and still stops at `SEARCH_MAX_IMGSZ`.
   At 1080p on the corpus the far player is about 95 to 145 px tall in the frame, so today's
   sizes should change little there: report the before and after for each corpus court.

**Tests.** Extend `backend/scripts/verify_tracker_invariants.py` and
`backend/scripts/verify_player_zoom.py` in their own style, each check failing before the change.

**Evidence required in the report.** In
`/private/tmp/claude-501/s/636481999001/scratchpad/low/`: `low368.mp4`, `m368.json` (marks),
`lowcmp.py` usage in `~/shuttl-corpus/shuttle-3d/ev/lowcmp.py` (reads a text dump made with
`DumpKt`; see "Helpers"). Prototype result to reach or beat: 92 of the first 150 frames with a
real far player (both ankles sure), median 0.07 m from the full-resolution position, nobody
twice; 1080p unchanged at 97 of 100. The worker's log line "frames with a far-side player"
counts a person per id and was fooled by this defect: count real far ankles instead.

### Task 2: Feet stand on the floor, ankles do not (`:analysis`)

Branch `feat/foot-height`, worktree `.claude/worktrees/foot-height`.

**Defect.** `NearPlayer.groundPoint` takes the ankle midpoint and projects it with the FLOOR
homography. The ankle joint is about 9 cm above the sole. The ray through it meets the floor
behind the player, seen from the camera, by `0.09 * distance / camera height`:

| camera height, distance from the net | far baseline | near mid court |
|---|---|---|
| 1.8 m, 10 m (phone on a low stand) | 0.9 m | 0.4 m |
| 2.3 m, 19 m (handheld) | 1.0 m | 0.6 m |
| 3.1 m, 17 m (broadcast) | 0.7 m | 0.4 m |
| 9.7 m, 28 m (high broadcast) | 0.3 m | 0.2 m |

Checked on pictures of planted feet in three clips: the corrected point sits in the shoe, at or
slightly above the sole, never below it.

**Required behaviour.**

1. A player's `courtPosition` is where the ray through the ankle midpoint passes ankle height,
   projected straight down: `ReplayCamera.onFloor(pixel, height)` with one shared constant for the
   ankle's height. `ReplayBody` uses its own `.075` for the same thing: one constant for both, and
   `ReplayBody`'s `bias` reconsidered now that the track no longer stands on the raw floor hit.
2. The correction belongs where the court position is made, so heatmap, base position, movement,
   zones, contacts and replay all get it from one place.
3. When the marks give no camera (`ReplayCamera.calibrate` is null) the floor homography is all
   there is; the position is then what it is today. Say so in the comment.
4. Gates tuned on the raw projection must not start rejecting real players: `onCourt`'s margins
   (the near player behind the baseline now lands nearer the camera), `plausibleScale` (which
   wants the scale at the measured pixel), `GroundSupport`, `FarAnkleCalibration`, `SidePath`,
   and the contact and review thresholds that read `courtPosition`. Compare the number of samples
   per side before and after on every benchmark clip and on the corpus videos that
   `TwoPlayerCorpusTest` and `CloudLocalRunCorpusTest` use. Coverage must not drop; where it does,
   explain which gate and fix the cause.
5. Corpus references that hold ankle positions projected on the floor carry the same bias. Compare
   like with like (project the reference pixels the same way) rather than loosening a limit.
   Any changed expectation in a test needs its reason in the report.

**Prototype result to reach (moving the ankle pixels before the solver):** `new_both` 224
positions, 156 hits, 138 shot directions; L4 21. `new_near` 207, 149, 129.

**Tests.** A synthetic low camera: a player standing at a known spot, ankles 9 cm up, comes out
within a few centimetres on both sides of the net; the same through a moving camera; no camera
leaves the floor projection.

### Task 3: The last shot of the rally (`:analysis`)

Branch `feat/last-shot`, worktree `.claude/worktrees/last-shot`.

**Defect.** `FlightFit` only knows flights that cross the net and end at the other player. The
last shot of a rally often goes into the net and drops along it, or down to the floor with nobody
near. 16 of the 35 labelled frames that have a 2D position and no 3D one are such last shots.

**Required behaviour.** After `chain` has settled a run's flights, when nothing follows the last
settled flight for long enough that the rally is over:

1. Explain what is seen next as one of: a flight that lands (ends on the floor, on either side of
   the net), a flight that ends in the net (ends in the net's plane at or below the tape), and
   then the drop from there to the floor (starts at the net, slowly, ends on the floor).
2. It is launched from where the last settled flight arrived, by that side's player. The settled
   flight's side decides the direction; there is no guessing which way it went.
3. Nothing is launched from the floor: when the settled flight already ended down there, what
   still moves is a bounce or somebody picking it up. The prototype without this rule produced
   seven false flights.
4. These endings do NOT enter the search over spans. That was measured: it adds solving work and
   nothing else.
5. A rally's real return is never replaced by an ending, and nothing appears on frames where the
   shuttle is dead.
6. Everything downstream that assumes "a flight crosses the net" or "a flight ends at a player"
   must cope: `ReviewFlight`, `RacketContact`, `EndingCue`, `FinalDescent`, `ReplayRallies`,
   `ShotType`, `RallyContinuity`, `CourtReplay` and the net clearance shown to the user. No racket
   contact, receiver or shot type may be read off a landing or a net drop. If `Flight` needs to
   say how it ended, add that to the model once, and use it.
7. `FinalDescent` recovers some last shots for display after the fact. Decide whether it is still
   needed, by measurement, and remove it if not.

**Prototype** (exploration, not code to copy): `/private/tmp/claude-501/s/636481999001/scratchpad/last-shot-prototype.diff`.
It contains three ideas behind flags; only `post` (function `lastShot`) is wanted. `last` and
`bridge` are rejected. Result to reach: `new_both` 227 positions, 159 hits, 136 shot directions,
0 wrong, 4 dead; `new_near` at least 215.

**Tests.** Synthetic flights through a synthetic camera, in the style of the existing `replay`
tests: into the net and down; landing in court; landing out; a normal return is untouched; a
bounce after landing gives nothing; a shuttle picked up and thrown gives nothing.

**Speed.** Report the solver's time on the benchmark before and after, measured alternately.

### Task 4: Say what will spoil an analysis before it runs (`:shared`, Android, iOS)

Branch `feat/analysis-warnings`, worktree `.claude/worktrees/analysis-warnings`.

A coach finds out that a video or its marks were not good enough after waiting for the analysis,
or never. Two things are known beforehand. Both are notes. Neither blocks anything: rally clips
still work.

**A. Low resolution.** A 640x368 match kept 21 positions of the far player in nine minutes. On the
same scene the far player was found in 94% of the frames at 1080p and 88% at 720p.

1. One shared function gives the note for a video's width and height, or null. It speaks when the
   shorter side is below 720. Unknown size (0) says nothing.
2. Copy: "This video is 640 x 368. Players and the shuttle are small at that size and can be
   missed. Use the original recording if you have it." with the video's own numbers.
3. It shows on the options step ("What to analyze"), above the list, on both platforms, for both
   the cloud and the on-device run.

**B. Marks that do not fit a court.** Twelve marks fix an 8-parameter homography, so their own
misfit measures how far off they are. With normal noise of 2 / 5 / 7 / 10 / 15 px (at 1920 wide)
added to good marks, `sqrt(sum of squared pixel residuals / 16)` reads 2.1 / 5.0 / 6.9 / 10.1 / 15.1
(median). Marks made by hand in the corpus read 3.1 to 6.7. Marking error up to 5 px costs the 3D
replay nothing; at 10 px it loses a third of the shuttle and some courts are refused outright.

4. One shared function estimates the marking error in pixels at 1920 wide from a complete marking:
   fit court to pixels over all twelve marks with the existing solver, 24 equations minus 8
   parameters. Labels resolve near and far as `courtPositions()` does. Null when it cannot be fitted.
5. Above 7 px the marking screen says so and names the point that is furthest off:
   "These points don't fit a court. Net-Left looks furthest off: tap it to move it, or use Find
   court." The name comes from `CourtMarkingSpec.fullLabels`. When the marks cannot be fitted at
   all: "These points don't fit a court. Clear them and tap the corners again, or use Find court."
6. "Furthest off" must name the wrong point when one point is wrong. A least-squares fit is pulled
   towards a bad corner, so check with one point displaced by 15 to 60 px, each of the twelve in
   turn, on the corpus courts; leave each point out in turn if the plain residual names a wrong one.
7. It takes the place of the note under the instruction line, through `screenNote`, so both
   platforms say the same at the same moment. It outranks every other note except
   `FIND_FAILED`'s, which answers a button the coach just pressed, and nothing shows while busy.
   It goes away with the edit that fixes the marks. Continue stays enabled.

**Tests.** Shared unit tests for both functions, for the noise figures above (fixed seed), for
item 6 and for the order of notes; platform tests where the screens already have them. Then look
at both screens, light and dark, on a phone-sized iOS simulator and the Android emulator.

### Task 5: The phone cuts the rallies its replay already sees (`:analysis`, `:shared`)

On `feat/tracking-accuracy`, after tasks 2 and 3 are merged there.

On the phone, clips come from the gradient and shot-gap detectors plus two passes for what they
miss (`includeFlatExchanges`, `includeObservedExchanges`). The 3D flights are solved afterwards and
are never asked. Measured on 29 labelled rallies with the phone's own input: the clips cover 26;
with rallies made of two or more flights less than 2 s apart they cover 28, with no new false clip.

**Required behaviour.**

1. `LocalAnalysisCoordinator` solves the flights once, uses them to add the rallies the detectors
   missed, and hands the same flights to the replay. The solver must not run twice.
2. A rally is added only where there is no clip, by the existing rule (`withAdditionalRallies`,
   `RALLY_GAP_SECONDS`): no existing clip moves, grows or merges.
3. It needs at least two flights, each starting within 2 s of the last one's end, joined as a rally
   is: struck from alternating sides, as consecutive flights are. A warm-up knock-up between
   rallies may still qualify, as it does for the detectors.
4. The cloud path does not change: `rally_clips` stays the rally truth for a cloud video.
5. Added rallies start at the first flight's launch and end at the last flight's end, and get the
   usual clip padding.

**Evidence.** Rallies covered before and after on the five clips, using
`~/shuttl-corpus/shuttle-3d/ev/ralscore.py` (labels in `R*.csv`) with `devA` inputs.

## Helpers

- `DumpKt`: `java -cp <kt5/out>:<analysis classes>:<jars> DumpKt file.raw` prints one line per
  person: frame, then 17 `x,y,confidence`. Compiled in
  `/private/tmp/claude-501/s/636481999001/scratchpad/trk/kt5/out`; jars in
  `~/shuttl-corpus/shuttle-3d/cp3.txt`.
- Java: `/Applications/Android Studio.app/Contents/jbr/Contents/Home`.

## Outcome

Built on 22 December 2026, on local branches: `feat/tracking-accuracy` here and
`fix/far-player-slot` in badminton-tracker. The worker is not deployed and nothing was run on a phone.

| `new_both`, five clips | Before | After |
|---|---:|---:|
| 3D positions | 218/266 | 225/266 |
| Hits | 158/173 | 156/173 |
| Shots the right way | 135/149 | 138/149 |
| Wrong positions | 0 | 0 |

- **Task 1.** On the 640x368 copy the far player went from 0 to 99 of 150 frames, a median of
  7 cm from where he stands at full resolution. 1080p did not change.
- **Task 2.** Gave nearly all of the gain above.
- **Task 3.** The numbers under "Result to reach" were wrong evidence: only three of the prototype's
  ten endings were right in the video. The benchmark compares picture positions, so a wrong
  explanation in 3D can still score. The version that was built shows an ending only when the shuttle
  turns at the hit. That leaves one on `new_both` and seven over all twenty runs.
- **Task 4.** Both notes are on both platforms. One corpus court (0a654e34) gets the marking note on
  its saved marks.
- **Task 5.** Clips cover 28 of the 29 rallies on `devA`, from 26, and 27 on `devC`, from 21.

Open: a shuttle tossed up off the floor can be solved as a flight across the net. The chain sometimes
settles a shot into the net as a drive at the other player. Repeat removal and overlapping windows are
not on the phone yet: `devC` shows what they would give.

### Decisions made while building

Each one with what it costs if it is wrong.

1. "The recommended steps" are the five tasks. Repeat removal and overlapping windows on the phone wait:
   one more task later.
2. Clips follow the flights only for analyses on the phone. A cloud analysis misses about 3 of 29 rallies
   as before, and the replay lists them.
3. Bad marks get a note at marking time, not a new court finder.
4. No marking note while the screen is busy, the one on saved marks included: one line in `screenNote`.
5. The Skeleton panel uses the corrected feet too: a small signature change on both platforms.
6. Court 0a654e34 keeps its note: one note too many.
7. A clip window that ended one picture late was fixed here. Cloud replays with repeated pictures change by
   one picture: one line to revert.
8. Two groups of flights 2 to 3.1 s apart stay two clips: one rally cut in two, both halves kept.
9. Marks that pass but give no 3D camera get no note, because a camera can fail for other reasons. With 5 to
   6 px of error that is 7 to 11% on bangkok2e and up to 4% on phone58.

### Also open

- The worker keeps only two people per picture before the tracker sees them, and its Python scorers still
  read the raw feet. Both are older than this work.
- Shots that can be missed: along the line of sight, and `hold 1379`, by 4 cm. `tuned 2300` settles as a
  flight to the other player.
- Shots that can be wrong, in simulation: a shuttle caught, held and dropped (52 of 500), and a clip off the
  tape that drops behind the net, drawn as stopped by it. A lying shuttle whose detections jump costs up to
  2.3 s of solving.
- Movement after a last shot with no flight behind it lengthens that rally, at most 0.6 s in the twenty runs.
- Saved coach calls hang on the times of a rally and can show as unmatched after a new analysis.
- The choice of status text is there twice, in `ReplayCourt.kt` and `ReplayCourt.swift`.
- `deleteMatch` in `ScoringBoardUITests.swift` loops without a limit when a delete cannot succeed.
