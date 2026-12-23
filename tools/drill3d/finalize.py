"""Stage 2: fit the garments, add half-angle helper bones, paint the kit, build glTF materials -> output/drill3d/player.blend"""
import bpy, os, json, subprocess
import bmesh
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from mathutils.kdtree import KDTree

HERE = os.path.dirname(os.path.abspath(__file__))
TEX = os.path.join(HERE, "..", "..", "output", "drill3d", "tex")
P = "mixamorig:"
arm = next(o for o in bpy.data.objects if o.type == "ARMATURE")
body = next(o for o in bpy.data.objects if o.name.endswith(".body"))


def activate(o):
    if bpy.context.object and bpy.context.object.mode != "OBJECT":
        bpy.ops.object.mode_set(mode="OBJECT")
    for x in list(bpy.context.selected_objects):
        x.select_set(False)
    o.select_set(True)
    bpy.context.view_layer.objects.active = o


# ---- bake the body shape; keep a complete skin surface as the fitting target
activate(body)
if body.data.shape_keys:
    bpy.ops.object.shape_key_remove(all=True, apply_mix=True)
for m in list(body.modifiers):
    if m.type == "ARMATURE":
        body.modifiers.remove(m)
ref = body.copy(); ref.data = body.data.copy(); ref.name = "BodyRef"
bpy.context.scene.collection.objects.link(ref)
for m in list(ref.modifiers):
    if m.name != "Hide helpers":
        ref.modifiers.remove(m)
activate(ref)
bpy.ops.object.modifier_apply(modifier="Hide helpers")
ref.parent = None
activate(body)
for m in list(body.modifiers):
    if m.name == "Hide helpers":
        bpy.ops.object.modifier_apply(modifier=m.name)
    else:
        body.modifiers.remove(m)   # skin under the kit is removed below, against the refitted garments
bone_names = {b.name for b in arm.data.bones}

NAMES = {".body": "Body", "high-poly": "Eyes", "eyebrow": "Eyebrows", "eyelashes": "Eyelashes", "teeth": "Teeth",
         "tongue": "Tongue", "short0": "Hair", "t-shirt": "Shirt", "swimming_trunks": "Shorts", "socks": "Socks", "shoes": "Shoes"}
objs = {}
for o in list(bpy.data.objects):
    if o.type != "MESH" or o is ref:
        continue
    for k, v in NAMES.items():
        if k in o.name:
            o.name = o.data.name = v
            objs[v] = o
            break
# The mouth is closed and the player is a metre wide on screen.
for k in ("Teeth", "Tongue"):
    bpy.data.objects.remove(objs.pop(k), do_unlink=True)


def shrinkwrap(obj, target, mode, offset, weights):
    vg = obj.vertex_groups.new(name="_sw")
    for i, w in weights.items():
        if w > 0:
            vg.add([i], min(1.0, w), "REPLACE")
    activate(obj)
    sw = obj.modifiers.new("_sw", "SHRINKWRAP")
    sw.target = target; sw.wrap_method = "NEAREST_SURFACEPOINT"; sw.wrap_mode = mode; sw.offset = offset
    sw.vertex_group = "_sw"
    bpy.ops.object.modifier_move_to_index(modifier="_sw", index=0)
    bpy.ops.object.modifier_apply(modifier="_sw")
    obj.vertex_groups.remove(obj.vertex_groups["_sw"])


def boundary_loops(bm):
    seen, loops = set(), []
    for e in bm.edges:
        if not e.is_boundary or e in seen:
            continue
        stack, comp = [e], []
        while stack:
            x = stack.pop()
            if x in seen:
                continue
            seen.add(x); comp.append(x)
            for v in x.verts:
                stack.extend(y for y in v.link_edges if y.is_boundary and y not in seen)
        loops.append(comp)
    return loops


def zmean(loop):
    return sum(v.co.z for e in loop for v in e.verts) / (2 * len(loop))


def subdivide(obj):
    activate(obj)
    m = obj.modifiers.new("_sub", "SUBSURF"); m.levels = 1; m.render_levels = 1
    bpy.ops.object.modifier_move_to_index(modifier="_sub", index=0)
    bpy.ops.object.modifier_apply(modifier="_sub")


def reskin(obj, only=None):
    """Interpolate weights from the full skin surface, so cloth follows the muscle below it."""
    activate(obj)
    for vg in list(obj.vertex_groups):
        obj.vertex_groups.remove(vg)
    dt = obj.modifiers.new("_dt", "DATA_TRANSFER")
    dt.object = ref; dt.use_vert_data = True; dt.data_types_verts = {"VGROUP_WEIGHTS"}
    dt.vert_mapping = "POLYINTERP_NEAREST"; dt.layers_vgroup_select_src = "ALL"; dt.layers_vgroup_select_dst = "NAME"
    bpy.ops.object.datalayout_transfer(modifier="_dt")
    bpy.ops.object.modifier_move_to_index(modifier="_dt", index=0)
    bpy.ops.object.modifier_apply(modifier="_dt")
    for vg in list(obj.vertex_groups):
        if vg.name not in bone_names:
            obj.vertex_groups.remove(vg)


