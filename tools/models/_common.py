"""Shared helpers for tools/models/ scripts and parity checks.

Provides SHA-256 verification against tools/models/manifest.json (used by every
model loader/exporter before unpickling checkpoints) alongside the video decode
and TrackNet PyTorch/ONNX runner helpers used by check_tracknet_parity.py.
"""
from __future__ import annotations

import hashlib
import hmac
import json
import sys
from pathlib import Path

WIDTH, HEIGHT, SEQ = 512, 288, 8

MANIFEST = Path(__file__).resolve().parent / "manifest.json"
WEIGHTS_DEFAULT = Path("tools/models/weights/tracknet.pt")
ONNX_DEFAULT = "tools/models/onnx/tracknet.fp16.onnx"

# Filenames whose SHA-256 digests are pinned in manifest.json (including the
# upstream Ultralytics checkpoint names that pull_weights.py copies from).
MANIFESTED_YOLO_WEIGHTS: dict[str, str] = {
    "pose.pt": "pose",
    "yolo26m-pose.pt": "pose",
    "pose_nano.pt": "pose_nano",
    "yolo26n-pose.pt": "pose_nano",
    "badminton.pt": "badminton",
}


def sha256_file(path: Path) -> str:
    """Return the lowercase hex SHA-256 digest of a file."""
    h = hashlib.sha256()
    with Path(path).open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def verify_weight_sha256(name: str, path: Path, manifest_path: Path = MANIFEST) -> None:
    """Verify a checkpoint's SHA-256 against manifest.json before unpickling.

    PyTorch checkpoints (.pt) use pickle and can execute arbitrary code when
    deserialized via torch.load(..., weights_only=False) or YOLO(...). Call
    this before every load so a tampered or swapped file is rejected first.
    """
    weight_path = Path(path)
    manifest_file = Path(manifest_path)

    if not manifest_file.is_file():
        raise RuntimeError(f"weight manifest not found at {manifest_file}")

    manifest = json.loads(manifest_file.read_text())
    weights = manifest.get("weights")
    if not isinstance(weights, dict):
        raise ValueError(f"manifest {manifest_file} is missing 'weights' mapping")

    entry = weights.get(name)
    if not isinstance(entry, dict) or not isinstance(entry.get("sha256"), str) or not entry["sha256"].strip():
        raise ValueError(f"manifest {manifest_file} has no sha256 entry for weight {name!r}")

    expected = entry["sha256"].strip().lower()
    if len(expected) != 64 or any(c not in "0123456789abcdef" for c in expected):
        raise ValueError(f"manifest {manifest_file} has invalid sha256 for weight {name!r}")

    if not weight_path.is_file():
        raise FileNotFoundError(f"weight file for {name!r} not found at {weight_path}")

    actual = sha256_file(weight_path).lower()
    if not hmac.compare_digest(actual, expected):
        raise RuntimeError(
            f"SHA-256 mismatch for weight {name!r} at {weight_path}: "
            f"expected {expected}, got {actual}. "
            f"Refusing to load unverified checkpoint."
        )


def load_yolo_model(
    weight_path: Path,
    *,
    allow_unpinned: bool = False,
    manifest_path: Path = MANIFEST,
):
    """Verify a YOLO checkpoint against manifest.json before unpickling.

    Manifested filenames (pose.pt, pose_nano.pt, badminton.pt, and their
    pinned Ultralytics source names) are always SHA-256 verified before calling
    YOLO(...). Unmanifested research checkpoints are refused unless
    allow_unpinned=True (--allow-unpinned).
    """
    path = Path(weight_path)
    manifest_name = MANIFESTED_YOLO_WEIGHTS.get(path.name)
    if manifest_name is not None:
        verify_weight_sha256(manifest_name, path, manifest_path=manifest_path)
    elif not allow_unpinned:
        raise RuntimeError(
            f"Refusing to load unpinned checkpoint {path.name!r} at {path}: "
            f"not listed in {manifest_path}. Pass --allow-unpinned to explicitly "
            f"load unmanifested research checkpoints."
        )

    from ultralytics import YOLO

    return YOLO(str(path))


