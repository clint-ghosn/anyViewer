"""Mr. Eye: a painted, grotesque-realistic eye behind a brass monocle, as separate layers for animation.

Layers (all in a 1024 px square space):
  base.png   skin, sclera, veins, caruncle, lower lashes  (static)
  iris.png   iris + pupil + cornea glints                 (moves; clipped to the opening)
  upper.png  upper lid margin, lashes and lid shadow       (moves down per column when blinking)
  lid.png    closed-lid skin, stretched between the lid line and the moving margin
  front.png  brass monocle rim, rays and glass sheen       (static, drawn last)
  geom.json  opening curves, iris centre/radius, pupil radius
Run: python3 paint.py OUTDIR
"""
import json, math, sys
import numpy as np, cv2, cairo

S = 1024; C = S / 2
OUT = sys.argv[1] if len(sys.argv) > 1 else "."
rng = np.random.default_rng(42)
yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)


def noise(scale, octaves=4, seed=0, aniso=(1, 1)):
    g = np.random.default_rng(seed); out = np.zeros((S, S), np.float32); amp = 1; tot = 0
    for o in range(octaves):
        n = max(2, int(S / scale * 2 ** o))
        a = g.standard_normal((max(2, int(n / aniso[0])), max(2, int(n / aniso[1])))).astype(np.float32)
        out += amp * cv2.resize(a, (S, S), interpolation=cv2.INTER_CUBIC); tot += amp; amp *= 0.5
    return out / tot


def bez(p0, p1, p2, p3, n=400):
    t = np.linspace(0, 1, n)[:, None]
    return ((1 - t) ** 3 * p0 + 3 * (1 - t) ** 2 * t * p1 + 3 * (1 - t) * t * t * p2 + t ** 3 * p3)


# ---------- geometry ----------
L = np.array([C - 262, C + 16]); R = np.array([C + 258, C - 8])
UPc = (L, np.array([C - 150, C - 205]), np.array([C + 140, C - 215]), R)
LOc = (L, np.array([C - 150, C + 175]), np.array([C + 160, C + 160]), R)
up = bez(*UPc); lo = bez(*LOc)
xs = np.arange(S, dtype=np.float32)
upi = np.interp(xs, up[:, 0], up[:, 1], left=np.nan, right=np.nan)
loi = np.interp(xs, lo[:, 0], lo[:, 1], left=np.nan, right=np.nan)
x0, x1 = int(L[0]), int(R[0])
opening = np.zeros((S, S), np.uint8)
poly = np.concatenate([up, lo[::-1]]).astype(np.int32)
cv2.fillPoly(opening, [poly], 1, lineType=cv2.LINE_AA)
dOut = cv2.distanceTransform(1 - opening, cv2.DIST_L2, 5)
dIn = cv2.distanceTransform(opening, cv2.DIST_L2, 5)
# curves extended past the corners (flat) for the skin features
def ext(a):
    b = a.copy(); b[:x0] = a[x0]; b[x1 + 1:] = a[x1]; return b
yT = ext(np.nan_to_num(upi, nan=np.nanmean(upi)))[None, :].repeat(S, 0)
yB = ext(np.nan_to_num(loi, nan=np.nanmean(loi)))[None, :].repeat(S, 0)
u = np.clip((xx - C) / 300, -1.3, 1.3)
env = np.clip(1 - u ** 2, 0, 1) * np.clip(1 - (np.abs(xx - C) - 215) / 70, 0, 1)
ICX, ICY, IR = C - 6, C - 6, 122
DISC = 341
disc = ((xx - C) ** 2 + (yy - C) ** 2 < DISC ** 2).astype(np.float32)
g = lambda v, s: np.exp(-(v / s) ** 2)

