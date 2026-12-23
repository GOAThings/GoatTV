#!/bin/bash
# Abre a app do Mac com a lista de demonstração (UITests/Demo) e guarda imagens dela em build/shots, com um canal a dar.
# Depois usa-a com o rato, como uma pessoa. Falha se a app não abrir, se fechar sozinha ou se o vídeo não andar. Só com a
# versão de testes (Debug): é a única que aceita a lista na linha de comandos.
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
"$TOOL" allowed -
# O ecrã do CI é pequeno: um a fingir, do tamanho do de um portátil e com os píxeis de um ecrã Retina (ou, sem ele, o maior
# que o Mac tiver).
if clang -fobjc-arc -framework Foundation -framework CoreGraphics scripts/mac-display.m -o build/mac-display; then
    build/mac-display 1600 1000 2 > build/display.log 2>&1 &
    DISPLAY_PID=$!
    sleep 4
    cat build/display.log
fi
kill -0 "${DISPLAY_PID:-999999}" 2>/dev/null || "$TOOL" screen 1920 1080
cp -R UITests/Demo/. build/demo/
python3 UITests/Demo/make-guide.py build/demo
(cd build/demo && exec python3 -m http.server 8765 --bind 127.0.0.1 >/dev/null 2>&1) &
SERVER=$!
trap 'kill $SERVER ${DISPLAY_PID:-} 2>/dev/null; pkill -x GoatTV 2>/dev/null' EXIT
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

# Duas imagens com uns segundos pelo meio: o vídeo (à direita do menu, em cima) tem de mudar de uma para a outra.
moving() {
    shot "$1-a"
    sleep 4
    shot "$1-b"
    [ -f "$SHOTS/$1-b.png" ] || return
    local moved
    moved=$("$TOOL" diff "$SHOTS/$1-a.png" "$SHOTS/$1-b.png" 260 80 500 300)
    note "$1: the video changed by $moved %"
    [ "${moved:-0}" -ge 5 ] || bad "$1: the video is not moving"
}

# Um clique no que tem este texto.
tap() { "$TOOL" tap GoatTV "$1" || bad "could not click \"$1\""; sleep "${2:-2}"; }

note "home"
start && sleep 14
"$TOOL" list GoatTV
shot 01-home
screencapture -x "$SHOTS/00-desktop.png"

note "channel"
open -a "$APP" "goattv://play?name=Lumen%20Cinema"
sleep 14
moving 02-channel
note "cpu with a channel playing: $(ps -A -o %cpu=,comm= | grep "/GoatTV$" | head -1)"

for page in guide favorites recordings search menu; do
    note "$page"
    start -PhoneTab $page && sleep 10
    shot "03-$page"
done

if "$TOOL" allowed - | grep -q "mouse true windows true"; then
    note "with the mouse"
    start && sleep 12
    "$TOOL" say GoatTV > "$SHOTS/says.txt"
    tap Channels 14
    moving 04-mouse-channel
    tap Favourite
    tap "Nova Films" 12
    tap Favourite
    shot 05-mouse-other-channel
    tap "Home screen" 4
    shot 06-mouse-mini-player
    tap Favourites
    shot 07-mouse-favourites
    tap Movies
    shot 08-mouse-group
    tap Settings
    tap Appearance
    shot 09-mouse-settings
else
    note "no permission to use the mouse here"
fi

log show --last 15m --info --style compact --predicate 'subsystem == "cc.slokker.goattv"' > "$SHOTS/app.log" 2>/dev/null
cp ~/Library/Logs/DiagnosticReports/GoatTV* "$SHOTS/" 2>/dev/null
ls -la "$SHOTS"
exit $FAILED
