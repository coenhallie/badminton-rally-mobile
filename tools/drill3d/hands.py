"""Finger poses. Curls turn round the knuckle axis; the thumbs that close on something are solved once."""
import json, os
import numpy as np
from rig import *
HERE = os.path.dirname(os.path.abspath(__file__)); CACHE = os.path.join(HERE, "thumb.json"); FISTS = os.path.join(HERE, "fist.json")
F = ("Index", "Middle", "Ring", "Pinky")
CURL = {  # per finger (three joints), then thumb (three), then sideways spread of each finger
    "relaxed": ([(10, 14, 10), (14, 20, 12), (18, 24, 14), (20, 24, 14)], (4, 8, 8), (0, 0, 0, 0)),
    "grip": ([(38, 62, 40), (58, 72, 45), (64, 76, 45), (66, 74, 40)], None, (0, 0, 0, 0)),
    "fist": ([(62, 78, 44), (66, 80, 46), (68, 80, 46), (70, 78, 42)], "closed", (0, 0, 0, 0)),
    "ball": ([(26, 34, 22), (28, 36, 24), (30, 36, 24), (32, 34, 22)], (10, 16, 14), (6, 1, -4, -9)),
    "flat": ([(-6, 2, 2), (-6, 2, 2), (-6, 2, 2), (-6, 2, 2)], (-4, 0, 0), (7, 1, -5, -11)),
    "spread": ([(-14, -2, -2), (-14, -2, -2), (-14, -2, -2), (-14, -2, -2)], (-16, -6, -4), (15, 3, -9, -21)),
    "bunch": ([(46, 40, 20), (46, 40, 20), (46, 40, 20), (46, 38, 20)], (22, 18, 12), (-4, 0, 3, 6)),
    "pinch": ([(40, 46, 20), (48, 56, 30), (56, 64, 38), (60, 66, 38)], (20, 18, 10), (0, 0, 0, 0)),
}


def solve_thumb():
    w, d, l, p = HAND["Right"]
    pts = [HEAD["RightHandThumb1"], HEAD["RightHandThumb2"], HEAD["RightHandThumb3"], TAIL["RightHandThumb3"]]
    goal, rng, best = GRIP_O + GRIP_S * .040 + GRIP_N * .021, np.random.default_rng(3), (9, None)
    cur = np.zeros(8); cur[3:6] = d.cross(p)[:]
    for it in range(30000):
        par = (best[1] if best[1] is not None else cur) + rng.normal(0, .5 if it < 4000 else .06, 8)
        rv = Vector(par[:3]); q1 = Quaternion(rv, rv.length) if rv.length > 1e-6 else Quaternion()
        ax = Vector(par[3:6]).normalized(); qs = [q1, Quaternion(ax, par[6]), Quaternion(ax, par[7])]; acc, p_, cost = Quaternion(), pts[0].copy(), 0
        for i in range(3):
            acc = acc @ qs[i]; p_ = p_ + acc @ (pts[i + 1] - pts[i]); o = p_ - GRIP_O; cost += max(0, .0215 - (o - GRIP_S * o.dot(GRIP_S)).length) * 40
        cost += (p_ - goal).length * 25 + .10 * rv.length ** 2 + .10 * (max(0, abs(par[6]) - .7) + max(0, abs(par[7]) - .8)) + .3 * max(0, -par[6]) + .3 * max(0, -par[7])
        if cost < best[0]: best = (cost, par, qs)
    json.dump([list(q) for q in best[2]], open(CACHE, "w"))


if not os.path.exists(CACHE): solve_thumb()
THUMB = [Quaternion(q) for q in json.load(open(CACHE))]


