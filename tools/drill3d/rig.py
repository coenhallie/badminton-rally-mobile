"""Turns an authored performance into joint rotations, and checks that a body could have done it.

World: X across the court (0..6.1), Y towards the net (net at 0, own baseline at -6.7), Z up. Floor drills use the same
axes around an origin on the mat. Heading 0 looks along +Y and grows towards the racket side.
"""
import bpy, math
import numpy as np
from mathutils import Vector, Matrix, Quaternion

P = "mixamorig:"
G, VT = 9.81, 6.8                  # gravity; a shuttle's terminal speed
SOLE = -0.022
UP = Vector((0, 0, 1))
SWEET, TIP = 0.463, 0.589          # along the shaft from the hand (props.py)
V = lambda *a: Vector(a)
arm = bpy.data.objects["Player"]
RB = {b.name.replace(P, ""): b for b in arm.data.bones}
HEAD = {n: b.head_local.copy() for n, b in RB.items()}
TAIL = {n: b.tail_local.copy() for n, b in RB.items()}
SIDES = ("Left", "Right")


# ------------------------------------------------------------------ curves
def curve(keys, T, periodic=True):
    """Monotone cubic through (t, value) keys. Repeated values hold still; extremes never overshoot."""
    keys = sorted(keys, key=lambda k: k[0]); out = []
    for k in keys:
        if out and k[0] - out[-1][0] < 1e-4: out[-1] = k
        else: out.append(k)
    keys = out
    if len(keys) == 1:
        c = np.atleast_1d(np.array(keys[0][1], float)); return lambda x: c if len(c) > 1 else float(c[0])
    if periodic and keys[-1][0] - keys[0][0] >= T - 1e-4: keys = keys[:-1]
    if len(keys) == 1: return curve(keys, T)
    t = np.array([k[0] for k in keys], float); y = np.array([k[1] for k in keys], float)
    if y.ndim == 1: y = y[:, None]
    if periodic:
        t = np.concatenate([t[-2:] - T, t, t[:2] + T]); y = np.concatenate([y[-2:], y, y[:2]])
    h = np.diff(t); d = np.diff(y, axis=0) / h[:, None]; m = np.zeros_like(y)
    w1, w2 = (2 * h[1:] + h[:-1])[:, None], (h[1:] + 2 * h[:-1])[:, None]
    s = d[:-1] * d[1:] > 0; a = np.where(s, d[:-1], 1.0); b = np.where(s, d[1:], 1.0)
    m[1:-1] = np.where(s, (w1 + w2) / (w1 / a + w2 / b), 0)
    if not periodic: m[0], m[-1] = d[0], d[-1]
    lo, hi = t[0], t[-1]

    def at(x):
        if periodic: x = (x - keys[0][0]) % T + keys[0][0]
        x = min(max(x, lo), hi); i = min(max(int(np.searchsorted(t, x, "right")) - 1, 0), len(h) - 1); u = (x - t[i]) / h[i]
        r = (1 + 2 * u) * (1 - u) ** 2 * y[i] + u * (1 - u) ** 2 * h[i] * m[i] + u * u * (3 - 2 * u) * y[i + 1] + u * u * (u - 1) * h[i] * m[i + 1]
        return r if len(r) > 1 else float(r[0])
    return at


def qcurve(keys, T):
    keys = sorted(keys, key=lambda k: k[0]); q = [Quaternion(k[1]) for k in keys]
    for i in range(1, len(q)):
        if q[i].dot(q[i - 1]) < 0: q[i].negate()
    if len(q) == 1: return lambda x: q[0]
    if q[0].dot(q[-1]) < 0:                      # close the loop on the short side
        ks = [(k[0], tuple(x)) for k, x in zip(keys, q)] + [(T + keys[0][0], tuple(-c for c in q[0]))]
        c = curve(ks, T, periodic=False); t0 = keys[0][0]
        return lambda x: Quaternion(c((x - t0) % T + t0)).normalized()
    c = curve([(k[0], tuple(x)) for k, x in zip(keys, q)], T)
    return lambda x: Quaternion(c(x)).normalized()


