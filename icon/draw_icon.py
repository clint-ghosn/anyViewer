"""Engraved-style anyViewer icon: an inked eye with a starburst-asterisk iris on aged parchment.

Draws at 1024 px; the adaptive-icon layers are cut from it. Run: python3 draw_icon.py OUTDIR
"""
import math, random, sys
import cairo

S = 1024
C = S / 2
INK = (0.17, 0.11, 0.07)
rng = random.Random(7)


def jitter(a):
    return rng.uniform(-a, a)


def inkline(ctx, pts, w, alpha=1.0, col=INK):
    """Hand-drawn line: slightly wobbly, tapered by drawing several thinner passes."""
    ctx.save()
    ctx.set_line_cap(cairo.LINE_CAP_ROUND)
    ctx.set_line_join(cairo.LINE_JOIN_ROUND)
    ctx.set_source_rgba(*col, alpha)
    ctx.set_line_width(w)
    ctx.move_to(*pts[0])
    for p in pts[1:]:
        ctx.line_to(p[0] + jitter(0.6), p[1] + jitter(0.6))
    ctx.stroke()
    ctx.restore()


def bezier_pts(p0, p1, p2, p3, n=40):
    out = []
    for i in range(n + 1):
        t = i / n
        a = (1 - t) ** 3; b = 3 * (1 - t) ** 2 * t; c = 3 * (1 - t) * t * t; d = t ** 3
        out.append((a * p0[0] + b * p1[0] + c * p2[0] + d * p3[0], a * p0[1] + b * p1[1] + c * p2[1] + d * p3[1]))
    return out


# Eye outline (almond) as two cubic curves
L, R = (C - 330, C + 10), (C + 330, C - 10)
UP = (L, (C - 170, C - 255), (C + 170, C - 265), R)
LO = (R, (C + 170, C + 215), (C - 170, C + 230), L)


def eye_path(ctx, grow=0):
    ctx.move_to(L[0] - grow, L[1])
    ctx.curve_to(UP[1][0], UP[1][1] - grow, UP[2][0], UP[2][1] - grow, R[0] + grow, R[1])
    ctx.curve_to(LO[1][0], LO[1][1] + grow, LO[2][0], LO[2][1] + grow, L[0] - grow, L[1])
    ctx.close_path()


def background(ctx):
    # Aged parchment
    g = cairo.RadialGradient(C - 80, C - 120, 60, C, C, S * 0.75)
    g.add_color_stop_rgb(0, 0.96, 0.89, 0.72)
    g.add_color_stop_rgb(0.55, 0.88, 0.76, 0.53)
    g.add_color_stop_rgb(1, 0.55, 0.38, 0.20)
    ctx.set_source(g)
    ctx.paint()
    # Stains and fibres
    for _ in range(90):
        x, y, r = rng.uniform(0, S), rng.uniform(0, S), rng.uniform(8, 70)
        sg = cairo.RadialGradient(x, y, 0, x, y, r)
        sg.add_color_stop_rgba(0, 0.45, 0.28, 0.12, rng.uniform(0.03, 0.09))
        sg.add_color_stop_rgba(1, 0.45, 0.28, 0.12, 0)
        ctx.set_source(sg)
        ctx.arc(x, y, r, 0, 2 * math.pi)
        ctx.fill()
    for _ in range(2500):
        x, y = rng.uniform(0, S), rng.uniform(0, S)
        ctx.set_source_rgba(0.35, 0.22, 0.10, rng.uniform(0.05, 0.18))
        ctx.rectangle(x, y, 1.4, 1.4)
        ctx.fill()
    # Engraved rays behind the eye
    for i in range(180):
        a = i * 2 * math.pi / 180
        r0, r1 = 360, 470 + (18 if i % 2 else 0)
        inkline(ctx, [(C + r0 * math.cos(a), C + r0 * math.sin(a)), (C + r1 * math.cos(a), C + r1 * math.sin(a))],
                1.6 if i % 2 else 2.4, 0.35)
    # Brass rim with runes
    ctx.set_line_width(22)
    rg = cairo.LinearGradient(0, C - 480, 0, C + 480)
    rg.add_color_stop_rgb(0, 0.86, 0.68, 0.30)
    rg.add_color_stop_rgb(0.5, 0.55, 0.38, 0.14)
    rg.add_color_stop_rgb(1, 0.80, 0.60, 0.25)
    ctx.set_source(rg)
    ctx.arc(C, C, 352, 0, 2 * math.pi)
    ctx.stroke()
    for r, w in ((341, 3), (363, 3)):
        ctx.set_source_rgba(*INK, 0.9)
        ctx.set_line_width(w)
        ctx.arc(C, C, r, 0, 2 * math.pi)
        ctx.stroke()
    for i in range(24):  # tiny asterisk runes on the rim
        a = i * 2 * math.pi / 24
        x, y = C + 352 * math.cos(a), C + 352 * math.sin(a)
        for k in range(3):
            b = a + k * math.pi / 3
            inkline(ctx, [(x - 6 * math.cos(b), y - 6 * math.sin(b)), (x + 6 * math.cos(b), y + 6 * math.sin(b))], 2.2, 0.85)


