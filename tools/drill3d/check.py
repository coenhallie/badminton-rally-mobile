"""What a coach, or a physicist, would notice. Every number is worst case over the clip."""
import math
import numpy as np
from rig import *

FPS = 60
LIMIT = dict(leg=.03, arm=.02, slip=.034, hand_slip=.02, wrist=77, twist=122, floor=-.025, loop=.006, pop=95, head=.115, net=0.0)


def seg(p, a, b):
    d = b - a; u = max(0, min(1, (p - a).dot(d) / max(1e-9, d.dot(d)))); return (p - a - d * u).length


def report(perf, frames, legs=(), court=True, loose=None):
    N = len(frames) - 1; r = {}
    r["leg"], w0 = max((f[2][s]["short"], (s, round(i / FPS, 2))) for i, f in enumerate(frames) for s in SIDES)
    r["arm"], wa = max((f[2].get(s + "Reach", 0), (s, round(i / FPS, 2))) for i, f in enumerate(frames) for s in SIDES)
    r["slip"], w1 = max([((frames[i][1][s + "ToeBase"] - frames[i + 1][1][s + "ToeBase"]).length, (s, round(i / FPS, 2))) for s in SIDES for i in range(N)
                         if frames[i][2][s]["load"] and frames[i + 1][2][s]["load"]] or [(0, 0)])
    r["wrist"], w = max((f[2][s + "Wrist"], (s, i / FPS)) for i, f in enumerate(frames) for s in SIDES)
    r["twist"], w2 = max((abs(f[2][s + "Twist"]), (s, i / FPS)) for i, f in enumerate(frames) for s in SIDES)
    lowest = [(min(p.z for n, p in f[1].items()), i / FPS, min(f[1], key=lambda n: f[1][n].z)) for i, f in enumerate(frames)]
    r["floor"], *w3 = min(lowest)
    r["loop"] = max((frames[0][1][k] - frames[N][1][k]).length for k in ("Hips", "Head", "LeftHand", "RightHand", "LeftFoot", "RightFoot"))
    where = dict(arm=wa, leg=w0, slip=w1, wrist=w, twist=w2, floor=w3)
    pops = []
    for k in ("Hips", "Spine2", "Head", "LeftArm", "LeftForeArm", "RightArm", "RightForeArm", "LeftUpLeg", "RightUpLeg", "LeftLeg", "RightLeg", "LeftHand"):
        w_ = [2 * math.acos(min(1, abs(frames[i][0][k].dot(frames[i + 1][0][k])))) * FPS for i in range(N)]
        pops += [(abs(w_[(i + 1) % N] - w_[i]) * (1 if k in ("Hips", "Spine2", "Head") else .22), k, round((i + 1) / FPS, 2)) for i in range(N)]
    r["pop"], *where["pop"] = max(pops)
    if perf.racket:
        near, net = (9, 0), (0, 0)
        for i, (D, J, info) in enumerate(frames):
            k = info["racket"]; a = k["hand"] + k["shaft"] * .30; b = k["tip"]; skull = J["Head"] + D["Head"] @ V(0, -.01, .10)
            near = min(near, (seg(skull, a, b) - .0, i / FPS))
            if court and k["tip"].z < 1.52: net = max(net, (k["tip"].y, i / FPS))
            r["floor"], where["floor"] = min((r["floor"], where["floor"]), (k["tip"].z - .02, [i / FPS, "racket"]))
        r["head"], where["head"] = near; r["net"], where["net"] = net
    lim = {**LIMIT, **(loose or {})}
    bad = {k: (round(v, 3), where.get(k)) for k, v in r.items() if (v < lim[k] if k in ("floor", "head") else v > lim[k])}
    for L in legs:
        if not L.get("crosses"): continue
        P_ = L["path"]; i = int(np.argmin(np.abs(P_[:, 1])))
        L["tape"] = round(float(P_[i][2]), 2)
        if P_[i][2] < 1.545: bad["tape@%.2f" % L["t"]] = L["tape"]
    return {k: round(float(v), 3) for k, v in r.items()}, bad
