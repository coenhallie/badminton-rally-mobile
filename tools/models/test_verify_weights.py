import contextlib
import hashlib
import importlib.util
import io
import json
import os
import subprocess
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest.mock import MagicMock, patch

MODELS_DIR = Path(__file__).resolve().parent
REPO_ROOT = MODELS_DIR.parent.parent
STAGE_SCRIPT = REPO_ROOT / "iosApp" / "Scripts" / "stage-onnx-models.sh"

if str(MODELS_DIR) not in sys.path:
    sys.path.insert(0, str(MODELS_DIR))

import _common as common
import export_yolo
import pull_weights


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def write_manifest(path: Path, weight_blobs: dict, extra: dict = None) -> dict:
    doc = {
        "weights": {
            name: {
                "source": f"test://{name}",
                "sha256": sha256_bytes(blob),
                "bytes": len(blob),
                "retrieved_at": "2026-09-02T10:00:10+00:00",
            }
            for name, blob in weight_blobs.items()
        }
    }
    if extra:
        doc.update(extra)
    path.write_text(json.dumps(doc, indent=2) + "\n")
    return doc


def load_module_isolated(module_name: str, file_path: Path, stub_modules: dict):
    """Load a Python module from path with isolated stubbed third-party modules."""
    spec = importlib.util.spec_from_file_location(module_name, file_path)
    mod = importlib.util.module_from_spec(spec)
    with patch.dict(sys.modules, stub_modules):
        spec.loader.exec_module(mod)
    return mod


