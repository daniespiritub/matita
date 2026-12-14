"""Builds a contact sheet from screenshots: python tools/contact.py <prefix> <out.png>"""
import sys, glob
from PIL import Image
files = sorted(glob.glob(f"testdata/screens/{sys.argv[1]}-*.png"))
ims = [Image.open(f).convert("RGB") for f in files]
th = 900 if ims[0].height > ims[0].width else 520
ims = [im.resize((int(im.width * th / im.height), th)) for im in ims]
cols = 3; rows = (len(ims) + cols - 1) // cols
W = max(i.width for i in ims)
sheet = Image.new("RGB", (cols * W + (cols + 1) * 10, rows * th + (rows + 1) * 10), (90, 90, 90))
for k, im in enumerate(ims):
    sheet.paste(im, (10 + (k % cols) * (W + 10), 10 + (k // cols) * (th + 10)))
sheet.save(sys.argv[2]); print(sys.argv[2], sheet.size, [f.split("-", 1)[1] for f in files])
