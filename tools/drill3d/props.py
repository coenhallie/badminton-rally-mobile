"""Racket and shuttle, modelled in metres. Local racket axes: +Y butt to tip, +Z face normal, origin at the hand."""
import bpy, math, os
import numpy as np
from mathutils import Vector, Matrix
HAND = 0.085          # hand centre above the butt cap
LENGTH, HEAD_L, HEAD_W = 0.674, 0.252, 0.206
SWEET = LENGTH - HEAD_L / 2 - HAND
TIP = LENGTH - HAND


def mat(name, rgb, rough, metal=0.0, image=None):
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*rgb, 1); b.inputs["Roughness"].default_value = rough; b.inputs["Metallic"].default_value = metal
    if image:
        t = m.node_tree.nodes.new("ShaderNodeTexImage"); t.image = image
        m.node_tree.links.new(t.outputs["Color"], b.inputs["Base Color"]); m.node_tree.links.new(t.outputs["Alpha"], b.inputs["Alpha"])
        m.surface_render_method = "BLENDED"; m.use_backface_culling = False
    return m


def mesh(name, parts, mats):
    """parts: (verts, faces, material index, uvs or None)"""
    V, F, M, U = [], [], [], []
    for v, f, m, uv in parts:
        k = len(V); V += v; F += [tuple(i + k for i in q) for q in f]; M += [m] * len(f)
        U += [uv[i] if uv else (0, 0) for q in f for i in q]
    me = bpy.data.meshes.new(name); me.from_pydata(V, [], F)
    layer = me.uv_layers.new(name="UVMap")
    layer.data.foreach_set("uv", [c for u in U for c in u])
    for m in mats: me.materials.append(m)
    me.polygons.foreach_set("material_index", M); me.polygons.foreach_set("use_smooth", [True] * len(F))
    me.update(); o = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(o)
    return o


def lathe(profile, axis_y=True, seg=16):
    v, f = [], []
    for y, r in profile:
        for i in range(seg):
            a = 2 * math.pi * i / seg; v.append((r * math.cos(a), y, r * math.sin(a)))
    for j in range(len(profile) - 1):
        for i in range(seg):
            a, b = j * seg + i, j * seg + (i + 1) % seg
            f.append((a, a + seg, b + seg, b))
    return v, f


def oval(t, grow=0.0):
    c, s = math.cos(t), math.sin(t); e = 2 / 2.35
    return (HEAD_W / 2 + grow) * math.copysign(abs(c) ** e, c), (HEAD_L / 2 + grow) * math.copysign(abs(s) ** e, s)


