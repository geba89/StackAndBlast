#!/usr/bin/env python3
"""Google Play banner (1024 x 500) and icon, made only from the game's own pictures.

Usage: feature_graphic.py SHOTS_DIR OUT_DIR
SHOTS_DIR holds the pictures of Android's ScreensTest (50-menu.png and 10-classic.png).
Needs Pillow and numpy.
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

W, H = 1024, 500
ICON = Path(__file__).parents[2] / "StackAndBlast/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon.png"
LOGO = (105, 375, 975, 1035)  # the menu's logo, without the blocks that float at the screen's edges
# Where the big blocks go: center, size, angle. Clear of the logo; Google may cut a little off the edges
PLACES = [((105, 105), 112, -16), ((88, 270), 88, 12), ((120, 415), 104, -8), ((915, 100), 98, 14), ((938, 255), 108, -11), ((905, 410), 90, 9)]


def blocks(board: Image.Image) -> list[Image.Image]:
    """One block of every color, cut out of a real board."""
    pixels, found = np.asarray(board).astype(int), []
    bright = (pixels.max(axis=2) > 185) & (pixels.max(axis=2) - pixels.min(axis=2) > 70)
    area = bright[690:1720]
    rows, cols = np.where(area)
    left, top = cols.min(), rows.min() + 690
    cell = (1078 - 2 * left) / 9
    for row in range(9):
        for col in range(9):
            x, y = left + col * cell, top + row * cell
            piece = board.crop((round(x), round(y), round(x + cell * 0.93), round(y + cell * 0.93)))
            color = np.asarray(piece).reshape(-1, 3).mean(axis=0)
            if color.max() - color.min() > 60 and color.max() > 150 and all(np.abs(color - c).sum() > 60 for _, c in found):
                found.append((piece, color))
    return [piece for piece, _ in found]


def main() -> None:
    shots, out = map(Path, sys.argv[1:3])
    out.mkdir(parents=True, exist_ok=True)
    Image.open(ICON).convert("RGB").resize((512, 512), Image.LANCZOS).save(out / "icon.png")

    logo = Image.open(shots / "50-menu.png").convert("RGB").crop(LOGO)
    logo = logo.resize((round(logo.width * H / logo.height), H), Image.LANCZOS)
    x = (W - logo.width) // 2
    # The background goes on from the logo's edges: smoothed edge colors, stretched to both sides
    smooth = np.asarray(logo.filter(ImageFilter.GaussianBlur(40))).astype(float)
    canvas = np.zeros((H, W, 3))
    canvas[:, :x], canvas[:, x + logo.width:] = smooth[:, :1], smooth[:, -1:]
    canvas[:, x:x + logo.width] = smooth
    edge = np.minimum(np.arange(logo.width), np.arange(logo.width)[::-1]) / 18
    fade = np.clip(edge, 0, 1)[None, :, None]
    canvas[:, x:x + logo.width] = np.asarray(logo) * fade + smooth * (1 - fade)
    banner = Image.fromarray(canvas.astype("uint8"))

    pieces = blocks(Image.open(shots / "10-classic.png").convert("RGB"))
    for n, ((cx, cy), size, angle) in enumerate(PLACES):
        big = pieces[n % len(pieces)].resize((size * 2, size * 2), Image.LANCZOS)
        mask = Image.new("L", big.size, 0)
        ImageDraw.Draw(mask).rounded_rectangle((5, 5, size * 2 - 6, size * 2 - 6), size // 2, fill=255)
        big.putalpha(mask)
        big = big.rotate(angle, Image.BICUBIC, expand=True)
        big = big.resize((big.width // 2, big.height // 2), Image.LANCZOS)
        shadow = Image.new("RGBA", big.size, (20, 8, 60, 0))
        shadow.putalpha(big.getchannel("A").point(lambda a: a * 0.5).filter(ImageFilter.GaussianBlur(5)))
        at = (cx - big.width // 2, cy - big.height // 2)
        banner.paste(shadow, (at[0], at[1] + 8), shadow)
        banner.paste(big, at, big)
    banner.save(out / "feature.png")
    print("blocks:", len(pieces), "banner:", banner.size)


if __name__ == "__main__":
    main()
