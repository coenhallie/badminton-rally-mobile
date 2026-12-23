"""Badminton on the rig: a rally is a list of splits, strokes and recoveries; this plans the body and the feet.

The body's path is authored; footsteps follow from it (each foot lands where the body will be over it), so any distance
and rhythm walks correctly. Swings are the approved smash's, re-aimed. The shuttle flies to where the strings really are.
"""
import numpy as np
from rig import *
import smash as S

READY_R = ((.30, .28, -.91), (.02, .93, .36), (-.34, .52, .78))
READY_L = ((-.44, .28, -.85), (.10, .90, .42))
HIGH_R = ((.36, .62, -.70), (.02, .74, .67), (-.12, .42, .90))          # forecourt: racket head up in front
HIGH_L = ((-.50, .36, -.79), (.02, .88, .48))
LOW_R = ((.34, .46, -.82), (-.02, .97, .10), (-.42, .80, .42))           # defence: racket out in front of the knees
LOW_L = ((-.58, .30, -.76), (-.06, .95, .20))
BACK_L = ((-.80, -.48, -.30), (-.72, -.24, .10))                         # counterbalance behind the lunge
FEEDER = (3.4, 2.35, 1.0)
MID, NET, REAR = (3.05, -3.40), (3.05, -2.42), (3.05, -4.05)


def add(p, h, r, f, z=None):
    q = V(*p[:2], 0) + right(h) * r + fwd(h) * f; return (q.x, q.y) if z is None else (q.x, q.y, z)


def ease(u, m0=.35, m1=.35):
    return (u ** 3 - 2 * u * u + u) * m0 + (3 * u * u - 2 * u ** 3) + (u ** 3 - u * u) * m1


