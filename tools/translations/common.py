"""Shared by the translation scripts: both apps' texts in one form, with {1}, {2} for the values."""
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CATALOG = ROOT / "StackAndBlast/Resources/Localizable.xcstrings"
INFO_CATALOG = ROOT / "StackAndBlast/Resources/InfoPlist.xcstrings"
ANDROID_RES = ROOT / "android/app/src/main/res"
SPECIFIER = re.compile(r"%(?:(\d+)\$)?(lld|@|d|s)")


def neutral(text: str) -> tuple[str, list[str]]:
    """'%lld of %2$@' → ('{1} of {2}', ['lld', '@']). Quotes are unified, so iOS and Android texts match."""
    kinds: dict[int, str] = {}

    def replace(match: re.Match) -> str:
        number = int(match[1]) if match[1] else len(kinds) + 1
        kinds[number] = match[2]
        return f"{{{number}}}"

    text = SPECIFIER.sub(replace, text).replace("’", "'")
    return text, [kinds[n] for n in sorted(kinds)]


def ios_keys() -> list[str]:
    """The keys (= English texts) that need a translation."""
    strings = json.loads(CATALOG.read_text())["strings"]
    return [k for k, v in strings.items() if v.get("shouldTranslate", True)]


def android_strings() -> tuple[dict[str, str], dict[str, dict[str, str]]]:
    """English Android texts: plain ones, and those that change with a number."""
    root = ET.parse(ANDROID_RES / "values/strings.xml").getroot()
    plain = {e.get("name"): e.text for e in root.iter("string") if e.get("translatable") != "false"}
    plurals = {e.get("name"): {i.get("quantity"): i.text for i in e} for e in root.iter("plurals")}
    return plain, plurals
