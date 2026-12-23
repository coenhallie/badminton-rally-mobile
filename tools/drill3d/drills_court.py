"""The 28 on-court performances. Positions are court metres (net at y = 0); times are seconds."""
from court import *
import smash as S
from bake import Drill
DRILLS = {}


def drill(did):
    def wrap(f): DRILLS[did] = f; return f
    return wrap


def done(r, T, view, poster, cues=None, **k):
    r.build(T); return Drill(r.p, cues or r.cues, view, poster, court=True, legs=r.legs, gaze=r.gaze, **k)


# corners: where the racket foot plants
FR, FL, RR, RL = (4.72, -1.42), (1.62, -1.40), (4.72, -5.52), (1.72, -5.62)
SR, SL = (4.86, -3.10), (1.12, -3.02)


@drill("base-mark-6-corner-shadow")
def six_corners():
    r = Rally(); r.cue("Straddle the marker", 0, 1); t = .14
    def go(kind, dt, rec, label):
        nonlocal t
        c = t + dt; r.cue(label, t, 2)
        if kind == "FR": r.lunge(c, FR, 36, order="RLR"); r.look(c - .2, (5.2, -.5, 1.4))
        if kind == "FL": r.lunge(c, FL, -34, order="RLR", back=True); r.look(c - .2, (.9, -.5, 1.4))
        if kind == "RR": r.overhead(c, RR); r.look(c - .25, (4.8, -4.6, 3.6))
        if kind == "RL": r.overhead(c, RL, ath=True); r.look(c - .25, (1.5, -4.8, 3.6))
        if kind == "SR": r.side(c, SR, 68); r.look(c - .2, (5.7, -2.6, .9))
        if kind == "SL": r.side(c, SL, -66, back=True); r.look(c - .2, (.3, -2.6, .9))
        e = r.t + rec; r.cue("Land across the marker", e - .12, 3); r.recover(e, "RL" if kind[0] == "S" else "RLRL" if kind[0] == "F" else "LRLR"); t = r.t
    go("FR", 1.0, .80, "Forehand net"); go("RR", 1.25, .72, "Forehand rear"); go("FL", 1.0, .80, "Backhand net"); go("RL", 1.25, .72, "Round the head")
    go("SR", .85, .62, "Forehand side"); go("SL", .85, .62, "Backhand side")
    return done(r, round(t, 2), (-24, 24, 5.2), 1.1, props=[dict(mesh="marker", at=(3.05, -3.38, 0))], shadow=True)


# ---- corner work with shuttles ------------------------------------------------------------------------------------------
def high(x=3.4, apex=4.7): return dict(src=(x, 2.35, .95), inn=dict(apex=apex))
def low_feed(x=3.4, apex=1.95): return dict(src=(x, 1.5, 1.05), inn=dict(apex=apex))
def smash_in(x=3.2, y=4.3, z=2.95, v=52): return dict(src=(x, y, z), inn=dict(speed=v))
CLEAR = lambda x=4.9: dict(dst=(x, 5.95, .03), out=dict(apex=5.4))
FAST_CLEAR = lambda x=1.0: dict(dst=(x, 5.9, .03), out=dict(apex=3.9))
DROP = lambda x=4.6: dict(dst=(x, 1.35, .03), out=dict(speed=19))
SMASH = lambda x=4.9: dict(dst=(x, 3.6, .30), out=dict(speed=52))
SPIN = lambda x=4.8: dict(dst=(x, .42, .03), out=dict(apex=1.68))
KILL = lambda x=5.3: dict(dst=(x, 3.7, .03), out=dict(speed=19))
LIFT = lambda x=4.9: dict(dst=(x, 5.9, .03), out=dict(apex=4.9))
BLOCK = lambda x=4.8: dict(dst=(x, 1.05, .03), out=dict(apex=1.78))


@drill("clear-to-base-multi-shuttle")
def clear_to_base():
    r = Rally(); r.cue("Turn behind it", .10, 1); c = 1.40
    r.overhead(c, RR, shuttle={**high(), **CLEAR()}); r.cue("Clear deep", c - .10, 1); r.cue("Drive forward", c + .34, 2); r.recover(c + 1.22, "LRLR"); r.cue("Split on the marker", c + 1.10, 3)
    r.hold(c + 1.62); a = c + 1.62; c = a + 1.32; r.cue("Round the head", a, 1)
    r.overhead(c, RL, ath=True, kind="drop", shuttle={**high(2.8), **DROP(1.5)}); r.cue("Fast drop", c - .10, 1); r.cue("Drive forward", c + .34, 2); r.recover(c + 1.22, "LRLR"); r.cue("Split on the marker", c + 1.10, 3)
    r.hold(c + 1.62); return done(r, round(c + 1.62, 2), (-30, 20, 5.4), 1.40, props=[dict(mesh="marker", at=(3.05, -3.38, 0))])


@drill("net-to-rear-recovery")
def net_to_rear():
    r = Rally(); r.cue("Lunge to the net", .08, 1); c = 1.08
    r.lunge(c, FR, 36, shuttle={**low_feed(4.0), **SPIN()}); r.cue("Push back", c + .34, 2); r.recover(c + 1.22); r.cue("Past the service line", c + 1.0, 2)
    a = r.t; c2 = a + 1.34; r.cue("Chasse back", a, 3); r.overhead(c2, RR, shuttle={**high(3.8), **CLEAR()}); r.cue("Clear", c2 - .10, 3)
    r.recover(c2 + 1.24, "LRLR"); r.cue("Reset mid-court", c2 + .6, 4); r.hold(c2 + 1.60)
    return done(r, round(c2 + 1.60, 2), (-32, 19, 5.4), 1.10)