class VerifyWeightSha256Test(unittest.TestCase):
    def test_valid_hash_passes_case_insensitively(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blob = b"verified-checkpoint-bytes"
            weight = root / "tracknet.pt"
            weight.write_bytes(blob)
            manifest = root / "manifest.json"
            manifest.write_text(
                json.dumps(
                    {
                        "weights": {
                            "tracknet": {
                                "sha256": sha256_bytes(blob).upper(),
                            }
                        }
                    }
                )
            )
            common.verify_weight_sha256("tracknet", weight, manifest_path=manifest)

    def test_tampered_file_raises_runtime_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            weight = root / "tracknet.pt"
            weight.write_bytes(b"tampered-payload")
            manifest = root / "manifest.json"
            write_manifest(manifest, {"tracknet": b"legit-payload"})

            with self.assertRaisesRegex(RuntimeError, "SHA-256 mismatch"):
                common.verify_weight_sha256("tracknet", weight, manifest_path=manifest)

    def test_missing_manifest_entry_raises_value_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            weight = root / "unknown.pt"
            weight.write_bytes(b"payload")
            manifest = root / "manifest.json"
            write_manifest(manifest, {"tracknet": b"other"})

            with self.assertRaisesRegex(ValueError, "unknown"):
                common.verify_weight_sha256("unknown", weight, manifest_path=manifest)

    def test_malformed_sha256_in_manifest_raises_value_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            weight = root / "tracknet.pt"
            weight.write_bytes(b"payload")
            manifest = root / "manifest.json"
            manifest.write_text(json.dumps({"weights": {"tracknet": {"sha256": "not-a-sha"}}}))

            with self.assertRaisesRegex(ValueError, "invalid sha256"):
                common.verify_weight_sha256("tracknet", weight, manifest_path=manifest)

    def test_missing_manifest_and_missing_weight_raise(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            weight = root / "tracknet.pt"
            manifest = root / "manifest.json"

            with self.assertRaisesRegex(RuntimeError, "manifest"):
                common.verify_weight_sha256("tracknet", weight, manifest_path=manifest)

            write_manifest(manifest, {"tracknet": b"expected"})
            with self.assertRaises(FileNotFoundError):
                common.verify_weight_sha256("tracknet", weight, manifest_path=manifest)


class LoaderVerificationGateTest(unittest.TestCase):
    def test_common_load_torch_model_rejects_tampered_file_before_torch_load(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            weight = root / "tracknet.pt"
            weight.write_bytes(b"evil-pickle")
            manifest = root / "manifest.json"
            write_manifest(manifest, {"tracknet": b"good-weights"})

            fake_torch = types.ModuleType("torch")
            fake_torch.load = MagicMock(side_effect=AssertionError("torch.load must not run"))

            with patch.dict(sys.modules, {"torch": fake_torch}):
                with self.assertRaisesRegex(RuntimeError, "SHA-256 mismatch"):
                    common.load_torch_model(root, weights_path=weight, manifest_path=manifest)

            fake_torch.load.assert_not_called()

    def test_export_tracknet_load_checkpoint_rejects_tampered_file_before_torch_load(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            weight = root / "inpaintnet.pt"
            weight.write_bytes(b"evil-pickle")
            manifest = root / "manifest.json"
            write_manifest(manifest, {"inpaintnet": b"good-inpaintnet"})

            fake_torch = types.ModuleType("torch")
            fake_torch.load = MagicMock(side_effect=AssertionError("torch.load must not run"))
            fake_numpy = types.ModuleType("numpy")

            mod = load_module_isolated(
                "_test_export_tracknet",
                MODELS_DIR / "export_tracknet.py",
                {"torch": fake_torch, "numpy": fake_numpy},
            )
            with self.assertRaisesRegex(RuntimeError, "SHA-256 mismatch"):
                mod._load_checkpoint("inpaintnet", weight, manifest_path=manifest)

            fake_torch.load.assert_not_called()

    def test_export_tracknet_load_checkpoint_proceeds_on_matching_hash(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blob = b"good-inpaintnet"
            weight = root / "inpaintnet.pt"
            weight.write_bytes(blob)
            manifest = root / "manifest.json"
            write_manifest(manifest, {"inpaintnet": blob})

            sentinel = {"model": {}}
            fake_torch = types.ModuleType("torch")
            fake_torch.load = MagicMock(return_value=sentinel)
            fake_numpy = types.ModuleType("numpy")

            mod = load_module_isolated(
                "_test_export_tracknet_ok",
                MODELS_DIR / "export_tracknet.py",
                {"torch": fake_torch, "numpy": fake_numpy},
            )
            result = mod._load_checkpoint("inpaintnet", weight, manifest_path=manifest)
            self.assertIs(result, sentinel)
            fake_torch.load.assert_called_once()

    def test_check_inpaintnet_parity_rejects_tampered_file_before_torch_load(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            weight = root / "inpaintnet.pt"
            weight.write_bytes(b"evil-pickle")
            manifest = root / "manifest.json"
            write_manifest(manifest, {"inpaintnet": b"good-inpaintnet"})

            fake_torch = types.ModuleType("torch")
            fake_torch.load = MagicMock(side_effect=AssertionError("torch.load must not run"))
            fake_numpy = types.ModuleType("numpy")
            fake_ort = types.ModuleType("onnxruntime")

            mod = load_module_isolated(
                "_test_check_inpaintnet_parity",
                MODELS_DIR / "check_inpaintnet_parity.py",
                {"torch": fake_torch, "numpy": fake_numpy, "onnxruntime": fake_ort},
            )
            with self.assertRaisesRegex(RuntimeError, "SHA-256 mismatch"):
                mod._load_torch_inpaintnet(root, weight, manifest_path=manifest)

            fake_torch.load.assert_not_called()

    def test_export_yolo_rejects_tampered_file_before_yolo_load(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            weight = root / "pose_nano.pt"
            weight.write_bytes(b"evil-yolo-pickle")
            manifest = root / "manifest.json"
            write_manifest(manifest, {"pose_nano": b"good-pose-nano"})

            fake_ultralytics = types.ModuleType("ultralytics")
            fake_ultralytics.YOLO = MagicMock(side_effect=AssertionError("YOLO must not run"))

            with patch.dict(sys.modules, {"ultralytics": fake_ultralytics}):
                with self.assertRaisesRegex(RuntimeError, "SHA-256 mismatch"):
                    export_yolo._export_one(
                        "pose_nano",
                        weight,
                        root / "posen.onnx",
                        root / "posen.fp16.onnx",
                        960,
                        manifest_path=manifest,
                    )

            fake_ultralytics.YOLO.assert_not_called()

    def test_export_yolo_models_map_posen_to_pose_nano_manifest_key(self):
        manifest_keys = {entry[0]: entry[1] for entry in export_yolo.MODELS}
        self.assertEqual(manifest_keys["badminton"], "badminton")
        self.assertEqual(manifest_keys["pose"], "pose")
        self.assertEqual(manifest_keys["posen"], "pose_nano")

    def _load_compare_pose_accuracy(self):
        fake_cv2 = types.ModuleType("cv2")
        fake_numpy = types.ModuleType("numpy")
        fake_numpy.ndarray = object
        return load_module_isolated(
            "_test_compare_pose_accuracy",
            MODELS_DIR / "compare_pose_accuracy.py",
            {"cv2": fake_cv2, "numpy": fake_numpy},
        )

    def _load_players_reference(self):
        fake_cv2 = types.ModuleType("cv2")
        fake_numpy = types.ModuleType("numpy")
        fake_probe = types.ModuleType("pose_metrics_probe")
        fake_probe.L = 13.4
        fake_probe.W = 6.1
        fake_probe.resolved_homography = MagicMock()
        return load_module_isolated(
            "_test_players_reference",
            MODELS_DIR / "players_reference.py",
            {"cv2": fake_cv2, "numpy": fake_numpy, "pose_metrics_probe": fake_probe},
        )

    def test_compare_pose_accuracy_verifies_manifested_weights_and_rejects_tampered(self):
        mod = self._load_compare_pose_accuracy()
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blobs = {
                "pose": b"good-pose-weights",
                "pose_nano": b"good-pose-nano-weights",
                "badminton": b"good-badminton-weights",
            }
            manifest = root / "manifest.json"
            write_manifest(manifest, blobs)

            for filename, manifest_key in (
                ("pose.pt", "pose"),
                ("pose_nano.pt", "pose_nano"),
                ("badminton.pt", "badminton"),
                ("yolo26m-pose.pt", "pose"),
                ("yolo26n-pose.pt", "pose_nano"),
            ):
                weight = root / filename
                weight.write_bytes(blobs[manifest_key])
                sentinel = object()
                fake_ultralytics = types.ModuleType("ultralytics")
                fake_ultralytics.YOLO = MagicMock(return_value=sentinel)
                with patch.dict(sys.modules, {"ultralytics": fake_ultralytics}):
                    got = mod._load_model(weight, allow_unpinned=False, manifest_path=manifest)
                self.assertIs(got, sentinel)
                fake_ultralytics.YOLO.assert_called_once_with(str(weight))

                # Tampered manifested weight must fail even if allow_unpinned=True.
                weight.write_bytes(b"tampered-pickle")
                fake_ultralytics.YOLO = MagicMock(side_effect=AssertionError("YOLO must not run"))
                with patch.dict(sys.modules, {"ultralytics": fake_ultralytics}):
                    with self.assertRaisesRegex(RuntimeError, "SHA-256 mismatch"):
                        mod._load_model(weight, allow_unpinned=True, manifest_path=manifest)
                fake_ultralytics.YOLO.assert_not_called()

    def test_compare_pose_accuracy_gates_unmanifested_weights_behind_allow_unpinned(self):
        mod = self._load_compare_pose_accuracy()
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            manifest = root / "manifest.json"
            write_manifest(manifest, {"pose": b"good-pose"})
            research = root / "yolo26l-pose.pt"
            research.write_bytes(b"research-checkpoint")

            fake_ultralytics = types.ModuleType("ultralytics")
            fake_ultralytics.YOLO = MagicMock(side_effect=AssertionError("YOLO must not run"))
            with patch.dict(sys.modules, {"ultralytics": fake_ultralytics}):
                with self.assertRaisesRegex(RuntimeError, "--allow-unpinned"):
                    mod._load_model(research, allow_unpinned=False, manifest_path=manifest)
            fake_ultralytics.YOLO.assert_not_called()

            sentinel = object()
            fake_ultralytics.YOLO = MagicMock(return_value=sentinel)
            with patch.dict(sys.modules, {"ultralytics": fake_ultralytics}):
                got = mod._load_model(research, allow_unpinned=True, manifest_path=manifest)
            self.assertIs(got, sentinel)
            fake_ultralytics.YOLO.assert_called_once_with(str(research))

    def test_players_reference_verifies_manifested_and_gates_unmanifested_weights(self):
        mod = self._load_players_reference()
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            manifest = root / "manifest.json"
            write_manifest(manifest, {"pose": b"good-pose", "pose_nano": b"good-nano", "badminton": b"good-det"})

            # Default unmanifested oracle weight (yolo26x-pose.pt) refused without --allow-unpinned.
            oracle = root / "yolo26x-pose.pt"
            oracle.write_bytes(b"oracle-weights")
            fake_ultralytics = types.ModuleType("ultralytics")
            fake_ultralytics.YOLO = MagicMock(side_effect=AssertionError("YOLO must not run"))
            with patch.dict(sys.modules, {"ultralytics": fake_ultralytics}):
                with self.assertRaisesRegex(RuntimeError, "--allow-unpinned"):
                    mod._load_model(oracle, allow_unpinned=False, manifest_path=manifest)
            fake_ultralytics.YOLO.assert_not_called()

            # Allowed when allow_unpinned=True.
            sentinel = object()
            fake_ultralytics.YOLO = MagicMock(return_value=sentinel)
            with patch.dict(sys.modules, {"ultralytics": fake_ultralytics}):
                got = mod._load_model(oracle, allow_unpinned=True, manifest_path=manifest)
            self.assertIs(got, sentinel)
            fake_ultralytics.YOLO.assert_called_once_with(str(oracle))

            # Manifested weight verified before YOLO() and rejected if tampered.
            pose = root / "pose.pt"
            pose.write_bytes(b"tampered-pose")
            fake_ultralytics.YOLO = MagicMock(side_effect=AssertionError("YOLO must not run"))
            with patch.dict(sys.modules, {"ultralytics": fake_ultralytics}):
                with self.assertRaisesRegex(RuntimeError, "SHA-256 mismatch"):
                    mod._load_model(pose, allow_unpinned=True, manifest_path=manifest)
            fake_ultralytics.YOLO.assert_not_called()

            pose.write_bytes(b"good-pose")
            fake_ultralytics.YOLO = MagicMock(return_value=sentinel)
            with patch.dict(sys.modules, {"ultralytics": fake_ultralytics}):
                got = mod._load_model(pose, allow_unpinned=False, manifest_path=manifest)
            self.assertIs(got, sentinel)
            fake_ultralytics.YOLO.assert_called_once_with(str(pose))

    def test_players_reference_cli_forwards_allow_unpinned_to_build(self):
        mod = self._load_players_reference()
        with patch.object(mod, "build") as mock_build:
            with patch("sys.argv", ["players_reference.py", "--video-id", "v1"]):
                mod.main()
            mock_build.assert_called_once_with("v1", weights="yolo26x-pose.pt", allow_unpinned=False)

            mock_build.reset_mock()
            with patch("sys.argv", ["players_reference.py", "--video-id", "v1", "--allow-unpinned"]):
                mod.main()
            mock_build.assert_called_once_with("v1", weights="yolo26x-pose.pt", allow_unpinned=True)

    def test_compare_pose_accuracy_cli_forwards_allow_unpinned_to_loader(self):
        mod = self._load_compare_pose_accuracy()
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            kp_file = root / "video.json"
            kp_file.write_text(json.dumps({"manual_court_keypoints": {}}))

            class FakeCap:
                def __init__(self, _path):
                    self.calls = 0

                def read(self):
                    self.calls += 1
                    return (True, object()) if self.calls == 1 else (False, None)

                def release(self):
                    pass

            mod.cv2.VideoCapture = FakeCap

            seen = []

            def fake_load(weight_path, *, allow_unpinned=False, manifest_path=common.MANIFEST):
                seen.append((weight_path, allow_unpinned))
                raise RuntimeError("stop-after-load-check")

            with patch.object(mod, "homography", return_value=object()), \
                 patch.object(mod, "_load_model", side_effect=fake_load):
                with patch(
                    "sys.argv",
                    [
                        "compare_pose_accuracy.py",
                        "--video", str(root / "v.mp4"),
                        "--keypoints", str(kp_file),
                        "--weights-dir", str(root),
                        "--models", "yolo26l-pose.pt",
                    ],
                ), contextlib.redirect_stdout(io.StringIO()):
                    with self.assertRaisesRegex(RuntimeError, "stop-after-load-check"):
                        mod.main()
                self.assertEqual(seen, [(root / "yolo26l-pose.pt", False)])

                seen.clear()
                with patch(
                    "sys.argv",
                    [
                        "compare_pose_accuracy.py",
                        "--video", str(root / "v.mp4"),
                        "--keypoints", str(kp_file),
                        "--weights-dir", str(root),
                        "--models", "yolo26l-pose.pt",
                        "--allow-unpinned",
                    ],
                ), contextlib.redirect_stdout(io.StringIO()):
                    with self.assertRaisesRegex(RuntimeError, "stop-after-load-check"):
                        mod.main()
                self.assertEqual(seen, [(root / "yolo26l-pose.pt", True)])


class PullWeightsVerifyModeTest(unittest.TestCase):
    def _setup_fixture(self, root: Path):
        weights_dir = root / "weights"
        weights_dir.mkdir()
        tracker_repo = root / "tracker"
        detector_dir = tracker_repo / "backend" / "models" / "badminton" / "weights"
        detector_dir.mkdir(parents=True)

        blobs = {
            "tracknet": b"tracknet-bytes",
            "inpaintnet": b"inpaintnet-bytes",
            "badminton": b"badminton-bytes",
            "pose": b"pose-medium-bytes",
            "pose_nano": b"pose-nano-bytes",
        }
        (weights_dir / "tracknet.pt").write_bytes(blobs["tracknet"])
        (weights_dir / "inpaintnet.pt").write_bytes(blobs["inpaintnet"])
        (detector_dir / "best.pt").write_bytes(blobs["badminton"])
        (weights_dir / "yolo26m-pose.pt").write_bytes(blobs["pose"])
        (weights_dir / "yolo26n-pose.pt").write_bytes(blobs["pose_nano"])

        manifest = root / "manifest.json"
        write_manifest(manifest, blobs, extra={"onnx": {"sample.onnx": {"sha256": "0" * 64}}})
        return tracker_repo, weights_dir, manifest, blobs

    def test_default_mode_verifies_all_weights_without_overwriting_manifest(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tracker_repo, weights_dir, manifest, _ = self._setup_fixture(root)
            original_manifest = manifest.read_text()

            fake_ultralytics = types.ModuleType("ultralytics")
            fake_ultralytics.YOLO = MagicMock(side_effect=AssertionError("YOLO should not unpickle in verify mode"))

            out = io.StringIO()
            with patch.object(pull_weights, "WEIGHTS", weights_dir), \
                 patch.object(pull_weights, "MANIFEST", manifest), \
                 patch.dict(sys.modules, {"ultralytics": fake_ultralytics}), \
                 patch("sys.argv", ["pull_weights.py", "--tracker-repo", str(tracker_repo)]), \
                 contextlib.redirect_stdout(out):
                rc = pull_weights.main()

            self.assertEqual(rc, 0)
            self.assertEqual(manifest.read_text(), original_manifest)
            self.assertTrue((weights_dir / "badminton.pt").is_file())
            self.assertTrue((weights_dir / "pose.pt").is_file())
            self.assertTrue((weights_dir / "pose_nano.pt").is_file())
            fake_ultralytics.YOLO.assert_not_called()

    def test_default_mode_refuses_mismatch_and_does_not_overwrite_manifest_or_good_dest(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tracker_repo, weights_dir, manifest, blobs = self._setup_fixture(root)
            original_manifest = manifest.read_text()

            # Pre-populate a valid badminton.pt, then tamper with source best.pt
            (weights_dir / "badminton.pt").write_bytes(blobs["badminton"])
            (tracker_repo / "backend/models/badminton/weights/best.pt").write_bytes(b"tampered-detector")

            out, err = io.StringIO(), io.StringIO()
            with patch.object(pull_weights, "WEIGHTS", weights_dir), \
                 patch.object(pull_weights, "MANIFEST", manifest), \
                 patch("sys.argv", ["pull_weights.py", "--tracker-repo", str(tracker_repo)]), \
                 contextlib.redirect_stdout(out), \
                 contextlib.redirect_stderr(err):
                rc = pull_weights.main()

            self.assertNotEqual(rc, 0)
            self.assertIn("SHA-256 mismatch", err.getvalue())
            self.assertEqual(manifest.read_text(), original_manifest)
            self.assertEqual((weights_dir / "badminton.pt").read_bytes(), blobs["badminton"])

    def test_default_mode_refuses_tampered_ultralytics_checkpoint_before_unpickling(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tracker_repo, weights_dir, manifest, _ = self._setup_fixture(root)
            original_manifest = manifest.read_text()
            (weights_dir / "yolo26m-pose.pt").write_bytes(b"tampered-pose")

            fake_ultralytics = types.ModuleType("ultralytics")
            fake_ultralytics.YOLO = MagicMock(side_effect=AssertionError("YOLO must not run"))

            out, err = io.StringIO(), io.StringIO()
            with patch.object(pull_weights, "WEIGHTS", weights_dir), \
                 patch.object(pull_weights, "MANIFEST", manifest), \
                 patch.dict(sys.modules, {"ultralytics": fake_ultralytics}), \
                 patch("sys.argv", ["pull_weights.py", "--tracker-repo", str(tracker_repo)]), \
                 contextlib.redirect_stdout(out), \
                 contextlib.redirect_stderr(err):
                rc = pull_weights.main()

            self.assertNotEqual(rc, 0)
            self.assertIn("SHA-256 mismatch", err.getvalue())
            self.assertEqual(manifest.read_text(), original_manifest)
            self.assertFalse((weights_dir / "pose.pt").exists())
            fake_ultralytics.YOLO.assert_not_called()

    def test_default_mode_refuses_unverified_ultralytics_auto_download(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tracker_repo, weights_dir, manifest, _ = self._setup_fixture(root)
            original_manifest = manifest.read_text()
            (weights_dir / "yolo26m-pose.pt").unlink()

            fake_ultralytics = types.ModuleType("ultralytics")
            fake_ultralytics.YOLO = MagicMock(side_effect=AssertionError("YOLO must not auto-download in verify mode"))

            out, err = io.StringIO(), io.StringIO()
            with patch.object(pull_weights, "WEIGHTS", weights_dir), \
                 patch.object(pull_weights, "MANIFEST", manifest), \
                 patch.dict(sys.modules, {"ultralytics": fake_ultralytics}), \
                 patch("sys.argv", ["pull_weights.py", "--tracker-repo", str(tracker_repo)]), \
                 contextlib.redirect_stdout(out), \
                 contextlib.redirect_stderr(err):
                rc = pull_weights.main()

            self.assertNotEqual(rc, 0)
            self.assertIn("--update-manifest", err.getvalue())
            self.assertEqual(manifest.read_text(), original_manifest)
            fake_ultralytics.YOLO.assert_not_called()

    def test_default_mode_rejects_tampered_fresh_modal_download_without_committing_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tracker_repo, weights_dir, manifest, _ = self._setup_fixture(root)
            original_manifest = manifest.read_text()
            (weights_dir / "tracknet.pt").unlink()

            def fake_modal(remote: str, dest: Path) -> None:
                dest.write_bytes(b"corrupted-modal-download")

            out, err = io.StringIO(), io.StringIO()
            with patch.object(pull_weights, "WEIGHTS", weights_dir), \
                 patch.object(pull_weights, "MANIFEST", manifest), \
                 patch.object(pull_weights, "pull_from_modal", side_effect=fake_modal), \
                 patch("sys.argv", ["pull_weights.py", "--tracker-repo", str(tracker_repo)]), \
                 contextlib.redirect_stdout(out), \
                 contextlib.redirect_stderr(err):
                rc = pull_weights.main()

            self.assertNotEqual(rc, 0)
            self.assertIn("SHA-256 mismatch", err.getvalue())
            self.assertFalse((weights_dir / "tracknet.pt").exists())
            self.assertEqual(manifest.read_text(), original_manifest)

    def test_update_manifest_flag_updates_digests_and_preserves_extra_sections(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tracker_repo, weights_dir, manifest, _ = self._setup_fixture(root)
            new_badminton = b"updated-detector-v2"
            (tracker_repo / "backend/models/badminton/weights/best.pt").write_bytes(new_badminton)

            class FakeYOLO:
                def __init__(self, path):
                    self.ckpt_path = path

            fake_ultralytics = types.ModuleType("ultralytics")
            fake_ultralytics.YOLO = FakeYOLO

            out = io.StringIO()
            with patch.object(pull_weights, "WEIGHTS", weights_dir), \
                 patch.object(pull_weights, "MANIFEST", manifest), \
                 patch.dict(sys.modules, {"ultralytics": fake_ultralytics}), \
                 patch(
                     "sys.argv",
                     ["pull_weights.py", "--tracker-repo", str(tracker_repo), "--update-manifest"],
                 ), \
                 contextlib.redirect_stdout(out):
                rc = pull_weights.main()

            self.assertEqual(rc, 0)
            updated = json.loads(manifest.read_text())
            self.assertEqual(updated["weights"]["badminton"]["sha256"], sha256_bytes(new_badminton))
            self.assertEqual(updated["onnx"], {"sample.onnx": {"sha256": "0" * 64}})


class StageOnnxModelsScriptTest(unittest.TestCase):
    MODELS = ("tracknet.fp16.onnx", "badminton.fp16.onnx", "posen.fp16.onnx")

    def _make_tree(self, root: Path, create_models: bool = True, onnx_section=None):
        srcroot = root / "iosApp"
        srcroot.mkdir()
        onnx_dir = root / "tools" / "models" / "onnx"
        onnx_dir.mkdir(parents=True)
        built_dir = root / "built"
        built_dir.mkdir()

        blobs = {name: f"model-bytes-{name}".encode() for name in self.MODELS}
        if create_models:
            for name, data in blobs.items():
                (onnx_dir / name).write_bytes(data)

        manifest_data = {
            "weights": {
                "tracknet": {"sha256": "11111111" + "0" * 56},
                "inpaintnet": {"sha256": "22222222" + "0" * 56},
                "badminton": {"sha256": "33333333" + "0" * 56},
            }
        }
        if onnx_section is not None:
            manifest_data["onnx"] = onnx_section
        (root / "tools" / "models" / "manifest.json").write_text(json.dumps(manifest_data))

        env = {
            "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
            "SRCROOT": str(srcroot),
            "BUILT_PRODUCTS_DIR": str(built_dir),
            "UNLOCALIZED_RESOURCES_FOLDER_PATH": "App.app",
        }
        dest = built_dir / "App.app" / "models"
        return env, dest, blobs

    def _run_stage(self, env: dict):
        return subprocess.run(
            ["bash", str(STAGE_SCRIPT)],
            env=env,
            capture_output=True,
            text=True,
            check=False,
        )

    def test_refuses_optional_models_on_release_archive(self):
        with tempfile.TemporaryDirectory() as tmp:
            env, _, _ = self._make_tree(Path(tmp), create_models=False)
            env.update(
                {
                    "ONNX_MODELS_OPTIONAL": "YES",
                    "CONFIGURATION": "Release",
                    "ACTION": "install",
                    "CI": "true",
                    "ALLOW_MODEL_LESS_RELEASE": "YES",
                }
            )
            res = self._run_stage(env)
            self.assertNotEqual(res.returncode, 0)
            self.assertIn("ONNX_MODELS_OPTIONAL=YES", res.stdout + res.stderr)

    def test_refuses_optional_models_on_local_release_build(self):
        with tempfile.TemporaryDirectory() as tmp:
            env, _, _ = self._make_tree(Path(tmp), create_models=False)
            env.update(
                {
                    "ONNX_MODELS_OPTIONAL": "YES",
                    "CONFIGURATION": "Release",
                    "ACTION": "build",
                }
            )
            res = self._run_stage(env)
            self.assertNotEqual(res.returncode, 0)
            self.assertIn("ONNX_MODELS_OPTIONAL=YES", res.stdout + res.stderr)

    def test_allows_optional_models_on_debug_ci_build(self):
        with tempfile.TemporaryDirectory() as tmp:
            env, dest, _ = self._make_tree(Path(tmp), create_models=False)
            env.update(
                {
                    "ONNX_MODELS_OPTIONAL": "YES",
                    "CONFIGURATION": "Debug",
                    "ACTION": "build",
                }
            )
            res = self._run_stage(env)
            self.assertEqual(res.returncode, 0, res.stdout + res.stderr)
            self.assertIn("warning:", res.stdout)
            self.assertFalse((dest / "model-version.txt").exists())

    def test_verifies_onnx_sha256_from_manifest_and_stages_on_match(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blobs = {name: f"model-bytes-{name}".encode() for name in self.MODELS}
            onnx_section = {
                "tracknet.fp16.onnx": {"sha256": sha256_bytes(blobs["tracknet.fp16.onnx"])},
                "badminton.fp16.onnx": sha256_bytes(blobs["badminton.fp16.onnx"]).upper(),
                "posen.fp16.onnx": {"sha256": sha256_bytes(blobs["posen.fp16.onnx"])},
            }
            env, dest, _ = self._make_tree(root, create_models=True, onnx_section=onnx_section)
            env["CONFIGURATION"] = "Release"
            env["ACTION"] = "install"

            res = self._run_stage(env)
            self.assertEqual(res.returncode, 0, res.stdout + res.stderr)
            for name in self.MODELS:
                self.assertTrue((dest / name).is_file())
            self.assertEqual((dest / "model-version.txt").read_text(), "11111111-22222222-33333333")

    def test_fails_and_refuses_copy_on_onnx_sha256_mismatch(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blobs = {name: f"model-bytes-{name}".encode() for name in self.MODELS}
            onnx_section = {
                "tracknet.fp16.onnx": {"sha256": sha256_bytes(blobs["tracknet.fp16.onnx"])},
                "badminton.fp16.onnx": {"sha256": "f" * 64},
                "posen.fp16.onnx": {"sha256": sha256_bytes(blobs["posen.fp16.onnx"])},
            }
            env, dest, _ = self._make_tree(root, create_models=True, onnx_section=onnx_section)

            res = self._run_stage(env)
            self.assertNotEqual(res.returncode, 0)
            self.assertIn("SHA-256 mismatch", res.stdout + res.stderr)
            self.assertFalse((dest / "badminton.fp16.onnx").exists())

    def test_succeeds_when_manifest_has_no_onnx_section(self):
        with tempfile.TemporaryDirectory() as tmp:
            env, dest, _ = self._make_tree(Path(tmp), create_models=True, onnx_section=None)
            res = self._run_stage(env)
            self.assertEqual(res.returncode, 0, res.stdout + res.stderr)
            for name in self.MODELS:
                self.assertTrue((dest / name).is_file())
            self.assertEqual((dest / "model-version.txt").read_text(), "11111111-22222222-33333333")

    def test_fails_when_onnx_section_omits_a_staged_model(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            blobs = {name: f"model-bytes-{name}".encode() for name in self.MODELS}
            onnx_section = {
                "tracknet.fp16.onnx": {"sha256": sha256_bytes(blobs["tracknet.fp16.onnx"])},
                "badminton.fp16.onnx": {"sha256": sha256_bytes(blobs["badminton.fp16.onnx"])},
            }
            env, dest, _ = self._make_tree(root, create_models=True, onnx_section=onnx_section)
            res = self._run_stage(env)
            self.assertNotEqual(res.returncode, 0)
            self.assertIn("posen.fp16.onnx", res.stdout + res.stderr)
            self.assertFalse(dest.exists())

    def test_allows_optional_models_on_non_archive_release_with_explicit_opt_in(self):
        with tempfile.TemporaryDirectory() as tmp:
            env, _, _ = self._make_tree(Path(tmp), create_models=False)
            env.update(
                {
                    "ONNX_MODELS_OPTIONAL": "YES",
                    "CONFIGURATION": "Release",
                    "ACTION": "build",
                    "ALLOW_MODEL_LESS_RELEASE": "YES",
                }
            )
            res = self._run_stage(env)
            self.assertEqual(res.returncode, 0, res.stdout + res.stderr)
            self.assertIn("warning:", res.stdout)


if __name__ == "__main__":
    unittest.main()
