#!/bin/bash
# Signs the archived Mac app for the App Store with the team's App Store Connect key, as cloud-managed signing does (this Mac holds no certificate).
#   upload   sends it to TestFlight
#   export   stops before that: makes the signed .pkg here and checks it. It still asks Apple for the certificates and the profile.
# Never prints the key. Env: TEAM, KEY_ID, ISSUER, KEY_P8.
# Usage: scripts/mac-export.sh upload|export
set -uo pipefail
cd "$(dirname "$0")/.."
WHAT="${1:?upload or export}"
KEY="${RUNNER_TEMP:-/tmp}/AuthKey_$KEY_ID.p8"
trap 'rm -f "$KEY"' EXIT
printf '%s\n' "$KEY_P8" > "$KEY"
cat > build/ExportOptions.plist <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>method</key><string>app-store-connect</string>
  <key>destination</key><string>$WHAT</string>
  <key>teamID</key><string>$TEAM</string>
  <key>signingStyle</key><string>automatic</string>
  <key>uploadSymbols</key><true/>
  <key>manageAppVersionAndBuildNumber</key><false/>
</dict></plist>
PLIST
# (Everybody can read the log of a public repository: no names of people, teams or addresses in it.)
nameless() { sed -E 's/(Distribution|Installer|Application|Development|Developer|team|Team): [^"(]*(\([A-Z0-9]{10}\))?/\1: … /g; s/[[:alnum:]._%+-]+@[[:alnum:].-]+/…@…/g'; }
xcodebuild -exportArchive -archivePath build/GoatTV.xcarchive -exportOptionsPlist build/ExportOptions.plist \
    -exportPath build/export -allowProvisioningUpdates \
    -authenticationKeyPath "$KEY" -authenticationKeyID "$KEY_ID" -authenticationKeyIssuerID "$ISSUER" \
    2>&1 | nameless > build/export.log
grep -vE "^\s*$" build/export.log | tail -40

if grep -qE "EXPORT SUCCEEDED|Upload succeeded|Uploaded" build/export.log; then
    if [ "$WHAT" = export ]; then
        PKG=$(ls build/export/*.pkg | head -1)
        ls -la "$PKG"
        pkgutil --check-signature "$PKG" | grep -E "Status|Installer|Distribution" | nameless
    fi
    exit 0
fi

# What Xcode writes only to its own logs.
find /var/folders -path "*IDEDistribution*" -name "*.log" 2>/dev/null | while read -r log; do
    grep -hiE "error|denied|not authorized|no signing|no profiles|installer" "$log" | cut -c1-400 | sort -u | tail -15
done | nameless | sort -u | head -40

# In plain words, for whoever reads the run.
say() { echo "::error title=GoatTV for Mac was not $([ "$WHAT" = upload ] && echo uploaded || echo signed)::$1"; }
if grep -qiE "installer" build/export.log; then
    say "Apple did not let the key make the second certificate a Mac app needs, \"Mac Installer Distribution\". The Account Holder makes it once by hand: developer.apple.com, Certificates, +, Mac Installer Distribution. Then it goes into this workflow as a secret."
elif grep -qiE "cloud signing permission|not authorized|forbidden|status code (401|403)" build/export.log; then
    say "The App Store Connect key is not allowed to sign. It needs the Admin role."
elif grep -qiE "no profiles|provisioning profile" build/export.log; then
    say "Apple did not make a provisioning profile for the Mac app with this key. The lines above say why."
elif grep -qiE "application records|app record|platform" build/export.log; then
    say "App Store Connect does not know GoatTV as a Mac app yet: App Store Connect, GoatTV, Add Platform, macOS."
else
    say "The lines above say why."
fi
exit 1
