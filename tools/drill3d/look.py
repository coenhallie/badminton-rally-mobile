"""Contact sheet of one or more drills: blender -b player.blend --python look.py -- id[:t0-t1] ... [n=12] [cam=az,el,dist] [look=joint]"""
import bpy, sys, os, math
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
from rig import *
import bake, gear
OUT = os.environ.get("SHEETS", os.path.join(HERE, "../../output/drill3d/sheets")); os.makedirs(OUT, exist_ok=True)
args = sys.argv[sys.argv.index("--") + 1:]; opt = dict(a.split("=") for a in args if "=" in a); ids = [a for a in args if "=" not in a]
W, H = (int(v) for v in opt.get("size", "300x340").split("x")); n = int(opt.get("n", 12)); cols = int(opt.get("cols", 6))
s = bpy.context.scene; s.render.engine = "BLENDER_EEVEE"; s.render.resolution_x, s.render.resolution_y = W, H; s.eevee.taa_render_samples = 6
s.view_settings.view_transform = "AgX"; w = bpy.data.worlds.new("w"); s.world = w; w.use_nodes = True; w.node_tree.nodes["Background"].inputs[0].default_value = (.5, .5, .6, 1)
l = bpy.data.lights.new("s", "SUN"); l.energy = 3; l.angle = .1; lo = bpy.data.objects.new("s", l); s.collection.objects.link(lo); lo.rotation_euler = (.6, .35, .4)
c = bpy.data.cameras.new("c"); co = bpy.data.objects.new("c", c); s.collection.objects.link(co); s.camera = co; c.lens = 50
import subprocess
for spec in ids:
    did, _, span = spec.partition(":"); d = bake.build(did); T = d.T; t0, t1 = (float(x) for x in span.split("-")) if span else (0, T)
    rigs = gear.Stage(d); az, el, dist = (float(v) for v in opt["cam"].split(",")) if "cam" in opt else d.view[:3]; ims = []
    times = [t0 + (t1 - t0) * i / (n if not span else n - 1) for i in range(n)] if "at" not in opt else [float(x) for x in opt["at"].split(",")]
    for i, t in enumerate(times):
        D, J, info = d.solve(t); bake.pose(d, D, J, t); rigs.update(d, D, J, info, t)
        p = J["Hips"]; follow = V(p.x, p.y, max(.55, p.z * .5 + .5)) if d.court or d.roams else V(*d.focus)
        if "look" in opt: follow = J[opt["look"]].copy()
        a, e = math.radians(az), math.radians(el); co.location = follow + V(math.sin(a) * math.cos(e), -math.cos(a) * math.cos(e), math.sin(e)) * dist
        co.rotation_euler = (follow - co.location).to_track_quat("-Z", "Y").to_euler(); f = os.path.join(OUT, f".{os.getpid()}_{i:02d}.png")
        s.render.filepath = f; bpy.ops.render.render(write_still=True)
        cue = [k for k in d.cues if k[1] <= t + 1e-6]; ims.append(f"{t:.2f} {(cue or d.cues)[-1][0]}")
    out = os.path.join(OUT, did + opt.get("tag", "") + ".png"); rigs.clear()
    subprocess.run(["python3", os.path.join(HERE, "montage.py"), out, str(cols), f".{os.getpid()}", *ims], check=True); print("OUT", out)