# ---------- skin height ----------
H = np.zeros((S, S), np.float32)
span = 72 + 30 * env                                  # lid height above the lash line
a = (yT - yy)                                         # px above the upper lid line
H += 30 * np.clip(np.sin(np.pi * np.clip(a / span, 0, 1)), 0, 1) * (a > 0) * env
H += -20 * g(a - span, 8) * env          # crease
H += 16 * g(a - span - 16, 14) * env     # hooded fold hanging over it
H += 34 * g(a - span - 150, 70) * (0.5 + 0.5 * env)    # brow ridge
b = yy - yB                                           # px below the lower lid line
H += 26 * g(b - 46, 28) * env            # bag
H += -14 * g(b - 92, 11) * env           # tear trough
for off, amp in ((24, 2.5), (40, 2), (120, 3.5)):
    H += -amp * g(b - off - 6 * noise(200, 2, int(off)), 2.6) * env * (b > 0)
H += 11 * g(dOut - 7, 6)                              # lid margins
# crow's feet from the outer corner
ang = np.arctan2(yy - R[1], xx - R[0]); rr = np.hypot(xx - R[0], yy - R[1])
for i, th in enumerate(np.radians([-38, -22, -8, 6, 19, 33, 47])):
    d = np.abs(np.sin(ang - th)) * rr
    wob = 4 * noise(120, 2, 100 + i)
    H += -8 * g(d + wob, 2.8) * (rr > 30) * (rr < 170) * np.cos(np.clip(ang - th, -1.5, 1.5)) ** 8 * np.clip((170 - rr) / 80, 0, 1)
# inner-corner fold
rl = np.hypot(xx - L[0], yy - L[1])
H += -6 * g(rl - 30, 5) * (xx < L[0] + 10)
H += -0.00028 * ((xx - C) ** 2 + (yy - C) ** 2)           # the face curves away from us
H += 0.35 * noise(5, 2, 7) + 0.45 * noise(16, 3, 8, aniso=(1, 3))   # pores and micro-wrinkles
H *= (opening == 0)

# ---------- skin colour ----------
def shade(H, k=1.0):
    gy, gx = np.gradient(cv2.GaussianBlur(H, (0, 0), 1.4))
    n = np.dstack([-gx * k, -gy * k, np.ones_like(H)]); n /= np.linalg.norm(n, axis=2, keepdims=True)
    Ld = np.array([-0.45, -0.62, 0.64]); Ld /= np.linalg.norm(Ld)
    diff = np.clip((n * Ld).sum(2), 0, 1)
    hv = Ld + np.array([0, 0, 1.0]); hv /= np.linalg.norm(hv)
    spec = np.clip((n * hv).sum(2), 0, 1) ** 24
    return diff, spec
diff, spec = shade(H)
alb = np.dstack([np.full((S, S), 238.), np.full((S, S), 194.), np.full((S, S), 170.)]).astype(np.float32)
blot = noise(90, 4, 11)
alb += blot[..., None] * np.array([10, 9, 8])
red = np.clip(1 - dOut / 38, 0, 1) ** 1.3 + 0.5 * g(b - 30, 40) * (b > 0) * env
alb = alb * (1 - 0.45 * red[..., None]) + np.array([214, 112, 104]) * 0.45 * red[..., None]
crease = g(a - span, 14) * env
alb = alb * (1 - 0.35 * crease[..., None]) + np.array([170, 110, 92]) * 0.35 * crease[..., None]
bagc = g(b - 70, 45) * env * (b > 0)
alb = alb * (1 - 0.25 * bagc[..., None]) + np.array([160, 118, 130]) * 0.25 * bagc[..., None]
for (sx, sy, rx, ry) in ((C + 190, C - 230, 16, 11), (C + 230, C - 180, 9, 7), (C - 230, C + 200, 12, 9), (C + 120, C + 250, 7, 6)):
    m = g(np.hypot((xx - sx) / rx, (yy - sy) / ry), 1.0)
    alb = alb * (1 - 0.5 * m[..., None]) + np.array([150, 100, 62]) * 0.5 * m[..., None]