def solve_fist(side):
    """A thumb round a handle that lies across the palm, its pad on the back of the index finger."""
    w, d, l, p = HAND[side]; axis = d.cross(p); o = palm_point(side); knuckles = {}
    for f, a in zip(("Index", "Middle"), CURL["fist"][0]):
        acc, at, prev, line = Quaternion(), HEAD[f"{side}Hand{f}1"].copy(), None, []
        for k in range(3):
            n = f"{side}Hand{f}{k + 1}"; line.append(at.copy()); acc = acc @ Quaternion(axis, math.radians(a[k])); at = at + acc @ (TAIL[n] - HEAD[n])
        knuckles[f] = line + [at]
    names = [f"{side}HandThumb{k}" for k in "123"]; pts = [HEAD[n] for n in names] + [TAIL[names[2]]]
    pad = (knuckles["Index"][1] + knuckles["Index"][2]) / 2; out = pad - o; out = (out - axis * out.dot(axis)).normalized(); goal = pad.lerp((knuckles["Middle"][1] + knuckles["Middle"][2]) / 2, .25) + out * .016
    def gap(q, a, b): u = max(0, min(1, (q - a).dot(b - a) / (b - a).length_squared)); return (q - a.lerp(b, u)).length
    bones = [(line[i], line[i + 1]) for line in knuckles.values() for i in range(3)]; rng, best = np.random.default_rng(7), (1e9, None); cur = np.zeros(8); cur[3:6] = axis[:]
    for it in range(24000):
        par = (best[1] if best[1] is not None else cur) + rng.normal(0, .5 if it < 4000 else .06, 8); rv = Vector(par[:3]); q1 = Quaternion(rv, rv.length) if rv.length > 1e-6 else Quaternion()
        ax = Vector(par[3:6]).normalized(); qs = [q1, Quaternion(ax, par[6]), Quaternion(ax, par[7])]; acc, at, cost = Quaternion(), pts[0].copy(), 0
        for i in range(3):
            acc = acc @ qs[i]; end = at + acc @ (pts[i + 1] - pts[i])
            for u in (.5, 1):
                q = at.lerp(end, u); r = q - o; cost += max(0, .0255 - (r - axis * r.dot(axis)).length) * 40 + sum(max(0, .0150 - gap(q, *b)) for b in bones) * 60 * (i > 0)
            at = end
        cost += (at - goal).length * 25 + .10 * rv.length ** 2 + .3 * (max(0, abs(par[6]) - .8) + max(0, abs(par[7]) - .9)) + .3 * max(0, -par[6]) + .3 * max(0, -par[7])
        if cost < best[0]: best = (cost, par, qs, (at - goal).length)
    print("OUT thumb on the fist", side, "misses by %.1f mm" % (best[3] * 1000)); return [list(q) for q in best[2]]


if not os.path.exists(FISTS): json.dump({s: solve_fist(s) for s in SIDES}, open(FISTS, "w"))
FIST_THUMB = {s: [Quaternion(q) for q in qs] for s, qs in json.load(open(FISTS)).items()}


def pose(side, name):
    fingers, thumb, fan = CURL[name]; w, d, l, p = HAND[side]; axis = d.cross(p); out = {}
    for f, a, sp in zip(F, fingers, fan):
        for k in range(3):
            q = Quaternion(axis, math.radians(a[k]))
            out[f"{side}Hand{f}{k + 1}"] = q if k else Quaternion(p, math.radians(sp) * (1 if d.cross(l).dot(p) > 0 else -1)) @ q
    if thumb is None and side == "Right":
        for k in range(3): out[f"RightHandThumb{k + 1}"] = THUMB[k]
    elif thumb == "closed":
        for k in range(3): out[f"{side}HandThumb{k + 1}"] = FIST_THUMB[side][k]
    else:
        for k, a in enumerate(thumb or (18, 26, 24)): out[f"{side}HandThumb{k + 1}"] = Quaternion((axis * .55 - d * .8).normalized(), math.radians(a))
    return out


POSES = {(s, n): pose(s, n) for s in SIDES for n in CURL}


def at(side, keys, t, T):
    """keys: [(t, name)]; a hand closes or opens in the 0.12 s before each key."""
    if len(keys) == 1: return POSES[side, keys[0][1]]
    keys = sorted(keys); i = max((i for i, k in enumerate(keys) if k[0] <= t), default=len(keys) - 1)
    a, b = keys[i], keys[(i + 1) % len(keys)]; tb = b[0] if b[0] > t else b[0] + T; u = smooth((t - (tb - .12)) / .12)
    A, B = POSES[side, a[1]], POSES[side, b[1]]
    return A if u <= 0 else {k: A[k].slerp(B[k], u) for k in A}
