#!/bin/bash
# A app do iPad e do iPhone no simulador, com a lista de demonstração: os testes de interface (UITests/PhoneUITests.swift) usam-na com o
# dedo, como uma pessoa, e guardam uma imagem de cada passo. Depois, as páginas do iPhone de duas versões, para ver se alguma mudança lhes
# tocou. Falha se um toque não fizer o que devia ou se o vídeo não andar.
# Uso: scripts/phone-pictures.sh <pasta das imagens> [<GoatTV.app da outra versão>]
# PARTS="ipad iphone compare": o que fazer. (A app e os testes já estão compilados em build/sim, ver .github/workflows/iphone.yml.)
set -u
cd "$(dirname "$0")/.."
mkdir -p "$1" build/demo/scenes
OUT="$(cd "$1" && pwd)"; BEFORE="${2:-}"
NOW=build/sim/Build/Products/Debug-iphonesimulator/GoatTV.app
ID=cc.slokker.goattv.phone
FAILED=0
osascript -e 'set volume output muted true' 2>/dev/null

part() { [[ " ${PARTS:-ipad iphone compare} " == *" $1 "* ]]; }
note() { echo "== $*"; }
bad() { echo "!! $*"; FAILED=1; }

# A lista, com imagens nos programas.
xcrun swiftc -O scripts/mac-window.swift -o build/mac-window || exit 1
cp -R UITests/Demo/. build/demo/
build/mac-window scenes build/demo/scenes
python3 UITests/Demo/make-guide.py build/demo && python3 scripts/demo-pictures.py build/demo scenes
(cd build/demo && exec python3 -m http.server 8765 --bind 127.0.0.1 >/dev/null 2>&1) &
SERVER=$!
trap 'kill $SERVER 2>/dev/null' EXIT

# O primeiro aparelho destes que o Xcode tiver, ligado.
SIM=""
device() { # <expressão do nome>
    [ -n "$SIM" ] && xcrun simctl shutdown "$SIM" 2>/dev/null
    SIM=$(xcrun simctl list devices available | grep -E "$1" | head -1 | sed -E 's/.*\(([0-9A-F-]{36})\).*/\1/')
    [ -n "$SIM" ] || { bad "no device $1"; return 1; }
    xcrun simctl boot "$SIM" 2>/dev/null
    xcrun simctl bootstatus "$SIM" -b >/dev/null
    xcrun simctl status_bar "$SIM" override --time 9:41 --batteryState charged --batteryLevel 100
    xcrun simctl ui "$SIM" appearance dark
}

# Os testes de uma classe, neste aparelho.
try() { # <classe> <pasta das imagens>
    note "$1"
    mkdir -p "$OUT/$2"
    TEST_RUNNER_SHOTS="$OUT/$2" xcodebuild -project GoatTVPhone.xcodeproj -scheme GoatTV -configuration Debug -destination "platform=iOS Simulator,id=$SIM" \
        -derivedDataPath build/sim -clonedSourcePackagesDirPath build/packages -only-testing:"GoatTVPhoneUITests/$1" test-without-building 2>&1 |
        tee "build/$1.log" | grep -E "error: -|^== |Test Case .*(passed|failed)|TEST (EXECUTE )?(SUCCEEDED|FAILED)"
    grep -qE "TEST (EXECUTE )?SUCCEEDED" "build/$1.log" || bad "$1"
}

# As páginas que se abrem só com um argumento.
pages() { # <app> <pasta>
    mkdir -p "$OUT/$2"
    xcrun simctl uninstall "$SIM" $ID 2>/dev/null
    xcrun simctl install "$SIM" "$1"
    for page in tv guide favorites search menu recordings; do
        xcrun simctl terminate "$SIM" $ID 2>/dev/null
        xcrun simctl launch "$SIM" $ID -UITestPlaylist http://127.0.0.1:8765/demo.m3u -PhoneTab $page >/dev/null || bad "the app does not open ($2, $page)"
        sleep 18
        # (A grelha só dá pelo guia que chega no minuto seguinte.)
        [ $page = guide ] && sleep $((65 - 10#$(date +%S)))
        xcrun simctl io "$SIM" screenshot "$OUT/$2/$page.png" >/dev/null 2>&1 || bad "no picture $2/$page"
    done
}

part ipad && device '^ *iPad (Air 11|Pro 11|\(A16\))' && try PadTests ipad
part iphone && device '^ *iPhone 1[67]' && try PhoneTests iphone
if part compare && [ -n "$BEFORE" ] && device '^ *iPhone 1[67]'; then
    note "iPhone pages, before and now"
    pages "$BEFORE" iphone-before
    pages "$NOW" iphone-now
    for page in tv guide favorites search menu recordings; do
        note "iPhone $page: $(build/mac-window diff "$OUT/iphone-before/$page.png" "$OUT/iphone-now/$page.png") % changed"
    done
fi
ls -R "$OUT" | head -160
exit $FAILED