# periorbital colour, lid-rim redness, capillaries, freckles
peri = np.clip(1 - dOut / 70, 0, 1) * (1 - opening)
alb = alb * (1 - 0.28 * peri[..., None]) + np.array([150, 96, 98]) * 0.28 * peri[..., None]
rim = g(dOut - 4, 5) * (1 - opening)
alb = alb * (1 - 0.55 * rim[..., None]) + np.array([200, 70, 70]) * 0.55 * rim[..., None]
cap = np.clip(np.abs(noise(30, 3, 61, aniso=(1, 4))) < 0.025, 0, 1).astype(np.float32) * np.clip(1 - dOut / 120, 0, 1) * (1 - opening)
cap = cv2.GaussianBlur(cap, (0, 0), 0.7)
alb = alb * (1 - 0.35 * cap[..., None]) + np.array([170, 60, 80]) * 0.35 * cap[..., None]
blot2 = noise(25, 3, 62)
alb += blot2[..., None] * np.array([12, 8, 8])
frk = (noise(4, 1, 63) > 2.3).astype(np.float32); frk = cv2.GaussianBlur(frk, (0, 0), 1.2) * 2
alb = alb * (1 - 0.3 * np.clip(frk, 0, 1)[..., None]) + np.array([160, 100, 70]) * 0.3 * np.clip(frk, 0, 1)[..., None]
amb = np.array([0.5, 0.33, 0.31]); lc = np.array([0.95, 0.93, 0.88])
oil = 0.06 + 0.16 * np.clip(a / span, 0, 1) * (a > 0) + 0.1 * g(b - 46, 28)
skin = alb * (amb + diff[..., None] * lc) + (spec * oil)[..., None] * 255
skin = np.clip(skin, 0, 255)

# ---------- sclera ----------
rb = np.hypot(xx - ICX, yy - ICY); RB = 360
z = np.sqrt(np.clip(RB ** 2 - rb ** 2, 0, None))
nb = np.dstack([(xx - ICX) / RB, (yy - ICY) / RB, z / RB])
Ld = np.array([-0.45, -0.62, 0.64]); Ld /= np.linalg.norm(Ld)
sd = np.clip((nb * Ld).sum(2), 0, 1)
scl = np.dstack([np.full((S, S), 242.), np.full((S, S), 228.), np.full((S, S), 200.)])
pink = np.clip(np.abs(xx - ICX) / 270, 0, 1) ** 2.2
scl = scl * (1 - 0.35 * pink[..., None]) + np.array([226, 160, 150]) * 0.35 * pink[..., None]
scl *= (0.55 + 0.5 * sd)[..., None]
scl *= (1 - 0.35 * g(dIn, 10))[..., None] * (1 - 0.12 * noise(40, 3, 21)[..., None] * 0.5)
# veins
vein = np.zeros((S, S), np.float32)
def walk(x, y, a0, n, w, depth=0):
    pts = [(x, y)]; a = a0
    for i in range(n):
        a += rng.normal(0, 0.28); x += 4 * math.cos(a); y += 4 * math.sin(a); pts.append((x, y))
        if depth < 3 and rng.random() < 0.05: walk(x, y, a + rng.choice([-0.9, 0.9]), int(n * 0.5), w * 0.6, depth + 1)
    p = np.array(pts, np.float32)
    for i in range(len(p) - 1):
        ww = max(0.6, w * (1 - i / len(p)))
        cv2.line(vein, tuple((p[i] * 4).astype(int)), tuple((p[i + 1] * 4).astype(int)), 1.0, max(1, int(ww)), cv2.LINE_AA, shift=2)
for i in range(14):
    walk(L[0] + 8, L[1] + rng.uniform(-30, 25), rng.uniform(-0.6, 0.6), int(rng.uniform(30, 55)), rng.uniform(1.5, 3.6))
    walk(R[0] - 8, R[1] + rng.uniform(-30, 25), math.pi + rng.uniform(-0.6, 0.6), int(rng.uniform(30, 55)), rng.uniform(1.5, 3.6))
for i in range(10):
    t = rng.uniform(0.15, 0.85); px = L[0] + (R[0] - L[0]) * t
    walk(px, np.interp(px, lo[:, 0], lo[:, 1]) - 3, -math.pi / 2 + rng.normal(0, 0.4), int(rng.uniform(12, 26)), rng.uniform(1.0, 2.4))
