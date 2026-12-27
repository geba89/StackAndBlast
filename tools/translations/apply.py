#!/usr/bin/env python3
"""Put the finished translations (<lang>.json) into the iOS String Catalogs and the Android resources.

Polish is not here: it was written in the apps themselves, before these files existed.
Run check.py first. Running this again simply writes the same texts again.
"""
import json
import re
import sys
from pathlib import Path
from xml.sax.saxutils import escape

import common
from check import problems

HERE = Path(__file__).parent
# Android's folder for each language; b+zh+Hans also serves Singapore, zh-rCN would not
FOLDERS = {"es": "values-es", "pt-BR": "values-pt-rBR", "de": "values-de", "fr": "values-fr", "it": "values-it",
           "ja": "values-ja", "ko": "values-ko", "zh-Hans": "values-b+zh+Hans"}
# These have a third form, for numbers like 1,000,000. The game never shows one, but lint asks for it
HAS_MANY = {"es", "pt-BR", "fr", "it"}


def fill(text: str, kinds: list[str], always_numbered: bool) -> str:
    """'{2} of {1}' → '%2$@ of %1$lld' with the specifiers of the original text."""
    order = re.findall(r"\{(\d)\}", text)
    numbered = always_numbered or order != sorted(order)
    return re.sub(r"\{(\d)\}", lambda m: f"%{m[1] + '$' if numbered else ''}{kinds[int(m[1]) - 1]}", text)


def write_catalog(path: Path, change) -> None:
    catalog = json.loads(path.read_text())
    change(catalog["strings"])
    # Xcode's own style, so opening the file there changes nothing
    path.write_text(json.dumps(catalog, ensure_ascii=False, indent=2, separators=(",", " : ")))


def ios(lang: str, texts: dict) -> None:
    unit = lambda value: {"stringUnit": {"state": "translated", "value": value}}

    def app(strings: dict) -> None:
        for key in common.ios_keys():
            source, kinds = common.neutral(key)
            strings[key].setdefault("localizations", {})[lang] = unit(fill(texts["app"][source], kinds, False))

    def info(strings: dict) -> None:
        strings["NSUserTrackingUsageDescription"]["localizations"][lang] = unit(texts["tracking"])

    write_catalog(common.CATALOG, app)
    write_catalog(common.INFO_CATALOG, info)


def android(lang: str, texts: dict) -> None:
    clean = lambda text: escape(text).replace("'", "\\'")
    plain, plurals = common.android_strings()
    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- Written by tools/translations/apply.py: change the text there. -->", "<resources>"]
    for name, english in plain.items():
        source, kinds = common.neutral(english)
        lines.append(f'    <string name="{name}">{clean(fill(texts["app"][source], kinds, True))}</string>')
    for name, forms in plurals.items():
        kinds = common.neutral(forms["other"])[1]
        mine = dict(texts["plurals"][name])
        if lang in HAS_MANY:
            mine["many"] = mine["other"]
        lines.append(f'    <plurals name="{name}">')
        lines += [f'        <item quantity="{q}">{clean(fill(mine[q], kinds, True))}</item>' for q in ("one", "many", "other") if q in mine]
        lines.append("    </plurals>")
    folder = common.ANDROID_RES / FOLDERS[lang]
    folder.mkdir(exist_ok=True)
    (folder / "strings.xml").write_text("\n".join([*lines, "</resources>", ""]))


if __name__ == "__main__":
    for lang in FOLDERS:
        if found := problems(lang):
            sys.exit(f"{lang}: {found}")
        texts = json.loads((HERE / f"{lang}.json").read_text())
        ios(lang, texts)
        android(lang, texts)
        print(lang, "done")
