import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from trim_corpus import CLIP_FIXTURE_FIELDS, main, project_clip_fixture


def sample_cloud_clip(**overrides):
    clip = {
        "id": "2bd3c155-b015-4105-b341-fd7825fda8e9",
        "video_id": "0a654e34-eeda-46b4-b162-e04603964cb4",
        "owner_id": "d10d440c-1321-446c-ad64-0f6d56646edc",
        "rally_index": 1,
        "start_timestamp": 12.5,
        "end_timestamp": 24.8,
        "duration_seconds": 12.3,
        "clip_storage_path": "d10d440c-1321-446c-ad64-0f6d56646edc/0a654e34/rally_1.mp4",
        "created_at": "2026-07-27T03:37:16.020432+00:00",
        "thumbnail_storage_path": "d10d440c-1321-446c-ad64-0f6d56646edc/0a654e34/rally_1.jpg",
        "title": "Alice vs Bob - club match",
        "annotation_count": 2,
    }
    clip.update(overrides)
    return clip


class TrimCorpusTest(unittest.TestCase):
    def test_project_clip_fixture_keeps_only_non_pii_test_fields(self):
        projected = project_clip_fixture(sample_cloud_clip())

        self.assertEqual(set(projected.keys()), set(CLIP_FIXTURE_FIELDS))
        self.assertEqual(
            projected,
            {
                "rally_index": 1,
                "start_timestamp": 12.5,
                "end_timestamp": 24.8,
            },
        )
        for stripped in (
            "owner_id",
            "clip_storage_path",
            "thumbnail_storage_path",
            "title",
            "video_id",
            "id",
            "created_at",
            "duration_seconds",
            "annotation_count",
        ):
            self.assertNotIn(stripped, projected)

    def test_project_clip_fixture_rejects_missing_required_fields(self):
        for required in ("rally_index", "start_timestamp", "end_timestamp"):
            clip = sample_cloud_clip()
            del clip[required]
            with self.subTest(missing=required), self.assertRaises(KeyError):
                project_clip_fixture(clip)

    def test_main_strips_clip_and_video_pii_when_trimming(self):
        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp) / "src"
            dst = Path(tmp) / "dst"
            src.mkdir()

            results = {
                "fps": 30.0,
                "total_frames": 900,
                "video_width": 1920,
                "video_height": 1080,
                "shuttle_positions": {
                    "300": {"x": 100.0, "y": 200.0, "visible": True},
                    "450": {"x": 110.0, "y": 210.0, "visible": True},
                },
                "rallies": [
                    {
                        "id": 1,
                        "start_frame": 375,
                        "end_frame": 744,
                        "start_timestamp": 12.5,
                        "end_timestamp": 24.8,
                        "duration_seconds": 12.3,
                    }
                ],
            }
            video = {
                "id": "0a654e34-eeda-46b4-b162-e04603964cb4",
                "owner_id": "d10d440c-1321-446c-ad64-0f6d56646edc",
                "title": "Alice vs Bob",
                "player_labels": {"near": "Alice", "far": "Bob"},
                "storage_path": "d10d440c-1321-446c-ad64-0f6d56646edc/video.mp4",
                "manual_court_keypoints": {"top_left": [10, 20]},
            }
            clips = [
                sample_cloud_clip(rally_index=1, start_timestamp=12.5, end_timestamp=24.8),
                sample_cloud_clip(rally_index=2, start_timestamp=40.0, end_timestamp=55.0),
            ]

            (src / "results.json").write_text(json.dumps(results))
            (src / "video.json").write_text(json.dumps(video))
            (src / "clips.json").write_text(json.dumps(clips))

            buf = io.StringIO()
            argv = ["trim_corpus.py", str(src), str(dst), "--start", "10", "--end", "30"]
            with patch("sys.argv", argv), contextlib.redirect_stdout(buf):
                rc = main()

            self.assertEqual(rc, 0)

            out_clips_text = (dst / "clips.json").read_text()
            out_clips = json.loads(out_clips_text)
            self.assertEqual(
                out_clips,
                [{"rally_index": 1, "start_timestamp": 12.5, "end_timestamp": 24.8}],
            )
            for forbidden in (
                "owner_id",
                "d10d440c-1321-446c-ad64-0f6d56646edc",
                "clip_storage_path",
                "thumbnail_storage_path",
                "rally_1.mp4",
                "rally_1.jpg",
                "Alice vs Bob",
                "created_at",
                "video_id",
            ):
                self.assertNotIn(forbidden, out_clips_text)

            out_video = json.loads((dst / "video.json").read_text())
            self.assertEqual(
                out_video,
                {
                    "id": "0a654e34-eeda-46b4-b162-e04603964cb4",
                    "manual_court_keypoints": {"top_left": [10, 20]},
                },
            )


if __name__ == "__main__":
    unittest.main()
