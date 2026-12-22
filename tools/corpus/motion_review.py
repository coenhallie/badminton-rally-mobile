"""Local singles benchmark from original pixels and court marks only.

No detector weights, stored camera paths, previously cut rallies or training data.
The JSON output contains estimates. It is deliberately separate from app data.
"""
import argparse
import json
import math
from pathlib import Path

import cv2
import numpy as np


def bright_motion(before, current, after):
    """Small positive changes with local contrast on both sides in time."""
    change = cv2.subtract(current, cv2.max(before, after))
    mask = cv2.bitwise_and(cv2.inRange(change, 23, 255), cv2.inRange(current, 108, 255))
    count, _, stats, centres = cv2.connectedComponentsWithStats(mask)
    picks = []
    for k in range(1, count):
        x, y, w, h, area = stats[k]
        if not 2 <= area <= 95 or max(w, h) > 20:
            continue
        if x < 4 or y < 4 or x+w+4 >= current.shape[1] or y+h+4 >= current.shape[0]:
            continue
        cx, cy = centres[k]
        # Compare with a ring outside the blob. A moving line or shirt often
        # produces a narrow bright edge with a bright background on one side.
        iy, ix = int(cy), int(cx)
        ring = (current[iy, x-4], current[iy, x+w+3], current[y-4, ix], current[y+h+3, ix])
        peak = int(current[y:y+h, x:x+w].max())
        contrast = peak - int(sorted(ring)[2])
        if contrast < 20:
            continue
        strength = int(change[y:y+h, x:x+w].max())
        quality = (contrast + strength) * min(1, area/6) / 300
        if quality > .25:
            picks.append((float(cx), float(cy), float(quality)))
    return sorted(picks, key=lambda p: -p[2])[:16]


def coherent_track(candidates, times):
    """Retain short paths with consistent velocity. Gaps have no observation."""
    # Each edge stores the best path reaching that pair of candidates.
    states = [{} for _ in times]
    ranking = []
    for i, options in enumerate(candidates):
        for point in options:
            x, y, quality = point
            for j in range(i-1, max(-1, i-4), -1):
                dt = (times[i]-times[j])*30
                if dt <= 0 or dt > 3.1:
                    continue
                for prev in candidates[j]:
                    vx, vy = (x-prev[0])/dt, (y-prev[1])/dt
                    speed = math.hypot(vx, vy)
                    if not 2.3 <= speed <= 55:
                        continue
                    parent = None
                    gain = 0
                    for edge in states[j].get(id(prev), ()):
                        acceleration = math.hypot(vx-edge[1], vy-edge[2])
                        limit = 1.5 + speed*.24
                        if acceleration <= limit and edge[3] - acceleration/limit > gain:
                            parent = edge
                            gain = edge[3] - acceleration/limit
                    score = gain + .75 + quality - .23*(dt-1)
                    length = 2 if parent is None else parent[4]+1
                    entry = (point, vx, vy, score, length, parent, i, j, prev)
                    states[i].setdefault(id(point), []).append(entry)
                    if length >= 5 and score >= 4.:
                        ranking.append(entry)

    # A longer smooth chain wins when two different paths occupy the same frames.
    result = [None] * len(times)
    for e in sorted(ranking, key=lambda entry: -entry[3]):
        if result[e[6]] is not None:
            continue
        while e is not None and result[e[6]] is None:
            result[e[6]] = e[0][:2]
            if e[5] is None and result[e[7]] is None:
                result[e[7]] = e[8][:2]
            e = e[5]
    return result


def review_times(track, times):
    """Propose exchanges without using app windows or reference timestamps."""
    groups = []
    for i, p in enumerate(track):
        if p is None:
            continue
        if not groups or times[i] - times[groups[-1][-1]] > 1.25:
            groups.append([])
        groups[-1].append(i)
    result = []
    for group in groups:
        start, end = float(times[group[0]]), float(times[group[-1]])
        if len(group) < 12 or end-start < .45:
            continue
        result.append(dict(start=start, end=end, review=max(0., end-1.75), samples=len(group)))
    return result


