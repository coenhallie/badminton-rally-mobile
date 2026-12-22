#!/usr/bin/env python3
"""Fetch every source weight the on-device pipeline needs and verify/pin its SHA.

Three different provenances, deliberately handled separately so a change in
any one of them is visible in the manifest diff:
  - tracknet/inpaintnet: Modal volume badminton-tracker-models
  - badminton detector : copied from the badminton-tracker checkout
  - yolo26m-pose       : resolved by Ultralytics, which is why it needs pinning
  - yolo26n-pose       : the model the app ships; same reason

By default (verify mode), every weight is verified against the pinned SHA-256 in
tools/models/manifest.json before unpickling or overwriting anything, and
manifest.json is never modified. Pass --update-manifest only when intentionally
fetching and re-pinning new source weights.
"""
import argparse, json, shutil, subprocess, sys
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from _common import MANIFEST, sha256_file as sha256, verify_weight_sha256

WEIGHTS = Path("tools/models/weights")


def pull_from_modal(remote: str, dest: Path) -> None:
    if dest.exists():
        # `modal volume get` refuses to overwrite an existing destination and
        # aborts under check=True, which would otherwise make this script
        # fail on every re-run after the first. Skipping an existing file
        # makes a re-run idempotent; delete tools/models/weights/ first to
        # force a refetch.
        print(f"skip {dest} (already present; delete it to refetch)")
        return
    subprocess.run(
        ["modal", "volume", "get", "badminton-tracker-models", remote, str(dest)],
        check=True,
    )


def _sync_modal_weight(
    name: str,
    remote: str,
    dest: Path,
    manifest_path: Path,
    update_manifest: bool,
) -> None:
    if dest.exists():
        if not update_manifest:
            verify_weight_sha256(name, dest, manifest_path=manifest_path)
        print(f"skip {dest} (already present; delete it to refetch)")
        return

    staged = dest.parent / f".{dest.name}.part"
    staged.unlink(missing_ok=True)
    try:
        pull_from_modal(remote, staged)
        if not update_manifest:
            verify_weight_sha256(name, staged, manifest_path=manifest_path)
        staged.replace(dest)
    except Exception:
        staged.unlink(missing_ok=True)
        raise


def _sync_ultralytics_weight(
    name: str,
    checkpoint_filename: str,
    dest: Path,
    weights_dir: Path,
    manifest_path: Path,
    update_manifest: bool,
) -> None:
    local_src = weights_dir / checkpoint_filename
    if not update_manifest:
        if local_src.exists():
            # Verify SHA-256 BEFORE copying or unpickling anything.
            verify_weight_sha256(name, local_src, manifest_path=manifest_path)
            if local_src.resolve() != dest.resolve():
                shutil.copy2(local_src, dest)
            return
        if dest.exists():
            verify_weight_sha256(name, dest, manifest_path=manifest_path)
            return
        raise RuntimeError(
            f"Refusing unverified Ultralytics auto-download for {name!r} "
            f"({checkpoint_filename}): YOLO() unpickles immediately after download. "
            f"Place a local copy at {local_src} to verify against {manifest_path}, "
            f"or re-run with --update-manifest if intentionally fetching new weights."
        )

    # --update-manifest mode: explicitly opting into Ultralytics download/pinning.
    # Pass an explicit destination path rather than a bare filename so YOLO()
    # writes into the already-gitignored tools/models/weights/ directory.
    from ultralytics import YOLO

    m = YOLO(str(local_src))
    shutil.copy2(m.ckpt_path, dest)


def sync_weights(
    tracker_repo: Path,
    weights_dir: Path,
    manifest_path: Path,
    update_manifest: bool = False,
) -> None:
    if not update_manifest and not manifest_path.is_file():
        raise RuntimeError(
            f"weight manifest not found at {manifest_path}; "
            f"pass --update-manifest to create it intentionally"
        )

    weights_dir.mkdir(parents=True, exist_ok=True)
    entries = {
        "tracknet": {"source": "modal://badminton-tracker-models/tracknet/TrackNet_best.pt"},
        "inpaintnet": {"source": "modal://badminton-tracker-models/tracknet/InpaintNet_best.pt"},
        "badminton": {"source": "badminton-tracker:backend/models/badminton/weights/best.pt"},
        "pose": {"source": "ultralytics://yolo26m-pose.pt"},
        "pose_nano": {"source": "ultralytics://yolo26n-pose.pt"},
    }

    _sync_modal_weight(
        "tracknet", "tracknet/TrackNet_best.pt", weights_dir / "tracknet.pt", manifest_path, update_manifest
    )
    _sync_modal_weight(
        "inpaintnet", "tracknet/InpaintNet_best.pt", weights_dir / "inpaintnet.pt", manifest_path, update_manifest
    )

    src = Path(tracker_repo) / "backend/models/badminton/weights/best.pt"
    if not src.exists():
        raise FileNotFoundError(f"detector weight not found at {src}")
    if not update_manifest:
        verify_weight_sha256("badminton", src, manifest_path=manifest_path)
    shutil.copy2(src, weights_dir / "badminton.pt")

    _sync_ultralytics_weight(
        "pose", "yolo26m-pose.pt", weights_dir / "pose.pt", weights_dir, manifest_path, update_manifest
    )
    _sync_ultralytics_weight(
        "pose_nano", "yolo26n-pose.pt", weights_dir / "pose_nano.pt", weights_dir, manifest_path, update_manifest
    )

    if not update_manifest:
        for name in entries:
            p = weights_dir / f"{name}.pt"
            verify_weight_sha256(name, p, manifest_path=manifest_path)
            digest = sha256(p)
            print(f"{name:12} {p.stat().st_size:>12,} bytes  {digest[:16]}  (verified)")
        return

    now = datetime.now(timezone.utc).isoformat()
    for name, meta in entries.items():
        p = weights_dir / f"{name}.pt"
        meta["sha256"] = sha256(p)
        meta["bytes"] = p.stat().st_size
        meta["retrieved_at"] = now
        print(f"{name:12} {meta['bytes']:>12,} bytes  {meta['sha256'][:16]}")

    existing = {}
    if manifest_path.is_file():
        loaded = json.loads(manifest_path.read_text())
        if isinstance(loaded, dict):
            existing = loaded
    existing["weights"] = entries
    manifest_path.write_text(json.dumps(existing, indent=2) + "\n")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--tracker-repo", required=True,
                    help="path to the badminton-tracker checkout (read-only)")
    ap.add_argument(
        "--update-manifest",
        action="store_true",
        default=False,
        help="allow fetching/re-pinning weights and overwriting tools/models/manifest.json",
    )
    args = ap.parse_args()

    try:
        sync_weights(
            tracker_repo=Path(args.tracker_repo),
            weights_dir=WEIGHTS,
            manifest_path=MANIFEST,
            update_manifest=args.update_manifest,
        )
    except (FileNotFoundError, RuntimeError, ValueError) as exc:
        print(str(exc), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
