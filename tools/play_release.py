#!/usr/bin/env python3
"""Fill in the Google Play page of Stack & Blast and upload builds as drafts.

    PLAY_KEY_FILE=service-account.json python3 tools/play_release.py check
    PLAY_KEY_FILE=... python3 tools/play_release.py texts
    PLAY_KEY_FILE=... python3 tools/play_release.py pictures DIR    (DIR/graphics and DIR/android-<lang>)
    PLAY_KEY_FILE=... python3 tools/play_release.py bundle FILE.aab
    PLAY_KEY_FILE=... python3 tools/play_release.py production VERSION_CODE

Every step can be repeated. A bundle becomes a DRAFT on the internal test track, and `production` only makes a
DRAFT for the public: rolling out either of them stays a decision made by a person in Play Console.
Needs only Python and openssl. Never commit the key file.
"""
import base64
import json
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

HERE = Path(__file__).parent
PACKAGE = "com.piotrgebski.stackandblast"
HOST = "https://androidpublisher.googleapis.com"
APP = f"/androidpublisher/v3/applications/{PACKAGE}"
# Google Play language → our language. Both Spanish stores get the same text, as at Apple
LOCALES = {"en-US": "en-US", "pl-PL": "pl", "de-DE": "de", "es-ES": "es", "es-419": "es", "fr-FR": "fr", "it-IT": "it",
           "ja-JP": "ja", "ko-KR": "ko", "pt-BR": "pt-BR", "zh-CN": "zh-Hans"}
TOKEN = ""


def sign_in() -> str:
    """Exchange the service account's key for an access token (valid for an hour)."""
    key = json.loads(Path(os.environ["PLAY_KEY_FILE"]).expanduser().read_text())

    def b64(data: bytes) -> bytes:
        return base64.urlsafe_b64encode(data).rstrip(b"=")

    now = int(time.time())
    claims = {"iss": key["client_email"], "aud": key["token_uri"], "iat": now, "exp": now + 3600,
              "scope": "https://www.googleapis.com/auth/androidpublisher"}
    unsigned = b64(b'{"alg":"RS256","typ":"JWT"}') + b"." + b64(json.dumps(claims).encode())
    # openssl reads keys only from files: this one is private to the user and gone right after signing
    with tempfile.NamedTemporaryFile() as file:
        file.write(key["private_key"].encode())
        file.flush()
        signature = subprocess.run(["openssl", "dgst", "-sha256", "-sign", file.name], input=unsigned,
                                   capture_output=True, check=True).stdout
    form = {"grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer", "assertion": (unsigned + b"." + b64(signature)).decode()}
    with urllib.request.urlopen(key["token_uri"], urllib.parse.urlencode(form).encode(), timeout=60) as response:
        return json.load(response)["access_token"]


def send(method: str, path: str, body: dict | bytes | None = None, kind: str = "application/json") -> dict:
    """One API request. Any refusal stops the script with Google's explanation; an unfinished edit changes nothing."""
    data = json.dumps(body).encode() if isinstance(body, dict) else body
    request = urllib.request.Request(HOST + path, method=method, data=data,
                                     headers={"Authorization": f"Bearer {TOKEN}", "Content-Type": kind})
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            raw = response.read()
            return json.loads(raw) if raw else {}
    except urllib.error.HTTPError as error:
        sys.exit(f"{method} {path}: {error.code}\n{error.read().decode(errors='replace')[:1500]}")


def listings() -> dict[str, dict]:
    """The page in every language: the App Store description with Google's own short description."""
    apple = json.loads((HERE / "store/texts.json").read_text())
    play = json.loads((HERE / "store/play.json").read_text())
    pages = {}
    for locale, ours in LOCALES.items():
        text = apple.get(ours) or json.loads((HERE / f"translations/{ours}.json").read_text())["store"]
        page = {"language": locale, "title": apple["en-US"]["name"], "shortDescription": play[ours]["shortDescription"],
                "fullDescription": text["description"]}
        for field, limit in {"title": 30, "shortDescription": 80, "fullDescription": 4000}.items():
            if len(page[field]) > limit:
                sys.exit(f"{locale}: {field} has {len(page[field])} characters, the limit is {limit}")
        pages[locale] = page
    return pages


