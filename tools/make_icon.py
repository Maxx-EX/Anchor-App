#!/usr/bin/env python3
# 生成传统 mipmap 图标（48~192），和 drawable 里的矢量图保持同一套造型。
# 新版系统走 mipmap-anydpi-v26 的自适应图标，这里只是给老启动器兜底。
import math, os
from PIL import Image, ImageDraw

OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res")
S = 4  # 超采样倍数

BG_A = (14, 20, 34)
BG_B = (22, 32, 58)
BG_C = (11, 16, 32)
MINT = (143, 243, 218)
MINT_D = (47, 195, 166)
GLOW = (50, 224, 192)


def mix(c1, c2, t):
    return tuple(int(c1[i] + (c2[i] - c1[i]) * t) for i in range(3))


def gradient(size):
    img = Image.new("RGB", (size, size))
    d = ImageDraw.Draw(img)
    for i in range(size * 2):
        t = i / (size * 2 - 1)
        c = mix(BG_A, BG_B, min(1.0, t * 2)) if t < 0.5 else mix(BG_B, BG_C, (t - 0.5) * 2)
        d.line([(0, size - i), (i, size)], fill=c)
        d.line([(i, 0), (size, size - i)], fill=c)
    return img


def rounded_mask(size, radius):
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size - 1, size - 1], radius=radius, fill=255)
    return m


def anchor(draw, size, k):
    """k = 108 坐标系到像素的缩放"""
    def s(v):
        return v * k

    w_ring = s(5.4)
    cx, cy, r = s(54), s(30), s(8.4)
    draw.ellipse([cx - r - w_ring / 2, cy - r - w_ring / 2, cx + r + w_ring / 2, cy + r + w_ring / 2],
                 outline=MINT, width=int(w_ring))
    # 竖杆 + 横杆
    draw.line([(s(54), s(41)), (s(54), s(78))], fill=MINT_D, width=int(s(5.6)))
    draw.line([(s(42), s(50)), (s(66), s(50))], fill=MINT, width=int(s(5)))
    # 底部弧
    box = [s(34), s(42), s(74), s(82)]
    draw.arc(box, start=10, end=170, fill=MINT, width=int(s(5.4)))
    # 弧形两端的小尖
    draw.polygon([(s(34.2), s(61.4)), (s(31.6), s(67.4)), (s(37.4), s(66.2))], fill=MINT)
    draw.polygon([(s(73.8), s(61.4)), (s(76.4), s(67.4)), (s(70.6), s(66.2))], fill=MINT)
    # 圆头
    for p in [(54, 41), (54, 78)]:
        rr = s(2.8)
        draw.ellipse([s(p[0]) - rr, s(p[1]) - rr, s(p[0]) + rr, s(p[1]) + rr], fill=MINT_D)


def make(px, round_icon=False):
    size = px * S
    k = size / 108.0
    img = gradient(size).convert("RGBA")

    # 中心那团光晕
    glow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    for i in range(26, 0, -1):
        rr = size * 0.42 * i / 26
        a = int(46 * (1 - i / 26) ** 1.6)
        gd.ellipse([size * 0.5 - rr, size * 0.44 - rr, size * 0.5 + rr, size * 0.44 + rr],
                   fill=GLOW + (a,))
    img = Image.alpha_composite(img, glow)

    # 细网格斜线，和背景矢量一致
    grid = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    gdd = ImageDraw.Draw(grid)
    gdd.line([(size * 0.17, size * 0.80), (size * 0.83, size * 0.13)], fill=(255, 255, 255, 18), width=1)
    gdd.line([(size * 0.17, size * 0.19), (size * 0.83, size * 0.85)], fill=(255, 255, 255, 14), width=1)
    img = Image.alpha_composite(img, grid)

    # 锚
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    anchor(ImageDraw.Draw(layer), size, k)
    img = Image.alpha_composite(img, layer)

    mask = rounded_mask(size, int(size * 0.225))
    if round_icon:
        mask = Image.new("L", (size, size), 0)
        ImageDraw.Draw(mask).ellipse([0, 0, size - 1, size - 1], fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out.resize((px, px), Image.LANCZOS)


DENS = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
for name, px in DENS.items():
    d = os.path.join(OUT, "mipmap-" + name)
    os.makedirs(d, exist_ok=True)
    make(px).save(os.path.join(d, "ic_launcher.png"))
    make(px, True).save(os.path.join(d, "ic_launcher_round.png"))
    # 老系统上自适应图标的兜底层也顺手换掉
    fg = make(px)
    fg.save(os.path.join(d, "ic_launcher_foreground.png"))
print("icons done")