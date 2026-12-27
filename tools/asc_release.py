#!/usr/bin/env python3
"""Fill in the App Store draft of a version: texts, screenshots, leaderboards, review notes and build.

    ASC_KEY_FILE=... python3 tools/asc_release.py 1.2.0 texts
    ASC_KEY_FILE=... python3 tools/asc_release.py 1.2.0 screenshots DIR     (from store/frame_screenshots.py)
    ASC_KEY_FILE=... python3 tools/asc_release.py 1.2.0 leaderboards
    ASC_KEY_FILE=... python3 tools/asc_release.py 1.2.0 build NUMBER

Every step can be repeated. It never submits for review: that stays a decision made by a person.
Setup: see asc_status.py.
"""
import hashlib
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import asc_status as asc

HERE = Path(__file__).parent
APP = {"data": {"type": "apps", "id": asc.APP_ID}}
# App Store language → translation file. Spanish serves both of Apple's Spanish stores
LOCALES = {"es-ES": "es", "es-MX": "es", "pt-BR": "pt-BR", "de-DE": "de", "fr-FR": "fr", "it": "it",
           "ja": "ja", "ko": "ko", "zh-Hans": "zh-Hans"}
DISPLAYS = {"iphone": "APP_IPHONE_67", "ipad": "APP_IPAD_PRO_3GEN_129"}
TOKEN = ""