@drill("front-back-2-corner-feed")
def front_back():
    r = Rally(base=(3.35, -3.40)); r.cue("Drive to the front", .08, 1); c = 1.02; k = 4.75
    r.lunge(c, (4.72, -1.46), 34, shuttle={**low_feed(4.4, 1.9), **SPIN()}, stay=.32); r.cue("Tight net shot", c - .08, 1); r.cue("Push back", c + .30, 1); r.recover(c + 1.12); r.split(r.t + .26); r.cue("Split-step", r.t - .30, 2)
    a = r.t; c2 = a + 1.30; r.cue("Chasse to the back", a, 3); r.overhead(c2, (4.76, -5.5), kind="drop", shuttle={**high(4.4), **DROP()}); r.cue("Drop straight", c2 - .10, 3)
    r.recover(c2 + 1.20, "LRLR"); r.cue("Reset at base", c2 + .7, 4); r.hold(c2 + 1.50); return done(r, round(c2 + 1.50, 2), (-34, 19, 5.4), 1.04)


@drill("opposite-side-corner-recovery")
def wide_corner():
    r = Rally(); t = .10
    for i, (x, dst) in enumerate(((5.0, BLOCK(4.9)), (5.0, BLOCK(4.7)))):
        c = t + .86; r.cue("Dominant side", t, 1); r.side(c, (4.62 + .12 * i, -3.12), 66, shuttle={**smash_in(3.6, 4.2, 2.6, 30), **dst}); r.recover(c + 1.0, "RL"); r.cue("Square over the centre line", c + .72, 1); t = r.t
    c = t + 1.0; r.cue("Read the wide feed", t, 2); r.side(c, (1.02, -3.02), -66, back=True, kind="lift", shuttle={**smash_in(4.6, 4.0, 2.6, 26), **LIFT(1.4)}); r.cue("High from the wide corner", c - .08, 3)
    r.recover(c + 1.12, "RL"); r.cue("Back to the centre line", c + .72, 3); r.hold(r.t + .3); return done(r, round(r.t, 2), (-18, 20, 5.2), 4.98)


@drill("centre-line-split-reset")
def centre_line():
    r = Rally(first=.6); t = .12
    for i, sd in enumerate((1, -1, -1, 1)):
        c = t + .86; r.cue("Lunge right" if sd > 0 else "Lunge left", t, 2)
        r.side(c, SR if sd > 0 else SL, 68 * sd, back=sd < 0, kind="drive" if i in (0, 2) else "block"); r.look(c - .1, (5.8 if sd > 0 else .2, -2.4, 1.1)); r.recover(c + 1.04, "RL")
        r.cue("Split on the line", c + .86, 3); r.split(r.t + .24); t = r.t + .06; r.hold(t)
    return done(r, round(t, 2), (0, 22, 5.2), .98, shadow=True)


@drill("fatigue-6-corner-shadow")
def fatigue():
    r = Rally(); t = .10
    for kind, dt, rec, label in (("RR", 1.22, .70, "Forehand rear"), ("FL", .94, .74, "Backhand net"), ("SR", .80, .58, "Forehand side"), ("RL", 1.22, .70, "Round the head"), ("FR", .94, .74, "Forehand net"), ("SL", .80, .58, "Backhand side")):
        c = t + dt; r.cue(label, t, 1)
        if kind == "FR": r.lunge(c, FR, 36, reach="kill"); r.look(c - .2, (5.2, -.4, 1.6))
        if kind == "FL": r.lunge(c, FL, -34, back=True, reach="lift"); r.look(c - .2, (.9, -.7, .9))
        if kind == "RR": r.overhead(c, RR, kind="smash"); r.look(c - .25, (4.8, -4.6, 3.6))
        if kind == "RL": r.overhead(c, RL, ath=True); r.look(c - .25, (1.5, -4.8, 3.6))
        if kind == "SR": r.side(c, SR, 68, kind="drive"); r.look(c - .2, (5.7, -2.6, 1.1))
        if kind == "SL": r.side(c, SL, -66, back=True); r.look(c - .2, (.3, -2.6, .9))
        e = r.t + rec; r.cue("Same depth, every time", e - .12, 2); r.recover(e, "RL" if kind[0] == "S" else "RLRL" if kind[0] == "F" else "LRLR"); t = r.t
    return done(r, round(t, 2), (-24, 24, 5.4), 1.32, props=[dict(mesh="marker", at=(3.05, -3.38, 0))], shadow=True)


@drill("cone-touch-base-discipline")
def cone_touch():
    r = Rally(); t = .10
    for kind in ("FR", "RL", "FL", "RR"):
        c = t + (1.0 if kind[0] == "F" else 1.32); r.cue({"FR": "Forehand net", "RL": "Round the head", "FL": "Backhand net", "RR": "Forehand rear"}[kind], t, 1)
        if kind == "FR": r.lunge(c, FR, 36, reach="lift", shuttle={**low_feed(4.0, 1.85), **LIFT()})
        if kind == "FL": r.lunge(c, FL, -34, back=True, reach="lift", shuttle={**low_feed(2.3, 1.85), **LIFT(1.3)})
        if kind == "RR": r.overhead(c, RR, shuttle={**high(), **CLEAR()})
        if kind == "RL": r.overhead(c, RL, ath=True, shuttle={**high(2.8), **CLEAR(1.3)})
        e = r.t + .82; r.recover(e, "RLRL" if kind[0] == "F" else "LRLR"); r.cue("Step over the cone", e - .10, 2); r.cue("Pause, balanced", e + .12, 3); r.hold(e + .62); t = r.t
    return done(r, round(t, 2), (-26, 22, 5.4), 1.02, props=[dict(mesh="marker", at=(3.05, -3.38, 0))])


