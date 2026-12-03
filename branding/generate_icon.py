# Builds the Android launcher icon from branding/tastie_icon_source.png
#   python branding/generate_icon.py
# Needs: pip install pillow
import math
from PIL import Image, ImageDraw, ImageFilter
import os
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__))).replace("\\", "/")
RES = f"{ROOT}/app/src/main/res"
src = Image.open(f"{ROOT}/branding/tastie_icon_source.png").convert("RGB")
CREAM = (254, 248, 232)

# 1. interior of the rounded square, blended softly onto a cream canvas
box = (92, 106, 1162, 1098)   # clean cream area, inside the bevel and shadow
inner = src.crop(box)
mask = Image.new("L", inner.size, 0)
ImageDraw.Draw(mask).rounded_rectangle([8, 8, inner.width - 9, inner.height - 9], radius=180, fill=255)
mask = mask.filter(ImageFilter.GaussianBlur(6))

# 2. scale so every drawn element fits the 66dp safe circle (r = 33dp of 108dp)
px = src.load()
cx, cy, far = 627, 582, 0
for y in range(box[1], box[3], 2):
    for x in range(box[0], box[2], 2):
        r, g, b = px[x, y]
        if max(r, g, b) - min(r, g, b) > 80:
            far = max(far, math.hypot(x - cx, y - cy))
dp_per_px = 33 / far
print(f"content radius {far:.0f}px -> scale {dp_per_px:.4f} dp/px")

def layer(size_px):
    k = size_px / 108 * dp_per_px                 # image px -> output px
    canvas = Image.new("RGB", (size_px, size_px), CREAM)
    w, h = round(inner.width * k), round(inner.height * k)
    piece = inner.resize((w, h), Image.LANCZOS); m = mask.resize((w, h), Image.LANCZOS)
    ox = round(size_px / 2 - (cx - box[0]) * k); oy = round(size_px / 2 - (cy - box[1]) * k)
    canvas.paste(piece, (ox, oy), m)
    return canvas

DPI = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
for d, f in DPI.items():
    layer(round(108 * f)).save(f"{RES}/mipmap-{d}/ic_launcher_foreground.png", optimize=True)

# 3. legacy icons (Android 7): 72dp visible area with squircle / circle mask
big = layer(108 * 16)
crop = big.crop((18 * 16, 18 * 16, 90 * 16, 90 * 16))
def legacy(size, circle):
    c = crop.resize((size * 4, size * 4), Image.LANCZOS)
    m = Image.new("L", c.size, 0); md = ImageDraw.Draw(m)
    if circle: md.ellipse([0, 0, c.width - 1, c.height - 1], fill=255)
    else: md.rounded_rectangle([0, 0, c.width - 1, c.height - 1], radius=c.width * 0.22, fill=255)
    o = Image.new("RGBA", c.size, (0, 0, 0, 0)); o.paste(c, (0, 0), m)
    return o.resize((size, size), Image.LANCZOS)
for d, f in DPI.items():
    legacy(round(48 * f), False).save(f"{RES}/mipmap-{d}/ic_launcher.webp", lossless=True)
    legacy(round(48 * f), True).save(f"{RES}/mipmap-{d}/ic_launcher_round.webp", lossless=True)
legacy(512, False).save(f"{ROOT}/branding/tastie_icon.png")
legacy(512, True).save(f"{ROOT}/branding/tastie_icon_round.png")
print("ok")

# 4. same artwork for the login screen logo
os.makedirs(f"{RES}/drawable-nodpi", exist_ok=True)
legacy(512, False).save(f"{RES}/drawable-nodpi/logo_tastie.webp", lossless=True)
print("login logo ok")