vein = vein * opening
halo = cv2.GaussianBlur(vein, (0, 0), 3.5)
vcol = np.array([168, 26, 32])
scl = scl * (1 - 0.35 * np.clip(halo * 1.6, 0, 1)[..., None]) + np.array([220, 120, 115]) * 0.35 * np.clip(halo * 1.6, 0, 1)[..., None]
vb = cv2.GaussianBlur(vein, (0, 0), 0.6)
scl = scl * (1 - 0.85 * vb[..., None]) + vcol * 0.85 * vb[..., None]
# caruncle
cx_, cy_ = L[0] + 30, L[1] - 2
cm = g(np.hypot((xx - cx_) / 30, (yy - cy_) / 20), 1.0) * opening
Hc = 14 * cm + 2 * noise(5, 2, 33) * cm
dc, sc_ = shade(Hc, 2.5)
car = np.array([214, 112, 112]) * (0.45 + 0.6 * dc[..., None]) + (sc_ * 255 * 0.9)[..., None]
scl = scl * (1 - cm[..., None]) + car * cm[..., None]
# tear line along the lower lid
loy = np.interp(xx, lo[:, 0], lo[:, 1])
tear = g(loy - yy - 4, 1.6) * opening
scl = scl * (1 - 0.6 * tear[..., None]) + 255 * 0.6 * tear[..., None]
wg = g(np.hypot((xx - (ICX - 170)) / 26, (yy - (ICY - 40)) / 16), 1.0) * opening
scl = scl + (wg * 0.55)[..., None] * (255 - scl)
wl = g(dIn - 3, 3.2) * (yy > np.interp(xx, lo[:, 0], lo[:, 1]) - 14) * opening
scl = scl * (1 - 0.7 * wl[..., None]) + np.array([224, 128, 124]) * 0.7 * wl[..., None]
scl = np.clip(scl, 0, 255)

sk8 = np.clip(skin, 0, 255).astype(np.uint8)
paint_ = cv2.xphoto.oilPainting(sk8[..., ::-1].copy(), 3, 1)[..., ::-1].astype(np.float32)
skin = skin * 0.65 + paint_ * 0.35
opm = cv2.GaussianBlur(opening.astype(np.float32), (0, 0), 0.7)[..., None]
base = skin * (1 - opm) + scl * opm

# ---------- cairo helpers for hair ----------
def hair_layer(draws):
    surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, S, S); cx = cairo.Context(surf)
    for f in draws: f(cx)
    a = np.ndarray((S, S, 4), np.uint8, surf.get_data()).copy().astype(np.float32) / 255
    return a  # BGRA premultiplied
def taper(cx, p0, p1, p2, p3, w0, col, alpha=1.0):
    n = 18; pts = bez(np.array(p0), np.array(p1), np.array(p2), np.array(p3), n)
    left = []; right = []
    for i in range(n):
        q = pts[min(i + 1, n - 1)] - pts[max(i - 1, 0)]; q = q / (np.linalg.norm(q) + 1e-6)
        nrm = np.array([-q[1], q[0]]); w = w0 * (1 - i / (n - 1)) ** 0.9 + 0.25
        left.append(pts[i] + nrm * w / 2); right.append(pts[i] - nrm * w / 2)
    cx.move_to(*left[0])
    for p in left[1:]: cx.line_to(*p)
    for p in reversed(right): cx.line_to(*p)
    cx.close_path(); cx.set_source_rgba(*col, alpha); cx.fill()

