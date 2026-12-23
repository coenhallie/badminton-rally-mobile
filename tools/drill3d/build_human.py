"""Stage 1: MakeHuman (MPFB) athlete with badminton kit on the Mixamo-named rig -> output/drill3d/stage1.blend"""
import bpy, os
HERE = os.path.dirname(os.path.abspath(__file__))
from bl_ext.user_default.mpfb.services.humanservice import HumanService
for o in list(bpy.data.objects):
    bpy.data.objects.remove(o, do_unlink=True)
info = HumanService._create_default_human_info_dict()
info["name"] = "Player"
info["phenotype"] = {
    "gender": 1.0, "age": 0.48, "muscle": 0.70, "weight": 0.36,
    "proportions": 0.9, "height": 0.595, "cupsize": 0.5, "firmness": 0.5,
    "race": {"asian": 0.5, "caucasian": 0.4, "african": 0.1},
}
info["rig"] = "mixamo"
info["eyes"] = "high-poly.mhclo"
info["eyebrows"] = "eyebrow012.mhclo"
info["eyelashes"] = "eyelashes01.mhclo"
info["teeth"] = "teeth_base.mhclo"
info["tongue"] = "tongue01.mhclo"
info["hair"] = os.environ.get("HAIR", "short04.mhclo")
info["clothes"] = [
    "toigo_basic_tucked_t-shirt.mhclo", "mindfront_male_swimming_trunks_01.mhclo",
    os.environ.get("SOCKS", "joepal_crude_low_socks.mhclo"),
    os.environ.get("SHOES", "punkduck_tennis_shoes.mhclo"),
]
info["skin_mhmat"] = "toigo_light_skin_male_bronze.mhmat"
for k in ("skin", "eyes", "clothes"):
    info[k + "_material_type"] = "GAMEENGINE"
settings = HumanService.get_default_deserialization_settings()
settings["subdiv_levels"] = 0
settings["material_instances"] = "NEVER"
HumanService.deserialize_from_dict(info, settings)
for o in bpy.data.objects:
    if o.type == "MESH":
        z = [(o.matrix_world @ v.co).z for v in o.data.vertices]
        print("MESH", o.name, len(z), round(min(z), 3), round(max(z), 3))
bpy.ops.wm.save_as_mainfile(filepath=os.path.join(HERE, "..", "..", "output", "drill3d", "stage1.blend"))
