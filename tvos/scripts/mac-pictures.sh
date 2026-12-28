#!/bin/bash
# Abre a app do Mac com a lista de demonstração (UITests/Demo) e guarda imagens dela em build/shots, com um canal a dar.
# Depois usa-a com o rato e o teclado, como uma pessoa. Falha se a app não abrir, se fechar sozinha, se o vídeo não andar ou
# se um clique não fizer o que devia. Só com a versão de testes (Debug): é a única que aceita a lista na linha de comandos.
# Com "release", só abre a versão final, com cada processador que este Mac corre, e vê se toca. Com "sandbox", usa como uma pessoa a que vai para o TestFlight.
# Uso: scripts/mac-pictures.sh <GoatTV.app> [release|sandbox]
set -u
cd "$(dirname "$0")/.."
APP="$(cd "$1" && pwd)"
SHOTS=build/shots
TOOL=build/mac-window
# A mesma lista de três maneiras: com as imagens dos programas (demo), com um guia sem elas (plain) e sem guia (bare).
SITE=http://127.0.0.1:8765
LIST=$SITE/demo.m3u
FAILED=0
mkdir -p "$SHOTS" build/demo/scenes build/plain

note() { echo "== $*"; }
bad() { echo "!! $*"; FAILED=1; }
# (O TestFlight tem outro: com o errado, a app começava com o que ficou da vez anterior.)
BUNDLE=$(/usr/libexec/PlistBuddy -c "Print :CFBundleIdentifier" "$APP/Contents/Info.plist") || exit 1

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
# Os canais dão em direto a sério, ao ritmo do relógio.
scripts/live-channels.sh pieces
scripts/live-channels.sh list UITests/Demo/demo.m3u > build/live.m3u
cp -R UITests/Demo/. build/demo/
cp build/live.m3u build/demo/demo.m3u
cp build/live.m3u build/plain/demo.m3u
"$TOOL" scenes build/demo/scenes
python3 UITests/Demo/make-guide.py build/demo && python3 scripts/demo-pictures.py build/demo scenes
python3 UITests/Demo/make-guide.py build/plain && python3 scripts/demo-pictures.py build/plain
cp build/plain/guide.xml build/demo/plain.xml
sed 's#/guide.xml#/plain.xml#' build/live.m3u > build/demo/plain.m3u
sed 's# x-tvg-url="[^"]*"##' build/live.m3u > build/demo/bare.m3u
(cd build/demo && exec python3 -m http.server 8765 --bind 127.0.0.1 >/dev/null 2>&1) &
SERVER=$!
scripts/live-channels.sh serve > "$SHOTS/90-live-channels.log" 2>&1 &
LIVE=$!
log stream --level info --style compact --predicate 'subsystem == "cc.slokker.goattv"' > "$SHOTS/app.log" 2>/dev/null &
LOGS=$!
trap 'kill $SERVER $LIVE $LOGS ${DISPLAY_PID:-} 2>/dev/null; pkill -x GoatTV 2>/dev/null' EXIT
osascript -e 'set volume output muted true' 2>/dev/null
for _ in $(seq 50); do curl -fso /dev/null "$LIST" && break; sleep 0.2; done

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

# Abre a app com estes argumentos (antes deles pode ir um link) e espera pela janela. Sem se pedirem outras, as cores são as pretas.
start() {
    quit
    local link=() colors=(-AppColors black)
    case "${1:-}" in goattv:*) link=("$1"); shift;; esac
    case " $* " in *" -AppColors "*) colors=();; esac
    open -n -a "$APP" ${link[@]+"${link[@]}"} --args -UITestPlaylist "$LIST" -ApplePersistenceIgnoreState YES ${colors[@]+"${colors[@]}"} "$@"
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
    # (Às vezes o Mac não a dá à primeira.)
    for _ in 1 2 3; do screencapture -x -o -l"$id" "$SHOTS/$1.png" && return; sleep 1; done
    bad "no picture $1"
}

# O ecrã todo: os menus, os balões e a janela pequena são janelas à parte.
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

# Só para se saber: quanto mudou o vídeo em três segundos (parado, é zero).
motion() {
    shot "$1-a"
    sleep 3
    shot "$1-b"
    note "$1: the video changed by $("$TOOL" diff "$SHOTS/$1-a.png" "$SHOTS/$1-b.png" 520 160 1000 600) %"
}

