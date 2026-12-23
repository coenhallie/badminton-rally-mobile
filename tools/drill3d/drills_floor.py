"""The 33 off-court performances. Origin on the mat; heading 0 looks along +Y. Times are seconds, in real tempo."""
from rig import *
from bake import Drill
import gear
from gear import held, yawq, VIOLET, LIME, INK, WHITE
DRILLS = {}


def drill(did):
    def wrap(f): DRILLS[did] = f; return f
    return wrap


L_ = lambda k: tuple((-v[0], v[1], v[2]) for v in k)                     # the same arm on the other side
SIDE = ((.16, .02, -.98), (.06, .20, -.97))                             # hanging
GUARD = ((.34, .20, -.92), (-.16, .88, .44))
FEET = lambda w=.26, y=.10, out=9, hold=0: {"Right": plant((w / 2, y), out, hold), "Left": plant((-w / 2, y), -out, hold)}


def both(keys): return [(k[0], *k[1]) for k in keys], [(k[0], *L_(k[1])) for k in keys]


def go(T, pel, che, right, left, feet, cues, view, poster, focus=(0, 0, .8), hand=None, props=(), cords=(), gaze=None, roams=False, air=(), shuttle=None, loose=None, **k):
    p = Performance(round(T * 60) / 60, pel, che, right, left, feet, air=air, racket=False, breath=k.pop("breath", .5), **k)
    return Drill(p, cues, view, poster, focus=focus, hand=hand, props=props, cords=cords, gaze=gaze, roams=roams, shuttle=shuttle, loose=loose)


FIST = {"Right": [(0, "fist")], "Left": [(0, "fist")]}
def bells(*sides): return [dict(mesh="dumbbell", fn=lambda D, J, t, s=s: held(s, D, J)) for s in sides]
def spot(side, rx, ry, rz): return lambda D, J: J["Spine2"] + D["Spine2"] @ (V(-rx if side == "Right" else rx, -ry, rz))   # chest space: out, ahead, up


# ---- the straight-line supports ----------------------------------------------------------------------------------------
def line(a, foot=(0, -1.36), sag=0, z0=.165, bend=0):
    """Pelvis key of a rigid body from the toes at angle a (degrees above the floor)."""
    r = math.radians(a); d = .892 + .043; return (foot[0], foot[1] + .055 + d * math.cos(r), z0 + d * math.sin(r) + sag, 0, 90 - a, 0)


def floor_hand(side, x, y, z=.045, turn_=0):
    s = 1 if side == "Right" else -1; a = math.radians(turn_) * s
    return (x, y, z), (.35 * s, -.55, .75), ((math.sin(-a), math.cos(a), 0), (0, 0, -1))


@drill("plank-shoulder-taps")
def plank_taps():
    T = 6.4; w = .36; toes = {"Right": plant((w / 2, -1.34), 0, 76), "Left": plant((-w / 2, -1.34), 0, 76)}; pel = [(t, line(17.2)[0] + dx, *line(17.2)[1:]) for t, dx in ((0, 0), (.9, -.035), (2.3, -.035), (3.2, 0), (4.1, .035), (5.5, .035))]
    def arm_(side, t0):
        s = 1 if side == "Right" else -1; base = floor_hand(side, .19 * s, -.045); o = "Left" if s > 0 else "Right"
        tap = (lambda D, J: J["Spine2"] + D["Spine2"] @ (HEAD[o + "Arm"] - HEAD["Spine2"]) + V(.055 * s, .05, -.085)), (.5 * s, -.2, -.8), (lambda D, J: ((-.90 * s, .10, .42), (-.36 * s, .05, .93)))
        mid = (.13 * s, .05, .20), (.7 * s, -.5, .2), ((-.55 * s, .75, .1), (-.30 * s, -.05, -.90))
        return dict(ik=[(0, *base), (t0, *base), (t0 + .45, *mid), (t0 + .95, *tap), (t0 + 1.35, *tap), (t0 + 1.85, *mid), (t0 + 2.3, *base), (T - .01, *base)])
    hand = {"Right": [(0, "flat"), (1.0, "relaxed"), (2.7, "flat")], "Left": [(0, "flat"), (4.2, "relaxed"), (5.9, "flat")]}
    return go(T, pel, [(0, 0, 0, 0)], arm_("Right", .55), arm_("Left", 3.75), toes, [("Brace", 0, 1), ("Tap, hips still", 1.0, 2), ("Hand down softly", 2.3, 3), ("Other side", 4.2, 3)], (62, 14, 2.75), 1.7,
              focus=(0, -.62, .34), hand=hand, props=[dict(mesh="mat", at=(0, -.62, 0))], gaze=(0, .35, 0), arm_frame="chest", local=True, breath=.3)


@drill("plyo-incline-pushups")
def pushups():
    # hands on the bench edge; the body turns round the toes as one line
    hz, T = .44, 2.6; toes = {"Right": plant((.11, -1.42), 0, 66), "Left": plant((-.11, -1.42), 0, 66)}; f = (0, -1.42)
    def at(t, a): return (t, *line(a, f, z0=.16))
    pel = [at(0, 38.5), at(.30, 38.5), at(1.15, 25.5), at(1.28, 25.5), at(1.50, 38.5), at(1.58, 41.2), at(1.66, 41.2), at(1.76, 38.6), at(1.98, 33.5), at(2.35, 38.5)]
    def arm_(side):
        s = 1 if side == "Right" else -1; b = floor_hand(side, .23 * s, -.215, hz + .045, 8); u = ((.23 * s, -.20, hz + .115), *b[1:]); el = (.75 * s, -.62, .1); b = (b[0], el, b[2]); u = (u[0], el, u[2])
        return dict(ik=[(0, *b), (1.52, *b), (1.61, *u), (1.68, *u), (1.78, *b), (T - .01, *b)])
    return go(T, pel, [(0, 0, 0, 0)], arm_("Right"), arm_("Left"), toes, [("Rigid line", 0, 1), ("Lower chest", .32, 1), ("Drive away", 1.28, 2), ("Hands lift off", 1.55, 2), ("Catch softly", 1.76, 3)], (74, 12, 3.0), 1.62,
              focus=(0, -.70, .55), hand={s: [(0, "flat")] for s in SIDES}, props=[dict(mesh="bench", at=(0, -.10, 0), rot=yawq(90))], gaze=(0, .6, .2), arm_frame="chest", local=True, breath=0)


@drill("side-plank-reach-through")
def side_plank():
    T = 5.2; a = 16.4; r = math.radians(a); mid = lambda d: V(.72 - d * math.cos(r), 0, .100 + d * math.sin(r)); h = mid(.935)
    pel = [(0, h.x, 0, h.z, 0, 0, 90 - a), (1.2, h.x, 0, h.z, 0, 0, 90 - a), (2.9, h.x, .01, h.z, 8, 0, 90 - a), (3.2, h.x, .01, h.z, 8, 0, 90 - a), (4.7, h.x, 0, h.z, 0, 0, 90 - a)]
    che = [(0, 6, 0, 0), (1.2, 6, 0, 0), (2.9, -38, 14, 0), (3.2, -38, 14, 0), (4.7, 6, 0, 0)]
    def leg(n):
        o = .0; return dict(free=[(0, lambda D, J: J[n + "UpLeg"] + D["Hips"] @ (V(-.012 if n == "Left" else .018, .03 if n == "Left" else -.03, -.888)), lambda D, J: D["Hips"] @ V(0, -1, -.12), lambda D, J: D["Hips"] @ V(0, -.12, 1), lambda D, J: D["Hips"] @ V(0, -1, 0))])
    el = lambda D, J: J["LeftArm"]
    left = dict(ik=[(0, (-.655, .245, .045), (.0, -.5, -.9), ((.10, .99, 0), (0, 0, -1)))])
    right_ = [(0, (.99, .04, .14), (.99, .02, .16)), (1.2, (.99, .04, .14), (.99, .02, .16)), (2.05, (.62, .72, -.10), (.30, .94, -.10)), (2.9, (-.10, .93, -.34), (-.74, .60, -.30)), (3.2, (-.10, .93, -.34), (-.74, .60, -.30)), (4.0, (.62, .72, -.10), (.35, .92, -.05)), (4.7, (.99, .04, .14), (.99, .02, .16))]
    return go(T, pel, che, right_, left, {n: leg(n) for n in SIDES}, [("Open to the ceiling", 0, 1), ("Thread under", 1.3, 2), ("Hips stay high", 2.8, 2), ("Unwind", 3.3, 3)], (158, 16, 2.9), .6,
              focus=(-.02, .05, .42), hand={"Left": [(0, "flat")]}, props=[dict(mesh="mat", at=(0, .12, 0), rot=yawq(90))], gaze=(-.55, 1.6, .9), arm_frame="chest", local=True, breath=.3, clav=.6)


# ---- lying -----------------------------------------------------------------------------------------------------------------
@drill("nordic-hamstring-glute-bridge")
def bridge():
    T = 5.6; low, high = .118, .325
    def at(t, z): th = math.asin((z - .118) / .43); return (t, 0, -.43 + .43 * math.cos(th), z, 0, -90 - math.degrees(th), 0)
    pel = [at(0, low), at(.35, low), at(1.25, high), at(2.25, high)] + [at(2.25 + 3 * u, low + (high - low) * (1 - u)) for u in (.25, .5, .75, 1)]
    left = dict(free=[(t, lambda D, J: J["LeftUpLeg"] + V(0, .72, .52) * 1.0, (0, .30, .95), (0, -.95, .30), (0, -.3, 1)) for t in (0,)])
    def hand_(s): x = .34 if s == "Right" else -.34; return dict(ik=[(0, (x, -.02, .052), (x, -.2, .4), ((0, 1, 0), (0, 0, -1)))])
    return go(T, pel, [(0, 0, 0, 0)], hand_("Right"), hand_("Left"), {"Right": plant((.10, .60), 0), "Left": left}, [("Press through the heel", .30, 1), ("Hold one second", 1.25, 2), ("Lower for 3 seconds", 2.25, 3)], (76, 14, 2.6), 1.7,
              focus=(0, .02, .32), hand={s: [(0, "flat")] for s in SIDES}, props=[dict(mesh="mat", at=(0, -.10, 0))], gaze=(0, -.62, 3), arm_frame="chest", local=True, clav=.4, knee={"Right": V(0, .1, 1)})