def lashes_upper(cx):
    cx.set_line_cap(cairo.LINE_CAP_ROUND); cx.set_source_rgba(0.1, 0.06, 0.05, 0.9); cx.set_line_width(5)
    pts = up[8:-8]; cx.move_to(*(pts[0] + [0, -3]))
    for p in pts[1:]: cx.line_to(*(p + [0, -3]))
    cx.stroke()
    n = 78
    for i in range(n):
        t = (i + rng.uniform(-.4, .4)) / n
        if t < 0.04 or t > 0.98: continue
        p = up[int(t * (len(up) - 1))]; p = p + np.array([0, -5])
        uu = (t - 0.5) * 2
        base_a = -math.pi / 2 + uu * 1.25 + rng.normal(0, 0.18)
        ln = (46 + 44 * (1 - uu ** 2)) * rng.uniform(0.75, 1.15)
        curl = (0.6 + 0.4 * rng.random()) * (1 if uu > 0 else -1) * 0.5
        e = p + ln * np.array([math.cos(base_a + curl), math.sin(base_a + curl)])
        c1 = p + ln * 0.25 * np.array([math.cos(base_a - curl * 0.8), math.sin(base_a - curl * 0.8)]) + np.array([0, 6])
        c2 = p + ln * 0.7 * np.array([math.cos(base_a), math.sin(base_a)])
        grey = rng.random() < 0.05
        col = (0.55, 0.52, 0.5) if grey else (0.1, 0.07, 0.05)
        taper(cx, p, c1, c2, e, rng.uniform(3.2, 4.6), col)
        if not grey: taper(cx, p, c1, c2, e, 1.0, (0.32, 0.24, 0.18), 0.35)
    for i in range(5):                                       # strays that cross the others
        t = rng.uniform(0.2, 0.8); p = up[int(t * (len(up) - 1))] + np.array([0, -4])
        a0 = -math.pi / 2 + rng.normal(0, 0.9); ln = rng.uniform(50, 90)
        e = p + ln * np.array([math.cos(a0), math.sin(a0)])
        taper(cx, p, p + (e - p) * 0.3 + rng.normal(0, 12, 2), p + (e - p) * 0.7 + rng.normal(0, 12, 2), e, 3.4, (0.15, 0.1, 0.08))
def lashes_lower(cx):
    for i in range(30):
        t = rng.uniform(0.12, 0.95); p = lo[int(t * (len(lo) - 1))] + np.array([0, 6])
        uu = (t - 0.5) * 2; a0 = math.pi / 2 - uu * 0.9 + rng.normal(0, 0.2); ln = rng.uniform(14, 30)
        e = p + ln * np.array([math.cos(a0), math.sin(a0)])
        taper(cx, p, p + (e - p) * .3, p + (e - p) * .7 + np.array([uu * 5, 0]), e, 2.4, (0.16, 0.11, 0.09), 0.9)
def eyebrow(cx):
    for i in range(260):
        t = rng.uniform(0, 1); px = C - 290 + 560 * t; py = C - 262 - 34 * math.sin(math.pi * t) + 30 * t + rng.normal(0, 8)
        a0 = -0.35 + 0.7 * t + rng.normal(0, 0.35) - math.pi * 0.06; ln = rng.uniform(40, 95)
        e = (px + ln * math.cos(a0), py + ln * math.sin(a0) - 10)
        grey = rng.random() < 0.55
        col = (0.82, 0.8, 0.76) if grey else (0.3, 0.24, 0.2)
        taper(cx, (px, py), (px + 0.3 * (e[0] - px), py + 0.3 * (e[1] - py) - 8), (px + 0.7 * (e[0] - px), py + 0.7 * (e[1] - py) - 6), e, rng.uniform(2.4, 4.2), col, 0.95)

def over(img, hl):  # premultiplied BGRA over RGB float
    a = hl[..., 3:4]; rgb = hl[..., [2, 1, 0]] * 255
    return img * (1 - a) + rgb

low = hair_layer([lashes_lower])
base = over(base, low)
brow = hair_layer([eyebrow])
base = over(base, brow)
base = base * disc[..., None]
base_a = (disc * 255).astype(np.uint8)

# ---------- upper layer: margin strip + lashes + lid shadow ----------
upl = hair_layer([lashes_upper])
strip = np.clip(1 - np.abs((yT - yy) - 7) / 9, 0, 1) * (xx > x0 - 4) * (xx < x1 + 4) * ((yT - yy) > -2)
upper = np.zeros((S, S, 4), np.float32)
upper[..., :3] = base * strip[..., None]; upper[..., 3] = strip
# shadow cast on the eyeball by the lid (inside the opening, below the lid line)
sh = np.clip(np.exp(-np.clip(yy - yT, 0, None) / 26) * ((yy - yT) >= 0), 0, 1) * 0.74 * (xx > x0) * (xx < x1)
upper[..., :3] = upper[..., :3] * (1 - sh[..., None] * (1 - strip[..., None])) + np.array([40, 18, 14]) * (sh * (1 - strip))[..., None]
upper[..., 3] = np.clip(upper[..., 3] + sh * (1 - strip), 0, 1)
ua = upl[..., 3:4]
upper[..., :3] = upper[..., :3] * (1 - ua) + upl[..., [2, 1, 0]] * 255
upper[..., 3] = np.clip(upper[..., 3] * (1 - upl[..., 3]) + upl[..., 3], 0, 1)
upper *= disc[..., None]

