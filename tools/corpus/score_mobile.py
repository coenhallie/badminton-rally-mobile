"""Compare two v3 local replay files from the same video with its pose reference.

The reference is another detector. Distances describe agreement, not accuracy
against human ground truth. No inference, video decoding or network required.
"""
import argparse
import json
import math
from pathlib import Path
from statistics import median
from bisect import bisect_left, bisect_right

SIDES = ('NEAR', 'FAR')


def read_track(path):
    lines = iter(Path(path).read_text().splitlines())
    version, fps, count = next(lines, '').split()
    if version != 'v3' or int(count) != 2 or not 0 < float(fps) < math.inf:
        raise ValueError('Expected two v3 player tracks and a positive frame rate')
    rows = {}
    for _ in SIDES:
        side, _, count = next(lines, '').split()
        if side not in SIDES or side in rows or int(count) < 0:
            raise ValueError('Invalid side or sample count')
        rows[side] = [next(lines, '').split(',') for _ in range(int(count))]
    tail = next(lines, '')
    if not tail.startswith('replay1 '):
        raise ValueError('Missing replay clock')
    replay = json.loads(tail[len('replay1 '):])
    pts = replay['times']
    if (not pts or any(not math.isfinite(t) for t in pts) or
            any(a >= b for a, b in zip(pts, pts[1:]))):
        raise ValueError('Missing or invalid source timestamps')
    timing = replay.get('timing')
    lost = None if timing is None else {f - replay['firstFrame'] for f in timing.get('cameraBreaks', [])}
    if lost is not None and any(i < 0 or i >= len(pts) for i in lost):
        raise ValueError('Invalid camera breaks')
    result = {'times': pts, 'camera_lost': lost,
              'rallies': [[r['start'], r['end']] for r in replay.get('rallies', [])],
              'flights': [[f['path'][0]['time'], f['path'][-1]['time']]
                          for f in replay.get('flights', [])]}
    if any(not 0 <= a < b < math.inf for a, b in result['rallies']):
        raise ValueError('Invalid replay interval')
    for side in SIDES:
        positions = {}
        for frame, x, y in rows[side]:
            index = int(frame) - replay['firstFrame']
            point = (float(x), float(y))
            if not 0 <= index < len(pts) or index in positions or not all(map(math.isfinite, point)):
                raise ValueError(f'Invalid or duplicate {side} sample at frame {frame}')
            positions[index] = point
        result[side] = positions
    return result


def distances(samples, reference):
    common = samples.keys() & reference.keys()
    errors = sorted(math.dist(samples[i], reference[i]) for i in common)
    return dict(samples=len(samples), reference_frames=len(reference), paired=len(errors),
                within_half_m=sum(e <= .5 for e in errors),
                median_m=round(median(errors), 4) if errors else None,
                p95_m=round(errors[math.ceil(.95 * len(errors)) - 1], 4) if errors else None)


def compare(android, ios, reference):
    frames = len(android['times'])
    if frames != len(ios['times']) or frames != reference['frames']:
        raise ValueError('Different frame counts')
    offset = max(abs(a-b) for a, b in zip(android['times'], ios['times']))
    if offset > .001:
        raise ValueError(f'Source clocks differ by up to {offset:.6f} s')
    report = {'frames': frames, 'max_clock_difference_ms': round(offset*1000, 6)}
    for label, run in [('android', android), ('ios', ios)]:
        report[label] = {k: run[k] for k in ('rallies', 'flights')}
        # Replay windows and camera breaks are independent of the set of
        # reference detections. Neither dropouts nor overlapping windows
        # should make a frame disappear from the in-play denominator.
        play = set()
        for start, stop in run['rallies']:
            play.update(range(bisect_left(run['times'], start), bisect_right(run['times'], stop)))
        lost = run['camera_lost']
        report[label]['camera_lost_frames'] = None if lost is None else len(lost)
        report[label]['replay_frames'] = len(play)
        for side in SIDES:
            ref = {int(i): xy for i, xy in reference['sides'][side]['positions'].items()}
            if any(not 0 <= i < frames or len(p) != 2 or not all(map(math.isfinite, p))
                   for i, p in ref.items()):
                raise ValueError('Invalid reference position')
            samples = run[side]
            observed = samples.keys()
            summary = report[label][side] = distances(samples, ref)
            summary.update(missed_reference=len(ref.keys() - observed),
                           without_reference=len(observed - ref.keys()),
                           recording_coverage=round(len(observed) / frames, 4),
                           play_coverage=round(len(observed & play) / len(play), 4) if play else None,
                           camera_valid_coverage=(round(len(observed - lost) / (frames - len(lost)), 4)
                                                  if lost is not None and len(lost) < frames else None))
    # Neither mobile run defines truth. Use their union as the denominator.
    agreement = report['mobile_agreement'] = {}
    for side in SIDES:
        summary = distances(android[side], ios[side])
        del summary['samples'], summary['reference_frames']
        summary['either'] = len(android[side].keys() | ios[side].keys())
        agreement[side] = summary
    return report


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    for name in ['android', 'ios', 'reference']:
        cli.add_argument(name, type=Path)
    args = cli.parse_args()
    print(json.dumps(compare(read_track(args.android), read_track(args.ios),
                             json.loads(args.reference.read_text())), indent=2, allow_nan=False))
