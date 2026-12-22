import json
import tempfile
import unittest
from pathlib import Path

from score_mobile import compare, read_track, distances


class MobileReplayTest(unittest.TestCase):
    def saved(self, pts=(0, .031, .067), positions=('17,3,9', '19,3,10')):
        data = dict(firstFrame=17, times=pts, rallies=[dict(start=0, end=.067)],
                    flights=[dict(path=[dict(time=0), dict(time=.031)])])
        with tempfile.TemporaryDirectory() as work:
            path = Path(work) / 'club.track'
            lines = ['v3 30 2', 'FAR 3 1', '18,2,2', f'NEAR 3 {len(positions)}',
                     *positions, 'replay1 ' + json.dumps(data)]
            path.write_text('\n'.join(lines))
            return read_track(path)

    def test_origin_is_applied_once_and_missed_frames_stay_in_the_denominator(self):
        run = self.saved()
        self.assertEqual(run['NEAR'], {0: (3., 9.), 2: (3., 10.)})
        ref = {0: (3., 9.), 1: (2., 8.), 2: (3., 11.)}
        summary = distances(run['NEAR'], ref)
        self.assertEqual(summary['paired'], 2)
        self.assertEqual(summary['within_half_m'], 1)
        self.assertEqual(summary['reference_frames'], 3)
        self.assertEqual(summary['median_m'], .5)
        self.assertEqual(summary['p95_m'], 1.)
        self.assertIsNone(distances({}, ref)['median_m'])

    def test_outages_reduce_whole_recording_and_play_coverage_and_leave_missing_references(self):
        run = self.saved()
        run['camera_lost'] = {1}
        run['rallies'] = [[.031, .067]]
        run['FAR'] = {}
        ref = dict(frames=3, sides={side: dict(positions={'0': [3, 9], '1': [3, 9]}) for side in ('NEAR','FAR')})
        report = compare(run, run, ref)['android']['NEAR']
        self.assertEqual(report['camera_valid_coverage'], 1.)
        self.assertEqual(report['recording_coverage'], .6667)
        self.assertEqual(report['play_coverage'], .5)
        self.assertEqual(report['missed_reference'], 1)
        self.assertEqual(report['without_reference'], 1)

    def test_clocks_must_match_and_reference_must_cover_same_source(self):
        a = self.saved()
        b = self.saved((0, .0310002, .067))
        ref = dict(frames=3, sides={side: dict(positions={'1': [2, 2]}) for side in ('NEAR','FAR')})
        report = compare(a, b, ref)
        self.assertEqual(report['frames'], 3)
        self.assertEqual(report['ios']['FAR']['within_half_m'], 1)
        self.assertEqual(report['mobile_agreement']['NEAR']['paired'], 2)
        self.assertEqual(report['ios']['flights'], [[0, .031]])
        with self.assertRaises(ValueError):
            compare(a, self.saved((0, .020, .067)), ref)
        with self.assertRaises(ValueError):
            compare(a, self.saved((0, .031, .067, .11)), ref)
        with self.assertRaises(ValueError):
            compare(a, b, dict(ref, frames=4))

    def test_corrupt_sources_cannot_count_as_a_matched_pair(self):
        for bad in [('17,1,2', '17,2,3'), ('16,3,5',), ('20,1,1',), ('17,NaN,0',)]:
            with self.assertRaises(ValueError):
                self.saved(positions=bad)
        for pts in [(0, .04, .04), (0, .04, .02), (0, float('inf'), .1)]:
            with self.assertRaises(ValueError):
                self.saved(pts)