@drill("dead-bug-core-control")
def dead_bug():
    T = 7.2; pel = [(0, 0, 0, .118, 0, -90, 0)]; che = [(0, 0, 3, 0)]
    def leg(n, ta):
        x = .11 if n == "Right" else -.11; a = ((x, .50, .575), (0, .62, .78), (0, -.78, .62), (0, .1, 1)); b = ((x * .9, .895, .17), (0, .70, .72), (0, -.72, .70), (0, .1, 1))
        return dict(free=[(0, *a), (ta, *a), (ta + 1.25, *b), (ta + 1.7, *b), (ta + 2.7, *a), (T - .01, *a)])
    up, back = ((.06, .99, .05), (.02, .99, .04)), ((.16, .16, .97), (.10, .14, .98)); half = ((.12, .72, .68), (.07, .70, .70))
    def arm_(ta, m): return [(t, *(m(k) if m else k)) for t, k in ((0, up), (ta, up), (ta + .62, half), (ta + 1.25, back), (ta + 1.7, back), (ta + 2.2, half), (ta + 2.7, up), (T - .01, up))]
    return go(T, pel, che, arm_(.45, None), arm_(4.05, L_), {"Left": leg("Left", .45), "Right": leg("Right", 4.05)}, [("Back flat, brace", 0, 1), ("Extend opposite limbs", .5, 2), ("Pause above the mat", 1.7, 3), ("Return to centre", 2.15, 4), ("Switch sides", 4.05, 4)], (78, 17, 2.75), 1.9,
              focus=(0, .02, .36), props=[dict(mesh="mat", at=(0, 0, 0))], gaze=(0, -.60, 3), arm_frame="chest", local=True, breath=.3, clav=.5)


# ---- on the knees ------------------------------------------------------------------------------------------------------------
def kneel(n, x, y, back=.44, z=.0): return dict(free=[(0, (x, y - back, .078 + z), (0, -1, -.10), (0, .10, -1), (0, .9, -.6))])


@drill("quadruped-thoracic-rotation")
def thread_needle():
    T = 6.0; pel = [(0, 0, -.42, .545, 0, 88, 0), (1.4, 0, -.50, .52, 0, 92, 0), (1.9, 0, -.50, .52, 0, 92, 0), (3.6, 0, -.42, .55, 0, 87, 0), (4.4, 0, -.42, .55, 0, 87, 0)]
    che = [(0, 0, 0, 0), (1.4, -50, 34, 0), (1.9, -50, 34, 0), (3.6, 52, -4, 0), (4.4, 52, -4, 0), (5.7, 0, 0, 0)]
    b = floor_hand("Left", -.17, .02); lh = dict(ik=[(0, b[0], (-.5, -.7, .2), b[2])]); r0 = floor_hand("Right", .17, .02)
    sh = lambda D, J: J["Spine2"] + D["Spine2"] @ (HEAD["RightArm"] - HEAD["Spine2"])
    el = (.45, -.75, .35); flat_ = r0[2]; palm_up = ((-.98, .10, -.05), (0, -.05, 1)); under = (-.36, -.03, .085); up_ = lambda D, J: sh(D, J) + (D["Spine2"] @ V(-.985, .03, .14)).normalized() * .525
    turn_up = lambda D, J: ((D["Spine2"] @ V(-.985, .03, .14)), (D["Spine2"] @ V(0, -1, 0)))
    rh = dict(ik=[(0, r0[0], el, flat_), (.12, r0[0], el, flat_), (.55, (.05, .0, .12), el, ((-.6, .8, 0), (-.25, -.2, -.9))), (1.4, under, (.6, -.7, .4), palm_up), (1.9, under, (.6, -.7, .4), palm_up), (2.5, (.06, .02, .17), (.8, -.6, .3), ((-.3, .95, .05), (-.8, -.2, .3))),
                  (3.0, (.42, .10, .50), (.6, -.8, -.1), ((.5, .6, .6), (-.6, .75, -.2))), (3.7, up_, (.2, -.9, -.2), turn_up), (4.4, up_, (.2, -.9, -.2), turn_up), (5.0, (.44, .10, .48), (.6, -.8, 0), ((.5, .75, .3), (-.5, .5, -.6))), (5.6, r0[0], el, flat_), (T - .01, r0[0], el, flat_)])
    return go(T, pel, che, rh, lh, {"Right": kneel("Right", .11, -.40), "Left": kneel("Left", -.11, -.40)}, [("Thread under", .15, 1), ("Shoulder to the mat", 1.4, 1), ("Unwind and reach", 2.0, 2), ("Eyes follow the hand", 3.5, 3)], (118, 13, 3.0), 3.9,
              focus=(0, -.28, .56), hand={"Left": [(0, "flat")], "Right": [(0, "flat")]}, props=[dict(mesh="mat", at=(0, -.35, 0))], gaze=lambda t: V(*(np.array((.1, .5, 0)) * (1 - smooth((t - 2.2) / 1.2) * (1 - smooth((t - 4.4) / 1.2))) + np.array((1.6, .1, 1.7)) * smooth((t - 2.2) / 1.2) * (1 - smooth((t - 4.4) / 1.2)))), arm_frame="chest", local=True, breath=.3)


@drill("half-kneeling-overhead-press")
def kneel_press():
    T = 3.8; rack, top = ((.34, .34, -.88), (.10, .22, .97)), ((.14, .16, .98), (.02, .08, 1.0)); mid = ((.66, .30, .20), (-.06, .06, 1.0))
    r_ = [(0, *rack), (.45, *rack), (.90, *mid), (1.35, *top), (1.80, *top), (2.8, *mid), (3.8 - .01, *rack)]
    return go(T, [(0, .02, 0, .565, 0, 1, 0), (1.35, .02, .01, .57, 0, 2, 0), (1.8, .02, .01, .57, 0, 2, 0)], [(0, 0, 1, 0), (1.35, 0, 0, 2), (1.8, 0, 0, 2), (3.7, 0, 1, 0)], r_, [(0, (-.26, .02, -.97), (-.02, .66, -.75))],
              {"Right": kneel("Right", .11, .02, .43, .02), "Left": plant((-.12, .62), -4)}, [("Weight at the shoulder", 0, 1), ("Press overhead", .45, 2), ("Tall, ribs down", 1.35, 3), ("Lower for 2 seconds", 1.8, 4)], (132, 9, 3.3), 1.55, focus=(0, .05, .92),
              hand={"Right": [(0, "fist")]}, props=bells("Right") + [dict(mesh="pad", at=(.11, -.12, 0), rot=yawq(90))], gaze=(0, 4, 1.35), breath=.4)


# ---- strength on the feet ----------------------------------------------------------------------------------------------------------
@drill("split-squat-endurance")
def split_squat():
    T = 3.7; pel = [(0, 0, .02, .86, 0, 4, 0), (.3, 0, .02, .86, 0, 4, 0), (1.3, 0, .045, .70, 0, 5, 0), (2.3, 0, .06, .545, 0, 6, 0), (2.62, 0, .06, .545, 0, 6, 0), (3.5, 0, .02, .86, 0, 4, 0)]
    r_, l_ = both([(0, SIDE), (2.4, ((.18, .0, -.98), (.06, .12, -.99)))])
    return go(T, pel, [(0, 0, 2, 0)], r_, l_, {"Right": plant((.11, .54), 3), "Left": plant((-.11, -.48), -4, 38)}, [("Long split stance", 0, 1), ("Lower for 2 seconds", .32, 2), ("Front thigh level", 2.25, 2), ("Drive up", 2.64, 3)], (76, 9, 3.2), 2.5,
              focus=(0, .03, .78), hand=FIST, props=bells(*SIDES), gaze=(0, 5, 1.3))


@drill("bulgarian-split-squat")
def bulgarian():
    T = 3.7; pel = [(0, 0, -.02, .90, 0, 10, 0), (.3, 0, -.02, .90, 0, 10, 0), (1.3, 0, -.04, .74, 0, 14, 0), (2.3, 0, -.05, .575, 0, 18, 0), (2.62, 0, -.05, .575, 0, 18, 0), (3.5, 0, -.02, .90, 0, 10, 0)]
    r_, l_ = both([(0, SIDE), (2.4, ((.18, .10, -.98), (.05, .16, -.99)))]); y = -.80
    back = dict(free=[(0, (-.10, y, .53), (0, -1, -.22), (0, .22, -1), (0, .6, -.8))])
    return go(T, pel, [(0, 0, 3, 0)], r_, l_, {"Right": plant((.10, .30), 2), "Left": back}, [("Back foot on the bench", 0, 1), ("Lower for 2 seconds", .32, 2), ("Shin near vertical", 2.25, 1), ("Push the floor away", 2.64, 3)], (74, 9, 3.3), 2.5,
              focus=(0, -.20, .78), hand=FIST, props=bells(*SIDES) + [dict(mesh="bench", at=(0, -1.02, 0), rot=yawq(90))], gaze=(0, 4, 1.0))


@drill("single-leg-rdl-balance")
def rdl():
    T = 5.6
    pel = [(0, .06, 0, .965, 0, 2, 0), (.6, .06, 0, .965, 0, 2, 0), (1.6, .07, -.07, .945, 0, 38, 0), (2.6, .08, -.10, .905, 0, 74, 0), (3.4, .08, -.10, .905, 0, 74, 0), (4.2, .07, -.07, .945, 0, 38, 0), (5.1, .06, 0, .965, 0, 2, 0)]
    f = lambda t, a, toe, up: (t, a, toe, up, (0, .6, -.8)); left = dict(free=[f(0, (-.10, -.08, .16), (0, .75, -.66), (0, .66, .75)), f(.6, (-.10, -.08, .16), (0, .75, -.66), (0, .66, .75)), f(1.6, (-.10, -.62, .42), (0, .20, -.98), (0, .98, .20)), f(2.6, (-.10, -.965, .86), (0, -.25, -.97), (0, .97, -.25)), f(3.4, (-.10, -.965, .86), (0, -.25, -.97), (0, .97, -.25)), f(4.2, (-.10, -.62, .42), (0, .20, -.98), (0, .98, .20)), f(5.1, (-.10, -.08, .16), (0, .75, -.66), (0, .66, .75))])
    L = [(0, *L_(SIDE)), (1.6, (-.10, .14, -.98), (-.04, .10, -.99)), (3.4, (-.08, .06, -.99), (-.03, .04, -.99)), (5.1, *L_(SIDE))]; R_ = [(0, *SIDE), (1.6, (.40, .06, -.91), (.30, .16, -.94)), (2.6, (.72, .04, -.69), (.66, .14, -.74)), (3.4, (.72, .04, -.69), (.66, .14, -.74)), (5.1, *SIDE)]
    return go(T, pel, [(0, 0, 1, 0), (2.6, 0, 3, 0), (3.4, 0, 3, 0), (5.1, 0, 1, 0)], R_, L, {"Right": plant((.09, .13), 2), "Left": left}, [("Balance tall", 0, 1), ("Hinge at the hips", .65, 2), ("Hold, hips level", 2.55, 3), ("Drive through", 3.45, 4)], (80, 8, 3.3), 3.0,
              focus=(0, -.05, .82), hand={"Left": [(0, "fist")]}, props=bells("Left"), gaze=lambda t: V(0, 2.4 - 1.1 * smooth((t - .6) / 2) * (1 - smooth((t - 3.4) / 1.7)), 1.2 - 1.2 * smooth((t - .6) / 2) * (1 - smooth((t - 3.4) / 1.7))))


