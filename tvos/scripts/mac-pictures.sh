#!/bin/bash
# Abre a app do Mac com a lista de demonstração (UITests/Demo) e guarda imagens dela em build/shots, com um canal a dar.
# Depois usa-a com o rato e o teclado, como uma pessoa. Falha se a app não abrir, se fechar sozinha, se o vídeo não andar ou
# se um clique não fizer o que devia. Só com a versão de testes (Debug): é a única que aceita a lista na linha de comandos.
# Com "release", só abre a versão final (a que já tem a lista guardada pela outra), com os dois processadores, e vê se toca.
# Uso: scripts/mac-pictures.sh <GoatTV.app> [release]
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

# MARK: Abrir, ver e mexer

running() { pgrep -x GoatTV >/dev/null; }

# Fecha a app como uma pessoa (⌘Q) e espera; à força só se ela não fechar.
quit() {
    running || return 0
    open -a "$APP"; sleep 1
    "$TOOL" key 12 cmd
    for _ in $(seq 20); do running || return 0; sleep 0.5; done
    bad "the app did not quit with Command-Q"
    pkill -x GoatTV
    sleep 1
}

# Abre a app com estes argumentos (antes deles pode ir um link) e espera pela janela.
start() {
    quit
    local link=()
    case "${1:-}" in goattv:*) link=("$1"); shift;; esac
    open -n -a "$APP" ${link[@]+"${link[@]}"} --args -UITestPlaylist "$LIST" -ApplePersistenceIgnoreState YES "$@"
    for _ in $(seq 60); do
        "$TOOL" id GoatTV >/dev/null 2>&1 && return 0
        sleep 0.5
    done
    bad "no window after 30 s ($*)"
    return 1
}

shot() {
    running || bad "the app is not running any more ($1)"
    local id
    id=$("$TOOL" id GoatTV) || return
    screencapture -x -o -l"$id" "$SHOTS/$1.png" || bad "no picture $1"
}

# O ecrã todo: os menus são janelas à parte.
whole() { screencapture -x "$SHOTS/$1.png"; }

# Duas imagens com uns segundos pelo meio: o vídeo (à direita do menu, em cima) tem de mudar de uma para a outra.
moving() {
    shot "$1-a"
    sleep 4
    shot "$1-b"
    [ -f "$SHOTS/$1-b.png" ] || return
    local moved
    moved=$("$TOOL" diff "$SHOTS/$1-a.png" "$SHOTS/$1-b.png" ${2:-520 160 1000 600})
    note "$1: the video changed by $moved %"
    [ "${moved:-0}" -ge 5 ] || bad "$1: the video is not moving"
}

# Um clique no que tem este texto, e uns segundos para a app responder.
tap() { "$TOOL" tap GoatTV "$1" || bad "could not click \"$1\""; sleep "${2:-2}"; }
click() { "$TOOL" click GoatTV "$1" "$2"; sleep "${3:-2}"; }
press() { "$TOOL" key "$@"; sleep 1.5; }
sees() { "$TOOL" sees GoatTV "$1" || { bad "\"$1\" should be on screen ($2)"; "$TOOL" say GoatTV > "$SHOTS/says-$2.txt" 2>/dev/null; }; }
gone() { "$TOOL" sees GoatTV "$1" >/dev/null 2>&1 && bad "\"$1\" should be gone ($2)"; }
# Só para se saber: quanto mudou o vídeo em três segundos (parado, é zero).
motion() {
    shot "$1-a"
    sleep 3
    shot "$1-b"
    note "$1: the video changed by $("$TOOL" diff "$SHOTS/$1-a.png" "$SHOTS/$1-b.png" 520 160 1000 600) %"
}

# MARK: A versão final

