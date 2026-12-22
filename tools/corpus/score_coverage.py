"""Measure visible play retained in one review per marked interval of an edited video."""
import argparse
import csv
import json
import math
from pathlib import Path

from score_rallies import read


def coverage(anchors, windows):
    """Input times share a source clock. A missing interval contributes zero seconds."""
    if not anchors:
        raise ValueError('no visible play marked in the selected excerpt')
    if any(not 0 <= a < b < math.inf for a, b in [*anchors, *windows]):
        raise ValueError('invalid source interval')
    if any(left[1] > right[0] for left, right in zip(anchors, anchors[1:])):
        raise ValueError('visible intervals must be ordered and disjoint')
    # Preserve the original single-best-review score. Court time counts
    # the union instead, so a split or overlapping clips cannot hide time.
    union = []
    for a, b in sorted(windows):
        if union and a <= union[-1][1]:
            union[-1] = (union[-1][0], max(union[-1][1], b))
        else:
            union.append((a, b))
    missing = []
    for a, b in anchors:
        cursor = a
        for start, stop in union:
            if start >= b:
                break
            if start > cursor:
                missing.append([cursor, start])
            cursor = max(cursor, stop)
        if cursor < b:
            missing.append([cursor, b])
    included = sum(b - a for a, b in union)
    missed = sum(b - a for a, b in missing)
    hits = [0] * len(windows)
    matched = half = within = both = splits = 0
    stop_error = 0.0
    covered = 0.0
    visible = sum(b - a for a, b in anchors)
    for start, stop in anchors:
        best = 0.0
        count = 0
        for i, (a, b) in enumerate(windows):
            overlap = min(stop, b) - max(start, a)
            if overlap <= 0:
                continue
            hits[i] += 1
            count += 1
            if overlap > best:
                best, left, right = overlap, a, b
        if not count:
            continue
        matched += 1
        splits += count > 1
        covered += best
        error = abs(right - stop)
        stop_error += error
        if error <= 1.000001:
            within += 1
            both += abs(left - start) <= 1.000001
        half += best / (max(stop, right) - min(start, left)) >= .5
    return dict(intervals=len(anchors), windows=len(windows), outside_intervals=hits.count(0),
                any_overlap=matched, iou_at_least_half=half, split_intervals=splits,
                merged_windows=sum(n > 1 for n in hits), stop_within_1s=within,
                both_within_1s=both, mean_abs_stop_error_s=round(stop_error / matched, 4) if matched else None,
                covered_s=round(covered, 4), visible_s=round(visible, 4),
                union_covered_s=round(visible - missed, 4), missed_s=round(missed, 4),
                missed_ranges=missing, extra_s=round(included - visible + missed, 4),
                repeated_s=round(sum(b - a for a, b in windows) - included, 4),
                coverage_percent=round(100 * covered / visible, 4))


def score(anchors_path, predictions_path, start, end):
    """The predictions use seconds since excerpt start. Anchors use full video time."""
    if not 0 <= start < end < math.inf:
        raise ValueError('invalid excerpt bounds')
    anchors = []
    with anchors_path.open(encoding='utf-8-sig', newline='') as source:
        for row in csv.DictReader(source):
            a, b = float(row['visible_start_s']), float(row['approx_stop_s'])
            if not 0 <= a < b < math.inf:
                raise ValueError('invalid anchor')
            if b <= start or a >= end:
                continue
            if a < start or b > end:
                raise ValueError('excerpt cuts through a marked interval')
            anchors.append((a, b))
    _, _, events = read(predictions_path, predictions=True)
    if any(e.stop > end - start + .000001 for e in events):
        raise ValueError('prediction outside excerpt')
    return coverage(anchors, [(start + e.start, start + e.stop) for e in events])


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('anchors', type=Path)
    parser.add_argument('predictions', type=Path)
    parser.add_argument('start_s', type=float, help='excerpt start in the original video')
    parser.add_argument('end_s', type=float, help='excerpt end in the original video')
    args = parser.parse_args()
    print(json.dumps(score(args.anchors, args.predictions, args.start_s, args.end_s), indent=2))
