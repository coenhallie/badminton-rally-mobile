"""Compare two blinded singles reviews or score predictions against one adjudicated match."""
import argparse
import csv
import json
import math
import re
from dataclasses import dataclass
from pathlib import Path

ERRORS = {'net', 'long', 'wide', 'out'}
PRESSURES = {'forced', 'unforced'}
TIMES = ('last_contact_s', 'attempt_s', 'evidence_s')
CHOICES = {
    'winner': {'p1', 'p2'}, 'actor': {'p1', 'p2'}, 'hand': {'left', 'right'},
    'stroke': {'forehand', 'backhand'}, 'around_head': {'yes', 'no'},
    'outcome': ERRORS | {'clean_winner', 'missed_attempt', 'service_fault', 'other_fault', 'let'},
    'pressure': PRESSURES,
    'base_depth': {'forecourt', 'midcourt', 'rear'}, 'base_side': {'left', 'centre', 'right'},
    'contact_depth': {'forecourt', 'midcourt', 'rear'}, 'contact_side': {'left', 'centre', 'right'},
}
UNKNOWN = {'', 'na', 'unknown', 'unclear'}
REQUIRED = {'match_id', 'event_id', 'reviewer', 'start_s', 'dead_s', 'actor', 'outcome', 'pressure'}


@dataclass
class Event:
    id: str
    start: float
    stop: float
    values: dict

    def value(self, key):
        v = self.values.get(key)
        return None if v in UNKNOWN else v

    def label(self, key):
        v = self.value(key)
        if key == 'outcome' and v in ('wide', 'long'):
            return 'out'
        return v


def read(path, predictions=False):
    """One source clock, match and reviewer per file. A header-only prediction file means zero calls."""
    events, ids, owner = [], set(), None
    with path.open(encoding='utf-8-sig', newline='') as source:
        rows = csv.DictReader(source)
        fields = rows.fieldnames or []
        if REQUIRED - set(fields) or len(fields) != len(set(fields)):
            raise ValueError(f'{path}: missing or duplicate CSV columns')
        for r in rows:
            def check(ok, message):
                if not ok:
                    raise ValueError(f'{path} line {rows.line_num}: {message}')
            check(None not in r and None not in r.values(), 'malformed row')
            key = r['match_id'], r['reviewer']
            check(all(re.fullmatch('[a-zA-Z0-9][a-zA-Z0-9_-]*', s) for s in (*key, r['event_id'])), 'invalid ID')
            check(owner in (None, key), 'mixed match or reviewer')
            owner = key
            check(r['event_id'] not in ids, 'duplicate event ID')
            ids.add(r['event_id'])
            a, b = float(r['start_s']), float(r['dead_s'])
            check(0 <= a < b < math.inf, 'bad start or end')
            for k in TIMES:
                if r.get(k):
                    check(a <= float(r[k]) <= b, f'{k} outside rally')
            for k, values in CHOICES.items():
                check(r.get(k, '') in values | UNKNOWN, f'bad {k}')
            if r['pressure'] in PRESSURES:
                check(r['outcome'] in ERRORS and (predictions or r['actor'] in CHOICES['actor']),
                      'pressure requires a net or out error and a known actor')
            check(r['outcome'] != 'missed_attempt' or r.get('stroke', '') in UNKNOWN, 'stroke on a miss')
            events.append(Event(r['event_id'], a, b, r))
    events.sort(key=lambda e: e.start)
    if not predictions:
        if not events:
            raise ValueError(f'{path}: empty review')
        if any(a.stop > b.start for a, b in zip(events, events[1:])):
            raise ValueError(f'{path}: overlapping reviewed rallies')
    return (*(owner or (None, None)), events)


def align(ref, pred, tolerance=1.0):
    """Ordered one-to-one pairing. Maximize matches, then minimize absolute boundary error."""
    if not (0 <= tolerance < math.inf):
        raise ValueError('Invalid tolerance')
    steps = [bytearray(len(pred)+1) for _ in range(len(ref)+1)]
    prev = [(0, 0.)] * (len(pred)+1)
    for i, a in enumerate(ref, 1):
        cur = [(0, 0.)]
        for j, b in enumerate(pred, 1):
            options = [(prev[j], 1), (cur[-1], 2)]
            left, right = abs(a.start-b.start), abs(a.stop-b.stop)
            if min(a.stop, b.stop) > max(a.start, b.start) and max(left, right) <= tolerance+1e-8:
                n, distance = prev[j-1]
                options.append(((n+1, distance-left-right), 3))
            best, steps[i][j] = max(options)
            cur.append(best)
        prev = cur
    i, j, pairs = len(ref), len(pred), []
    while i and j:
        step = steps[i][j]
        if step == 3:
            pairs.append((i-1, j-1))
        i -= step != 2
        j -= step != 1
    return pairs[::-1]