class Rally:
    ready_z, lean = .82, 13

    def __init__(s, base=MID, heading=3, width=.64, high=False, low=False, first=1.0):
        s.pel, s.che, s.R, s.L, s.air, s.hits, s.cues, s.gz, s.legs = [], [], [], [], [], [], [], [], []
        s.foot = {"Right": [], "Left": []}; s.guard = (HIGH_R, HIGH_L) if high else (LOW_R, LOW_L) if low else (READY_R, READY_L)
        s.low, s.width = low, width; s.home(base, heading); s.t = 0.0
        for n in SIDES:
            at, yaw = s.stance(n); s.foot[n].append(step(0, at, yaw))
        s.body(0, *s.base, s.z0, s.h0, s.l0, 0); s.chest(0, 2, 10, 0); s.arms(0); s.contact_z = {}

    def home(s, base, heading=3):
        s.base, s.h0 = base, heading; s.z0, s.l0 = (.70, 24) if s.low else (s.ready_z, s.lean)

    def stance(s, n):
        o = 1 if n == "Right" else -1; w = s.width * (1.22 if s.low else 1)
        return add(s.base, s.h0, o * w / 2, .06 + o * .035), s.h0 + o * 17

    # ---- raw keys; later writers win over whatever was planned after them
    def _put(s, lst, k):
        while lst and lst[-1][0] > k[0] - .03: lst.pop()
        lst.append(k)

    def body(s, t, x, y, z, h, lean, roll=0): s._put(s.pel, (t, x, y, z, h, lean, roll))
    def chest(s, t, tw, bend, side=0): s._put(s.che, (t, tw, bend, side))
    def ra(s, t, k): s._put(s.R, (t, *k))
    def la(s, t, k): s._put(s.L, (t, *k))
    def arms(s, t): s.ra(t, s.guard[0]); s.la(t, s.guard[1])
    def look(s, t, p): s.gz.append((t, p))
    def cue(s, label, t, step_): s.cues.append((label, round(t, 3), step_))

    def land(s, n, t, at, yaw, swing=.27, hop=.06, kick=26, land=9, **k):
        prev = s.foot[n][-1]; lift = max(prev["t"] + .05, t - swing); prev["lift"] = lift
        s.foot[n].append(step(t, at, yaw, hop=hop, kick=kick, land=land, **k))

    # ---- getting somewhere
    def split(s, t, hop=True):
        """Both feet land together, knees give, ready to push."""
        for n in SIDES:
            at, yaw = s.stance(n)
            if hop: s.land(n, t + (.02 if n == "Left" else 0), at, yaw, swing=.17, hop=.045, kick=16, land=13)
        s.body(t - .09, *s.base, s.z0 + .055, s.h0, s.l0 - 2); s.body(t + .10, *s.base, s.z0 - .055, s.h0, s.l0 + 2); s.chest(t, 2, 10, 0); s.arms(t); s.t = t + .10

    def travel(s, t1, goal, order, feet, run=.89, m0=.35, m1=.6, lean=None, width=.20, first=.17, rhythm=None, push=False, sprint=False):
        """Body to `goal` = (x, y, z, heading, lean, roll) at t1; `order` names the landings; `feet` are the last landings."""
        t0, p0 = s.pel[-1][0], s.pel[-1][1:]; T = t1 - t0; n = len(order)
        def at(t):
            u = min(1, max(0, (t - t0) / T)); e = ease(u, m0, m1); hd = p0[3] + (goal[3] - p0[3]) * smooth(u * 1.25)
            return p0[0] + (goal[0] - p0[0]) * e, p0[1] + (goal[1] - p0[1]) * e, hd
        a = t0 + first; marks = rhythm or [(k + 1) / n for k in range(n)]; lands = [a + (t1 - a) * m for m in marks]
        last = {c: max(i for i, o in enumerate(order) if o == c) for c in set(order)}; gap = (t1 - a) / n
        ln = goal[4] if lean is None else lean
        for i, (c, tl) in enumerate(zip(order, lands)):
            nm = "Right" if c == "R" else "Left"
            if i == last[c]: spot, yaw = feet[c][0], feet[c][1]
            else:
                x, y, h = at(tl + gap * .55); spot = add((x, y), h, width * (1 if c == "R" else -1), .03); yaw = h + (12 if c == "R" else -12)
            far = (V(*spot) - V(*s.foot[nm][-1]["at"])).length
            s.land(nm, tl, spot, yaw, swing=min(.46, tl - t0 - .03) if i == 0 and push else min(.36, max(.17, gap * 1.35)), hop=.14 if sprint else .035 + .045 * min(1, far), kick=60 if sprint else 14 + 26 * min(1, far), land=feet[c][2] if i == last[c] and len(feet[c]) > 2 else 9,
                   **(feet[c][3] if i == last[c] and len(feet[c]) > 3 else {}))
        k = max(2, int(round(T / .12)))
        for i in range(1, k + 1):
            t = t0 + T * i / k; x, y, h = at(t); u = i / k; w = math.sin(math.pi * u)
            near = min(abs(t - q) for q in lands); bob = .018 * math.cos(2 * math.pi * min(1, near / max(.1, gap)))
            z = p0[2] + (goal[2] - p0[2]) * smooth(u); z += (run - z) * w ** .7 - bob * w
            s.body(t, x, y, z, h, p0[4] + (goal[4] - p0[4]) * u + (ln - (p0[4] + goal[4]) / 2) * w, p0[5] + (goal[5] - p0[5]) * u)
        if sprint:                                        # the arms drive against the legs
            f, b = ((.22, .52, -.82), (-.10, .66, .74)), ((.30, -.66, -.69), (.12, .70, .30)); l = lambda k: tuple((-v[0], v[1], v[2]) for v in k)
            for c, tl in list(zip(order, lands))[:-1]: s.ra(tl, b if c == "R" else f); s.la(tl, l(f) if c == "R" else l(b))
        s.t = t1

    def recover(s, t1, order="RLRL", base=None, heading=None, split=True, m0=.25, width=.27, run=.86, step_=None):
        if base: s.home(base, s.h0 if heading is None else heading)
        t0 = s.pel[-1][0]; feet = {n[0]: (*s.stance(n), 12) for n in SIDES}
        n = len(order); r = [(k + 1) / n for k in range(n)]
        if n > 2: r[-2] = 1 - .05 / max(.2, t1 - t0)                       # the last two land almost together: a small split
        elif n == 2: r[0] = .74
        s.travel(t1, (*s.base, s.z0 + .02, s.h0, s.l0, 0), order, feet, run=run, m0=m0, m1=.12, width=width, rhythm=r, lean=8, first=.16, push=True)
        s.body(t1 + .10, *s.base, s.z0 - .05, s.h0, s.l0 + 2, 0); s.chest(t1 - .10, 3, 9, 0); s.arms(t1 - .12); s.t = t1 + .10

    def hold(s, t):
        s.body(t, *s.base, s.z0 - .02, s.h0, s.l0 + 1, 0); s.chest(t, 2, 10, 0); s.arms(t); s.t = t

    # ---- the shuttle
    def hit(s, t, side=1, src=None, inn=None, out=None, dst=None, soft=False, **k):
        s.hits.append(dict(t=t, side=side, src=src, inn=inn or {}, out=out or {}, dst=dst, soft=soft, **k))

    # ---- strokes ---------------------------------------------------------------------------------------------------
    def overhead(s, c, spot, kind="clear", ath=False, jump=False, order="RLRL", shuttle=None, load=70, arrive=None, m0=.15):
        """Turn, chasse behind it, load the rear foot, swap the legs in the air and land moving forward."""
        x, y = spot; k = -1 if ath else 0; load = 58 if ath else load; dx = -.16 if ath else .04
        L0 = add(spot, 0, -.34 if not ath else -.40, .50)
        set_ = c - .40 if arrive is None else arrive
        s.travel(set_, (x - .05, y + .17, .80, load, 7, -6), order, {"R": (spot, load + 10, 6), "L": (L0, load - 26, 12)}, m0=m0, m1=.25, lean=5, width=.24, first=.10, push=True, rhythm=[.30, .50, .90, 1.0] if order == "RLRL" else None)
        s.body(c - .27, x - .02, y + .18, .755, load - 3, 8, -8); s.body(c - .16, x, y + .24, .965, load - 20, 2, -4)
        s.body(c - .06, x + dx * .6, y + .33, None, 22, -5, 2 + 2 * k); s.body(c, x + dx, y + .41, None, 5, 2, 7 - 1 * k)
        s.body(c + .09, x + dx * 1.4, y + .50, None, -9, 11, 5); s.body(c + .15, x + dx * 1.6, y + .56, .925, -14, 15, 2)
        s.body(c + .30, x + dx * 1.8, y + .74, .80, -11, 21, 0); s.body(c + .44, x + dx * 1.8, y + .96, .82, -4, 20, 0)
        s.air.append((c - .16, c + .15))
        for t, *v in [(-.62, 14, 0, -6), (-.40, 18, -3, -10), (-.27, 23, -7, -12), (-.17, 25, -16, -6), (-.08, 13, -14, 5), (0, -4, 1, 16),
                      (.07, -19, 17, 14), (.20, -27, 22, 6), (.36, -20, 19, 2), (.55, -4, 13, 0)]:
            if ath: v = [v[0] * (.8 if v[0] > 0 else 1), v[1] - (4 if t in (-.08, 0) else 0), v[2] + (13 if -.1 < t < .1 else 5 if .1 < t < .3 else 0)]
            s.chest(c + t, *v)
        s.swing(c, kind, ath)
        # the scissor: rear foot swings through, the other lands behind it to brake
        s.foot["Right"][-1]["lift"] = c - .16
        lz, rz = (x - .46 + dx, y + .20), (x - .02 + dx, y + 1.10)
        s.foot["Left"][-1]["lift"] = c - .25
        s.foot["Left"].append(step(c + .15, lz, -34, hop=.17, kick=40, land=26, via=(.04, .16, .06)))
        s.foot["Right"].append(step(c + .32, rz, 2, hop=.13, kick=48, land=6, via=(.10, .02, .16)))
        s.t = c + .44
        if shuttle is not None: s.hit(c, 1, **shuttle)

    def swing(s, c, kind="clear", ath=False, arrive=None):
        off = S.HIT1
        for t, *k in S.RIGHT[3:16]:
            d = t - off
            if d < -.75: continue
            if d > .5: break
            if ath and abs(d) < .06 or ath and -.1 < d < 0:
                k = {-.09: [(.62, .04, .78), (.22, -.90, .36), (.20, -.62, -.76)], -.04: [(.40, .14, .90), (.02, -.46, .89), (.30, -.86, .30)],
                     0.0: [(.20, .20, .96), (-.24, .22, .95), (-.20, .16, .97)], .045: [(.12, .52, .84), (-.30, .78, .55), (-.24, .96, -.02)]}.get(round(d, 3), k)
            if kind == "drop" and d > .02: d = d * 1.25
            k = [tuple(v) for v in k]
            if d == 0 or abs(d) < 1e-6: k = k[:3] if kind == "smash" else [k[0], k[1], (k[2][0], .02 if kind == "clear" else .14, .98)]
            s.ra(c + d, tuple(k[:3]) if d <= .001 else tuple(k))
        for t, *k in S.LEFT[2:11]:
            d = t - off
            if -.75 < d < .5: s.la(c + d, tuple(tuple(v) for v in k))

    def lunge(s, c, plant, h, order="RLR", reach="net", back=False, depth=.66, stride=1.06, stay=.36, twist=0, shuttle=None, soft=True, m0=.3):
        """Racket-side foot plants heel first just before contact; the back foot stays down as the anchor."""
        L = add(plant, h, -.13, -stride); up = .06 if depth < .7 else .08
        low = reach in ("lift", "block", "save")
        s.travel(c - .07, (*add(plant, h, -.04, -.60), depth + .11, h * .85, 12, 0), order,
                 {"R": (plant, h + 3, -19), "L": (L, h - 56, 14, dict(hold=26))}, m0=m0, m1=1.05, run=.86, lean=16, width=.15)
        ln = 24 if low else 15
        s.body(c, *add(plant, h, -.04, -.50), depth + up * .6, h * .85, ln, 0); s.body(c + .13, *add(plant, h, -.04, -.43), depth, h * .85, ln + 2, 0)
        s.body(c + stay - .08, *add(plant, h, -.04, -.50), depth + .02, h * .85, ln - 3, 0)
        s.body(c + stay + .06, *add(plant, h, -.05, -.72), depth + .10, h * .7, 11, 0)
        tw = (-26 if back else -9) + twist; bend = 14 if low else 9
        s.chest(c - .34, tw * -.3, 10, 0); s.chest(c, tw, bend, 0); s.chest(c + .14, tw * 1.05, bend + 1, 0); s.chest(c + stay + .05, tw * .3, 9, 0)
        s.reach(c, reach, back, stay)
        s.la(c - .34, ((-.62, .10, -.77), (-.30, .76, .25))); s.la(c, BACK_L); s.la(c + .18, BACK_L); s.la(c + stay + .08, ((-.66, .06, -.74), (-.26, .80, .28)))
        s.t = c + stay + .06
        if shuttle is not None: s.hit(c, -1 if back else 1, soft=soft and reach not in ("kill", "drive"), **shuttle)

    REACH = {   # (t, upper arm, forearm, shaft): forehand, then backhand
        "net": ([(-.30, (.34, .78, -.40), (.10, .72, .68), (.02, .62, .78)), (-.12, (.32, .92, -.05), (.04, .93, .34), (.34, .82, .42)),
                 (0, (.30, .95, .06), (.02, .97, .22), (.44, .88, .20)), (.12, (.28, .95, .08), (.00, .97, .24), (.38, .89, .26))],
                [(-.30, (.02, .82, -.52), (-.42, .72, .52), (-.40, .52, .74)), (-.12, (.06, .97, -.10), (-.22, .94, .24), (-.22, .88, .40)),
                 (0, (.08, .99, .02), (-.12, .97, .18), (-.10, .97, .22)), (.12, (.10, .99, .04), (-.06, .97, .20), (.02, .96, .26))]),
        "kill": ([(-.24, (.36, .80, -.40), (.10, .56, .82), (-.10, .00, 1.)), (-.09, (.32, .92, .06), (.10, .52, .85), (.00, -.06, 1.)),
                  (0, (.26, .94, .24), (.03, .78, .62), (-.04, .56, .83)), (.07, (.24, .96, .12), (-.01, .92, .38), (-.08, .92, .38)), (.20, (.26, .92, -.20), (0, .90, .43), (-.12, .72, .69))],
                 [(-.24, (.00, .84, -.30), (-.60, .50, .62), (-.46, .02, .88)), (-.09, (.04, .98, .10), (-.42, .60, .68), (-.40, .04, .91)),
                  (0, (.08, .97, .22), (-.20, .82, .53), (-.16, .60, .78)), (.07, (.10, .98, .14), (-.08, .95, .32), (-.02, .93, .36)), (.20, (.12, .95, -.12), (-.10, .92, .36), (-.10, .78, .62))]),
        "lift": ([(-.30, (.40, .60, -.70), (.34, .84, -.20), (.44, .52, .30), (-.2, .8, .3)), (-.13, (.34, .66, -.67), (.30, .86, -.42), (.52, .24, -.82), (-.1, .9, .3)),
                  (0, (.30, .86, -.42), (.06, .97, -.22), (.50, .80, -.34)), (.07, (.26, .95, -.10), (-.04, .93, .36), (.28, .74, .62)), (.19, (.22, .93, .30), (-.24, .62, .74), (-.20, .16, .96))],
                 [(-.30, (.00, .76, -.64), (-.52, .80, -.16), (-.60, .50, .30), (0, -.8, -.3)), (-.13, (.02, .80, -.60), (-.42, .82, -.40), (-.62, .20, -.76), (-.1, -.9, -.3)),
                  (0, (.08, .92, -.38), (-.12, .97, -.20), (-.10, .94, -.34)), (.07, (.14, .98, -.08), (.06, .93, .34), (.16, .78, .60), (-.1, .6, -.75)), (.19, (.26, .93, .24), (.28, .66, .70), (.46, .24, .86), (-.3, .9, -.3))]),
        "block": ([(-.24, (.40, .62, -.68), (.24, .95, .04), (.18, .86, .46)), (0, (.40, .74, -.54), (.26, .96, -.04), (.26, .95, .10)), (.14, (.38, .78, -.50), (.20, .97, .02), (.16, .96, .18))],
                  [(-.24, (.02, .78, -.62), (-.46, .88, .06), (-.50, .72, .46)), (0, (.02, .86, -.50), (-.34, .94, -.02), (-.40, .90, .10)), (.14, (.04, .88, -.46), (-.26, .96, .06), (-.26, .94, .20))]),
        "drive": ([(-.22, (.62, .30, -.72), (.40, .66, .62), (.52, .02, .84)), (-.08, (.62, .42, -.66), (.46, .72, .50), (.80, .02, .58)),
                   (0, (.52, .68, -.52), (.26, .92, .28), (.36, .86, .34)), (.07, (.42, .82, -.40), (.02, .97, .22), (-.18, .94, .28)), (.20, (.36, .60, -.71), (.02, .90, .42), (-.24, .70, .67))],
                  [(-.22, (.02, .62, -.76), (-.66, .54, .50), (-.52, -.06, .84)), (-.08, (.04, .78, -.60), (-.58, .70, .40), (-.80, .04, .58)),
                   (0, (.10, .92, -.38), (-.20, .94, .26), (-.26, .90, .34)), (.07, (.20, .94, -.26), (.02, .97, .24), (.22, .92, .32)), (.20, (.28, .60, -.74), (.00, .92, .38), (-.16, .72, .67))]),
    }
    REACH["save"] = REACH["lift"]; REACH["cross"] = REACH["net"]; REACH["hold"] = REACH["net"]

    def reach(s, c, kind, back, stay=.36):
        for t, *k in s.REACH[kind][1 if back else 0]: s.ra(c + t, tuple(k))
        if stay: s.ra(c + stay + .06, HIGH_R)

    def side(s, c, plant, h, back=False, kind="block", order=None, depth=.68, stay=.34, shuttle=None, m1=.9, stride=1.02):
        """A lateral lunge. On the backhand side the racket foot crosses over; the chest stays with the net."""
        w = 1 if h > 0 else -1; L = add(plant, h, -.10 * w - (.12 if w < 0 else 0), -stride)
        turned = h * (.42 if w > 0 else .74)
        s.travel(c - .07, (*add(plant, h, 0, -.58), depth + .10, turned, 16, 0), order or ("LR" if w > 0 else "LR"),
                 {"R": (plant, h, -16), "L": (L, turned - 26 if w > 0 else h - 34, 12, dict(hold=18))}, m0=.4, m1=m1, run=.80, lean=18, width=.20)
        rl = 9 * w if w > 0 else -4
        s.body(c, *add(plant, h, 0, -.48), depth + .03, turned, 23, rl); s.body(c + .13, *add(plant, h, 0, -.42), depth - .01, turned, 25, rl)
        s.body(c + stay - .07, *add(plant, h, 0, -.50), depth + .02, turned, 20, rl * .5); s.body(c + stay + .06, *add(plant, h, 0, -.74), depth + .10, turned * .7, 14, 0)
        tw = (24 if not back else -24); s.chest(c - .30, tw * .2, 9, 0); s.chest(c, tw, 12, 0); s.chest(c + .15, tw * .9, 12, 0); s.chest(c + stay + .05, 0, 10, 0)
        s.reach(c, kind, back, stay); s.la(c - .28, ((-.70, .10, -.70), (-.40, .72, .30))); s.la(c, BACK_L); s.la(c + .16, BACK_L); s.la(c + stay + .08, ((-.62, .16, -.76), (-.14, .86, .34)))
        s.t = c + stay + .06
        if shuttle is not None: s.hit(c, -1 if back else 1, soft=kind == "block", **shuttle)

    def punch(s, c, back=False, kind="drive", lean=2, shift=(0, 0), shuttle=None, tw=None, dz=0):
        """Struck from the stance: the body only leans into it."""
        x, y = s.base; w = -1 if back else 1; tw = tw if tw is not None else (16 if not back else -20)
        s.body(c - .16, x + shift[0] * .5, y + shift[1] * .5, s.z0 - .02 + dz * .5, s.h0 + 3 * w, s.l0, 2 * w); s.body(c, x + shift[0], y + shift[1], s.z0 - .03 + dz, s.h0 + 1 * w, s.l0 + lean, 3 * w)
        s.body(c + .12, x + shift[0], y + shift[1], s.z0 - .035 + dz, s.h0 - 1 * w, s.l0 + lean, 2 * w)
        s.chest(c - .16, tw * (1.2 if kind == "drive" else .7), 9, 0); s.chest(c, tw * .5, 11, 0); s.chest(c + .10, tw * .1, 12, 0); s.reach(c, kind, back, 0)
        s.la(c - .10, ((-.60, .24, -.76), (-.10, .90, .36))); s.la(c + .08, ((-.70, .04, -.71), (-.20, .84, .36))); s.t = c + .14
        if shuttle is not None: s.hit(c, w, soft=kind == "block", **shuttle)

    # ---- finish ---------------------------------------------------------------------------------------------------------
    def build(s, T, **k):
        """Close the loop: whatever stance the clip ends in must be the one it began with."""
        T = s.T = round(T * 60) / 60
        for n in SIDES:
            f = s.foot[n]
            if len(f) == 1: f[0].update(lift=0, hop=0, kick=0, land=0, still=True); continue
            a, z = f[0], f[-1]; assert (V(*a["at"]) - V(*z["at"])).length < .02 and abs(a["yaw"] - z["yaw"]) < 3, (n, a["at"], z["at"], a["yaw"], z["yaw"])
            z["lift"] = a["lift"] + T; f.pop(0)
        for l in (s.pel, s.che, s.R, s.L):
            while len(l) > 2 and l[-1][0] > T + l[0][0] - .04: l.pop()
        s.p = Performance(T, s.pel, s.che, s.R, s.L, s.foot, air=s.air, **k).leash()
        for h in sorted(s.hits, key=lambda h: h["t"]): s.fly(h)
        s.p.racket and s.p.settle_grip(); s.gazes(); return s

    def fly(s, h):
        c = h["t"]; C = s.p.sweet(c); net = lambda a, b: a[1] * b[1] < 0; vin = None
        vel = lambda p, i: (p[i + 1] - p[i]) * ((len(p) - 1))
        if h["src"]:
            path, d = throw(h["src"], C, **h["inn"])
            if net(h["src"], C) and "dur" not in h["inn"]: path, d = clear_net(h["src"], C, path, d)
            vin = (path[-1] - path[-2]) * (len(path) - 1) / d
            s.legs.append(dict(name="in", t=c - d, dur=d, path=path, crosses=net(h["src"], C)))
        path, d = throw(C, h["dst"], **h["out"])
        if net(C, h["dst"]) and "dur" not in h["out"]: path, d = clear_net(C, h["dst"], path, d)
        vo = (path[1] - path[0]) * (len(path) - 1) / d
        s.legs.append(dict(name="out", t=c, dur=d, path=path, crosses=net(C, h["dst"]), v=float(np.linalg.norm(vo))))
        n = Vector(vo) - (Vector(vin) if vin is not None else V(0, 0, 0)); h["C"], h["vo"] = C, vo
        s.p.face_at(c, n.normalized(), h["side"])
        if h["soft"]:                               # a touch: the strings stay presented before and after
            for k in s.p.rkeys:
                if .02 < abs(k[0] - c) < .15: s.p.face_at(k[0], n.normalized(), h["side"])

    def gazes(s):
        T, n = s.T, int(s.T * 240); out = []; idle = V(3.05, 2.8, 1.3)
        for i in range(n):
            t, g, best = i / 240, None, None
            for L in s.legs:
                for x in (t, t + T, t - T):
                    if L["t"] <= x <= L["t"] + L["dur"] and L["name"] == "in" or L["t"] <= x <= L["t"] + min(L["dur"], .7):
                        if best is None or L["t"] > best: best = L["t"]; j = (x - L["t"]) / L["dur"] * (len(L["path"]) - 1); g = Vector(L["path"][min(int(j), len(L["path"]) - 1)])
            if g is None:
                for a, p in s.gz:
                    if abs(((t - a + T / 2) % T) - T / 2) < .42: g = V(*p)
            out.append(tuple(g or idle))
        a = np.array(out); ker = np.exp(-.5 * (np.arange(-48, 49) / 15) ** 2); ker /= ker.sum()
        s.gaze_arr = np.stack([np.convolve(np.concatenate([a[-48:, i], a[:, i], a[:48, i]]), ker, "valid") for i in range(3)], 1)
        s.gaze = lambda t: Vector(s.gaze_arr[int(round(t * 240)) % n])
