"""A drill = a performance plus its gear, cues and camera. Builds, checks and writes it."""
import bpy, os, sys, json, math, importlib
import numpy as np
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
from rig import *
import hands, check
FPS = 60


class Drill:
    """view = (azimuth, elevation, distance): 0 stands behind the player, 90 on the racket side."""
    def __init__(s, perf, cues, view, poster, court=False, legs=(), hand=None, props=(), cords=(), focus=(0, 0, .8), roams=False, gaze=None, shuttle=None, shadow=False, loose=None):
        s.p, s.T, s.cues, s.view, s.poster, s.court, s.legs, s.props, s.cords = perf, perf.T, cues, view, poster, court, list(legs), list(props), list(cords)
        s.focus, s.roams, s.gaze, s.shuttle, s.shadow, s.loose = focus, roams, gaze, shuttle, shadow, loose or {}
        s.cues = sorted(((a, round(t % s.T, 3), n) for a, t, n in s.cues), key=lambda c: c[1])
        if s.cues[0][1] < .42: s.cues[0] = (s.cues[0][0], 0.0, s.cues[0][2])
        h = hand or {}; s.hand = {"Right": h.get("Right", [(0, "grip" if perf.racket else "relaxed")]), "Left": h.get("Left", [(0, "relaxed")])}

    def solve(s, t):
        g = s.gaze(t % s.T) if callable(s.gaze) else V(*s.gaze) if s.gaze is not None else None; return s.p.solve(t, g)

    def place(s, p, D, J, t):
        at = p.get("at", (0, 0, 0)); q = p.get("rot", Quaternion())
        if "fn" in p: at, q = p["fn"](D, J, t)
        return Vector(at), Quaternion(q)

    def cord(s, c, D, J, t):
        """Points along a band, rope or towel. "fingertips" is a loop round the five tips of the racket hand."""
        if c["fn"] != "fingertips": return [Vector(p) for p in c["fn"](D, J, t)]
        pose_, out = hands.at("Right", s.hand["Right"], t % s.T, s.T), []
        for f in ("Thumb", "Index", "Middle", "Ring", "Pinky"):
            q, at = D["RightHand"], J["RightHand"]; prev = HEAD["RightHand"]
            for k in "123": n = "RightHand" + f + k; at = at + q @ (HEAD[n] - prev); q = q @ pose_[n]; prev = HEAD[n]
            tip = "RightHand" + f + "3"; side = (at - J["RightHand"]).normalized(); out.append(at + q @ ((TAIL[tip] - HEAD[tip]) * .35) + side * .007)
        mid = sum(out, V(0, 0, 0)) / 5; return [p + (p - mid).normalized() * .009 for p in out + out[:1]]

    def shuttles(s, t, D, J):
        out = []
        for L in s.legs:
            for x in (t, t + s.T, t - s.T):
                if L["t"] - 1e-9 <= x < L["t"] + L["dur"]:
                    f = (x - L["t"]) / L["dur"] * (len(L["path"]) - 1); i = min(int(f), len(L["path"]) - 2); a, b = L["path"][i], L["path"][i + 1]
                    out.append((Vector(a + (b - a) * (f - i)), Vector(b - a).normalized(), L["t"]))
        if s.shuttle:
            h = s.shuttle(t % s.T, D, J)
            if h: out.append((h[0], h[1], t))
        return sorted(out, key=lambda k: -k[2])


def modules(): return [importlib.import_module(m) for m in ("drills_court", "drills_floor") if os.path.exists(os.path.join(HERE, m + ".py"))]
def catalogue(): return {k: f for m in modules() for k, f in m.DRILLS.items()}
def build(did): return catalogue()[did]()


M = {n: b.matrix_local.to_quaternion() for n, b in RB.items()}
PARENT = {n: b.parent.name.replace(P, "") if b.parent else None for n, b in RB.items()}
ORDER = [b.name.replace(P, "") for b in arm.data.bones]


def local(d, D, t):
    """Joint rotations relative to the parent, in rest axes (the app's convention: q_world = q_parent * rel)."""
    rel = {n: (D[PARENT[n]].inverted() @ D[n]) if PARENT[n] else D[n] for n in ORDER if n in D}
    for s in SIDES: rel.update(hands.at(s, d.hand[s], t % d.T, d.T))
    return rel


def pose(d, D, J, t):
    pb = arm.pose.bones; rel = local(d, D, t); out = {n: M[n].inverted() @ q @ M[n] for n, q in rel.items()}
    for s in SIDES:
        for c in ("Arm", "ForeArm", "UpLeg", "Leg"):
            q = out[s + c].copy(); q = -q if q.w < 0 else q; out[s + c + "Half"] = Quaternion().slerp(q, .5)
    for n, q in out.items(): pb[P + n].rotation_mode = "QUATERNION"; pb[P + n].rotation_quaternion = q
    pb[P + "Hips"].location = M["Hips"].inverted() @ (J["Hips"] - HEAD["Hips"]); bpy.context.view_layer.update()


if __name__ == "__main__":
    ids = sys.argv[sys.argv.index("--") + 1:] or list(catalogue()); failed = 0
    for did in ids:
        try:
            d = build(did); N = int(round(d.T * FPS)); fr = [d.solve(i / FPS) for i in range(N + 1)]; r, bad = check.report(d.p, fr, d.legs, d.court, d.loose)
            print("OUT", did, "T", d.T, "OK" if not bad else f"BAD {bad}", "| tape", [L.get("tape") for L in d.legs if "tape" in L], "kmh", [round(L["v"] * 3.6) for L in d.legs if "v" in L]); failed += bool(bad)
        except Exception as e:
            import traceback; print("OUT", did, "ERROR", repr(e)); [print("OUT   ", l) for l in traceback.format_exc().splitlines()[-7:]]; failed += 1
    print("OUT failed", failed, "of", len(ids))
