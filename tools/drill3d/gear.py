"""Everything that is not the athlete: equipment meshes (metres, coloured per part), and a Blender stage for reviews."""
import bpy, math
import numpy as np
from rig import *

VIOLET, LIME, INK, STEEL, WHITE = (.36, .16, .74), (.60, .86, .10), (.05, .05, .07), (.55, .57, .62), (.93, .93, .95)
WOOD, RUBBER, MAT, FELT, ORANGE, WALL = (.72, .50, .30), (.10, .10, .12), (.27, .20, .52), (.80, .93, .16), (.98, .42, .10), (.80, .79, .85)


def lathe(profile, seg=24, axis="Z"):
    """(height, radius) pairs turned round an axis."""
    v, f = [], []
    for h, r in profile:
        for i in range(seg):
            a = 2 * math.pi * i / seg; p = (r * math.cos(a), r * math.sin(a), h); v.append(p if axis == "Z" else (h, p[0], p[1]) if axis == "X" else (p[1], h, p[0]))
    for j in range(len(profile) - 1):
        for i in range(seg): a, b = j * seg + i, j * seg + (i + 1) % seg; f.append((a, b, b + seg, a + seg))
    return v, f


def box(sx, sy, sz, c=.008, at=(0, 0, 0)):
    """Chamfered box, centred on x and y, standing on z = 0."""
    v, f = [], []; X, Y = sx / 2, sy / 2
    rings = [(0, c), (c, 0), (sz - c, 0), (sz, c)]
    for z, i in rings:
        x, y = X - i, Y - i; k = c if i == 0 else c * .4
        v += [(x, -y + k, z), (x, y - k, z), (x - k, y, z), (-x + k, y, z), (-x, y - k, z), (-x, -y + k, z), (-x + k, -y, z), (x - k, -y, z)]
    for j in range(3):
        for i in range(8): a, b = j * 8 + i, j * 8 + (i + 1) % 8; f.append((a, b, b + 8, a + 8))
    f += [tuple(range(7, -1, -1)), tuple(range(24, 32))]
    return [tuple(p[i] + at[i] for i in range(3)) for p in v], f


def ball(r, seg=24, ring=14):
    return lathe([(-r * math.cos(math.pi * i / ring), max(1e-4, r * math.sin(math.pi * i / ring))) for i in range(ring + 1)], seg)


def moved(m, d): return [tuple(p[i] + d[i] for i in range(3)) for p in m[0]], m[1]


def dumbbell(w=.135, r=.036):
    head = lambda s: lathe([(s * w / 2, .001), (s * w / 2, r * .86), (s * (w / 2 + .006), r), (s * (w / 2 + .05), r), (s * (w / 2 + .056), r * .86), (s * (w / 2 + .056), .001)][::int(s)], 6, "X")
    return [(*lathe([(-w / 2 - .01, .0135), (w / 2 + .01, .0135)], 16, "X"), STEEL, 1), (*head(1), INK, 0), (*head(-1), INK, 0)]


def lever():
    """A light dumbbell gripped by one end, so its weight sits above the hand."""
    return [(*lathe([(-.05, .001), (-.05, .015), (.20, .015)], 16, "X"), STEEL, 1), (*lathe([(.19, .001), (.19, .036), (.196, .042), (.25, .042), (.256, .036), (.256, .001)], 6, "X"), VIOLET, 0)]


def bench(h=.44, l=1.1, w=.32):
    legs = [box(.05, .05, h - .07, .004, (x, y, 0)) for x in (-w / 2 + .05, w / 2 - .05) for y in (-l / 2 + .1, l / 2 - .1)]
    return [(*box(w, l, .075, .018, (0, 0, h - .075)), VIOLET, 0)] + [(*g, INK, 0) for g in legs] + [(*box(w - .06, .04, .04, .004, (0, y, .05)), INK, 0) for y in (-l / 2 + .1, l / 2 - .1)]


def cone():
    return [(*box(.24, .24, .018, .006), ORANGE, 0), (*lathe([(.016, .085), (.10, .062), (.102, .062)], 28), ORANGE, 1), (*lathe([(.102, .0615), (.155, .0475)], 28), WHITE, 1),
            (*lathe([(.155, .0475), (.262, .021), (.268, .016), (.268, .001)], 28), ORANGE, 1)]


def bricks(w=4.2, h=2.7):
    lines = [(*box(w, .006, .012, .002, (0, -.004, z)), (.70, .69, .77), 0) for z in np.arange(.45, h, .45)]
    return [(*box(w, .16, h, .01, (0, .08, 0)), WALL, 0), (*box(w, .03, .10, .006, (0, -.012, 0)), VIOLET, 0)] + lines


GEAR = {
    "dumbbell": dumbbell, "lever": lever, "bench": bench,
    "step": lambda: [(*box(.46, .34, .10, .012), INK, 0), (*box(.43, .32, .012, .004, (0, 0, .10)), VIOLET, 0)],
    "box": lambda: [(*box(.62, .50, .26, .014), WOOD, 0), (*box(.56, .44, .008, .003, (0, 0, .26)), INK, 0)],
    "mat": lambda: [(*box(.74, 2.0, .014, .005), MAT, 0)], "widemat": lambda: [(*box(1.3, 2.0, .014, .005), MAT, 0)],
    "pad": lambda: [(*box(.46, .36, .03, .012), MAT, 0)],
    "slamball": lambda: [(*ball(.125), INK, 1), (*lathe([(-.017, .1246), (-.015, .1262), (.015, .1262), (.017, .1246)], 28), LIME, 1)],
    "tennisball": lambda: [(*ball(.0335, 20, 12), FELT, 1)],
    "cone": cone, "marker": lambda: [(*lathe([(0, .15), (.006, .147), (.008, .13), (.008, .001)], 36), LIME, 1)],
    "target": lambda: [(*box(.50, .50, .006, .002), LIME, 0)],
    "wall": bricks,
    "post": lambda: [(*lathe([(0, .001), (0, .20), (.02, .20), (.026, .19), (.026, .001)], 32), INK, 1), (*lathe([(.02, .032), (2.1, .032), (2.106, .026), (2.106, .001)], 20), STEEL, 1)],
    "anchor": lambda: [(*lathe([(-.03, .001), (-.03, .040), (.03, .040), (.03, .001)], 20), VIOLET, 1)],
    "handle": lambda: [(*lathe([(-.065, .001), (-.065, .017), (.065, .017), (.065, .001)], 16, "X"), INK, 1)],
}


