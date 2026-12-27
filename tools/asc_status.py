#!/usr/bin/env python3
"""Show the app's state in App Store Connect. Read-only: this script only sends GET requests.

Setup (both stay outside the public repository):
  ~/.appstoreconnect/private_keys/AuthKey_<KEY ID>.p8   the key, where Apple's own tools look for it too
  ~/.appstoreconnect/issuer_id                          one line: the Issuer ID shown above the keys

Needs the `cryptography` package. Run: python3 tools/asc_status.py
"""
import base64
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature

API = "https://api.appstoreconnect.apple.com"
APP_ID = "6759009763"
CONFIG = Path.home() / ".appstoreconnect"


def _b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def make_token() -> str:
    """Sign a short-lived ES256 token with the API key."""
    keys = sorted((CONFIG / "private_keys").glob("AuthKey_*.p8"))
    issuer_file = CONFIG / "issuer_id"
    if len(keys) != 1 or not issuer_file.exists():
        sys.exit(f"Need exactly one AuthKey_*.p8 (found {len(keys)}) and {issuer_file}. See the top of this file.")
    now = int(time.time())
    header = {"alg": "ES256", "kid": keys[0].stem.removeprefix("AuthKey_"), "typ": "JWT"}
    # Apple refuses tokens valid for more than 20 minutes
    claims = {"iss": issuer_file.read_text().strip(), "iat": now, "exp": now + 900, "aud": "appstoreconnect-v1"}
    unsigned = f"{_b64(json.dumps(header).encode())}.{_b64(json.dumps(claims).encode())}"
    key = serialization.load_pem_private_key(keys[0].read_bytes(), password=None)
    # JWT wants the two raw 32-byte numbers, not the DER structure OpenSSL produces
    r, s = decode_dss_signature(key.sign(unsigned.encode(), ec.ECDSA(hashes.SHA256())))
    return f"{unsigned}.{_b64(r.to_bytes(32, 'big') + s.to_bytes(32, 'big'))}"


def get(token: str, path: str, **params: str) -> list:
    """GET a resource. Returns its data as a list; a refusal is printed, so one gap doesn't hide the rest."""
    url = f"{API}{path}" + (f"?{urllib.parse.urlencode(params)}" if params else "")
    request = urllib.request.Request(url, headers={"Authorization": f"Bearer {token}"})
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            data = json.load(response).get("data") or []
    except urllib.error.HTTPError as error:
        body = error.read().decode(errors="replace")
        try:
            reason = "; ".join(e.get("detail") or e.get("title", "") for e in json.loads(body)["errors"])
        except (ValueError, KeyError):
            reason = body[:200]
        print(f"  ! {path}: {error.code} {reason}")
        if error.code == 401:
            sys.exit("The key was refused: check the Issuer ID and that the key is active.")
        return []
    return data if isinstance(data, list) else [data]


def show(item: dict, *names: str) -> None:
    """Print chosen attributes on one line, long texts shortened."""
    values = (f"{n}={str(item['attributes'].get(n))[:90]!r}" for n in names)
    print(f"  {item['id']}: " + ", ".join(values))


def main() -> None:
    token = make_token()
    app = f"/v1/apps/{APP_ID}"
    print("App")
    for a in get(token, app):
        show(a, "name", "bundleId", "primaryLocale")
    print("Versions")
    for v in get(token, f"{app}/appStoreVersions", limit="5"):
        show(v, "versionString", "appStoreState", "releaseType", "createdDate")
        for t in get(token, f"/v1/appStoreVersions/{v['id']}/appStoreVersionLocalizations"):
            show(t, "locale", "supportUrl", "keywords", "whatsNew")
            for s in get(token, f"/v1/appStoreVersionLocalizations/{t['id']}/appScreenshotSets"):
                shots = get(token, f"/v1/appScreenshotSets/{s['id']}/appScreenshots")
                print(f"    screenshots {s['attributes']['screenshotDisplayType']}: {len(shots)}")
    print("App information")
    for i in get(token, f"{app}/appInfos"):
        show(i, "appStoreState", "appStoreAgeRating")
        for t in get(token, f"/v1/appInfos/{i['id']}/appInfoLocalizations"):
            show(t, "locale", "name", "subtitle", "privacyPolicyUrl")
    print("Builds")
    for b in get(token, "/v1/builds", **{"filter[app]": APP_ID, "sort": "-uploadedDate", "limit": "5"}):
        show(b, "version", "processingState", "uploadedDate", "expired")
    print("In-app purchases")
    for p in get(token, f"{app}/inAppPurchasesV2", limit="50"):
        show(p, "productId", "name", "state")
    print("Game Center leaderboards")
    for g in get(token, f"{app}/gameCenterDetail"):
        for board in get(token, f"/v1/gameCenterDetails/{g['id']}/gameCenterLeaderboards", limit="50"):
            show(board, "vendorIdentifier", "referenceName", "archived")


if __name__ == "__main__":
    main()