def open_video(path) -> "cv2.VideoCapture":
    """Open a video, failing loudly instead of silently yielding zero frames.

    cv2.VideoCapture does not raise on a bad path or an unreadable file; it
    returns a capture object that is simply never opened, and reading from it
    yields zero frames. Left unchecked, that looks identical to "the shuttle
    is never visible" downstream - a typo'd path would print a gate result
    instead of an error. Production checks this the same way
    (backend/tracknet/inference.py:243).
    """
    import cv2

    cap = cv2.VideoCapture(str(path))
    if not cap.isOpened():
        cap.release()
        raise RuntimeError(f"could not open video (bad path or unreadable file): {path}")
    return cap


def load_torch_model(tracker_repo, weights_path=WEIGHTS_DEFAULT, manifest_path: Path = MANIFEST):
    """Load the TrackNetV3 PyTorch checkpoint. Returns (model, in_dim, seq_len)."""
    verify_weight_sha256("tracknet", Path(weights_path), manifest_path=manifest_path)

    import torch

    sys.path.insert(0, str(Path(tracker_repo) / "backend"))
    from tracknet.model import TrackNet

    # weights_only=False: torch 2.6+ defaults to True, which refuses to
    # unpickle this checkpoint because it carries param_dict (seq_len,
    # bg_mode) alongside the state dict, not just tensors. Do not drop this.
    ckpt = torch.load(str(weights_path), map_location="cpu", weights_only=False)
    params = ckpt.get("param_dict", {})
    seq_len = params.get("seq_len", 8)
    bg_mode = params.get("bg_mode", "concat")
    in_dim = (seq_len + 1) * 3 if bg_mode == "concat" else seq_len * 3
    model = TrackNet(in_dim=in_dim, out_dim=seq_len)
    model.load_state_dict(ckpt["model"] if "model" in ckpt else ckpt)
    model.eval()
    return model, in_dim, seq_len


def decode_frame(frame: "np.ndarray") -> "np.ndarray":
    """BGR video frame -> CHW float32 RGB in [0, 1], resized to the model input size."""
    import cv2

    small = cv2.cvtColor(cv2.resize(frame, (WIDTH, HEIGHT)), cv2.COLOR_BGR2RGB)
    return small.transpose(2, 0, 1) / 255.0


def iter_batches(cap: "cv2.VideoCapture", seq: int = SEQ):
    """Decode a whole video into background-concat batches of `seq` frames.

    Yields (start_frame_idx, stack, real_count):
      - stack is (1, (seq + 1) * 3, H, W) float32, ready to feed to either the
        PyTorch model or the ONNX session unchanged.
      - real_count is the number of genuine (non-padded) frames in this
        batch. It is always `seq`, except possibly for the final batch, which
        is padded by repeating its last real frame so the static-shape graph
        can still consume it; only the first `real_count` output planes then
        correspond to real input frames.

    The first decoded frame of the whole video stands in as the background
    plane for every batch, matching how the checkpoint was trained.
    """
    import numpy as np

    first = None
    buf = []
    frame_idx = 0
    while True:
        ok, frame = cap.read()
        if not ok:
            break
        chw = decode_frame(frame)
        if first is None:
            first = chw
        buf.append(chw)
        if len(buf) == seq:
            stack = np.concatenate([first] + buf, axis=0)[None].astype(np.float32)
            yield frame_idx - seq + 1, stack, seq
            buf = []
        frame_idx += 1

    if buf:
        start = frame_idx - len(buf)
        real = len(buf)
        while len(buf) < seq:
            buf.append(buf[-1])
        stack = np.concatenate([first] + buf, axis=0)[None].astype(np.float32)
        yield start, stack, real


def run_torch(model, stack: "np.ndarray") -> "np.ndarray":
    import torch

    with torch.no_grad():
        return model(torch.from_numpy(stack)).numpy()


def run_onnx(sess, stack: "np.ndarray") -> "np.ndarray":
    return sess.run(None, {"frames": stack})[0]
