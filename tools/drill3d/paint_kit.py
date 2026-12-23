"""Paint the kit: every texel knows its rest-pose position, so panels run straight across the seams."""
import os, numpy as np
np.seterr(all="ignore")  # Accelerate raises spurious matmul flags on macOS
from scipy.ndimage import distance_transform_edt
from PIL import Image, ImageDraw, ImageFont, ImageFilter
HERE = os.path.dirname(os.path.abspath(__file__)); W = os.path.join(HERE, "..", "..", "output", "drill3d"); T = os.path.join(W, "tex")
D = os.path.expanduser("~/Library/Application Support/Blender/5.2/extensions/.user/user_default/mpfb/data")
N = 2048
LIME, VIOLET, INK, WHITE = [np.array([int(h[i:i+2], 16) for i in (0, 2, 4)], np.float32) for h in ("b9f04f", "3a2470", "17142b", "f4f2ff")]


def raster(name):
    z = np.load(os.path.join(W, name + "_uv.npz"))
    pos = np.zeros((N, N, 3), np.float32); nor = np.zeros((N, N, 3), np.float32); hit = np.zeros((N, N), bool)
    for uv, co, no in zip(z["uv"], z["co"], z["no"]):
        p = np.stack([uv[:, 0] * N, (1 - uv[:, 1]) * N], 1)
        x0, y0 = np.floor(p.min(0)).astype(int) - 2; x1, y1 = np.ceil(p.max(0)).astype(int) + 3
        x0, y0, x1, y1 = max(x0, 0), max(y0, 0), min(x1, N), min(y1, N)
        gx, gy = np.meshgrid(np.arange(x0, x1) + .5, np.arange(y0, y1) + .5)
        a, b, c = p; d = (b[1]-c[1])*(a[0]-c[0]) + (c[0]-b[0])*(a[1]-c[1])
        if abs(d) < 1e-9: continue
        u = ((b[1]-c[1])*(gx-c[0]) + (c[0]-b[0])*(gy-c[1])) / d
        v = ((c[1]-a[1])*(gx-c[0]) + (a[0]-c[0])*(gy-c[1])) / d
        w = 1 - u - v
        edge = 2.5 / max(1.0, np.sqrt(abs(d)))
        inside = (u >= 0) & (v >= 0) & (w >= 0)
        near = (u >= -edge) & (v >= -edge) & (w >= -edge) & ~hit[y0:y1, x0:x1]
        m = inside | near
        bary = np.stack([u, v, w], -1)[m]
        pos[y0:y1, x0:x1][m] = bary @ co; nor[y0:y1, x0:x1][m] = bary @ no
        hit[y0:y1, x0:x1] |= inside
    return pos, nor, hit  # texels truly on the cloth: the extrapolated rim is padding, never a source


def bleed(img, ok):
    """Grow the islands outwards so mipmaps never pull in background colour at a seam."""
    i = distance_transform_edt(~ok, return_distances=False, return_indices=True)
    return img[i[0], i[1]]


def step(x, e, s=0.0009): return np.clip((x - e) / s * .5 + .5, 0, 1)[..., None]
def over(img, col, a): return img * (1 - a) + col * a
def band(x, c, w): return step(w - np.abs(x - c), 0)


