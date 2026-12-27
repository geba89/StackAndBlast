#!/usr/bin/env python3
"""Turn raw captures into App Store and Google Play screenshots with a caption.

Usage: frame_screenshots.py RAW_DIR OUT_DIR
Reads  RAW_DIR/<iphone|ipad|android>-<lang>-<scene>.png  (scenes: ScreenshotScenario in the iOS app,
       storePictures in Android's ScreensTest)
Writes OUT_DIR/<device>-<lang>/<n>-<scene>.png in the size of the capture, which is what Apple expects.
Android pictures become 1080 x 1920, because Google Play refuses anything taller than 2:1.
Needs Pillow.
"""
import json
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

FONT = "/System/Library/Fonts/SFNSRounded.ttf"
# file, and the face in it that is boldest
OTHER_FONTS = {"ja": ("/System/Library/Fonts/ヒラギノ角ゴシック W8.ttc", 0), "ko": ("/System/Library/Fonts/AppleSDGothicNeo.ttc", 16),
               "zh-Hans": ("/System/Library/Fonts/Hiragino Sans GB.ttc", 2)}
# In store order: the first two or three decide whether somebody opens the page
CAPTIONS = {
    "board": {"en": ("Blast blocks.", "Push the rest."), "pl": ("Wysadzaj klocki.", "Odpychaj resztę.")},
    "tutorial": {"en": ("Learn it", "in a minute"), "pl": ("Naucz się", "w minutę")},
    "menu": {"en": ("Three ways", "to play"), "pl": ("Trzy", "tryby gry")},
    "missions": {"en": ("New missions", "every day"), "pl": ("Nowe misje", "każdego dnia")},
    "gameover": {"en": ("Beat your", "best score"), "pl": ("Pobij swój", "rekord")},
}
for file in (Path(__file__).parents[1] / "translations").glob("*.json"):
    if file.stem != "source.en":
        for scene, lines in json.loads(file.read_text())["captions"].items():
            CAPTIONS[scene][file.stem] = tuple(lines)
TOP, BOTTOM = (132, 54, 170), (30, 58, 150)  # the game's own background
WHITE, GOLD = (255, 255, 255), (255, 200, 60)


def font(size: int, lang: str) -> ImageFont.FreeTypeFont:
    if lang in OTHER_FONTS:
        file, face = OTHER_FONTS[lang]
        return ImageFont.truetype(file, size, index=face)
    f = ImageFont.truetype(FONT, size)
    # Variable font: the heaviest weight, everything else at its default
    f.set_variation_by_axes([1000 if b"Weight" in a["name"] else a["default"] for a in f.get_variation_axes()])
    return f


def frame(raw: Path, lines: tuple[str, str], lang: str, is_pad: bool, canvas_size: tuple[int, int] | None = None) -> Image.Image:
    shot = Image.open(raw).convert("RGB")
    if canvas_size is None:
        canvas_size = shot.size
    w, h = canvas_size
    canvas = Image.linear_gradient("L").resize((w, h))
    canvas = Image.composite(Image.new("RGB", (w, h), BOTTOM), Image.new("RGB", (w, h), TOP), canvas)
    draw = ImageDraw.Draw(canvas)

    size = int(w * (0.085 if is_pad else 0.115))
    # One size for both lines, small enough for the longer (often the Polish) one
    while max(draw.textlength(t, font=font(size, lang)) for t in lines) > w * 0.88:
        size -= 4
    y = int(h * 0.045)
    for text, color in zip(lines, (WHITE, GOLD)):
        draw.text((w / 2, y + size * 0.06), text, font=font(size, lang), fill=(40, 20, 80), anchor="ma")
        draw.text((w / 2, y), text, font=font(size, lang), fill=color, anchor="ma")
        y += int(size * 1.12)

    # The whole screen stays visible: nothing the app shows is cut off
    top = y + int(h * 0.025)
    scale = min((h - top - h * 0.03) / shot.height, 0.9 * w / shot.width)
    sw, sh = int(shot.width * scale), int(shot.height * scale)
    x, radius, border = (w - sw) // 2, int(w * (0.03 if is_pad else 0.1)), int(w * 0.009)
    shadow = Image.new("L", (w, h), 0)
    ImageDraw.Draw(shadow).rounded_rectangle((x, top + 20, x + sw, top + sh + 20), radius, fill=150)
    canvas.paste((15, 8, 45), mask=shadow.filter(ImageFilter.GaussianBlur(35)))
    ImageDraw.Draw(canvas).rounded_rectangle(
        (x - border, top - border, x + sw + border, top + sh + border), radius + border, fill=(18, 14, 40))
    mask = Image.new("L", (sw, sh), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, sw - 1, sh - 1), radius, fill=255)
    canvas.paste(shot.resize((sw, sh), Image.LANCZOS), (x, top), mask)
    return canvas


def main() -> None:
    raw_dir, out_dir = map(Path, sys.argv[1:3])
    for device in ("iphone", "ipad", "android"):
        if not any(raw_dir.glob(f"{device}-*.png")):
            continue
        for lang in CAPTIONS["board"]:
            for n, (scene, texts) in enumerate(CAPTIONS.items(), 1):
                raw = raw_dir / f"{device}-{lang}-{scene}.png"
                if not raw.exists():
                    print("missing", raw.name)
                    continue
                out = out_dir / f"{device}-{lang}" / f"{n}-{scene}.png"
                out.parent.mkdir(parents=True, exist_ok=True)
                frame(raw, texts[lang], lang, device == "ipad", (1080, 1920) if device == "android" else None).save(out)


if __name__ == "__main__":
    main()
