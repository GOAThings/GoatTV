#!/bin/bash
# A app do iPad e do iPhone no simulador, com a lista de demonstração: os testes de interface (UITests/PhoneUITests.swift) usam-na com o
# dedo, como uma pessoa, e guardam uma imagem de cada passo. Depois, as páginas do iPhone de duas versões, para ver se alguma mudança lhes
# tocou. Falha se um toque não fizer o que devia ou se o vídeo não andar.
# Uso: scripts/phone-pictures.sh <pasta das imagens> [<GoatTV.app da outra versão>]
# PARTS="ipad iphone compare": o que fazer; ou só uns testes, "PadTests/testPages PadTests/testPlayer". (A app e os testes já estão compilados em
# build/sim, ver .github/workflows/iphone.yml.)
set -u
cd "$(dirname "$0")/.."
mkdir -p "$1" build/demo/scenes
OUT="$(cd "$1" && pwd)"; BEFORE="${2:-}"
NOW=build/sim/Build/Products/Debug-iphonesimulator/GoatTV.app
ID=cc.slokker.goattv.phone
FAILED=0
osascript -e 'set volume output muted true' 2>/dev/null
# (O SpringBoard do iPad às vezes cai: a pergunta do Mac ficava à frente do Simulator, e o aparelho já não rodava.)
defaults write com.apple.CrashReporter DialogType none

part() { [[ " ${PARTS:-ipad iphone compare} " == *" $1 "* ]]; }
note() { echo "== $*"; }
bad() { echo "!! $*"; FAILED=1; }

# A lista, com imagens nos programas.
xcrun swiftc -O scripts/mac-window.swift -o build/mac-window || exit 1
# (Os canais dão em direto a sério, ao ritmo do relógio.)
scripts/live-channels.sh pieces
cp -R UITests/Demo/. build/demo/
scripts/live-channels.sh list UITests/Demo/demo.m3u > build/live.m3u && cp build/live.m3u build/demo/demo.m3u
build/mac-window scenes build/demo/scenes
python3 UITests/Demo/make-guide.py build/demo && python3 scripts/demo-pictures.py build/demo scenes
(cd build/demo && exec python3 -m http.server 8765 --bind 127.0.0.1 >/dev/null 2>&1) &
SERVER=$!
scripts/live-channels.sh serve > build/live-channels.log 2>&1 &
LIVE=$!
# O que os testes não podem fazer pedem-no com um papel na pasta das imagens: rodar o aparelho, que é o Simulator que o faz (⌘← e ⌘→, como uma
# pessoa).
turn() { # <no menu do Simulator> <a tecla dele>
    open -a Simulator; sleep 1
    osascript -e "tell application \"System Events\" to tell process \"Simulator\" to click menu item \"$1\" of menu \"Device\" of menu bar 1" >> build/helper.log 2>&1 ||
        build/mac-window key "$2" cmd
    sleep 2
    screencapture -x "$OUT/mac-screen.png"
}
helper() {
    while sleep 0.3; do
        for paper in "$OUT"/*/please-*; do
            [ -e "$paper" ] || continue
            case "$paper" in
                *-left) turn "Rotate Left" 123;;
                *-right) turn "Rotate Right" 124;;
                # Um filme do que se passa no aparelho, até "cut".
                *-film) xcrun simctl io booted recordVideo --codec h264 --force "$OUT/film-$(date +%H%M%S).mp4" >> build/helper.log 2>&1 & echo $! > build/film.pid; sleep 2 ;;
                *-cut) kill -INT "$(cat build/film.pid)"; sleep 3 ;;
                # O Mac ocupado com outra coisa, durante quase dois minutos.
                *-busy) for _ in 1 2 3; do perl -e 'alarm 110; exec "yes"' > /dev/null & done ;;
                # O que a app faz nos próximos segundos, para se saber o que a prende.
                *-sample) sample "$(pgrep -x GoatTV | tail -1)" 9 -file "$OUT/sample-$(date +%H%M%S).txt" >/dev/null 2>&1 & ;;
            esac
            rm -f "$paper"
        done
    done
}
helper &
HELPER=$!
trap 'kill $SERVER $LIVE $HELPER 2>/dev/null' EXIT

# O primeiro aparelho destes que o Xcode tiver, ligado.
SIM=""
device() { # <expressão do nome>
    [ -n "$SIM" ] && xcrun simctl shutdown "$SIM" 2>/dev/null
    # (IOS="26": só um desses. Sem ela, o primeiro que houver.)
    SIM=$(xcrun simctl list devices available | awk -v want="-- iOS ${IOS:-}" '/^--/ { on = index($0, want) == 1 } on' | grep -E "$1" | head -1 | sed -E 's/.*\(([0-9A-F-]{36})\).*/\1/')
    [ -n "$SIM" ] || { bad "no device $1"; return 1; }
    note "$(xcrun simctl list devices available | awk -v id="$SIM" '/^--/ { os = $0 } index($0, id) { print os, $0 }')"
    xcrun simctl boot "$SIM" 2>/dev/null
    xcrun simctl bootstatus "$SIM" -b >/dev/null
    xcrun simctl status_bar "$SIM" override --time 9:41 --batteryState charged --batteryLevel 100
    xcrun simctl ui "$SIM" appearance dark
    open -a Simulator --args -CurrentDeviceUDID "$SIM"
    sleep 8
    # O que o leitor diz de si, o tempo todo.
    xcrun simctl spawn "$SIM" log stream --level info --style compact --predicate 'subsystem == "cc.slokker.goattv"' > "$OUT/app-${SIM%%-*}.log" 2>/dev/null &
}