@drill("drop-and-follow-net-attack")
def drop_follow():
    r = Rally(); r.cue("Get behind it", .08, 1); c = 1.40
    r.overhead(c, (4.60, -5.5), kind="drop", shuttle={**high(), **DROP(4.6)}); r.cue("Sharp drop", c - .10, 1); r.cue("Follow it in", c + .32, 2)
    c2 = c + 1.52; r.lunge(c2, (4.86, -1.24), 14, order="LRLR", reach="kill", m0=.9, stay=.34, shuttle={"src": (4.6, .55, .55), "inn": dict(apex=2.0), **KILL(5.2)}); r.cue("Kill above the tape", c2 - .10, 3)
    r.recover(c2 + 1.30); r.cue("Reset to base", c2 + .5, 4); r.hold(c2 + 1.66); return done(r, round(c2 + 1.66, 2), (-36, 17, 5.2), c2)


@drill("forecourt-lunge-net-kill")
def forecourt():
    r = Rally(base=NET, high=True); r.cue("Racket high", 0, 1); c = .86
    r.lunge(c, (4.30, -1.26), 40, order="LR", reach="net", shuttle={**low_feed(4.0, 1.9), **SPIN(4.7)}, stride=1.0); r.cue("Tumbling net shot", c - .10, 3); r.cue("Heel first", c - .30, 2)
    r.recover(c + 1.02, "RL"); r.cue("Behind the line", c + .7, 4); r.hold(r.t + .16); a = r.t; c = a + .82
    r.lunge(c, (1.80, -1.18), -40, order="LR", back=True, reach="kill", shuttle={**low_feed(2.2, 2.1), **KILL(.9)}, stride=1.0); r.cue("Heel first", c - .30, 2); r.cue("Compact tap", c - .10, 3)
    r.recover(c + 1.02, "RL"); r.cue("Behind the line", c + .7, 4); r.hold(r.t + .24); r.cues.sort(key=lambda k: k[1]); return done(r, round(r.t, 2), (-28, 15, 4.4), .87)


@drill("repeat-burst-multi-shuttle")
def burst():
    r = Rally(); t = .08; r.cue("Split and explode", 0, 1)
    for kind, x in (("FL", 2.3), ("RR", 3.6), ("FR", 4.0), ("RL", 2.8)):
        c = t + (.88 if kind[0] == "F" else 1.16)
        if kind == "FR": r.lunge(c, FR, 36, stay=.26, reach="net", shuttle={**low_feed(x), **SPIN()})
        if kind == "FL": r.lunge(c, FL, -34, back=True, stay=.26, shuttle={**low_feed(x), **SPIN(1.3)})
        if kind == "RR": r.overhead(c, RR, kind="smash", shuttle={**high(x, 4.1), **SMASH(4.6)})
        if kind == "RL": r.overhead(c, RL, ath=True, kind="smash", shuttle={**high(x, 4.1), **SMASH(1.4)})
        r.cue({"FL": "Backhand net", "RR": "Smash", "FR": "Forehand net", "RL": "Round the head"}[kind], c - .12, 1)
        e = r.t + .66; r.recover(e, "RLR" if False else "RLRL" if kind[0] == "F" else "LRLR"); r.cue("Explosive first step", e, 2); t = r.t
    r.cues.pop(); return done(r, round(t, 2), (-26, 22, 5.4), 3.35)


@drill("figure-8-chasse-shadow")
def figure8():
    r = Rally(); t = .08; k = 0
    for kind, label, st in (("FR", "Front forehand", 1), ("RL", "Round the head", 2), ("FL", "Front backhand", 2), ("RR", "Rear forehand", 3)):
        c = t + (1.02 if kind[0] == "F" else 1.34); r.cue(label, t, st)
        if kind == "FR": r.lunge(c, FR, 36); r.look(c - .2, (5.2, -.5, 1.4))
        if kind == "FL": r.lunge(c, FL, -34, back=True); r.look(c - .2, (.9, -.5, 1.4))
        if kind == "RR": r.overhead(c, RR); r.look(c - .25, (4.8, -4.6, 3.6))
        if kind == "RL": r.overhead(c, RL, ath=True); r.look(c - .25, (1.5, -4.8, 3.6))
        e = r.t + .84; r.cue("Through base", e - .14, st); r.recover(e, "RLRL" if kind[0] == "F" else "LRLR"); t = r.t
    return done(r, round(t, 2), (-22, 26, 5.6), 1.04, shadow=True)


@drill("star-4-corner-split-timing")
def star():
    r = Rally(); t = 0
    for kind in ("FL", "RR", "FR", "RL"):
        r.cue("Bounce and split", t, 1); r.split(t + .30); r.split(t + .62); r.cue("Land as it is called", t + .60, 1); a = r.t; c = a + (1.0 if kind[0] == "F" else 1.30)
        r.cue({"FR": "Explode: front right", "FL": "Explode: front left", "RR": "Explode: rear right", "RL": "Explode: rear left"}[kind], a, 2)
        if kind == "FR": r.lunge(c, FR, 36); r.look(c - .2, (5.2, -.5, 1.4))
        if kind == "FL": r.lunge(c, FL, -34, back=True); r.look(c - .2, (.9, -.5, 1.4))
        if kind == "RR": r.overhead(c, RR); r.look(c - .25, (4.8, -4.6, 3.6))
        if kind == "RL": r.overhead(c, RL, ath=True); r.look(c - .25, (1.5, -4.8, 3.6))
        e = r.t + .84; r.recover(e, "RLRL" if kind[0] == "F" else "LRLR"); r.cue("Reset posture", e, 3); r.hold(e + .22); t = r.t
    return done(r, round(t, 2), (-20, 22, 5.4), .60, shadow=True)


