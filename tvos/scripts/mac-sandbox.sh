#!/bin/bash
# Signs a Mac app for this and any other Mac without a certificate (ad hoc), inside the App Sandbox (Mac/GoatTV.entitlements).
# Usage: scripts/mac-sandbox.sh <GoatTV.app>
set -euo pipefail
cd "$(dirname "$0")/.."
APP="$1"
# Inside out: what the app carries first.
for f in "$APP"/Contents/Frameworks/* "$APP"/Contents/MacOS/*.dylib; do
    if [ -e "$f" ]; then codesign --force --sign - "$f"; fi
done
codesign --force --sign - --entitlements Mac/GoatTV.entitlements "$APP"
codesign --verify --deep --strict "$APP"
codesign -d --entitlements - --xml "$APP" 2>/dev/null | plutil -p - | grep -v "^[{}]"