@drill("copenhagen-adductor-hold")
def side_lunge():
    T = 6.4; w = .57
    pel = [(0, 0, 0, .80, 0, 8, 0), (.25, 0, 0, .80, 0, 8, 0), (1.25, .31, -.17, .56, 0, 30, 0), (2.0, .31, -.17, .56, 0, 30, 0), (3.2, 0, 0, .80, 0, 8, 0), (3.45, 0, 0, .80, 0, 8, 0), (4.45, -.31, -.17, .56, 0, 30, 0), (5.2, -.31, -.17, .56, 0, 30, 0)]
    r_, l_ = both([(0, ((.30, .52, -.80), (-.62, .60, .50))), (1.25, ((.22, .74, -.63), (-.50, .82, .28))), (2.0, ((.22, .74, -.63), (-.50, .82, .28))), (3.2, ((.30, .52, -.80), (-.62, .60, .50))), (4.45, ((.22, .74, -.63), (-.50, .82, .28))), (5.2, ((.22, .74, -.63), (-.50, .82, .28)))])
    return go(T, pel, [(0, 0, 3, 0), (1.25, 0, 6, 0), (2, 0, 6, 0), (3.2, 0, 3, 0), (4.45, 0, 6, 0), (5.2, 0, 6, 0)], r_, l_, {"Right": plant((w, .10), 18), "Left": plant((-w, .10), -18)}, [("Wide stance, chest tall", 0, 1), ("Sit over one knee", .3, 2), ("Heel flat, pause", 1.2, 3), ("Drive to centre", 2.05, 4), ("Other side", 3.5, 4)], (172, 9, 3.5), 1.6,
              focus=(0, 0, .74), gaze=(0, 5, 1.1), knee={"Right": V(.32, .95, .1), "Left": V(-.32, .95, .1)})


@drill("spanish-squat-patellar-hold")
def spanish():
    T = 6.4; pel = [(0, 0, -.02, .955, 0, 3, 0), (.5, 0, -.02, .955, 0, 3, 0), (1.8, 0, -.40, .575, 0, 9, 0), (4.8, 0, -.40, .575, 0, 9, 0), (6.1, 0, -.02, .955, 0, 3, 0)]
    r_, l_ = both([(0, SIDE), (.5, SIDE), (1.8, ((.12, .97, -.10), (.02, .99, .02))), (4.8, ((.12, .97, -.10), (.02, .99, .02))), (6.1, SIDE)]); post = V(0, 1.15, .50)
    def band(D, J, t):
        a, b = J["RightLeg"] + V(.055, -.062, -.01), J["LeftLeg"] + V(-.055, -.062, -.01); return [post + V(.034, 0, 0), a + V(.02, .05, 0), a, (a + b) / 2 + V(0, -.004, 0), b, b + V(-.02, .05, 0), post + V(-.034, 0, 0)]
    return go(T, pel, [(0, 0, 2, 0)], r_, l_, FEET(.34, .10, 6), [("Band taut", 0, 1), ("Sit straight back", .55, 2), ("Hold, shins vertical", 1.8, 3), ("Stand up smoothly", 4.8, 4)], (74, 8, 3.4), 3.2, focus=(0, .22, .78),
              props=[dict(mesh="post", at=(0, 1.15, 0))], cords=[dict(fn=band, r=.016, rgb=LIME)], gaze=(0, 5, 1.4), knee={"Right": V(.1, 1, .1), "Left": V(-.1, 1, .1)})


@drill("eccentric-calf-ankle-control")
def calf():
    T = 4.7; z = .112; pitch = curve([(0, -16), (.12, -16), (1.12, 44), (1.5, 44)] + [(1.5 + 3 * u, 44 - 60 * u) for u in (.33, .66, 1)], T); lift = lambda t: math.sin(math.radians(pitch(t))) * .145
    pel = [(t, .05, .0, .972 + z + lift(t), 0, 2, 0) for t in np.linspace(0, T, 24, endpoint=False)]
    left = dict(free=[(0, lambda D, J: J["LeftUpLeg"] + V(.0, -.36, -.62), (0, .10, -.99), (0, .99, .10), (0, 1, -.1))]); wall = (-.62, .24)
    lh = dict(ik=[(0, lambda D, J: (-.500, .30, 1.30 + lift(D["_t"]) * .55 if "_t" in D else 1.30), (-.5, -.6, -.5), ((-.45, .62, .64), (-.88, -.35, -.25)))])
    return go(T, pel, [(0, 0, 0, 0)], [(0, *SIDE)], lh, {"Right": [dict(plant((.075, .09), 0, pitch, z)[0], edge=True)], "Left": left}, [("Heel just below the step", 0, 3), ("Rise over the big toe", .15, 2), ("Tall for a beat", 1.1, 2), ("Lower for 3 seconds", 1.5, 3)], (112, 7, 2.9), 1.3,
              focus=(0, .1, .92), hand={"Left": [(0, "flat")]}, props=[dict(mesh="step", at=(.075, .215, 0)), dict(mesh="wall", at=(-.56, .5, 0), rot=yawq(-90))], gaze=(0, 6, 1.5))


@drill("single-leg-clock-reaches")
def clock():
    T = 6.6; up = dict(hold=48, hop=.05, kick=48, land=0); H = (-.12, .12)
    def tap(t, at, yaw): return step(t, at, yaw, lift=t + .26, **up)
    left = [tap(1.0, (-.06, .55), -2), tap(2.05, H, -6), tap(3.0, (-.61, .10), -24), tap(4.05, H, -6), tap(5.05, (.10, -.44), 4), tap(6.15, H, -6)]
    left[-1]["lift"] = T + .45; left[1]["lift"], left[3]["lift"] = 2.45, 4.45; left[1]["hold"] = left[3]["hold"] = left[5]["hold"] = 30
    pel = [(0, .05, .0, .945, 0, 4, 0), (1.0, .065, -.05, .81, 0, 10, 0), (1.26, .065, -.05, .81, 0, 10, 0), (2.05, .05, 0, .945, 0, 4, 0), (3.0, .08, -.03, .80, 0, 14, -2), (3.26, .08, -.03, .80, 0, 14, -2), (4.05, .05, 0, .945, 0, 4, 0), (5.05, .06, .0, .81, 0, 22, 0), (5.31, .06, .0, .81, 0, 22, 0), (6.15, .05, 0, .945, 0, 4, 0)]
    def hip(s):
        k = 1 if s == "Right" else -1; return dict(ik=[(0, lambda D, J: J["Hips"] + D["Hips"] @ V(-.205 * k, .015, .075), (.8 * k, -.75, .1), (lambda D, J: (D["Hips"] @ V(.35 * k, -.86, -.36), D["Hips"] @ V(.92 * k, .30, -.1))))])
    return go(T, pel, [(0, 0, 1, 0)], hip("Right"), hip("Left"), {"Right": plant((.09, .12), 3), "Left": left}, [("Balance", 0, 1), ("Reach to 12", .5, 2), ("Out to the side", 2.5, 2), ("Behind to 6", 4.5, 2), ("Tap, stay on one leg", 5.05, 3)], (152, 13, 3.3), 3.1,
              focus=(-.08, .05, .78), gaze=(0, 5, 1.2), props=[dict(mesh="marker", at=(-.06, .62, 0)), dict(mesh="marker", at=(-.69, .13, 0)), dict(mesh="marker", at=(.11, -.42, 0))], knee={"Right": V(.05, 1, .1)})


# ---- shoulders, forearms and hands -------------------------------------------------------------------------------------------------
@drill("prone-ytw-scapular-raises")
def ytw():
    T = 9.0; dn = ((.10, .97, -.22), (.03, .99, -.10)); Y = ((.50, .22, .84), (.46, .20, .86)); W_ = ((.86, -.18, -.47), (.62, .12, .77)); TT = ((.985, -.04, .10), (.985, -.08, .10)); mid = ((.40, .78, .47), (.36, .80, .47)); mt = ((.72, .68, -.02), (.68, .72, 0))
    k = [(0, dn), (.35, dn), (.85, mid), (1.35, Y), (2.35, Y), (2.9, mid), (3.5, dn), (3.75, dn), (4.3, mt), (4.85, TT), (5.75, TT), (6.6, W_), (7.4, W_), (8.0, mt), (8.7, dn)]; r_, l_ = both(k)
    return go(T, [(0, 0, -.13, .845, 0, 48, 0), (1.4, 0, -.13, .845, 0, 47, 0)], [(0, 0, 4, 0), (1.35, 0, -1, 0), (2.35, 0, -1, 0), (3.6, 0, 4, 0), (4.85, 0, 0, 0), (7.4, 0, 0, 0), (8.7, 0, 4, 0)], r_, l_, FEET(.34, .12, 8), [("Hinge, flat back", 0, 1), ("Raise into Y", .5, 2), ("Hold", 1.35, 2), ("Open into T", 4.0, 3), ("Pull into W", 5.8, 3), ("Lower with control", 7.4, 4)], (128, 10, 3.2), 1.9,
              focus=(0, .14, .82), hand={s: [(0, "flat")] for s in SIDES}, gaze=(0, 2.0, .1), arm_frame="chest", local=True, clav=1.25)