def racket(tex_dir):
    n = 512
    px = np.zeros((n, n, 4), np.float32); px[..., :3] = (.95, .97, 1)
    lines = np.zeros((n, n), np.float32)
    for k in range(1, 22):
        c = k * n / 22
        d = np.abs(np.arange(n) + .5 - c); w = np.clip(1.9 - d, 0, 1)
        lines = np.maximum(lines, w[None, :]); lines = np.maximum(lines, w[:, None])
    yy, xx = np.mgrid[0:n, 0:n]; u, v = (xx + .5) / n * 2 - 1, (yy + .5) / n * 2 - 1
    inside = (np.abs(u) ** 2.35 + np.abs(v) ** 2.35) < 1
    px[..., 3] = np.maximum(lines * .92, .05) * inside
    img = bpy.data.images.new("strings", n, n, alpha=True); img.pixels.foreach_set(px.ravel())
    img.filepath_raw = os.path.join(tex_dir, "strings.png"); img.file_format = "PNG"; img.save(); img.pack()
    cy = SWEET
    parts = []
    # frame: box section with rounded corners, slightly deeper than wide
    seg, sec, v, f = 72, 8, [], []
    for i in range(seg):
        t = 2 * math.pi * i / seg
        for j in range(sec):
            a = 2 * math.pi * j / sec
            x, y = oval(t, 0.0046 * math.cos(a)); v.append((x, cy + y, 0.0062 * math.sin(a)))
    for i in range(seg):
        for j in range(sec):
            a, b = i * sec + j, i * sec + (j + 1) % sec; c, d = ((i + 1) % seg) * sec + j, ((i + 1) % seg) * sec + (j + 1) % sec
            f.append((a, b, d, c))
    top = [q for q in f if True]
    flash = [i for i, q in enumerate(top) if (q[0] // sec) in list(range(4, 15)) + list(range(22, 33))]
    fs = set(flash)
    parts.append((v, [q for i, q in enumerate(f) if i not in fs], 0, None)); parts.append((v, [q for i, q in enumerate(f) if i in fs], 1, None))
    neck = cy - HEAD_L / 2
    parts.append((*lathe([(neck + .004, .0050), (neck - .012, .0046), (neck - .02, .0036), (0.205 - HAND, .0036)], seg=10), 2, None))
    parts.append((*lathe([(0.205 - HAND, .0040), (0.19 - HAND, .0085), (0.165 - HAND, .0125), (0.16 - HAND, .0132)], seg=12), 0, None))
    grip = [(0.16 - HAND - i * .16 / 20, .0136 + (.0008 if i % 2 else 0)) for i in range(20)] + [(-HAND + .008, .0145), (-HAND, .0155), (-HAND - .001, .0)]
    parts.append((*lathe(grip, seg=12), 3, None))
    w, h = HEAD_W / 2, HEAD_L / 2
    parts.append(([(-w, cy - h, 0), (w, cy - h, 0), (w, cy + h, 0), (-w, cy + h, 0)], [(0, 1, 2, 3)], 4, [(0, 0), (1, 0), (1, 1), (0, 1)]))
    return mesh("Racket", parts, [mat("RacketFrame", (.93, .94, .97), .25, .1), mat("RacketFlash", (.36, .16, .74), .28, .1),
                                  mat("RacketShaft", (.03, .03, .05), .3, .3), mat("Grip", (.55, .86, .10), .8), mat("Strings", (1, 1, 1), .5, image=img)])


def shuttle():
    """Cork leads along -Y; feathers open towards +Y. Origin at the cork's centre."""
    parts = []
    R = .0132
    cap = [(-R * math.cos(a) , R * math.sin(a)) for a in np.linspace(0.02, math.pi / 2, 7)]
    parts.append((*lathe(cap + [(.011, R), (.012, .0118)], seg=16), 0, None))
    parts.append((*lathe([(.0085, .01335), (.0125, .01335)], seg=16), 1, None))
    for i in range(16):
        a = 2 * math.pi * i / 16; rot = Matrix.Rotation(a, 3, "Y")
        prof = [(.012, .0110, .0008), (.040, .0185, .0011), (.044, .0195, .0062), (.060, .0245, .0082), (.074, .0295, .0080), (.082, .0325, .0045)]
        v, f = [], []
        for y, r, w in prof:
            lean = .0024 * (y / .08)
            v += [tuple(rot @ Vector((-w, y, r - lean))), tuple(rot @ Vector((0, y, r + .0006))), tuple(rot @ Vector((w, y, r + lean)))]
        for j in range(len(prof) - 1):
            for k in (0, 1):
                q = j * 3 + k; f.append((q, q + 1, q + 4, q + 3))
        parts.append((v, f, 2, None))
    for y, r in ((.028, .0152), (.036, .0174)):
        parts.append((*lathe([(y, r), (y + .0012, r + .0004)], seg=16), 3, None))
    m = [mat("Cork", (.93, .92, .88), .5), mat("Band", (.36, .16, .74), .4), mat("Feather", (.97, .97, .95), .65), mat("Thread", (.6, .86, .2), .6)]
    m[2].use_backface_culling = m[3].use_backface_culling = False
    return mesh("Shuttle", parts, m)
