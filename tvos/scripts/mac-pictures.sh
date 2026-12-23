#!/bin/bash
# Abre a app do Mac com a lista de demonstração (UITests/Demo) e guarda imagens dela em build/shots, com um canal a dar.
# Falha se a app não abrir, se fechar sozinha ou se o vídeo não andar. Só com a versão de testes (Debug): é a única que
# aceita a lista na linha de comandos.
# Uso: scripts/mac-pictures.sh <GoatTV.app>
set -u
cd "$(dirname "$0")/.."
APP="$(cd "$1" && pwd)"
SHOTS=build/shots
TOOL=build/mac-window
LIST=http://127.0.0.1:8765/demo.m3u
FAILED=0
mkdir -p "$SHOTS" build/demo

note() { echo "== $*"; }
bad() { echo "!! $*"; FAILED=1; }

xcrun swiftc -O scripts/mac-window.swift -o "$TOOL" || exit 1
cp -R UITests/Demo/. build/demo/
python3 UITests/Demo/make-guide.py build/demo
(cd build/demo && exec python3 -m http.server 8765 --bind 127.0.0.1 >/dev/null 2>&1) &
SERVER=$!
trap 'kill $SERVER 2>/dev/null; pkill -x GoatTV 2>/dev/null' EXIT
osascript -e 'set volume output muted true' 2>/dev/null

# Fecha a que estiver aberta e abre outra com estes argumentos; espera pela janela.
start() {
    pkill -x GoatTV 2>/dev/null && sleep 1
    open -n -a "$APP" --args -UITestPlaylist "$LIST" -ApplePersistenceIgnoreState YES "$@"
    for _ in $(seq 60); do
        "$TOOL" id GoatTV >/dev/null 2>&1 && return 0
        sleep 0.5
    done
    bad "no window after 30 s ($*)"
    return 1
}

alive() { pgrep -x GoatTV >/dev/null || bad "the app is not running any more ($1)"; }

shot() {
    alive "$1"
    local id
    id=$("$TOOL" id GoatTV) || return
    screencapture -x -o -l"$id" "$SHOTS/$1.png" || bad "no picture $1"
}

note "home"
start && sleep 14
"$TOOL" list GoatTV
shot 01-home
screencapture -x "$SHOTS/00-desktop.png"

note "channel"
open -a "$APP" "goattv://play?name=Lumen%20Cinema"
sleep 14
shot 02-channel-a
sleep 4
shot 02-channel-b
CPU=$(ps -A -o %cpu=,comm= | grep "/GoatTV$" | head -1)
note "cpu with a channel playing: $CPU"
# O vídeo está à direita do menu, em cima: tem de mudar de uma imagem para a outra.
if [ -f "$SHOTS/02-channel-b.png" ]; then
    MOVED=$("$TOOL" diff "$SHOTS/02-channel-a.png" "$SHOTS/02-channel-b.png" 260 80 500 300)
    note "video changed: $MOVED %"
    [ "$MOVED" -ge 5 ] || bad "the video is not moving"
fi

for page in guide favorites recordings search menu; do
    note "$page"
    start -PhoneTab $page && sleep 10
    shot "03-$page"
done

log show --last 10m --info --style compact --predicate 'subsystem == "cc.slokker.goattv"' > "$SHOTS/app.log" 2>/dev/null
cp ~/Library/Logs/DiagnosticReports/GoatTV* "$SHOTS/" 2>/dev/null
ls -la "$SHOTS"
exit $FAILED