def smooth_weights(obj, repeat, factor=0.5):
    activate(obj)
    bpy.ops.object.mode_set(mode="WEIGHT_PAINT")
    bpy.ops.object.vertex_group_smooth(group_select_mode="ALL", factor=factor, repeat=repeat, expand=0.0)
    bpy.ops.object.mode_set(mode="OBJECT")


shirt, shorts = objs["Shirt"], objs["Shorts"]
# ---- jersey: worn outside the shorts, athletic cut
bm = bmesh.new(); bm.from_mesh(shirt.data)
hem = min(boundary_loops(bm), key=zmean)
edges, fresh = hem, set()
for ring in range(3):
    res = bmesh.ops.extrude_edge_only(bm, edges=edges)
    nv = [g for g in res["geom"] if isinstance(g, bmesh.types.BMVert)]
    edges = [g for g in res["geom"] if isinstance(g, bmesh.types.BMEdge) and all(v in nv for v in g.verts)]
    level = sum(v.co.z for v in nv) / len(nv)
    c = sum((v.co for v in nv), Vector()) / len(nv)
    for v in nv:
        v.co.z += (level - v.co.z) * 0.6 - 0.047
        v.co += Vector((v.co.x - c.x, v.co.y - c.y, 0)) * 0.022
    bm.verts.index_update()
    fresh |= {v.index for v in nv}
bm.normal_update(); bm.to_mesh(shirt.data)
neck = max(boundary_loops(bm), key=zmean)
kd = KDTree(len(neck) * 2)
for i, v in enumerate(v for e in neck for v in e.verts):
    kd.insert(v.co, i)
kd.balance(); bm.free()
slim = {v.index: 0.52 * min(1.0, max(0.0, (kd.find(v.co)[2] - 0.03) / 0.05)) for v in shirt.data.vertices if v.index not in fresh}
shrinkwrap(shirt, ref, "ABOVE_SURFACE", 0.017, slim)
activate(shirt)
sm = shirt.modifiers.new("_smooth", "CORRECTIVE_SMOOTH"); sm.iterations = 8; sm.use_only_smooth = True
bpy.ops.object.modifier_move_to_index(modifier="_smooth", index=0)
bpy.ops.object.modifier_apply(modifier="_smooth")
subdivide(shirt); subdivide(shorts)
shrinkwrap(shirt, ref, "OUTSIDE", 0.010, {v.index: 1.0 for v in shirt.data.vertices})
shrinkwrap(shorts, ref, "OUTSIDE", 0.010, {v.index: 1.0 for v in shorts.data.vertices})
hem_z = min(v.co.z for v in shirt.data.vertices)
shrinkwrap(shorts, shirt, "INSIDE", 0.008, {v.index: 1.0 for v in shorts.data.vertices if v.co.z > hem_z + 0.004})
print("HEM", round(hem_z, 3), "SHORTS", round(min(v.co.z for v in shorts.data.vertices), 3))
for g in (shirt, shorts):
    reskin(g); smooth_weights(g, 6)
top = max(v.co.z for v in objs["Shoes"].data.vertices)
shrinkwrap(objs["Socks"], objs["Shoes"], "INSIDE", 0.005, {v.index: 1.0 for v in objs["Socks"].data.vertices if v.co.z < 0.095})
subdivide(objs["Socks"])


# ---- drop skin that can never be seen
def covered(garment, margin, depth=0.09):
    me = garment.data
    bvh = BVHTree.FromPolygons([v.co[:] for v in me.vertices], [p.vertices[:] for p in me.polygons])
    b = bmesh.new(); b.from_mesh(me)
    rim = [v.co.copy() for e in b.edges if e.is_boundary for v in e.verts]; b.free()
    k = KDTree(len(rim))
    for i, co in enumerate(rim):
        k.insert(co, i)
    k.balance()
    return {v.index for v in body.data.vertices if k.find(v.co)[2] > margin
            and bvh.ray_cast(v.co - v.normal * 0.002, v.normal, depth)[0] is not None}


