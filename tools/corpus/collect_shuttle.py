"""Build a local shuttle replay cache from landscape video and the project's ONNX models."""
import argparse
from collections import deque
from pathlib import Path
import subprocess

import cv2
import numpy as np

from replay_shuttle import select


def heatmap_peaks(heat):
    """Consider strong connected components before the weaker, distinct ones."""
    high = heat.max()
    peaks = []
    for threshold in (.5, .12, .025):
        if high <= threshold:
            continue
        count, labels, stats, _ = cv2.connectedComponentsWithStats(
            (heat > threshold).astype('uint8'), connectivity=8)
        for label in sorted(range(1, count), key=lambda j: -stats[j, 4]):
            x, y, width, height, size = stats[label]
            if size > 100:
                continue
            crop = np.s_[y:y+height, x:x+width]
            values = heat[crop] * (labels[crop] == label)
            weight = float(values.sum())
            cx = x + (values.sum(0)*np.arange(width)).sum()/weight
            cy = y + (values.sum(1)*np.arange(height)).sum()/weight
            if any((cx-a)**2+(cy-b)**2 < 16 for a, b, *_ in peaks):
                continue
            peaks.append([cx, cy, values.max(), size, threshold])
            if len(peaks) == 4:
                return peaks
        if len(peaks) >= 3:
            break
    return peaks


def shuttle_boxes(output, height, pad):
    """Channel 6 holds the shuttle score in the three-class badminton model."""
    indices = np.flatnonzero(output[6] >= .09)
    result = []
    for i in indices[np.argsort(-output[6, indices])]:
        x, y = output[0, i]*.8, (output[1, i]-pad)*288/height
        if not 0 <= x < 512 or not 0 <= y < 288:
            continue
        if all((x-a)**2+(y-b)**2 > 14 for a, b, _ in result):
            result.append([x, y, output[6, i]])
            if len(result) == 6:
                break
    return result


def transients(frames):
    """Compact bright changes versus both neighbours two frames away."""
    centre = frames[2][0]
    change = cv2.subtract(centre, cv2.max(frames[0][1], frames[4][1]))
    mask = ((change > 26) & (centre > 134)).astype(np.uint8)
    spots = []
    for contour in cv2.findContours(mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)[0]:
        x, y, w, h = cv2.boundingRect(contour)
        if not 3 <= w*h <= 200 or max(w, h) > 22:
            continue
        if x < 3 or y < 3 or x+w >= 957 or y+h >= 537:
            continue
        crop = np.s_[y:y+h, x:x+w]
        peak, white = int(change[crop].max()), int(centre[crop].max())
        area = cv2.countNonZero(mask[crop])
        if peak < 33 or white < 150 or not 3 <= area <= 130:
            continue
        score = (peak+white*.4)*min(1, area/8)*min(1, 70/area)
        spots.append((score, (x+w/2)*512/960, (y+h/2)*288/540, peak))
    return [p[1:] for p in sorted(spots, reverse=True)[:20]]


def camera_step(old, new):
    points = cv2.goodFeaturesToTrack(old, 125, .025, 10)
    if points is None or len(points) < 25:
        return None
    moved, valid, _ = cv2.calcOpticalFlowPyrLK(old, new, points, None, winSize=(15, 15), maxLevel=2)
    if moved is None or valid.sum() < 25:
        return None
    good = valid.ravel() > 0
    transform, inliers = cv2.estimateAffinePartial2D(
        moved[good], points[good], ransacReprojThreshold=1.)
    if transform is None or inliers.sum() < 25 or np.linalg.norm(transform[:, 2]) > 25:
        return None
    return np.vstack([transform, [0, 0, 1]])


def source_clock(path):
    args = ['ffprobe', '-v', 'error', '-select_streams', 'v:0',
            '-show_entries', 'packet=pts_time', '-of', 'csv=p=0', str(path)]
    pts = sorted(float(row.split(',')[0]) for row in subprocess.check_output(
        args, text=True).splitlines() if row.strip())
    if not pts or not np.isfinite(pts).all() or (np.diff(pts) <= 0).any():
        raise ValueError('Expected one distinct presentation timestamp per frame')
    return np.asarray(pts)-pts[0]


def background(video, count):
    images = []
    for index in np.linspace(0, count-1, min(count, 300), dtype=int):
        video.set(cv2.CAP_PROP_POS_FRAMES, int(index))
        ok, image = video.read()
        if ok:
            images.append(cv2.resize(image, (512, 288))[:, :, ::-1])
    if not images:
        raise ValueError('Could not sample a background')
    stack = np.stack(images)
    return np.vstack([np.median(stack[:, i:i+24], axis=0).astype('uint8')
                      for i in range(0, 288, 24)])