# O aparelho deita-se? (Já houve um Mac em que o Simulator aceitava o "Rotate Left" e ficava em pé: nenhum teste deitado servia.)
shape() { osascript -e 'tell application "System Events" to tell process "Simulator" to get size of window 1' 2>/dev/null; }
lies() {
    local before after
    before=$(shape); turn "Rotate Left" 123; sleep 3
    after=$(shape); note "the device's window: $before, turned: $after"
    # (Sem se conseguir medir, dizem-no os testes.)
    [ -z "$before" ] || [ "$before" != "$after" ] || return 1
    turn "Rotate Right" 124; sleep 1
}

# Um simulador acabado de ligar demora meio minuto no que depois faz num instante (a rede, os tipos de letra), e um canal sem imagem ao fim de
# oito segundos dá erro: os testes só começam quando a app abre depressa. (E como da primeira vez: sem lista nenhuma.)
warm() {
    local log="$OUT/app-${SIM%%-*}.log" began seen
    for _ in 1 2 3 4 5 6; do
        xcrun simctl uninstall "$SIM" $ID 2>/dev/null
        xcrun simctl install "$SIM" "$NOW"
        seen=$(grep -c "Guide: " "$log"); began=$SECONDS
        xcrun simctl launch "$SIM" $ID -UITestPlaylist http://127.0.0.1:8765/demo.m3u >/dev/null
        until [ "$(grep -c "Guide: " "$log")" -gt "$seen" ] || [ $((SECONDS - began)) -gt 90 ]; do sleep 1; done
        note "the simulator opens the app and its guide in $((SECONDS - began)) s"
        [ $((SECONDS - began)) -lt 12 ] && break
    done
    xcrun simctl uninstall "$SIM" $ID
    return 0
}

# Testes neste aparelho: uma classe inteira, ou só alguns ("PadTests/testPages").
try() { # <pasta das imagens> <testes>...
    local out="$1"
    local only=()
    shift
    note "$*"
    for test in "$@"; do only+=(-only-testing:"GoatTVPhoneUITests/$test"); done
    mkdir -p "$OUT/$out"
    TEST_RUNNER_SHOTS="$OUT/$out" xcodebuild -project GoatTVPhone.xcodeproj -scheme GoatTV -configuration Debug -destination "platform=iOS Simulator,id=$SIM" \
        -derivedDataPath build/sim -clonedSourcePackagesDirPath build/packages -parallel-testing-enabled NO \
        -test-timeouts-enabled YES -default-test-execution-time-allowance 720 -maximum-test-execution-time-allowance 720 \
        "${only[@]}" test-without-building 2>&1 |
        tee "build/$out-tests.log" | grep --line-buffered -E "error: -|^== |Test Case .*(passed|failed)|TEST (EXECUTE )?(SUCCEEDED|FAILED)"
    grep -qE "TEST (EXECUTE )?SUCCEEDED" "build/$out-tests.log" || bad "$out"
    # O que se gravou, para se ver se falta alguma coisa no ficheiro.
    cp -R "$(xcrun simctl get_app_container "$SIM" $ID data)/Library/Application Support/recordings" "$OUT/$out/" 2>/dev/null
}

# Tudo o que há para um aparelho, ou só os testes pedidos em PARTS.
run() { # <parte> <expressão do nome> <classe>
    local tests=$3
    part "$1" || tests=$(printf "%s\n" ${PARTS:-} | grep "^$3/")
    [ -n "$tests" ] && device "$2" || return
    if [ "$1" = ipad ] && ! lies; then
        note "once more from the start"
        killall Simulator; sleep 3
        device "$2" && lies || { bad "the device does not turn"; return; }
    fi
    warm && try "$1" $tests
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

run ipad '^ *iPad (Air 11|Pro 11|\(A16\))' PadTests
# ("phone=iPhone_16e" em PARTS: outro iPhone.)
for one in ${PARTS:-}; do case $one in phone=*) PHONE="^ *$(echo "${one#phone=}" | tr _ ' ') \(" ;; esac; done
run iphone "${PHONE:-^ *iPhone 1[67]}" PhoneTests
if part compare && [ -n "$BEFORE" ] && device '^ *iPhone 1[67]'; then
    note "iPhone pages, before and now"
    pages "$BEFORE" iphone-before
    pages "$NOW" iphone-now
    for page in tv guide favorites search menu recordings; do
        note "iPhone $page: $(build/mac-window diff "$OUT/iphone-before/$page.png" "$OUT/iphone-now/$page.png") % changed"
    done
fi
[ -f build/helper.log ] && cat build/helper.log
# Um canal que parou com a ligação a dar é avaria do leitor: os daqui dão sempre.
grep -h "GoatFreeze" "$OUT"/app-*.log && bad "a channel froze"
ls -R "$OUT" | head -160
exit $FAILED