# ---------- closed-lid skin (stretched in the app) ----------
LH = 320
ly, lx = np.mgrid[0:LH, 0:S].astype(np.float32)
lH = 40 * np.sin(np.pi * ly / LH) ** 0.8
lH += -2.2 * np.sin(ly / 7 + 3 * cv2.resize(rng.standard_normal((6, 30)).astype(np.float32), (S, LH))) * 0.6
lH += 0.35 * cv2.resize(rng.standard_normal((LH // 3, S // 3)).astype(np.float32), (S, LH))
gy_, gx_ = np.gradient(lH)
n = np.dstack([-gx_ * 1.4, -gy_ * 1.4, np.ones_like(lH)]); n /= np.linalg.norm(n, axis=2, keepdims=True)
ld = np.clip((n * Ld).sum(2), 0, 1); hv = Ld + np.array([0, 0, 1.]); hv /= np.linalg.norm(hv)
ls = np.clip((n * hv).sum(2), 0, 1) ** 40
lalb = np.array([226., 158., 136.]) * (1 - 0.3 * (ly / LH))[..., None] + np.array([214, 112, 104]) * 0.3 * (ly / LH)[..., None]
lid = np.clip(lalb * (amb + ld[..., None] * lc) + (ls * 0.45 * 255)[..., None], 0, 255)

# ---------- iris (painted at IRS times the size, drawn scaled) ----------
import os
IRI = IR * int(os.environ.get("IRS", "1"))
IS = 2 * (IRI + 8); ic = IS / 2
iy, ix = np.mgrid[0:IS, 0:IS].astype(np.float32)
r = np.hypot(ix - ic, iy - ic) / IRI; th = np.arctan2(iy - ic, ix - ic)
NA, NR = 2048, 256
def polar_noise(fa, fr, seed):
    a = np.random.default_rng(seed).standard_normal((fr, fa)).astype(np.float32)
    a = np.concatenate([a, a[:, :1]], 1)
    big = cv2.resize(a, (NA + 1, NR), interpolation=cv2.INTER_CUBIC)[:, :NA]
    mx = ((th + np.pi) / (2 * np.pi) * NA).astype(np.float32); my = np.clip(r * NR / 1.1, 0, NR - 1).astype(np.float32)
    return cv2.remap(big, mx, my, cv2.INTER_LINEAR, borderMode=cv2.BORDER_WRAP)
fib = 0.6 * polar_noise(420, 6, 1) + 0.4 * polar_noise(900, 10, 2)
crypt = np.clip(polar_noise(140, 14, 3) - 1.1, 0, None)
coll = 0.5 + 0.05 * polar_noise(60, 2, 4)
spokes = np.abs(((th + np.pi / 2) % (np.pi / 3)) - np.pi / 6)          # 0 on a spoke
sw = 0.30 * np.clip(1 - (r - 0.28) / 0.62, 0, 1) ** 1.2 + 0.01
star = np.clip((sw - spokes + 0.02 * fib) / 0.07, 0, 1) * (r < 0.92)
star = np.maximum(star, (r < coll).astype(np.float32))
star *= np.clip(1 + 0.35 * fib, 0.4, 1.4)
blue = np.array([46, 78, 118]) + np.clip(fib, -1.5, 2)[..., None] * np.array([34, 42, 46])
blue = blue + np.clip(fib - 0.6, 0, None)[..., None] * np.array([90, 90, 80])
amber = np.array([200, 138, 48]) + np.clip(fib, -1, 2)[..., None] * np.array([30, 22, 6])
col = blue * (1 - star[..., None]) + amber * star[..., None]
col *= (1 - 0.55 * crypt)[..., None]
col *= (1 - 0.5 * g(r - coll, 0.025))[..., None] * 0 + 1
col = col * (1 + 0.25 * g(r - coll, 0.02))[..., None]                # raised collarette catches light
limb = np.clip((r - 0.8) / 0.2, 0, 1) ** 1.5
col = col * (1 - 0.8 * limb[..., None]) + np.array([12, 20, 40]) * 0.8 * limb[..., None]
PR = 0.29
ruff = g(r - PR - 0.02, 0.018) * np.clip(0.6 + 0.6 * polar_noise(200, 3, 5), 0, 1)
col = col * (1 - 0.7 * ruff[..., None]) + np.array([90, 50, 20]) * 0.7 * ruff[..., None]
pup = np.clip((PR - r) / 0.015 + 0.5, 0, 1)
col = col * (1 - pup[..., None]) + np.array([6, 5, 8]) * pup[..., None]
# lit from the upper left, and the cornea's gloss
col *= (0.82 + 0.3 * np.clip(-((ix - ic) * 0.45 + (iy - ic) * 0.62) / IRI, -1, 1) * 0.5 + 0.12)[..., None]
def soft_rect(cx0, cy0, w, h, rad, blur):
    m = np.zeros((IS, IS), np.float32)
    cv2.rectangle(m, (int(ic + cx0 * IRI - w * IRI / 2), int(ic + cy0 * IRI - h * IRI / 2)), (int(ic + cx0 * IRI + w * IRI / 2), int(ic + cy0 * IRI + h * IRI / 2)), 1, -1)
    return cv2.GaussianBlur(m, (0, 0), blur)
win = soft_rect(-0.36, -0.42, 0.34, 0.26, 0, 3.0)
bar = soft_rect(-0.36, -0.42, 0.03, 0.30, 0, 0.8) + soft_rect(-0.36, -0.42, 0.38, 0.03, 0, 0.8)
win = np.clip(win - 0.8 * bar, 0, 1)
dot = g(np.hypot(ix - (ic + 0.42 * IRI), iy - (ic + 0.36 * IRI)) / IRI, 0.045)
sheen = np.clip(1 - np.hypot(ix - (ic - 0.3 * IRI), iy - (ic - 0.35 * IRI)) / (1.3 * IRI), 0, 1) ** 2 * 0.18
col = col + (win * 0.92 + dot * 0.85 + sheen)[..., None] * (255 - col)
alpha = np.clip((1.0 - r) * IRI / 1.5 + 0.5, 0, 1)
iris = np.dstack([col[..., 2], col[..., 1], col[..., 0], alpha * 255])

# ---------- front: brass monocle rim, rays, glass sheen ----------
surf = cairo.ImageSurface(cairo.FORMAT_ARGB32, S, S); cx = cairo.Context(surf)
for i in range(180):
    a0 = i * 2 * math.pi / 180; r0, r1 = 372, 470 + (18 if i % 2 else 0)
    cx.set_source_rgba(0.72, 0.53, 0.18, 0.55 if i % 2 else 0.8); cx.set_line_width(1.6 if i % 2 else 2.4)
    cx.move_to(C + r0 * math.cos(a0), C + r0 * math.sin(a0)); cx.line_to(C + r1 * math.cos(a0), C + r1 * math.sin(a0)); cx.stroke()
rg = cairo.LinearGradient(C - 360, C - 360, C + 360, C + 360)
for t_, c_ in ((0, (0.98, 0.86, 0.5)), (0.35, (0.78, 0.56, 0.2)), (0.6, (0.45, 0.3, 0.1)), (1, (0.85, 0.65, 0.28))): rg.add_color_stop_rgb(t_, *c_)
cx.set_source(rg); cx.set_line_width(30); cx.arc(C, C, 356, 0, 2 * math.pi); cx.stroke()
for rr_, w_, al in ((341, 3, 0.9), (371, 3, 0.9)):
    cx.set_source_rgba(0.17, 0.11, 0.06, al); cx.set_line_width(w_); cx.arc(C, C, rr_, 0, 2 * math.pi); cx.stroke()
cx.set_source_rgba(1, 0.95, 0.75, 0.55); cx.set_line_width(2.5); cx.arc(C, C, 366, math.radians(200), math.radians(290)); cx.stroke()
for i in range(24):
    a0 = i * 2 * math.pi / 24; px, py = C + 356 * math.cos(a0), C + 356 * math.sin(a0)
    rad = cairo.RadialGradient(px - 2, py - 2, 0.5, px, py, 6)
    rad.add_color_stop_rgb(0, 1, 0.93, 0.7); rad.add_color_stop_rgb(1, 0.4, 0.27, 0.08)
    cx.set_source(rad); cx.arc(px, py, 5, 0, 2 * math.pi); cx.fill()
# glass: a faint diagonal sheen across the lens
cx.save(); cx.arc(C, C, 341, 0, 2 * math.pi); cx.clip()
gl = cairo.LinearGradient(C - 300, C - 300, C + 100, C + 100)
gl.add_color_stop_rgba(0, 1, 1, 1, 0.0); gl.add_color_stop_rgba(0.42, 1, 1, 1, 0.0); gl.add_color_stop_rgba(0.5, 1, 1, 1, 0.10); gl.add_color_stop_rgba(0.58, 1, 1, 1, 0.0)
cx.set_source(gl); cx.paint()
cx.restore()
front = np.ndarray((S, S, 4), np.uint8, surf.get_data()).copy()

# ---------- write ----------
def unpremul(bgra):
    a = bgra[..., 3:4].astype(np.float32) / 255
    out = bgra.astype(np.float32); out[..., :3] = np.where(a > 0, out[..., :3] / np.maximum(a, 1e-6), 0)
    return np.clip(out, 0, 255).astype(np.uint8)
bgr = lambda rgb: np.clip(rgb[..., ::-1], 0, 255).astype(np.uint8)
cv2.imwrite(f"{OUT}/base.png", np.dstack([bgr(base), base_a]))
cv2.imwrite(f"{OUT}/upper.png", np.dstack([bgr(upper[..., :3]), (upper[..., 3] * 255).astype(np.uint8)]))
cv2.imwrite(f"{OUT}/lid.png", bgr(lid))
cv2.imwrite(f"{OUT}/iris.png", np.clip(iris, 0, 255).astype(np.uint8))
cv2.imwrite(f"{OUT}/front.png", unpremul(front))
step = 4
geom = {"W": S, "top": [[float(x), float(y)] for x, y in up[::step]], "bot": [[float(x), float(y)] for x, y in lo[::step]],
        "iris": {"cx": float(ICX), "cy": float(ICY), "R": IR, "S": (IR + 8)}, "pupil": PR * IR, "lidH": LH}
json.dump(geom, open(f"{OUT}/geom.json", "w"))
# preview composite
comp = np.dstack([bgr(base), base_a]).astype(np.float32)
def put(dst, src, x, y):
    h, w = src.shape[:2]; a = src[..., 3:4].astype(np.float32) / 255
    dst[y:y + h, x:x + w, :3] = dst[y:y + h, x:x + w, :3] * (1 - a) + src[..., :3] * a
    dst[y:y + h, x:x + w, 3:] = np.maximum(dst[y:y + h, x:x + w, 3:], a * 255)
ir_img = cv2.resize(np.clip(iris, 0, 255).astype(np.uint8), (2 * (IR + 8), 2 * (IR + 8)), interpolation=cv2.INTER_AREA)
put_x = int(ICX - (IR + 8)); put_y = int(ICY - (IR + 8))
tmp = comp.copy(); put(tmp, ir_img, put_x, put_y)
comp = comp * (1 - opm) + tmp * opm
up_img = np.dstack([bgr(upper[..., :3]), (upper[..., 3] * 255).astype(np.uint8)])
put(comp, up_img, 0, 0); put(comp, unpremul(front), 0, 0)
bg = np.full((S, S, 3), (13, 21, 29), np.float32)
a = comp[..., 3:4] / 255; prev = bg * (1 - a) + comp[..., :3] * a
cv2.imwrite(f"{OUT}/preview.png", prev.astype(np.uint8))
print("done")
