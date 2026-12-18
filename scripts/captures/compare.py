#!/usr/bin/env python3
"""Côte à côte capture (gauche, rendu réel des tests) / maquette (droite) -> specs/captures/comparaison/<ecran>-<theme>.png.

Les correspondances sont dans MAPPING : capture -> maquette ({t} = light|dark). Une capture sans maquette (None) est copiée
seule, avec la mention « aucune maquette » : l'agent de relecture doit alors citer la spec écrite.
Usage : python3 scripts/captures/compare.py   (après `./gradlew recordRoborazziDebug` et `node scripts/captures/render-mockups.js`)
"""
import os
from PIL import Image, ImageDraw

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "../.."))
REF = os.path.join(ROOT, "specs/captures/reference")
OUT = os.path.join(ROOT, "specs/captures/comparaison")
MOCK = os.path.join(ROOT, "specs/captures/maquettes")

MAPPING = {
    "carte-1-arrets-proches": "specs/carte/maquette-{t}-1-arret.png",
    "carte-2-fiche-mi-hauteur": "specs/carte/fiche-{t}-1-fiche-mi-hauteur.png",
    "carte-3-fiche-plein-ecran": "specs/carte/fiche-{t}-2-fiche-plein-ecran.png",
    "carte-4-fiche-un-sens": "specs/carte/fiche-{t}-1-fiche-mi-hauteur.png",
    "carte-5-proches-mi-hauteur": "specs/captures/maquettes/maquette-volet-arrets-proches-{t}.png",
    "carte-6-proches-plein-ecran": "specs/captures/maquettes/maquette-volet-arrets-proches-{t}.png",
    "widget-1-compact": None,
    "widget-2-compact-large": None,
    "widget-3-compact-alerte": None,
}
HEIGHT = 1600
GAP = 24


def fit(img):
    return img.resize((round(img.width * HEIGHT / img.height), HEIGHT), Image.LANCZOS)


def label(canvas, x, text):
    ImageDraw.Draw(canvas).text((x + 8, 8), text, fill=(200, 0, 0))


os.makedirs(OUT, exist_ok=True)
for name, mock in MAPPING.items():
    for theme in ("light", "dark"):
        ref_path = os.path.join(REF, f"{name}-{theme}.png")
        if not os.path.exists(ref_path):
            print("manquant :", ref_path)
            continue
        left = fit(Image.open(ref_path).convert("RGB"))
        right = None
        if mock:
            mp = os.path.join(ROOT, mock.format(t=theme))
            if os.path.exists(mp):
                right = fit(Image.open(mp).convert("RGB"))
        width = left.width + (GAP + right.width if right else 0)
        canvas = Image.new("RGB", (width, HEIGHT), (255, 255, 255))
        canvas.paste(left, (0, 0))
        label(canvas, 0, f"capture ({name}, {theme})")
        if right:
            canvas.paste(right, (left.width + GAP, 0))
            label(canvas, left.width + GAP, "maquette")
        else:
            label(canvas, 0, f"capture ({name}, {theme}) - aucune maquette")
        canvas.save(os.path.join(OUT, f"{name}-{theme}.png"))
        print("ok", name, theme, "avec maquette" if right else "sans maquette")