def ratio(n, d):
    return n/d if d else None


def strict(correct, called, reference):
    return dict(correct=correct, called=called, reference=reference,
                precision=ratio(correct, called), recall=ratio(correct, reference),
                f1=ratio(2*correct, called+reference))


def same_actor(a, b):
    return a.value('actor') is not None and a.value('actor') == b.value('actor')


def close_time(a, b, key):
    return (a.value(key) is not None and b.value(key) is not None
            and abs(float(a.value(key))-float(b.value(key))) <= .15000001)


def review_row(a, b):
    issues = []
    if not a or not b:
        issues.append('unpaired')
    else:
        for k in CHOICES:
            if a.value(k) != b.value(k):
                issues.append(k)
        for k in ('last_contact_s', 'attempt_s'):
            if (a.value(k) or b.value(k)) and not close_time(a, b, k):
                issues.append(k)
        for k in ('start', 'stop'):
            if abs(getattr(a, k)-getattr(b, k)) > .15000001:
                issues.append(k)
    return dict(first_id=a.id if a else '', second_id=b.id if b else '',
                first_start=a.start if a else '', first_stop=a.stop if a else '',
                second_start=b.start if b else '', second_stop=b.stop if b else '',
                review=' '.join(issues))


def compare(ref, pred, tolerance=1.0):
    indices = align(ref, pred, tolerance)
    pairs = [(ref[i], pred[j]) for i, j in indices]
    report = {'segmentation': strict(len(pairs), len(pred), len(ref))}
    key = 'last_contact_s'
    report['last_contact'] = strict(sum(close_time(a, b, key) for a, b in pairs),
                                    sum(b.value(key) is not None for b in pred),
                                    sum(a.value(key) is not None for a in ref))
    for label in sorted(PRESSURES):
        correct = sum(a.value('pressure') == b.value('pressure') == label and same_actor(a, b) for a, b in pairs)
        report[label] = strict(correct, sum(b.value('pressure') == label for b in pred),
                               sum(a.value('pressure') == label for a in ref))
    for key in CHOICES:
        personal = key not in ('winner', 'actor', 'outcome')
        eligible = sum(a.value(key) is not None and (not personal or a.value('actor') is not None) for a in ref)
        given = [(a, b) for a, b in pairs if a.value(key) is not None and b.value(key) is not None
                 and (not personal or (a.value('actor') is not None and b.value('actor') is not None))]
        correct = sum(a.label(key) == b.label(key) and (not personal or same_actor(a, b)) for a, b in given)
        report[key] = dict(correct=correct, given=len(given), eligible=eligible,
                           accuracy=ratio(correct, len(given)), coverage=ratio(len(given), eligible))
    matched = dict(indices)
    used = set(matched.values())
    audit = [review_row(a, pred[matched[i]] if i in matched else None) for i, a in enumerate(ref)]
    audit.extend(review_row(None, b) for j, b in enumerate(pred) if j not in used)
    return report, sorted(audit, key=lambda r: r['first_start'] if r['first_id'] else r['second_start'])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('mode', choices=('review', 'score'))
    parser.add_argument('first', type=Path)
    parser.add_argument('second', type=Path)
    parser.add_argument('--tolerance', type=float, default=1.)
    parser.add_argument('--audit', type=Path, help='Create a new CSV of matches, omissions and disagreements')
    args = parser.parse_args()
    try:
        match, reviewer, a = read(args.first)
        other, reviewer2, b = read(args.second, predictions=args.mode == 'score')
        if other and (match != other or reviewer.casefold() == reviewer2.casefold()):
            raise ValueError('Provide one match and two distinct reviewer IDs')
        if reviewer.casefold() == 'volleya' or (args.mode == 'review' and reviewer2.casefold() == 'volleya'):
            raise ValueError('Use coach labels for independent review')
        report, audit = compare(a, b, args.tolerance)
        if args.audit:
            with args.audit.open('x', newline='', encoding='utf-8') as f:
                writer = csv.DictWriter(f, fieldnames=audit[0])
                writer.writeheader()
                writer.writerows(audit)
        result = dict(match=match, mode=args.mode, tolerance_s=args.tolerance,
                      review_rows=sum(bool(r['review']) for r in audit))
        if args.mode == 'score':
            result['metrics'] = report
        else:
            result['paired'] = report['segmentation']['correct']
            result['first_count'], result['second_count'] = len(a), len(b)
        print(json.dumps(result, indent=2, allow_nan=False))
    except (OSError, ValueError, csv.Error) as e:
        parser.error(str(e))


if __name__ == '__main__':
    main()
