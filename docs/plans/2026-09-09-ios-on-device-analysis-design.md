# Design: the on-device analysis pipeline on iOS

**Date:** 2026-09-09
**Status:** Implemented, except where §7 says otherwise (2026-09-09)
**Implements:** Stage 2 of `2026-08-31-on-device-analysis-pipeline-design.md`
("Phase 1 on iOS"), plus the Phase 2 platform work Android has since shipped.
**Reference convention:** a bare `§N` means a section of *this* document;
`pipeline §N` means a section of the 2026-08-31 design; `stage1 Task N` means a
task of `2026-08-31-stage1-device-layer-plan.md`.

Android analyses a match on the phone today: it cuts rallies into clips, tracks
where the near player stood, keeps the skeleton, and draws all three on an
Analytics detail screen. iPhone has the Analytics *list* and nothing behind it.
Every row on that list is `ANALYSABLE` forever, because `hasStoredTrack` is
hardcoded `false` (`AnalyticsRows.swift`), and the only thing an "Analyze"
button can do is send the video to the cloud.

This design closes that. It is a **platform-layer port**, not a second
implementation of the analysis: `:analysis` is already a Kotlin Multiplatform
module with `iosArm64`, `iosX64` and `iosSimulatorArm64` targets, and
`LocalAnalysisCoordinator` is already in `commonMain` behind a one-method
injected seam. What iOS is missing is the four things the seam does not cover -
decode, inference, storage, and the screens.

---

## 1. What exists today, on each side

| | Android | iOS |
|---|---|---|
| `:analysis` (geometry, shuttle track, rally detection, near-player selection) | used directly | **compiles for iOS already**, not yet reachable from Swift (§3.1) |
| `LocalAnalysisCoordinator`, `AnalysisPlan`, `DeviceThroughputRepository` | used | in the framework, unused |
| `LocalInferenceEngine` implementation | `AndroidLocalInferenceEngine` | **missing** |
| decode | `VideoFrameSource` (MediaExtractor + MediaCodec) | **missing** |
| preprocessing | `FramePreprocessor` | **missing** |
| model runners | TrackNet, detector, pose | **missing** |
| ONNX Runtime | `onnxruntime-android` 1.20.0 | **missing** |
| track / skeleton / clip stores | `PlayerTrackStore`, `SkeletonStore` | **missing** |
| clip cutting | `ClipCutter` (MediaCodec + MediaMuxer) | **missing** |
| run orchestration | `LocalAnalysisRunner` + a foreground service | **missing** (§4) |
| Analytics list | `AnalyticsScreen` | ported, in sync |
| Analytics detail (heatmap / base / skeleton) | `AnalyticsDetailScreen` and five panels | **missing** |
| cloud-or-device choice at court marking | `CourtMarkingScreen` offers both | cloud only |

The list line is the one that decides the shape of the work: **everything above
the line is shared code iOS can call, and everything below it is Swift that has
to be written.** The 2026-08-31 design bought that split deliberately
(pipeline §5.1), and this is the stage that collects on it.

---

## 2. What "in sync with Android" means here, exactly

Three different things, and they are worth separating because only two of them
are achievable.

**Numerically in sync.** The same video, marked the same way, must produce the
same rallies, the same clip bounds and the same player track on both phones.
This is achievable and it is the point: everything downstream of `RawInference`
is one Kotlin implementation running on both platforms, so parity reduces to
parity of `RawInference` itself. §3 is about protecting that.

**In sync in what the coach can do and see.** The same screens, the same
controls, the same words. Achievable, and §5 covers it.

**In sync in when the work can run.** *Not* achievable, and §4 says so rather
than pretending otherwise.

---

## 3. The engine

### 3.1 `:analysis` becomes visible to Swift

`shared/build.gradle.kts` declares `api(project(":analysis"))`, which is what
puts `RawInference`, `PlayerTrack` and `AnalysisResult` in the generated
`Shared.h` - they are reachable from `:shared`'s own public API, so the
compiler drags them along. Free-standing functions are not: `heatmapToCoord`,
`medianBackground` and `selectNearPlayer` appear nowhere in the header, because
no exported signature mentions them.

Add `export(project(":analysis"))` to the framework block. One line, and it is
the line that keeps this port from growing a second implementation of the
shuttle heatmap postprocessing.

That matters more than it looks. Pipeline §5.4 conceded exactly one
two-language implementation - the heatmap blob detection - and paid for it with
a committed golden vector, on the assumption that the iOS side would be Swift.
Stage 1 deleted that concession by going Android-first, where `:analysis` runs
unchanged. **This design keeps it deleted.** `heatmapToCoord`'s threshold, its
`max_area = 100` blob rejection and its weighted centroid are subtle enough
that two implementations would drift, and there is no reason to have two.