@drill("around-the-head-scissor-kick")
def scissor():
    r = Rally(); t = .10
    for i, out in enumerate((dict(kind="clear", shuttle={**high(2.8), **FAST_CLEAR(1.2)}), dict(kind="drop", shuttle={**high(2.8), **DROP(1.3)}))):
        c = t + 1.42; r.cue("Chasse behind it", t, 1); r.overhead(c, (1.66, -5.66), ath=True, **out); r.cue("Load the rear foot", c - .44, 2); r.cue("Scissor and hit", c - .16, 3); r.cue("Land moving forward", c + .14, 4)
        r.recover(c + 1.28, "LRLR"); r.cue("Back to base", c + 1.0, 4); r.hold(r.t + .22); t = r.t
    return done(r, round(t, 2), (-38, 15, 4.8), 1.52)


@drill("jump-smash-and-follow")
def jump_smash():
    air = [(S.OFF, S.DOWN)]; p = Performance(S.T, S.PELVIS, S.CHEST, S.RIGHT, S.LEFT, S.STEP, air=air).leash(); r = Rally(); r.p, r.T, r.legs = p, S.T, []
    feeder, blocker, B = (3.55, 2.30, .95), (4.95, 3.05, .62), S.HIT1 + .40
    C1 = p.sweet(S.HIT1); C2 = p.sweet(S.HIT2)
    for name, a, b, t, dur in (("in", feeder, C1, .34, S.HIT1 - .34), ("out", C1, blocker, S.HIT1, .40), ("in", blocker, C2, B, S.HIT2 - B), ("out", C2, (5.45, 3.30, .03), S.HIT2, .30)):
        path, d = throw(a, b, dur=dur); v = (path[1] - path[0]) * (len(path) - 1) / d; r.legs.append(dict(name=name, t=t, dur=d, path=path, crosses=True, v=float(np.linalg.norm(v))))
    r.gazes(); cues = [("Ready", 0.0, 1), ("Load", 1.52, 1), ("Spring up", 1.93, 1), ("Smash", 2.10, 2), ("Land softly", 2.52, 3), ("Drive forward", 3.05, 3), ("Tap down", 3.72, 3), ("Push back", 4.42, 4)]
    return Drill(p, cues, (-34, 16, 5.0), 2.10, court=True, legs=r.legs, gaze=r.gaze)


@drill("rear-corner-slice-drop-variation")
def slice_drop():
    r = Rally(base=(3.05, -3.75)); t = .10; same = "Same high elbow"
    c = t + 1.32; r.cue(same, t + .55, 1); r.overhead(c, (4.66, -5.55), kind="drop", shuttle={**high(3.6), "dst": (.95, 1.30, .03), "out": dict(speed=19)}); r.cue("Slice across", c - .06, 2); r.recover(c + 1.22, "LRLR"); r.cue("Recover", c + .8, 4)
    r.hold(r.t + .2); t = r.t; c = t + 1.32; r.cue(same, t + .55, 1); r.overhead(c, (1.72, -5.62), ath=True, shuttle={**high(2.6), **FAST_CLEAR(1.1)}); r.cue("Attacking clear", c - .06, 2); r.recover(c + 1.22, "LRLR"); r.cue("Recover", c + .8, 4)
    r.hold(r.t + .2); r.cues.insert(0, ("Turn", 0, 1)); return done(r, round(r.t, 2), (-34, 19, 5.4), 1.42, props=[dict(mesh="target", at=(.95, 1.30, 0)), dict(mesh="target", at=(5.15, 1.30, 0))])


@drill("stick-smash-half-court-pressure")
def stick():
    r = Rally(base=(4.40, -3.95)); t = .08; r.cue("Stay inside", 0, 1)
    for i in range(2):
        c = t + 1.12; r.overhead(c, (4.60, -4.78), kind="smash", order="RL", load=56, shuttle={**high(4.5, 3.9), "dst": (4.5 + .5 * i, 3.5, .35), "out": dict(speed=46)}); r.cue("Elbow high", c - .42, 1); r.cue("Snap down", c - .05, 2); r.cue("Step in", c + .30, 3)
        r.recover(c + .98, "LR"); r.hold(r.t + .16); t = r.t
    return done(r, round(t, 2), (-40, 15, 4.6), 1.20)


# ---- mid-court and defence --------------------------------------------------------------------------------------------------
@drill("low-smash-block-and-lift")
def defence():
    r = Rally(base=(3.05, -3.95), low=True); t = 0; r.cue("Wide and low", 0, 1)
    def one(c, back, kind, out, label, st):
        x, y = r.base; w = -1 if back else 1
        spot = add(r.stance("Right" if w > 0 else "Left")[0], 0, .26 * w, .10); n = "Right" if w > 0 else "Left"
        r.land(n, c - .06, spot, r.stance(n)[1] + 8 * w, swing=.24, hop=.05, kick=16, land=6)
        r.punch(c, back, kind, lean=5, shift=(.17 * w, .06), tw=(14 if not back else -26), dz=-.02, shuttle={**smash_in(3.0 + .4 * w, 4.25, 2.95, 50), **out}); r.cue(label, c - .10, st)
        if kind == "lift": r.cue("Accelerate the forearm", c + .06, 3)
        r.land(n, c + .52, *r.stance(n), swing=.26, hop=.05, kick=16, land=8); r.hold(c + .56); r.cue("Reset low", c + .50, 4)
    one(.72, False, "block", BLOCK(4.7), "Soft block", 2); one(2.02, True, "block", BLOCK(1.7), "Soft block", 2); one(3.32, False, "lift", LIFT(4.8), "Drive it deep", 3)
    r.hold(4.05); return done(r, 4.05, (-26, 13, 4.2), .72)


