"""montage.py out.png columns prefix label...: joins the frames look.py rendered next to `out`, then removes them."""
import glob, os, sys
from PIL import Image, ImageDraw
out, cols, prefix, labels = sys.argv[1], int(sys.argv[2]), sys.argv[3], sys.argv[4:]
files = sorted(glob.glob(os.path.join(os.path.dirname(out), prefix + "_*.png"))); im = [Image.open(f).convert("RGB") for f in files]
w, h = im[0].size; o = Image.new("RGB", (w * cols, h * -(-len(im) // cols)))
for i, (x, t) in enumerate(zip(im, labels)): ImageDraw.Draw(x).text((6, 4), t, fill=(255, 255, 255)); o.paste(x, ((i % cols) * w, (i // cols) * h))
o.save(out); [os.remove(f) for f in files]