# Um clique no que tem este texto, e uns segundos para a app responder. (Não estando, fica escrito o que está.)
tap() { "$TOOL" tap GoatTV "$1" || { bad "could not click \"$1\""; "$TOOL" say GoatTV > "$SHOTS/says-no-${1//[^A-Za-z0-9]/-}.txt" 2>/dev/null; }; sleep "${2:-2}"; }
# O menu dele, com o botão direito.
menu() { "$TOOL" menu GoatTV "$1" || bad "could not right-click \"$1\""; sleep "${2:-1.5}"; }
click() { "$TOOL" click GoatTV "$1" "$2"; sleep "${3:-2}"; }
press() { "$TOOL" key "$@"; sleep 1.5; }
point() { "$TOOL" move GoatTV "$1" "$2"; sleep "${3:-1}"; }
sees() { "$TOOL" sees GoatTV "$1" || { bad "\"$1\" should be on screen ($2)"; "$TOOL" say GoatTV > "$SHOTS/says-$2.txt" 2>/dev/null; }; }
gone() { "$TOOL" sees GoatTV "$1" >/dev/null 2>&1 && bad "\"$1\" should be gone ($2)"; }
cpu() { note "cpu $1: $(ps -A -o %cpu=,comm= | grep "/GoatTV$" | head -1)"; }
# Mexer o rato em cima do vídeo mostra os botões.
hud() { point 520 200 0.3; point 560 230 0.8; }
watch() { open -a "$APP" "goattv://play?name=${1:-Lumen%20Cinema}"; sleep "${2:-10}"; }

# MARK: A versão final

if [ "${2:-}" = release ]; then
    # A lista de demonstração, guardada como a app a guarda (a versão final não a aceita na linha de comandos).
    json="{\"playlists\":[{\"id\":\"demo\",\"type\":\"m3u\",\"name\":\"Demo\",\"url\":\"$LIST\",\"epg_url\":\"\"}],\"favorites\":{},\"settings\":{}}"
    defaults write "$BUNDLE" local.config -data "$(printf %s "$json" | xxd -p | tr -d "\n")"
    defaults write "$BUNDLE" local -bool true
    for kind in arm64 x86_64; do
        note "the final build on $kind"
        # (Num Mac com processador da Apple a de Intel corre no Rosetta: diz só se abre, porque o vídeo lá não anda como num Intel, que o CI também tem.)
        arch -$kind /usr/bin/true 2>/dev/null || { note "$kind does not run on this Mac"; continue; }
        quit
        # O que o leitor diz de si, e os erros do sistema.
        log stream --level info --style compact --predicate 'subsystem == "cc.slokker.goattv" OR (process == "GoatTV" AND (messageType == error OR messageType == fault))' > "$SHOTS/90-release-$kind.log" 2>&1 &
        LOG=$!
        # (Um canal leve: aqui é o processador que o descodifica, e no Rosetta a passo.)
        open -n --arch $kind -a "$APP" "goattv://play?name=Orbit%20Movies" --args -ApplePersistenceIgnoreState YES -LogShown YES
        # (No Rosetta, a primeira vez que abre leva o seu tempo. A primeira mudança pode ser só a imagem a aparecer: contam-se duas.)
        times=0 moved=0
        for _ in $(seq 14); do
            sleep 5
            "$TOOL" id GoatTV >/dev/null 2>&1 || continue
            shot 90-release-$kind-a; sleep 3; shot 90-release-$kind-b
            moved=$("$TOOL" diff "$SHOTS/90-release-$kind-a.png" "$SHOTS/90-release-$kind-b.png" 520 160 1000 600)
            echo "$(date +%T) moved $moved %, cpu $(ps -A -o %cpu=,comm= | awk '/\/GoatTV$/ { print $1; exit }')"
            [ "${moved:-0}" -ge 5 ] && times=$((times + 1))
            [ $times -ge 2 ] && break
        done
        note "90-release-$kind: the video changed by $moved %"
        kill $LOG 2>/dev/null
        grep "the system counts" "$SHOTS/90-release-$kind.log" | sed "s/.*GoatCore: //" | tail -4
        [ $times -ge 2 ] && continue
        # Em que está ela ocupada?
        running || {
            note "$kind: the app is not running"
            "$APP/Contents/MacOS/GoatTV" 2>&1 | head -40 &
            sleep 12
            sleep 8; ls -t ~/Library/Logs/DiagnosticReports 2>/dev/null | head -5
            REPORT=$(ls -t ~/Library/Logs/DiagnosticReports/GoatTV* 2>/dev/null | head -1)
            [ -n "$REPORT" ] && cp "$REPORT" "$SHOTS/90-release-$kind.ips" && python3 scripts/crash-lines.py "$REPORT"
        }
        sample GoatTV 3 -file "$SHOTS/90-release-$kind.txt" >/dev/null 2>&1
        tail -60 "$SHOTS/90-release-$kind.log" | cut -c1-220
        if [ $kind = x86_64 ] && [ "$(uname -m)" = arm64 ]; then note "90-release-$kind: not moving in Rosetta"; else bad "90-release-$kind: the video is not moving"; fi
    done
    quit
    exit $FAILED