class Court:
    """Project estimated feet in a stabilized frame onto a marked court."""
    def __init__(self, marks, scale):
        corners = ['top_left', 'top_right', 'bottom_right', 'bottom_left', 'net_left', 'net_right']
        xy = np.array([marks[k] for k in corners], np.float64) * scale
        self.marks = {k: marks[k] for k in corners}
        if xy.shape != (6, 2) or not np.isfinite(xy).all():
            raise ValueError('Expected six marked points in the source image')
        metres = [(0, 0), (6.1, 0), (6.1, 13.4), (0, 13.4), (0, 6.7), (6.1, 6.7)]
        self.left, self.right = xy[4:6]
        self.span = float(self.right[0] - self.left[0])
        if self.span < 10:
            raise ValueError('Invalid net span')
        # Legacy sources can name the service lines in the opposite order.
        # Use their side of the marked net to resolve the floor coordinates.
        for prefix, court_x in [('service_line_near_left', 0.), ('service_line_near_right', 6.1),
                                 ('service_line_far_left', 0.), ('service_line_far_right', 6.1),
                                 ('center_near', 3.05), ('center_far', 3.05)]:
            if prefix not in marks:
                continue
            point = np.array(marks[prefix], np.float64) * scale
            if point.shape != (2,) or not np.isfinite(point).all():
                raise ValueError('Invalid service line mark')
            self.marks[prefix] = marks[prefix]
            below = point[1] > self.left[1] + (point[0]-self.left[0]) * (self.right[1]-self.left[1])/self.span
            xy = np.vstack((xy, point))
            metres.append((court_x, 6.7 + (1.98 if below else -1.98)))
        self.forward, _ = cv2.findHomography(xy, np.array(metres, np.float64), 0)
        if self.forward is None or not np.isfinite(self.forward).all() or abs(np.linalg.det(self.forward)) < 1e-12:
            raise ValueError('Invalid court calibration')
        self.back = np.linalg.inv(self.forward)

    @staticmethod
    def project(h, x, y):
        q = h @ (x, y, 1.)
        if abs(q[2]) < 1e-8:
            return np.array([np.inf, np.inf])
        return q[:2]/q[2]

    def in_view(self, x, y):
        # Allow flight above and outside the court. Ignore adjacent games.
        return (self.left[0] - .58*self.span <= x <= self.right[0] + .58*self.span and
                y <= max(self.left[1], self.right[1]) + .45*self.span)

    def flight_candidates(self, track, times):
        # A net about 1.5 m high spans a quarter of the 6.1 m court width.
        # Require two elevated observations in a continuous stretch of motion
        # to reduce shoe flashes. This can miss a low serve or a net fault.
        tape = min(self.left[1], self.right[1]) - .25*self.span
        retained = [None]*len(track)
        idx = np.array([i for i, p in enumerate(track) if p is not None], dtype=int)
        if len(idx) < 5:
            return retained
        dt = np.diff(np.asarray(times)[idx])
        jump = np.linalg.norm(np.diff([track[i] for i in idx], axis=0), axis=1)
        breaks = np.flatnonzero((dt > .201) | (jump > 1200*dt + 16)) + 1
        for run in np.split(idx, breaks):
            if len(run) >= 5 and sum(track[i][1] < tape for i in run) >= 2:
                for i in run:
                    retained[i] = track[i]
        return retained

    def players(self, image, background):
        # Silhouette changes against the median court, independently per half.
        delta = cv2.absdiff(image, background)
        b, g, r = cv2.split(delta)
        mask = cv2.inRange(cv2.max(cv2.max(b, g), r), 41, 255)
        mask = cv2.morphologyEx(mask, cv2.MORPH_OPEN, np.ones((3, 3), np.uint8))
        mask = cv2.morphologyEx(mask, cv2.MORPH_CLOSE, np.ones((13, 7), np.uint8))
        _, _, stats, _ = cv2.connectedComponentsWithStats(mask)
        picks = {}
        for x, y, w, h, area in stats[1:]:
            if h < 26 or area < 200 or w > 1.8*h or w < h*.10 or h > image.shape[0]*.65:
                continue
            # Estimate the ankle line just above the shoes. Wide lunges
            # can put the lower of the two feet considerably nearer the camera.
            px = x + .5*w
            py = y + .90*h
            pos = self.project(self.forward, px, py)
            a, b = pos
            if not (-.6 <= a <= 6.7 and -1.2 <= b <= 14.6):
                continue
            unit = np.linalg.norm(self.project(self.back, a+1, b)-self.project(self.back, a, b))
            if not (1.0*unit < h < 2.65*unit):
                continue
            side = 'NEAR' if b >= 6.7 else 'FAR'
            score = area/(unit*unit) - .3*abs(h/unit-1.7) - max(0., -a, a-6.1)
            if score > picks.get(side, (-1,))[0]:
                picks[side] = (score, pos.tolist())
        return {s: p[1] for s, p in picks.items()}


