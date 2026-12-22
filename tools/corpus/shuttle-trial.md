# Offline shuttle replay

The experiment separates model inference from trajectory selection. It estimates a 2D shuttle centre in source time. It uses later frames for confirmation and runs outside the phone and cloud pipelines.

## Reproduce the five recorded runs

From the repository root, use Python 3 with NumPy. The detector caches and videos live under the ignored local `output/Volleya-Shuttle/` directory. The cache contains coordinates and scores without video pixels. Treat it as private match data.

```sh
python3 tools/corpus/replay_shuttle.py --verify output/Volleya-Shuttle/data/*.npz
python3 tools/corpus/replay_shuttle.py --primary-only --output output/primary-only output/Volleya-Shuttle/data/*.npz
python3 tools/corpus/replay_shuttle.py --bounds 0 1 --output output/all-courts output/Volleya-Shuttle/data/03-hong-kong.npz
```

The first command recomputes the entire track and checks the position, evidence and selection rank in every frame. The second retains only the largest TrackNet component above 0.5, leaving the other detectors active. The third lifts the restriction on horizontally adjacent courts. The comparison video shows an earlier unrestricted run before the clear and wristband filters were added.

## Try a new recording

The collector uses NumPy, OpenCV with FFmpeg support, ONNX Runtime, ffprobe and the local exports from `tools/models/onnx/`. See [model preparation](../models/README.md). Start with a short landscape MP4 and a fresh filename. CPU inference on a full match can be slow.

```sh
mkdir -p output/shuttle-trial
python3 tools/corpus/collect_shuttle.py match.mp4 output/shuttle-trial/match.npz --stabilize
python3 tools/corpus/replay_shuttle.py output/shuttle-trial/match.npz --verify --output output/shuttle-trial
python3 -B -m unittest discover -s tools/corpus
```

- Use `--stabilize` for a handheld view. A weak camera transform triggers a break. A long continuous recording may accumulate drift.
- For an edited broadcast, supply `--wide-at 10` if the desired wide view is visible at ten seconds. The view mask compares 64 × 36 grayscale thumbnails with that reference. Recheck it after exposure changes, zooms or changes of ends.
- On a fixed multi-court view, `--bounds LEFT RIGHT` limits the horizontal range as fractions of the image width. Allow space outside both sidelines. This can remove legitimate shots near the outer bounds. The Hong Kong trial used 0.1875 and 0.8125. The default range covers the whole image.
- One distinct packet timestamp per decoded frame is required. Timing starts at the first video presentation timestamp. The output CSV has one row per source frame, coordinates as fractions from the top left and blanks when the tracker withheld an observation.

The five trial caches were collected using a local Metal half-precision pass of the exported TrackNet weights, rectangular 640 × 384 YOLO inference and FFmpeg grayscale frames. The portable collector uses the project's fixed-size ONNX models on CPU, including square 640 × 640 YOLO input, plus OpenCV grayscale conversion. New inference can give different candidates. The supplied cache is the basis for exact replay of the trial.

## Evidence format

Each NPZ stores `time` in seconds, `view` as a Boolean per frame, `changes` as thumbnail differences and `bounds` as two horizontal fractions. The optional `camera` array is empty or has one 3 × 3 image-to-stabilised transform per frame.

Coordinates use a 512 × 288 image. Each frame has four `tracknet` slots holding x, y, peak, area and component threshold. The `yolo` and `transients` slots contain x, y and box score or peak brightness change. Unused slots are zero. The tracker links proposals by displacement and velocity in source time. It only displays a supported candidate. Interpolation and fitted arcs guide the search and never supply a missing observation.

The saved `reference` rows contain x, y, selection rank, TrackNet score, YOLO score, transient brightness, source slot and initial path length. Rank zero means hidden. Positive ranks are internal selection weights with no probability interpretation. Slots 0–3 identify TrackNet candidates, 4–9 identify YOLO candidates and −1 identifies a brightness-only observation in a short gap.

Validate coverage against independent visible-play windows. Use manually labelled positions and visibility before making claims about accuracy. Two encodes of one recording belong in the same split.