### 3.2 ONNX Runtime, same version, same graphs

`microsoft/onnxruntime-swift-package-manager` at tag **1.20.0** - the same
version `gradle/libs.versions.toml` pins for Android. Added through XcodeGen's
`packages:`, not CocoaPods: this project has no workspace, and introducing one
would collide with the `embedAndSignAppleFrameworkForXcode` pre-build script
that produces `Shared.framework`.

The same `.onnx` files run on both platforms. **Not CoreML.** Converting would
invalidate every parity oracle this repo has built - `check_tracknet_parity.py`,
`pose_parity.py`, `:analysis:compareResults` - and would do it in exchange for
speed that has not been shown to be needed on an iPhone. If the Neural Engine
turns out to be worth it later, it arrives as ONNX Runtime's CoreML execution
provider behind the same `OnnxSession` seam, with its own parity gate.

Checked before committing to this: the three graphs are fp16 *internally* and
`float32` at the boundary (`elem_type 1` on every input and output), with fully
static shapes. So the Objective-C binding's plain `float` tensors are enough,
and no fp16 plumbing is needed.

**InpaintNet is not ported, because Android never implemented it.**
`TrackNetRunner`'s KDoc names an `InpaintNetRunner` that does not exist, and
pipeline §6.3 records why: on both measured videos it filled zero frames, and
production's own PyTorch path fills zero too. Porting a stage Android does not
run would be a divergence, not parity. The stale Android KDoc is a real defect
and is listed in §7.

### 3.3 Decode: `AVAssetReader`, sequentially

Three walks of the file, two of which decode. The two that decode match
`VideoFrameSource` exactly:

1. **A background pass.** Production computes the median background from up to
   300 frames sampled evenly across the whole video, and that background is an
   input to the *first* inference of the main pass, so it cannot be computed
   lazily.
2. **The main pass**, one frame at a time, no seeking.

Android reaches the 300 sampled frames with `MediaMetadataRetriever.getFrameAtIndex`,
which seeks. **iOS does not seek at all: it reads the whole file sequentially
and keeps the frames whose index is in the sampled set.** `AVAssetImageGenerator`
is the only frame-indexed-looking API on this platform and it is not
frame-indexed at all - it seeks by *time*, and on the variable-frame-rate corpus
a time-derived index lands on a different frame than production's
`cap.set(CAP_PROP_POS_FRAMES, idx)`. A sequential pass gets the exact frames by
construction. It costs one extra decode of the file with no inference attached,
which is small beside a pass that runs three models per frame, and it is
*more* faithful than Android's, not less.

**The third walk counts frames and decodes nothing.**
`AVAssetReaderTrackOutput` with `outputSettings: nil` vends samples in the
format they are stored in, which makes counting container parsing rather than a
decode - the direct analogue of Android's `MediaExtractor` sample walk. It
matters more than it sounds: `nominalFrameRate` times duration is an estimate,
on this corpus it is the wrong estimate, and the count sets every frame index
and therefore every rally boundary.

**The background pass gets a tenth of the progress bar.** It is minutes of work
on a long match, and a bar that only starts moving once the models do reads as a
run that never started. Android does not need this - its background pass is 300
seeks - and it is the reason the two platforms' bars cannot be compared tick for
tick.

The sample indices themselves come from `backgroundSampleIndices`, which
reproduces `np.linspace(..., dtype=int)`'s truncation. That belongs in
`:analysis` so both platforms read one implementation; today it sits in
Android's `VideoFrameSource`. Moving it is §7's work, not a blocker.

Timestamps come from `CMSampleBufferGetPresentationTimeStamp`, never `i / fps`,
for the reason pipeline §5.2 gives and the reason the repo has already been
bitten by: a pose drawn on a seeked frame looks like a phantom.

Pixel format is `kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange` - the YUV the
decoder actually produces, not BGRA. Letting AVFoundation convert would hand
the colour decision to a framework whose matrix choice is undocumented and
version-dependent, and §3.4 is precisely about not doing that.

### 3.4 Preprocessing is where parity is won or lost

`FramePreprocessor` is ported line for line, including the two findings that
took measurement to establish and that no reimplementation would rediscover:

- **BT.601 limited range**, on footage that declares BT.709. Production decodes
  with OpenCV's `VideoCapture`, which does not pass the container's colour space
  to swscale, so swscale falls back to BT.601. Measured across four candidate
  matrices, BT.601-limited is off by a mean of 1.56/255 and the file's own
  declared BT.709-limited by 3.45 (pipeline §6.4). Matching the cloud's
  implementation beats matching the standard it claims to follow.