if [ "${2:-}" = release ]; then
    for kind in arm64 x86_64; do
        note "the final build on $kind"
        # (Num Mac com processador da Apple, a de Intel corre no Rosetta; sem ele, fica por ver.)
        arch -$kind /usr/bin/true 2>/dev/null || { note "$kind does not run on this Mac"; continue; }
        quit
        open -n --arch $kind -a "$APP" "goattv://play?name=Lumen%20Cinema" --args -ApplePersistenceIgnoreState YES
        # (No Rosetta, a primeira vez que abre leva o seu tempo.)
        for _ in $(seq 12); do
            sleep 7
            "$TOOL" id GoatTV >/dev/null 2>&1 || continue
            shot 50-release-$kind-a; sleep 3; shot 50-release-$kind-b
            [ "$("$TOOL" diff "$SHOTS/50-release-$kind-a.png" "$SHOTS/50-release-$kind-b.png" 520 160 1000 600)" -ge 5 ] && break
        done
        lsappinfo info -only pid,arch GoatTV
        lsappinfo info GoatTV | grep -i -o "arch=[A-Za-z0-9_]*"
        moving 50-release-$kind
    done
    quit
    exit $FAILED
fi

# MARK: As páginas

note "the first start, with no playlist yet"
defaults delete cc.slokker.goattv.mac 2>/dev/null
open -n -a "$APP" --args -ApplePersistenceIgnoreState YES
sleep 5
shot 00-opening
sleep 7
shot 00-welcome
"$TOOL" say GoatTV > "$SHOTS/says-welcome.txt"
tap "Playlists on this Mac" 3
shot 00-add-playlist
"$TOOL" say GoatTV > "$SHOTS/says-add-playlist.txt"

note "home"
start && sleep 12
"$TOOL" list GoatTV
shot 01-home
whole 00-desktop

note "a channel opened by a link"
open -a "$APP" "goattv://play?name=Lumen%20Cinema"
sleep 12
moving 02-channel
note "cpu with a channel playing: $(ps -A -o %cpu=,comm= | grep "/GoatTV$" | head -1)"
sudo -n footprint GoatTV > "$SHOTS/memory.txt" 2>&1

for page in guide favorites search menu; do
    note "$page"
    start -PhoneTab $page && sleep 8
    shot "03-$page"
done

note "opened by a link when it was closed"
start "goattv://play?name=Orbit%20Movies" && sleep 14
moving 04-cold-link

# MARK: Com o rato e o teclado