def smooth(u): u = min(1, max(0, u)); return u * u * (3 - 2 * u)


# ------------------------------------------------------------------ rotations
def frame(a, b):
    a = a.normalized(); b = (b - a * a.dot(b)).normalized(); return Matrix((a, b, a.cross(b))).transposed()


def turn(ra, rb, a, b):
    """The world rotation that carries the rest directions (ra, rb) onto (a, b)."""
    return (frame(a, b) @ frame(ra, rb).transposed()).to_quaternion()


def rad(yaw): return math.radians(yaw)
def right(yaw): a = rad(yaw); return V(math.cos(a), -math.sin(a), 0)
def fwd(yaw): a = rad(yaw); return V(math.sin(a), math.cos(a), 0)


def body(yaw, lean, roll):
    """Rest faces -Y with its racket side at -X. Lean tips forward (90 = face down, -90 = on the back)."""
    f, s = fwd(yaw), right(yaw)
    return Quaternion(f, -rad(roll)) @ Quaternion(s, -rad(lean)) @ turn(V(-1, 0, 0), V(0, -1, 0), s, f)


BODY0 = body(0, 0, 0).inverted()
FLIP = Quaternion(UP, math.pi)               # rest space <-> chest coordinates (x racket side, y ahead, z up)


def rest_arm(n):
    u = (TAIL[n + "Arm"] - HEAD[n + "Arm"]).normalized(); f = (TAIL[n + "ForeArm"] - HEAD[n + "ForeArm"]).normalized()
    return u, f, u.cross(f).normalized()


REST_ARM = {s: rest_arm(s) for s in SIDES}
ARM_LEN = {s: ((HEAD[s + "ForeArm"] - HEAD[s + "Arm"]).length, (HEAD[s + "Hand"] - HEAD[s + "ForeArm"]).length) for s in SIDES}


def rest_hand(side):
    w = HEAD[side + "Hand"]; mid = HEAD[side + "HandMiddle1"]
    d = (mid - w).normalized(); across = HEAD[side + "HandIndex1"] - HEAD[side + "HandPinky1"]
    across = (across - d * d.dot(across)).normalized(); p = d.cross(across)
    if p.dot(TAIL[side + "HandMiddle3"] - mid) < 0: p = -p       # square to the palm, pointing out of it
    return w, d, across, p


HAND = {s: rest_hand(s) for s in SIDES}
_w, _d, _l, _pn = HAND["Right"]
_diag = math.radians(52)                     # handshake grip: the handle runs diagonally over the palm
GRIP_S = (_d * math.cos(_diag) + _l * math.sin(_diag)).normalized()
GRIP_N = _pn.copy()
GRIP_O = _w + _d * 0.078 + _pn * 0.030 - _l * 0.004
PALM = 1 if HAND["Right"][1].cross(HAND["Right"][2]).dot(HAND["Right"][3]) > 0 else -1
BALL = {s: V(*HEAD[s + "ToeBase"][:2], SOLE) for s in SIDES}


def palm_point(side, out=0.030, along=0.078):
    """A point in the grip, in rest space."""
    w, d, l, p = HAND[side]; return w + d * along + p * out


def fk_key(side, u, f):
    """Upper arm as a rotation in the chest frame plus an elbow angle, so a swing keeps its plane."""
    u, f = Vector(u).normalized(), Vector(f).normalized(); ru, rf, rh = REST_ARM[side]
    ang = max(math.radians(9), u.angle(f)); h = u.cross(f); to = lambda v: V(-v.x, -v.y, v.z)
    return turn(to(ru), to(rh), u, h.normalized()), math.degrees(ang)