def fabric(img, pos, seed):
    """Weave plus broad tonal drift: flat colour reads as plastic."""
    r = np.random.default_rng(seed); g = r.normal(0, 1, (N, N)).astype(np.float32)
    weave = np.asarray(Image.fromarray((g * 20 + 128).clip(0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(1.0)), np.float32) - 128
    return img * (1 + weave[..., None] * 0.0032)


def folds(pos, nor, dirs, name, strength):
    """Soft tension folds as a tangent-space normal map, driven by rest position so they cross UV seams."""
    h = np.zeros(pos.shape[:2], np.float32)
    for (d, freq, amp, warp) in dirs:
        q = pos @ np.array(d, np.float32)
        wob = np.sin(pos @ np.array([9.1, 6.3, 7.7], np.float32)) * warp + np.sin(pos @ np.array([-17.3, 11.9, 5.1], np.float32)) * warp * .45
        env = .5 + .5 * np.sin(pos @ np.array([5.3, -7.1, 8.9], np.float32) + freq)
        s = .5 + .5 * np.sin(q * freq + wob * 3)
        h += amp * env * s ** 2.2
    gy, gx = np.gradient(h)
    n = np.stack([-gx * strength, gy * strength, np.ones_like(h)], -1); n /= np.linalg.norm(n, axis=-1, keepdims=True)
    n = bleed(n, np.abs(pos).sum(-1) > 0)
    Image.fromarray(((n * .5 + .5) * 255).astype(np.uint8)).resize((1024, 1024), Image.LANCZOS).save(os.path.join(T, name), optimize=True)


# ---- jersey
pos, nor, ok = raster("shirt")
x, y, z = pos[..., 0], pos[..., 1], pos[..., 2]
zmin, zmax = z[ok].min(), z[ok].max()
sleeve = np.abs(x) > 0.205 + np.clip((z - 1.28) * .12, -.03, .02)
img = np.broadcast_to(LIME, (N, N, 3)).copy()
# diagonal violet sash fading up from the hem, on the body only
img = over(img, LIME * .90, band(np.sin((z * 1.0 + np.abs(x) * .55) * 78), 1.0, .55) * (~sleeve[..., None]) * .55)
low = step(zmin + .145 + np.abs(x) * .45 - z, 0)
img = over(img, VIOLET, low * (~sleeve[..., None]))
img = over(img, WHITE, band(z - np.abs(x) * .45, zmin + .150, .005) * (~sleeve[..., None]))
# side panels: a tapering wedge on the flank, by position so the edge stays clean at the armpit
yc = -.012
flank = np.abs(y - yc) / np.maximum(np.abs(x), 1e-3)
width = np.clip((1.335 - z) * 1.9, -.1, .52)  # below zero, or a hairline runs on over the shoulder
img = over(img, VIOLET, step(width - flank, 0, .012) * (~sleeve[..., None]))
rig = np.load(os.path.join(W, "rig.npz")); sh, el = rig["sh"], rig["el"]; ax = (el - sh) / np.linalg.norm(el - sh)
along = (np.stack([np.abs(x), y, z], -1) - sh) @ ax
cuff = np.where(sleeve, along, -1)
end = np.percentile(cuff[ok & sleeve], 99.7)
img = over(img, VIOLET, step(cuff, end - .034)); img = over(img, WHITE, band(cuff, end - .038, .0035))
# collar
neck = np.sqrt(x**2 + ((y + .005) * 1.0)**2)
img = over(img, VIOLET, step(.088 - neck, 0) * step(z, zmax - .075))


def decal(img, text, size, cx, cz, width, front, col, flip=False):
    f = ImageFont.truetype("/System/Library/Fonts/Supplemental/Arial Black.ttf", 300)
    box = f.getbbox(text); tw, th = box[2] - box[0], box[3] - box[1]
    im = Image.new("L", (tw + 40, th + 40)); ImageDraw.Draw(im).text((20 - box[0], 20 - box[1]), text, 255, font=f)
    a = np.asarray(im, np.float32) / 255; hgt = width * a.shape[0] / a.shape[1]
    sx = (1 if front else -1) * (-1 if flip else 1)
    u = (sx * (x - cx) / width + .5) * a.shape[1]; v = ((cz - z) / hgt + .5) * a.shape[0]
    face = (nor[..., 1] < -.25) if front else (nor[..., 1] > .25)
    m = ok & face & (u >= 0) & (v >= 0) & (u < a.shape[1] - 1) & (v < a.shape[0] - 1)
    out = np.zeros((N, N), np.float32); out[m] = a[v[m].astype(int), u[m].astype(int)]
    return over(img, col, out[..., None])


plain = img
for name, flip in (("jersey.png", False), ("jersey_left.png", True)):
    img = decal(plain, "VOLLEYA", 0, 0, zmax - .165, .225, False, VIOLET, flip)
    img = decal(img, "V", 0, .075, zmax - .165, .036, True, VIOLET, flip)
    img = bleed(fabric(img, pos, 1), ok)
    Image.fromarray(img.clip(0, 255).astype(np.uint8)).resize((1024, 1024), Image.LANCZOS).save(os.path.join(T, name), optimize=True)
folds(pos, nor, [((.35, .1, 1), 58, .5, .9), ((-.5, .2, 1), 41, .6, 1.2), ((.9, .1, .3), 33, .35, 1.1)], "jersey_normal.png", 5.5)

# ---- shorts
pos, nor, ok = raster("shorts")
x, y, z = pos[..., 0], pos[..., 1], pos[..., 2]
img = np.broadcast_to(INK, (N, N, 3)).copy()
zmin = z[ok].min()
s = step(np.abs(nor[..., 0]), .90, .02)
img = over(img, LIME, s * step(.012 - np.abs(y - (.012 + (z - zmin) * .02)), 0))
img = over(img, LIME, step(zmin + .010 - z, 0))
img = decal(img, "V", 0, .125, zmin + .055, .030, True, WHITE)
img = fabric(img, pos, 2); img = bleed(img, ok)
Image.fromarray(img.clip(0, 255).astype(np.uint8)).resize((1024, 1024), Image.LANCZOS).save(os.path.join(T, "shorts.png"), optimize=True)
folds(pos, nor, [((.55, .3, .8), 47, .8, 1.1), ((-.6, .2, .8), 39, .8, 1.3), ((.2, 1, .2), 30, .4, 1.)], "shorts_folds.png", 7)

# ---- socks
pos, nor, ok = raster("socks")
z = pos[..., 2]; top = z[ok].max()
img = np.broadcast_to(WHITE, (N, N, 3)).copy()
ribs = np.sin(np.arctan2(pos[..., 1], np.abs(pos[..., 0]) - .19) * 34)
img *= (1 - .05 * (ribs[..., None] > .3) * step(z, .1))
img = bleed(img, ok)
Image.fromarray(img.clip(0, 255).astype(np.uint8)).resize((512, 512), Image.LANCZOS).save(os.path.join(T, "socks.png"), optimize=True)

# ---- skin: the source bronze is very orange under neutral light
im = np.asarray(Image.open(os.path.join(T, "skin_diffuse_base.jpg")).convert("RGB"), np.float32)
grey = im @ np.array([.3, .59, .11], np.float32)
im = grey[..., None] + (im - grey[..., None]) * .74
im *= np.array([.985, .955, .94], np.float32)
Image.fromarray(im.clip(0, 255).astype(np.uint8)).save(os.path.join(T, "skin_tone.jpg"), quality=92)

# ---- shoes: keep the authored leather, warm the white slightly
src = Image.open(os.path.join(D, "clothes/punkduck_tennis_shoes")+"/"+[f for f in os.listdir(os.path.join(D, "clothes/punkduck_tennis_shoes")) if f.endswith(".png") and "norm" not in f.lower()][0]).convert("RGB")
a = np.asarray(src, np.float32); sat = a.max(-1) - a.min(-1)
a = np.where((sat > 26)[..., None], np.array([236, 236, 240], np.float32), a)  # drop the made-up brand marks
src = Image.fromarray(a.astype(np.uint8))
src.resize((1024, 1024), Image.LANCZOS).save(os.path.join(T, "shoes.jpg"), quality=90)
print("KIT painted")
