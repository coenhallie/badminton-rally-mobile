"""Synthetic input only. Run with python3 -m unittest discover -s tools/corpus."""
import unittest

import cv2
import numpy as np

from motion_review import bright_motion, coherent_track, review_times, Court
from score_motion import player_agreement, fitted_frames


class MotionScoreTest(unittest.TestCase):
    def test_missing_predictions_count_as_misses_and_unreferenced_frames_are_excluded(self):
        players = [{'FAR': [2., 1.]}, {}, {'FAR': [3., 4.]}, {'FAR': [5., 0.]}]
        positions = {'0': [2., 1.5], '1': [0., 1.], '3': [1., 1.]}
        score = player_agreement(players, 'FAR', positions)
        self.assertEqual(score, dict(reference=3, within_half_metre=1, missing=1, over_two_metres=1))

    def test_take_the_union_of_fitted_flights_without_filling_between_them(self):
        replay = dict(times=[.01, .03, .04, .08, .13, .16],
                      flights=[dict(path=[dict(time=a), dict(time=b)])
                               for a, b in [(.01, .03), (.03, .04), (.13, .16)]])
        self.assertEqual(fitted_frames(replay), {0, 1, 2, 4, 5})


class MotionReviewTest(unittest.TestCase):
    def setUp(self):
        self.court = Court(dict(top_left=[50, 20], top_right=[172, 20],
                                bottom_left=[50, 288], bottom_right=[172, 288],
                                net_left=[50, 154], net_right=[172, 154]), 1.)

    def test_low_reflections_cannot_join_a_previous_high_flight_after_a_gap(self):
        high = [(105 + 5*i, 90.) for i in range(7)]
        low = [(135 + 5*i, 168.) for i in range(7)]
        times = np.arange(14) / 30
        times[7:] += .25
        self.assertEqual(self.court.flight_candidates(high + low, times), high + [None]*7)

    def test_only_a_visible_silhouette_supplies_a_foot_position(self):
        background = np.zeros((320, 220, 3), np.uint8)
        self.assertFalse(self.court.players(background, background))
        image = background.copy()
        image[200:234, 100:120] = 220
        players = self.court.players(image, background)
        self.assertNotIn('FAR', players)
        np.testing.assert_allclose(players['NEAR'], (3., 10.53), atol=.06)

    def test_ignore_static_lights_and_pick_a_moving_speck(self):
        images = []
        for x in (55, 68, 81):
            im = np.zeros((144, 256), np.uint8)
            cv2.circle(im, (190, 42), 3, 255, -1)
            cv2.circle(im, (x, 82), 2, 212, -1)
            images.append(im)
        found = bright_motion(*images)
        self.assertEqual(len(found), 1)
        self.assertLess(np.linalg.norm(np.asarray(found[0][:2]) - [68, 82]), 1)

    def test_regular_motion_beats_isolated_flash(self):
        times = np.arange(35) / 30
        candidates = [[(50 + 6*i, 80.0, 1.0)] for i in range(len(times))]
        candidates[5].insert(0, (400.0, 104.0, 2.0))
        candidates[10] = []
        actual = coherent_track(candidates, times)
        self.assertAlmostEqual(actual[5][0], 80)
        self.assertIsNone(actual[10])
        self.assertEqual(len(review_times(actual, times)), 1)

    def test_separate_runs_and_reject_noise(self):
        times = np.arange(240) / 30
        track = [(float(i), 100.) if i < 32 or 150 <= i <= 184 or i == 230 else None
                 for i in range(len(times))]
        self.assertEqual(len(review_times(track, times)), 2)
        self.assertFalse(review_times([None] * len(times), times))
        self.assertFalse(any(coherent_track([[(46, 58, 1)]] * len(times), times)))

    def test_singular_marks_are_refused(self):
        with self.assertRaises(ValueError):
            Court({n: [2., 2.] for n in ("top_left", "top_right", "bottom_left", "bottom_right",
                                        "net_left", "net_right")}, 0.5)