def anchor(at, rot=0): return [dict(mesh="post", at=(at[0], at[1], 0)), dict(mesh="anchor", at=at)]


@drill("shoulder-external-rotation-prehab")
def external():
    T = 4.3; a = V(0, 1.25, 1.12); lo, hi = ((.97, .22, .02), (.10, .99, -.06)), ((.96, .16, .10), (.04, .10, .99)); mid = ((.97, .20, .06), (.08, .74, .67))
    r_, l_ = both([(0, lo), (.3, lo), (.8, mid), (1.3, hi), (2.05, hi), (3.1, mid), (4.05, lo)]); band = lambda s: (lambda D, J, t: [a, held(s, D, J)[0]])
    return go(T, [(0, 0, 0, .975, 0, 2, 0)], [(0, 0, 1, 0), (1.3, 0, -1, 0), (2, 0, -1, 0), (4, 0, 1, 0)], r_, l_, FEET(.30, .10), [("Elbows at shoulder height", 0, 1), ("Rotate up and back", .35, 2), ("Hold open", 1.3, 3), ("Lower for 2 seconds", 2.05, 4)], (122, 8, 3.3), 1.7, focus=(0, .38, 1.02),
              hand=FIST, props=anchor((0, 1.25, 1.12)) + [dict(mesh="handle", fn=lambda D, J, t, s=s: held(s, D, J)) for s in SIDES], cords=[dict(fn=band(s), r=.007, rgb=LIME) for s in SIDES], gaze=(0, 5, 1.5))


@drill("forearm-pronation-supination")
def pronation():
    T = 5.2; el = (.35, -.25, -.9)
    def hold(a):
        r = math.radians(a); thumb = V(math.sin(r), 0, math.cos(r)); f = V(-.10, .99, .04); p = f.cross(thumb) * -1; return (tuple(f), tuple(-V(math.cos(r), .10 * math.cos(r), -math.sin(r))))
    w = (.215, .335, 1.115); ks = [(0, 0), (.25, 0), (1.55, 82), (1.95, 82), (2.75, 8), (3.45, -76), (3.85, -76), (4.95, 0)]
    r_ = dict(ik=[(t, w, el, hold(a)) for t, a in ks])
    return go(T, [(0, 0, 0, .982, 0, 1, 0)], [(0, 0, 0, 0)], r_, [(0, *L_(SIDE))], FEET(.26, .10), [("Lever straight up", 0, 1), ("Palm up, slowly", .3, 2), ("Full turn inward", 2.0, 3), ("Shoulder stays still", 3.85, 4)], (152, 6, 2.15), 1.75, focus=(.10, .15, 1.18),
              hand={"Right": [(0, "fist")]}, props=[dict(mesh="lever", fn=lambda D, J, t: held("Right", D, J))], gaze=(.2, 1.2, 1.15))


@drill("towel-wringers-pinch-grip")
def towel():
    T = 6.0; k = [(0, 0), (.7, 38), (2.7, 38), (3.7, -38), (5.6, -38)]
    def arm_(s):
        o = 1 if s == "Right" else -1; ks = []
        for t, a in k:
            r = math.radians(a * o); f = V(-.10 * o, math.cos(r), math.sin(r)); p = V(0, math.sin(r), -math.cos(r)); ks.append((t, (.135 * o, .385 - .05 * math.cos(r), 1.215 - .05 * math.sin(r)), (.9 * o, -.2, -.75), (tuple(f), tuple(p))))
        return dict(ik=ks)
    turn = curve([(q, w) for q, w in k], T)
    # Four folds of cloth round each other: along the towel (-1 and 1 are the fists), how far each fold lies from the middle, how thick it is.
    LINE = [-1 - .75 * u for u in (1, .8, .6, .42, .25, .12)] + [-1 + i / 9 for i in range(19)] + [1 + .75 * u for u in (.12, .25, .42, .6, .8, 1)]
    def shape(x):
        m = abs(x)
        if m <= 1: swell = 1 - smooth((m - .30) / .45); return .0070 + .0030 * swell, .0088 + .0032 * swell
        o = (m - 1) / .75; return .0070 + .0170 * smooth((o - .12) / .8), .0088 + .0052 * smooth((o - .1) / .5) - .0060 * smooth((o - .72) / .28)
    def fold(n):
        def points(D, J, t):
            a, b = held("Left", D, J)[0], held("Right", D, J)[0]; c, half = (a + b) / 2, (b - a) / 2; d = half.normalized(); y = UP.cross(d).normalized(); z = d.cross(y); w = turn(t); out = []
            for x in LINE:
                m = min(1, abs(x)); o = max(0, abs(x) - 1) / .75; sg = 1 if x > 0 else -1
                wound = math.radians(w * 5.4) * x; hand = math.radians(w) * sg; ang = n * math.pi / 2 + .4 + wound + (hand - wound) * smooth((m - .86) / .14)      # inside a fist the winding becomes the hand's own turn
                far = half.length * m + .105 * o - .018 * o * o; q = shape(x)[0]
                out.append(c + d * (sg * far) - UP * (.060 * o ** 1.8) + (y * math.cos(ang) + z * math.sin(ang)) * q)
            return out
        return points
    cloth = [WHITE, (.66, .56, .95), WHITE, (.90, .89, .96)]
    return go(T, [(0, 0, 0, .982, 0, 1, 0)], [(0, 0, 1, 0)], arm_("Right"), arm_("Left"), FEET(.28, .10), [("Grip, a fist apart", 0, 1), ("Twist and squeeze", .2, 2), ("Hold 2 seconds", .75, 3), ("Reverse the twist", 2.75, 3)], (164, 7, 1.95), 1.8, focus=(0, .2, 1.24),
              hand=FIST, cords=[dict(fn=fold(n), r=[shape(x)[1] for x in LINE], rgb=cloth[n]) for n in range(4)], gaze=(0, 1.0, 1.05))


@drill("finger-extension-wrist-prehab")
def fingers():
    T = 7.6; w = (.24, .43, 1.19); el = (.45, -.3, -.85); r_ = dict(ik=[(0, w, el, ((-.04, .97, .22), (-.96, -.04, -.10)))])
    def lower(a): r = math.radians(a); return ((.04, math.cos(r), math.sin(r)), (0, math.sin(r), -math.cos(r)))
    lk = [(0, 22), (3.0, 22), (3.4, 26)] + [(3.4 + 3 * u, 26 - 78 * u) for u in (.33, .66, 1)] + [(6.6, -52), (7.4, 22)]
    l_ = dict(ik=[(t, (-.20, .38, 1.12), (-.45, -.3, -.85), lower(a)) for t, a in lk])
    return go(T, [(0, 0, 0, .982, 0, 1, 0)], [(0, 0, 1, 0)], r_, l_, FEET(.28, .10), [("Forearm out, wrist neutral", 0, 1), ("Spread against the band", .5, 2), ("Hold open", .8, 2), ("Lower for 3 seconds", 3.4, 3), ("Lift and repeat", 6.6, 4)], (196, 14, 1.7), 1.0, focus=(.02, .30, 1.20),
              hand={"Right": [(0, "bunch"), (.75, "spread"), (1.65, "bunch"), (2.25, "spread"), (3.10, "bunch")], "Left": [(0, "fist")]}, props=bells("Left"), cords=[dict(fn="fingertips", r=.0035, rgb=LIME)],
              gaze=lambda t: V(.2 - .4 * smooth((t - 3) / .5) * (1 - smooth((t - 7) / .5)), .62, 1.12))


@drill("single-arm-band-row")
def row():
    T = 4.4; a = V(.18, 1.45, 1.22); out, pull = ((.10, .97, -.20), (.02, .99, .02)), ((.24, -.62, -.75), (.02, .985, .12)); mid = ((.22, .40, -.89), (.04, .98, .06))
    r_ = [(0, *out), (.35, *out), (.75, *mid), (1.15, *pull), (1.75, *pull), (2.8, *mid), (3.9, *out)]
    return go(T, [(0, 0, -.02, .90, 0, 8, 0), (1.15, 0, -.03, .90, 0, 6, 0), (1.75, 0, -.03, .90, 0, 6, 0)], [(0, -5, 2, 0), (1.15, 2, 0, 0), (1.75, 2, 0, 0), (3.9, -5, 2, 0)], r_, [(0, (-.30, .06, -.95), (-.20, .52, -.83))], {"Left": plant((-.13, .42), -4), "Right": plant((.13, -.34), 14, 14)},
              [("Reach, hips square", 0, 1), ("Elbow back by the ribs", .4, 2), ("Squeeze and hold", 1.15, 3), ("Return for 2 seconds", 1.75, 4)], (72, 8, 3.5), 1.5, focus=(0, .45, .92), hand={"Right": [(0, "fist")]}, props=anchor((.18, 1.45, 1.22)) + [dict(mesh="handle", fn=lambda D, J, t: held("Right", D, J))],
              cords=[dict(fn=lambda D, J, t: [a, held("Right", D, J)[0]], r=.008, rgb=LIME)], gaze=(0, 5, 1.3), clav=1.3)


@drill("pallof-press-anti-rotation")
def pallof():
    T = 5.0; a = V(1.25, .30, 1.19)
    def arm_(s):
        o = 1 if s == "Right" else -1; x = .012; inn, out = ((x * o + (.03 if o > 0 else -.03), .245, 1.165 + .03 * o), (.9 * o, -.3, -.55)), ((x * o + (.03 if o > 0 else -.03), .53, 1.185 + .03 * o), (.7 * o, -.2, -.8))
        h = ((-.42 * o, .90, .06), (-.86 * o, -.44, -.06)); return dict(ik=[(0, *inn, h), (.35, *inn, h), (1.15, *out, h), (3.2, *out, h), (4.3, *inn, h)])
    grip = lambda D, J: (held("Right", D, J)[0] + held("Left", D, J)[0]) / 2
    return go(T, [(0, 0, -.06, .885, 0, 10, 0)], [(0, 0, 2, 0)], arm_("Right"), arm_("Left"), FEET(.46, .12, 10), [("Hands at the breastbone", 0, 1), ("Press straight out", .4, 2), ("Resist for 2 seconds", 1.15, 3), ("Back to the chest", 3.2, 4)], (160, 9, 3.5), 2.0, focus=(.42, .1, .94),
              hand=FIST, props=anchor((1.25, .30, 1.19)), cords=[dict(fn=lambda D, J, t: [a, grip(D, J)], r=.008, rgb=LIME)], gaze=(0, 5, 1.3))


