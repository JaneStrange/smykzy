# -*- coding: utf-8 -*-
"""从 1.png 矢量轮廓生成传统（API<26 兼容）位图图标，并把图1 处理成应用内 logo。"""
import os
import numpy as np
from PIL import Image, ImageDraw
import potrace

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
SRC_MARK = os.path.join(ROOT, ".view_1.png")      # 图2：纯标志
SRC_LOGO = os.path.join(ROOT, ".view_logo.png")   # 图1：带校名圆环的校徽
FG = "#14387E"

# ---- 描摹标志轮廓（1000 单位坐标，直接按比例绘制）----
arr = np.array(Image.open(SRC_MARK).convert("RGBA"))
lum = arr[:, :, :3].astype(float) @ np.array([0.299, 0.587, 0.114])
mask = lum < 200
path = potrace.Bitmap((~mask).astype(bool)).trace(turdsize=8, opttolerance=0.2)
contours = []
minx = miny = 1e9
maxx = maxy = -1e9
for curve in path.curves:
    seg = [("M", curve.start_point.x, curve.start_point.y)]
    for s in curve.segments:
        if s.is_corner:
            seg.append(("L", s.c.x, s.c.y))
            seg.append(("L", s.end_point.x, s.end_point.y))
        else:
            seg.append(("C", s.c1.x, s.c1.y, s.c2.x, s.c2.y, s.end_point.x, s.end_point.y))
    contours.append(seg)
    for p in seg:
        for i in range(1, len(p), 2):
            minx = min(minx, p[i]); maxx = max(maxx, p[i])
            miny = min(miny, p[i + 1]); maxy = max(maxy, p[i + 1])


def render(size, content_ratio, bg="#FFFFFF", circle_bg=False, pad_color=None):
    """把标志按 content_ratio 绘制在 size×size 画布上，返回 RGBA 图。"""
    scale = size * content_ratio / max(maxx - minx, maxy - miny)
    ox = (size - (maxx - minx) * scale) / 2 - minx * scale
    oy = (size - (maxy - miny) * scale) / 2 - miny * scale
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    dr = ImageDraw.Draw(img)
    if bg:
        if circle_bg:
            dr.ellipse([0, 0, size - 1, size - 1], fill=bg)
        else:
            dr.rectangle([0, 0, size - 1, size - 1], fill=bg)
    layers = []
    for seg in contours:
        poly, cur = [], None
        for p in seg:
            if p[0] in "ML":
                cur = (p[1] * scale + ox, p[2] * scale + oy)
                poly.append(cur)
            else:
                p0 = cur
                p1 = (p[1] * scale + ox, p[2] * scale + oy)
                p2 = (p[3] * scale + ox, p[4] * scale + oy)
                p3 = (p[5] * scale + ox, p[6] * scale + oy)
                n = max(12, int(size / 8))
                for i in range(1, n + 1):
                    t = i / n; mt = 1 - t
                    poly.append((mt**3*p0[0] + 3*mt*mt*t*p1[0] + 3*mt*t*t*p2[0] + t**3*p3[0],
                                 mt**3*p0[1] + 3*mt*mt*t*p1[1] + 3*mt*t*t*p2[1] + t**3*p3[1]))
                cur = p3
        layer = Image.new("1", (size, size), 0)
        ImageDraw.Draw(layer).polygon(poly, fill=1)
        layers.append(np.array(layer, dtype=bool))
    acc = np.zeros((size, size), dtype=bool)
    for l in layers:
        acc ^= l
    ink = Image.new("RGBA", (size, size), FG)
    img.paste(ink, (0, 0), Image.fromarray((acc * 255).astype(np.uint8), "L"))
    return img


# 传统方形图标：白底，标志占 72%
for dens, px in [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)]:
    d = os.path.join(RES, "mipmap-" + dens)
    os.makedirs(d, exist_ok=True)
    render(px, 0.72).save(os.path.join(d, "ic_launcher.png"))
    # 圆形图标：白色圆底 + 标志
    render(px, 0.60, circle_bg=True).save(os.path.join(d, "ic_launcher_round.png"))
    print("mipmap", dens, px)

nodpi = os.path.join(RES, "drawable-nodpi")
os.makedirs(nodpi, exist_ok=True)
render(512, 0.62).save(os.path.join(nodpi, "ic_launcher_playstore.png"))
render(432, 0.62).save(os.path.join(nodpi, "ic_launcher_preview.png"))

# 应用内 logo 用图1（带校名圆环的校徽），放大到 512 并保留透明背景
logo = Image.open(SRC_LOGO).convert("RGBA")
logo.resize((512, 512), Image.LANCZOS).save(os.path.join(nodpi, "ic_app_logo.png"))
print("app logo ->", logo.size, "-> 512")