def eye(ctx):
    # Soft shadow under the eye
    ctx.save()
    ctx.translate(8, 16)
    eye_path(ctx, 14)
    ctx.set_source_rgba(0.25, 0.14, 0.05, 0.35)
    ctx.fill()
    ctx.restore()

    # Lids: skin-toned band around the eye
    ctx.save()
    eye_path(ctx, 34)
    lg = cairo.LinearGradient(0, C - 300, 0, C + 260)
    lg.add_color_stop_rgb(0, 0.80, 0.60, 0.44)
    lg.add_color_stop_rgb(1, 0.86, 0.68, 0.52)
    ctx.set_source(lg)
    ctx.fill()
    ctx.restore()

    # Engraved hatching on the lids (inside the lid band, outside the eye)
    ctx.save()
    eye_path(ctx, 34)
    eye_path(ctx)
    ctx.set_fill_rule(cairo.FILL_RULE_EVEN_ODD)
    ctx.clip()
    for k in range(-70, 70):
        x = C + k * 9
        inkline(ctx, [(x - 40, C - 330), (x + 40, C + 330)], 1.3, 0.35)
    ctx.restore()
    for _ in range(900):   # stipple under the lower lid
        t = rng.random()
        x = (1 - t) ** 3 * LO[0][0] + 3 * (1 - t) ** 2 * t * LO[1][0] + 3 * (1 - t) * t * t * LO[2][0] + t ** 3 * LO[3][0]
        y = (1 - t) ** 3 * LO[0][1] + 3 * (1 - t) ** 2 * t * LO[1][1] + 3 * (1 - t) * t * t * LO[2][1] + t ** 3 * LO[3][1]
        d = abs(rng.gauss(0, 22)) + 36
        ctx.set_source_rgba(*INK, rng.uniform(0.2, 0.6))
        ctx.arc(x + jitter(4), y + d, rng.uniform(0.8, 1.8), 0, 6.3)
        ctx.fill()

    # Sclera
    ctx.save()
    eye_path(ctx)
    ctx.clip()
    sg = cairo.RadialGradient(C, C, 60, C, C, 360)
    sg.add_color_stop_rgb(0, 0.99, 0.97, 0.92)
    sg.add_color_stop_rgb(0.7, 0.93, 0.88, 0.80)
    sg.add_color_stop_rgb(1, 0.78, 0.66, 0.56)
    ctx.set_source(sg)
    ctx.paint()

    # Veins: branching random walks from the corners
    def vein(x, y, a, length, w):
        pts = [(x, y)]
        for _ in range(int(length / 6)):
            a += rng.uniform(-0.35, 0.35)
            x += 6 * math.cos(a); y += 6 * math.sin(a)
            pts.append((x, y))
            if rng.random() < 0.06 and w > 0.8:
                vein(x, y, a + rng.choice((-0.8, 0.8)), length * 0.45, w * 0.6)
        inkline(ctx, pts, w, 0.55, (0.70, 0.12, 0.10))
    for _ in range(9):
        vein(L[0] + 10, L[1] + rng.uniform(-30, 30), rng.uniform(-0.5, 0.5), rng.uniform(120, 200), 2.2)
        vein(R[0] - 10, R[1] + rng.uniform(-30, 30), math.pi + rng.uniform(-0.5, 0.5), rng.uniform(120, 200), 2.2)

    # Shadow of the upper lid on the eyeball (cross-hatching)
    ctx.save()
    ctx.move_to(L[0], L[1]); ctx.curve_to(*UP[1], *UP[2], *R)
    ctx.curve_to(C + 170, C - 150, C - 170, C - 140, L[0], L[1])
    ctx.close_path()
    ctx.clip()
    for k in range(-60, 60):
        x = C + k * 11
        inkline(ctx, [(x - 80, C - 300), (x + 80, C - 60)], 1.6, 0.45)
    for k in range(-60, 60):
        x = C + k * 15
        inkline(ctx, [(x + 80, C - 300), (x - 80, C - 60)], 1.2, 0.30)
    ctx.restore()

    # Iris: deep blue disc with radial fibres
    ir = 172
    ig = cairo.RadialGradient(C - 30, C - 40, 10, C, C, ir)
    ig.add_color_stop_rgb(0, 0.42, 0.72, 0.84)
    ig.add_color_stop_rgb(0.55, 0.16, 0.42, 0.62)
    ig.add_color_stop_rgb(1, 0.05, 0.16, 0.28)
    ctx.set_source(ig)
    ctx.arc(C, C, ir, 0, 2 * math.pi)
    ctx.fill()
    for i in range(260):
        a = i * 2 * math.pi / 260 + jitter(0.01)
        r0 = rng.uniform(40, 70)
        inkline(ctx, [(C + r0 * math.cos(a), C + r0 * math.sin(a)), (C + ir * math.cos(a), C + ir * math.sin(a))],
                1.1, rng.uniform(0.15, 0.4), (0.02, 0.08, 0.15))

    # The asterisk: six tapered golden spokes with ink outlines
    def spoke(a, length, base):
        tip = (C + length * math.cos(a), C + length * math.sin(a))
        lft = (C + base * math.cos(a + math.pi / 2), C + base * math.sin(a + math.pi / 2))
        rgt = (C + base * math.cos(a - math.pi / 2), C + base * math.sin(a - math.pi / 2))
        ctx.move_to(*lft)
        ctx.line_to(*tip)
        ctx.line_to(*rgt)
        ctx.close_path()
    for i in range(6):
        a = -math.pi / 2 + i * math.pi / 3
        spoke(a, 158, 30)
        gg = cairo.LinearGradient(C, C, C + 158 * math.cos(a), C + 158 * math.sin(a))
        gg.add_color_stop_rgb(0, 1.0, 0.90, 0.55)
        gg.add_color_stop_rgb(1, 0.85, 0.55, 0.15)
        ctx.set_source(gg)
        ctx.fill_preserve()
        ctx.set_source_rgba(*INK, 0.95)
        ctx.set_line_width(4)
        ctx.set_line_join(cairo.LINE_JOIN_ROUND)
        ctx.stroke()
        # engraved centre line on each spoke
        inkline(ctx, [(C + 40 * math.cos(a), C + 40 * math.sin(a)), (C + 140 * math.cos(a), C + 140 * math.sin(a))], 1.6, 0.6)

    # Pupil and highlights
    ctx.set_source_rgb(0.03, 0.02, 0.02)
    ctx.arc(C, C, 46, 0, 2 * math.pi)
    ctx.fill()
    ctx.set_source_rgba(1, 1, 1, 0.92)
    ctx.arc(C - 62, C - 70, 22, 0, 2 * math.pi)
    ctx.fill()
    ctx.set_source_rgba(1, 1, 1, 0.7)
    ctx.arc(C + 40, C + 52, 9, 0, 2 * math.pi)
    ctx.fill()
    # Iris rim
    ctx.set_source_rgba(*INK, 0.95)
    ctx.set_line_width(6)
    ctx.arc(C, C, ir, 0, 2 * math.pi)
    ctx.stroke()
    ctx.restore()  # end sclera clip

    # Lid outlines (heavier on top), crease above, lashes
    inkline(ctx, bezier_pts(*UP), 11)
    inkline(ctx, bezier_pts(*LO), 6)
    crease = bezier_pts((L[0] + 40, L[1] - 40), (C - 150, C - 330), (C + 150, C - 340), (R[0] - 40, R[1] - 50))
    inkline(ctx, crease, 4, 0.8)
    for k in range(0, len(crease) - 1, 2):  # hatching between crease and lid
        x, y = crease[k]
        inkline(ctx, [(x, y), (x + 6, y + 26)], 1.5, 0.45)
    up = bezier_pts(*UP, n=60)
    for k in range(4, 57, 3):
        x, y = up[k]
        t = k / 60
        a = -math.pi / 2 + (t - 0.5) * 2.2
        ln = (50 + 45 * math.sin(math.pi * t)) * rng.uniform(0.85, 1.1)
        cx, cy = x + ln * 0.6 * math.cos(a) - 10, y + ln * 0.6 * math.sin(a)
        ex, ey = x + ln * math.cos(a + 0.35 * (t - 0.5)), y + ln * math.sin(a) - 8
        curl = 18 * (t - 0.5)
        inkline(ctx, bezier_pts((x, y), (cx, cy), (ex - curl, ey - 6), (ex + curl * 0.6, ey + 10), 14), 4.6)
        inkline(ctx, bezier_pts((x, y), (cx, cy), (ex - curl, ey - 6), (ex + curl * 0.6, ey + 10), 14), 2.0, 0.5, (0.35, 0.22, 0.12))
    lo = bezier_pts(*LO, n=60)
    for k in range(8, 53, 4):
        x, y = lo[k]
        t = k / 60
        a = math.pi / 2 + (t - 0.5) * 1.6
        inkline(ctx, [(x, y), (x + 26 * math.cos(a), y + 26 * math.sin(a))], 2.4, 0.85)


def render(path, with_bg=True, with_eye=True, scale=1.0):
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, S, S)
    ctx = cairo.Context(surf)
    global rng
    if with_bg:
        rng = random.Random(7)
        background(ctx)
    if with_eye:
        rng = random.Random(11)
        ctx.save()
        ctx.translate(C, C); ctx.scale(scale, scale); ctx.translate(-C, -C)
        eye(ctx)
        ctx.restore()
    surf.write_to_png(path)


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "."
    render(f"{out}/full.png", scale=0.98)
    render(f"{out}/background.png", with_eye=False)
    render(f"{out}/foreground.png", with_bg=False, scale=0.98)
