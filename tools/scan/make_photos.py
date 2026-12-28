"""Draws the receipts that the phone tour scans: a tilted till receipt on two pages, and an Arabic one with the digits 0 to 9 of the East.

    python3 make_photos.py latin_font.ttf arabic_font.ttf
"""
import sys

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont

LATIN, ARABIC = sys.argv[1:3]
EAST = str.maketrans("0123456789", "٠١٢٣٤٥٦٧٨٩")


def paper(lines, arabic=False, w=620):
    h = 90 + 62 * len(lines)
    im = Image.new("RGB", (w, h), (243, 243, 238))
    d = ImageDraw.Draw(im)
    for i, line in enumerate(lines):
        big = line[0] in ("!",)
        f = ImageFont.truetype(ARABIC if arabic else LATIN, 44 if big else 32)
        name, _, price = line.lstrip("!").partition("|")
        y, ink = 50 + 62 * i, (52, 50, 48)
        if not price:
            d.text((w / 2, y), name, font=f, fill=ink, anchor="mt", **({"direction": "rtl"} if arabic else {}))
        elif arabic:
            d.text((w - 40, y), name, font=f, fill=ink, anchor="rt", direction="rtl")
            d.text((40, y), price.translate(EAST), font=f, fill=ink, anchor="lt")
        else:
            d.text((40, y), name, font=f, fill=ink, anchor="lt")
            d.text((w - 40, y), price, font=f, fill=ink, anchor="rt")
    return np.array(im)[:, :, ::-1]


def photo(a, name, angle, lean, W=1500, H=2000):
    h, w = a.shape[:2]
    s = min(1.75, 0.78 * H / h)
    t = np.deg2rad(angle)
    q = np.array([[-w, -h], [w, -h], [w, h], [-w, h]]) * s / 2 @ np.array([[np.cos(t), np.sin(t)], [-np.sin(t), np.cos(t)]])
    q = q / (1 + q[:, 1] / H * lean[0] + q[:, 0] / W * lean[1])[:, None] + [W / 2, H / 2]
    m = cv2.getPerspectiveTransform(np.float32([[0, 0], [w, 0], [w, h], [0, h]]), np.float32(q))
    table = np.full((H, W, 3), (50, 80, 110), np.float32)
    mask = cv2.warpPerspective(np.ones((h, w), np.float32), m, (W, H))[:, :, None]
    out = table * (1 - mask) + cv2.warpPerspective(a, m, (W, H)).astype(np.float32) * mask
    out *= (0.6 + 0.4 * np.mgrid[0:H, 0:W][1] / W)[:, :, None]  # a lamp on the right
    out = cv2.GaussianBlur(out, (0, 0), 1.0) + np.random.default_rng(1).normal(0, 3, (H, W, 1))
    cv2.imwrite(name, np.clip(out, 0, 255).astype(np.uint8), [cv2.IMWRITE_JPEG_QUALITY, 80])


photo(paper(["!CORNER SHOP", "Baghdad Street 14", "28/12/2026", "Milk|2,500", "Bread|1,500", "Rice 5 kg|12,000", "Chicken|8,250", "Eggs|6,500", "Olive oil|14,000"]), "page1.jpg", 9, (0.2, -0.12))
photo(paper(["Shampoo|7,250", "Dish soap|3,000", "Tissues|2,000", "!TOTAL|57,000", "CASH|60,000", "CHANGE|3,000", "Thank you!"]), "page2.jpg", -11, (-0.18, 0.1))
photo(paper(["!أسواق السليمانية", "28/12/2026", "حليب|2,750", "خبز|1,250", "دجاج|13,500", "رز بسمتي|21,750", "شاي|6,500", "!المجموع|45,750"], arabic=True), "arabic.jpg", 8, (0.15, 0.1))
