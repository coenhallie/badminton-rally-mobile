import contextlib
import csv
import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from score_rallies import read, compare, align, Event, main


def rally(n, start, stop, actor='p1', outcome='wide', pressure='unforced', **extra):
    return Event(str(n), start, stop, dict(actor=actor, outcome=outcome, pressure=pressure, **extra))


class ScoreTest(unittest.TestCase):
    def test_coach_review_and_prediction_scoring_have_different_outputs(self):
        def run(*args):
            output = io.StringIO()
            with patch('sys.argv', ['score_rallies', *map(str, args)]), contextlib.redirect_stdout(output):
                main()
            return json.loads(output.getvalue())

        with tempfile.TemporaryDirectory() as temp:
            first, second, audit = (Path(temp)/file for file in ('a.csv', 'b.csv', 'review.csv'))
            header = 'match_id,event_id,reviewer,start_s,dead_s,actor,outcome,pressure,last_contact_s\n'
            first.write_text(header+'m,1,a,1,3,p1,net,forced,2\n')
            second.write_text(header+'m,4,b,1,3,p1,net,unforced,2\n')
            result = run('review', first, second, '--audit', audit)
            self.assertNotIn('metrics', result)
            self.assertEqual(1, result['review_rows'])
            with audit.open() as f:
                self.assertEqual('pressure', next(csv.DictReader(f))['review'])
            with contextlib.redirect_stderr(io.StringIO()):
                for args in [('review', first, first), ('review', first, second, '--audit', audit)]:
                    with self.assertRaises(SystemExit):
                        run(*args)
                second.write_text(header+'elsewhere,1,b,1,3,p1,net,forced,2\n')
                with self.assertRaises(SystemExit):
                    run('score', first, second)
            second.write_text(header)
            result = run('score', first, second)
            self.assertEqual(0, result['metrics']['segmentation']['recall'])
            self.assertIsNone(result['metrics']['pressure']['accuracy'])

    def test_both_edges_and_one_to_one_even_for_closest_duplicate(self):
        a, b = rally(1, 2, 4), rally(2, 6, 7)
        candidates = [rally(4, 1.9, 3.9), rally(5, 2, 4), rally(6, 6, 9)]
        self.assertEqual([(0, 1)], align([a, b], candidates, 1))
        self.assertEqual([], align([rally(1, 0, .3)], [rally(1, .3, .7)], 1))

    def test_an_error_needs_the_same_player_even_if_forced_label_matches(self):
        a = rally(1, 4, 7, stroke='forehand', contact_depth='midcourt')
        b = rally(2, 4, 7, actor='p2', stroke='forehand', contact_depth='midcourt')
        report, audit = compare([a], [b])
        self.assertEqual(0, report['unforced']['correct'])
        self.assertEqual(0, report['stroke']['correct'])
        self.assertEqual(0, report['contact_depth']['correct'])
        self.assertIn('actor', audit[0]['review'])

    def test_misses_abstentions_and_unmatched_calls_stay_in_counts(self):
        refs = [rally(1, 0, 2), rally(2, 3, 5), rally(3, 7, 9, pressure='forced')]
        pred = [rally(1, 0, 2, outcome='out'), rally(2, 3, 5, pressure='unclear'), rally(3, 11, 12)]
        report, audit = compare(refs, pred)
        self.assertEqual(2, report['segmentation']['correct'])
        self.assertEqual(2, report['outcome']['correct'])
        self.assertEqual(1, report['unforced']['correct'])
        self.assertEqual(.5, report['unforced']['precision'])
        self.assertEqual(.5, report['unforced']['recall'])
        self.assertEqual(0, report['forced']['recall'])
        self.assertIsNone(report['forced']['precision'])
        self.assertEqual(4, len(audit))
        self.assertIn('outcome', audit[0]['review'])  # exact detail still needs adjudication

    def test_unknown_pressure_and_missing_identity_do_not_earn_credit(self):
        refs = [rally(1, 2, 4, pressure='unclear'), rally(2, 5, 7)]
        pred = [rally(1, 2, 4), rally(2, 5, 7, actor='unknown')]
        report, _ = compare(refs, pred)
        self.assertEqual(2, report['unforced']['called'])
        self.assertEqual(1, report['unforced']['reference'])
        self.assertEqual(0, report['unforced']['correct'])
        self.assertEqual(0, report['pressure']['coverage'])

    def test_last_hit_is_not_dead_ball_and_zero_is_a_valid_time(self):
        a = rally(1, 0, 2, last_contact_s='0')
        b = rally(1, 0, 2, last_contact_s='0.150')
        report, _ = compare([a], [b])
        self.assertEqual(1, report['last_contact']['correct'])
        report, audit = compare([a], [rally(1, 0, 2, last_contact_s='0.151')])
        self.assertEqual(0, report['last_contact']['correct'])
        self.assertIn('last_contact_s', audit[0]['review'])

    def test_invalid_reviews_fail_before_scoring(self):
        with tempfile.TemporaryDirectory() as temp:
            f = Path(temp)/'rows.csv'
            header = 'match_id,event_id,reviewer,start_s,dead_s,actor,outcome,pressure,last_contact_s\n'
            valid = 'm,1,a,0,2,p1,net,forced,1\n'
            f.write_text(header+valid)
            self.assertEqual(('m', 'a'), read(f)[:2])
            for bad in [valid+valid, valid.replace(',2,', ',nan,'), valid.replace(',net,', ',let,'),
                        valid.replace(',p1,', ',unknown,'), valid.replace('forced,1', 'forced,3'),
                        valid.replace('forced', 'forcced'), valid+'m,2,b,3,4,p1,net,forced,3\n',
                        valid+'m,2,a,1,4,p1,net,forced,3\n']:
                with self.subTest(bad=bad), self.assertRaises(ValueError):
                    f.write_text(header+bad)
                    read(f)