def send(method: str, path: str, body: dict | None = None, **params: str) -> dict:
    """One API request. Any refusal stops the script with Apple's explanation."""
    url = path if path.startswith("http") else asc.API + path + (f"?{urllib.parse.urlencode(params)}" if params else "")
    request = urllib.request.Request(url, method=method, data=json.dumps(body).encode() if body else None,
                                     headers={"Authorization": f"Bearer {TOKEN}", "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            raw = response.read()
            return json.loads(raw) if raw else {}
    except urllib.error.HTTPError as error:
        sys.exit(f"{method} {path}: {error.code}\n{error.read().decode(errors='replace')[:1500]}")


def items(path: str, **params: str) -> list[dict]:
    return send("GET", path, **params)["data"]


def create(kind: str, attributes: dict, version: str = "v1", **relations: tuple[str, str]) -> dict:
    data = {"type": kind, "attributes": attributes,
            "relationships": {name: {"data": {"type": t, "id": i}} for name, (t, i) in relations.items()}}
    return send("POST", f"/{version}/{kind}", {"data": data})["data"]


def update(kind: str, id: str, attributes: dict) -> None:
    send("PATCH", f"/v1/{kind}/{id}", {"data": {"type": kind, "id": id, "attributes": attributes}})


def store_texts() -> dict[str, dict]:
    """All App Store languages. The addresses and the name are the same everywhere."""
    texts = json.loads((HERE / "store/texts.json").read_text())
    shared = {k: texts["en-US"][k] for k in ("name", "supportUrl", "marketingUrl", "privacyPolicyUrl")}
    for locale, file in LOCALES.items():
        texts[locale] = shared | json.loads((HERE / f"translations/{file}.json").read_text())["store"]
    return texts


def draft(version: str) -> dict:
    """The version's draft, created when there is none. Refuses a version that is no longer a draft."""
    found = items(f"/v1/apps/{asc.APP_ID}/appStoreVersions", **{"filter[versionString]": version})
    if not found:
        print("creating version", version)
        # MANUAL: after Apple's approval it waits for somebody to press Release
        return create("appStoreVersions", {"platform": "IOS", "versionString": version, "releaseType": "MANUAL"},
                      app=("apps", asc.APP_ID))
    state = found[0]["attributes"]["appStoreState"]
    if state not in ("PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED", "INVALID_BINARY"):
        sys.exit(f"{version} is {state}: not a draft")
    return found[0]


def put_texts(version: dict) -> None:
    texts = store_texts()
    parts = (
        ("appStoreVersionLocalizations", f"/v1/appStoreVersions/{version['id']}/appStoreVersionLocalizations",
         ("description", "keywords", "promotionalText", "whatsNew", "supportUrl", "marketingUrl"),
         "appStoreVersion", ("appStoreVersions", version["id"])),
    )
    # The app's name and subtitle live in a second document, which has a draft of its own
    infos = [i for i in items(f"/v1/apps/{asc.APP_ID}/appInfos") if i["attributes"]["appStoreState"] != "READY_FOR_SALE"]
    if len(infos) != 1:
        sys.exit(f"expected one draft of the app information, found {len(infos)}")
    parts += (("appInfoLocalizations", f"/v1/appInfos/{infos[0]['id']}/appInfoLocalizations",
               ("name", "subtitle", "privacyPolicyUrl"), "appInfo", ("appInfos", infos[0]["id"])),)
    # App information first: a language added there also appears in the version
    for kind, path, fields, parent, parent_ref in reversed(parts):
        for locale, text in texts.items():
            existing = {i["attributes"]["locale"]: i["id"] for i in items(path, limit="50")}
            values = {f: text[f] for f in fields}
            if locale in existing:
                update(kind, existing[locale], values)
            else:
                create(kind, values | {"locale": locale}, **{parent: parent_ref})
            print(kind, locale, "ok")
    notes = (HERE / "store/review_notes.txt").read_text().strip()
    detail = send("GET", f"/v1/appStoreVersions/{version['id']}/appStoreReviewDetail").get("data")
    if detail:
        update("appStoreReviewDetails", detail["id"], {"notes": notes})
    else:
        create("appStoreReviewDetails", {"notes": notes}, appStoreVersion=("appStoreVersions", version["id"]))
    print("review notes ok")


def upload(set_id: str, file: Path) -> str:
    """Reserve, send the parts, confirm: Apple's three steps for a picture."""
    data = file.read_bytes()
    shot = create("appScreenshots", {"fileName": file.name, "fileSize": len(data)}, appScreenshotSet=("appScreenshotSets", set_id))
    for part in shot["attributes"]["uploadOperations"]:
        request = urllib.request.Request(part["url"], method=part["method"], data=data[part["offset"]:part["offset"] + part["length"]],
                                         headers={h["name"]: h["value"] for h in part["requestHeaders"]})
        # Long uploads drop now and then; sending the same part again is harmless
        for attempt in range(4):
            try:
                urllib.request.urlopen(request, timeout=300).close()
                break
            except OSError:
                if attempt == 3:
                    raise
                time.sleep(3 * (attempt + 1))
    update("appScreenshots", shot["id"], {"uploaded": True, "sourceFileChecksum": hashlib.md5(data).hexdigest()})
    return shot["id"]


def put_screenshots(version: dict, folder: Path) -> None:
    locales = {i["attributes"]["locale"]: i["id"]
               for i in items(f"/v1/appStoreVersions/{version['id']}/appStoreVersionLocalizations", limit="50")}
    names = {"en-US": "en", "pl": "pl"} | LOCALES
    wanted = {(l, d): sorted((folder / f"{d}-{names[l]}").glob("*.png")) for l in names for d in DISPLAYS}
    if short := [k for k, files in wanted.items() if len(files) != 5]:
        sys.exit(f"not 5 pictures: {short}")
    for (locale, device), files in wanted.items():
        path = f"/v1/appStoreVersionLocalizations/{locales[locale]}/appScreenshotSets"
        sets = {s["attributes"]["screenshotDisplayType"]: s["id"] for s in items(path, limit="50")}
        set_id = sets.get(DISPLAYS[device]) or create(
            "appScreenshotSets", {"screenshotDisplayType": DISPLAYS[device]},
            appStoreVersionLocalization=("appStoreVersionLocalizations", locales[locale]))["id"]
        old = items(f"/v1/appScreenshotSets/{set_id}/appScreenshots", limit="50")
        sums = [hashlib.md5(f.read_bytes()).hexdigest() for f in files]
        if [o["attributes"]["sourceFileChecksum"] for o in old] == sums:
            print(locale, device, "already there")
            continue
        # A new draft starts with the live version's pictures. This only empties the draft's copy
        for o in old:
            send("DELETE", f"/v1/appScreenshots/{o['id']}")
        with ThreadPoolExecutor(3) as pool:
            ids = list(pool.map(lambda f: upload(set_id, f), files))
        # Sent side by side, so the order has to be set afterwards
        send("PATCH", f"/v1/appScreenshotSets/{set_id}/relationships/appScreenshots",
             {"data": [{"type": "appScreenshots", "id": i} for i in ids]})
        print(locale, device, len(ids), "sent", flush=True)


def put_leaderboards(version: dict) -> None:
    detail = send("GET", f"/v1/apps/{asc.APP_ID}/gameCenterDetail")["data"]
    path = f"/v1/gameCenterDetails/{detail['id']}/gameCenterLeaderboards"
    have = {b["attributes"]["vendorIdentifier"] for b in items(path, limit="50")}
    names = {"en-US": "Classic {0}×{0} High Score", "pl": "Klasyczny {0}×{0}: rekordy"}
    units = {"en-US": ("points", "point"), "pl": ("pkt", "pkt")}
    for size in (8, 10, 12):
        identifier = f"classic_highscore_{size}"
        if identifier in have:
            print(identifier, "already there")
            continue
        # The same rules as the existing 9×9 board
        board = create("gameCenterLeaderboards", {
            "referenceName": f"Classic {size}x{size}", "vendorIdentifier": identifier, "defaultFormatter": "INTEGER",
            "submissionType": "BEST_SCORE", "scoreSortType": "DESC"}, gameCenterDetail=("gameCenterDetails", detail["id"]))
        for locale, name in names.items():
            create("gameCenterLeaderboardLocalizations", {
                "locale": locale, "name": name.format(size), "formatterSuffix": units[locale][0],
                "formatterSuffixSingular": units[locale][1]}, gameCenterLeaderboard=("gameCenterLeaderboards", board["id"]))
        print(identifier, "created")


def put_build(version: dict, number: str) -> None:
    builds = items("/v1/builds", **{"filter[app]": asc.APP_ID, "filter[version]": number,
                                    "filter[preReleaseVersion.version]": version["attributes"]["versionString"]})
    if not builds or builds[0]["attributes"]["processingState"] != "VALID":
        sys.exit(f"build {number}: {builds[0]['attributes']['processingState'] if builds else 'not found'}")
    send("PATCH", f"/v1/appStoreVersions/{version['id']}/relationships/build", {"data": {"type": "builds", "id": builds[0]["id"]}})
    print("build", number, "chosen")


if __name__ == "__main__":
    if len(sys.argv) < 3 or sys.argv[2] not in ("texts", "screenshots", "leaderboards", "build"):
        sys.exit(__doc__)
    TOKEN = asc.make_token()
    target, step, rest = draft(sys.argv[1]), sys.argv[2], sys.argv[3:]
    if step == "texts":
        put_texts(target)
    elif step == "screenshots":
        put_screenshots(target, Path(rest[0]))
    elif step == "leaderboards":
        put_leaderboards(target)
    else:
        put_build(target, rest[0])
