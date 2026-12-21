"""Adaptive Resolution logo: one blocky scene, left half full-res, right half low-res,
split by a diagonal; a crisp hotbar (the HUD) stays sharp on top of both."""
import random
import sys
from PIL import Image, ImageDraw, ImageFilter

S = 512           # output size
BASE = 64         # "full resolution" scene grid
LOW = 20          # "low resolution" scene grid
random.seed(7)


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def scene(n):
    """Draw the scene on an n x n grid (n = BASE); returns RGB image."""
    im = Image.new("RGB", (n, n))
    px = im.load()
    rnd = random.Random(3)
    # terrain height per column: rolling hills
    import math
    heights = []
    for x in range(n):
        h = 0.60 + 0.07 * math.sin(x / n * 6.0 + 0.6) + 0.04 * math.sin(x / n * 13.0)
        heights.append(int(h * n))
    sun_c, sun_r = (int(n * 0.30), int(n * 0.24)), n * 0.085
    for y in range(n):
        for x in range(n):
            top = heights[x]
            if y < top:
                c = lerp((70, 120, 225), (150, 200, 255), y / top)
                # sun (square, Minecraft-style)
                if abs(x - sun_c[0]) <= sun_r and abs(y - sun_c[1]) <= sun_r:
                    c = (255, 244, 170)
                elif abs(x - sun_c[0]) <= sun_r + 2 and abs(y - sun_c[1]) <= sun_r + 2:
                    c = lerp(c, (255, 240, 180), 0.18)
            elif y < top + max(2, n // 24):
                g = rnd.randint(-14, 14)
                c = (88 + g, 170 + g, 60 + g // 2)
            else:
                d = rnd.randint(-12, 12)
                stone = y > top + n * 0.16
                c = (125 + d, 125 + d, 128 + d) if stone else (134 + d, 96 + d, 62 + d)
            px[x, y] = c
    # clouds
    for cx, cy, w in ((0.55, 0.14, 0.22), (0.80, 0.26, 0.16), (0.08, 0.34, 0.14)):
        x0, y0 = int(cx * n), int(cy * n)
        ww, hh = int(w * n), max(2, int(0.045 * n))
        for y in range(y0, y0 + hh):
            for x in range(x0, min(n, x0 + ww)):
                if y < heights[min(x, n - 1)]:
                    px[x, y] = (245, 248, 255)
    # a tree
    tx = int(n * 0.50)
    ty = heights[tx]
    for y in range(ty - int(n * 0.13), ty):
        for x in range(tx, tx + max(1, n // 21)):
            px[x, y] = (110, 80, 48)
    for y in range(ty - int(n * 0.30), ty - int(n * 0.12)):
        for x in range(tx - int(n * 0.10), tx + int(n * 0.13)):
            g = rnd.randint(-12, 12)
            px[x, y] = (46 + g, 128 + g, 46 + g)
    return im


full = scene(BASE).resize((S, S), Image.NEAREST)
low = scene(BASE).resize((LOW, LOW), Image.BOX).resize((S, S), Image.NEAREST)

# diagonal split: low-res on the lower-right side
mask = Image.new("L", (S, S), 0)
ImageDraw.Draw(mask).polygon([(S * 0.62, 0), (S, 0), (S, S), (S * 0.38, S)], fill=255)
img = Image.composite(low, full, mask)

d = ImageDraw.Draw(img)
# divider line with soft glow
glow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
ImageDraw.Draw(glow).line([(S * 0.62, 0), (S * 0.38, S)], fill=(255, 255, 255, 170), width=18)
glow = glow.filter(ImageFilter.GaussianBlur(9))
img = Image.alpha_composite(img.convert("RGBA"), glow)
d = ImageDraw.Draw(img)
d.line([(S * 0.62, 0), (S * 0.38, S)], fill=(255, 255, 255, 255), width=6)

# crisp HUD: hotbar across the bottom, drawn at full output resolution
slots, slot = 5, 64
bw = slots * slot + 8
bx, by = (S - bw) // 2, S - slot - 40
d.rectangle([bx, by, bx + bw, by + slot + 8], fill=(20, 20, 24, 235))
for i in range(slots):
    x = bx + 4 + i * slot
    d.rectangle([x + 3, by + 7, x + slot - 3, by + slot + 1], fill=(92, 92, 98, 255))
    d.rectangle([x + 6, by + 10, x + slot - 6, by + slot - 2], fill=(140, 140, 148, 255))
sel = bx + 4 + 2 * slot  # selected slot
d.rectangle([sel - 2, by + 2, sel + slot + 2, by + slot + 6], outline=(255, 255, 255, 255), width=5)
# hearts above the hotbar (crisp)
def heart(cx, cy, s, col):
    pts = [(0, 1), (1, 0), (2, 0), (3, 1), (4, 0), (5, 0), (6, 1), (6, 3), (3, 6), (0, 3)]
    d.polygon([(cx + x * s, cy + y * s) for x, y in pts], fill=col, outline=(40, 0, 0, 255))
for i in range(5):
    heart(bx + 4 + i * 26, by - 30, 3.4, (230, 30, 40, 255))

# rounded-corner mask + subtle border
r = 72
rm = Image.new("L", (S * 4, S * 4), 0)
ImageDraw.Draw(rm).rounded_rectangle([0, 0, S * 4 - 1, S * 4 - 1], radius=r * 4, fill=255)
rm = rm.resize((S, S), Image.LANCZOS)
out = Image.new("RGBA", (S, S), (0, 0, 0, 0))
out.paste(img, (0, 0), rm)
bd = Image.new("RGBA", (S * 4, S * 4), (0, 0, 0, 0))
ImageDraw.Draw(bd).rounded_rectangle([6, 6, S * 4 - 7, S * 4 - 7], radius=r * 4, outline=(15, 20, 35, 255), width=22)
out = Image.alpha_composite(out, bd.resize((S, S), Image.LANCZOS))

outdir = sys.argv[1]
out.save(f"{outdir}/logo-512.png")
out.resize((128, 128), Image.LANCZOS).save(f"{outdir}/logo-128.png")