# ------------------------------------------------------------------ feet
def ankle_from(side, ball, yaw, pitch, heel=True):
    """Heel up pivots on the ball, toes up pivots on the heel."""
    q = turn(V(-1, 0, 0), V(0, -1, 0), right(yaw), fwd(yaw)); off = HEAD[side + "Foot"] - BALL[side]
    r = Quaternion(right(yaw), -rad(pitch))
    if pitch >= 0 or not heel: return ball + r @ (q @ off), r @ q, q
    heel = V(off.x, off.y + .055, 0)
    return ball + q @ heel + r @ (q @ (off - heel)), r @ q, r @ q


def foot_raw(steps, t, T):
    """Ball position, heading, pitch, whether it bears weight, and how flat the toes lie."""
    n = len(steps)
    for k in range(n):
        a, b = steps[k], steps[(k + 1) % n]; ta, la, tb = a["t"], a["lift"], b["t"]
        while la < ta: la += T
        while tb < la - 1e-9: tb += T
        ha, hb = (h(t) if callable(h) else h for h in (a.get("hold", 0), b.get("hold", 0))); za, zb = a.get("z", 0), b.get("z", 0)
        for x in (t, t + T, t - T):
            if ta - 1e-9 <= x <= la or (n == 1 and a.get("still")):
                if a.get("still"): return V(*a["at"], za), a["yaw"], ha, 1.0, 1.0
                settle = 1 - smooth((x - ta) / .075)
                push = smooth((x - (la - .13)) / .13) if la - ta > .1 else smooth((x - ta) / max(.03, la - ta))
                return V(*a["at"], za), a["yaw"], ha + a["land"] * settle + b["kick"] * .55 * push, 1.0, 1.0
            if la < x <= tb + 1e-9:
                u = min(1.0, (x - la) / (tb - la)); s = u * u * (3 - 2 * u) * .6 + u * .4
                p = V(*a["at"], za).lerp(V(*b["at"], zb), s); bell = math.sin(math.pi * u ** .85) ** 1.15
                p.z += b["hop"] * bell
                if "via" in b: p += V(*b["via"]) * (math.sin(math.pi * u) ** 1.3)
                yaw = a["yaw"] + (b["yaw"] - a["yaw"]) * smooth(u)
                k0, k1 = b["kick"], b["land"] + hb; s0 = ha + k0 * .55
                pitch = s0 + (k0 - s0) * smooth(u / .3) if u < .3 else k0 + (k1 - k0) * smooth((u - .3) / .7)
                return p, yaw, pitch, 0.0, max(1 - smooth(u / .35), smooth((u - .72) / .28)) * .7 + .3
    raise RuntimeError((steps, t))


def step(t, at, yaw, lift=None, hop=.06, kick=26, land=8, **k):
    return dict(t=t, at=at, yaw=yaw, lift=lift, hop=hop, kick=kick, land=land, **k)


def plant(at, yaw, hold=0, z=0):
    return [dict(t=0, lift=0, at=at, yaw=yaw, hold=hold, hop=0, kick=0, land=0, z=z, still=True)]


# ------------------------------------------------------------------ shuttle: gravity plus quadratic drag
FLY = 240


def fly(p, v, dur):
    k = G / VT ** 2; n = max(1, int(math.ceil(dur * FLY))); dt = dur / n
    p, v = np.array(p, float), np.array(v, float); out = [p.copy()]; g = np.array([0, 0, -G])
    acc = lambda v: g - v * (k * math.sqrt(v @ v))
    for _ in range(n):
        m = v + acc(v) * (dt / 2); a = acc(m); p = p + m * dt; v = v + a * dt; out.append(p.copy())
    return np.array(out)


def aim(p, q, dur):
    p, q = np.array(p, float), np.array(q, float); v = (q - p) / dur * 1.35; v[2] += G * dur * .5
    for _ in range(80):
        e = fly(p, v, dur)[-1] - q
        if e @ e < 1e-8: return v
        J = np.zeros((3, 3))
        for i in range(3):
            d = np.zeros(3); d[i] = .02 * max(1, abs(v[i]) * .1); J[:, i] = (fly(p, v + d, dur)[-1] - q - e) / d[i]
        s = np.linalg.solve(J, e); v = v - s * min(1, 20 / max(1e-6, math.sqrt(s @ s)))
    raise RuntimeError(("no such flight", p, q, dur))


