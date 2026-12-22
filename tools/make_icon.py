#!/usr/bin/env python3
"""رسم أيقونة «اقراء» برمجيًا (PIL + خط عربي حقيقي) — بدون توليد صور."""
import math
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.expanduser("~/workspace/iqra/assets")
KUFI = "/usr/share/fonts/truetype/noto/NotoKufiArabic-ExtraBold.ttf"
NASKH = "/usr/share/fonts/truetype/noto/NotoNaskhArabic-Bold.ttf"

EMERALD_D = (4, 47, 38)
EMERALD = (6, 78, 59)
EMERALD_L = (13, 122, 92)
GOLD = (212, 175, 55)
GOLD_L = (245, 215, 120)
GOLD_D = (146, 110, 24)
CREAM = (253, 246, 227)
CREAM_D = (238, 222, 190)
INK = (92, 64, 28)
TEAL = [(45, 212, 191), (20, 184, 166), (13, 148, 136), (153, 246, 228), (94, 234, 212)]


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def radial_bg(size):
    img = Image.new("RGB", (size, size), EMERALD_D)
    px = img.load()
    cx = cy = size / 2
    maxd = math.hypot(cx, cy)
    step = 4
    small = Image.new("RGB", (size // step, size // step))
    sp = small.load()
    for y in range(small.height):
        for x in range(small.width):
            d = math.hypot(x * step - cx, y * step - cy) / maxd
            sp[x, y] = lerp(EMERALD_L, EMERALD_D, min(1.0, d ** 0.8))
    return small.resize((size, size), Image.BILINEAR)


def star8(draw, cx, cy, r, color, width=2):
    for rot in (0, 45):
        pts = []
        for i in range(4):
            a = math.radians(rot + i * 90)
            pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
        draw.polygon(pts, outline=color, width=width)


def pattern(img, alpha=26, gap=None, r=None):
    size = img.width
    gap = gap or size // 6
    r = r or gap // 2
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    for row, y in enumerate(range(-gap, img.height + gap, gap)):
        off = (gap // 2) if row % 2 else 0
        for x in range(-gap + off, img.width + gap, gap):
            star8(d, x, y, r, GOLD + (alpha,), width=max(2, size // 512))
    img.alpha_composite(layer)


def sparkle(draw, cx, cy, r, color):
    pts = []
    for i in range(8):
        a = math.radians(i * 45 - 90)
        rad = r if i % 2 == 0 else r * 0.22
        pts.append((cx + rad * math.cos(a), cy + rad * math.sin(a)))
    draw.polygon(pts, fill=color)


def bezier(p0, p1, p2, p3, n=40):
    pts = []
    for i in range(n + 1):
        t = i / n
        mt = 1 - t
        x = mt**3 * p0[0] + 3 * mt**2 * t * p1[0] + 3 * mt * t**2 * p2[0] + t**3 * p3[0]
        y = mt**3 * p0[1] + 3 * mt**2 * t * p1[1] + 3 * mt * t**2 * p2[1] + t**3 * p3[1]
        pts.append((x, y))
    return pts


def draw_mushaf(img, draw, cx, cy, w):
    """مصحف مفتوح: غلاف ذهبي وصفحتان كريميتان بخطوط نص."""
    h = w * 0.62
    x0, x1 = cx - w / 2, cx + w / 2
    y0, y1 = cy - h / 2, cy + h / 2
    # ظل
    shadow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    sd = ImageDraw.Draw(shadow)
    sd.rounded_rectangle([x0, y0 + h * 0.06, x1, y1 + h * 0.10],
                         radius=w * 0.05, fill=(0, 0, 0, 110))
    img.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(w * 0.02)))
    # الغلاف
    draw.rounded_rectangle([x0, y0, x1, y1], radius=w * 0.045,
                           fill=GOLD_D, outline=GOLD, width=int(w * 0.012))
    draw.rounded_rectangle([x0 + w * 0.018, y0 + h * 0.03, x1 - w * 0.018, y1 - h * 0.03],
                           radius=w * 0.04, outline=GOLD_L, width=int(w * 0.006))
    # الصفحتان
    inset = w * 0.045
    for side in (-1, 1):
        outer_x = cx + side * (w / 2 - inset)
        top = bezier((cx, y0 + h * 0.10),
                     (cx + side * w * 0.18, y0 + h * 0.015),
                     (cx + side * w * 0.36, y0 + h * 0.02),
                     (outer_x, y0 + h * 0.09))
        bottom = bezier((outer_x, y1 - h * 0.09),
                        (cx + side * w * 0.36, y1 - h * 0.02),
                        (cx + side * w * 0.18, y1 - h * 0.015),
                        (cx, y1 - h * 0.10))
        page = top + bottom
        draw.polygon(page, fill=CREAM, outline=CREAM_D)
        # خطوط النص: مقاطع قصيرة تشبه الكلمات
        import random
        rows = 7
        for i in range(rows):
            t = 0.20 + i * 0.105
            ly = y0 + h * t + h * 0.04 * math.sin(math.pi * t)
            start = cx + side * w * 0.055
            end = cx + side * (w / 2 - inset - w * 0.055)
            rng = random.Random(1000 + i * 17 + (0 if side > 0 else 500))
            pos = start
            while (end - pos) * side > w * 0.045:
                seg = rng.uniform(0.045, 0.105) * w
                seg_end = pos + side * seg
                if (seg_end - end) * side > 0:
                    seg_end = end
                a, b = sorted([pos, seg_end])
                draw.rounded_rectangle([a, ly, b, ly + h * 0.024],
                                       radius=h * 0.012, fill=(158, 122, 76))
                pos = seg_end + side * w * 0.016
            if i in (1, 4):
                mx = end + side * w * 0.004
                r = h * 0.024
                draw.ellipse([mx - r, ly + h * 0.012 - r, mx + r, ly + h * 0.012 + r],
                             fill=GOLD, outline=GOLD_D, width=2)
    # كعب المصحف
    draw.line([(cx, y0 + h * 0.10), (cx, y1 - h * 0.10)],
              fill=(196, 164, 110), width=int(w * 0.01))



def draw_gem(img, draw, cx, cy, w):
    """جوهرة ماسية الأوجه بلون زمردي/فيروزي وإطار ذهبي."""
    h = w * 0.82
    top_y, mid_y, bot_y = cy - h / 2, cy - h * 0.08, cy + h / 2
    tl, tr = (cx - w * 0.34, top_y), (cx + w * 0.34, top_y)
    ml, mr = (cx - w / 2, mid_y), (cx + w / 2, mid_y)
    bot = (cx, bot_y)
    # توهج
    glow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse([cx - w * 0.75, cy - h * 0.75, cx + w * 0.75, cy + h * 0.75],
               fill=(45, 212, 191, 70))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(w * 0.18)))
    facets = [
        ([tl, tr, (cx + w * 0.18, mid_y), (cx - w * 0.18, mid_y)], TEAL[3]),
        ([tl, (cx - w * 0.18, mid_y), ml], TEAL[1]),
        ([tr, mr, (cx + w * 0.18, mid_y)], TEAL[4]),
        ([ml, (cx - w * 0.18, mid_y), bot], TEAL[2]),
        ([(cx - w * 0.18, mid_y), (cx + w * 0.18, mid_y), bot], TEAL[0]),
        ([(cx + w * 0.18, mid_y), mr, bot], TEAL[1]),
    ]
    for pts, col in facets:
        draw.polygon(pts, fill=col)
    outline = [tl, tr, mr, bot, ml]
    draw.line(outline + [tl], fill=GOLD, width=int(w * 0.035), joint="curve")
    draw.line([ml, mr], fill=(255, 255, 255), width=int(w * 0.016))
    for p in [(cx - w * 0.18, mid_y), (cx + w * 0.18, mid_y)]:
        draw.line([p, bot], fill=(255, 255, 255), width=int(w * 0.012))
    draw.line([tl, (cx - w * 0.18, mid_y)], fill=(255, 255, 255), width=int(w * 0.012))
    draw.line([tr, (cx + w * 0.18, mid_y)], fill=(255, 255, 255), width=int(w * 0.012))
    # لمعة
    sparkle(draw, cx - w * 0.30, top_y + h * 0.10, w * 0.10, (255, 255, 255))
    sparkle(draw, cx + w * 0.52, cy - h * 0.34, w * 0.09, GOLD_L)
    sparkle(draw, cx - w * 0.55, cy + h * 0.05, w * 0.065, GOLD_L)


def text_center(draw, cx, cy, s, font_path, size, fill, stroke=0, stroke_fill=None):
    font = ImageFont.truetype(font_path, size)
    draw.text((cx, cy), s, font=font, fill=fill, anchor="mm",
              direction="rtl", language="ar",
              stroke_width=stroke, stroke_fill=stroke_fill)
    return font


def emblem(img, cx, cy, scale, with_text=True):
    """الشعار: جوهرة فوق مصحف + اسم اقراء والقرآن الكريم."""
    d = ImageDraw.Draw(img)
    if with_text:
        text_center(d, cx, cy - 0.385 * scale, "اقراء", KUFI,
                    int(0.215 * scale), GOLD_L, stroke=int(0.008 * scale),
                    stroke_fill=GOLD_D)
        # زخرفة فاصلة
        fy = cy - 0.245 * scale
        d.line([(cx - 0.30 * scale, fy), (cx - 0.07 * scale, fy)],
               fill=GOLD, width=int(0.008 * scale))
        d.line([(cx + 0.07 * scale, fy), (cx + 0.30 * scale, fy)],
               fill=GOLD, width=int(0.008 * scale))
        star8(d, cx, fy, 0.035 * scale, GOLD, width=int(0.008 * scale))
    draw_mushaf(img, d, cx, cy + 0.16 * scale, 0.86 * scale)
    draw_gem(img, d, cx, cy - 0.045 * scale, 0.34 * scale)
    if with_text:
        # شريط سفلي
        bw, bh = 0.72 * scale, 0.155 * scale
        by = cy + 0.475 * scale
        d.rounded_rectangle([cx - bw / 2, by - bh / 2, cx + bw / 2, by + bh / 2],
                            radius=bh / 2, fill=(3, 38, 30, 235),
                            outline=GOLD, width=int(0.007 * scale))
        text_center(d, cx, by - 0.008 * scale, "القرآن الكريم", NASKH,
                    int(0.105 * scale), GOLD_L)


def make_icon():
    S = 2048
    img = radial_bg(S).convert("RGBA")
    pattern(img, alpha=22)
    d = ImageDraw.Draw(img)
    m = int(S * 0.045)
    d.rounded_rectangle([m, m, S - m, S - m], radius=int(S * 0.10),
                        outline=GOLD, width=int(S * 0.008))
    m2 = int(S * 0.065)
    d.rounded_rectangle([m2, m2, S - m2, S - m2], radius=int(S * 0.085),
                        outline=GOLD + (140,), width=int(S * 0.004))
    for x, y in [(m, m), (S - m, m), (m, S - m), (S - m, S - m)]:
        star8(d, x, y, S * 0.028, GOLD, width=int(S * 0.006))
    emblem(img, S / 2, S * 0.505, S * 0.88)
    img = img.resize((1024, 1024), Image.LANCZOS).convert("RGB")
    img.save(os.path.join(ROOT, "icon.png"))
    print("icon.png", img.size)


def make_foreground():
    S = 2048
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    # داخل منطقة الأمان للأيقونة التكيفية
    emblem(img, S / 2, S / 2, S * 0.74)
    img = img.resize((1024, 1024), Image.LANCZOS)
    img.save(os.path.join(ROOT, "icon-foreground.png"))
    print("icon-foreground.png", img.size)


def make_cover():
    W, H = 2400, 1350
    img = radial_bg(W).convert("RGBA").crop((0, (W - H) // 2, W, (W + H) // 2))
    pattern(img, alpha=20, gap=W // 9, r=W // 18)
    d = ImageDraw.Draw(img)
    m = 46
    d.rounded_rectangle([m, m, W - m, H - m], radius=60,
                        outline=GOLD, width=6)
    emblem(img, W * 0.72, H * 0.52, H * 0.98, with_text=False)
    d = ImageDraw.Draw(img)
    text_center(d, W * 0.30, H * 0.34, "اقراء", KUFI, 300, GOLD_L,
                stroke=3, stroke_fill=GOLD_D)
    text_center(d, W * 0.30, H * 0.55, "القرآن الكريم", NASKH, 130, (255, 255, 255))
    text_center(d, W * 0.30, H * 0.70, "اقرأ واجمع الجواهر", NASKH, 92, TEAL[3])
    img = img.resize((1600, 900), Image.LANCZOS).convert("RGB")
    img.save(os.path.join(ROOT, "store-cover.png"))
    print("store-cover.png", img.size)


if __name__ == "__main__":
    os.makedirs(ROOT, exist_ok=True)
    make_icon()
    make_foreground()
    make_cover()
