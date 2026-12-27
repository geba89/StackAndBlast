#!/usr/bin/env python3
"""Check translation files against source.en.json: check.py [lang ...]. Exit code 1 when something is wrong."""
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).parent
LIMITS = {"subtitle": 30, "keywords": 100, "promotionalText": 170, "description": 4000, "whatsNew": 4000}


def problems(lang: str) -> list[str]:
    source = json.loads((HERE / "source.en.json").read_text())
    texts = json.loads((HERE / f"{lang}.json").read_text())
    found = []
    values = lambda t: sorted(re.findall(r"\{\d\}", t))
    if missing := source["app"].keys() ^ texts["app"].keys():
        found.append(f"app keys differ: {sorted(missing)[:5]}")
    for key, text in texts["app"].items():
        if not text.strip():
            found.append(f"empty: {key}")
        elif values(key) != values(text):
            found.append(f"values differ: {key} → {text}")
        elif "%" in text or '"' in text and '"' not in key:
            found.append(f"stray % or straight double quote: {text}")
        for symbol in "★→↓🔥💥":
            if symbol in key and symbol not in text:
                found.append(f"{symbol} lost: {key}")
    for name, forms in source["plurals"].items():
        mine = texts["plurals"].get(name, {})
        if "other" not in mine or "{1}" not in mine["other"]:
            found.append(f"plural {name}: needs 'other' with {{1}}")
    for name, limit in LIMITS.items():
        if not 0 < len(texts["store"][name]) <= limit:
            found.append(f"store {name}: {len(texts['store'][name])} characters, limit {limit}")
    if ", " in texts["store"]["keywords"]:
        found.append("keywords: no spaces after commas")
    if texts["captions"].keys() != source["captions"].keys() or any(len(c) != 2 for c in texts["captions"].values()):
        found.append("captions: two lines each")
    if not texts.get("tracking"):
        found.append("tracking text missing")
    return found


if __name__ == "__main__":
    names = sys.argv[1:] or sorted(p.stem for p in HERE.glob("*.json") if p.stem != "source.en")
    bad = {n: p for n in names if (p := problems(n))}
    for name, found in bad.items():
        print(name, *found, sep="\n  ")
    print(f"{len(names) - len(bad)} of {len(names)} fine")
    sys.exit(bool(bad))