- **OpenCV's pixel-centre resize mapping**, `(dst + 0.5) * scale - 0.5`. The
  naive `dst * scale` is off by half a source pixel on every frame feeding every
  model.

The one structural difference from Android is the chroma layout: MediaCodec's
`YUV_420_888` gives three planes with per-plane strides, and iOS's biplanar
format gives Y in plane 0 and interleaved CbCr in plane 1. That is a different
*address* for the same sample, not a different sample, so the arithmetic is
identical and only the indexing changes.

This is verified, not assumed. §6 says how.

### 3.5 Clip cutting

`AVAssetReader` plus `AVAssetWriter`, re-encoding rather than stream-copying,
for the reason Android and the cloud both re-encode: rally bounds are
frame-accurate and a stream copy snaps to the nearest keyframe.

`AVAssetExportSession` is the shorter route and is rejected: its
`timeRange` honours `AVAssetExportPresetPassthrough`-style keyframe snapping in
practice, and it gives no control over whether audio is carried, which the
clips do not need.

### 3.6 Model distribution

The three graphs used - `tracknet.fp16.onnx` (22.7MB), `badminton.fp16.onnx`
(6.2MB), `posen.fp16.onnx` (6.3MB) - total **35.2MB**, staged into the app
bundle by a build script that copies them out of `tools/models/onnx`, exactly as
`androidApp/build.gradle.kts` stages them into assets.

They are not committed: `tools/models/onnx/` is gitignored derived output. So
the script needs the same escape hatch Android's task has - Android takes
`-PonnxModelsOptional=true` and CI passes it; iOS takes `ONNX_MODELS_OPTIONAL=YES`
and the `ios-app` CI job sets it. A build without models compiles, packages and
cannot analyse a video, and says so.

`inpaintnet.onnx` is bundled on Android and used by nothing (§3.2). It is not
bundled here.

**Attribution travels with the weights.** The MIT notice obligation
stage1 Task 10 Step 5 records applies to this bundle too; the iOS licences
screen gets the same `TrackNetV3-LICENSE.txt` entry Android's does.

---

## 4. Background execution: the one thing that cannot be in sync

Android holds a foreground service and a wake lock for the whole run
(`LocalAnalysisService`), so a coach can lock the phone and come back to
finished clips. **iOS has no equivalent and will not get one.** What it has:

- `beginBackgroundTask` - seconds to a low minute, intended for finishing a
  request, not for running a model over 6,000 frames.
- `BGProcessingTaskRequest` - runs when the system chooses, typically
  overnight on charge, and can be terminated at any moment. It cannot be made
  to start when the coach presses a button.

So the honest options are: run only while the app is in front, or promise
background analysis and deliver a run that dies silently at 4%.

**Decision: foreground-only, stated in the UI, with the idle timer disabled
while a run is in flight.**

- `UIApplication.shared.isIdleTimerDisabled = true` for the duration, so the
  screen does not lock under a running analysis. This is the direct analogue of
  Android's wake lock and it is what makes a 20-minute run survivable.
- On `scenePhase` reaching `.background`, the run is **reported as paused**,
  and it is **not cancelled**: the system freezes the process seconds later and
  thaws it on return, so the pass carries on from the frame it was on and the
  coach comes back to a run that finishes. `resumeFromBackground` clears the
  state on the way back to `.active`. Cancelling would throw away minutes of
  work the OS was about to hand back intact, and the first draft of this did
  exactly that: it threw `CancellationError` above the track write, so a run
  that had actually completed was discarded on the way out.
- `.inactive` is deliberately left alone. An app switcher glance, a control
  centre pull and a notification banner all pass through it while the app runs
  at full speed, and a row announcing a stopped analysis for each of them would
  be false.
- What is genuinely lost is a run the system kills while suspended, which takes
  everything not yet on disk with it. The track and the skeleton are written
  before clip cutting - minutes of work - so a kill during THAT step keeps them;
  a kill during the analysis itself keeps nothing, because at that point nothing
  has been written.
- The metric picker's time estimate says "keep Volleya open" on iOS. It is the
  same `AnalysisEstimate.describe()` string with one platform sentence after it,
  not a different estimate.

This is a real divergence from Android and it goes in pipeline §6's
intentional-divergence register (§7).

**Not decided here:** whether long videos should route to the cloud on iOS more
readily than on Android because of this. That is a capability-routing question,
pipeline §5.6 and Stage 4, and it needs measurements from an actual iPhone that
do not exist yet.

