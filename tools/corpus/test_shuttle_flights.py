import unittest
import numpy as np

from shuttle_flights import recover_arcs, restrict_court, trim_switches


class TestShuttleFlights(unittest.TestCase):
    def setUp(self):
        # Two detectors favour another court at the top of this clear.
        x = np.arange(-13, 14)
        self.t = np.arange(len(x)) / 30
        self.pts = np.zeros((len(x), 4, 5))
        self.pts[:, 0, :3] = np.c_[x * 3 + 40, 70 + x, np.full(len(x), .96)]
        self.pts[:, 1, :3] = np.c_[210 + x, 30 + .19*x**2, np.full(len(x), .74)]
        self.out = np.zeros((len(x), 8))
        self.out[:, :3] = self.pts[:, 1, :3]
        self.out[7:20] = 0
        self.ok = np.ones(len(x), bool)
        self.cuts = np.zeros(len(x))
        self.camera = None

    def recover(self):
        recover_arcs(self.out, self.pts, self.t, self.ok, self.cuts, self.camera)

    def test_secondary_peak_at_apex(self):
        self.recover()
        np.testing.assert_allclose(self.out[:, :2], self.pts[:, 1, :2])
        self.assertTrue((self.out[7:20, 6] == 1).all())

    def test_missing_observation_stays_blank(self):
        self.pts[11] = 0
        self.pts[15, 1, 1] += 12
        self.recover()
        self.assertFalse(self.out[[11, 15]].any())
        self.assertTrue(self.out[13, 2] > 0)

    def test_no_track_across_cuts_or_pauses(self):
        self.t[12:] += .11
        self.recover()
        self.assertFalse(self.out[7:20].any())
        self.t[12:] -= .11
        self.cuts[12] = 30
        self.recover()
        self.assertFalse(self.out[7:20].any())
        self.cuts[12] = 0
        self.ok[10] = False
        self.recover()
        self.assertFalse(self.out[7:20].any())

    def test_no_flight_from_sparse_or_stationary_evidence(self):
        self.pts[9:17, 1] = 0
        self.recover()
        self.assertFalse(self.out[7:20].any())
        self.pts[:, 1, :3] = [200, 50, .8]
        self.out[:, :2] = [200, 50]
        self.recover()
        self.assertFalse(self.out[7:20, 2].any())

    def test_unconfirmed_short_fragment_at_jump(self):
        self.out[:, :3] = self.pts[:, 1, :3]
        self.out[:6, :2] = np.c_[np.arange(6)+178, np.arange(6)+80]
        original = self.out.copy()
        trim_switches(self.out)
        self.assertFalse(self.out[:6].any())
        np.testing.assert_equal(original[6:], self.out[6:])
        original[:6, 4] = .73
        trim_switches(original)
        self.assertTrue(original[:6, 2].all())

    def test_focus_preserves_secondary_peak_and_height(self):
        restrict_court([self.pts], (.1875, .8125))
        self.assertFalse(self.pts[:, 0].any())
        self.assertTrue((self.pts[:, 1, 2] > 0).all())
        with self.assertRaises(ValueError):
            restrict_court([self.pts], (.8, .3))


if __name__ == '__main__':
    unittest.main()