@drill("flat-drive-channel-exchange")
def drives():
    b = (4.55, -3.05); r = Rally(base=b, high=False); r.z0 = .84; r.cue("Racket up", 0, 1); opp = (4.62, 3.0, 1.52); hits = [(.50, False), (1.42, True), (2.34, False), (3.26, True)]; T = 3.68
    for i, (c, back) in enumerate(hits):
        step_in = i == 2; prev = hits[i - 1][0] - (T if i == 0 else 0); src_t = (prev + c) / 2
        if step_in:
            r.land("Right", c - .05, add(r.stance("Right")[0], 0, 0, .30), r.stance("Right")[1], swing=.24, hop=.05); r.cue("Step in on the high one", c - .28, 3)
        r.punch(c, back, "drive", shift=(0, .16 if step_in else .05), shuttle=dict(src=opp, inn=dict(dur=c - src_t), dst=opp, out=dict(dur=(hits[(i + 1) % 4][0] + (T if i == 3 else 0) - c) / 2)))
        if not step_in: r.cue("Backhand punch" if back else "Forehand punch", c - .12, 2)
        if step_in: r.land("Right", c + .44, *r.stance("Right"), swing=.24, hop=.05)
        r.hold(c + .46)
    r.pel.pop(); r.che.pop(); r.R.pop(); r.L.pop(); r.hold(T); return done(r, T, (-34, 12, 4.4), .50)


@drill("defensive-cross-block-recovery")
def cross_block():
    r = Rally(base=(3.35, -3.90), low=True); r.cue("Backhand-ready guard", 0, 1); c = .92
    r.body(c - .34, 3.33, -3.88, .69, 3, 24, 0); r.punch(c, True, "block", lean=2, shift=(-.17, -.02), dz=-.05, tw=-18, shuttle={**smash_in(3.7, 4.25, 2.95, 52), "dst": (.85, 1.0, .03), "out": dict(apex=1.80)}); r.cue("Drop the hip", c - .24, 2); r.cue("Guide it across", c - .05, 3)
    base = r.base; r.low = False; r.home((2.45, -2.75), -8); r.z0 = .84; r.guard = (HIGH_R, HIGH_L); r.recover(c + 1.05, "LRLR", m0=.2); r.cue("Step in behind it", c + .30, 4); r.hold(r.t + .5); r.cue("Cover the net", c + 1.05, 4)
    r.low = True; r.guard = (LOW_R, LOW_L); r.home(base, 3); r.recover(r.t + 1.05, "RLRL"); r.cue("Back to the guard", r.t - .9, 1); r.hold(r.t + .25); return done(r, round(r.t, 2), (-30, 14, 4.5), .92)


@drill("wide-forehand-dive-save")
def wide_save():
    r = Rally(first=.6); r.cue("Split-step", 0, 1); r.split(.28); t = r.t
    c = t + .92; r.cue("Long, low lunge", t, 1); r.side(c, (5.02, -3.02), 70, kind="save", depth=.60, stride=1.14, stay=.40, shuttle={**smash_in(3.4, 4.0, 2.5, 27), **LIFT(4.9)}); r.cue("Reach and lift", c - .10, 2); r.cue("High and deep", c + .08, 3); r.recover(c + 1.22, "RL"); r.cue("Push off the outside foot", c + .42, 4)
    r.split(r.t + .34); r.cue("Split-step", r.t - .30, 1); t = r.t; c = t + .98; r.cue("Cross and reach", t, 1); r.side(c, (1.0, -2.98), -68, back=True, kind="save", depth=.60, stride=1.14, stay=.40, shuttle={**smash_in(2.8, 4.0, 2.5, 27), **LIFT(1.3)}); r.cue("Reach and lift", c - .10, 2); r.cue("High and deep", c + .08, 3)
    r.recover(c + 1.26, "RL"); r.cue("Push off the outside foot", c + .42, 4); r.hold(r.t + .2); return done(r, round(r.t, 2), (-16, 14, 4.8), 1.32)


@drill("china-jump-sideline-intercept")
def china():
    r = Rally(high=True); r.cue("Active stance", 0, 1); x, y = r.base; r.split(.34); c = 1.02
    r.land("Right", c - .40, (x + .62, y + .06), 34, swing=.24, hop=.05, land=6); r.foot["Right"][-1]["lift"] = c - .19; r.foot["Left"][-1]["lift"] = c - .19
    for k in [(-.40, .16, 0, .72, 22, 12, -3), (-.30, .26, 0, .70, 26, 12, -5), (-.19, .52, .02, .95, 24, 6, -10), (-.08, .84, .05, None, 16, 3, -11), (0, 1.06, .07, None, 8, 4, -10), (.09, 1.31, .09, None, 0, 8, -8), (.17, 1.52, .10, .92, -3, 12, -4), (.30, 1.68, .12, .74, -2, 17, 0), (.44, 1.60, .10, .78, 0, 15, 0)]: r.body(c + k[0], x + k[1], y + k[2], *k[3:])
    r.air.append((c - .19, c + .17))
    for k in [(-.40, 14, 2, 0), (-.22, 24, -4, -4), (-.10, 22, -8, -8), (0, 0, 2, -9), (.08, -18, 14, -2), (.22, -20, 16, 0), (.44, -4, 11, 0)]: r.chest(c + k[0], *k[1:])
    for k in [(-.40, (.62, .20, -.76), (.10, .66, .74), (-.30, .20, .93)), (-.24, (.92, -.08, -.10), (.04, .10, .99), (-.24, -.20, .95)), (-.12, (.94, -.10, .32), (.22, -.62, .75), (-.02, -.92, .40)), (-.05, (.86, .06, .50), (.42, -.44, .79), (.52, -.80, .30)),
              (0, (.76, .24, .60), (.44, .30, .85), (.34, .30, .89)), (.05, (.62, .52, .58), (.10, .84, .53), (-.02, .98, .10)), (.12, (.44, .82, .30), (-.18, .94, .02), (-.36, .80, -.48)), (.28, (.26, .76, -.60), (-.30, .92, -.10), (-.60, .70, .10))]: r.ra(c + k[0], k[1:])
    r.ra(c + .50, HIGH_R)
    for k in [(-.30, (-.74, .30, -.20), (-.30, .60, .70)), (-.10, (-.90, .10, .10), (-.60, .40, .60)), (.04, (-.86, -.10, -.45), (-.30, .70, .20)), (.24, (-.80, -.10, -.58), (-.40, .70, .10)), (.50, *HIGH_L)]: r.la(c + k[0], k[1:])
    r.foot["Right"].append(step(c + .17, (x + 1.90, y + .10), 36, hop=.13, kick=24, land=14)); r.foot["Left"].append(step(c + .36, (x + 1.16, y + .16), -4, hop=.20, kick=46, land=14)); r.t = c + .44
    r.hit(c, 1, src=(4.0, 3.0, 1.5), inn=dict(dur=.62), dst=(4.1, 4.2, .30), out=dict(speed=34)); r.cue("Load both feet", .44, 2); r.cue("Jump sideways", c - .20, 2); r.cue("Hit at the top", c - .04, 3); r.cue("Land on the outer foot", c + .17, 4)
    r.recover(c + 1.30, "RLRL"); r.cue("Rebound across the line", c + .55, 4); r.hold(r.t + .3); return done(r, round(r.t, 2), (-14, 11, 4.6), c)