---

## 5. The screens

Everything on this list already exists on Android and is ported, not designed.
The point of listing them is that "the pipeline works" is not the deliverable -
the deliverable is that a coach cannot tell which phone they are holding.

**Court marking gains the target choice.** `CourtMarkingScreen` on Android ends
in a picker: analyse in the cloud, or on device, and for the device path a
metric selector (rally clips / player movement / skeleton) with a time estimate.
`CourtMarkingView` ends in a single "Start Analysis" button. It gains the same
picker and the same `MetricSelector`, reading the same
`estimateAnalysis` and `DeviceThroughputRepository` from `shared`.

**The Analytics list stops being a dead end.** Four things change in
`AnalyticsRows.swift` and `AnalyticsListView.swift`, and all four are comments
today that become false the moment a track can exist:

1. `hasStoredTrack: false` becomes a real lookup against the track store.
2. `buildAnalyticsRows` takes the device runner's liveness map as well as the
   cloud's, and `analyseAffordance` composes both, as Android's `affordanceFor`
   does. Its "ONE liveness source, not two" KDoc is rewritten, not left to rot.
3. A `READY` row becomes tappable and opens the detail screen.
4. The `.dot` legend regains "- tap to view", which was dropped only because
   there was nothing to tap.

**The detail screen** is `AnalyticsDetailScreen`'s port: a `VolleyaPillTabs` row
(already ported) over Heatmap / Base / Skeleton, each tab offered only when it
has content.

**The panels**, in the order they are worth building:

| panel | what it draws | Android source | state |
|---|---|---|---|
| Heatmap | where the near player stood, on a court | `HeatmapPanel`, `CourtHeatmapView` | **done** |
| Base | per-rally base position | `BasePositionPanel`, `BasePositionFormat` | **done** |
| Skeleton | joints over playback, with the metrics strip and graph | `SkeletonPanel`, `SkeletonOverlay`, `MetricsStrip`, `MetricGraph` | **done** |

The detail screen with one panel is not a reduced port: `availablePanels` on
Android already gates each tab on having content and falls back to a plain
"HEATMAP" heading when only one does, so this is the same screen in the state
Android draws whenever the other two are empty.

`availablePanels` itself moved to `shared` with the skeleton panel, so the tab
set is one rule rather than a three-case Android enum beside a two-case Swift
one. All three arguments are real now: `hasBoundedClips` is the entry's stored
clips, resolved beside the track.

**Where the panels read from is this screen's, not each panel's.** Android's
three panels each resolve their own track, clips and skeleton, because
`remember(entryId)` keys the reads to the entry and they run once. SwiftUI has no
such key, so a panel resolving its own would re-parse a megabyte of track on
every redraw - the per-row file cost `storedTrackIds` exists to keep off the
Analytics list, reintroduced one screen deeper. `AnalyticsDetailView` reads all
three on opening and on a run settling, and hands them down. It is also what
makes the tab set and the panel behind it structurally unable to disagree about
which run they are showing.

The base positions themselves are `basePositions` in `:analysis`, called from
Swift, and the sentence under the court is `describeBase` - moved to `shared`
with its tests rather than written a second time in Swift, for the reason §3.1
gives: a signed distance from the service line with a rounding rule and a
left/right convention is exactly the shape two implementations drift on. Its
metre formatting is `metricText`'s own, so the base panel and the metrics strip
cannot round the same measurement two different ways.

`CourtCard` is one view now, drawn by both the heatmap and the base positions, so
the two courts a coach reads against each other cannot end up differently
proportioned.

**The clips a run cut are reachable.** Android has a "Clips on this phone" route
off the drawer row's menu, with a looping player over each cut rally, and it
exists so the two pipelines can be judged on what they actually produce -
rally counts can match while the clips are cut at the wrong moment. iOS had the
files on disk and nothing that opened them; `LocalClipsView` is that route, and
the same menu gained Android's "Player heatmap" item beside it.

**The chrome.** `BackgroundWorkAction` and `LocalAnalysisBanner` have shared
state models (`BackgroundWork`, `DeviceWork`, `deviceWorkLabel`) already in
`shared`, so the port is the SwiftUI, not the logic. Two things had to be
decided rather than copied:

- **Where the state lives.** androidApp provides `BackgroundWork` as a
  composition local around the NavHost, so no screen signature carries a
  progress concern. `@Environment` is the direct analogue and is what iOS uses,
  provided by a `BackgroundWorkScope` around Home. The scope is its own small
  view on purpose: reading the work is what establishes the observation that
  fires on every progress callback, and here that re-evaluates the wrapper and
  nothing else - the content is built by `RootView` and only the bars that
  actually read the key follow. `BackgroundWork` itself is a plain value in the
  environment rather than the model, so a toolbar is never observing the runner.
