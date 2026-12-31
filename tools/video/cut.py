#!/usr/bin/env python3
"""Turn recordings from record.sh into upright 1080×1920 videos with captions, the game's sound and an end card.

    python3 tools/video/cut.py RECORDINGS_DIR ICON.png OUT_DIR [NAME ...]

`plan.json` lists the videos. Captions stay in the upper part: TikTok, Reels and Shorts cover the bottom and the right edge.
"""
import json
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).parent
SIZE = (1080, 1920)
FONT = "/System/Library/Fonts/SFNSRounded.ttf"
FPS = 60
END_CARD = 2.5


def font(size: int) -> ImageFont.FreeTypeFont:
    """The rounded system font at its heaviest, as in the store pictures."""
    f = ImageFont.truetype(FONT, size)
    try:
        f.set_variation_by_name("Black")
    except (OSError, ValueError):
        pass  # an older font file without weights still works, only thinner
    return f


def write(draw: ImageDraw.ImageDraw, text: str, y: int, size: int, color: str) -> int:
    """One centered line with a dark edge, readable on any picture. Shrinks until it fits; returns the next y."""
    while draw.textlength(text, font=font(size)) > SIZE[0] - 160:
        size -= 4
    draw.text((SIZE[0] / 2, y), text, font=font(size), fill=color, anchor="ma", stroke_width=max(4, size // 12), stroke_fill="#1B1145")
    return y + int(size * 1.18)


def caption(lines: list[str], path: Path) -> None:
    image = Image.new("RGBA", SIZE, (0, 0, 0, 0))
    draw, y = ImageDraw.Draw(image), 250
    for number, line in enumerate(lines):
        y = write(draw, line, y, 92, "#FFFFFF" if number == 0 else "#FFD54A")
    image.save(path)


def end_card(icon: Path, path: Path) -> None:
    image = Image.new("RGB", SIZE)
    draw = ImageDraw.Draw(image)
    top, bottom = (134, 54, 168), (32, 54, 148)
    for y in range(SIZE[1]):
        k = y / SIZE[1]
        draw.line([(0, y), (SIZE[0], y)], fill=tuple(int(a + (b - a) * k) for a, b in zip(top, bottom)))
    picture = Image.open(icon).convert("RGB").resize((420, 420), Image.LANCZOS)
    mask = Image.new("L", picture.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, 420, 420), 94, fill=255)
    image.paste(picture, ((SIZE[0] - 420) // 2, 520), mask)
    y = write(draw, "Stack & Blast", 1010, 118, "#FFFFFF")
    write(draw, "Free on Google Play & App Store", y + 20, 58, "#FFD54A")
    image.save(path)


def flash_time(video: Path) -> float:
    """When the green start flash appears: sound second 0 belongs to this moment."""
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", video, "-vf", f"fps={FPS},scale=8:16", "-pix_fmt", "rgb24", "-f", "rawvideo", "-"],
                         capture_output=True, check=True).stdout
    frame = 8 * 16 * 3
    for number in range(len(raw) // frame):
        r, g, b = raw[number * frame + frame // 2:number * frame + frame // 2 + 3]
        if g > 180 and r < 110 and b < 110:
            return number / FPS
    sys.exit(f"{video}: no green flash, so sound and picture can't be lined up")


def cut(name: str, plan: dict, source: Path, icon: Path, out: Path) -> None:
    video, sound = source / f"{name}.mov", source / f"{name}.f32"
    start = flash_time(video)
    skip, length = 0.8 + plan.get("skip", 0), plan["length"]
    with tempfile.TemporaryDirectory() as folder:
        work = Path(folder)
        end_card(icon, work / "end.png")
        inputs, filters, last = [], [], "game"
        # The middle of the tall screen, without the clock at the top: exactly 9:16
        filters.append(f"[0:v]fps={FPS},trim=start={start + skip}:duration={length},setpts=PTS-STARTPTS,crop=1320:2346:0:{plan.get('top', 170)},scale=1080:1920,setsar=1[game]")
        for number, item in enumerate(plan["captions"]):
            caption(item["lines"], work / f"{number}.png")
            inputs += ["-i", work / f"{number}.png"]
            filters.append(f"[{last}][{number + 2}:v]overlay=enable='between(t,{item['from']},{item['to']})'[c{number}]")
            last = f"c{number}"
        card = len(plan["captions"]) + 2
        filters.append(f"[{card}:v]fps={FPS},scale=1080:1920,setsar=1[end]")
        filters.append(f"[{last}][end]concat=n=2:v=1:a=0,format=yuv420p[v]")
        # Louder than in the game: phones play these videos from their small speaker
        filters.append(f"[1:a]atrim=start={skip}:duration={length + END_CARD},asetpts=PTS-STARTPTS,loudnorm=I=-15:TP=-1.5,afade=t=out:st={length + END_CARD - 1}:d=1[a]")
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", video, "-f", "f32le", "-ar", "44100", "-ac", "1", "-i", sound, *inputs,
                        "-loop", "1", "-t", str(END_CARD), "-i", work / "end.png", "-filter_complex", ";".join(filters), "-map", "[v]", "-map", "[a]",
                        "-c:v", "libx264", "-preset", "medium", "-crf", "18", "-threads", "3", "-c:a", "aac", "-b:a", "192k", "-ar", "44100",
                        "-movflags", "+faststart", out / f"{name}.mp4"], check=True)
    print(name, "ok")


if __name__ == "__main__":
    if len(sys.argv) < 4:
        sys.exit(__doc__)
    source, icon, out = (Path(a) for a in sys.argv[1:4])
    out.mkdir(parents=True, exist_ok=True)
    for name, plan in json.loads((HERE / "plan.json").read_text()).items():
        if not sys.argv[4:] or name in sys.argv[4:]:
            cut(name, plan, source, icon, out)