@drill("backhand-rear-corner-clear")
def backhand_rear():
    r = Rally(); t = .10; c = 1.62; spot, h = (1.50, -5.32), -146; r.cue("Pivot to the corner", .06, 1)
    r.travel(c - .22, (spot[0] + .30, spot[1] + .36, .84, h, 6, 0), "LRLR", {"R": (spot, h - 4, 6), "L": ((2.16, -4.66), -104, 12)}, m0=.15, m1=.4, lean=9, width=.14)
    for k in [(-.08, .20, .26, .87, h, 2, 0), (0, .18, .24, .905, h + 4, -2, -3), (.12, .18, .24, .90, h + 10, -1, -2), (.30, .22, .30, .82, h + 18, 7, 0), (.42, .30, .42, .82, h + 34, 9, 0)]: r.body(c + k[0], spot[0] + k[1], spot[1] + k[2], *k[3:])
    for k in [(-.55, -14, 9, 0), (-.24, -30, 12, 4), (-.10, -22, 5, 0), (0, 4, -5, -5), (.10, 14, -6, -5), (.30, 8, 4, 0), (.50, 2, 9, 0)]: r.chest(c + k[0], *k[1:])
    for k in [(-.62, (.10, .72, -.69), (-.70, .60, .38), (-.50, .34, .80)), (-.34, (.10, .92, -.22), (-.88, .16, -.44), (-.74, .22, .40)), (-.20, (.20, .92, .22), (-.84, .10, -.52), (-.62, .10, -.72)), (-.10, (.34, .78, .56), (-.62, .20, -.02), (-.72, .02, -.68)), (-.045, (.42, .62, .70), (-.10, .24, .92), (-.72, .10, .52)),
              (0, (.46, .50, .76), (.28, .22, .93), (.16, .12, .98)), (.05, (.50, .42, .77), (.46, .16, .87), (.62, .04, .76)), (.13, (.56, .42, .72), (.52, .18, .83), (.72, .04, .66)), (.34, (.54, .44, -.20), (.20, .74, .60), (.10, .40, .88))]: r.ra(c + k[0], k[1:])
    for k in [(-.55, (-.56, .40, -.72), (.24, .90, .30)), (-.20, (-.50, .46, -.73), (.40, .84, .24)), (0, (-.78, .02, -.62), (-.30, .76, .20)), (.20, (-.80, -.10, -.58), (-.40, .74, .16)), (.50, *READY_L)]: r.la(c + k[0], k[1:])
    r.cue("Elbow leads", c - .24, 2); r.cue("Whip upward", c - .05, 3); r.hit(c, -1, src=(2.4, 2.3, .95), inn=dict(apex=4.4), dst=(1.1, 5.7, .03), out=dict(apex=5.0)); r.t = c + .42
    r.recover(c + 1.42, "RLRL"); r.cue("Spin back to base", c + .40, 4); r.hold(r.t + .3); return done(r, round(r.t, 2), (30, 14, 4.8), c)


# ---- rallies and the front court ------------------------------------------------------------------------------------------------
@drill("half-court-consistency-20")
def rally20():
    r = Rally(base=(4.50, -3.45)); c1 = 1.42; c2 = 4.12; T = 5.62; r.cue("Behind the clear", 0, 2)
    r.overhead(c1, (4.62, -5.5)); r.cue("Clear deep", c1 - .08, 2); r.recover(c1 + 1.22, "LRLR"); r.cue("Recover to base", c1 + .7, 3); r.hold(c2 - 1.02)
    r.lunge(c2, (4.66, -1.42), 12, reach="lift"); r.cue("Lift with margin", c2 - .08, 2); r.recover(c2 + 1.16); r.cue("Recover to base", c2 + .7, 3); r.hold(T)
    deep, front = (4.7, 5.6, 2.3), (4.7, 1.55, .75)
    r.hits = [dict(t=c1, side=1, src=front, inn=dict(dur=1.32), dst=deep, out=dict(dur=1.42), soft=False), dict(t=c2, side=1, src=deep, inn=dict(dur=c2 - c1 - 1.42), dst=front, out=dict(apex=2.6), soft=True)]
    # the partner drops the clear and lifts the net shot, so one shuttle keeps the count going
    d = done(r, T, (-34, 20, 5.6), c1); L = d.legs; gap = (c1 - 1.32 + T) - (L[3]["t"] + L[3]["dur"]); d.partner_gap = gap; return d


