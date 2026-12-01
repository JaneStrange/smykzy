# -*- coding: utf-8 -*-
"""把位图标志描摹成 Android VectorDrawable 的 pathData（前景 + 背景两个 xml）。

用法: python scripts/trace_icon.py <源图.png> <输出目录> [前景色] [背景色]
原理: 二值化 -> potrace 曲线拟合 -> 按 108dp 自适应图标视口缩放并居中。
"""
import sys, os
import numpy as np
from PIL import Image, ImageDraw
import potrace

SRC = sys.argv[1]
OUT = sys.argv[2]
FG = sys.argv[3] if len(sys.argv) > 3 else "#14387E"
BG = sys.argv[4] if len(sys.argv) > 4 else "#FFFFFF"

img = Image.open(SRC).convert("RGBA")
arr = np.array(img)

if arr[:, :, 3].min() < 250:
    mask = arr[:, :, 3] > 128
    print("mask from alpha")
else:
    lum = arr[:, :, :3].astype(float) @ np.array([0.299, 0.587, 0.114])
    mask = lum < 200
    print("mask from luminance")

print("mask true px:", int(mask.sum()), "/", mask.size)
# potracer 内部会 invert，约定 True = 背景，因此取反后直接传入（库自身会在右/下补边）
mask = (~mask).astype(bool)

bmp = potrace.Bitmap(mask)
path = bmp.trace(turdsize=8, turnpolicy=potrace.POTRACE_TURNPOLICY_MINORITY,
                 alphamax=1.0, opticurve=1, opttolerance=0.2)

allc = []
minx = miny = 1e9
maxx = maxy = -1e9
for curve in path.curves:
    pts = [("M", curve.start_point.x, curve.start_point.y)]
    for seg in curve.segments:
        if seg.is_corner:
            pts.append(("L", seg.c.x, seg.c.y))
            pts.append(("L", seg.end_point.x, seg.end_point.y))
        else:
            pts.append(("C", seg.c1.x, seg.c1.y, seg.c2.x, seg.c2.y,
                        seg.end_point.x, seg.end_point.y))
    allc.append(pts)
    for p in pts:
        for i in range(1, len(p), 2):
            minx = min(minx, p[i]); maxx = max(maxx, p[i])
            miny = min(miny, p[i + 1]); maxy = max(maxy, p[i + 1])

bw, bh = maxx - minx, maxy - miny
print("bbox", round(bw, 1), round(bh, 1), "contours", len(allc))

target = 62.0
scale = target / max(bw, bh)
ox = (108 - bw * scale) / 2 - minx * scale
oy = (108 - bh * scale) / 2 - miny * scale

def tx(x): return x * scale + ox
def ty(y): return y * scale + oy

def fnum(v):
    s = ("%.2f" % v).rstrip("0").rstrip(".")
    return s if s and s != "-0" else "0"

# 1) 生成 pathData
parts = []
for pts in allc:
    d = []
    for p in pts:
        if p[0] == "M":
            d.append("M%s,%s" % (fnum(tx(p[1])), fnum(ty(p[2]))))
        elif p[0] == "L":
            d.append("L%s,%s" % (fnum(tx(p[1])), fnum(ty(p[2]))))
        else:
            d.append("C%s,%s %s,%s %s,%s" % (fnum(tx(p[1])), fnum(ty(p[2])),
                                             fnum(tx(p[3])), fnum(ty(p[4])),
                                             fnum(tx(p[5])), fnum(ty(p[6]))))
    d.append("Z")
    parts.append("".join(d))
path_data = " ".join(parts)

# 2) 反栅格化自检（even-odd: 逐个轮廓 XOR）
S = 4
def flatten(pts):
    out, cur = [], None
    for p in pts:
        if p[0] in "ML":
            cur = (tx(p[1]), ty(p[2])); out.append((cur[0] * S, cur[1] * S))
        else:
            p0 = cur
            p1 = (tx(p[1]), ty(p[2])); p2 = (tx(p[3]), ty(p[4])); p3 = (tx(p[5]), ty(p[6]))
            n = 24
            for i in range(1, n + 1):
                t = i / n; mt = 1 - t
                x = mt**3*p0[0] + 3*mt*mt*t*p1[0] + 3*mt*t*t*p2[0] + t**3*p3[0]
                y = mt**3*p0[1] + 3*mt*mt*t*p1[1] + 3*mt*t*t*p2[1] + t**3*p3[1]
                out.append((x * S, y * S))
            cur = p3
    return out

acc = np.zeros((108 * S, 108 * S), dtype=bool)
for pts in allc:
    poly = flatten(pts)
    if len(poly) < 3:
        continue
    layer = Image.new("1", (108 * S, 108 * S), 0)
    ImageDraw.Draw(layer).polygon(poly, fill=1)
    acc ^= np.array(layer, dtype=bool)

canvas = Image.new("RGBA", (108 * S, 108 * S), BG)
fg_img = Image.new("RGBA", (108 * S, 108 * S), FG)
canvas.paste(fg_img, (0, 0), Image.fromarray((acc * 255).astype(np.uint8), "L"))
os.makedirs(OUT, exist_ok=True)
canvas.save(os.path.join(OUT, "_preview_432.png"))
print("path chars:", len(path_data), "coverage:", round(acc.mean() * 100, 1), "%")

fg_xml = '''<?xml version="1.0" encoding="utf-8"?>
<!-- 自适应图标前景：三明医学科技职业学院标志（由 1.png 矢量描摹，108dp 视口） -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="%s"
        android:fillType="evenOdd"
        android:pathData="%s" />
</vector>
''' % (FG, path_data)

bg_xml = '''<?xml version="1.0" encoding="utf-8"?>
<!-- 自适应图标背景：纯色底板（108dp 视口，铺满） -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="%s"
        android:pathData="M0,0h108v108h-108z" />
</vector>
''' % BG

open(os.path.join(OUT, "ic_launcher_foreground.xml"), "w", encoding="utf-8").write(fg_xml)
open(os.path.join(OUT, "ic_launcher_background.xml"), "w", encoding="utf-8").write(bg_xml)
print("xml written")
