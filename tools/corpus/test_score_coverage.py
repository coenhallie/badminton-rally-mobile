import tempfile
import unittest
from pathlib import Path

from score_coverage import coverage, score


class CoverageTest(unittest.TestCase):
    def test_split_counts_only_the_best_part_and_misses_stay_in_denominator(self):
        result = coverage([(1, 9), (10, 12)], [(0, 3), (3, 8), (9, 10)])
        self.assertEqual(result['coverage_percent'], 50)
        self.assertEqual(result['split_intervals'], 1)
        self.assertEqual(result['any_overlap'], 1)
        self.assertEqual(result['outside_intervals'], 1)
        self.assertEqual(result['stop_within_1s'], 1)
        self.assertEqual(coverage([(1, 9)], [])['coverage_percent'], 0)

    def test_time_union_counts_each_second_once_and_shows_exact_missed_stretches(self):
        result = coverage([(1, 9), (11, 13)], [(0, 4), (3, 5), (6, 10)])
        self.assertEqual(result['union_covered_s'], 7)
        self.assertEqual(result['missed_s'], 3)
        self.assertEqual(result['extra_s'], 2)
        self.assertEqual(result['repeated_s'], 1)
        self.assertEqual(result['missed_ranges'], [[5, 6], [11, 13]])
        self.assertEqual(result['split_intervals'], 1)

    def test_a_long_review_cannot_hide_a_merge_or_imprecise_timing(self):
        result = coverage([(1, 3), (6, 8)], [(0, 10)])
        self.assertEqual(result['coverage_percent'], 100)
        self.assertEqual(result['merged_windows'], 1)
        self.assertEqual(result['iou_at_least_half'], 0)
        self.assertEqual(result['stop_within_1s'], 0)

    def test_an_accurate_stop_cannot_hide_a_late_start_or_a_missed_rally(self):
        result = coverage([(0, 5), (6, 11), (13, 17)], [(2, 5), (7, 12)])
        self.assertEqual(result['stop_within_1s'], 2)
        self.assertEqual(result.get('both_within_1s'), 1)
        self.assertEqual(result['mean_abs_stop_error_s'], .5)
        missing = coverage([(0, 5)], [])
        self.assertEqual(missing['both_within_1s'], 0)
        self.assertIsNone(missing['mean_abs_stop_error_s'])

    def test_rebase_once_and_reject_mismatched_excerpt_boundaries(self):
        with tempfile.TemporaryDirectory() as tmp:
            anchors, predictions = Path(tmp) / 'anchors.csv', Path(tmp) / 'replay.csv'
            anchors.write_text('segment,visible_start_s,approx_stop_s\n1,0,5\n2,11,15\n')
            predictions.write_text('match_id,event_id,reviewer,start_s,dead_s,actor,outcome,pressure\n'
                                   'match,1,volleya,2,6,,,\n')
            self.assertEqual(score(anchors, predictions, 10, 20)['coverage_percent'], 75)
            with self.assertRaisesRegex(ValueError, 'cuts through'):
                score(anchors, predictions, 12, 20)
            with self.assertRaisesRegex(ValueError, 'outside excerpt'):
                score(anchors, predictions, 10, 15)
