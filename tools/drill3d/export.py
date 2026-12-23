"""Writes what the apps ship, into drill3d/ at the root of the repo:

    kit.bin            the athlete, racket, shuttle, net and equipment, with materials and finger poses
    tex/*.webp         textures
    motion/<id>.bin    one drill: joint keys, gear, shuttle flights, cues, camera

Every .bin is [u32 length][JSON, space-padded to 4 bytes][little-endian blobs]. JSON refers to blobs as [byte offset, count].
Rotations are in rest axes: world = parent * local. Z is up, metres, the net at y = 0.

    ./bl.sh export.py kit | motion [ids]
"""
import json, math, os, struct, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
from bake import *
import gear, props as made
ROOT = os.path.normpath(os.path.join(HERE, "../../drill3d")); TEX = os.path.join(HERE, "../../output/drill3d/tex"); RATE = 120
JOINTS = ORDER; HALF = {s + c + "Half": s + c for s in SIDES for c in ("Arm", "ForeArm", "UpLeg", "Leg")}


class Blob:
    def __init__(s): s.b = bytearray()

    def add(s, a, dtype):
        a = np.asarray(a, dtype); s.b += b"\0" * (-len(s.b) % 4); o = len(s.b); s.b += a.tobytes(); return [o, int(a.size)]

    def write(s, path, head):
        j = json.dumps(head, separators=(",", ":")).encode(); j += b" " * (-len(j) % 4); os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as f: f.write(struct.pack("<I", len(j)) + j + bytes(s.b))
        return os.path.getsize(path)


# ------------------------------------------------------------------ meshes: 32 bytes a vertex
VERT = np.dtype([("p", "<f4", 3), ("n", "i1", 4), ("uv", "<f4", 2), ("j", "u1", 4), ("w", "u1", 4)])


def corners(o, skinned):
    """Vertices split where normal or texture coordinate differs, per material."""
    me = o.data; me.calc_loop_triangles(); L = len(me.loops)
    vi = np.zeros(L, int); me.loops.foreach_get("vertex_index", vi); P_ = np.zeros(len(me.vertices) * 3, "f4"); me.vertices.foreach_get("co", P_); P_ = P_.reshape(-1, 3)
    N = np.zeros(L * 3, "f4"); me.corner_normals.foreach_get("vector", N); N = N.reshape(-1, 3); uv = np.zeros((L, 2), "f4")
    if me.uv_layers: u = np.zeros(L * 2, "f4"); me.uv_layers.active.data.foreach_get("uv", u); uv = u.reshape(-1, 2); uv[:, 1] = 1 - uv[:, 1]
    j, w = np.zeros((len(me.vertices), 4), "u1"), np.zeros((len(me.vertices), 4), "u1")
    if skinned:
        idx = {g.index: JOINTS.index(g.name.replace(P, "")) for g in o.vertex_groups if g.name.replace(P, "") in JOINTS}
        for v in me.vertices:
            g = sorted(((e.weight, idx[e.group]) for e in v.groups if e.group in idx and e.weight > 1e-4), reverse=True)[:4]; t = sum(a for a, _ in g); q = [int(a / t * 255 + .5) for a, _ in g]; q[0] += 255 - sum(q)
            for k, (a, (_, b)) in enumerate(zip(q, g)): j[v.index, k], w[v.index, k] = b, a
    tri = np.zeros(len(me.loop_triangles) * 3, int); me.loop_triangles.foreach_get("loops", tri); mi = np.zeros(len(me.loop_triangles), int); me.loop_triangles.foreach_get("material_index", mi)
    rec = np.zeros(L, VERT); rec["p"] = P_[vi]; rec["n"][:, :3] = np.round(N * 127); rec["uv"] = np.round(uv, 5); rec["j"], rec["w"] = j[vi], w[vi]
    uniq, inv = np.unique(rec, return_inverse=True); return uniq, inv.reshape(-1)[tri].reshape(-1, 3), mi, [m.name for m in me.materials]