def release_notes() -> list[dict[str, str]]:
    """What's new, separate from the App Store's: the two stores don't always come from the same version."""
    play = json.loads((HERE / "store/play.json").read_text())
    notes = [{"language": locale, "text": play[ours]["whatsNew"]} for locale, ours in LOCALES.items()]
    if long := [n["language"] for n in notes if len(n["text"]) > 500]:
        sys.exit(f"what's new is longer than Google's 500 characters: {long}")
    return notes


def texts(edit: str) -> None:
    # Shown to everybody on the store page: the same address as on the website
    send("PUT", f"{edit}/details", {"defaultLanguage": "en-US", "contactEmail": "contact@gebski.cloud",
                                    "contactWebsite": "https://stackandblast.gebski.cloud/"})
    for locale, page in listings().items():
        send("PUT", f"{edit}/listings/{locale}", page)
        print("text", locale)


def pictures(edit: str, folder: Path) -> None:
    """Icon and banner for the default language (the others inherit them), screenshots for every language."""
    def upload(locale: str, kind: str, files: list[Path]) -> None:
        # Start from nothing, or a repeated run would add the same pictures twice
        send("DELETE", f"{edit}/listings/{locale}/{kind}")
        for file in files:
            send("POST", f"/upload{edit}/listings/{locale}/{kind}?uploadType=media", file.read_bytes(), "image/png")
        print("pictures", locale, kind, len(files))

    upload("en-US", "icon", [folder / "graphics/icon.png"])
    upload("en-US", "featureGraphic", [folder / "graphics/feature.png"])
    for locale, ours in LOCALES.items():
        files = sorted((folder / f"android-{'en' if ours == 'en-US' else ours}").glob("*.png"))
        if files:
            upload(locale, "phoneScreenshots", files)
        else:
            print("no pictures for", locale, "- it shows the English ones")


def bundle(edit: str, file: Path) -> None:
    code = send("POST", f"/upload{edit}/bundles?uploadType=media", file.read_bytes(), "application/octet-stream")["versionCode"]
    send("PUT", f"{edit}/tracks/internal", {"track": "internal", "releases": [{"versionCodes": [str(code)], "status": "draft"}]})
    print("bundle", code, "is a draft on the internal test track")


def production(edit: str, code: str) -> None:
    """Draft for the public from a bundle that is already uploaded."""
    release = {"versionCodes": [code], "status": "draft", "releaseNotes": release_notes()}
    send("PUT", f"{edit}/tracks/production", {"track": "production", "releases": [release]})
    print("version", code, "is a draft on the production track")


def main() -> None:
    global TOKEN
    if len(sys.argv) < 2 or sys.argv[1] not in ("check", "texts", "pictures", "bundle", "production"):
        sys.exit(__doc__)
    step = sys.argv[1]
    TOKEN = sign_in()
    edit = f"{APP}/edits/{send('POST', f'{APP}/edits', {})['id']}"
    if step == "check":
        print(json.dumps({"tracks": send("GET", f"{edit}/tracks"), "details": send("GET", f"{edit}/details")}, indent=1))
        for page in send("GET", f"{edit}/listings").get("listings", []):
            counts = {k: len(send("GET", f"{edit}/listings/{page['language']}/{k}").get("images", []))
                      for k in ("icon", "featureGraphic", "phoneScreenshots")}
            print(page["language"], "|", page.get("title"), "|", page.get("shortDescription"), "|",
                  len(page.get("fullDescription", "")), "|", counts)
        send("DELETE", edit)
        return
    if step == "texts":
        texts(edit)
    elif step == "pictures":
        pictures(edit, Path(sys.argv[2]))
    elif step == "production":
        production(edit, sys.argv[2])
    else:
        bundle(edit, Path(sys.argv[2]))
    send("POST", f"{edit}:commit")
    print("saved")


if __name__ == "__main__":
    main()
