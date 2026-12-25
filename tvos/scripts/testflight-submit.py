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
    internal_only = "--internal" in sys.argv
    args = [a for a in sys.argv[1:] if a != "--internal"]
    bundle, platform, number = args[0], args[1], args[2]
    notes = open(args[3], encoding="utf-8").read().strip()[:4000] if len(args) > 3 else ""

    apps = must("GET", f"/apps?filter[bundleId]={bundle}")["data"]
    if not apps:
        sys.exit(f"No app with bundle ID {bundle}")
    app = apps[0]["id"]

    # The build shows up a few minutes after the upload, then processes (usually 5–20 minutes).
    build = None
    deadline = time.time() + WAIT_MINUTES * 60
    while time.time() < deadline:
        found = must(
            "GET",
            f"/builds?filter[app]={app}&filter[version]={number}&filter[preReleaseVersion.platform]={platform}&limit=1",
        )["data"]
        state = found[0]["attributes"]["processingState"] if found else "NOT YET VISIBLE"
        print(f"Build {number} ({platform}): {state}", flush=True)
        if state == "VALID":
            build = found[0]
            break
        if state in ("FAILED", "INVALID"):
            sys.exit(f"Build {number} is {state} in App Store Connect")
        time.sleep(30)
    if build is None:
        sys.exit(f"Build {number} was not processed within {WAIT_MINUTES} minutes")
    build_id = build["id"]

    if notes:
        locs = must("GET", f"/builds/{build_id}/betaBuildLocalizations")["data"]
        en = next((l for l in locs if l["attributes"]["locale"].startswith("en")), None)
        if en:
            must("PATCH", f"/betaBuildLocalizations/{en['id']}",
                 {"data": {"type": "betaBuildLocalizations", "id": en["id"], "attributes": {"whatsNew": notes}}})
        else:
            must("POST", "/betaBuildLocalizations", {"data": {
                "type": "betaBuildLocalizations",
                "attributes": {"locale": "en-US", "whatsNew": notes},
                "relationships": {"build": {"data": {"type": "builds", "id": build_id}}},
            }})
        print("What to Test set")

    if internal_only:
        internal = [g for g in must("GET", f"/apps/{app}/betaGroups?limit=200")["data"] if g["attributes"].get("isInternalGroup")]
        if not internal:
            sys.exit("No internal tester group: the build is processed, but nobody can install it")
        for g in internal:
            a = g["attributes"]
            if a.get("hasAccessToAllBuilds"):
                print(f"Internal group \"{a.get('name')}\" gets every build")
                continue
            status, data = call("POST", f"/betaGroups/{g['id']}/relationships/builds", {"data": [{"type": "builds", "id": build_id}]})
            if status not in (200, 201, 204, 409):
                sys.exit(f"Adding to group \"{a.get('name')}\": HTTP {status}\n{json.dumps(data, indent=1)[:2000]}")
            print(f"Added to internal group \"{a.get('name')}\"")
        _, detail = call("GET", f"/builds/{build_id}/buildBetaDetail")
        a = (detail.get("data") or {}).get("attributes", {})
        print(f"Internal: {a.get('internalBuildState')}, external: {a.get('externalBuildState')}. Not submitted for beta review")
        return

    # A rerun: the build may already be waiting for (or through) review.
    _, existing = call("GET", f"/builds/{build_id}/betaAppReviewSubmission")
    if existing.get("data"):
        state = existing["data"]["attributes"].get("betaReviewState")
        print(f"Already submitted for beta app review ({state})")
        status, data = 0, {}
    else:
        status, data = call("POST", "/betaAppReviewSubmissions", {"data": {
            "type": "betaAppReviewSubmissions",
            "relationships": {"build": {"data": {"type": "builds", "id": build_id}}},
        }})
    if status == 0:
        pass
    elif status == 201:
        print("Submitted for beta app review")
    elif status == 409:
        print("Already submitted for beta app review: " + "; ".join(e.get("detail", "") for e in data.get("errors", [])))
    else:
        sys.exit(f"Beta review submission: HTTP {status}\n{json.dumps(data, indent=1)[:2000]}")

    # Apple only lets a build into an external group once review has approved it (before that: HTTP 404). Review
    # usually takes minutes; if it takes longer, testflight-submit.yml adds it later.
    deadline = time.time() + REVIEW_WAIT_MINUTES * 60
    while True:
        _, detail = call("GET", f"/builds/{build_id}/buildBetaDetail")
        external = (detail.get("data") or {}).get("attributes", {}).get("externalBuildState")
        print(f"External testing state: {external}", flush=True)
        if external in ("BETA_APPROVED", "READY_FOR_BETA_TESTING", "IN_BETA_TESTING"):
            break
        if external == "BETA_REJECTED":
            sys.exit("Beta app review rejected the build: see App Store Connect")
        if time.time() > deadline:
            print(f"Not approved within {REVIEW_WAIT_MINUTES} minutes: run the \"TestFlight submit\" workflow for build "
                  f"{number} once Apple approves it, to add it to the tester groups.")
            return
        time.sleep(60)
    groups = must("GET", f"/apps/{app}/betaGroups?limit=200")["data"]
    external = [g for g in groups if not g["attributes"].get("isInternalGroup")]
    if not external:
        print("No external tester groups")
    for g in external:
        a = g["attributes"]
        _, inside = call("GET", f"/betaGroups/{g['id']}/builds?limit=50&fields[builds]=version")
        if any(b["id"] == build_id for b in inside.get("data", [])):
            print(f"Already in group \"{a.get('name')}\"")
            continue
        status, data = call("POST", f"/betaGroups/{g['id']}/relationships/builds", {"data": [{"type": "builds", "id": build_id}]})
        if status == 404:
            # The same link from the build's side.
            status, data = call("POST", f"/builds/{build_id}/relationships/betaGroups", {"data": [{"type": "betaGroups", "id": g["id"]}]})
        if status not in (200, 201, 204):
            sys.exit(f"Adding to group \"{a.get('name')}\": HTTP {status}\n{json.dumps(data, indent=1)[:2000]}")
        print(f"Added to group \"{a.get('name')}\"")


if __name__ == "__main__":
    main()
