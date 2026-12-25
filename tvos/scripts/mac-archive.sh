#!/bin/bash
# Archives the Mac app for the App Store and TestFlight: for every Mac, with the TESTFLIGHT switch, unsigned, then ad hoc signed with its entitlements
# (App Sandbox), which the export keeps when it signs with the team's certificate. Ends by checking what Apple refuses.
# Used by testflight.yml, and by macos.yml (only: archive) to try the very same app without the store.
# Usage: scripts/mac-archive.sh [build number]   (from tvos/, with GoatTVMac.xcodeproj made and GoatShared built)
# CHIPS="arm64": only these processors.
set -euo pipefail
cd "$(dirname "$0")/.."
NUMBER="${1:-}"
CHIPS="${CHIPS:-arm64 x86_64}"
ARCHIVE=build/GoatTV.xcarchive
APP=$ARCHIVE/Products/Applications/GoatTV.app
mkdir -p build
MORE=()
[ -n "$NUMBER" ] && MORE=(CURRENT_PROJECT_VERSION="$NUMBER")

xcodebuild archive -project GoatTVMac.xcodeproj -scheme GoatTVMac -configuration Release \
    -destination 'generic/platform=macOS' -archivePath "$ARCHIVE" -derivedDataPath build/dd \
    CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" ARCHS="$CHIPS" ONLY_ACTIVE_ARCH=NO \
    'SWIFT_ACTIVE_COMPILATION_CONDITIONS=$(inherited) TESTFLIGHT' ${MORE[@]+"${MORE[@]}"} \
    2>&1 | tee build/archive.log | grep -E "error:|ARCHIVE (SUCCEEDED|FAILED)" || true
grep -q "ARCHIVE SUCCEEDED" build/archive.log

# Unsigned binaries carry no entitlements; the App Store signing keeps the ones it finds.
scripts/mac-sandbox.sh "$APP"

# What Apple looks at first.
BAD=0
check() { # <what> <found> <wanted>
    if [ "$2" = "$3" ]; then echo "ok    $1: $2"; else echo "WRONG $1: \"$2\", should be \"$3\""; BAD=1; fi
}
info() { /usr/libexec/PlistBuddy -c "Print :$1" "$APP/Contents/Info.plist" 2>/dev/null || true; }
sorted() { tr ' ' '\n' | sort | xargs; }
check "bundle ID" "$(info CFBundleIdentifier)" systems.thegoat.goattv
check "chips" "$(lipo -archs "$APP/Contents/MacOS/GoatTV" | sorted)" "$(echo "$CHIPS" | sorted)"
check "minimum macOS" "$(info LSMinimumSystemVersion)" 14.0
check "category" "$(info LSApplicationCategoryType)" public.app-category.entertainment
check "encryption question" "$(info ITSAppUsesNonExemptEncryption)" false
check "icon" "$([ -f "$APP/Contents/Resources/$(info CFBundleIconFile | sed 's/\.icns$//').icns" ] && echo there)" there
check "privacy manifest" "$([ -f "$APP/Contents/Resources/PrivacyInfo.xcprivacy" ] && echo there)" there
check "entitlements file left out of the app" "$(find "$APP" -name '*.entitlements' | wc -l | tr -d ' ')" 0
for f in "$APP"/Contents/Frameworks/*.framework; do
    [ -L "$f/Versions/Current" ] && [ -f "$f/Versions/Current/Resources/Info.plist" ] || { echo "WRONG layout of $(basename "$f")"; BAD=1; }
done
echo "version $(info CFBundleShortVersionString), build $(info CFBundleVersion), $(du -sh "$APP" | cut -f1)"
exit $BAD