def collect(args):
    import onnxruntime as ort

    def model(name):
        opts = ort.SessionOptions()
        opts.intra_op_num_threads = 3
        return ort.InferenceSession(str(args.models/name), opts, providers=['CPUExecutionProvider'])

    net, detector = model('tracknet.onnx'), model('badminton.onnx')
    times = source_clock(args.video)
    count = len(times)
    capture = cv2.VideoCapture(str(args.video), cv2.CAP_FFMPEG)
    try:
        bg = background(capture, count)
    finally:
        capture.release()
    peaks = np.zeros((count, 4, 5), np.float32)
    boxes = np.zeros((count, 6, 3), np.float32)
    motion = np.zeros((count, 20, 3), np.float32)
    camera = np.empty((count, 3, 3)) if args.stabilize else np.empty(0)
    changes = np.zeros(count, np.float32)
    thumbnails = np.empty((count, 36, 64), np.uint8)
    frames = deque(maxlen=5)
    sequence = [bg]
    last = None
    transform = np.eye(3)
    capture = cv2.VideoCapture(str(args.video), cv2.CAP_FFMPEG)
    kernel = np.ones((3, 3), np.uint8)
    try:
        for i in range(count):
            ok, image = capture.read()
            if not ok:
                raise ValueError(f'Decode stopped at frame {i} of {count}')
            if image.shape[0] > image.shape[1]:
                raise ValueError('Expected a landscape court view')
            height = round(image.shape[0]*640/image.shape[1])
            pad = (640-height)//2
            square = np.full((640, 640, 3), 114, np.uint8)
            square[pad:pad+height] = cv2.resize(image, (640, height))[:, :, ::-1]
            tensor = np.ascontiguousarray(square.transpose(2, 0, 1)[None], dtype=np.float32)/255
            output = detector.run(None, {'images': tensor})[0][0]
            proposals = shuttle_boxes(output, height, pad)
            if proposals:
                boxes[i, :len(proposals)] = proposals
            small = cv2.resize(image, (512, 288))
            preview = cv2.resize(small, (64, 36), interpolation=cv2.INTER_AREA)
            thumbnails[i] = cv2.cvtColor(preview, cv2.COLOR_BGR2GRAY)
            if i:
                changes[i] = cv2.absdiff(thumbnails[i], thumbnails[i-1]).mean()
            if args.stabilize:
                gray = cv2.cvtColor(small, cv2.COLOR_BGR2GRAY)
                if last is not None:
                    step = camera_step(last, gray)
                    if step is None or changes[i] > 21:
                        changes[i] = max(changes[i], 22)
                        transform = np.eye(3)
                    else:
                        transform = transform @ step
                camera[i] = transform
                last = gray
            gray = cv2.cvtColor(cv2.resize(image, (960, 540)), cv2.COLOR_BGR2GRAY)
            frames.append((gray, cv2.dilate(gray, kernel)))
            if len(frames) == 5:
                points = transients(frames)
                if points:
                    motion[i-2, :len(points)] = points
            sequence.append(small[:, :, ::-1])
            if len(sequence) == 9 or i == count-1:
                length = len(sequence)-1
                sequence.extend([sequence[-1]]*(8-length))
                batch = np.concatenate(sequence, axis=2).transpose(2, 0, 1)[None]
                maps = net.run(None, {'frames': np.ascontiguousarray(batch, dtype=np.float32)/255})[0][0]
                for j, heat in enumerate(maps[:length], i+1-length):
                    candidates = heatmap_peaks(heat)
                    if candidates:
                        peaks[j, :len(candidates)] = candidates
                sequence = [bg]
            if (i+1) % 500 == 0:
                print(i+1, 'of', count, flush=True)
        if capture.grab():
            raise ValueError('More frames than source timestamps')
    finally:
        capture.release()
    view = np.ones(count, bool)
    if args.wide_at is not None:
        if not 0 <= args.wide_at <= times[-1]:
            raise ValueError('Choose a wide-view time within the recording')
        target = thumbnails[np.searchsorted(times, args.wide_at)].astype('float32')
        view = np.abs(thumbnails-target).mean((1, 2)) < 19
    return dict(time=times, tracknet=peaks, yolo=boxes, transients=motion,
                camera=camera, changes=changes, view=view, bounds=np.array(args.bounds))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('video', type=Path)
    parser.add_argument('output', type=Path, help='New .npz path')
    parser.add_argument('--models', type=Path, default=Path(__file__).resolve().parents[1]/'models/onnx')
    parser.add_argument('--bounds', type=float, nargs=2, default=(0., 1.), metavar=('LEFT', 'RIGHT'))
    parser.add_argument('--wide-at', type=float, help='Reference time in seconds for a repeated broadcast view')
    parser.add_argument('--stabilize', action='store_true', help='Compensate for handheld camera motion')
    args = parser.parse_args()
    if args.output.suffix != '.npz' or args.output.exists():
        parser.error('Choose a new .npz file')
    if not 0 <= args.bounds[0] < args.bounds[1] <= 1:
        parser.error('Use increasing horizontal bounds between zero and one')
    cv2.setNumThreads(1)
    cache = collect(args)
    track = select(cache)
    with args.output.open('xb') as file:
        np.savez_compressed(file, **cache, reference=track)
    print(np.count_nonzero(track[:, 2]), 'of', len(track), 'frames')


if __name__ == '__main__':
    main()
