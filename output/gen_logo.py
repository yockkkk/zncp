# -*- coding: utf-8 -*-
"""生成智味AI 品牌 Logo（512x512 PNG，圆角图标风）。"""
from PIL import Image, ImageDraw, ImageFont

W = 512
R = 96  # corner radius
NAVY_T = (31, 56, 100)    # 1F3864
NAVY_B = (44, 74, 120)
GOLD = (240, 193, 78)
GOLD_L = (250, 214, 120)
WHITE = (255, 255, 255)

# 背景渐变
base = Image.new("RGB", (W, W), NAVY_T)
d = ImageDraw.Draw(base)
for y in range(W):
    t = y / (W - 1)
    col = tuple(int(NAVY_T[i] + (NAVY_B[i] - NAVY_T[i]) * t) for i in range(3))
    d.line([(0, y), (W, y)], fill=col)

# 碗（金色下半椭圆）
d.pieslice([168, 122, 344, 298], 0, 180, fill=GOLD)
# 碗口沿（浅金椭圆盘）
d.ellipse([160, 196, 352, 236], fill=GOLD_L)
d.ellipse([182, 204, 330, 228], fill=NAVY_T)  # 内圈挖空形成碗口

# AI 智能升腾点（三点连线，象征热气 + 神经节点）
pts = [(212, 104), (256, 74), (300, 104)]
d.line([pts[0], pts[1]], fill=WHITE, width=5)
d.line([pts[1], pts[2]], fill=WHITE, width=5)
for i, (x, y) in enumerate(pts):
    r = 16 if i == 1 else 12
    fill = GOLD_L if i == 1 else WHITE
    d.ellipse([x - r, y - r, x + r, y + r], fill=fill)

# 文字 智味AI
font = ImageFont.truetype("C:/Windows/Fonts/msyhbd.ttc", 92)
s1, s2 = "智味", "AI"
b1 = d.textbbox((0, 0), s1, font=font)
b2 = d.textbbox((0, 0), s2, font=font)
w1 = b1[2] - b1[0]
w2 = b2[2] - b2[0]
gap = 8
total = w1 + gap + w2
x0 = (W - total) // 2
y0 = 350
d.text((x0 - b1[0], y0), s1, font=font, fill=WHITE)
d.text((x0 + w1 + gap - b2[0], y0), s2, font=font, fill=GOLD)

# 圆角遮罩
mask = Image.new("L", (W, W), 0)
md = ImageDraw.Draw(mask)
md.rounded_rectangle([0, 0, W - 1, W - 1], radius=R, fill=255)
out = Image.new("RGBA", (W, W), (0, 0, 0, 0))
out.paste(base, (0, 0), mask)

# 细金边
od = ImageDraw.Draw(out)
od.rounded_rectangle([4, 4, W - 5, W - 5], radius=R - 4, outline=GOLD, width=3)

path = r"C:\Users\lenovo\Desktop\zncp\智味AI_logo.png"
out.save(path)
print("SAVED:", path, out.size)
