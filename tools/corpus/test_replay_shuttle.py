import unittest

import numpy as np

from replay_shuttle import select
from collect_shuttle import heatmap_peaks, shuttle_boxes


class ReplayTest(unittest.TestCase):
    def setUp(self):
        n = 32
        self.cache = dict(time=np.arange(n)/30, changes=np.zeros(n), view=np.ones(n, bool),
                          tracknet=np.zeros((n, 4, 5)), transients=np.zeros((n, 20, 3)),
                          yolo=np.zeros((n, 6, 3)), bounds=[0., 1.], camera=np.empty(0))
        peaks = self.cache['tracknet']
        peaks[:, 0] = [55, 210, .95, 10, .5]
        peaks[:, 1] = np.c_[180 + 4*np.arange(n), np.tile([72, .7, 5, .5], (n, 1))]
        self.cache['transients'][:, 0, :2] = peaks[:, 1, :2]
        self.cache['transients'][:, 0, 2] = 65

    def test_motion_rejects_static_winner(self):
        track = select(self.cache)
        np.testing.assert_allclose(track[:, :2], self.cache['tracknet'][:, 1, :2])
        self.assertFalse(select(self.cache, primary_only=True).any())

    def test_no_observation_and_hidden_frames_stay_empty(self):
        for key in ('tracknet', 'transients'):
            self.cache[key][11] = 0
        self.cache['view'][20:22] = False
        track = select(self.cache)
        self.assertFalse(track[[11, 20, 21]].any())
        self.assertTrue(track[5, 2] > 0)

    def test_invalid_clock(self):
        self.cache['time'][3] = 0
        with self.assertRaises(ValueError):
            select(self.cache)

    def test_repeated_heatmap_thresholds_do_not_duplicate(self):
        heat = np.zeros((288, 512), np.float32)
        heat[68:72, 139:141] = .8
        heat[99:101, 206:208] = .99
        heat[200:203, 35:38] = .33
        points = heatmap_peaks(heat)
        self.assertEqual(len(points), 3)
        np.testing.assert_allclose(np.array(points)[:, :2], [[139.5, 69.5], [206.5, 99.5], [36, 201]])

    def test_box_padding_and_duplicates(self):
        boxes = np.zeros((7, 4))
        boxes[0] = [320, 321, 80, 80]
        boxes[1] = [320, 321, 10, 400]
        boxes[6] = [.9, .6, .8, .01]
        np.testing.assert_allclose(shuttle_boxes(boxes, 360, 140), [[256, 144, .9]])


if __name__ == '__main__':
    unittest.main()