- **Where the device half comes from.** `BackgroundWorkModel.work` is computed,
  not stored, and reads `runner.deviceWork` at the moment it is asked. That is
  what makes the ring live without the model subscribing to the runner at all.
  Only the cloud half is held, because a cloud failure is a TRANSITION between
  two readings of the entry list rather than a state on it; that diff is
  `failureTransitions` in `shared` now, with androidApp's `collect` and iOS's
  `for await` each keeping only the previous map.

The indicator sits on the eight bars androidApp puts it on. Court marking is
deliberately not one of them, on either platform: it is the screen a run is
started FROM.

The banner departs from androidApp in one place. Over there each finished run
lists its clips as buttons over a dialog, because there was no screen that
showed them; iOS has `LocalClipsView`, which draws every cut rally with its
bounds and loops it, so the banner routes there instead of growing a second,
worse clip list.

---

## 6. How this is verified

The whole argument of §2 is that parity reduces to `RawInference` parity, so
that is where the evidence has to be.

**Throughput, before the picker quotes anything.** Measured 2026-09-09 and
recorded in `tools/models/reports/ios-throughput-simulator.md`. Two findings:
build configuration moves the per-frame cost by 3.8x, because the preprocessing
is a per-pixel loop that `-Onone` does not optimise; and the S23 seeds
`DeviceThroughput` ships are not defensible on this platform. What is still
missing is a real iPhone, and until it exists the picker's first estimate on iOS
is a reference Android device's.

**Throughput, before the picker quotes anything.** Measured 2026-09-09 and
recorded in `tools/models/reports/ios-throughput-simulator.md`. Two findings:
build configuration moves the per-frame cost by 3.8x, because the preprocessing
is a per-pixel loop that `-Onone` does not optimise; and the S23 seeds
`DeviceThroughput` ships are not the right shape for this platform. What is
still missing is a real iPhone, and until one exists the picker's first estimate
on iOS is a reference Android device's.

**Preprocessing, on the simulator, against the committed fixture.** stage1
Task 12 produced reference tensors from production's OpenCV. The Swift
`FramePreprocessor` is held to the same threshold the Kotlin one is, on the same
frames. This runs in the existing `iosAppTests` target and needs no models.

**`heatmapToCoord` needs no iOS test at all** - it is the Kotlin one, called
from Swift. That is the payoff of §3.1 and it is worth stating so nobody adds a
Swift copy "for symmetry".

**Decode, on the simulator.** The corpus video decodes to exactly 5,972 frames
at 29.73572449542545 fps, a number stage1 Task 11 pinned against both the
container and `results.json`. A different count on iOS shifts every frame index
and therefore every rally boundary, and is a finding rather than a rounding
difference.

**`RawInference`, device against device.** The real gate. Run the same corpus
video through both engines and diff the emitted `RawInference`. Everything
downstream is one implementation, so this single comparison covers rallies,
clip bounds and the player track at once. `RawInferenceCodec` already gives both
sides a byte format to write.

Tolerances follow pipeline §10: exact for anything discrete - frame count,
frame indices, visibility flags - and relative `1e-6` for floats is *too tight*
here and deliberately not used, because two different decoders are involved.
The shuttle-position threshold is the one number this design cannot set from a
desk; it is set from the first paired run and recorded in the plan.

**End to end, by hand.** Import a video on an iPhone, mark the court, analyse on
device, watch clips appear, open the heatmap, scrub the skeleton. Then the
awkward one §4 exists for: background the app mid-run and come back.

**Looked at, on the simulator.** The chrome, over a real on-device run: a
generated 90-frame video seeded as a local video by a host-bundle test, then
marked and analysed through the app's own screens.
`docs/screenshots/2026-09-09-ios-background-work-indicator.png` is the ring in the
Analytics bar at 34% with its sheet open, over the row that says the same thing;
`-analysis-banner.png` is what the finished run left on Home. The numbers are
honest for a synthetic clip - no shuttle, so no rallies and no clips.

The indicator's own navigation is walked too, because `goToMatches` dismisses
nine bindings at once and this file's `CreateFlowDestination` comment is an
on-device account of SwiftUI not settling a pop on one binding racing a push on
another. From an analysed match's detail screen - two pushes deep, with a run in
flight - the ring's sheet opens and "Go to matches" lands on Home with the drawer
open on the matches list, which is what androidApp's `launchSingleTop` plus
`pendingDrawerOpen` does.