hid = covered(shirt, 0.05) | covered(shorts, 0.05)
foot = {v.index for v in body.data.vertices if v.co.z < 0.105}
sock_top = max(v.co.z for v in objs["Socks"].data.vertices)
bm = bmesh.new(); bm.from_mesh(body.data)
kill = [f for f in bm.faces if all(v.index in hid for v in f.verts) or all(v.index in foot for v in f.verts)]
bmesh.ops.delete(bm, geom=kill, context="FACES")
bm.to_mesh(body.data); bm.free()
print("SKIN faces hidden", len(kill), "sock top", round(sock_top, 3))


# ---- half-angle helper bones: two gentle bends instead of one sharp collapse
activate(arm)
bpy.ops.object.mode_set(mode="EDIT")
eb = arm.data.edit_bones
HALF = {}
for side in ("Left", "Right"):
    for child in ("Arm", "ForeArm", "UpLeg", "Leg"):
        name = P + side + child
        b = eb[name]
        h = eb.new(name + "Half")
        h.head, h.tail, h.roll = b.head.copy(), b.head.lerp(b.tail, 0.25), b.roll
        h.parent = b.parent; h.use_connect = False; h.use_deform = True
        HALF[name] = (h.name, b.parent.name)
    # The forearm twists along its length; a rigid cylinder pinches at the wrist.
    name = P + side + "ForeArm"
    b = eb[name]
    t = eb.new(name + "Twist")
    t.head, t.tail, t.roll = b.head.lerp(b.tail, 0.45), b.tail.copy(), b.roll
    t.parent = b; t.use_connect = False; t.use_deform = True
bpy.ops.object.mode_set(mode="OBJECT")

for o in objs.values():
    for vg in list(o.vertex_groups):
        if vg.name not in bone_names:
            o.vertex_groups.remove(vg)
    activate(o)
    bpy.ops.object.vertex_group_normalize_all(lock_active=False)   # raw wrist weights only sum to ~0.3
    index = {g.name: g.index for g in o.vertex_groups}
    for name, (half, parent) in HALF.items():
        if name not in index:
            continue
        vg_c, vg_h = o.vertex_groups[name], o.vertex_groups.new(name=half)
        bone = arm.data.bones[name]
        kids = {index[c.name] for c in bone.children_recursive if c.name in index}
        axis, reach = (bone.tail_local - bone.head_local).normalized(), bone.length
        for v in o.data.vertices:
            w = next((g.weight for g in v.groups if g.group == index[name]), 0.0)
            if w <= 0:
                continue
            below = sum(g.weight for g in v.groups if g.group in kids)
            up = sum(g.weight for g in v.groups) - w - below          # everything above this joint
            if up <= 1e-4 or below > 0.5:
                continue
            m = min(w, up)
            vg_c.add([v.index], w - m, "REPLACE"); vg_h.add([v.index], 2 * m, "REPLACE")
            for g in v.groups:
                if g.group not in kids and g.group not in (index[name], vg_h.index) and g.weight > 0:
                    g.weight = g.weight * (up - m) / up
    for side in ("Left", "Right"):
        name = P + side + "ForeArm"
        if name not in index:
            continue
        bone = arm.data.bones[name]
        axis, reach = (bone.tail_local - bone.head_local).normalized(), bone.length
        tw = o.vertex_groups.new(name=name + "Twist")
        for v in o.data.vertices:
            w = next((g.weight for g in v.groups if g.group == index[name]), 0.0)
            s = ((v.co - bone.head_local).dot(axis) / reach - 0.35) / 0.5
            s = min(1.0, max(0.0, s))
            if w > 0 and s > 0:
                tw.add([v.index], w * s, "REPLACE"); o.vertex_groups[name].add([v.index], w * (1 - s), "REPLACE")
    keep = {b.name for b in arm.data.bones}
    for vg in list(o.vertex_groups):
        if vg.name not in keep:
            o.vertex_groups.remove(vg)
    activate(o)
    bpy.ops.object.vertex_group_limit_total(group_select_mode="ALL", limit=4)
    bpy.ops.object.vertex_group_normalize_all(lock_active=False)
    if not any(m.type == "ARMATURE" for m in o.modifiers):
        o.modifiers.new("Armature", "ARMATURE").object = arm
bpy.data.objects.remove(ref, do_unlink=True)

# ---- fresh UVs for the kit, then paint the design in rest-pose space
for g in (shirt, shorts, objs["Socks"]):
    activate(g)
    while g.data.uv_layers:
        g.data.uv_layers.remove(g.data.uv_layers[0])
    g.data.uv_layers.new(name="UVMap")
    bpy.ops.object.mode_set(mode="EDIT"); bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(angle_limit=1.25, island_margin=0.012, area_weight=0.4)
    bpy.ops.object.mode_set(mode="OBJECT")
    me = g.data; me.calc_loop_triangles()
    uv = np.array([l.uv[:] for l in me.uv_layers[0].data], np.float32)
    co = np.array([v.co[:] for v in me.vertices], np.float32)
    no = np.array([v.normal[:] for v in me.vertices], np.float32)
    lo = np.array([t.loops[:] for t in me.loop_triangles]); ve = np.array([t.vertices[:] for t in me.loop_triangles])
    np.savez(os.path.join(HERE, "..", "..", "output", "drill3d", g.name.lower() + "_uv.npz"), uv=uv[lo], co=co[ve], no=no[ve])