# ---- balls -------------------------------------------------------------------------------------------------------------------------------
def on_ball(s, center, r):
    """A palm on the side of a ball, fingers running on in the line of the arm."""
    o = 1 if s == "Right" else -1; c = Vector(center); a = math.atan2(c.x, max(.12, c.y)) * .75; n = right(math.degrees(a)) * -o
    def hand(D, J):
        r_ = c - (J["Spine2"] + D["Spine2"] @ (HEAD[s + "Arm"] - HEAD["Spine2"])); f = r_ + UP * max(0, .56 - r_.length) * (1.5 if r_.z > -.35 else .2); return (f - n * n.dot(f)).normalized(), n
    def wrist(D, J): f, m = hand(D, J); return tuple(wrist_for(s, c - m * (r + .012), f, m, .022, .095))
    return wrist, (.8 * o, -.45, -.55), hand


@drill("rotational-core-chop")
def chop():
    T = 3.9; path = [(0, (.36, .20, .80)), (.35, (.36, .20, .80)), (.62, (.24, .46, 1.02)), (.80, (-.06, .56, 1.22)), (1.0, (-.40, .36, 1.42)), (1.45, (-.42, .33, 1.43)), (2.4, (-.06, .52, 1.16)), (3.4, (.36, .20, .80))]; bp = curve(path, T); r = .125
    arm_ = lambda s: dict(ik=[(t, *on_ball(s, bp(t), r)) for t in np.linspace(0, T, 40, endpoint=False)])
    pel = [(0, .06, -.04, .80, 26, 14, 0), (.35, .06, -.04, .79, 28, 14, 0), (.62, .02, -.02, .83, 8, 11, 0), (.90, -.06, -.02, .87, -24, 8, 0), (1.05, -.07, -.02, .875, -28, 7, 0), (1.45, -.07, -.02, .875, -28, 7, 0), (3.4, .06, -.04, .80, 26, 14, 0)]
    che = [(0, 24, 8, 0), (.35, 25, 8, 0), (.62, 16, 6, 0), (.90, -20, 3, 0), (1.05, -24, 2, 0), (1.45, -24, 2, 0), (3.4, 24, 8, 0)]
    tw = curve([(0, 0), (.45, 0), (.95, 34), (1.45, 34), (3.2, 0)], T); right_ = plant((.27, .10), 4, tw)
    return go(T, pel, che, arm_("Right"), arm_("Left"), {"Right": right_, "Left": plant((-.27, .12), -14)}, [("Coil from the hips", 0, 1), ("Whip across", .40, 2), ("Brake the finish", 1.0, 3), ("Return slowly", 1.5, 4)], (158, 10, 3.2), .62, focus=(0, .1, .92), hand={s: [(0, "ball")] for s in SIDES},
              props=[dict(mesh="slamball", fn=lambda D, J, t: (bp(t % T), Quaternion()))], gaze=lambda t: Vector(bp(t)) * 1.0 + V(0, .5, .1))


@drill("med-ball-overhead-slam")
def slam():
    T = 3.9; r = .125; rel, hit, grab = 1.06, 1.20, 1.95; low = (0, .42, .125)
    up = [(0, (0, .30, 1.20)), (.45, (0, .16, 1.86)), (.70, (0, .06, 1.92)), (.84, (0, .22, 1.76)), (.95, (0, .43, 1.34)), (rel, (0, .50, .92))]; b1 = curve(up, T, periodic=False); b2 = curve([(grab, low), (2.25, low), (2.8, (0, .38, .60)), (3.4, (0, .30, 1.02)), (T, (0, .30, 1.20))], T, periodic=False)
    def bp(t): t %= T; return Vector(b1(t)) if t <= rel else V(0, .50 - .08 * (t - rel) / (hit - rel), .92 + (.125 - .92) * ((t - rel) / (hit - rel)) ** 1.15) if t < hit else V(*low) if t < grab else Vector(b2(t))
    follow = curve([(rel, (0, .50, .92)), (1.18, (0, .40, .52)), (1.32, (0, .34, .44)), (1.62, (0, .44, .36)), (grab, low)], T, periodic=False); hands_ = lambda t: Vector(follow(t)) if rel < t < grab else bp(t)
    arm_ = lambda s: dict(ik=[(t, *on_ball(s, hands_(t), r + (.03 * smooth((t - rel) / .1) * (1 - smooth((t - 1.7) / .22)) if rel < t < grab else 0))) for t in np.linspace(0, T, 78, endpoint=False)])
    pel = [(0, 0, 0, .95, 0, 6, 0), (.45, 0, .03, 1.015, 0, -2, 0), (.70, 0, .04, 1.04, 0, -6, 0), (.88, 0, -.02, .97, 0, 14, 0), (1.06, 0, -.16, .78, 0, 42, 0), (1.22, 0, -.24, .66, 0, 54, 0), (1.45, 0, -.26, .62, 0, 52, 0), (1.95, 0, -.24, .50, 0, 54, 0), (2.25, 0, -.24, .50, 0, 53, 0), (2.8, 0, -.16, .72, 0, 32, 0), (3.4, 0, -.02, .93, 0, 10, 0)]
    che = [(0, 0, 0, 0), (.70, 0, -14, 0), (.88, 0, 8, 0), (1.06, 0, 22, 0), (1.3, 0, 24, 0), (1.95, 0, 20, 0), (2.25, 0, 20, 0), (3.0, 0, 6, 0)]; heel = curve([(0, 4), (.45, 26), (.70, 36), (.95, 6), (1.1, 0), (3.2, 0)], T)
    return go(T, pel, che, arm_("Right"), arm_("Left"), {"Right": plant((.20, .10), 10, heel), "Left": plant((-.20, .10), -10, heel)}, [("Tall on the toes", .30, 1), ("Snap and slam", .78, 2), ("Absorb in a half-squat", 1.22, 3), ("Pick up, flat back", 1.95, 3), ("Reset fully", 3.0, 4)], (108, 9, 3.6), .70, focus=(0, .16, .98),
              hand={s: [(0, "ball")] for s in SIDES}, props=[dict(mesh="slamball", fn=lambda D, J, t: (bp(t), Quaternion(V(1, 0, 0), -.9 * smooth((t % T - rel) / .3) * (1 - smooth((t % T - 3) / .6)))))], gaze=lambda t: bp(t) + V(0, .5, .05), breath=0, loose=dict(wrist=88))   # the wrists do fold back over the ball


def toss(p, q, d): p, q = Vector(p), Vector(q); v = (q - p) / d + UP * (G * d / 2); return lambda t: p + v * t - UP * (G * t * t / 2)


@drill("tennis-ball-wall-reaction")
def tennis():
    T = 5.6; wall = 1.82; Rh, Lh = V(.30, .44, 1.06), V(-.30, .44, 1.06)
    def seg(t0, a, m, b, d1, d2): return [(t0, d1, toss(a, m, d1)), (t0 + d1, d2, toss(m, b, d2))]
    fl = seg(.55, V(.28, .52, 1.20), V(.04, wall - .034, 1.62), Lh, .30, .42) + seg(2.15, V(-.28, .52, 1.20), V(-.04, wall - .034, 1.62), Rh, .30, .42)
    dp = V(.34, .50, 1.18); FALL = math.sqrt(2 * (1.18 - .034) / G); grab = 3.95 + FALL + .30; fl += [(3.95, FALL, lambda t: dp - UP * (G * t * t / 2)), (3.95 + FALL, .30, toss(V(.34, .50, .034), V(.34, .50, .60), .30))]
    def key(s, p, up_): o = 1 if s == "Right" else -1; f = V(-.10 * o, .92, .30) if up_ else V(-.05 * o, .95, -.26); n = V(-.65 * o, -.2, .75) if up_ else V(0, .3, -1); f = f.normalized(); n = (n - f * f.dot(n)).normalized(); return tuple(wrist_for(s, p, f, n, .034, .088)), (.6 * o, -.4, -.75), (tuple(f), tuple(n))
    rest_ = lambda s: key(s, V(.27 if s == "Right" else -.27, .40, 1.04), True)
    ra = [(0, *rest_("Right")), (.30, *key("Right", V(.32, .26, .92), True)), (.55, *key("Right", V(.28, .52, 1.20), True)), (.72, *key("Right", V(.24, .62, 1.28), True)), (1.3, *rest_("Right")), (2.55, *rest_("Right")), (2.87, *key("Right", Rh, True)), (3.02, *key("Right", Rh + V(0, -.05, -.06), True)), (3.55, *key("Right", dp + V(0, 0, .0), False)), (3.95, *key("Right", dp, False)), (4.10, *key("Right", dp + V(0, 0, .03), False)), (4.42, *key("Right", V(.34, .50, .84), False)), (grab, *key("Right", V(.34, .50, .60), False)), (grab + .12, *key("Right", V(.34, .49, .57), False)), (5.4, *rest_("Right"))]
    la = [(0, *rest_("Left")), (.95, *rest_("Left")), (1.27, *key("Left", Lh, True)), (1.42, *key("Left", Lh + V(0, -.05, -.06), True)), (1.90, *key("Left", V(-.32, .26, .92), True)), (2.15, *key("Left", V(-.28, .52, 1.20), True)), (2.32, *key("Left", V(-.24, .62, 1.28), True)), (2.9, *rest_("Left"))]
    pel = [(0, 0, 0, .84, 0, 16, 0), (.55, .01, .02, .85, -3, 14, 0), (1.27, -.03, 0, .83, 0, 16, 0), (2.15, -.01, .02, .85, 3, 14, 0), (2.87, .03, 0, .83, 0, 16, 0), (3.6, .02, 0, .86, 0, 14, 0), (4.3, .03, -.02, .76, 0, 22, 0), (4.76, .04, -.05, .69, 0, 30, 0), (4.95, .04, -.05, .69, 0, 30, 0)]
    def ball_(D, J, t):
        t %= T
        for t0, d, f in fl:
            if t0 <= t <= t0 + d: return f(t - t0), Quaternion()
        s = "Left" if 1.27 <= t < 2.15 else "Right"; return grip_at(D, J, s, .034, .088), Quaternion()
    def look(t):
        for t0, d, f in fl:
            if t0 <= t <= t0 + d: return f(t - t0)
        return V(-.28 if 1.27 <= t < 2.15 else .28, .7, 1.05)
    arr = [look(i / 60) for i in range(int(T * 60))]; g = lambda t: sum((arr[(int(t * 60) + j) % len(arr)] for j in range(-5, 6)), V(0, 0, 0)) / 11 + V(0, .25, 0)
    return go(T, pel, [(0, 0, 6, 0), (.55, -8, 5, 0), (1.27, 5, 6, 0), (2.15, 8, 5, 0), (2.87, -5, 6, 0), (4.76, -8, 12, 0)], dict(ik=ra), dict(ik=la), FEET(.52, .12, 12), [("Low and light", 0, 1), ("Toss right", .45, 1), ("Catch left", 1.2, 1), ("Toss left, catch right", 2.05, 2), ("Drop", 3.9, 3), ("Snap down and grab", 4.6, 3)], (56, 11, 3.6), .95, focus=(0, .55, .98),
              hand={"Right": [(0, "ball"), (.60, "relaxed"), (2.90, "ball"), (4.02, "spread"), (grab + .02, "ball")], "Left": [(0, "relaxed"), (1.30, "ball"), (2.20, "relaxed")]}, props=[dict(mesh="wall", at=(0, wall, 0)), dict(mesh="tennisball", fn=ball_)], gaze=g, breath=0)