The part no screenshot answers is whether the ring is LIVE, and two things assert
it rather than showing it. `BackgroundWorkTests` starts a real run and samples
`work` until it settles, which covers the model; the walkthrough reads the
indicator's accessibility label - which IS the work label, percentage included -
once a second and fails unless it changes, which covers `@Environment` inside a
`ToolbarItem`. That was an open question: `@Observable` tracking through a
`ForEach` was one until the ring moved, and through a toolbar it was a new one.

**Looked at, on the simulator.** The Base panel over a seeded fixture - a track
with five rallies' worth of samples and five clip windows, written by a throwaway
test in the host bundle, in the same `xcodebuild` invocation as the walkthrough
because every install rotates the container:
`docs/screenshots/2026-09-09-ios-base-panel.png` and
`-base-panel-rallies.png`. Five dots, the whole-match ring, the numbers, and the
sentence per rally with "in front of" appearing for the one base inside the
service box. The heatmap was re-checked in the same pass, because both courts now
come out of one `CourtCard`.

**Looked at, on the simulator.** A live run driven from the drawer, which is
the surface the device-liveness fix is about:
`docs/screenshots/2026-09-09-ios-drawer-row-analyzing-on-device.png`. The row's
Analyze button is gone, its overflow menu with it, the status line reads
"Analyzing on device…" on one line in the column Android had to drop the
percentage for, the ring turns, and the four rows below it keep their own
buttons. It updates live, which is the part no test covers: the row reads the
runner's state through `state(for:)` inside a `ForEach`, and whether
`@Observable` tracks that was an open question until the ring moved.

**Looked at, on the simulator, for the two panels this pass added.** A fixture
skeleton, track and set of cut clips were seeded into the app container by a
throwaway test in the host bundle (the simulator cannot produce them: an
`ONNX_MODELS_OPTIONAL` build bundles no graphs), and a throwaway XCUITest walked
to each screen and held it while a `simctl io screenshot` loop ran alongside.

- `docs/screenshots/2026-09-09-ios-local-clips-list.png` - the three cut rallies
  with their bounds and lengths.
- `docs/screenshots/2026-09-09-ios-local-clip-player.png` - one of them looping
  in a half-height sheet.
- `docs/screenshots/2026-09-09-ios-skeleton-panel.png` - the tab row, the joints
  over the frame, the stance line between the ankles, the collapsed strip with
  its page dots, and the graph. Note the absent right elbow reading as an en
  dash rather than a stale number.
- `docs/screenshots/2026-09-09-ios-skeleton-all-measurements.png` - the expanded
  grid.
- `docs/screenshots/2026-09-09-ios-skeleton-knee-selected.png` - after tapping
  the Knee L tile: the strip turned to that tile's page on its own, the arc
  moved to the left knee, and the graph's header, range and curve followed.

What a screenshot cannot answer was asserted instead, in the same throwaway
UI test:

- A tap on the graph seeks, and a horizontal drag scrubs. Neither starts
  playback - scrubbing a curve is not a reason to start playing, and the frame
  under the finger is the thing being looked at.
- A **vertical** drag started on the graph does not scrub, and the page scrolls
  under it. This one needs a control to mean anything: the same drag started on
  the tile grid is asserted to move the page first, so "the page did not scroll"
  cannot pass for "the page had nowhere to scroll". It failed on the first
  three attempts, which is why it is written down here: androidApp's
  `detectHorizontalDragGestures` yields a vertical drag to the scroller and a
  SwiftUI `DragGesture(minimumDistance: 0)` does not - it claims the touch on
  touch-down, so a finger put on the card to scroll the page scrubbed the video
  and the page stayed still. The port needs a tap gesture and a drag with a real
  minimum distance, both `simultaneousGesture`, and the direction read once per
  gesture.

**Not verified, and not verifiable here.** The §4 claim that the OS freezes the
process mid-decode and thaws it with the pass intact rests on reasoning, not on
observation: `LocalAnalysisRunnerTests` calls `suspendForBackground` and
`resumeFromBackground` by hand, in the foreground, which proves what the states
do and nothing about what the system does to a real run. This needs the same
iPhone the parity gate needs. Two things to watch for when it exists: that a run
survives a full lock-screen round trip, and that a long video does not simply get
jetsammed while suspended.

The `.paused` presentation itself has not been seen on a screen either, and
cannot be here: the app is in the background whenever the state is set, so its
one genuine audience is the app switcher's snapshot of the scene - which is a
real audience, since checking the card is how a coach asks whether the analysis
is done. The pill it draws is the in-progress pill minus its spinner, at the
same opacity, so what has not been looked at is the word, not the geometry.

