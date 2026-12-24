#!/bin/bash
# As páginas da app num iPad (simulador), ao alto e deitado, com a lista de demonstração: para ver se uma mudança nos
# ficheiros partilhados lhe tocou, tiradas a duas versões e comparadas (ver .github/workflows/iphone.yml).
# Uso: scripts/ipad-pictures.sh <GoatTV.app do simulador> <pasta das imagens>
set -u
cd "$(dirname "$0")/.."
APP="$1"
OUT="$2"
TOOL=build/mac-window
ID=cc.slokker.goattv.phone
LIST=http://127.0.0.1:8765/demo.m3u
mkdir -p "$OUT" build/demo
[ -x "$TOOL" ] || xcrun swiftc -O scripts/mac-window.swift -o "$TOOL" || exit 1
osascript -e 'set volume output muted true' 2>/dev/null

if ! curl -s -o /dev/null "$LIST"; then
    cp -R UITests/Demo/. build/demo/
    python3 UITests/Demo/make-guide.py build/demo
    (cd build/demo && nohup python3 -m http.server 8765 --bind 127.0.0.1 >/dev/null 2>&1 &)
fi

SIM=$(xcrun simctl list devices available | grep -E '^ *iPad \(A16\)|^ *iPad Air' | head -1 | sed -E 's/.*\(([0-9A-F-]{36})\).*/\1/')
xcrun simctl boot "$SIM" 2>/dev/null
xcrun simctl bootstatus "$SIM" -b >/dev/null
xcrun simctl status_bar "$SIM" override --time 9:41 --batteryState charged --batteryLevel 100
open -a Simulator --args -CurrentDeviceUDID "$SIM"
sleep 5
xcrun simctl uninstall "$SIM" $ID 2>/dev/null
xcrun simctl install "$SIM" "$APP"

shot() { xcrun simctl io "$SIM" screenshot "$OUT/$1.png" >/dev/null 2>&1 || echo "!! no picture $1"; }
start() {
    xcrun simctl terminate "$SIM" $ID 2>/dev/null
    xcrun simctl launch "$SIM" $ID -UITestPlaylist "$LIST" "$@" >/dev/null
}

for side in tall wide; do
    start; sleep 20; shot "$side-home"
    # (O simulador pergunta se abre o link nesta app.)
    xcrun simctl openurl "$SIM" "goattv://play?name=Lumen%20Cinema"
    sleep 3
    "$TOOL" tap Simulator Open 2>/dev/null
    sleep 14; shot "$side-channel"
    for page in guide favorites search menu; do
        start -PhoneTab $page; sleep 12; shot "$side-$page"
    done
    # ⌘← no Simulador: deita o iPad.
    [ $side = tall ] && { open -a Simulator; sleep 1; "$TOOL" key 123 cmd; sleep 3; }
done
ls -la "$OUT"