def frames(video):
    cap = cv2.VideoCapture(str(video))
    try:
        rate = cap.get(cv2.CAP_PROP_FPS)
        if not cap.isOpened() or rate <= 0:
            raise ValueError('Video is unreadable or missing frame rate')
        last = -1.
        i = 0
        while True:
            ok, frame = cap.read()
            if not ok:
                break
            t = cap.get(cv2.CAP_PROP_POS_MSEC) / 1000.
            if not np.isfinite(t) or t <= last:
                t = max(last+1/rate, i/rate)
            last = t
            h, w = frame.shape[:2]
            scale = 960./w
            yield i, t, cv2.resize(frame, (960, round(h*scale)), interpolation=cv2.INTER_AREA), scale
            i += 1
    finally:
        cap.release()


def grey(im):
    return cv2.cvtColor(im, cv2.COLOR_BGR2GRAY)


class Register:
    """Follow the marked court from image corners, with no saved transforms."""
    def __init__(self, reference):
        self.ref = grey(reference)
        self.corners = cv2.goodFeaturesToTrack(self.ref, 280, .015, 10)
        if self.corners is None or len(self.corners) < 12:
            raise ValueError('Not enough stationary image detail for camera alignment')

    def align(self, image):
        tracked, ok, _ = cv2.calcOpticalFlowPyrLK(self.ref, grey(image), self.corners, None,
                                                  winSize=(25, 25), maxLevel=4)
        use = ok[:, 0] == 1
        if use.sum() < 12:
            return None, None
        transform, inliers = cv2.estimateAffinePartial2D(
            tracked[use], self.corners[use], ransacReprojThreshold=2.5)
        if transform is None or inliers.sum() < max(12, .20 * use.sum()):
            return None, None
        h, w = self.ref.shape
        return cv2.warpAffine(image, transform, (w, h)), transform


def analyse(video, marks):
    cv2.setNumThreads(2)
    cap = cv2.VideoCapture(str(video))
    n = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
    fps = cap.get(cv2.CAP_PROP_FPS)
    width = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
    height = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
    cap.release()
    if n < 8:
        raise ValueError('Expected at least eight frames')
    wanted = set(np.linspace(0, n-1, min(n, 41), dtype=int))
    samples = []
    reference = None
    for i, t, im, scale in frames(video):
        if i in wanted:
            samples.append(im)
        if reference is None and t >= (marks.get('marked_at_s') or 0):
            reference = im
    if reference is None:
        raise ValueError('Court marking time is outside the recording')
    court = Court(marks, scale)
    registration = Register(reference)
    aligned = [registration.align(im)[0] for im in samples]
    available = [im for im in aligned if im is not None]
    if len(available) < 4:
        raise ValueError('Insufficient camera alignment for a stable court')
    background = np.median(available, axis=0).astype(np.uint8)
    times, candidates, players, transforms = [], [], [], []
    recent = []
    for i, t, im, scale in frames(video):
        times.append(t)
        frame, transform = registration.align(im)
        transforms.append(transform)
        players.append({} if frame is None else court.players(frame, background))
        candidates.append([])
        recent.append(None if frame is None else grey(frame))
        if len(recent) == 3:
            if all(x is not None for x in recent):
                candidates[i-1] = [p for p in bright_motion(*recent) if court.in_view(*p[:2])]
            recent.pop(0)
    track = court.flight_candidates(coherent_track(candidates, times), times)
    source = [None if p is None else ((cv2.invertAffineTransform(m) @ (*p, 1.))/scale).tolist()
              for p, m in zip(track, transforms)]
    stabilized = [None if p is None else [v / scale for v in p] for p in track]
    return dict(width=width, height=height, fps=fps, marks=court.marks,
                times=times, players=players, shuttle=source, stabilizedShuttle=stabilized,
                aligned=sum(m is not None for m in transforms), reviews=review_times(track, times))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('video', type=Path)
    parser.add_argument('marks', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    data = json.loads(args.marks.read_text())
    if args.output.resolve() in (args.video.resolve(), args.marks.resolve()):
        parser.error('Choose an output distinct from the recording and marks')
    report = analyse(args.video, data.get('manual_court_keypoints', data))
    args.output.write_text(json.dumps(report, allow_nan=False))
    print('Frames', len(report['times']), 'aligned', report['aligned'])
    print('Review times', [round(r['review'], 2) for r in report['reviews']])