---

## 7. Register: what this changes elsewhere, and what it leaves behind

**New intentional divergence, iOS from Android.** Foreground-only analysis (§4).
Belongs in pipeline §6.

**Android defects found while reading, not fixed by this design.**

- `LocalVideoRowItem` gated its overflow menu on `canRemove || canEditDetails`,
  while the menu also holds "Clips on this phone" and "Player heatmap". A row
  that could do neither of the first two - an analysed video mid-upload - hid
  the two items pointing at what its analysis produced, and they were then
  reachable from nowhere. **Fixed in this pass on both platforms**, since the
  iOS menu is a port of that one and shipping the port with the bug in it would
  have been building the divergence in on purpose.

- `TrackNetRunner`'s KDoc names an `InpaintNetRunner` that does not exist, and
  `ModelCatalog.INPAINTNET` carries a long comment about a graph nothing loads.
  `inpaintnet.onnx` is bundled into the APK and read by nothing. Small, and it
  is exactly the kind of stale comment this codebase treats as a defect.
- `backgroundSampleIndices` was production-parity arithmetic living in an
  Android UI-layer file. **Moved to `:analysis` in this pass**, since iOS needs
  it and a second copy was the alternative; its tests moved from `androidTest`
  to `commonTest` with it, where CI runs them.
- `TrackNetRunner` reports progress of exactly 1.0 on the last full sequence,
  which `LocalInferenceEngine`'s own contract forbids: completion is the
  coordinator's to report after the analysis that FOLLOWS inference. The
  coordinator's `coerceAtMost(0.999f)` hides it, so the visible symptom is only
  that Android's bar sits full through rally detection and clip cutting. iOS
  clamps in the engine; Android still does not.
- Nothing deleted what an on-device analysis wrote. A match removed from the app
  kept its track, its skeleton and its cut clips - tens of megabytes of
  re-encoded video - for the life of the install, reachable by nothing.
  `RallyApp` already had the callback for it (`onLocalVideoRemoved`); Android
  simply never passed one, because its videos are `content://` handles it must
  not delete and the analysis beside them was never considered. **Fixed in this
  pass on both platforms**, over the same four store names, since writing the
  iOS half against a leak the other side still had would have been building the
  divergence in on purpose.
- `DeviceThroughputRepository` records what a run achieved without knowing which
  build produced it. A Debug build measures 3.8x slower here than a Release one,
  and a developer running Debug teaches the estimator that this phone is four
  times slower than it is - and the estimate persists. **Fixed in this
  pass**, since iOS needs it and a second copy was the alternative.
**iOS defects found by review after the first pass, all fixed here.**

- `analyse` was a method of a `@MainActor` class and so main-actor isolated,
  which put `tracks.save`, the skeleton write and `ClipCutter.cut` - a full
  re-encode of every rally - on the main thread. `LocalAnalysisRunnerTests`
  covers it now, and fails without the `nonisolated`.
- The suspend path cancelled a run that the OS had only frozen, and threw above
  the track write, so a completed run's output was discarded. See §4.
- The Analytics list watched the whole state map, so it re-read one file header
  per row on every progress callback - the per-row cost `storedTrackIds` exists
  to avoid, reintroduced. It watches the set of settled runs instead.
- `AnalysisFiles.deleteAll` was written and never called, which is where the
  leak above was found.
- `isDeviceRunInFlight` was ported, tested and then never called from anything
  that ships. Android asks it in three places - the drawer row's Analyze button,
  the same row's Remove, and the local player's toolbar - and iOS asked it in
  none: only the Analytics list was covered, and only because
  `analyseAffordance` happens to consult the device state on its own. So the
  drawer offered "Analyze" over a run already in flight (court marking, then
  nothing, which is the Android defect the function's own KDoc says it exists to
  prevent) and offered "Remove from app", which deletes the source copy out from
  under a live decoder - and, once the leak above was closed, the clips
  directory out from under a live encoder. `LocalVideoStatus.canAnalyze` and
  `canRemove` take the device state now, and `rowStatus` ports Android's
  device-first precedence for the line above them.

**Landed, and what has not.** Everything §5 lists is in: the engine, the stores,
the clip cutter, the run orchestration, the target picker, the metric selector,
the Analytics list wiring, the heatmap, the clips screen, the skeleton panel, the
Base panel, the chrome indicator and the analysis banner. What is left is the
`RawInference` device-against-device comparison that is the design's real gate
(§6), which needs the corpus video, an iPhone and an Android phone, none of which
this machine has.