def tape(path):
    i = int(np.argmin(np.abs(path[:, 1]))); return float(path[i][2])


def clear_net(p, q, path, dur, least=1.585):
    """A shot that would clip the tape is played a little softer and higher."""
    if tape(path) >= least - .015: return path, dur
    lo, hi = dur, 2.4
    for _ in range(18):
        mid = (lo + hi) / 2; path = fly(p, aim(p, q, mid), mid); lo, hi = (lo, mid) if tape(path) > least else (mid, hi)
    return fly(p, aim(p, q, hi), hi), hi


def throw(p, q, apex=None, speed=None, dur=None):
    """The flight from p to q with the given peak height, launch speed (m/s) or duration."""
    if dur is None:
        lo, hi = .10, 2.6
        for _ in range(16):
            mid = (lo + hi) / 2
            try: v = aim(p, q, mid)
            except (RuntimeError, np.linalg.LinAlgError): lo = mid; continue
            high = fly(p, v, mid)[:, 2].max() > apex if apex is not None else math.sqrt(v @ v) < speed
            lo, hi = (lo, mid) if high else (mid, hi)
        dur = (lo + hi) / 2
    return fly(p, aim(p, q, dur), dur), dur


# ------------------------------------------------------------------ a performance
class Performance:
    """
    pelvis   (t, x, y, z or None in the air, heading, lean, roll)
    chest    (t, twist, bend, side)        added to the pelvis along the spine
    right/left   FK: (t, upper arm, forearm[, racket shaft[, racket face]]) as directions in the chest frame
                 IK: dict(ik=[(t, wrist, elbow pole[, (fingers, palm)])]) in world space; a value may be a function of the pose
    feet     {side: steps} or {side: dict(free=[(t, ankle, toe direction, instep up, knee pole)])}
    air      [(leaves the floor, lands)]
    """
    def __init__(s, T, pelvis, chest, right, left, feet, air=(), gaze=None, local=False, arm_frame="yaw", racket=True,
                 knee=None, clav=1.0, breath=0.0):
        s.T, s.feet, s.air, s.gaze, s.local, s.arm_frame, s.racket, s.clav = T, feet, sorted(air), gaze, local, arm_frame, racket, clav
        s.knee = knee or {}; s.breath = breath
        pel = sorted(pelvis, key=lambda k: k[0]); s.windows = []
        solid = curve([(k[0], k[3]) for k in pel if k[3] is not None], T)
        for a, b in s.air: s.windows.append((a, b, solid(a), solid(b)))
        fill = [(k[0], k[1], k[2], k[3] if k[3] is not None else s.fall(k[0]), *k[4:]) for k in pel]
        s.pel = curve([(k[0], k[1:]) for k in fill], T); s.che = curve([(k[0], k[1:]) for k in chest], T)
        s.arms = {"Right": s._arm("Right", right), "Left": s._arm("Left", left)}; s.fix = None

    def leash(s, rounds=7, rate=60):
        """The hips never outrun a foot: where a leg would over-stretch, the body is held back, smoothly."""
        n = int(round(s.T * rate)); s.fix = np.zeros((n, 2)); k = np.exp(-.5 * (np.arange(-12, 13) / 4.0) ** 2); k /= k.sum()
        for _ in range(rounds):
            need = np.zeros((n, 2))
            for i in range(n):
                info = s.solve(i / rate)[2]; v = [info[x]["pull"] for x in SIDES if info[x]["pull"]]
                if v: need[i] = np.sum(v, 0)
            if np.abs(need).max() < .004: break
            pad = np.concatenate([need[-12:], need, need[:12]]); s.fix += 1.5 * np.stack([np.convolve(pad[:, j], k, "valid") for j in (0, 1)], 1)
        return s

    def fall(s, t):
        for a, b, za, zb in s.windows:
            for x in (t, t + s.T, t - s.T):
                if a <= x <= b: return za + ((zb - za) / (b - a) + G * (b - a) / 2) * (x - a) - G * (x - a) ** 2 / 2
        return None

    def _arm(s, side, keys):
        if isinstance(keys, dict): return dict(ik=keys["ik"], cache={})
        k = [(x[0], *fk_key(side, x[1], x[2])) for x in keys]
        out = dict(rot=qcurve([(a, b) for a, b, _ in k], s.T), flex=curve([(a, c) for a, _, c in k], s.T))
        if side == "Right" and s.racket:
            s.rkeys = [list(x) for x in keys]; s._racket()
        return out

    def _racket(s):
        """Without an authored face the palm plane holds both forearm and shaft: the wrist stays neutral."""
        q = []
        for k in s.rkeys:
            n = Vector(k[4]) if len(k) > 4 and k[4] else Vector(k[2]).cross(Vector(k[3])) * PALM
            q.append((k[0], frame(Vector(k[3]), n).to_quaternion()))
        s.rac = qcurve(q, s.T)

    def settle_grip(s, most=100):
        """Where the neutral wrist would wring the forearm, choose handle rolls that keep it inside its range, as one path."""
        hot = [i / 120 for i in range(int(s.T * 120)) if abs(s.solve(i / 120)[2]["RightTwist"]) > most]
        if not hot: return
        ks, n = s.rkeys, len(s.rkeys); near = set()
        for h in hot:
            j = max((i for i, k in enumerate(ks) if k[0] <= h), default=n - 1); near |= {(j + d) % n for d in (-1, 0, 1, 2)}
        cand = []                                    # per key: [(roll normal, twist, cost)]
        for i, k in enumerate(ks):
            sh = Vector(k[3]).normalized(); fixed = len(k) > 4 and k[4]
            while len(k) < 5: k.append(None)
            keep = k[4]; opts = [keep] if fixed or i not in near else [None] + [tuple(Quaternion(sh, math.radians(12 * j)) @ sh.orthogonal()) for j in range(30)]; row = []
            for o in opts:
                k[4] = o; s._racket(); I = s.solve(k[0])[2]; row.append((o, I["RightTwist"], 0 if len(opts) == 1 else (I["RightTwist"] / 62) ** 2 + (I["RightWrist"] / 42) ** 2 + (0 if o is None else .25)))
            k[4] = keep; cand.append(row)
        s._racket(); cost = [[c[2] for c in cand[0]]]; back = []
        for i in range(1, n):
            row, bk = [], []
            for o in cand[i]:
                q = [cost[-1][j] + ((o[1] - p[1]) / 55) ** 2 for j, p in enumerate(cand[i - 1])]; j = int(np.argmin(q)); row.append(q[j] + o[2]); bk.append(j)
            cost.append(row); back.append(bk)
        j = int(np.argmin(cost[-1])); pick = [j]
        for bk in reversed(back): j = bk[j]; pick.append(j)
        for k, row, j in zip(ks, cand, reversed(pick)): k[4] = row[j][0]
        s._racket()

    def face_at(s, t, n, side, most=90):
        """Turn the strings square to the push the shuttle needs. side: 1 forehand, -1 backhand."""
        k = min(s.rkeys, key=lambda k: min(abs(k[0] - t), abs(k[0] - t - s.T), abs(k[0] - t + s.T)))
        x = s.pel(t); cy = x[3] + s.che(t)[0]
        loc = V(right(cy).dot(n), fwd(cy).dot(n), n.z) * side; sh = Vector(k[3]).normalized()
        loc = (loc - sh * sh.dot(loc)).normalized()
        while len(k) < 5: k.append(None)
        best = (9e9, None)
        for g in range(-40, 41, 8):                        # strings need not be dead square; take the easiest hold within 40 degrees
            m = Quaternion(sh, rad(g)) @ loc; k[4] = tuple(m); s._racket(); I = s.solve(k[0])[2]
            cost = (g / 26) ** 2 + (max(0, abs(I["RightTwist"]) - most) / 9) ** 2 + (max(0, I["RightWrist"] - 55) / 9) ** 2
            if cost < best[0]: best = (cost, tuple(m))
        k[4] = best[1]; s._racket()

    # ---- one instant
    def solve(s, t, gaze=None):
        T = s.T; x, y, z, yaw, lean, roll = s.pel(t); tw, bend, side = s.che(t); bend += s.breath * math.sin(2 * math.pi * t * max(1, round(T / 3.4)) / T)
        f = s.fall(t); z = z if f is None else f
        if s.fix is not None:
            u = (t % T) * len(s.fix) / T; i = int(u) % len(s.fix); a, b = s.fix[i], s.fix[(i + 1) % len(s.fix)]; x, y = x + a[0] + (b[0] - a[0]) * (u - int(u)), y + a[1] + (b[1] - a[1]) * (u - int(u))
        D, J, info = {}, {}, {}
        D["Hips"] = body(yaw, lean, roll); J["Hips"] = V(x, y, z)

        def put(n, parent, q): J[n] = J[parent] + D[parent] @ (HEAD[n] - HEAD[parent]); D[n] = q
        chain = ("Hips", "Spine", "Spine1", "Spine2")
        for i in (1, 2, 3):
            w = (.25, .62, 1.0)[i - 1]
            q = D["Hips"] @ BODY0 @ body(tw * w, bend * w, side * w) if s.local else body(yaw + tw * w, lean + bend * w, roll + side * w)
            put(chain[i], chain[i - 1], q)
        cy = yaw + tw
        chestq = D["Spine2"] @ FLIP if s.arm_frame == "chest" else turn(V(1, 0, 0), V(0, 1, 0), right(cy), fwd(cy))
        info["chest"] = chestq; info["yaw"] = yaw
        # ---- legs
        for n in SIDES:
            put(n + "UpLeg", "Hips", D["Hips"]); hip = J[n + "UpLeg"]; spec = s.feet[n]
            a_, b_ = (HEAD[n + "Leg"] - HEAD[n + "UpLeg"]).length, (HEAD[n + "Foot"] - HEAD[n + "Leg"]).length
            reach = (a_ + b_) * .996; out = -1 if n == "Left" else 1; ball, load, pitch = None, 0, 0
            if isinstance(spec, dict):
                k = [(q[0], tuple(c for v in (q[1:5]) for c in (v(D, J) if callable(v) else v))) for q in spec["free"]]
                c = curve(k, T)(t); ank = V(*c[0:3]); up = V(*c[6:9]).normalized(); toe = V(*c[3:6]); pole = V(*c[9:12])
                fq = tq = turn(V(0, -1, 0), V(0, 0, 1), toe.normalized(), up)
                bend_ = spec.get("toes", 0)
                if bend_: tq = Quaternion(toe.cross(up).normalized(), rad(bend_)) @ fq
                flat = 1
            else:
                ball, fy, pitch, load, flat = foot_raw(spec, t % T, T); edge = spec[0].get("edge", False); ank, fq, tq = ankle_from(n, ball, fy, pitch, not edge)
                while (ank - hip).length > reach and pitch < 78:  # the heel peels off before the leg over-stretches
                    pitch += 1; ank, fq, tq = ankle_from(n, ball, fy, pitch, not edge)
                pole = fwd(fy) * .62 + fwd(yaw) * .38 + right(yaw) * (.16 * out) + UP * .12
                if n in s.knee: pole = Vector(s.knee[n](t) if callable(s.knee[n]) else s.knee[n])
            dist = max(.18, min(reach, (ank - hip).length)); dirn = (ank - hip).normalized(); short = (ank - hip).length - dist
            pole = (pole - dirn * dirn.dot(pole)).normalized()
            ca = max(-1, min(1, (a_ * a_ + dist * dist - b_ * b_) / (2 * a_ * dist)))
            knee = hip + dirn * (a_ * ca) + pole * (a_ * math.sin(math.acos(ca))); foot = hip + dirn * dist
            D[n + "UpLeg"] = turn(HEAD[n + "Leg"] - HEAD[n + "UpLeg"], V(0, -1, 0), knee - hip, pole)
            put(n + "Leg", n + "UpLeg", turn(HEAD[n + "Foot"] - HEAD[n + "Leg"], V(0, -1, 0), foot - knee, pole))
            put(n + "Foot", n + "Leg", fq); put(n + "ToeBase", n + "Foot", fq.slerp(tq, flat))
            pull = None
            if short > .004:
                r_ = ank - hip; flat_ = math.hypot(r_.x, r_.y); keep = math.sqrt(max(0, reach * reach - r_.z * r_.z)); g = max(0, flat_ - keep) / max(1e-6, flat_); pull = (r_.x * g, r_.y * g)
            info[n] = dict(pull=pull, ball=ball, pitch=pitch, load=load, short=max(0, short), knee=math.degrees((knee - hip).angle(foot - knee)))
        # ---- head
        neck0 = D["Spine2"]; J["Neck"] = J["Spine2"] + D["Spine2"] @ (HEAD["Neck"] - HEAD["Spine2"])
        if gaze is not None:
            look = (gaze - (J["Neck"] + neck0 @ V(0, 0, .16))).normalized(); l = (neck0 @ FLIP).inverted() @ look
            ya = math.degrees(math.atan2(l.x, l.y)); pi_ = math.degrees(math.asin(max(-1, min(1, l.z))))
            ya = max(-74, min(74, ya)); pi_ = max(-52, min(58, pi_))
            full = neck0 @ BODY0 @ body(ya, -pi_, 0)
            put("Neck", "Spine2", neck0.slerp(full, .38)); put("Head", "Neck", neck0.slerp(full, .96))
        else:
            put("Neck", "Spine2", neck0); put("Head", "Neck", neck0)
        # ---- arms: the free arm may follow the racket arm, or the other way round
        for n in SIDES:
            A = s.arms[n]; ru, rf, rh = REST_ARM[n]; handq = None; J[n + "Shoulder"] = J["Spine2"] + D["Spine2"] @ (HEAD[n + "Shoulder"] - HEAD["Spine2"])

            def clavicle(U):
                now = D["Spine2"] @ ru; share = now.rotation_difference(U @ ru); lift = max(0, (chestq.inverted() @ (U @ ru)).z)
                put(n + "Shoulder", "Spine2", Quaternion().slerp(share, (.16 + .14 * lift) * s.clav) @ D["Spine2"])
                J[n + "Arm"] = J[n + "Shoulder"] + D[n + "Shoulder"] @ (HEAD[n + "Arm"] - HEAD[n + "Shoulder"])
            if "ik" in A:
                val = lambda v: tuple(v(D, J)) if callable(v) else tuple(v)
                c = curve([(k[0], val(k[1]) + val(k[2])) for k in A["ik"]], T)(t); W, pole = V(*c[:3]), V(*c[3:6])
                if any(len(k) > 3 for k in A["ik"]):
                    ks = []
                    for k in A["ik"]:
                        if len(k) > 3:
                            fd, pn = (Vector(val(v)) for v in (k[3](D, J) if callable(k[3]) else k[3])); ks.append((k[0], tuple(turn(HAND[n][1], HAND[n][3], fd, pn))))
                    handq = qcurve(ks, T)(t)
                a_, b_ = ARM_LEN[n]; J[n + "Arm"] = J["Spine2"] + D["Spine2"] @ (HEAD[n + "Arm"] - HEAD["Spine2"])
                for _ in range(3):
                    S = J[n + "Arm"]; r = W - S; dist = max(.12, min((a_ + b_) * .998, r.length)); d = r.normalized()
                    q = (pole - d * d.dot(pole)).normalized(); ca = max(-1, min(1, (a_ * a_ + dist * dist - b_ * b_) / (2 * a_ * dist)))
                    el = S + d * (a_ * ca) + q * (a_ * math.sin(math.acos(ca))); u, f_ = (el - S).normalized(), (S + d * dist - el).normalized()
                    U = turn(ru, rh, u, -(u.cross(q))); clavicle(U)
                info[n + "Reach"] = max(0, r.length - dist); ang = u.angle(f_)
            else:
                U = chestq @ A["rot"](t) @ FLIP; ang = rad(A["flex"](t)); clavicle(U)
            put(n + "Arm", n + "Shoulder", U); F = U @ Quaternion(rh, ang - ru.angle(rf)); put(n + "ForeArm", n + "Arm", F)
            if n == "Right" and s.racket and "ik" not in A:
                H = ((chestq @ s.rac(t)).to_matrix() @ frame(GRIP_S, GRIP_N).transposed()).to_quaternion()
            elif handq is not None: H = handq
            else: H = F @ Quaternion(rf, math.radians(18 if n == "Left" else -18)) @ Quaternion(rh, math.radians(10))
            put(n + "Hand", n + "ForeArm", H)
            rel = F.inverted() @ H; tq_ = 2 * math.atan2(Vector((rel.x, rel.y, rel.z)).dot(rf), rel.w)   # share the twist down the forearm
            tq_ = (tq_ + math.pi) % (2 * math.pi) - math.pi
            D[n + "ForeArm"] = F @ Quaternion(rf, tq_ * .18); put(n + "ForeArmTwist", n + "ForeArm", F @ Quaternion(rf, tq_ * .72))
            info[n + "Wrist"] = math.degrees((F @ rf).angle(H @ HAND[n][1])); info[n + "Twist"] = math.degrees(tq_)
        if s.racket:
            hand = J["RightHand"] + D["RightHand"] @ (GRIP_O - HEAD["RightHand"]); shaft = D["RightHand"] @ GRIP_S; face = D["RightHand"] @ GRIP_N
            info["racket"] = dict(hand=hand, shaft=shaft, face=face, sweet=hand + shaft * SWEET, tip=hand + shaft * TIP)
        return D, J, info

    def sweet(s, t): return s.solve(t)[2]["racket"]["sweet"]