fi

# MARK: A que vai para o TestFlight

# Tal e qual, dentro da App Sandbox, sem argumentos de teste e com a lista escrita à mão. Vê-se se a caixa não lhe tira nada: a rede, a pausa do direto (que se
# lê de um servidor da própria app), as pastas dos Filmes e das Imagens, e o que fica guardado de uma vez para a outra.
if [ "${2:-}" = sandbox ]; then
    BOX=~/Library/Containers/$BUNDLE/Data
    enter() { open -n -a "$APP" --args -ApplePersistenceIgnoreState YES; sleep "${1:-14}"; }
    newest() { ls -t "$@" 2>/dev/null | head -1; }

    note "the first start"
    enter
    shot s00-welcome
    if [ -d "$BOX/Library" ]; then note "in its own box: Library/Containers/$BUNDLE"; else bad "the app is not in a sandbox"; fi

    note "a playlist, typed by hand"
    tap "Playlists on this Mac" 3
    tap M3U 1
    # (O campo, à direita do nome dele.)
    "$TOOL" tap GoatTV "Playlist URL" 120 || bad "no field for the address"
    sleep 1
    "$TOOL" type "$LIST"; sleep 1
    shot s01-playlist-typed
    tap Save 14
    shot s02-home
    sees "TV guide" s-home

    note "a channel"
    watch Orbit%20Movies 14
    moving s03-playing

    note "pause, go on behind live, back 30 seconds, live again"
    press 49; sleep 7
    shot s04-paused
    press 49; sleep 1; hud
    sees "Go live*" s-behind
    moving s05-behind-live
    press 123; sleep 2; hud
    shot s06-rewound
    moving s06-rewound-moves
    hud; tap "Go live*" 4
    moving s07-live-again

    note "a recording"
    hud; tap Record 20
    shot s08-recording
    hud; tap "Stop recording" 5
    FILE=$(newest ~/Movies/GoatTV/*.ts)
    if [ -n "$FILE" ] && [ "$(stat -f %z "$FILE")" -gt 1000000 ]; then note "in Movies/GoatTV: $(($(stat -f %z "$FILE") / 1000000)) MB"; else bad "no recording in Movies/GoatTV"; fi
    tap Recordings 3
    shot s09-recordings

    note "a picture of the channel"
    watch Orbit%20Movies 8
    hud; tap More@685,526 1.5
    tap "Save picture" 4
    shot s10-picture-saved
    FILE=$(newest ~/Pictures/GoatTV/*.jpg)
    if [ -n "$FILE" ] && [ "$(stat -f %z "$FILE")" -gt 20000 ]; then note "in Pictures/GoatTV: $(sips -g pixelWidth -g pixelHeight "$FILE" | awk '/pixel/ { print $2 }' | xargs | tr ' ' x)"; cp "$FILE" "$SHOTS/s10-saved.jpg"; else bad "no picture in Pictures/GoatTV"; fi

    note "a setting, and closing the app"
    tap Settings 3
    tap Appearance 2
    # (Uma cor que este Mac não tem já por si: aberta outra vez, a imagem diz se ficou. O sistema escreve o ficheiro quando quer.)
    tap Navy 3
    shot s11-navy
    quit
    for _ in $(seq 30); do
        sleep 1
        KEPT=$(plutil -extract 'local\.config' raw -o - "$BOX/Library/Preferences/$BUNDLE.plist" 2>/dev/null | base64 -d 2>/dev/null | grep -o '"app_colors":"[a-z]*"')
        [ -n "$KEPT" ] && break
    done
    if [ "$KEPT" = '"app_colors":"navy"' ]; then note "kept: $KEPT"; else bad "the setting is not kept (${KEPT:-nothing})"; fi
    enter 16
    shot s12-opened-again
    sees "TV guide" s-again
    tap Channels 3
    shot s13-the-playlist-is-still-there
    sees "Orbit Movies*" s-channels
    quit

    note "what the sandbox refused"
    log show --last 15m --style compact --predicate 'sender == "Sandbox" OR process == "sandboxd"' 2>/dev/null | grep -i "goattv" | grep -i "deny" |
        sed -E 's/.*(deny\([0-9]+\) .*)/\1/' | sort | uniq -c | sort -rn | head -20
    grep "GoatFreeze" "$SHOTS/app.log" && bad "a channel froze"
    cp ~/Library/Logs/DiagnosticReports/GoatTV* "$SHOTS/" 2>/dev/null
    exit $FAILED
fi

# MARK: Abrir

opening() {
    note "the first start, with no playlist yet"
    defaults delete "$BUNDLE" 2>/dev/null
    open -n -a "$APP" --args -ApplePersistenceIgnoreState YES -AppColors black
    sleep 5
    shot 00-opening
    sleep 7
    shot 00-welcome
    tap "Playlists on this Mac" 3
    shot 00-add-playlist

    # As letras da app em cima do claro e do escuro: a entrada, ligar a conta, e uma lista que não abre.
    note "the first pages in light and in black"
    for look in light black; do
        quit
        defaults delete "$BUNDLE" 2>/dev/null
        open -n -a "$APP" --args -ApplePersistenceIgnoreState YES -AppColors $look
        sleep 11
        shot 00-$look-welcome
        tap RECOMMENDED 5
        shot 00-$look-sign-in
        LIST=$SITE/nothing.m3u
        start -AppColors $look && sleep 12
        shot 00-$look-error
        LIST=$SITE/demo.m3u
    done

    note "home, before any channel was opened"
    start && sleep 12
    "$TOOL" list GoatTV
    shot 01-home-first
    whole 00-desktop

    note "a channel opened by a link"
    watch Lumen%20Cinema 12
    moving 02-watching
    cpu "with a channel playing"
    sudo -n footprint GoatTV > "$SHOTS/memory.txt" 2>&1
    # Ao voltar ao início, o canal está a dar lá mesmo.
    tap "Home screen" 3
    moving 03-home-live
    "$TOOL" scroll GoatTV 900 600 -14
    sleep 1.5
    shot 03-home-scrolled
    "$TOOL" scroll GoatTV 900 600 18

    note "opened by a link when it was closed"
    start "goattv://play?name=Orbit%20Movies" && sleep 14
    moving 04-cold-link
}

# MARK: Com o rato e o teclado

searching() {
    note "search"
    start -LogClicks YES && sleep 10
    shot 05-home
    click 420 30 1
    "$TOOL" type arena
    sleep 2
    sees "Arena Sport 1" search
    shot 10-search
    press 53
    sees "Your channels" search-left
    press 40 cmd
    "$TOOL" type fable
    sleep 2
    tap "Fable Kids" 10
    moving 11-found

    note "typing with a channel playing"
    press 40 cmd
    "$TOOL" type "fable k"
    sleep 2
    gone "No results." typing
    sees "Fable Kids" typing
    shot 12-typing
    press 53

    note "moving and zooming the window by the strip"
    tap "Home screen" 2
    "$TOOL" drag GoatTV 900 24 860 44
    "$TOOL" list GoatTV
    "$TOOL" double GoatTV 900 24
    sleep 2
    "$TOOL" list GoatTV
    shot 13-zoomed
    "$TOOL" double GoatTV 900 24
    sleep 2
    "$TOOL" list GoatTV
}

watching() {
    note "the buttons over the picture"
    start "goattv://play?name=Orbit%20Movies" -LogClicks YES && sleep 14
    hud
    shot 20-hud-page
    sees Audio hud
    tap Audio
    whole 21-audio
    # O atraso do som é outra página da barra; o Esc volta um passo de cada vez.
    tap "Audio delay" 1
    whole 21-audio-delay
    press 53
    press 53
    hud; tap Subtitles 2.5
    whole 21-subtitles
    # Uma bola do tamanho das letras: vê-se logo na legenda a fingir.
    tap "Size, Large" 1
    whole 21-subtitles-size
    tap "Size, Normal" 1
    press 53
    hud; tap More@685,526
    whole 22-more
    # Uma linha com escolhas abre-as na mesma forma.
    tap "Aspect ratio" 1
    whole 22-more-aspect
    press 53
    # Com as setas e o Enter: a linha seguinte, e o que ela abre.
    press 126; press 126
    whole 22-more-arrows
    tap Picture 2.5
    whole 22-more-picture
    press 53
    # As setas para cima e para baixo mudam o volume; o M cala.
    point 1200 700 5
    "$TOOL" key 125; "$TOOL" key 125; "$TOOL" key 125; sleep 0.4
    shot 23-volume
    press 46; press 46
    press 126; press 126; press 126
    press 3
    sleep 3
    "$TOOL" list GoatTV
    hud
    whole 25-full
    # A fila dos canais: o L abre-a, as setas escolhem e o Enter muda de canal.
    press 37
    press 124; press 124
    whole 26-full-channels
    press 36; sleep 9
    hud
    whole 27-full-changed
    # O nome por cima da fila muda-a para os vistos há pouco.
    press 37
    tap All; tap "Watched lately" 2
    whole 27-full-lately
    press 53
    press 53; press 53
    sleep 2
    "$TOOL" list GoatTV

    note "the channel's page and the list"
    # (Ao sair do ecrã inteiro as coisas ainda mexem.)
    sleep 3
    tap Favourite
    shot 28-page
    tap All
    whole 28-groups
    tap Entertainment
    tap "Fable Kids" 10
    moving 29-other-channel
    # (Um segundo favorito, para os pôr por ordem.)
    tap Favourite 1
    "$TOOL" right GoatTV 1210 100
    sleep 1.5
    whole 30-right-click
    press 53
    point 34 200 2
    shot 31-menu-open
    tap Playlists
    whole 32-playlists
    press 53
    point 600 700 2

    note "a channel that does not open"
    watch Static%2099 9
    # (Entre duas tentativas diz outra vez que está a sintonizar.)
    for _ in $(seq 20); do "$TOOL" sees GoatTV "Try again" >/dev/null 2>&1 && break; sleep 0.5; done
    sees "Try again" error-card
    shot 32-error
    watch Fable%20Kids 12

    note "two channels"
    tap "Add channel" 4
    shot 33-add-channel
    tap Entertainment
    tap "Atlas Plus" 10
    hud
    shot 34-two-channels
    cpu "with two channels"
    # Um clique na outra imagem passa-lhe o som.
    click 800 260 3
    sees "Close this channel" two-channels
    shot 35-second-heard
    tap "Close this channel" 3

    note "recording"
    # (O canal de demonstração é um filme que chega todo de uma vez: a gravação acaba sozinha ao fim de uns dez segundos.)
    tap Record 2
    sees "Stop recording" record
    shot 36-recording
    # Fechar a app a gravar: pergunta primeiro, e a gravação pode continuar com a janela no Dock.
    click 16 16 1.5
    whole 36-closing
    sees "Stop and close" closing
    tap "Minimize and keep recording" 3
    running || bad "the app closed while recording"
    open -a "$APP"; sleep 3
    sees Settings closing-kept
    "$TOOL" tap GoatTV "Stop recording" 2>/dev/null; sleep 2
    tap Recordings 3
    shot 37-recordings

    note "the small player and the small window"
    "$TOOL" drag GoatTV 1150 700 420 700
    sleep 1.5
    shot 38-mini-moved
    "$TOOL" drag GoatTV 400 700 1150 700
    sleep 1.5
    click 1150 690 4
    hud
    sees Audio from-mini
    press 13
    sleep 2
    "$TOOL" list GoatTV
    whole 39-small-window-a
    sleep 3
    whole 39-small-window-b
    moved=$("$TOOL" diff "$SHOTS/39-small-window-a.png" "$SHOTS/39-small-window-b.png" 2400 1450 600 300)
    note "the small window: the video changed by $moved %"
    [ "${moved:-0}" -ge 5 ] || bad "the small window has no moving video"
    # Pela borda muda de tamanho, sempre com a forma do vídeo.
    read -r at before <<< "$("$TOOL" list GoatTV | awk '$3 == 3 { print $4, $5; exit }')"
    corner=$("$TOOL" list GoatTV | awk '$3 == 0 { print $4; exit }')
    if [ -n "$at" ] && [ -n "$corner" ]; then
        x=$((${at%,*} - ${corner%,*} + 1)) y=$((${at#*,} - ${corner#*,} + 120))
        "$TOOL" drag GoatTV $x $y $((x - 120)) $y
        sleep 1.5
        after=$("$TOOL" list GoatTV | awk '$3 == 3 { print $5; exit }')
        note "the small window: $before, pulled at its edge $after"
        [ "$before" != "$after" ] || bad "the small window does not change its size"
        whole 39-small-window-larger
    fi
    # Dois cliques nela voltam à app, com o canal em grande.
    "$TOOL" double GoatTV 1280 713
    sleep 3
    hud
    sees Audio from-small-window
}

pages() {
    note "channels, in pictures and in a list"
    tap Channels 3
    tap All
    shot 41-channels
    point 560 330 2
    shot 42-channels-card
    sees Watch card
    point 1300 780 1
    tap List
    shot 43-channels-list
    point 700 300 1
    shot 44-channels-list-row
    tap Pictures

    note "guide"
    tap "TV guide" 4
    shot 45-guide
    click 1000 325
    shot 46-guide-balloon
    sees "Remind me" guide
    press 53
    gone "Remind me" guide-closed
    "$TOOL" scroll GoatTV 800 500 -6
    sleep 1.5
    shot 47-guide-scrolled
    # (Conforme a hora a que se corre, há a noite de hoje, o dia de amanhã, ou os dois.)
    if "$TOOL" sees GoatTV Tonight >/dev/null 2>&1; then tap Tonight; else tap Tomorrow; fi
    shot 48-guide-evening
    tap Now
    # A parte clara da linha do dia, arrastada para mais tarde.
    "$TOOL" drag GoatTV 290 134 760 134
    sleep 1.5
    shot 49-guide-dragged

    note "favourites and settings"
    tap Favourites 3
    shot 50-favourites
    tap Reorder 1
    tap "Reorder ↓" 1
    shot 50-favourites-order
    tap Done 1
    tap Settings
    tap Appearance
    shot 51-appearance
    sees "Accent colour" appearance
    tap "Accent colour"
    shot 52-accent
    tap Violet
    gone Mint accent
    shot 53-violet
    tap "Accent colour"
    tap GoatTV
    tap Playback
    tap "Remove black bars"
    shot 54-switch
    # (A linha "Canais" das Definições: no menu há outra com o mesmo nome.)
    click 400 484
    shot 55-channels-page
    tap Groups
    shot 55-groups-page
    tap "Add playlist"
    shot 56-add-playlist
    press 53

    note "small and large windows"
    for size in "800 520" "1100 700" "1600 960"; do
        "$TOOL" resize GoatTV $size
        for page in "Home screen" Channels "TV guide" Settings; do
            tap "$page" 3
            shot "60-${size/ /x}-${page// /-}"
            # (O rato ficou em cima dos ícones, e o menu inteiro não tapa a página que se escolheu.)
            [ "$size" = "800 520" ] && gone Groups "small-window"
        done
        sees Playback "settings-${size/ /x}"
        watch
        hud
        shot "60-${size/ /x}-Watching"
    done
    "$TOOL" resize GoatTV 1360 820

    note "four channels"
    for channel in "Bright TV" "Fable Kids" "Atlas Plus"; do
        tap "Add channel" 3
        tap Entertainment
        tap "$channel" 8
    done
    hud
    shot 61-four-channels
    cpu "with four channels"

    note "closing the window closes the app"
    click 16 16 5
    running && bad "the app is still open without a window"

    note "open again: the same place and size; media keys and now playing"
    start "goattv://play?name=Lumen%20Cinema" && sleep 12
    "$TOOL" list GoatTV
    motion 62-playing
    "$TOOL" media play
    sleep 2
    motion 63-media-key-pause
    "$TOOL" media play
    sleep 2
    motion 64-media-key-play
    # O que está a dar, na barra de menus do Mac.
    click 1268 -73
    whole 65-now-playing
    press 53
}

# MARK: As cores, as línguas e as listas

# Todas as páginas, com as cores (ou a língua) com que a app se abriu: <nome das imagens> e os nomes das páginas no menu.
tour() {
    shot "$1-home"
    tap "$2" 3
    shot "$1-channels"
    tap "$3" 3
    click 1000 325
    shot "$1-guide"
    press 53
    tap "$4" 3
    shot "$1-favourites"
    tap "$5" 3
    shot "$1-recordings"
    tap "$6" 3
    shot "$1-settings"
    watch
    hud
    shot "$1-watching"
}

looks() {
    for look in black light; do
        note "every page in $look"
        start -AppColors $look && sleep 9
        tour "70-$look" Channels "TV guide" Favourites Recordings Settings
        hud; tap Audio
        whole "70-$look-audio"
        press 53
        press 40 cmd
        "$TOOL" type arena
        sleep 2
        shot "70-$look-search"
    done
    # Os cantos ao contrário (o leitor com os de sempre, o resto redondo): cada zona muda toda.
    note "the corners the other way round"
    start -AppColors black -Corners ours,round && sleep 9
    shot 75-other-corners-home
    tap Channels 3
    shot 75-other-corners-channels
    watch
    hud; tap More
    whole 75-other-corners-more
    press 53
    for look in navy graphite channel warm; do
        note "home in $look"
        start "goattv://play?name=Orbit%20Movies" -AppColors $look && sleep 20
        tap "Home screen" 3
        shot "71-$look-home"
        tap Channels 3
        shot "71-$look-channels"
        tap "TV guide" 3
        shot "71-$look-guide"
        tap Settings 1
        tap Appearance 2
        shot "71-$look-appearance"
    done
    note "German and Arabic"
    start -AppleLanguages "(de)" && sleep 9
    tour 72-german Sender Programmübersicht Favoriten Aufnahmen Einstellungen
    start -AppleLanguages "(ar)" -AppColors light && sleep 9
    tour 73-arabic القنوات "دليل البرامج" المفضلة التسجيلات الإعدادات
    watch
    hud; tap المزيد
    whole 73-arabic-more
    press 53
}

# A ilha dos avisos: cada coisa que ela diz (ver IslandDemo: mudam de 6 em 6 segundos, a partir dos 12), um favorito, o volume e um número.
island() {
    note "the island"
    start "goattv://play?name=Orbit%20Movies" -UITestIsland 1 && sleep 15
    for i in 01 02 03 04 05 06 07 08 09 10 11 12 13 14 15; do shot 80-island-$i; sleep 5; done
    start "goattv://play?name=Orbit%20Movies" -AppColors light && sleep 14
    tap Favourite 0.7
    shot 81-island-favourite
    sleep 4
    point 1200 700 5
    "$TOOL" key 125; "$TOOL" key 125; sleep 0.7
    shot 82-island-volume
    sleep 4
    # O 1 e o 2: o canal 12, que abre logo a seguir (não há mais nenhum que comece assim).
    "$TOOL" key 18; sleep 0.7
    shot 83-island-number
    "$TOOL" key 19; sleep 7
    sees "Daily World" typed-number
    shot 83-island-number-opened
    # Um cartão a sério: em pausa há uns segundos, mudar de canal pergunta primeiro. O Esc é ficar; o botão muda.
    "$TOOL" key 49; sleep 8
    tap "Reel 24" 1.5
    sees "Stay here" question
    shot 85-island-question
    "$TOOL" key 53; sleep 1
    gone "Stay here" question-esc
    tap "Reel 24" 1.5
    tap "Change channel" 7
    gone "Change channel" question-answered
    moving 85-island-question-changed
    start "goattv://play?name=Orbit%20Movies" -UITestIsland 1 -AppleLanguages "(ar)" -AppColors light && sleep 15
    for i in 01 02 03 04 05 06 07 08; do shot 84-island-arabic-$i; sleep 5; done
}

# Um canal ao ritmo do relógio: em pausa contam-se os segundos que passam, a gravar os que o ficheiro já tem (tudo desde que o canal abriu), e
# mudar de canal pergunta primeiro.
counting() {
    note "counting: behind live, and what a recording has"
    counted() { "$TOOL" read GoatTV "island:small:$1" | sed "s/[^0-9:]//g" | awk -F: "{ n = 0; for (i = 1; i <= NF; i++) n = n * 60 + \$i; print n }"; }
    near() { # <o que diz> <o que o relógio diz> <folga> <o quê>
        local off=$((${1:-999} - $2))
        if [ ${off#-} -le $3 ]; then note "$4: $1 s (the clock says $2)"; else bad "$4: ${1:-nothing} s, and the clock says $2"; fi
    }
    start "goattv://play?name=Orbit%20Movies"
    local opened began
    opened=$(date +%s); sleep 15
    began=$(date +%s); "$TOOL" key 49; sleep 7
    near "$(counted behind)" $(($(date +%s) - began)) 2 "behind live"
    shot 86-paused
    tap "Go live*" 3
    tap Record 5
    near "$(counted recording)" $(($(date +%s) - opened)) 8 "in the recording"
    shot 86-recording
    tap "Reel 24" 1.5
    sees "Stop recording and switch" recording-question
    shot 86-recording-question
    tap "Keep recording (stay on this channel)" 1.5
    gone "Stop recording and switch" recording-kept
    sees "Stop recording" recording-kept
    tap "Reel 24" 1.5
    tap "Stop recording and switch" 7
    gone "Stop recording" recording-stopped
    moving 86-after-the-question
    # O ficheiro fica onde a pessoa o procura.
    if ls ~/Movies/GoatTV/*.ts >/dev/null 2>&1; then note "recordings in Movies/GoatTV: $(ls ~/Movies/GoatTV/*.ts | wc -l | tr -d " ")"; else bad "no recording in Movies/GoatTV"; fi
}

lists() {
    for list in plain bare; do
        note "the list \"$list\""
        LIST=$SITE/$list.m3u
        quit
        # (O guia e as imagens da outra ficavam guardados.)
        rm -rf ~/Library/Caches/"$BUNDLE"
        start && sleep 9
        shot "74-$list-home"
        tap Channels 3
        shot "74-$list-channels"
        tap "TV guide" 3
        shot "74-$list-guide"
        watch
        hud
        shot "74-$list-watching"
        press 3
        sleep 3
        hud
        whole "74-$list-full"
        press 53
        sleep 2
    done
    LIST=$SITE/demo.m3u
}

# Os menus que saem de uma linha, os números no canto da imagem, os canais de reserva, uma versão nova, e o PIN.
menus() {
    note "a new version: a line, and a card when it is opened"
    start "goattv://play?name=Orbit%20Movies" -LogClicks YES -UITestSpare 1 -UITestUpdate 1 -UITestSettings "favorite_lists_on=true" && sleep 18
    sees "A new GoatTV is ready" update
    whole 24-update-line
    tap "A new GoatTV is ready" 2
    whole 24-update-open
    tap Later 2
    gone Later update-closed

    note "the menu of a channel, with the favourite lists"
    menu "Nova Films"
    whole 24-channel-menu
    sees Watch channel-menu
    tap Favourite 1.5
    whole 24-channel-lists
    tap "New list" 1.5
    whole 24-channel-new-list
    press 53; press 53
    gone "New list" channel-menu-closed
    tap Channels 3
    "$TOOL" right GoatTV 560 330; sleep 1.5
    whole 24-card-menu
    press 53
    watch Orbit%20Movies 8

    note "the numbers of the channel"
    hud; tap More; tap "Stream info" 3
    whole 24-numbers
    press 53
    whole 24-numbers-small
    sleep 8
    whole 24-numbers-gone

    note "the backup channels"
    tap "Backup channel" 4
    whole 24-sources
    tap "Add a channel" 3
    "$TOOL" type atlas; sleep 2
    whole 24-sources-search
    press 125; press 36; sleep 1
    whole 24-sources-added
    # Com as setas e o Enter: pegar na linha, mudá-la de sítio e pousá-la.
    press 126; press 126; press 36
    whole 24-sources-in-the-hand
    press 125; press 36
    whole 24-sources-moved
    press 53; sleep 1
    gone "Add a channel" sources-closed

    note "a second channel, picked with its name"
    tap "Add channel" 2
    tap Demo 1.5
    tap Search 1.5
    "$TOOL" type atlas; sleep 2
    whole 24-second-search
    sees "Atlas Plus, 6" second-search
    press 53; press 53; press 53; press 53
    gone Demo second-closed

    note "the PIN, and what fits in the same menu in Arabic"
    # (Os canais de um grupo bloqueado nem aparecem; um canal bloqueado vê-se, com o cadeado.)
    start "goattv://play?name=Orbit%20Movies" -UITestSettings "pin=1234,locked_channels=[demo:atlas],locked_groups=[demo:News]" && sleep 14
    watch Atlas%20Plus 3
    whole 24-pin
    for key in 25 25 25 25; do "$TOOL" key $key; sleep 0.3; done; sleep 1
    whole 24-pin-wrong
    sleep 2
    for key in 18 19 20 21; do "$TOOL" key $key; sleep 0.3; done; sleep 0.7
    whole 24-pin-right
    sleep 8
    moving 24-pin-watching
    # Um grupo: escolhido no nome do de agora, pede o PIN; o Esc é não.
    tap All 1.5
    whole 24-groups-of-the-list
    tap News 2
    whole 24-pin-group
    press 53
    gone "Enter the parental PIN" pin-esc
    # Uma ligação (ou um lembrete) para um canal de um grupo bloqueado pede-o também.
    open -a "$APP" "goattv://play?playlist=demo&channel=harbor"; sleep 3
    whole 24-pin-link
    sees "Enter the parental PIN" pin-link
    press 53
    start "goattv://play?name=Orbit%20Movies" -AppleLanguages "(ar)" -UITestSpare 1 && sleep 14
    "$TOOL" right GoatTV 150 300; sleep 1.5
    whole 24-channel-menu-arabic
    press 53
}

# "MAC_PARTS": só estas partes ("watching menus"). (As páginas seguem-se ao que se fez a ver: a app fica aberta, com os favoritos e as gravações.)
if "$TOOL" allowed - | grep -q "mouse true windows true"; then
    for part in ${MAC_PARTS:-opening searching watching pages menus island counting looks lists}; do $part; done
else
    bad "no permission to use the mouse here"
fi
quit

grep -n "closed unexpectedly" "$SHOTS/app.log"
# Um canal que parou com a ligação a dar é avaria do leitor: os daqui dão sempre.
grep "GoatFreeze" "$SHOTS/app.log" && bad "a channel froze"
cp ~/Library/Logs/DiagnosticReports/GoatTV* "$SHOTS/" 2>/dev/null
ls -la "$SHOTS"
exit $FAILED