# ---- jumps -----------------------------------------------------------------------------------------------------------------------------------
def hops(events, z_off=.985, z_land=.96, lean=6):
    """events: (off, land) windows; returns ballistic pelvis heights to splice between grounded keys."""
    return [(a, b) for a, b in events]


@drill("lateral-bounds-split-jumps")
def bounds():
    T = 5.6; X = .78; air = [(.82, 1.14), (2.12, 2.44), (3.18, 3.46), (3.74, 4.02), (4.30, 4.56), (5.02, 5.30)]
    P_ = lambda t, x, z, roll=0, lean=20, h=0: (t, x, 0, z, h, lean, roll)
    pel = [P_(0, -X + .05, .72, -3, 24), P_(.45, -X + .06, .76, -2, 21), P_(.68, -X + .14, .70, 5, 25), P_(.82, -X + .32, .90, 8, 18), P_(.98, 0, None, 3, 14), P_(1.14, X - .22, .88, -4, 18), P_(1.32, X - .06, .71, 3, 26), P_(1.75, X - .06, .76, 2, 21), P_(1.98, X - .14, .70, -5, 25), P_(2.12, X - .32, .90, -8, 18), P_(2.28, 0, None, -3, 14), P_(2.44, -X + .22, .88, 4, 18), P_(2.62, -X + .06, .71, -3, 26),
           P_(2.90, -X + .10, .75, 0, 22), P_(3.06, -X + .18, .71, 3, 24), P_(3.18, -X + .34, .91, 4, 16), P_(3.46, -.05, .86, 0, 16), P_(3.58, 0, .72, 0, 24), P_(3.74, 0, .90, 0, 14), P_(4.02, 0, .87, 0, 16), P_(4.14, 0, .72, 0, 24), P_(4.30, 0, .89, 0, 14), P_(4.56, 0, .87, 0, 16), P_(4.70, 0, .71, 0, 25), P_(4.88, -.06, .74, 0, 22), P_(5.02, -.22, .91, -5, 16), P_(5.30, -X + .20, .88, 3, 18), P_(5.46, -X + .07, .71, -3, 25)]
    hov = dict(hold=34, hop=.10, kick=48, land=0)
    R = [step(1.14, (X, .10), 8, lift=2.12, hop=.10, kick=30, land=14), step(2.46, (-X + .34, -.16), 10, lift=2.98, z=.17, **hov), step(3.46, (.36, .10), 14, lift=3.74, hop=.10, kick=30, land=16), step(4.02, (.36, .10), 14, lift=4.30, hop=.10, kick=30, land=16), step(4.56, (.36, .10), 14, lift=5.02, hop=.10, kick=30, land=16), step(5.32, (-X + .34, -.16), 10, lift=T + .60, z=.17, **hov)]
    L = [step(1.16, (X - .34, -.16), -10, lift=1.95, z=.17, **hov), step(2.44, (-X, .10), -8, lift=3.18, hop=.10, kick=30, land=14), step(3.47, (-.36, .10), -14, lift=3.74, hop=.10, kick=30, land=16), step(4.03, (-.36, .10), -14, lift=4.30, hop=.10, kick=30, land=16), step(4.57, (-.36, .10), -14, lift=5.02, hop=.10, kick=30, land=16), step(5.30, (-X, .10), -8, lift=T + .82, hop=.10, kick=30, land=14)]
    sw = lambda t, k: ((t, (.62, .30, -.72), (-.05, .85, .50)), (t, (-.28, .52, -.80), (.25, .88, .35))) if k > 0 else ((t, (.28, .52, -.80), (-.25, .88, .35)), (t, (-.62, .30, -.72), (.05, .85, .50)))
    ready = lambda t: ((t, *GUARD), (t, *L_(GUARD))); ks = [sw(.2, -1), sw(.70, -1), sw(1.0, 1), sw(1.4, 1), sw(2.0, 1), sw(2.3, -1), sw(2.7, -1), ready(3.3), ready(4.8), sw(5.4, -1)]
    return go(T, pel, [(0, 0, 8, 0)], [k[0] for k in ks], [k[1] for k in ks], {"Right": R, "Left": L}, [("Stick the landing", 0, 2), ("Bound across", .68, 1), ("Stick, one beat", 1.14, 1), ("Bound back", 1.98, 2), ("Quick split-jumps", 3.06, 3), ("Land wide and soft", 4.02, 3), ("Back to one leg", 4.9, 4)], (180, 9, 4.1), .98, focus=(0, 0, .80), air=air, gaze=(0, 5, 1.0), breath=0)


@drill("lunge-deceleration-pushback")
def brake():
    T = 3.6; hold = curve([(0, 2), (.45, 6), (.9, 40), (1.95, 42), (2.35, 30), (2.7, 2)], T)
    pel = [(0, 0, 0, .965, 0, 3, 0), (.40, 0, .03, .955, 0, 7, 0), (.62, 0, .24, .90, 0, 12, 0), (.86, 0, .56, .74, 0, 11, 0), (1.02, 0, .68, .625, 0, 8, 0), (1.95, 0, .67, .635, 0, 7, 0), (2.10, 0, .62, .66, 0, 9, 0), (2.38, 0, .26, .86, 0, 7, 0), (2.66, 0, .03, .945, 0, 3, 0), (2.95, 0, 0, .965, 0, 3, 0)]
    R = [step(.86, (.10, 1.24), 2, lift=2.12, hop=.10, kick=30, land=-20), step(2.62, (.13, .10), 9, lift=T + .42, hop=.09, kick=20, land=14)]; r_, l_ = both([(0, SIDE), (.55, ((.30, -.10, -.95), (.10, .50, -.86))), (1.0, ((.62, .20, -.76), (.10, .82, .20))), (1.95, ((.62, .20, -.76), (.10, .82, .20))), (2.4, ((.34, .10, -.93), (.08, .60, -.70))), (3.0, SIDE)])
    return go(T, pel, [(0, 0, 1, 0), (1.0, 0, 2, 0), (2.0, 0, 2, 0)], r_, l_, {"Right": R, "Left": plant((-.12, .08), -8, hold)}, [("Stand tall", 0, 1), ("Drive into the lunge", .40, 1), ("Heel, then midfoot", .86, 1), ("Brake for one second", 1.05, 2), ("Push back in one drive", 2.0, 3), ("Back to standing", 2.65, 4)], (72, 9, 3.7), 1.5, focus=(0, .42, .82), gaze=(0, 6, 1.4))


@drill("pogo-split-step-hops")
def pogo():
    t, air, pel, F = 0, [], [], {"Right": [], "Left": []}
    def ground(a, b, w, low, yaw): F["Right"].append(step(a, (w / 2, .09), yaw, lift=b, hop=.075, kick=34, land=22 if low > .9 else 18)); F["Left"].append(step(a + .004, (-w / 2, .09), -yaw, lift=b, hop=.075, kick=34, land=22 if low > .9 else 18))
    n, per, con = 6, .40, .15
    for i in range(n): a = i * per; ground(a, a + con, .22, .95, 6); pel += [(a, 0, 0, 1.005, 0, 3, 0), (a + con * .5, 0, 0, .965, 0, 4, 0), (a + con, 0, 0, 1.005, 0, 3, 0)]; air.append((a + con, a + per))
    t = n * per
    for i in range(3): a = t + i * .66; ground(a, a + .36, .70, .72, 16); pel += [(a, 0, 0, .88, 0, 12, 0), (a + .16, 0, -.03, .71, 0, 25, 0), (a + .36, 0, 0, .90, 0, 12, 0)]; air.append((a + .36, a + .66))
    T = t + 3 * .66; r_, l_ = both([(0, ((.26, -.12, -.96), (.06, .90, .10))), (t - .1, ((.26, -.12, -.96), (.06, .90, .10))), (t + .16, GUARD), (T - .5, GUARD)])
    return go(T, pel, [(0, 0, 0, 0), (t - .1, 0, 0, 0), (t + .15, 0, 7, 0), (T - .5, 0, 7, 0)], r_, l_, F, [("Bounce off the forefeet", 0, 1), ("Barely touch the floor", per * 2, 2), ("Land wide", t, 3), ("Spring again", t + .36, 3), ("Low, ready to move", t + 1.40, 3)], (158, 7, 3.4), .28, focus=(0, 0, .88), air=air, gaze=(0, 6, 1.4), breath=0)


