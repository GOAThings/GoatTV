#!/bin/bash
# As páginas da app num iPad (simulador), ao alto e deitado, com a lista de demonstração: as mesmas imagens de duas versões,
# para ver se uma mudança nos ficheiros partilhados lhe tocou (ver .github/workflows/iphone.yml).
# Uso: scripts/ipad-pictures.sh <pasta das imagens> <nome>=<GoatTV.app do simulador> [<nome>=<outra>]
set -u
cd "$(dirname "$0")/.."
OUT="$1"
shift
TOOL=build/mac-window
ID=cc.slokker.goattv.phone
LIST=http://127.0.0.1:8765/demo.m3u
mkdir -p "$OUT" build/demo
xcrun swiftc -O scripts/mac-window.swift -o "$TOOL" || exit 1
osascript -e 'set volume output muted true' 2>/dev/null

cp -R UITests/Demo/. build/demo/
python3 UITests/Demo/make-guide.py build/demo
(cd build/demo && exec python3 -m http.server 8765 --bind 127.0.0.1 >/dev/null 2>&1) &
trap 'kill $! 2>/dev/null' EXIT

SIM=$(xcrun simctl list devices available | grep -E '^ *iPad \(A16\)|^ *iPad Air' | head -1 | sed -E 's/.*\(([0-9A-F-]{36})\).*/\1/')
xcrun simctl boot "$SIM" 2>/dev/null
xcrun simctl bootstatus "$SIM" -b >/dev/null
xcrun simctl status_bar "$SIM" override --time 9:41 --batteryState charged --batteryLevel 100
open -a Simulator --args -CurrentDeviceUDID "$SIM"
sleep 10

start() {
    xcrun simctl terminate "$SIM" $ID 2>/dev/null
    xcrun simctl launch "$SIM" $ID -UITestPlaylist "$LIST" "$@" >/dev/null
}

# Um toque no que tem este texto (o Simulador diz ao Mac o que a app mostra); espera por ele uns segundos.
tap() {
    open -a Simulator
    for _ in $(seq 10); do "$TOOL" tap Simulator "$1" 2>/dev/null && return; sleep 1; done
    echo "!! \"$1\" is not on screen"
}

pages() { # <pasta> <ao alto ou deitado>
    shot() { xcrun simctl io "$SIM" screenshot "$OUT/$1.png" >/dev/null 2>&1 || echo "!! no picture $1"; }
    start; sleep 20; shot "$1/$2-home"
    tap Watch; sleep 14; shot "$1/$2-channel"
    for page in guide favorites search menu; do
        start -PhoneTab $page; sleep 12
        # (A grelha só dá pelo guia que chega no minuto seguinte.)
        [ $page = guide ] && sleep $((65 - 10#$(date +%S)))
        shot "$1/$2-$page"
    done
}

for side in tall wide; do
    for version in "$@"; do
        mkdir -p "$OUT/${version%%=*}"
        xcrun simctl uninstall "$SIM" $ID 2>/dev/null
        xcrun simctl install "$SIM" "${version#*=}"
        pages "${version%%=*}" $side
    done
    # ⌘← no Simulador: deita o iPad.
    [ $side = tall ] && { open -a Simulator; sleep 1; "$TOOL" key 123 cmd; sleep 3; }
done
ls -R "$OUT"
