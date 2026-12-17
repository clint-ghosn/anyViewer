"""UI artwork matching the app icon: seamless parchment textures and the eye emblem.

Run: python3 draw_ui_assets.py OUTDIR   (needs pycairo and Pillow)
"""
import math, random, sys
import cairo
import draw_icon as art
from PIL import Image

T = 512  # parchment tile size


def parchment_tile(path, dark=False, seed=3):
    rng = random.Random(seed)
    surf = cairo.ImageSurface(cairo.FORMAT_RGB24, T, T)
    ctx = cairo.Context(surf)
    base = (0.12, 0.095, 0.07) if dark else (0.935, 0.875, 0.735)
    stain = (0.75, 0.6, 0.35) if dark else (0.55, 0.36, 0.15)
    ctx.set_source_rgb(*base)
    ctx.paint()
    # Stains drawn 9 times (wrapped) so the tile repeats without seams
    for _ in range(46):
        x, y, r = rng.uniform(0, T), rng.uniform(0, T), rng.uniform(20, 120)
        a = rng.uniform(0.02, 0.06) if not dark else rng.uniform(0.015, 0.04)
        for dx in (-T, 0, T):
            for dy in (-T, 0, T):
                g = cairo.RadialGradient(x + dx, y + dy, 0, x + dx, y + dy, r)
                g.add_color_stop_rgba(0, *stain, a)
                g.add_color_stop_rgba(1, *stain, 0)
                ctx.set_source(g)
                ctx.arc(x + dx, y + dy, r, 0, 2 * math.pi)
                ctx.fill()
    # Paper fibres and specks
    for _ in range(260):
        x, y = rng.uniform(0, T), rng.uniform(0, T)
        ang, ln = rng.uniform(0, math.pi), rng.uniform(4, 16)
        for dx in (-T, 0, T):
            for dy in (-T, 0, T):
                ctx.set_source_rgba(*stain, rng.uniform(0.05, 0.12))
                ctx.set_line_width(0.7)
                ctx.move_to(x + dx, y + dy)
                ctx.line_to(x + dx + ln * math.cos(ang), y + dy + ln * math.sin(ang))
                ctx.stroke()
    for _ in range(1500):
        x, y = rng.uniform(0, T), rng.uniform(0, T)
        ctx.set_source_rgba(*stain, rng.uniform(0.04, 0.14))
        ctx.rectangle(x, y, 1.2, 1.2)
        ctx.fill()
    surf.write_to_png("/tmp/_tile.png")
    Image.open("/tmp/_tile.png").convert("RGB").save(path, quality=88)


def emblem(path, size=720):
    """Eye inside the brass rim with engraved rays, on transparency."""
    S, C = art.S, art.C
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, S, S)
    ctx = cairo.Context(surf)
    art.rng = random.Random(7)
    for i in range(180):
        a = i * 2 * math.pi / 180
        r0, r1 = 360, 470 + (18 if i % 2 else 0)
        art.inkline(ctx, [(C + r0 * math.cos(a), C + r0 * math.sin(a)), (C + r1 * math.cos(a), C + r1 * math.sin(a))],
                    1.6 if i % 2 else 2.4, 0.45)
    # parchment disc behind the eye so the eye reads on any background
    g = cairo.RadialGradient(C - 60, C - 90, 40, C, C, 352)
    g.add_color_stop_rgb(0, 0.97, 0.91, 0.76)
    g.add_color_stop_rgb(1, 0.82, 0.68, 0.45)
    ctx.set_source(g)
    ctx.arc(C, C, 352, 0, 2 * math.pi)
    ctx.fill()
    ctx.set_line_width(22)
    rg = cairo.LinearGradient(0, C - 480, 0, C + 480)
    rg.add_color_stop_rgb(0, 0.86, 0.68, 0.30)
    rg.add_color_stop_rgb(0.5, 0.55, 0.38, 0.14)
    rg.add_color_stop_rgb(1, 0.80, 0.60, 0.25)
    ctx.set_source(rg)
    ctx.arc(C, C, 352, 0, 2 * math.pi)
    ctx.stroke()
    for r, w in ((341, 3), (363, 3)):
        ctx.set_source_rgba(*art.INK, 0.9)
        ctx.set_line_width(w)
        ctx.arc(C, C, r, 0, 2 * math.pi)
        ctx.stroke()
    for i in range(24):
        a = i * 2 * math.pi / 24
        x, y = C + 352 * math.cos(a), C + 352 * math.sin(a)
        for k in range(3):
            b = a + k * math.pi / 3
            art.inkline(ctx, [(x - 6 * math.cos(b), y - 6 * math.sin(b)), (x + 6 * math.cos(b), y + 6 * math.sin(b))], 2.2, 0.85)
    art.rng = random.Random(11)
    ctx.save()
    ctx.translate(C, C); ctx.scale(0.98, 0.98); ctx.translate(-C, -C)
    # keep the eye inside the rim
    ctx.arc(C, C, 341, 0, 2 * math.pi)
    ctx.clip()
    art.eye(ctx)
    ctx.restore()
    surf.write_to_png("/tmp/_emblem.png")
    Image.open("/tmp/_emblem.png").resize((size, size), Image.LANCZOS).save(path)


def asterisk(path, size=96):
    """The golden asterisk iris on its own, for small accents (loading, bullets)."""
    S, C = art.S, art.C
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, S, S)
    ctx = cairo.Context(surf)
    art.rng = random.Random(5)
    for i in range(6):
        a = -math.pi / 2 + i * math.pi / 3
        tip = (C + 480 * math.cos(a), C + 480 * math.sin(a))
        l = (C + 90 * math.cos(a + math.pi / 2), C + 90 * math.sin(a + math.pi / 2))
        r = (C + 90 * math.cos(a - math.pi / 2), C + 90 * math.sin(a - math.pi / 2))
        ctx.move_to(*l); ctx.line_to(*tip); ctx.line_to(*r); ctx.close_path()
        gg = cairo.LinearGradient(C, C, tip[0], tip[1])
        gg.add_color_stop_rgb(0, 1.0, 0.90, 0.55)
        gg.add_color_stop_rgb(1, 0.85, 0.55, 0.15)
        ctx.set_source(gg)
        ctx.fill_preserve()
        ctx.set_source_rgba(*art.INK, 1)
        ctx.set_line_width(16)
        ctx.set_line_join(cairo.LINE_JOIN_ROUND)
        ctx.stroke()
    ctx.set_source_rgb(0.05, 0.16, 0.28)
    ctx.arc(C, C, 120, 0, 2 * math.pi)
    ctx.fill()
    surf.write_to_png("/tmp/_ast.png")
    Image.open("/tmp/_ast.png").resize((size, size), Image.LANCZOS).save(path)


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "."
    parchment_tile(f"{out}/parchment.jpg")
    parchment_tile(f"{out}/parchment_dark.jpg", dark=True)
    emblem(f"{out}/emblem.png")
    asterisk(f"{out}/asterisk.png")
