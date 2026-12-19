#!/usr/bin/env python3
"""Produit les fichiers de test de la conversion PDF → Guitar Pro (`engine/src/test/resources/pdf`).

Deux PDF sont dessinés avec reportlab (une tablature « gravée » façon logiciel de notation, et une tablature en texte),
puis relus avec pdfminer pour en tirer, au format JSON, ce qu'une bibliothèque PDF verrait : les caractères positionnés
et les traits. La vérité attendue (qui joue quoi à quel temps) est écrite dans le même JSON.

Usage : python3 tools/gen_pdf_tab_fixtures.py engine/src/test/resources/pdf   (pip install reportlab pdfminer.six)
"""
import json, os, sys
from reportlab.pdfgen import canvas
from pdfminer.high_level import extract_pages
from pdfminer.layout import LTChar, LTLine, LTRect, LTCurve, LTTextContainer, LTFigure

OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
W, H = 595.0, 842.0
Q = 960

# ---- vérité : mesures de 4/4 ; (tick, [(corde 1..n du haut, case)], ...) --------------------------------------------
GUITAR = [
    [(0, [(6, 0), (5, 2)]), (480, [(4, 2)]), (960, [(3, 0)]), (1440, [(2, 1)]), (1920, [(1, 0)]), (2400, [(2, 3)]), (2880, [(3, 2)]), (3360, [(4, 12)])],
    [(0, [(5, 3)]), (960, [(5, 5)]), (1920, [(4, 7), (3, 7)]), (2880, [(2, 10)])],
    [(240, [(6, 1)]), (720, [(6, 3)]), (1920, [(5, 5), (4, 5), (3, 5)])],
    [(0, [(1, 15)]), (1920, [(1, 17)])],
]

def draw_engraved(path):
    c = canvas.Canvas(path, pagesize=(W, H))
    c.setFont("Helvetica-Bold", 20); c.drawString(60, H - 60, "Titre de test")
    c.setFont("Helvetica", 10); c.drawString(60, H - 80, "\u2669 = 120")  # note : le glyphe ♩ peut manquer, le « = 120 » reste
    spacing = 8.0
    systems = [(0, 2), (2, 4)]
    for si, (a, b) in enumerate(systems):
        top = H - 140 - si * 120
        left, right = 90.0, 540.0
        # lignes de portée (dessinées, pas du texte)
        for k in range(6):
            c.setLineWidth(0.6); c.line(left, top - k * spacing, right, top - k * spacing)
        # clef « TAB »
        c.setFont("Helvetica-Bold", 9)
        for k, ch in enumerate("TAB"):
            c.drawString(left + 4, top - (k + 1) * 1.6 * spacing + 0.35 * 9 + 3, ch)
        if si == 0:
            c.setFont("Helvetica-Bold", 16)
            c.drawString(left + 26, top - 2.5 * spacing + 0.36 * 16 + 5, "4")
            c.drawString(left + 26, top - 4.5 * spacing + 0.36 * 16 + 5, "4")
        count = b - a
        first = left + (36 if si == 0 else 11)  # la mesure commence juste après la clef / la signature
        width = (right - first) / count
        bars = [first + i * width for i in range(count + 1)]
        bars[0] = left
        for x in bars:
            c.line(x, top, x, top - 5 * spacing)
        c.setFont("Helvetica", 8)
        for mi in range(a, b):
            l = (bars[mi - a] if mi > a else first)
            r = bars[mi - a + 1]
            pad = 8.0
            for tick, notes in GUITAR[mi]:
                x = l + pad + tick / (4 * Q) * (r - l - pad)
                for string, fret in notes:
                    y = top - (string - 1) * spacing
                    txt = str(fret)
                    tw = c.stringWidth(txt, "Helvetica", 8)
                    c.setFillColorRGB(1, 1, 1); c.rect(x - tw / 2 - 0.5, y - 4, tw + 1, 8, stroke=0, fill=1)
                    c.setFillColorRGB(0, 0, 0)
                    c.drawString(x - tw / 2, y - 0.36 * 8, txt)
    c.save()

BASS_ASCII = [
    "G|--------------0---|--3-------------|",
    "D|----0---------0---|--3-------------|",
    "A|--0-----3---------|--1---1---------|",
    "E|--------------0---|--------3--0----|",
]

def draw_ascii(path):
    c = canvas.Canvas(path, pagesize=(W, H))
    c.setFont("Courier", 10)
    c.drawString(60, H - 60, "Bass line")
    for i, line in enumerate(BASS_ASCII):
        c.drawString(60, H - 100 - i * 12, line)
    c.save()

def extract(path):
    glyphs, segs = [], []
    for page in extract_pages(path):
        def walk(o):
            if isinstance(o, LTChar):
                size = o.size
                base = o.matrix[5]
                glyphs.append({"x": round(o.x0, 3), "cy": round(H - (base + 0.36 * size), 3), "w": round(o.adv, 3), "size": round(size, 3), "t": o.get_text()})
            elif isinstance(o, (LTLine, LTRect, LTCurve)) and not isinstance(o, LTChar):
                pts = o.pts
                if isinstance(o, LTLine):
                    (x1, y1), (x2, y2) = pts[0], pts[-1]
                    segs.append({"x1": round(x1, 3), "y1": round(H - y1, 3), "x2": round(x2, 3), "y2": round(H - y2, 3)})
                else:  # rectangle fin = trait
                    segs.append({"x1": round(o.x0, 3), "y1": round(H - o.y0, 3), "x2": round(o.x1, 3), "y2": round(H - o.y1, 3), "rect": True})
            elif hasattr(o, "__iter__"):
                for s in o: walk(s)
        walk(page)
    return {"glyphs": glyphs, "segments": segs}

draw_engraved(os.path.join(OUT, "engraved.pdf"))
draw_ascii(os.path.join(OUT, "ascii.pdf"))
e = extract(os.path.join(OUT, "engraved.pdf")); e["truth"] = GUITAR
json.dump(e, open(os.path.join(OUT, "engraved.json"), "w"), separators=(",", ":"))
a = extract(os.path.join(OUT, "ascii.pdf")); a["truth"] = BASS_ASCII
json.dump(a, open(os.path.join(OUT, "ascii.json"), "w"), separators=(",", ":"))
print(len(e["glyphs"]), len(e["segments"]), len(a["glyphs"]), len(a["segments"]))
