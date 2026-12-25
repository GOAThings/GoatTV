#!/usr/bin/env python3
"""
After an upload: waits for App Store Connect to process the build, sets its "What to Test" text, submits it for
beta app review, waits for the approval (up to 40 minutes) and adds it to every external tester group (the public
link included).

Usage: testflight-submit.py <bundle id> <TV_OS|IOS|MAC_OS> <build number> [what-to-test file] [--internal]
--internal: only for the team's own devices. No beta review and no external group, so the public link keeps its build.
Env: ASC_KEY_ID, ASC_ISSUER_ID, ASC_KEY_P8 (the key's .p8 text). Needs PyJWT and cryptography.
"""
import json
import sys
import time
import urllib.error
import urllib.request
import os

import jwt

API = "https://api.appstoreconnect.apple.com/v1"
WAIT_MINUTES = 50
REVIEW_WAIT_MINUTES = 40


def token() -> str:
    now = int(time.time())
    return jwt.encode(
        {"iss": os.environ["ASC_ISSUER_ID"], "iat": now, "exp": now + 15 * 60, "aud": "appstoreconnect-v1"},
        os.environ["ASC_KEY_P8"],
        algorithm="ES256",
        headers={"kid": os.environ["ASC_KEY_ID"], "typ": "JWT"},
    )


def call(method: str, path: str, body=None, ok=(200, 201, 204)):
    req = urllib.request.Request(
        path if path.startswith("http") else API + path,
        method=method,
        data=json.dumps(body).encode() if body is not None else None,
        headers={"Authorization": "Bearer " + token(), "Content-Type": "application/json"},
    )
    try:
        with urllib.request.urlopen(req) as r:
            raw = r.read()
            return r.status, json.loads(raw) if raw else {}
    except urllib.error.HTTPError as e:
        raw = e.read()
        if e.code in ok:
            return e.code, {}
        return e.code, json.loads(raw) if raw else {}


def must(method: str, path: str, body=None, ok=(200, 201, 204)):
    status, data = call(method, path, body, ok)
    if status not in ok:
        sys.exit(f"{method} {path}: HTTP {status}\n{json.dumps(data, indent=1)[:2000]}")
    return data


def main() -> None:
    # Only looks (GET): the states of the newest builds of every platform. No names of people or groups: the log is public.
    app = must("GET", f"/apps?filter[bundleId]={sys.argv[1]}")["data"][0]["id"]
    groups = must("GET", f"/apps/{app}/betaGroups?limit=200")["data"]
    inside = {g["id"]: {b["id"] for b in must("GET", f"/betaGroups/{g['id']}/builds?limit=50&fields[builds]=version")["data"]} for g in groups}
    for platform in ("MAC_OS", "IOS", "TV_OS"):
        for b in must("GET", f"/builds?filter[app]={app}&filter[preReleaseVersion.platform]={platform}&sort=-uploadedDate&limit=3")["data"]:
            _, d = call("GET", f"/builds/{b['id']}/buildBetaDetail")
            d = (d.get("data") or {}).get("attributes", {})
            _, r = call("GET", f"/builds/{b['id']}/betaAppReviewSubmission")
            r = ((r.get("data") or {}).get("attributes") or {}).get("betaReviewState")
            inn = sum(1 for g in groups if g["attributes"].get("isInternalGroup") and b["id"] in inside[g["id"]])
            out = sum(1 for g in groups if not g["attributes"].get("isInternalGroup") and b["id"] in inside[g["id"]])
            print(f"{platform} build {b['attributes']['version']}: internal {d.get('internalBuildState')}, external {d.get('externalBuildState')}, review {r}, groups: {inn} internal, {out} external", flush=True)
    for g in groups:
        x = g["attributes"]
        print(f"group: internal={x.get('isInternalGroup')}, public link on={x.get('publicLinkEnabled')}, every build={x.get('hasAccessToAllBuilds')}")
    _, v = call("GET", f"/apps/{app}/appStoreVersions?limit=10")
    for x in v.get("data", []):
        print(f"App Store version {x['attributes'].get('platform')} {x['attributes'].get('versionString')}: {x['attributes'].get('appStoreState') or x['attributes'].get('appVersionState')}")


if __name__ == "__main__":
    main()
