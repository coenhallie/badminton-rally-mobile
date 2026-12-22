"""Recover observed shuttles near the apex of a clear in a 512 x 288 image."""
import numpy as np


def restrict_court(proposals, bounds):
    """Discard adjacent courts without excluding shuttles above the net posts."""
    left, right = bounds
    if not 0 <= left < right <= 1:
        raise ValueError("Expected two increasing fractional x boundaries")
    for points in proposals:
        x = points[:, :, 0] / 512
        points[(x < left) | (x > right)] = 0


def recover_arcs(track, peaks, time, visible, changes, camera):
    """Use two reliable flanks to select observed peaks. Never output a fit."""
    def stabilize(points, ids):
        if camera is None:
            return points
        transforms = camera[ids, :2]
        return points @ transforms[:, :, :2].transpose(0, 2, 1) + transforms[:, None, :, 2]

    found = np.flatnonzero(track[:, 2] > 0)
    for left, right in zip(found, found[1:]):
        if not (2 <= right-left <= 19 and left >= 4 and right+4 < len(time)):
            continue
        window = slice(left-4, right+5)
        dt = np.diff(time[window])
        if (not visible[window].all() or changes[left-3:right+5].max() > 21
                or dt.max() > .075 or dt.min() <= 0 or time[right]-time[left] > .64):
            continue
        edges = np.r_[left-4:left+1, right:right+5]
        if (track[edges, 2] <= 0).any():
            continue
        xy = stabilize(track[edges, None, :2], edges)[:, 0]
        if np.linalg.norm(np.ptp(xy, axis=0)) < 14:
            continue
        # Local parabola in time. Require a rise and fall, with the apex in the gap.
        mid = (time[left] + time[right]) / 2
        model = np.polynomial.polynomial.polyfit(time[edges]-mid, xy, 2)
        if not 20 < model[2, 1] < 520:
            continue
        top = mid - model[1, 1] / (2*model[2, 1])
        if not time[left-2] <= top <= time[right+2]:
            continue
        def predict(ids):
            return np.polynomial.polynomial.polyval(time[ids]-mid, model).T
        if np.linalg.norm(predict(edges)-xy, axis=1).max() > 3.6:
            continue
        ids = np.arange(left+1, right)
        candidates = stabilize(peaks[ids, :, :2], ids)
        errors = np.linalg.norm(candidates-predict(ids)[:, None], axis=2)
        errors[peaks[ids, :, 2] < .18] = np.inf
        best = np.argmin(errors, axis=1)
        close = errors.min(axis=1) < 3.8
        strong = peaks[ids, best, 2] >= .50
        if close.mean() < .8 or (strong & close).mean() < .60:
            continue
        for i, j in zip(ids[close], best[close]):
            x, y, score = peaks[i, j, :3]
            track[i] = [x, y, .59, score, 0, 0, j, 0]


def trim_switches(track):
    """Remove a slow, unsupported tip that jumps to a separate moving object."""
    indices = np.flatnonzero(track[:, 2] > 0)
    for group in np.split(indices, np.flatnonzero(np.diff(indices) > 1) + 1):
        if len(group) < 7:
            continue
        for order in (group, group[::-1]):
            speed = np.linalg.norm(np.diff(track[order, :2], axis=0), axis=1)
            for i in range(3, min(11, len(order)-3)):
                if speed[i] < 16:
                    continue
                neighbours = max(np.median(speed[:i]), np.median(speed[i+1:i+4]))
                if speed[i] < 3 * neighbours:
                    continue
                tip = order[:i+1]
                if (np.linalg.norm(np.ptp(track[tip, :2], axis=0)) < 13
                        and (track[tip, 4] >= .25).sum() < 2):
                    track[tip] = 0
                    break