def arm_to(perf, t, side, point, pole=(0, 0, -1), out=.030, along=.078, gaze=None):
    """The (upper arm, forearm) key, in chest coordinates, that brings the palm to a world point."""
    u, f = Vector((0, .3, -1)), Vector((0, 1, 0)); saved = perf.arms[side]; a_, b_ = ARM_LEN[side]
    for _ in range(6):
        q, ang = fk_key(side, u, f); perf.arms[side] = dict(rot=lambda x, q=q: q, flex=lambda x, a=ang: a); D, J, info = perf.solve(t, gaze)
        W = Vector(point) - (grip_at(D, J, side, out, along) - J[side + "Hand"]); Sh = J[side + "Arm"]; r = W - Sh; dist = max(.1, min((a_ + b_) * .995, r.length)); d = r.normalized()
        p_ = info["chest"] @ Vector(pole); p_ = (p_ - d * d.dot(p_)).normalized(); ca = max(-1, min(1, (a_ * a_ + dist * dist - b_ * b_) / (2 * a_ * dist)))
        el = Sh + d * (a_ * ca) + p_ * (a_ * math.sin(math.acos(ca))); inv = info["chest"].inverted(); u, f = inv @ (el - Sh), inv @ (Sh + d * dist - el)
    perf.arms[side] = saved; return tuple(u.normalized()), tuple(f.normalized())


def grip_at(D, J, side, out=.030, along=.078):
    return J[side + "Hand"] + D[side + "Hand"] @ (palm_point(side, out, along) - HEAD[side + "Hand"])


def wrist_for(side, grip, fingers, palm, out=.030, along=.078):
    """Where the wrist must be for a hand of this orientation to hold `grip`."""
    q = turn(HAND[side][1], HAND[side][3], Vector(fingers), Vector(palm))
    return Vector(grip) - q @ (palm_point(side, out, along) - HAND[side][0])