@drill("tumbling-net-spin-duel")
def net_duel():
    r = Rally(base=(3.05, -2.30), high=True); T = 4.4; r.cue("Racket high", 0, 1); hits = [(.98, (4.24, -1.22), 40, False), (3.18, (1.86, -1.14), -40, True)]; opp = {False: (1.7, .80, 1.12), True: (4.4, .80, 1.12)}
    for i, (c, pl, h, back) in enumerate(hits):
        nxt = hits[(i + 1) % 2][0] + (T if i else 0); half = (nxt - c) / 2
        r.lunge(c, pl, h, order="LR", back=back, stride=.98, depth=.70, shuttle=dict(src=opp[not back], inn=dict(dur=half), dst=opp[back], out=dict(dur=half))); r.cue("Brush under the cork", c - .10, 2); r.cue("One pace back", c + .34, 3); r.recover(c + 1.08, "RL"); r.hold(r.t + .04)
    r.hold(T); return done(r, T, (-24, 13, 4.2), .99)


@drill("cross-net-and-hold-deception")
def hold_flick():
    r = Rally(base=NET, high=True); r.cue("Racket quiet", 0, 1); t = .10
    for back, dst, lab in ((False, (1.25, .55, .03), "Flick across"), (True, (1.35, .42, .03), "Play it straight")):
        c = t + 1.18; h = -40 if back else 40; r.lunge(c - .30, (1.84, -1.18) if back else (4.26, -1.26), h, order="LR", back=back, stride=1.0, stay=.62)
        for (tt, u, f, sh) in [(-.42,) + r.REACH["net"][back][2][1:], (-.06,) + r.REACH["net"][back][2][1:]]: r.R = [k for k in r.R if not (c + tt - .02 < k[0] < c - .02)]; r.ra(c + tt, (u, f, sh))
        k = r.REACH["net"][back]; flick = ((.28, .95, .08), (-.05, .96, .26), (-.30, .92, .26)) if not back else ((.10, .99, .04), (-.02, .97, .20), (.06, .96, .26))
        r.ra(c, k[2][1:]); r.ra(c + .09, flick); r.ra(c + .22, flick); r.ra(c + .42, HIGH_R); r.t = c + .38
        r.hit(c, -1 if back else 1, soft=False, **low_feed(2.2 if back else 4.0, 1.9), dst=dst, out=dict(apex=1.74 if not back else 1.68)); r.cue("Arrive early", c - .62, 1); r.cue("Hold", c - .30, 2); r.cue(lab, c - .02, 3 if not back else 2)
        r.recover(c + 1.16, "RL"); r.cue("Behind the line", c + .9, 4); r.hold(r.t + .2); t = r.t
    return done(r, round(t, 2), (-24, 14, 4.2), 1.28)


def serve_stance(r, box):
    """Racket foot forward, just behind the short service line."""
    x = 3.52 if box > 0 else 2.58; aim_ = -12 if box > 0 else 14
    r.base, r.h0, r.z0, r.l0 = (x, -2.46), aim_, .925, 9
    r.feet = {"Right": ((x + .02, -2.18), aim_ + 6), "Left": ((x - .10, -2.70), aim_ - 38)}


SERVE_R = ((.93, .33, -.09), (-.86, .30, -.12), (-.61, .33, -.71))


@drill("low-flick-serve-third-shot")
def serve():
    r = Rally(); serve_stance(r, 1); r.pel, r.che, r.R, r.L = [], [], [], []; r.foot = {n: [step(0, r.feet[n][0], r.feet[n][1])] for n in SIDES}
    r.body(0, *r.base, r.z0, r.h0, r.l0, 0); r.chest(0, -10, 8, 0); r.ra(0, SERVE_R); grips, T = [], 8.2
    def one(t, box, flick):
        c = t + 1.05; x, y = r.base; r.cue("Same calm routine", t, 1); r.body(c - .30, x, y + .002, r.z0, r.h0, r.l0, 0); r.body(c, x, y + .008, r.z0, r.h0, r.l0, 0); r.body(c + .16, x, y + .05, r.z0 - .02, r.h0, r.l0 + 2, 0)
        r.chest(c, -10, 8, 0); r.ra(c - .36, SERVE_R); r.ra(c - .13, ((.95, .27, -.10), (-.89, .20, -.16), (-.62, .20, -.76))); r.ra(c, ((.91, .38, -.07), (-.82, .36, -.18), (-.60, .40, -.66)))
        if flick: r.ra(c + .06, ((.88, .47, -.02), (-.62, .74, .04), (-.38, .90, -.05))); r.ra(c + .15, ((.80, .60, .03), (-.28, .85, .40), (.02, .75, .66)))
        else: r.ra(c + .10, ((.89, .44, -.05), (-.76, .52, -.04), (-.55, .60, -.55)))
        r.ra(c + .36, HIGH_R); r.la(c + .30, HIGH_L); grips.append((t, c)); r.cue("Flick to the back box" if flick else "Skim the tape", c - .05, 2); r.cue("Racket straight up", c + .20, 3)
        dst = (1.5, 5.6, .03) if box > 0 else (4.6, 5.6, .03); recv = (2.35, 2.35, 1.50) if box > 0 else (3.80, 2.35, 1.50)
        r.hit(c, -1, dst=dst if flick else recv, out=dict(apex=3.7) if flick else dict(apex=1.72)); r.t = c + .2
        r.home((3.05, -3.05), 2); r.z0 = .83; r.recover(c + .74, "LR"); r.cue("Ready for the third shot", c + .62, 3)
        c3 = c + (1.20 if not flick else 1.72); back = box < 0; r.hold(c3 - .32); r.cue("Attack the third shot", c3 - .10, 3)
        r.land("Right", c3 - .04, add(r.stance("Right")[0], 0, .06, .26), 14, swing=.24, hop=.05); r.punch(c3, back, "drive", shift=(.04, .16), shuttle=dict(src=recv if not flick else (2.6, 5.0, 2.55), inn=dict(dur=c3 - c - .50) if not flick else dict(speed=26), dst=(5.3, 4.2, .4) if not back else (.9, 4.2, .4), out=dict(speed=24)))
        serve_stance(r, -box); r.feet = {k: v for k, v in r.feet.items()}; t0 = r.t + .10; r.body(t0, *r.pel[-1][1:]); e = c3 + 1.30
        r.travel(e, (*r.base, r.z0, r.h0, r.l0, 0), "LRLR", {"R": (*r.feet["Right"], 4), "L": (*r.feet["Left"], 4)}, run=.92, m0=.15, m1=.1, lean=6, width=.12, push=True)
        r.chest(e, -10, 8, 0); r.ra(e, SERVE_R); r.cue("Change service box", c3 + .4, 4); return e
    e = one(0, 1, False); e2 = one(e, -1, True); T = round(e2, 2)
    # the free hand holds the feathers just in front of the strings: solve it against the finished racket arm
    r.la(0, ((-.25, .55, -.80), (.30, .92, .05))); r.L.sort(); r.build(T); pts = []
    for t, c in grips:
        S_ = r.p.sweet(c); f = r.p.solve(c)[2]["racket"]["face"]; f = f if f.y > 0 else -f; hold = S_ + f * .055 + V(0, .012, .012); pts.append((t % r.T, c, S_, hold))
        for q in (t + .02, c - .36, c + .03): r.L = [k for k in r.L if abs(k[0] - q) > .05 and not (t < k[0] < c)] + [(q, *arm_to(r.p, q, "Left", hold, (-.55, .1, -.8), out=.035, along=.13))]
    r.L.sort(); legs, gz = r.legs, r.gaze; r.p = Performance(r.T, r.pel, r.che, [tuple(k) for k in r.R], r.L, r.foot, air=r.air).leash(); r.p.settle_grip()
    for h in r.hits: r.p.face_at(h["t"], Vector(h["vo"]).normalized(), h["side"])
    def held(t, D, J):
        for a, c, S_, hold in pts:
            if (t if t >= a else t + r.T) <= c and t >= a - 1e-9: return S_, (hold - S_).normalized() * -1
    return Drill(r.p, r.cues, (118, 9, 3.6), .98, court=True, legs=legs, gaze=gz, shuttle=held, hand={"Left": [(0, "pinch"), (1.09, "relaxed"), (e - .3, "pinch"), (e + 1.09, "relaxed"), (T - .3, "pinch")]})