@drill("jump-rope-intervals")
def rope():
    n, per, con = 6, .50, .23; T = n * per + 2 * .74; air, pel, F, mids = [], [], {"Right": [], "Left": []}, []
    def g(a, b): F["Right"].append(step(a, (.09, .09), 5, lift=b, hop=.05, kick=26, land=20)); F["Left"].append(step(a + .004, (-.09, .09), -5, lift=b, hop=.05, kick=26, land=20))
    k = 0
    for i in range(n): a = i * per; g(a, a + con); pel += [(a, 0, 0, 1.0, 0, 3, 0), (a + con / 2, 0, 0, .965, 0, 4, 0), (a + con, 0, 0, 1.0, 0, 3, 0)]; air.append((a + con, a + per)); mids.append((a + (con + per) / 2, k)); k += 1
    for i in range(2): a = n * per + i * .74; g(a, a + .28); hi = i; pel += [(a, 0, 0, .995, 0, 4, 0), (a + .14, 0, 0, .935, 0, 7, 0), (a + .28, 0, 0, 1.0, 0, 3, 0)]; air.append((a + .28, a + .74)); mids += [(a + .51 - .105, k), (a + .51 + .105, k + 1)]; k += 2
    F["Right"][-1]["hop"] = F["Left"][-1]["hop"] = F["Right"][0]["hop"] = F["Left"][0]["hop"] = .20
    ph = curve([(mids[0][0] - (mids[0][0] + T - mids[-1][0]), -1)] + mids + [(mids[0][0] + T, k)], T, periodic=False)
    def turn_(t): t %= T; return ph(t) * 2 * math.pi
    hx, hz = .335, .985; arm_ = lambda s: (lambda o: dict(ik=[(t, (hx * o - .045 * o + .012 * math.sin(turn_(t)) * o, .165 + .016 * math.sin(turn_(t)), hz + .02 + .016 * math.cos(turn_(t)) + lift_(t)), (.55 * o, -.75, -.3), ((.80 * o, .60, -.05), (0, -.05, -1))) for t in np.linspace(0, T, 110, endpoint=False)]))(1 if s == "Right" else -1)
    tmp = Performance(T, pel, [(0, 0, 0, 0)], [(0, *SIDE)], [(0, *L_(SIDE))], F, air=air, racket=False); lift_ = lambda t: tmp.solve(t)[1]["Hips"].z - 1.0
    def cord(D, J, t):
        a, b = held("Left", D, J)[0] + V(-.05, 0, 0), held("Right", D, J)[0] + V(.05, 0, 0); th = turn_(t); d = V(0, math.sin(th), -math.cos(th)); reach = (a.z + b.z) / 2 - .012; R = reach if math.cos(th) > 0 else 1.02; R = reach + (1.02 - reach) * (1 - math.cos(th)) / 2; out = []
        for i in range(25): u = i / 24; w = math.sin(math.pi * u) ** .62; p = a.lerp(b, .5 + (u - .5) * (1 + .20 * w)) + d * (R * w); out.append(V(p.x, p.y + .04 * w, max(.006, p.z)))
        return out
    return go(T, pel, [(0, 0, 0, 0)], arm_("Right"), arm_("Left"), F, [("Turn from the wrists", 0, 1), ("Quiet, springy ankles", per * 2, 2), ("Double-under", n * per + .28, 3), ("Tall, soft knees", n * per + .74, 4)], (148, 7, 3.6), .36, focus=(0, .05, .95), air=air, hand=FIST, gaze=(0, 6, 1.45), breath=0,
              props=[dict(mesh="handle", fn=lambda D, J, t, s=s: held(s, D, J)) for s in SIDES], cords=[dict(fn=cord, r=.007, rgb=LIME)])


@drill("scissor-split-jumps")
def scissor_jumps():
    H = 1.25; T = 2 * H; off, ld = .62, 1.02; y0, y1 = .50, -.40; pel, air = [], []
    for i in range(2): a = i * H; pel += [(a + .10, 0, .03, .64, 0, 8, 0), (a + .36, 0, .03, .62, 0, 9, 0), (a + off, 0, .03, .93, 0, 5, 0), (a + ld, 0, .03, .89, 0, 6, 0)]; air.append((a + off, a + ld))
    f = lambda t, y, l: step(t, (0, y), 0, lift=l, hop=.12, kick=30, land=12 if y > 0 else 40, hold=0 if y > 0 else 38); R = [f(ld, y1, H + off), f(H + ld, y0, T + off)]; L = [f(ld, y0, H + off), f(H + ld, y1, T + off)]
    for q in R: q["at"] = (.11, q["at"][1]); q["yaw"] = 3
    for q in L: q["at"] = (-.11, q["at"][1]); q["yaw"] = -3
    fw, bk = ((.20, .55, -.81), (-.06, .74, .67)), ((.30, -.52, -.80), (.10, .66, .20)); up = ((.30, .30, -.90), (-.02, .92, .38)); r_ = [(.20, *bk), (.55, *bk), (.82, *up), (H + .20, *fw), (H + .55, *fw), (H + .82, *up)]; l_ = [(.20, *L_(fw)), (.55, *L_(fw)), (.82, *L_(up)), (H + .20, *L_(bk)), (H + .55, *L_(bk)), (H + .82, *L_(up))]
    return go(T, pel, [(0, 0, 2, 0)], r_, l_, {"Right": R, "Left": L}, [("Half-lunge, torso tall", 0, 1), ("Drive straight up", .45, 2), ("Swap in the air", .72, 2), ("Land opposite, quietly", ld, 3), ("And again", H + .45, 4)], (76, 8, 3.5), .82, focus=(0, .04, .84), air=air, gaze=(0, 6, 1.4), breath=0)


@drill("depth-drop-lateral-exit")
def depth_drop():
    H = 5.6; T = 2 * H; bx = V(0, -.18, .268); pel, air, R, L, cues = [], [], [], [], []; F = {"Right": R, "Left": L}
    for i, o in enumerate((1, -1)):
        a = i * H; out, inn = ("Right", "Left") if o > 0 else ("Left", "Right"); y = .52; so = lambda n: 1 if n == "Right" else -1
        k = lambda t, x, yy, z, h=0, lean=8, roll=0: pel.append((a + t, x * o, yy, z, h * o, lean, roll * o))
        k(0, 0, -.20, 1.225, 0, 4); k(.35, 0, -.18, 1.215, 0, 6); k(.62, 0, .02, 1.17, 0, 9); k(.70, 0, .12, 1.13, 0, 9); air.append((a + .70, a + .92)); k(.92, 0, .36, .90, 0, 14); k(1.04, .02, .40, .70, 0, 25); k(1.20, .20, .42, .80, 4, 20, -7); k(1.42, .72, .44, .80, 6, 16, -6); k(1.66, 1.30, .45, .78, 4, 17, 0); k(1.86, 1.62, .45, .70, 0, 24, 5); k(2.80, 1.62, .45, .72, 0, 22, 4)
        k(3.10, 1.50, .44, .86, -30, 10); k(3.55, 1.10, .28, .955, -78, 5); k(4.00, .66, .06, .965, -74, 6); k(4.35, .30, -.10, 1.05, -48, 12); k(4.75, .06, -.19, 1.20, -14, 8); k(5.15, 0, -.20, 1.225, 0, 4)
        add_ = lambda n, t, x, yy, yaw, l, **q: F[n].append(step(a + t, (x * o, yy), yaw * o, lift=a + l, **{**dict(hop=.06, kick=26, land=9), **q}))
        add_(out, .92, .26, y, 14, 1.24, hop=.02, kick=30, land=22); add_(inn, .925, -.26, y, -14, 1.30, hop=.02, kick=30, land=22)
        add_(out, 1.44, 1.02, y + .02, 20, 1.60); add_(inn, 1.62, .86, y, -4, 1.74); add_(out, 1.86, 1.90, y + .02, 16, 3.22, hop=.07, kick=24, land=-6); add_(inn, 1.92, 1.22, y - .02, -10, 2.92, hop=.05, kick=16, land=10)
        add_(inn, 3.26, 1.02, .36, -72, 3.66, land=-10); add_(out, 3.62, .78, .34, -76, 4.02, land=-10); add_(inn, 4.08, .16, -.06, -52, 4.42, z=bx.z - .0, hop=.16, kick=30, land=6); add_(out, 4.60, .12, -.06, 8, 5.2, z=bx.z, hop=.12, kick=30, land=6); add_(inn, 4.98, -.12, -.06, -8, H + .50, z=bx.z, hop=.05, kick=16, land=6)
        # the next exit leads with the other foot, so both feet reset on the box
        F[out][-1]["lift"] = a + H + .36
        cues += [("Step off, do not jump", a + .30, 1), ("Land loaded", a + .92, 1), ("Explode sideways", a + 1.10, 2), ("Brake and hold", a + 1.86, 3), ("Other exit" if o > 0 else "Back on the box", a + 3.0, 4)]
    for n in SIDES: F[n].sort(key=lambda q: q["t"])
    r_, l_ = [], []
    for i, o in enumerate((1, -1)):
        a = i * H; sw = ((.62, .20, -.76), (.02, .84, .45)), ((.30, .50, -.81), (-.25, .88, .35))
        for t, g in ((0, SIDE), (.5, ((.34, .02, -.94), (.10, .60, -.70))), (.80, ((.52, .10, -.84), (.10, .84, .20))), (1.04, GUARD), (1.4, sw[0]), (1.86, GUARD), (2.8, GUARD), (3.4, SIDE), (5.1, SIDE)): r_.append((a + t, *g)); l_.append((a + t, *L_(g)))
    return go(T, pel, [(0, 0, 2, 0), (1.04, 0, 8, 0), (1.9, 0, 8, 0), (2.8, 0, 8, 0), (3.4, 0, 2, 0), (H, 0, 2, 0), (H + 1.04, 0, 8, 0), (H + 2.8, 0, 8, 0), (H + 3.4, 0, 2, 0)], r_, l_, F, cues, (172, 11, 4.3), 1.04, focus=(0, 0, .85), roams=True, air=air, props=[dict(mesh="box", at=(0, -.23, 0))], gaze=(0, 5, 1.0), breath=0)


