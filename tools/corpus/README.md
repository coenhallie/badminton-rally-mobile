# Verification corpus

The [checked-in fixtures](../../analysis/src/commonTest/resources/corpus/README.md) include real 25, 50 and fractional fps captures and one synthetic loader case. The recorded cloud comparison uses `DetectorClock.CloudCompatibility` to reproduce the worker’s frame thresholds and truncation. Local inference uses validated source timestamps when available.

## What a corpus entry is

For each video, a directory `<corpus_root>/<video_id>/` containing:

- `results.json` - the full cloud analysis output (shuttle positions, rallies,
  skeleton data, phase, fps, total_frames, etc)
- `video.json` - the `videos` table row for that video
- `clips.json` - the `rally_clips` table rows for that video, ordered by
  `rally_index`

Trimmed fixtures (the fields needed for analysis, normally over the full recording) land in `analysis/src/commonTest/resources/corpus/<name>/` with the
same three files. Frame numbers and timestamps in a trimmed fixture are not
rebased: an index in a fixture means the same thing it meant in the full
capture, so a fixture is always a window onto a specific full corpus entry,
never a renumbered clip.

**`video.json` differs between the two.** The full capture's `video.json` is
the entire `videos` table row, which carries production PII: `owner_id`,
`title`, `player_labels` (real people's names), and `storage_path`. That is
fine to keep locally - the full capture is never committed, see below - but
`trim_corpus.py` projects `video.json` down to only `id` and
`manual_court_keypoints` (the only field a fixture consumer reads today)
before writing the trimmed, committed fixture. Do not hand-copy a full
`video.json` into a fixture directory; always go through `trim_corpus.py`.

Run both scripts from the repo root; their paths (`corpus/`,
`analysis/src/commonTest/resources/corpus/`) are relative to it.

## How to capture

Requires `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY` in the environment.
Service role is required because `results.json` sits behind per-owner
storage RLS and capture needs to work for any video, not only the caller's
own.

### Local setup

If your recordings already live elsewhere, link that directory to `~/volleya-corpus` so the tools and tests can reuse them. You can also keep your existing configuration directory by substituting its path in the commands below.

The `service_role` key bypasses row-level security entirely, so it is kept
out of the repository and out of any shell history or transcript. Two things
live under `~/.config/volleya/`, both outside the git tree so neither can be
committed by accident:

- `corpus.env` (mode 600) - `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY`.
  The URL is not secret; it ships inside the apps. Only the key is.
- `venv/` - a virtualenv holding just `supabase-py`.

The venv exists because the host Python is the system 3.9 that also carries
`torch`, `ultralytics`, `numpy` and `cv2` for the model tooling. Installing
the Supabase client beside them risks resolving a shared transitive
dependency to a different version and breaking the model scripts for a task
that has nothing to do with them.

```bash
python3 -m venv ~/.config/volleya/venv
~/.config/volleya/venv/bin/python -m pip install supabase
```

Then capture with:

```bash
set -a; source ~/.config/volleya/corpus.env; set +a
~/.config/volleya/venv/bin/python tools/corpus/fetch_corpus.py <video_id> --out corpus
```

`set -a` exports what the file defines so the child process inherits it,
without the key ever appearing on a command line where `ps` or a shell
history file would capture it.

Exit codes: `2` when the credentials are absent, `1` when the video id has no
row, no `results_storage_path`, or the key is rejected. On any failure
nothing is written to stdout, so a failed capture cannot be mistaken for an
empty one.

Or, with credentials already exported some other way:

```bash
python tools/corpus/fetch_corpus.py <video_id> --out corpus
```

This writes `corpus/<video_id>/{results.json,video.json,clips.json}` and
prints a summary: phase, fps, total_frames, rally count, rally_clips row
count, shuttle visibility fraction, and skeleton_data frame count.

Pick videos that differ from each other: one with many short rallies, one
with long rallies, and one where the cloud produced a low rally count. A
video still at `phase1` has no `skeleton_data`, which is fine for the
on-device gates work but will not serve later pose-related work, so note
which captured videos are `phase1` versus `completed` when recording them
below.

The full corpus is never committed to this repository. It is large binary
and JSON output tied to specific production video rows, and it lives outside
the repo (wherever `--out` points, kept locally or in private storage).

## How to trim

```bash
python tools/corpus/trim_corpus.py corpus/<video_id> \
    analysis/src/commonTest/resources/corpus/<name> \
    --start 0 --end 180
```

Pick a window containing at least three complete rallies (rallies whose
`start_timestamp` and `end_timestamp` both fall inside `[start, end]`). The
script prints the resulting shuttle frame count, rally count, and clip count;
confirm the printed rally count is at least 3 before committing a fixture.

Trimmed fixtures under `analysis/src/commonTest/resources/corpus/` are small
enough to commit and are what CI and local test runs exercise.

## Blinded singles review

Use an unseen, continuous match for accuracy measurement. Work in a private local directory outside the repository. Use anonymous match and player IDs. The commands below run from the project root. The Python scorer uses the standard library. The offline Gradle task needs the project's dependencies installed.

### Freeze the mobile predictions

Supply a complete `RawInferenceCodec` capture including shuttle observations and player poses, plus the twelve marks used with that capture. A pose-only benchmark file cannot exercise rally detection. The marks file may contain either just the court object or a `manual_court_keypoints` wrapper. Choose the stable IDs before reviewing. If P1 starts near the camera and changes ends 613.2 seconds into the recording, an example independent setup file is

```json
{
  "ends": [{"from": 0, "near": "p1"}, {"from": 613.2, "near": "p2"}],
  "p1Hand": "right",
  "p2Hand": "left"
}
```

Omit an unknown hand. Omit the setup file altogether if neither player is known. An unmapped error suggestion still counts as a call and cannot earn correct-player credit. Never copy an actor, pressure or outcome from a review into the setup.

```sh
./gradlew --offline :shared:rallyPredictions --args="match01 /tmp/capture.raw /tmp/marks.json /tmp/predictions.csv /tmp/setup.json"
```

The JVM task runs the phones' Kotlin coordinator on recorded inputs. It does no inference or upload. It writes a new CSV and refuses to replace an existing file. Keep it hidden from reviewers. The proposed boundaries are the app's review start and last tracked action. The scorer compares those estimates with service and shuttle-dead times. The export only attributes an error to a receiver when there is a net or out hint with a linked approach. A neutral line check is an abstention. A terminal contact, foot zone, shuttle zone and stroke require a matching measured hit. This deliberately leaves earlier contacts out of the terminal-stroke score.

### Review and score

Have two coaches open [the offline form](coach_review.html) separately. They should review the entire video independently using the same match and player IDs and different reviewer IDs. Include short points even if no clip was suggested. Exclude incomplete points and cuts consistently from both sides of an evaluation. The scorer expects one continuous reviewed interval per match file, with all files on the same source clock.

```sh
python3 tools/corpus/score_rallies.py review /tmp/coach-a.csv /tmp/coach-b.csv --audit /tmp/resolve.csv
python3 tools/corpus/score_rallies.py score /tmp/adjudicated.csv /tmp/predictions.csv --audit /tmp/check.csv
python3 -m unittest discover -s tools/corpus
```

The first command lists disagreements and unmatched events for a human adjudicator. It never chooses a winning label. Review possible causes and evidence manually. Save the resolved events separately using the form's CSV schema. Keep the original reviews. Compare the adjudicated labels with the frozen predictions using the second command. Audit files are created without overwriting earlier work.

Pairing is chronological, one-to-one and based only on time. Both intervals must overlap and both endpoints must agree within one second by default. Use `--tolerance` to set this limit in seconds. The scorer maximizes the number of pairs before minimizing total absolute boundary error. A last contact must agree within 150 ms. For each of forced and unforced, strict precision counts every call, including wrong players, extra windows and unresolved calls. Recall counts every reference event of that class, including missed windows. Field accuracy is conditional on a prediction, with coverage reported against all eligible reference events. Actor-specific fields require the same player for credit. Wide and long count as out for coarse outcome scoring, while exact disagreements remain in the audit. A zero denominator is reported as `null`. Neither free-text causes nor shot families are graded by this form.

### Visible play in edited footage

For a timing check on an edited excerpt, mark the disjoint visible stretches on the full video clock before inspecting predictions. Use the [anchor CSV](../../output/Volleya-Wide-View-Anchors.csv) format. Run `:shared:rallyPredictions` on the excerpt with a clock starting at zero. Pass the video's excerpt bounds in seconds. For the 300–370 second excerpt the command is

```sh
python3 tools/corpus/score_coverage.py output/Volleya-Wide-View-Anchors.csv /tmp/predictions.csv 300 370
```

The scorer counts the best single review for each stretch, with zero seconds for misses. It flags splits, merges and extra windows separately. Check intersection over union and timing as well, since oversized windows can cover every marked second. `both_within_1s` counts stretches where that review starts and stops within one second of both marks. `mean_abs_stop_error_s` averages only stretches with overlap and is null when there are none. The anchors describe visible play and cannot establish fault labels. Use the blinded review procedure above for an accuracy study.

## Paired mobile replay check

Use the private club entry `d71b0798-c4ec-4038-bd3f-6967429c36f8` in `~/volleya-corpus`. The two opt-in tests exercise the native decoders, local inference, shared coordinator and saved player tracks. Stage the existing on-device models as for a local analysis run. Keep the footage and individual player tracks outside version control.

For Android, set `ANDROID_SERIAL` to the test emulator or device. Use a debug build for access to its private cache. Staging uses the original video and the court marks alone.

```sh
club="$HOME/volleya-corpus/d71b0798-c4ec-4038-bd3f-6967429c36f8"
work=$(mktemp -d)
app=com.badmintontracker.android
./gradlew :androidApp:assembleDebug :androidApp:assembleDebugAndroidTest
adb install -r -t androidApp/build/outputs/apk/debug/androidApp-debug.apk
adb install -r -t androidApp/build/outputs/apk/androidTest/debug/androidApp-debug-androidTest.apk
adb shell run-as "$app" mkdir -p cache/club-test
adb shell -T "run-as $app sh -c 'cat > cache/club-test/source.mov'" < "$club/source.mov"
python3 -c 'import json,sys; print(json.dumps(json.load(sys.stdin)["manual_court_keypoints"]))' < "$club/video.json" |
  adb shell -T "run-as $app sh -c 'cat > cache/club-test/marks.json'"
adb shell am instrument -w -e runClub true -e class "$app.localanalysis.ClubCourtAnalysisTest" \
  "$app.test/androidx.test.runner.AndroidJUnitRunner"
```

After the clock and court tests pass, collect the Android track. The optional raw export skips unless explicitly enabled. The method `clubHevcFrameClock` can also run by itself for a decoder-only check without inference.

```sh
adb exec-out run-as "$app" cat cache/club-test/player-tracks/club.track > "$work/android.track"
```

For iOS, use an available iPhone simulator on the Mac containing the same corpus. The club test attaches its saved track to the test result. Set `SIMULATOR_ID` to its UUID and use the same shell as above.

```sh
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -destination "platform=iOS Simulator,id=$SIMULATOR_ID" \
  -only-testing:iosAppTests/LocalInferenceEngineTests/testClubCourtAnalysis \
  -resultBundlePath "$work/club.xcresult" \
  OTHER_SWIFT_FLAGS='$(inherited) -D RUN_CLUB_CORPUS_TEST' test
xcrun xcresulttool export attachments --path "$work/club.xcresult" --output-path "$work/attachments"
```

Use the attachment named `club-ios.track` in the export manifest. Xcode may give it a UUID filename with a `.txt` extension. Set `IOS_TRACK` to that file's full path.

```sh
python3 tools/corpus/score_mobile.py "$work/android.track" "$IOS_TRACK" "$club/players_reference.json"
python3 -m unittest discover -s tools/corpus
```

The scorer only reads local files. It checks source frame counts and timestamps before comparing the near and far players. Distances are in metres on paired observations. Count missed detections against all reference frames when reporting agreement within 50 cm. See [the measured results](../../docs/3d-replay.md#mobile-comparison-on-the-club-recording).

### Recheck the shared review logic without rerunning the models

The `rallies` field in `score_mobile.py` lists candidates stored in the recording. To check the reviews shown in the app, capture the model outputs once and run `:shared:rallyPredictions` on them. This also makes it possible to compare two versions of the shared code on identical input frames. The raw files contain player keypoints and camera data. Keep them in a private temporary directory.

After staging the club files above, use the following commands for the optional capture. Each platform runs its local models once.

```sh
adb shell am instrument -w -e runClub true -e exportInputs true \
  -e class "$app.localanalysis.ClubCourtAnalysisTest#clubReplayInputs" \
  "$app.test/androidx.test.runner.AndroidJUnitRunner"
adb exec-out run-as "$app" cat cache/club-test/club-android.raw > "$work/android.raw"
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -destination "platform=iOS Simulator,id=$SIMULATOR_ID" \
  -only-testing:iosAppTests/LocalInferenceEngineTests/testClubReplayInputs \
  -resultBundlePath "$work/inputs.xcresult" \
  OTHER_SWIFT_FLAGS='$(inherited) -D RUN_CLUB_CORPUS_TEST' test
xcrun xcresulttool export attachments --path "$work/inputs.xcresult" --output-path "$work/raw-attachments"
```

After the tests succeed, copy the `club-ios` raw attachment named in the manifest to `$work/ios.raw`. Reuse both files with the matching court marks. Each invocation writes a new CSV.

```sh
results=$(mktemp -d)
for platform in android ios; do
  ./gradlew --offline :shared:rallyPredictions \
    --args="club $work/$platform.raw $club/video.json $results/$platform.csv"
done
```

For this recording, expect a single review that includes the serve near 7.2 seconds and ends around 16.3 seconds. The start includes preparation for the serve. An older saved track can lack the observations needed to recover that preparation.

## Timing and tracking regression checks

Run from the repository root. Full recordings, pose archives and reference positions stay outside git.

```sh
ANALYSIS_REQUIRE_CORPUS=1 ./gradlew --offline :analysis:jvmTest --tests '*TwoPlayer*' --tests '*RallyStageParityTest' --info
COURT_TIMING_CORPUS=/path/to/private/captures ./gradlew --offline :shared:jvmTest --tests '*CourtTimingCorpusTest' --rerun --info
python3 -m unittest discover -s tools/corpus
```

The second command uses the six contiguous 25 fps excerpts of the edited wide-view video. Supply `marks.json` and `desktop.raw`, `second.raw`, `dev.raw`, `validation.raw`, `final.raw`, `reserve.raw` at source offsets 0, 80, 152, 218, 300 and 370 seconds. The [24 approximate labels](../../shared/src/jvmTest/resources/wide-view-anchors.csv) stay fixed. The test runs the mobile coordinator and prints the detector, replay and court bounds beside every label. It checks the union of court time, including separate limits for omitted time, extra time, splits and merges. The Python coverage tool also reports single-best-review coverage and the exact missed ranges.

| Court intervals | Included of 247 s | Missed | Extra | Splits | Merges |
|---|---:|---:|---:|---:|---:|
| Audit snapshot | 226.84 s | 20.16 s | 11.96 s | 0 | 0 |
| Source clock rerun | 227.40 s | 19.60 s | 11.88 s | 0 | 0 |

The three largest gaps in the audit snapshot have different causes. At 102.0–111.8 s the new detector finds 101.48–108.84 s and the review and court windows both span 103.68–112.08 s. At 123.6–130.2 s all three span only 125.4–127.32 s. At 244.2–249.8 s the replay has a 246.0–249.16 s fit without a supported action or detector core. It remains outside court time. The aggregate improvement also hides a later start at 155.0–168.0 s, where court time now starts at 157.64 s. These labels come from one edited video. Check an unseen continuous match before tuning thresholds.

### Two-player agreement

The JVM test reads `~/volleya-corpus/<id>/cloud-local/poses.raw`, marks and `players_reference.json`. It retains the pose-conditioned checks and gates full-recording coverage within one percentage point of the audited snapshot. Unpadded cloud rally frame bounds in `results.json`, where available, define a fixed in-play mask. An unavailable denominator prints as a dash. The mobile scorer uses each saved replay’s own review windows and camera breaks. Legacy tracks without camera information report null camera-valid coverage.

| 5,972-frame capture | Poses with valid camera | All camera-valid frames | Full recording | In play | Reference misses | No reference | Paired median / p95 |
|---|---:|---:|---:|---:|---:|---:|---:|
| Near | 95.65% | 94.04% | 52.33% | 73.97% | 107 | 67 | 4.12 / 11.33 cm |
| Far | 95.84% | 94.22% | 52.43% | 72.14% | 93 | 178 | 10.26 / 24.82 cm |

The camera was unavailable for 2,649 frames. In-play coverage counts each of 2,958 selected frames once, including camera outages. All paired distances include disagreements beyond one metre. Separate right-person percentiles retain the historical gate. The references are detector estimates with an audit sample. Blinded human labels are still needed to measure positional accuracy.