@drill("serve-receive-rush-and-push")
def receive():
    r = Rally(high=True)
    def stance(box):
        x = 4.15 if box > 0 else 1.95; r.base, r.h0, r.z0, r.l0 = (x, -2.72), (-10 if box > 0 else 8), .80, 17
        r.feet = {"Left": ((x - .13, -2.42), r.h0 - 6), "Right": ((x + .16, -3.02), r.h0 + 38)}
    RECV = ((.34, .74, -.38), (.04, .62, .78), (-.12, .34, .93)); RL_ = ((-.46, .66, -.40), (-.02, .74, .67))
    stance(1); r.pel, r.che, r.R, r.L = [], [], [], []; r.foot = {n: [step(0, *r.feet[n], hold=14 if n == "Right" else 4)] for n in SIDES}
    r.body(0, *r.base, r.z0, r.h0, r.l0, 0); r.chest(0, 6, 8, 0); r.ra(0, RECV); r.la(0, RL_); r.cue("Racket above the tape", 0, 1); c = 1.42; srv = .92
    r.body(srv, *r.base, r.z0 - .03, r.h0, r.l0 + 1, 0); r.chest(srv, 6, 8, 0); r.ra(srv, RECV); r.la(srv, RL_); r.cue("Read it, rush in", srv + .08, 2)
    r.lunge(c, (4.12, -1.42), -4, order="R", reach="kill", stay=.30, depth=.76, stride=1.02, m0=.3, soft=False, shuttle=dict(src=(3.45, 2.2, 1.02), inn=dict(dur=c - srv), dst=(5.35, 4.4, .55), out=dict(speed=20))); r.cue("Push flat to the side", c - .08, 2)
    r.home((3.05, -3.05), 2); r.recover(c + 1.02, "RLRL"); r.cue("Balanced again", c + .7, 3); r.hold(r.t + .18); stance(-1); e = r.t + .95; f = {"R": (*r.feet["Right"], 10, dict(hold=14)), "L": (*r.feet["Left"], 8, dict(hold=4))}
    r.travel(e, (*r.base, r.z0, r.h0, r.l0, 0), "LRLR", f, run=.90, m0=.15, m1=.1, lean=9, width=.13, push=True); r.chest(e, 6, 8, 0); r.ra(e, RECV); r.la(e, RL_); r.cue("Change service court", e - .7, 4); r.cue("Racket above the tape", e, 1)
    s2 = e + .62; r.body(s2 + .16, *r.base, r.z0 - .03, r.h0, r.l0, 0); r.chest(s2 + .1, 6, 8, 0); r.ra(s2 + .1, RECV); r.la(s2 + .1, RL_); r.cue("Flick: chasse back", s2 + .16, 3); c = s2 + 1.30
    r.overhead(c, (2.35, -5.0), kind="clear", order="RLRL", shuttle=dict(src=(2.75, 2.2, 1.02), inn=dict(dur=c - s2), dst=(1.0, 5.6, .03), out=dict(apex=4.0))); r.cue("Clear it", c - .08, 3)
    stance(1); e = c + 1.75; r.travel(e, (*r.base, r.z0, r.h0, r.l0, 0), "LRLRLR", {"R": (*r.feet["Right"], 10, dict(hold=14)), "L": (*r.feet["Left"], 8, dict(hold=4))}, run=.90, m0=.6, m1=.1, lean=10, width=.14, push=True); r.chest(e, 6, 8, 0); r.cue("Back to receive", c + .6, 4)
    r.ra(e - .1, RECV); r.la(e - .1, RL_); return done(r, round(e, 2), (-30, 13, 4.6), 1.42)