def kit():
    b, meshes, mats, V_, I_ = Blob(), {}, {}, [], []                      # every mesh shares one vertex and one index buffer

    def put(name, o, skinned=False, rename=None):
        v, tri, mi, names = corners(o, skinned); base, first, parts = sum(map(len, V_)), sum(map(len, I_)), []
        for k, m in enumerate(names):
            t = tri[mi == k].ravel() + base
            if len(t): parts.append(dict(material=rename[k] if rename else m, first=first, count=len(t))); first += len(t); I_.append(t)
        V_.append(v); assert base + len(v) < 65536; meshes[name] = parts

    def lin(c): return [round(float(x), 4) for x in c]
    for n in ("Body", "Eyes", "Shirt", "Shorts", "Socks", "Shoes", "Hair", "Eyebrows", "Eyelashes"): put(n.lower(), bpy.data.objects[n], True)
    mats.update({
        "Skin": dict(tex="skin_tone", nrm="skin_normal", ns=.6, r=.58, env=.9), "Eyes": dict(tex="eyes", r=.3), "Hair": dict(tex="hair_diffuse", r=.7, env=.5, a="hair"),
        "Eyebrows": dict(tex="eyebrows", r=.8, env=.4, a="blend"), "Eyelashes": dict(tex="eyelashes", r=.8, env=.4, a="blend"),
        "Shirt": dict(tex="jersey", left="jersey_left", nrm="jersey_normal", ns=1, r=.78), "Shorts": dict(tex="shorts", nrm="shorts_folds", ns=1, r=.82),
        "Socks": dict(tex="socks", nrm="knit_normal", ns=.3, nt=12, r=.9), "Shoes": dict(tex="shoes", r=.42)})
    for name, o in (("racket", made.racket(TEX)), ("shuttle", made.shuttle())):
        put(name, o)
        for m in o.data.materials:
            n = m.node_tree.nodes["Principled BSDF"].inputs
            mats[m.name] = dict(c=lin(n["Base Color"].default_value[:3]), r=round(n["Roughness"].default_value, 3), m=round(n["Metallic"].default_value, 3))
    mats["Strings"] = dict(tex="strings", r=.5, a="strings"); mats["Feather"]["two"] = 1

    def parts(name, ps):
        o = gear.mesh_object(ps, name); names = []
        for _, _, c, smooth_ in ps:
            k = "g" + "".join(f"{int(x * 255):02x}" for x in c); names.append(k); metal = c == gear.STEEL
            mats[k] = dict(c=lin(x ** 2.2 for x in c), r=.32 if metal else .55, m=.7 if metal else 0)
        put(name, o, rename=names); bpy.data.objects.remove(o)
    for name, f in gear.GEAR.items(): parts(name, f())
    # the net: posts, tape sagging from 1.55 m at the posts to 1.524 m, and the mesh as one curved sheet
    sag = lambda x: .026 * (1 - (x / 3.05 - 1) ** 2); N = 24; tape, f = [], []
    for i in range(N + 1):
        x = 6.1 * i / N; z = 1.55 - sag(x); tape += [(x, -.006, z), (x, .006, z), (x, .006, z - .075), (x, -.006, z - .075)]
        if i: k = i * 4; f += [(k - 4 + a, k + a, k + (a + 1) % 4, k - 4 + (a + 1) % 4) for a in range(4)]
    f += [(0, 1, 2, 3), (N * 4 + 3, N * 4 + 2, N * 4 + 1, N * 4)]
    posts = [(*gear.moved(gear.lathe(pr, 20), (x, 0, 0)), c, 1) for x in (-.02, 6.12) for pr, c in (([(0, .024), (1.55, .02), (1.553, .001)], (.80, .77, .92)), ([(0, .15), (.045, .13), (.05, .125), (.05, .001)], (.14, .115, .28)))]
    parts("net", posts + [(tape, f, gear.WHITE, 0)])
    me = bpy.data.meshes.new("sheet"); v = [(6.1 * i / N, 0, 1.475 - sag(6.1 * i / N) - .70 * j) for i in range(N + 1) for j in (0, 1)]; me.from_pydata(v, [], [(2 * i, 2 * i + 2, 2 * i + 3, 2 * i + 1) for i in range(N)])
    me.materials.append(bpy.data.materials.new("Net")); uv = me.uv_layers.new(name="UVMap")
    for l in me.loops: x, k = v[l.vertex_index][0], l.vertex_index % 2; uv.data[l.index].uv = (x / .045, 1 - k * .70 / .045)
    put("netting", bpy.data.objects.new("sheet", me)); mats["Net"] = dict(c=[.80, .76, 1.0], r=.9, a="net")
    poses = {n: [[round(x, 5) for x in hands.POSES[s, n][f"{s}Hand{f}{k}"]] for s in ("Left", "Right") for f in ("Thumb", "Index", "Middle", "Ring", "Pinky") for k in "123"] for n in hands.CURL}
    v = np.concatenate(V_); vb = b.add(np.frombuffer(v.tobytes(), "u1"), "u1"); ib = b.add(np.concatenate(I_), "<u2")
    head = dict(vertices=[vb[0], len(v)], indices=ib, joints=JOINTS, parents=[JOINTS.index(PARENT[n]) if PARENT[n] else -1 for n in JOINTS], heads=[[round(x, 5) for x in HEAD[n]] for n in JOINTS],
                half=[[JOINTS.index(h), JOINTS.index(c)] for h, c in HALF.items()], fingers=[JOINTS.index(f"{s}Hand{f}{k}") for s in ("Left", "Right") for f in ("Thumb", "Index", "Middle", "Ring", "Pinky") for k in "123"],
                poses=poses, meshes=meshes, materials=mats, sweet=SWEET, credits="Shorts: 'Male swimming trunks 01' by Mindfront, CC BY 4.0, refitted and repainted. Shoes: 'Tennis shoes' by punkduck, CC BY 3.0, repainted.")
    print("OUT kit KB", b.write(os.path.join(ROOT, "kit.bin"), head) // 1024, "vertices", len(v), "triangles", ib[1] // 3)
    code = "import sys\nfrom PIL import Image\nfor a in sys.argv[2:]:\n    n,src,size,q=a.split(',');i=Image.open(src);i=i.convert('RGBA' if 'A' in i.getbands() else 'RGB');i=i.resize((int(size),)*2,Image.LANCZOS) if i.width!=int(size) else i;i.save(sys.argv[1]+'/'+n+'.webp',quality=int(q),method=6,exact=True)"
    src = dict(skin_tone=("skin_tone.jpg", 1024, 88), skin_normal=("skin_normal.jpg", 1024, 84), eyes=("eyes.png", 512, 88), hair_diffuse=("hair_diffuse.png", 1024, 84), eyebrows=("eyebrows.png", 512, 80), eyelashes=("eyelashes.png", 512, 80),
               jersey=("jersey.png", 1024, 88), jersey_left=("jersey_left.png", 1024, 88), jersey_normal=("jersey_normal.png", 1024, 88), shorts=("shorts.png", 1024, 86), shorts_folds=("shorts_folds.png", 1024, 86), socks=("socks.png", 512, 86), knit_normal=("knit_normal.png", 256, 86), shoes=("shoes.jpg", 1024, 88), strings=("strings.png", 512, 90))
    os.makedirs(os.path.join(ROOT, "tex"), exist_ok=True); subprocess.run(["python3", "-c", code, os.path.join(ROOT, "tex")] + [f"{n},{os.path.join(TEX, f)},{z},{q}" for n, (f, z, q) in src.items()], check=True)


# ------------------------------------------------------------------ motion
def angle(a, b): return 2 * np.degrees(np.arccos(np.clip(np.abs(np.sum(a * b, -1)), 0, 1)))


def slerp(a, b, u):
    d = np.sum(a * b, -1, keepdims=True); b = np.where(d < 0, -b, b); d = np.clip(np.abs(d), 0, 1); th = np.arccos(d); s = np.sin(th); u = u[..., None]
    with np.errstate(divide="ignore", invalid="ignore"): w0, w1 = np.where(s > 1e-4, np.sin((1 - u) * th) / s, 1 - u), np.where(s > 1e-4, np.sin(u * th) / s, u)
    q = a * w0 + b * w1; return q / np.linalg.norm(q, axis=-1, keepdims=True)


def thin(x, tol, rot):
    """The fewest frames from which straight interpolation gives every frame back within tol (degrees or metres)."""
    keep, todo = {0, len(x) - 1}, [(0, len(x) - 1)]
    if (angle(x, x[:1]) if rot else np.linalg.norm(x - x[:1], axis=-1)).max() < tol * .5: return [0]
    while todo:
        a, b = todo.pop()
        if b - a < 2: continue
        u = np.arange(1, b - a) / (b - a); y = slerp(np.repeat(x[a:a + 1], len(u), 0), np.repeat(x[b:b + 1], len(u), 0), u) if rot else x[a] + (x[b] - x[a]) * u[:, None]
        e = angle(y, x[a + 1:b]) if rot else np.linalg.norm(y - x[a + 1:b], axis=-1); k = int(e.argmax())
        if e[k] > tol: k += a + 1; keep.add(k); todo += [(a, k), (k, b)]
    return sorted(keep)


def motion(did):
    d = build(did); N = int(round(d.T * RATE)); fr = [d.solve(i / RATE)[:3] for i in range(N + 1)]; b = Blob(); nets = []
    fingers = {j for j in JOINTS if any(f in j for f in ("Thumb", "Index", "Middle", "Ring", "Pinky"))}; drop = fingers | set(HALF)

    def q4(x): x = np.asarray(x, float).reshape(-1, 4); return np.round(x / np.linalg.norm(x, axis=1, keepdims=True) * 32767)

    def rot(x, tol=.07):
        x = np.array(x, float)
        for i in range(1, len(x)):
            if x[i] @ x[i - 1] < 0: x[i] *= -1
        k = thin(x, tol, True); nets.append(len(k)); return [len(k), b.add(k, "<u2")[0], b.add(q4(x[k]), "<i2")[0]]

    def pos(x, tol=.0004): x = np.array(x, float); k = thin(x, tol, False); return [len(k), b.add(k, "<u2")[0], b.add(x[k], "<f4")[0]]
    rel = {n: [tuple(f[0][PARENT[n]].inverted() @ f[0][n]) if PARENT[n] else tuple(f[0][n]) for f in fr] for n in JOINTS if n not in drop}
    head = dict(id=did, T=d.T, rate=RATE, court=bool(d.court), roams=bool(d.roams), focus=[round(float(x), 3) for x in d.focus], view=[float(x) for x in d.view], poster=round(float(d.poster), 3),
                cues=[dict(label=a, seconds=t, step=n) for a, t, n in d.cues], hips=pos([tuple(f[1]["Hips"]) for f in fr]), joints={str(JOINTS.index(n)): rot(x) for n, x in rel.items()}, hand={s: [dict(seconds=round(k[0] % d.T, 3), shape=k[1]) for k in d.hand[s]] for s in SIDES})
    # a thing that never moves inside a hand rides on that hand
    def ride(ps, qs):
        ps, qs = np.array([tuple(p) for p in ps]), np.array([tuple(q) for q in qs])
        if np.ptp(ps, axis=0).max() < 1e-5 and angle(qs, qs[:1]).max() < .01: return dict(at=[round(float(x), 5) for x in ps[0]], rot=[round(float(x), 6) for x in qs[0]])
        for s in ("Right", "Left"):
            h = s + "Hand"; lp = [f[0][h].inverted() @ (Vector(p) - f[1][h]) for f, p in zip(fr, ps)]; lq = [f[0][h].inverted() @ Quaternion(q) for f, q in zip(fr, qs)]
            if np.ptp(np.array([tuple(p) for p in lp]), axis=0).max() < .002: return dict(on=JOINTS.index(h), p=pos(lp, .0005), q=rot(lq))
        return dict(p=pos(ps, .001), q=rot(qs, .3))
    if d.p.racket:
        R = [f[2]["racket"] for f in fr]; head["racket"] = ride([r["hand"] for r in R], [Matrix((r["face"].cross(r["shaft"]) * -1, r["shaft"], r["face"])).transposed().to_quaternion() for r in R])
    head["props"] = [dict(mesh=p["mesh"], **ride(*zip(*[d.place(p, f[0], f[1], i / RATE) for i, f in enumerate(fr)]))) for p in d.props]
    head["cords"] = []
    for c in d.cords:
        step_ = 2 if did == "jump-rope-intervals" else 4; pts = np.array([[tuple(p) for p in d.cord(c, *fr[min(i, N)][:2], min(i, N) / RATE)] for i in range(0, N + step_, step_)])
        if np.ptp(pts, axis=0).max() < 1e-4: pts = pts[:1]
        head["cords"].append(dict(radii=[round(float(r), 4) for r in np.broadcast_to(c["r"], pts.shape[1])], c=[round(x ** 2.2, 4) for x in c["rgb"]], n=pts.shape[1], every=step_, frames=len(pts), p=b.add(pts, "<f4")[0]))
    head["legs"] = []
    for L in d.legs:
        p = np.array(L["path"], float); m = max(2, min(len(p), int(math.ceil(L["dur"] * 60)) + 1)); f = np.linspace(0, len(p) - 1, m); i = np.minimum(f.astype(int), len(p) - 2); u = (f - i)[:, None]; p = p[i] * (1 - u) + p[i + 1] * u
        head["legs"].append(dict(t=round(float(L["t"]), 4), dur=round(float(L["dur"]), 4), n=m, p=b.add(p, "<f4")[0], hit=L["name"] in ("out", "smash", "kill"), v=round(float(L.get("v") or 0), 1)))
    if d.shuttle:
        S = [d.shuttle(i / RATE % d.T, *f[:2]) for i, f in enumerate(fr)]; spans, i = [], 0
        while i < len(S):
            if S[i] is None: i += 1; continue
            j = i
            while j < len(S) and S[j] is not None: j += 1
            spans.append(dict(t0=i / RATE, t1=(j - 1) / RATE, p=pos([tuple(s[0]) for s in S[i:j]], .0008), d=pos([tuple(s[1]) for s in S[i:j]], .01))); i = j
        head["held"] = spans
    head["steps"] = [[round(q["t"] % d.T, 3), round(q["at"][0], 3), round(q["at"][1], 3), round(float(q["yaw"]), 1), 1 if s == "Right" else 0] for s in SIDES for q in (d.p.feet[s] if isinstance(d.p.feet[s], list) else []) if not q.get("still") and q.get("z", 0) == 0]
    head["runs"] = runs(np.array([tuple(f[1]["Hips"])[:2] for f in fr[:-1]]), d.T) if d.court or d.roams else []
    size = b.write(os.path.join(ROOT, "motion", did + ".bin"), head); err = verify(did, d, fr); return size, err, d.T


def runs(p, T):
    """Where the player travels across the floor: one curve from each stop to the next."""
    n = len(p); k = np.arange(-24, 25); w = np.exp(-.5 * (k / 9) ** 2); w /= w.sum(); q = sum(np.roll(p, -i, 0) * a for i, a in zip(k, w)); v = np.linalg.norm(np.roll(q, -1, 0) - np.roll(q, 1, 0), axis=1) * RATE / 2
    go = v > .55
    if go.all() or not go.any(): return []
    s = int(np.argmin(go)); order = [(i + s) % n for i in range(n)]; out, i = [], 0
    while i < n:
        if not go[order[i]]: i += 1; continue
        j = i
        while j < n and go[order[j]]: j += 1
        c = [order[x] for x in range(i, j)]; path = q[c]; seg = np.linalg.norm(np.diff(path, axis=0), axis=1); cum = np.concatenate([[0], np.cumsum(seg)])
        if cum[-1] > .75: m = 20; g = np.linspace(0, cum[-1], m); out.append(dict(t0=round(c[0] / RATE, 3), dur=round((j - i) / RATE, 3), p=[[round(float(np.interp(x, cum, path[:, a])), 3) for a in (0, 1)] for x in g]))
        i = j
    return out


def verify(did, d, fr):
    """Read the file back the way the app does and compare joints with the solver, in metres."""
    raw = open(os.path.join(ROOT, "motion", did + ".bin"), "rb").read(); n = struct.unpack("<I", raw[:4])[0]; h = json.loads(raw[4:4 + n]); blob = raw[4 + n:]

    def track(t, w, dt, i):
        c, a, o = t; k = np.frombuffer(blob, "<u2", c, a); x = np.frombuffer(blob, dt, c * w, o).reshape(c, w).astype(float); j = max(0, min(int(np.searchsorted(k, i, "right")) - 1, c - 2))
        if c == 1: return x[0] / (np.linalg.norm(x[0]) if w == 4 else 1)
        u = np.array([(i - k[j]) / (k[j + 1] - k[j])]); return slerp(x[j:j + 1] / np.linalg.norm(x[j]), x[j + 1:j + 2] / np.linalg.norm(x[j + 1]), u)[0] if w == 4 else x[j] + (x[j + 1] - x[j]) * u[0]
    worst = 0
    for i in range(0, len(fr), 3):
        D, J, _ = fr[i]; q, p = {}, {"Hips": Vector(track(h["hips"], 3, "<f4", i))}
        for n_ in JOINTS:
            k = str(JOINTS.index(n_)); a = PARENT[n_]
            if k not in h["joints"]: continue
            r = Quaternion(track(h["joints"][k], 4, "<i2", i)); q[n_] = q[a] @ r if a else r
            if a: p[n_] = p[a] + q[a] @ (HEAD[n_] - HEAD[a])
            worst = max(worst, (p[n_] - J[n_]).length)
    return worst


if __name__ == "__main__":
    args = sys.argv[sys.argv.index("--") + 1:]
    if args[0] == "kit": kit()
    else:
        for did in args[1:] or list(catalogue()):
            size, err, T = motion(did); print("OUT", did, f"{size / 1024:.1f} KB", f"{T:.1f} s", f"joint error {err * 1000:.1f} mm")
