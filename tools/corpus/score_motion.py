"""Score an existing motion export. Reference data is read only at evaluation time."""
import argparse
from bisect import bisect_left, bisect_right
import json
import math
from pathlib import Path


def player_agreement(players, side, positions):
    missing = close = distant = 0
    for frame, reference in positions.items():
        i = int(frame)
        if not 0 <= i < len(players):
            raise ValueError('Reference frame outside recording')
        point = players[i].get(side)
        if point is None:
            missing += 1
        else:
            error = math.dist(reference, point)
            close += error <= .5
            distant += error > 2.
    return dict(reference=len(positions), within_half_metre=close, missing=missing,
                over_two_metres=distant)


def fitted_frames(replay):
    """Count source timestamps inside the accepted paths, including shared contacts once."""
    times = replay['times']
    shown = set()
    for flight in replay['flights']:
        path = flight['path']
        start = bisect_left(times, path[0]['time'] - .001)
        end = bisect_right(times, path[-1]['time'] + .001)
        shown.update(range(start, end))
    return shown


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('motion', type=Path)
    parser.add_argument('replay', type=Path)
    parser.add_argument('--players-reference', type=Path)
    args = parser.parse_args()
    motion = json.loads(args.motion.read_text())
    result = json.loads(args.replay.read_text())
    if motion['times'] != result['times'] or len(motion['players']) != len(result['times']):
        parser.error('Motion and replay must have the same source frames and timestamps')
    summary = dict(frames=len(result['times']), aligned=motion['aligned'],
                   reviews=len(motion['reviews']), flights=len(result['flights']),
                   fitted_frames=len(fitted_frames(result)))
    if args.players_reference:
        ref = json.loads(args.players_reference.read_text())
        if ref['frames'] != summary['frames']:
            parser.error('Player reference has a different frame count')
        for side in ('NEAR', 'FAR'):
            summary[side] = player_agreement(motion['players'], side, ref['sides'][side]['positions'])
    print(json.dumps(summary, indent=2))
