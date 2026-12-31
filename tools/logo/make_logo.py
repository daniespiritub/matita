"""Turns the rendered layers of logo3d.py into the app's icon files.

usage: python tools/logo/make_logo.py <layers dir>   (needs Pillow and numpy; run from the project root)
Then run tools/make_store_listing.py for the store images.
"""
import os, sys
import numpy as np
from PIL import Image

SRC, RES = sys.argv[1], "app/src/main/res"
LICENCE = "<!-- Original artwork for this project (GPL-3.0-or-later). Made by tools/logo/make_logo.py. -->"
load = lambda n: np.asarray(Image.open(f"{SRC}/{n}.png").convert("RGBA")).astype(float) / 255
letter, shade, wall = load("letter"), load("shade")[..., :3], load("wall")[..., :3]
n = wall.shape[0]

# Background: the wall's light as a plain diagonal gradient (sharp at any size).
yy, xx = np.mgrid[0:n, 0:n] / (n - 1)
t = (xx + yy) / 2
fit = [np.polyfit(t.ravel()[::7], wall[..., c].ravel()[::7], 1) for c in range(3)]
a, b = (np.clip([np.polyval(f, u) for f in fit], 0, 1) for u in (0, 1))
hexa = lambda c: "#%02X%02X%02X" % tuple(int(round(v * 255)) for v in c)
back = a + (b - a) * t[..., None]
print("gradient", hexa(a), hexa(b), "| worst difference with the render: %.1f/255" % (abs(back - wall).max() * 255))

# Foreground: the letter over its shadow, the shadow being one dark colour with the right opacity.
dark = np.array([10, 16, 84]) / 255
drop = wall - shade
span = wall - dark
alpha = np.clip((drop * span).sum(-1) / (span * span).sum(-1), 0, 1)
alpha = np.where(alpha < .004, 0, alpha)
la = letter[..., 3]
oa = la + alpha * (1 - la)
rgb = (letter[..., :3] * la[..., None] + dark * (alpha * (1 - la))[..., None]) / np.maximum(oa, 1e-6)[..., None]
fore = Image.fromarray((np.dstack([rgb, oa]) * 255).round().clip(0, 255).astype("uint8"), "RGBA")
fore.save(f"{SRC}/foreground.png")
edge = np.concatenate([oa[0], oa[-1], oa[:, 0], oa[:, -1]]).max()
print("opacity at the canvas edge: %.3f" % edge)


def resize(im, px):  # premultiplied, so no dark fringe appears
    return im.convert("RGBa").resize((px, px), Image.LANCZOS).convert("RGBA")


for d, k in dict(mdpi=1, hdpi=1.5, xhdpi=2, xxhdpi=3, xxxhdpi=4).items():
    os.makedirs(f"{RES}/mipmap-{d}", exist_ok=True)
    resize(fore, int(108 * k)).save(f"{RES}/mipmap-{d}/ic_launcher_foreground.webp", quality=95, alpha_quality=100, method=6)


def write(path, text):
    open(f"{RES}/{path}", "w", encoding="utf-8", newline="\n").write('<?xml version="1.0" encoding="utf-8"?>\n' + LICENCE + "\n" + text)


write("drawable/ic_launcher_background.xml", f"""<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <gradient android:type="linear" android:angle="315" android:startColor="{hexa(a)}" android:endColor="{hexa(b)}" />
</shape>
""")

# One colour (themed icons): the same drawing seen from the front, with the sharpened edge cut out.
K, CX, CZ = 17.0, 0.0, .89
X = lambda x: 54 + (x - CX) * K
Y = lambda z: 54 - (z - CZ) * K
p = lambda x, z: f"{X(x):.2f},{Y(z):.2f}"
R, H, PEN, TIP, CUT, PEAK = .30, 1.32, .50, -.34, .11, .15     # CUT: gap between paint and point; PEAK: height of its angle
r, half = R * K, .5 * K
low = PEN - CUT
side = R * (low - TIP) / (PEN - TIP) + .02
body = f"M{p(1 - R, H + .01)} L{p(1 - R, PEN)} L{p(1, PEN + PEAK)} L{p(1 + R, PEN)} L{p(1 + R, H + .01)} Z"
nib = f"M{p(1 - side, low)} L{p(1, low + PEAK)} L{p(1 + side, low)} L{p(1.04, TIP + .08)} Q{p(1, TIP - .03)} {p(.96, TIP + .08)} Z"
stroke = (f"M{p(-1, R)} V{Y(H):.2f} A{half:.2f},{half:.2f} 0 0 1 {p(0, H)} V{Y(R):.2f} "
          f"M{p(0, H)} A{half:.2f},{half:.2f} 0 0 1 {p(1, H)}")
write("drawable/ic_launcher_mono.xml", f"""<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:strokeColor="#000000" android:strokeWidth="{2 * r:.2f}" android:strokeLineCap="round" android:strokeLineJoin="round"
        android:pathData="{stroke}" />
    <path android:fillColor="#000000" android:pathData="{body}" />
    <path android:fillColor="#000000" android:pathData="{nib}" />
</vector>
""")
open(f"{SRC}/mono.svg", "w").write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72" width="432" height="432"><rect x="18" y="18" width="72" height="72" fill="#dfe3f7"/><g fill="#26306b"><path fill="none" stroke="#26306b" stroke-width="{2*r:.2f}" stroke-linecap="round" d="{stroke}"/><path d="{body}"/><path d="{nib}"/></g></svg>')

# The square mark (what a launcher shows: the centre 72 of 108 dp), for the store, the site and the README.
full = Image.alpha_composite(Image.fromarray((np.dstack([back, np.ones((n, n))]) * 255).round().astype("uint8"), "RGBA"), fore)
m = n // 6
full.crop((m, m, n - m, n - m)).convert("RGB").save("docs/img/logo-matita.png", optimize=True)
