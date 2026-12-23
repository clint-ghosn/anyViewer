"""Launcher icon from Mr. Eye's painted layers: the eye in its brass monocle on dark parchment with brass rays."""
import json, math, sys
import numpy as np, cv2, cairo
D = "out"; RES = sys.argv[1]
G = json.load(open(f"{D}/geom.json"))
L = lambda n: cv2.imread(f"{D}/{n}.png", cv2.IMREAD_UNCHANGED).astype(np.float32)
base, upper, front = L("base"), L("upper"), L("front")
iris = L("iris")
S = 1024
def over(dst, src):
    a = src[..., 3:4] / 255
    dst[..., :3] = dst[..., :3] * (1 - a) + src[..., :3] * a
    dst[..., 3:] = np.maximum(dst[..., 3:], src[..., 3:])
eye = base.copy()
# iris, looking straight out, clipped to the opening
half = G["iris"]["S"]; cx, cy = G["iris"]["cx"], G["iris"]["cy"]
ir = cv2.resize(iris, (int(2 * half), int(2 * half)), interpolation=cv2.INTER_AREA)
lay = np.zeros((S, S, 4), np.float32); x0, y0 = int(round(cx - half)), int(round(cy - half))
lay[y0:y0 + ir.shape[0], x0:x0 + ir.shape[1]] = ir
op = np.zeros((S, S), np.uint8)
poly = np.array(G["top"] + G["bot"][::-1], np.int32); cv2.fillPoly(op, [poly], 255, cv2.LINE_AA)
lay[..., 3] *= op / 255.0
over(eye, lay); over(eye, upper)
# the monocle without its rays
yy, xx = np.mgrid[0:S, 0:S]; r = np.hypot(xx - 512, yy - 512)
fr = front.copy(); fr[..., 3] *= np.clip(374 - r, 0, 1)
over(eye, fr)
eye[..., 3] *= np.clip(374 - r, 0, 1)
# soft shadow under the monocle
sh = np.zeros((S, S), np.float32); cv2.circle(sh, (512, 524), 372, 1, -1); sh = cv2.GaussianBlur(sh, (0, 0), 14) * 0.55
def make(px):
    # foreground: the monocle fills 63 of the icon's 108 dp
    fg = np.zeros((S, S, 4), np.float32); fg[..., 3] = sh * 255
    over(fg, eye)
    scale = (63 / 108) * px / 748
    big = int(round(S * scale))
    small = cv2.resize(fg, (big, big), interpolation=cv2.INTER_AREA)
    out = np.zeros((px, px, 4), np.float32); o = (px - big) // 2
    a, b = max(0, -o), max(0, o)
    n = min(big - a, px - b)
    out[b:b + n, b:b + n] = small[a:a + n, a:a + n]
    # background: dark parchment, warm glow, brass rays
    surf = cairo.ImageSurface(cairo.FORMAT_RGB24, px, px); c = cairo.Context(surf)
    g = cairo.RadialGradient(px / 2, px / 2, 0, px / 2, px / 2, px * 0.72)
    g.add_color_stop_rgb(0, 0.30, 0.22, 0.13); g.add_color_stop_rgb(0.55, 0.16, 0.11, 0.07); g.add_color_stop_rgb(1, 0.08, 0.05, 0.03)
    c.set_source(g); c.paint()
    for i in range(96):
        a0 = i * 2 * math.pi / 96; r0 = px * 0.27; r1 = px * (0.6 if i % 2 else 0.7)
        c.set_source_rgba(0.8, 0.6, 0.24, 0.35 if i % 2 else 0.6); c.set_line_width(px / 432 * (1.4 if i % 2 else 2.2))
        c.move_to(px / 2 + r0 * math.cos(a0), px / 2 + r0 * math.sin(a0)); c.line_to(px / 2 + r1 * math.cos(a0), px / 2 + r1 * math.sin(a0)); c.stroke()
    bg = np.ndarray((px, px, 4), np.uint8, surf.get_data())[..., :3].copy()
    return np.clip(out, 0, 255).astype(np.uint8), bg
for dens, px in (("mdpi", 108), ("hdpi", 162), ("xhdpi", 216), ("xxhdpi", 324), ("xxxhdpi", 432)):
    fg, bg = make(px)
    cv2.imwrite(f"{RES}/mipmap-{dens}/ic_launcher_foreground.png", fg)
    cv2.imwrite(f"{RES}/mipmap-{dens}/ic_launcher_background.png", bg)
# preview: as launchers show it, a circle and a rounded square, at two sizes
fg, bg = make(432)
comp = bg.astype(np.float32); a = fg[..., 3:4] / 255; comp = comp * (1 - a) + fg[..., :3] * a
pv = np.full((480, 1100, 3), 240, np.uint8)
m = np.zeros((432, 432), np.uint8); cv2.circle(m, (216, 216), 216 * 72 // 108 * 108 // 72 - 0, 255, -1)
vis = comp[72:360, 72:360].astype(np.uint8)          # the 72 dp a launcher shows
circ = np.zeros((288, 288), np.uint8); cv2.circle(circ, (144, 144), 144, 255, -1, cv2.LINE_AA)
sq = np.zeros((288, 288), np.uint8); cv2.rectangle(sq, (0, 0), (287, 287), 255, -1)
sq = cv2.GaussianBlur(cv2.erode(sq, np.ones((60, 60))), (0, 0), 1); sq = cv2.dilate(sq, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (120, 120)))
for i, mk in enumerate((circ, sq)):
    x = 40 + i * 330
    roi = pv[90:378, x:x + 288].astype(np.float32); al = mk[..., None] / 255
    pv[90:378, x:x + 288] = (roi * (1 - al) + vis * al).astype(np.uint8)
small = cv2.resize(vis, (144, 144), interpolation=cv2.INTER_AREA); sc = cv2.resize(circ, (144, 144))
roi = pv[160:304, 760:904].astype(np.float32); al = sc[..., None] / 255
pv[160:304, 760:904] = (roi * (1 - al) + small * al).astype(np.uint8)
tiny = cv2.resize(vis, (72, 72), interpolation=cv2.INTER_AREA); tc = cv2.resize(circ, (72, 72))
roi = pv[196:268, 960:1032].astype(np.float32); al = tc[..., None] / 255
pv[196:268, 960:1032] = (roi * (1 - al) + tiny * al).astype(np.uint8)
cv2.imwrite("icon-preview.png", pv)
print("ok")