mouse() {
    note "search in the strip"
    start -LogClicks YES && sleep 10
    click 400 12 1
    "$TOOL" type arena
    sleep 2
    sees "Arena Sport 1" search
    shot 10-search
    press 53
    sees "On now" search-left
    press 40 cmd
    "$TOOL" type fable
    sleep 2
    tap "Fable Kids" 10
    moving 11-found

    note "typing with a channel playing"
    press 40 cmd
    "$TOOL" type "fable k"
    sleep 2
    "$TOOL" list GoatTV
    gone "No results." typing
    shot 12-typing
    press 53
    sees "Add channel" typing-left

    note "moving and zooming the window by the strip"
    "$TOOL" drag GoatTV 900 24 860 44
    "$TOOL" list GoatTV
    "$TOOL" double GoatTV 900 24
    sleep 2
    "$TOOL" list GoatTV
    shot 13-zoomed
    "$TOOL" double GoatTV 900 24
    sleep 2
    "$TOOL" list GoatTV

    note "the channel's buttons and menus"
    tap Channels 3
    # O nome do grupo, por cima da lista, abre os outros.
    tap Entertainment
    whole 14-groups
    tap All
    tap Favourite
    tap "Orbit Movies" 10
    moving 14-other-channel
    tap Favourite
    tap Audio
    shot 15-audio
    sees Cancel audio
    press 53
    gone Cancel audio
    # (O botão dos três pontos, ao lado do de juntar um canal.)
    "$TOOL" tap GoatTV "Add channel" 30
    sleep 1.5
    whole 16-more
    sees "Sleep timer" more
    press 53
    "$TOOL" right GoatTV 1170 208
    sleep 1.5
    whole 17-right-click
    press 53
    tap Playlists
    whole 18-playlists
    press 53

    note "controls over the video, and full screen"
    click 500 200 1
    shot 19-controls
    press 3
    sleep 2
    "$TOOL" list GoatTV
    whole 20-full-screen
    press 53
    sleep 2
    "$TOOL" list GoatTV

    note "two channels"
    tap "Add channel" 4
    shot 21-add-channel
    tap Entertainment
    tap "Bright TV" 10
    shot 22-two-channels
    note "cpu with two channels: $(ps -A -o %cpu=,comm= | grep "/GoatTV$" | head -1)"
    # Um clique na outra imagem passa-lhe o som.
    click 800 260 3
    sees "Close this channel" two-channels
    shot 23-second-heard
    # O X da imagem dele.
    click 967 341 3
    gone "Close this channel" one-channel

    note "recording"
    tap Record 6
    sees "Stop recording" record
    shot 24-recording
    tap "Stop recording" 3
    tap Recordings 3
    shot 25-recordings
    click 650 229 8
    moving 26-recording-played
    "$TOOL" say GoatTV > "$SHOTS/says-recording.txt"

    note "the small player"
    tap "Home screen" 3
    shot 27-mini
    "$TOOL" drag GoatTV 1150 700 420 700
    sleep 1.5
    shot 28-mini-moved
    "$TOOL" drag GoatTV 400 700 1150 700
    sleep 1.5
    click 1150 700 3
    sees "Add channel" from-mini
    tap "Home screen" 3
    # Um cartão ao lado do mini-leitor (na faixa que a página deixa livre em baixo).
    click 390 745 10
    sees "Add channel" card-below
    shot 29-card-below

    note "guide"
    tap "TV guide" 4
    tap All
    shot 30-guide-all
    click 1000 175
    shot 31-guide-programme
    sees "Remind me" guide
    "$TOOL" scroll GoatTV 800 400 -8
    sleep 1.5
    shot 32-guide-scrolled

    note "favourites and a group"
    tap Favourites
    sees "Orbit Movies" favourites
    shot 33-favourites
    tap Movies
    shot 34-group

    note "settings, with the small player open"
    tap Settings
    tap Appearance
    shot 35-appearance
    sees "Accent colour" appearance
    tap "Accent colour"
    shot 36-accent
    tap Violet
    gone Mint accent
    shot 37-violet
    tap "Accent colour"
    tap GoatTV
    tap Playback
    tap "Remove black bars"
    shot 38-switch
    # Uma página dentro de outra, e voltar.
    click 421 472
    shot 39-channels-page
    tap Groups
    shot 39-groups-page
    sees "Visible groups" groups
    click 640 76
    gone "Visible groups" groups
    tap "Add playlist"
    shot 39-add-playlist
    press 53

    note "small and large windows"
    for size in "800 520" "1100 700" "1600 960"; do
        "$TOOL" resize GoatTV $size
        for page in "Home screen" Channels "TV guide" Settings; do
            tap "$page" 3
            shot "40-${size/ /x}-${page// /-}"
        done
    done
    "$TOOL" resize GoatTV 1360 820

    note "four channels"
    tap Channels 3
    for channel in "Bright TV" "Fable Kids" "Atlas Plus"; do
        tap "Add channel" 3
        tap Entertainment
        tap "$channel" 8
    done
    shot 41-four-channels
    note "cpu with four channels: $(ps -A -o %cpu=,comm= | grep "/GoatTV$" | head -1)"

    note "closing the window closes the app"
    click 16 16 5
    running && bad "the app is still open without a window"

    note "open again: the same place and size"
    start && sleep 6
    "$TOOL" list GoatTV

    note "media keys, now playing and picture in picture"
    tap Channels 10
    motion 42-playing
    "$TOOL" media play
    sleep 2
    motion 43-media-key-pause
    "$TOOL" media play
    sleep 2
    motion 44-media-key-play
    # O que está a dar, na barra de menus do Mac.
    click 1268 -73
    whole 45-now-playing
    press 53
    "$TOOL" tap GoatTV "Add channel" 30
    sleep 1.5
    tap "Picture in picture" 5
    whole 46-picture-in-picture
}

if "$TOOL" allowed - | grep -q "mouse true windows true"; then mouse; else bad "no permission to use the mouse here"; fi
quit

log show --last 30m --info --style compact --predicate 'subsystem == "cc.slokker.goattv"' > "$SHOTS/app.log" 2>/dev/null
grep -n "closed unexpectedly" "$SHOTS/app.log"
cp ~/Library/Logs/DiagnosticReports/GoatTV* "$SHOTS/" 2>/dev/null
ls -la "$SHOTS"
exit $FAILED
