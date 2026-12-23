"""The solver must reproduce the approved clip (output/drill3d/drill.json) to the millimetre."""
import sys, os; HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import time, json
from rig import *
import smash as S, check
p = Performance(S.T, S.PELVIS, S.CHEST, S.RIGHT, S.LEFT, S.STEP, air=[(S.OFF, S.DOWN)])
t0 = time.time(); fr = [p.solve(i / 60, V(3.5, 2, 2)) for i in range(331)]; print("OUT solve s", round(time.time() - t0, 2))
old = json.load(open(os.path.join(HERE, "../../output/drill3d/drill.json")))
print("OUT sweet diff", max((f[2]["racket"]["sweet"] - Vector(o)).length for f, o in zip(fr, old["sweet"])), "pelvis diff", max((f[1]["Hips"] - Vector(o)).length for f, o in zip(fr, old["pelvis"])))
print("OUT", check.report(p, fr))