**Found by the chrome walkthrough, and fixed here: iOS court marking placed
every mark in the wrong place, and could not reach the near half of the court at
all.**

`CourtMarkingView` attached its tap gesture AFTER `.position(...)`. That modifier
returns a view filling its parent with the child drawn at a point inside it, so
the gesture reported locations in the `GeometryReader`'s space while `place`
read them as the frame's. The court is 16:9 in a column about twice as tall, so
every mark landed the letterbox inset - about 137pt of a 226pt frame - below the
finger, and any tap past roughly 40% of the frame mapped beyond its bottom edge
and was dropped silently by `tapGesture`'s own bounds guard. The near half of the
court, which is the half this whole pipeline tracks a player on, could not be
marked.

Found by driving the real screen: a walkthrough placed twelve points at known
positions and five landed, all of them displaced by exactly the inset, and the
seven that vanished were exactly those below the threshold the inset predicts.
Two independent signatures of the same cause. The fix is the modifier order -
every gesture goes on the framed view, above `.position` - which also repairs the
magnify centroid and the pan, since both read the same space.

Both configurations are checked, not just the easy one. `CourtTapMath.inverse`
is only right if the tap, the offset and the scale share a space, and the
reorder moved all three at once; the zoomed case is the one the screen's own copy
recommends ("Pinch to zoom for accuracy") and the one where a residual error
would scale with the zoom rather than being a constant anyone would notice. A
walkthrough pinches to 2.2x and places a mark in the lower part of the frame -
the region the unfixed screen could not reach at all - and the marker lands on
the tap.

This is not a defect the port introduced and it is not androidApp's: over there
the tap arrives in the Canvas's own coordinates. Every court marked on an iPhone
before this is wrong, and re-marking is the only way to correct one.

**Found by the Base panel, not fixed.**

- The detail screen's navigation bar has no background of its own, so a page long
  enough to scroll draws its content straight through the title. The heatmap and
  the skeleton are short enough that it never showed; the Base panel's rally list
  is not (`docs/screenshots/2026-09-09-ios-base-panel-rallies.png`). One line to
  fix, but the bar treatment is shared with the Analytics list, the clip list and
  the labels screen, so it is a decision about all of them rather than about this
  panel.
- A rally whose base sits within a ring's radius of the whole-match marker has its
  number drawn inside that ring. Android places the number at the DOT's centre
  plus the ring radius, so a dot near the overall marker puts its label inside a
  ring drawn around a different point; the port inherits it exactly. Legible,
  because the numbers are drawn last, but tight. Both platforms.

**Moved to `shared` by the skeleton panel, rather than written twice in Swift.**
`graphSegments` and its window walk, `visibleKinds`, `metricLabel`,
`metricText`/`formatMetric`/`metricRangeLabel`, `MetricSample`, the `CourtFit`
copy (`skeletonFooter`, `courtWarning`, `skeletonDetail`) and `availablePanels`.
All of them were androidApp-only and all of them are rules the two platforms
must not disagree about; `graphSegments` in particular is a binary search and a
one-sample-past-each-edge walk, which is the `heatmapToCoord` shape §3.2 refuses
to have two of. Their tests moved with them into `commonTest`, where they now
run against the iOS targets too. Two accessors were added to `MetricKind` for
it - `rangeStart` and `rangeEnd` - because `ClosedFloatingPointRange` reaches
Swift with untyped bounds.

`metricText`'s metre formatting changed in the move: `String.format("%.2f")`
does not exist in commonMain, and the hand-written replacement rounds the
magnitude (HALF_UP) rather than using `roundToInt`'s ties-toward-positive-
infinity, which would have rounded -0.125 m and 0.125 m two different ways
either side of the service line. Pinned in `MetricsFormatTest`.

**Deliberately not in this pass.**

- Recovering from a run the system killed while suspended. `states` is in
  memory only, so a coach who loses one relaunches to a row that says nothing
  happened, with a live Analyze button and no account of the twenty minutes.
  Detecting it means persisting enough of a run to know one was interrupted,
  which is a store and a lifecycle of its own, and Android - where a foreground
  service makes the case rarer but not impossible - does not do it either.
- Cloud sync of locally-produced results (pipeline §5.5). Android does not do it
  either; adding it on iOS first would be a divergence in the wrong direction.
- Capability routing (pipeline §5.6, Stage 4). Needs iPhone throughput numbers
  that do not exist.
- The in-app A/B comparator (pipeline §5.7). The desktop CLI covers the
  measurement this stage needs.
- CoreML execution (§3.2).