np.savez(os.path.join(HERE, "..", "..", "output", "drill3d", "rig.npz"), sh=arm.data.bones[P + "LeftArm"].head_local[:], el=arm.data.bones[P + "LeftArm"].tail_local[:])
subprocess.run(["/usr/bin/python3", os.path.join(HERE, "paint_kit.py")], check=True)


# ---- materials
def load(name, data=False):
    img = bpy.data.images.load(os.path.join(TEX, name), check_existing=True)
    if data:
        img.colorspace_settings.name = "Non-Color"
    return img


def material(name, base, normal=None, strength=1.0, rough=0.6, mask=None, two=False, tile=None):
    mat = bpy.data.materials.new(name); mat.use_nodes = True
    nt = mat.node_tree; nt.nodes.clear()
    out, b = nt.nodes.new("ShaderNodeOutputMaterial"), nt.nodes.new("ShaderNodeBsdfPrincipled")
    nt.links.new(b.outputs["BSDF"], out.inputs["Surface"])
    b.inputs["Roughness"].default_value = rough
    t = nt.nodes.new("ShaderNodeTexImage"); t.image = load(base)
    nt.links.new(t.outputs["Color"], b.inputs["Base Color"])
    if mask is not None:
        lt = nt.nodes.new("ShaderNodeMath"); lt.operation = "LESS_THAN"; lt.inputs[1].default_value = mask
        inv = nt.nodes.new("ShaderNodeMath"); inv.operation = "SUBTRACT"; inv.inputs[0].default_value = 1.0
        nt.links.new(t.outputs["Alpha"], lt.inputs[0]); nt.links.new(lt.outputs[0], inv.inputs[1])
        nt.links.new(inv.outputs[0], b.inputs["Alpha"])
    if normal:
        n = nt.nodes.new("ShaderNodeTexImage"); n.image = load(normal, True)
        if tile:
            u, mp = nt.nodes.new("ShaderNodeUVMap"), nt.nodes.new("ShaderNodeMapping")
            mp.inputs["Scale"].default_value = (tile, tile, 1)
            nt.links.new(u.outputs["UV"], mp.inputs["Vector"]); nt.links.new(mp.outputs["Vector"], n.inputs["Vector"])
        nm = nt.nodes.new("ShaderNodeNormalMap"); nm.inputs["Strength"].default_value = strength
        nt.links.new(n.outputs["Color"], nm.inputs["Color"]); nt.links.new(nm.outputs["Normal"], b.inputs["Normal"])
    mat.use_backface_culling = not two
    return mat


MATS = {
    "Body": material("Skin", "skin_tone.jpg", "skin_normal.jpg", 0.6, 0.52),
    "Eyes": material("Eyes", "eyes.png", mask=0.5, rough=0.3),
    "Eyebrows": material("Eyebrows", "eyebrows.png", mask=0.5, rough=0.8, two=True),
    "Eyelashes": material("Eyelashes", "eyelashes.png", mask=0.3, rough=0.8, two=True),
    "Hair": material("Hair", "hair_diffuse.png", mask=0.3, rough=0.7, two=True),
    "Shirt": material("Shirt", "jersey.png", "jersey_normal.png", 1.0, 0.78, two=True),
    "Shorts": material("Shorts", "shorts.png", "shorts_folds.png", 1.0, 0.82, two=True),
    "Socks": material("Socks", "socks.png", "knit_normal.png", 0.3, 0.9, two=True, tile=12),
    "Shoes": material("Shoes", "shoes.jpg", None, rough=0.42),
}
for k, o in objs.items():
    o.data.materials.clear(); o.data.materials.append(MATS[k])
    for p in o.data.polygons:
        p.use_smooth = True
for coll in (bpy.data.materials, bpy.data.images):
    for x in list(coll):
        if x.users == 0:
            coll.remove(x)
arm.name = "Player"; arm.data.name = "PlayerRig"
z = [v.co.z for v in body.data.vertices]
print("TOP", round(max(z), 3), "SOLE", round(min(v.co.z for v in objs["Shoes"].data.vertices), 3),
      "TRIS", {k: sum(len(p.vertices) - 2 for p in o.data.polygons) for k, o in objs.items()})
bpy.ops.wm.save_as_mainfile(filepath=os.path.join(HERE, "..", "..", "output", "drill3d", "player.blend"))