@drill("walking-lunge-thoracic-twist")
def walking_lunge():
    H = 7.4; T = 2 * H; pel, che, R, L, cues, ra, la = [], [], [], [], [], [], []; F = {"Right": R, "Left": L}
    for i, d in enumerate((1, -1)):
        a = i * H; h0 = 0 if d > 0 else 180; W = lambda x, y: (x * d, y * d); k = lambda t, x, y, z, lean, h=0: pel.append((a + t, *W(x, y), z, h0 + h, lean, 0))
        s0, s1, s2, s3 = -1.45, -.30, .85, 1.25
        k(0, 0, s0 - .10, .965, 3); k(.30, 0, s0 - .02, .95, 6); k(.70, 0, s0 + .48, .80, 20); k(1.10, 0, s1 - .44, .56, 44); k(1.45, 0, s1 - .42, .515, 62); k(2.65, 0, s1 - .42, .52, 56); k(3.05, 0, s1 - .30, .74, 28); k(3.40, 0, s1 + .10, .90, 14); k(3.80, 0, s1 + .55, .72, 30); k(4.10, 0, s2 - .44, .56, 44); k(4.45, 0, s2 - .42, .515, 62); k(5.65, 0, s2 - .42, .52, 56); k(6.05, 0, s2 - .28, .76, 26); k(6.45, 0, s3 - .22, .955, 6); k(6.70, 0, s3 - .06, .965, 3, 40 * d); k(7.20, 0, -s0 + .0, .965, 3, 175 * d)
        c_ = lambda t, tw, b: che.append((a + t, tw, b, 0)); c_(0, 0, 2); c_(1.10, 0, 14); c_(1.45, 0, 14); c_(2.05, 66, 4); c_(2.65, 66, 4); c_(3.05, 8, 8); c_(3.40, 0, 4); c_(4.10, 0, 14); c_(4.45, 0, 14); c_(5.05, -66, 4); c_(5.65, -66, 4); c_(6.05, -8, 8); c_(6.5, 0, 2)
        st = lambda n, t, x, y, yaw, l, **q: F[n].append(step(a + t, W(x, y), h0 + yaw, lift=a + l, **{**dict(hop=.08, kick=36, land=-16), **q})); back = dict(hold=0)
        st("Right", .95, .11, s1, 2, 3.62, hold=lambda t, a=a: 40 * smooth((t % T - a - 2.7) / .5)); st("Left", 3.85, -.11, s2, -2, 6.22, hold=lambda t, a=a: 40 * smooth((t % T - a - 5.7) / .4)); st("Right", 4.02, .11, s1 + .06, 2, 5.98, hold=46, hop=.03, kick=46, land=0)
        st("Right", 6.40, .11, s3, 4, 6.72, hop=.06, land=-8); st("Left", 6.58, -.11, s3, -4, 6.95, hop=.05, land=8)
        # turn on the spot, then face back down the lane
        q = 180 * (1 if d > 0 else -1); R.append(step(a + 7.0, W(-.11, -s0 + .0 - .20), h0 + q + 4, lift=a + H + .36, hop=.05, kick=18, land=9)); L.append(step(a + 7.25, W(.11, -s0 - .20), h0 + q - 4, lift=a + H + 2.98, hop=.05, kick=18, land=9, hold=lambda t, a=(a + H) % T: 52 * smooth((t % T - a - .55) / .4) * (t % T < a + 3.4)))
        fl = lambda n, x, y: ((*W(x, y - .13), .105), (.5 * d * (1 if n == "Right" else -1), -.6 * d, .4), ((0, .80 * d, -.60), (0, -.60 * d, -.80)))   # on the fingertips
        side_ = lambda s: (lambda D, J: J["Spine2"] + D["Spine2"] @ (V(-.30 if s == "Right" else .30, -.10, -.38)))
        sd = lambda s: (side_(s), (lambda D, J: D["Spine2"] @ V(0, .9, -.2)), (lambda D, J: (D["Spine2"] @ V(0, -.25, -.97), D["Spine2"] @ V(.97 if s == "Right" else -.97, 0, 0))))
        up = lambda s: ((lambda D, J: J["Spine2"] + D["Spine2"] @ (HEAD[s + "Arm"] - HEAD["Spine2"]) + (D["Spine2"] @ V(-.99 if s == "Right" else .99, .05, .10)).normalized() * .522), (lambda D, J: D["Spine2"] @ V(0, .9, -.1)), (lambda D, J: (D["Spine2"] @ V(-.99 if s == "Right" else .99, .05, .10), D["Spine2"] @ V(0, -1, 0))))
        for lst, s, dn, op in ((la, "Left", (1.50, 2.58, fl("Left", -.14, s1 - .01 + .0)), (4.35, 5.0, 5.62)), (ra, "Right", (4.50, 5.58, fl("Right", .14, s2 - .01 + .0)), (1.35, 2.0, 2.62))):
            ev = [(0, sd(s)), (dn[0] - .5, sd(s)), (dn[0], dn[2]), (dn[1], dn[2]), (dn[1] + .42, sd(s)), (op[0], sd(s)), (op[1], up(s)), (op[2], up(s)), (op[2] + .6, sd(s)), (7.0, sd(s))]
            for t, e in sorted(ev, key=lambda e: e[0]): lst.append((a + t, *e))
        cues += [("Long lunge", a + .35, 1), ("Opposite hand down", a + 1.1, 2), ("Open to the ceiling", a + 1.55, 3), ("Step through", a + 2.75, 4), ("Other side", a + 4.0, 2), ("Open to the ceiling", a + 4.55, 3), ("Stand tall and turn", a + 5.9, 4)]
    for n in SIDES:
        F[n].sort(key=lambda q: q["t"])
        for i, q in enumerate(F[n]): q["lift"] = min(q["lift"], (F[n][(i + 1) % len(F[n])]["t"] + (T if i == len(F[n]) - 1 else 0)) - .16)
    return go(T, pel, che, dict(ik=ra), dict(ik=la), F, cues, (62, 11, 3.7), 2.3, focus=(0, 0, .7), roams=True, gaze=None, breath=.3, local=True, arm_frame="chest")


# ---- rackets and cones off court -----------------------------------------------------------------------------------------------------------------
@drill("wall-shuttle-drive-rally")
def wall():
    from court import Rally
    T, y = 2.64, 1.78; r = Rally(base=(0, 0)); r.z0 = .86; r.cue("Racket up", 0, 1); cs = (.36, 1.02, 1.68, 2.34)
    for i, c in enumerate(cs):
        back = i % 2 == 1; nxt = (cs[i + 1] if i < 3 else cs[0] + T); r.punch(c, back, "drive", shift=(.02, .03)); r.hold(min(c + .33, T)) if c + .33 < T else None; r.cue("Backhand tap" if back else "Forehand tap", c - .10, 2 if i < 2 else 3)
    r.pel = [k for k in r.pel if k[0] < T - .02]; r.p = None; r.build(T); W_ = [V(.10, y - .03, 1.50), V(-.10, y - .03, 1.50)] * 2; pts = [r.p.sweet(c) for c in cs]; r.legs = []; vin, vout = {}, {}
    for i, c in enumerate(cs):
        n = (cs[i + 1] if i < 3 else cs[0] + T) - c; j = (i + 1) % 4; a, da = throw(pts[i], W_[i], dur=n * .46); b, db = throw(W_[i], pts[j], dur=n * .54); r.legs += [dict(name="out", t=c, dur=da, path=a, crosses=False, v=float(np.linalg.norm(a[1] - a[0]) * (len(a) - 1) / da)), dict(name="in", t=c + da, dur=db, path=b, crosses=False)]
        vout[i], vin[j] = (a[1] - a[0]) * (len(a) - 1) / da, (b[-1] - b[-2]) * (len(b) - 1) / db
    for i, c in enumerate(cs): r.p.face_at(c, Vector(vout[i] - vin[i]).normalized(), -1 if i % 2 else 1)
    r.p.settle_grip(); r.gazes(); return Drill(r.p, r.cues, (58, 10, 3.7), .36, focus=(0, .55, .98), legs=r.legs, gaze=r.gaze, props=[dict(mesh="wall", at=(0, y, 0))])


@drill("cone-box-alactic-intervals")
def cones():
    from court import Rally
    A, B, C = (-1.75, -2.0), (-1.75, 1.62), (1.75, 1.62); r = Rally(base=A, heading=0); r.guard = (GUARD, L_(GUARD)); r.ra(0, GUARD); r.la(0, L_(GUARD)); r.cue("Sprint from the cone", 0, 1); z = .80
    def brake(p, h, lead): return {"R": (add_(p, h, .34, .06), h + 14, lead), "L": (add_(p, h, -.34, .06), h - 14, lead)}
    from court import add as add_
    r.travel(1.45, (*B, .72, 0, 24, 0), "RLRLRLR"[0:7], {"R": (add_(B, 0, .26, .36), 6, -14), "L": (add_(B, 0, -.28, .04), -14, 6)}, run=.92, m0=.5, m1=.25, lean=26, width=.09, first=.06, push=True, sprint=True); r.cue("Drop the hips, brake", 1.40, 1); r.arms(1.45); r.body(1.62, *B, .70, 0, 26); r.t = 1.62
    r.travel(3.10, (*C, .72, 0, 22, 4), "RLRLRLRL", {**brake(C, 0, 6), "R": (add_(C, 0, .46, .06), 14, 4)}, run=.76, m0=.5, m1=.3, lean=21, width=.27, first=.08, push=True); r.cue("Shuffle, feet never cross", 1.75, 1); r.arms(3.1); r.cue("Plant the outside leg", 2.98, 2); r.body(3.24, *C, .70, -20, 24, 5); r.t = 3.24
    r.travel(4.98, (A[0] + .10, A[1] + .10, .74, -135, 18, 0), "LRLRLRLR", brake((A[0] + .10, A[1] + .10), -135, 2), run=.92, m0=.5, m1=.25, lean=24, width=.09, first=.06, push=True, sprint=True); r.cue("Drive back diagonally", 3.3, 2); r.arms(5.0)
    r.recover(5.72, "RLRL"); r.cue("Turn and go again", 5.1, 3); T = 5.82; r.T = T; r.ra(T - .02, GUARD)
    r.build(T, racket=False); g = [V(-1.75, 6, 1.0)]; F_ = curve([(0, (0, 6, 1.1)), (3.0, (0, 6, 1.1)), (3.5, (-4, -4, 1.0)), (4.7, (-4, -4, 1.0)), (5.4, (0, 6, 1.1))], T)
    return Drill(r.p, r.cues, (150, 19, 5.2), 1.0, focus=(0, -.1, .7), roams=True, props=[dict(mesh="cone", at=(x * 2.1, y * 2.1 - .1, 0)) for x in (-1, 1) for y in (-1, 1)], gaze=lambda t: V(*F_(t)))
