"""Invented sample files for the store screenshots. Run: python3 make_samples.py"""
import math, zipfile, io
import numpy as np, cv2
from reportlab.lib.pagesizes import A5
from reportlab.pdfgen import canvas
from docx import Document
from docx.shared import Pt
from openpyxl import Workbook
from openpyxl.styles import Font, PatternFill
O = "samples/"
def scene(seed, top, bot, sun):
    r = np.random.default_rng(seed); W, H = 1600, 1200
    y = np.linspace(0, 1, H)[:, None, None]
    im = (np.array(top)[None, None] * (1 - y) + np.array(bot)[None, None] * y) * np.ones((H, W, 1)); im = im.astype(np.uint8).copy()
    ov = im.copy(); cv2.circle(ov, sun, 95, (225, 245, 255), -1, cv2.LINE_AA); im = cv2.addWeighted(im, .15, ov, .85, 0)
    x = np.arange(W)
    for k in range(5):
        h = 520 + k * 130 + sum(a * np.sin(x / l + r.uniform(0, 6)) for a, l in ((70 - k * 8, 210), (32, 90), (10, 31), (4, 11)))
        f = (k + 1) / 5; c = tuple(int(v) for v in np.array(bot) * (1 - f) * .8 + np.array([48, 40, 26]) * f)
        cv2.fillPoly(im, [np.concatenate([np.stack([x, h], 1), [[W, H], [0, H]]]).astype(np.int32)], c, cv2.LINE_AA)
    return cv2.imencode(".jpg", im, [cv2.IMWRITE_JPEG_QUALITY, 90])[1].tobytes()
pics = {"Dawn ridge.jpg": scene(1, (150, 120, 90), (120, 170, 245), (1050, 380)), "Harbour hills.jpg": scene(2, (170, 130, 60), (200, 210, 190), (420, 300)),
        "Last light.jpg": scene(3, (90, 40, 60), (70, 120, 235), (800, 470)), "Morning fog.jpg": scene(4, (200, 190, 175), (225, 225, 215), (1200, 260))}
open(O + "Dawn ridge.jpg", "wb").write(pics["Dawn ridge.jpg"])
with zipfile.ZipFile(O + "Hiking photos.zip", "w") as z:
    for n, b in pics.items(): z.writestr("Ridge walk/" + n, b)
    z.writestr("Route notes.txt", "Start at the lower gate. Water at the hut.\n")
w, h = A5; c = canvas.Canvas(O + "Field guide to clouds.pdf", pagesize=A5); c.setTitle("Field guide to clouds")
P = [("Field guide to clouds", ["How to read the sky from the ground up.", "", "Clouds are named for how they look and how high", "they sit. Learn ten and you can guess most", "afternoons before lunch."]),
     ("Low clouds", ["Cumulus: flat base, cauliflower top. Fair weather", "while they stay small.", "Stratus: a grey sheet. Drizzle at most.", "Stratocumulus: lumpy rolls with blue between."]),
     ("High clouds", ["Cirrus: thin white hooks of ice. Weather may", "change within a day.", "Cirrostratus: a veil that rings the sun.", "Cirrocumulus: fine ripples, soon gone."])]
for i, (t, ls) in enumerate(P):
    c.setFillColorRGB(.17, .1, .05); c.setFont("Times-Bold", 24); c.drawString(36, h - 62, t)
    c.setStrokeColorRGB(.72, .53, .18); c.setLineWidth(1.5); c.line(36, h - 74, w - 36, h - 74)
    c.setFillColorRGB(.62, .78, .89); c.roundRect(36, h - 290, w - 72, 196, 8, stroke=0, fill=1); c.setFillColorRGB(1, 1, 1)
    r = np.random.default_rng(i + 5)
    for q in range(3):
        cx, cy = 100 + q * 105, h - 190 + r.uniform(-30, 30)
        if i == 2:
            c.setStrokeColorRGB(1, 1, 1); c.setLineWidth(4)
            for s in range(4): c.bezier(cx - 40, cy + s * 11, cx - 10, cy + 16 + s * 11, cx + 15, cy - 6 + s * 11, cx + 45, cy + 12 + s * 11)
        else:
            for dx, dy, rad in ((-26, 0, 17), (-6, 12, 24), (18, 4, 19), (34, -3, 13)): c.circle(cx + dx, cy + dy, rad, stroke=0, fill=1)
            c.rect(cx - 40, cy - 17, 84, 18, stroke=0, fill=1)
    c.setFillColorRGB(.2, .15, .1); c.setFont("Times-Roman", 13.5)
    for j, l in enumerate(ls): c.drawString(36, h - 322 - j * 20, l)
    c.setFont("Times-Italic", 11); c.drawCentredString(w / 2, 28, str(i + 1)); c.showPage()
c.save()
d = Document(); d.add_heading("Lemon and thyme shortbread", 0)
d.add_paragraph("Makes 16 pieces. Keeps a week in a tin, if hidden."); d.add_heading("Ingredients", 1)
for s in ("200 g plain flour", "130 g cold butter, cubed", "65 g caster sugar", "Zest of 2 lemons", "1 tbsp thyme leaves", "A pinch of salt"): d.add_paragraph(s, style="List Bullet")
d.add_heading("Method", 1)
for s in ("Heat the oven to 160 °C.", "Rub the butter into the flour and salt until it looks like sand.", "Stir in the sugar, zest and thyme. Press into a 20 cm tin.", "Prick all over with a fork. Bake for 35 minutes, until pale gold.", "Cut while warm. Cool in the tin."): d.add_paragraph(s, style="List Number")
d.save(O + "Shortbread recipe.docx")
wb = Workbook(); s = wb.active; s.title = "Budget"; s.append(["Item", "Planned", "Spent", "Left"])
for row in (("Train tickets", 180, 172), ("Hut, 3 nights", 240, 240), ("Food", 150, 96), ("Maps", 30, 28), ("Boot repair", 45, 52), ("Emergency", 100, 0)): s.append([*row, row[1] - row[2]])
s.append(["Total", 745, 588, 157])
for x in s[1]: x.font = Font(bold=True, color="FFFFFF"); x.fill = PatternFill("solid", fgColor="2F6B3A")
for x in s[s.max_row]: x.font = Font(bold=True)
s.column_dimensions["A"].width = 20; wb.create_sheet("Packing").append(["Item", "Packed"]); wb.save(O + "Walking trip budget.xlsx")
print("ok")