def held(side, D, J, out=.032, along=.078):
    """Frame of a bar in the fist: X towards the thumb, Z out of the palm."""
    w, d, l, p = HAND[side]; q = D[side + "Hand"]; x, z = q @ l, q @ p
    return grip_at(D, J, side, out, along), Matrix((x, z.cross(x), z)).transposed().to_quaternion()


def yawq(a): return Quaternion(UP, -math.radians(a))


# ------------------------------------------------------------------ review stage in Blender
def material(rgb, rough=.6, alpha=1):
    m = bpy.data.materials.new("g"); m.use_nodes = True; b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*[c ** 2.2 if alpha == 1 else c for c in rgb], 1); b.inputs["Roughness"].default_value = rough; b.inputs["Alpha"].default_value = alpha
    if alpha < 1: m.surface_render_method = "BLENDED"
    return m


def mesh_object(parts, name="gear"):
    v, f, mi, sm, mats = [], [], [], [], []
    for pv, pf, col, smooth_ in parts:
        k = len(v); v += pv; f += [tuple(i + k for i in q) for q in pf]; mi += [len(mats)] * len(pf); sm += [bool(smooth_)] * len(pf); mats.append(material(col))
    me = bpy.data.meshes.new(name); me.from_pydata(v, [], f); [me.materials.append(m) for m in mats]
    me.polygons.foreach_set("material_index", mi); me.polygons.foreach_set("use_smooth", sm); o = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(o); o.rotation_mode = "QUATERNION"; return o


class Stage:
    def __init__(s, d):
        s.made, s.cords = [], []; g = mesh_object([(*box(40, 40, .02, .001, (3, 0, -.021)), (.40, .33, .66) if d.court else (.44, .40, .60), 0)]); s.made.append(g)
        if d.court:
            q = []
            for x0, x1, y0, y1 in [(0, 6.1, -6.7, -6.66), (0, 6.1, -1.98, -1.94), (0, 6.1, -5.94, -5.9), (0, .04, -6.7, 6.7), (6.06, 6.1, -6.7, 6.7), (.46, .5, -6.7, 6.7), (5.6, 5.64, -6.7, 6.7), (3.03, 3.07, -6.7, -1.98), (0, 6.1, 1.94, 1.98)]:
                q.append((*box(x1 - x0, y1 - y0, .002, .0005, ((x0 + x1) / 2, (y0 + y1) / 2, 0)), WHITE, 0))
            s.made.append(mesh_object(q)); s.made.append(mesh_object([(*box(6.1, .02, .04, .002, (3.05, 0, 1.484)), WHITE, 0), (*box(.04, .04, 1.55, .002, (0, 0, 0)), WHITE, 0), (*box(.04, .04, 1.55, .002, (6.1, 0, 0)), WHITE, 0)]))
            n = mesh_object([(*box(6.1, .005, .72, .001, (3.05, 0, .77)), (.8, .8, .9), 0)]); n.data.materials[0] = material((.8, .8, .9), .6, .22); s.made.append(n)
        s.props = []
        for p in d.props: o = mesh_object(GEAR[p["mesh"]]()); s.props.append(o); s.made.append(o)
        import props
        s.shuttles = [props.shuttle() for _ in range(3)] if d.legs or d.shuttle else []; s.made += s.shuttles; s.racket = None
        if d.p.racket:
            import os; tex = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../output/drill3d/tex"); s.racket = props.racket(tex); s.racket.rotation_mode = "QUATERNION"; s.made.append(s.racket)
        for o in s.shuttles: o.rotation_mode = "QUATERNION"

    def update(s, d, D, J, info, t):
        for o, p in zip(s.props, d.props): o.location, o.rotation_quaternion = d.place(p, D, J, t)
        for c in s.cords: bpy.data.objects.remove(c)
        s.cords = []
        for c in d.cords:
            pts = d.cord(c, D, J, t); cu = bpy.data.curves.new("c", "CURVE"); cu.dimensions = "3D"; cu.bevel_depth = 1; sp = cu.splines.new("POLY"); sp.points.add(len(pts) - 1)
            for q, p, r in zip(sp.points, pts, np.broadcast_to(c["r"], len(pts))): q.co = (*p, 1); q.radius = float(r)
            o = bpy.data.objects.new("c", cu); cu.materials.append(material(c["rgb"])); bpy.context.scene.collection.objects.link(o); s.cords.append(o)
        if s.racket:
            r = info["racket"]; s.racket.location = r["hand"]; s.racket.rotation_quaternion = Matrix((r["face"].cross(r["shaft"]) * -1, r["shaft"], r["face"])).transposed().to_quaternion()
        live = d.shuttles(t, D, J)
        for i, o in enumerate(s.shuttles):
            o.hide_render = i >= len(live)
            if i < len(live): o.location = live[i][0]; o.rotation_quaternion = Vector(live[i][1]).to_track_quat("-Y", "Z")

    def clear(s):
        for o in s.made + s.cords: bpy.data.objects.remove(o)
