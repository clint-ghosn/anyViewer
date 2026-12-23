"""Play Store icon (512) and feature graphic (1024x500) from Mr. Eye's layers."""
import re, math, json, numpy as np, cv2, cairo
src = open("icon.py").read(); src = src[:src.index("for dens, px in")].replace("RES = sys.argv[1]", "RES = ''")
exec(src)
OUT = "/home/claude/anyviewer/store/"
fg, bg = make(1152)                       # 108 dp; launchers show the middle 72 dp
a = fg[..., 3:4] / 255; comp = bg * (1 - a) + fg[..., :3] * a
cv2.imwrite(OUT + "icon-512.png", cv2.resize(comp[192:960, 192:960].astype(np.uint8), (512, 512), interpolation=cv2.INTER_AREA))
W, H = 1024, 500
paper = cv2.resize(cv2.imread("/home/claude/anyviewer/app/src/main/res/drawable-night-nodpi/parchment.jpg")[:, :, :3], (1024, 1024))[262:762].astype(np.float32)
surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, W, H); c = cairo.Context(surf); X, Y = W / 2, H / 2
g = cairo.RadialGradient(X, Y, 100, X, Y, 480); g.add_color_stop_rgba(0, .92, .77, .42, .26); g.add_color_stop_rgba(1, 0, 0, 0, .35); c.set_source(g); c.paint()
def ring(r, w, al): c.set_source_rgba(.79, .59, .24, al); c.set_line_width(w); c.arc(X, Y, r, 0, 7); c.stroke()
for r, w, al in ((232, 2.5, 1), (214, 1.2, .6), (330, 1.5, .55), (455, 1.2, .35)): ring(r, w, al)
for R0, n, L, al in ((230, 144, 7, .9), (330, 180, 9, .5), (455, 240, 11, .32)):
    for i in range(n):
        t = i * 2 * math.pi / n; l = L * (2 if i % (n // 12) == 0 else 1); c.set_source_rgba(.79, .59, .24, al); c.set_line_width(1.3)
        c.move_to(X + R0 * math.cos(t), Y + R0 * math.sin(t)); c.line_to(X + (R0 - l) * math.cos(t), Y + (R0 - l) * math.sin(t)); c.stroke()
for i in range(12):
    t = i * math.pi / 6; r1, r2 = (238, 322) if i % 2 == 0 else (250, 305); m = (r1 + r2) / 2; w = .05
    P = lambda r, b: (X + r * math.cos(b), Y + r * math.sin(b))
    c.move_to(*P(r1, t)); c.line_to(*P(m, t + w)); c.line_to(*P(r2, t)); c.line_to(*P(m, t - w)); c.close_path()
    c.set_source_rgba(.79, .59, .24, .6); c.fill_preserve(); c.set_source_rgba(.93, .8, .55, .9); c.set_line_width(1); c.stroke()
o = np.ndarray((H, W, 4), np.uint8, surf.get_data()).astype(np.float32); al = o[..., 3:] / 255; im = paper * (1 - al) + o[..., :3]
k = 420 / 748; n = int(1024 * k); lay = np.zeros((1024, 1024, 4), np.float32); lay[..., 3] = sh * 255; over(lay, eye)
e = cv2.resize(lay, (n, n), interpolation=cv2.INTER_AREA); y0 = (n - H) // 2; x0 = (W - n) // 2; e = e[y0:y0 + H]
al = e[..., 3:] / 255; im[:, x0:x0 + n] = im[:, x0:x0 + n] * (1 - al) + e[..., :3] * al
cv2.imwrite(OUT + "feature-1024x500.png", np.clip(im, 0, 255).astype(np.uint8))
