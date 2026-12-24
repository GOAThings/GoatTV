#!/bin/bash
# A app no iPad (simulador) com a lista de demonstração: usa-a com o dedo, como uma pessoa, e guarda imagens dela, deitada e ao alto,
# com as cores todas, numa coluna estreita e em alemão e árabe. Depois, no iPhone, as mesmas páginas de duas versões, para ver se
# alguma mudança lhe tocou. Falha se um toque não fizer o que devia ou se o vídeo não andar (ver .github/workflows/iphone.yml).
# Uso: scripts/ipad-pictures.sh <pasta das imagens> <GoatTV.app do simulador> [<a outra, a de antes>]
# PARTS="ipad player compare": o que fazer (o iPad, o leitor do iPhone, e as páginas do iPhone das duas versões).
set -u
cd "$(dirname "$0")/.."
OUT="$1"; NOW="$2"; BEFORE="${3:-}"
TOOL=build/mac-window
ID=cc.slokker.goattv.phone
LIST=http://127.0.0.1:8765/demo.m3u
FAILED=0
mkdir -p "$OUT" build/demo/scenes
xcrun swiftc -O scripts/mac-window.swift -o "$TOOL" || exit 1
osascript -e 'set volume output muted true' 2>/dev/null

note() { echo "== $*"; }
bad() { echo "!! $*"; FAILED=1; }

cp -R UITests/Demo/. build/demo/
"$TOOL" scenes build/demo/scenes
python3 UITests/Demo/make-guide.py build/demo && python3 scripts/demo-pictures.py build/demo scenes
(cd build/demo && exec python3 -m http.server 8765 --bind 127.0.0.1 >/dev/null 2>&1) &
trap 'kill $! 2>/dev/null' EXIT

# O primeiro aparelho destes que o Xcode tiver, ligado e à vista.
SIM=""
device() { # <expressão do nome>
    [ -n "$SIM" ] && xcrun simctl shutdown "$SIM" 2>/dev/null
    SIM=$(xcrun simctl list devices available | grep -E "$1" | head -1 | sed -E 's/.*\(([0-9A-F-]{36})\).*/\1/')
    [ -n "$SIM" ] || { bad "no device $1"; return 1; }
    xcrun simctl boot "$SIM" 2>/dev/null
    xcrun simctl bootstatus "$SIM" -b >/dev/null
    xcrun simctl status_bar "$SIM" override --time 9:41 --batteryState charged --batteryLevel 100
    xcrun simctl ui "$SIM" appearance dark
    open -a Simulator --args -CurrentDeviceUDID "$SIM"
    sleep 10
}

install() { xcrun simctl uninstall "$SIM" $ID 2>/dev/null; xcrun simctl install "$SIM" "$1"; }

# (Os botões do leitor ficam à vista muito tempo: aqui, ler o que está no ecrã leva uns segundos.)
start() {
    xcrun simctl terminate "$SIM" $ID 2>/dev/null
    xcrun simctl launch "$SIM" $ID -UITestPlaylist "$LIST" -HudSeconds 120 "$@" >/dev/null || bad "the app does not open ($*)"
}

running() { xcrun simctl spawn "$SIM" launchctl list 2>/dev/null | grep -q "$ID" || bad "the app closed by itself ($1)"; }
shot() { xcrun simctl io "$SIM" screenshot "$OUT/$1.png" >/dev/null 2>&1 || bad "no picture $1"; }

# Um toque no que tem este texto (o Simulador diz ao Mac o que a app mostra); espera por ele uns segundos.
find_() { # <tap ou hold> <texto> [segundos depois]
    open -a Simulator
    local until=$((SECONDS + 12))
    while :; do
        "$TOOL" "$1" Simulator "$2" 2>/dev/null && { sleep "${3:-2}"; return; }
        [ $SECONDS -lt $until ] || break
    done
    bad "\"$2\" is not on screen"
}
tap() { find_ tap "$@"; }
hold() { find_ hold "$@"; }
sees() { "$TOOL" sees Simulator "$1" >/dev/null 2>&1 || bad "$2: \"$1\" is not on screen"; }
touch_() { open -a Simulator; "$TOOL" touch Simulator "$1" "$2"; sleep "${3:-1}"; }
swipe() { open -a Simulator; "$TOOL" swipe Simulator "$1" "$2" "$3" "$4"; sleep 1.5; }

# O vídeo anda? Duas imagens com uns segundos no meio.
moving() { # <nome> [parte da imagem]
    shot "$1-a"; sleep 3; shot "$1-b"
    local changed
    changed=$("$TOOL" diff "$OUT/$1-a.png" "$OUT/$1-b.png" "${@:2}")
    note "$1: the picture changed by $changed %"
    [ "${changed:-0}" -ge 5 ] || bad "$1: the video does not move"
}

# ⌘← no Simulador: deita o iPad; ⌘→ põe-no outra vez ao alto.
wide_() {
    xcrun simctl io "$SIM" screenshot build/side.png >/dev/null 2>&1
    [ "$(sips -g pixelWidth build/side.png | awk '/pixelWidth/ { print $2 }')" -gt "$(sips -g pixelHeight build/side.png | awk '/pixelHeight/ { print $2 }')" ]
}
lie() { for _ in 1 2 3; do wide_ && return; open -a Simulator; sleep 1; "$TOOL" key 123 cmd; sleep 4; done; wide_ || bad "the device does not lie down"; }
stand() { for _ in 1 2 3; do wide_ || return; open -a Simulator; sleep 1; "$TOOL" key 124 cmd; sleep 4; done; }

# MARK: O iPad

ipad_wide() {
    note "follow the system: dark, then light, with the app open"
    start -PhoneTab menu; sleep 14
    tap Appearance; shot 01-appearance-dark
    xcrun simctl ui "$SIM" appearance light; sleep 4; shot 02-appearance-follows-light
    xcrun simctl ui "$SIM" appearance dark; sleep 3

    note "home and a channel"
    start -AppColors black; sleep 16
    shot 10-home
    tap Watch 10
    tap Favourite 1
    shot 11-channel-hud
    tap Audio; shot 12-audio
    touch_ 0.2 0.9
    tap Subtitles; shot 13-subtitles
    touch_ 0.2 0.9
    # Um toque na imagem esconde os botões; outro mostra-os.
    touch_ 0.35 0.3; moving 14-channel
    touch_ 0.35 0.3; sees Subtitles "a touch on the picture"
    tap "Full screen" 3; shot 15-full-hud
    touch_ 0.5 0.4 2; shot 16-full
    touch_ 0.5 0.4
    tap Channels; shot 17-strip
    tap "Reel 24" 9; shot 18-strip-changed
    tap More; shot 19-more
    touch_ 0.1 0.5
    tap "Exit full screen" 3
    tap Favourite 1
    running "the player"

    note "the pages"
    tap "Home screen" 4; moving 20-home-live
    swipe 0.6 0.85 0.6 0.35; shot 20-home-scrolled
    tap Channels 4; shot 21-channels
    hold "Arena Sport 1" 1; shot 22-channel-menu
    touch_ 0.95 0.95
    tap List 2; shot 23-channels-list
    tap Pictures 1
    tap "TV guide" 4; tap All 2; shot 24-guide
    touch_ 0.62 0.45 1; shot 25-guide-balloon
    swipe 0.9 0.6 0.5 0.6; shot 26-guide-later
    swipe 0.3 0.8 0.3 0.4; shot 27-guide-names
    # (Conforme a hora a que se corre, há a noite de hoje, o dia de amanhã, ou os dois.)
    if "$TOOL" sees Simulator Tonight >/dev/null 2>&1; then tap Tonight 2; else tap Tomorrow 2; fi
    shot 28-guide-evening
    tap Favourites 2; shot 29-favourites
    tap Reorder 1; tap "Reorder ↓" 1; shot 29-favourites-order; tap Done 1
    tap Recordings 2; shot 30-recordings
    tap Settings 2; shot 31-settings
    tap "Channel or programme" 2; shot 32-search
    "$TOOL" type arena; sleep 3; shot 33-search-results
    tap Close 1; tap Close 1; shot 34-search-closed
    running "the pages"

    note "several channels"
    tap "Home screen" 2; tap Watch 4
    tap "Add channel" 3; shot 35-add-channel
    tap Entertainment; tap "Atlas Plus" 10
    shot 36-two-channels
    tap "Add channel" 3; tap Entertainment; tap "Fable Kids" 10
    shot 37-three-channels
    tap "TV guide" 3; shot 38-three-in-the-corner
    running "several channels"
}

ipad_looks() {
    note "every page in light"
    start -AppColors light; sleep 14; shot 40-light-home
    tap Watch 8; shot 41-light-channel
    tap Audio; shot 41-light-audio; touch_ 0.2 0.9
    tap "Home screen" 3; tap Channels 3; shot 41-light-channels
    tap "TV guide" 3; touch_ 0.62 0.45 1; shot 41-light-guide
    for page in Favourites Recordings Settings; do tap $page 3; shot 41-light-$page; done
    tap Appearance 2; shot 42-light-appearance
    for look in navy graphite channel warm; do
        note "$look"
        start -AppColors $look; sleep 14; shot 40-$look-home
        tap Settings 2; tap Appearance 2; shot 42-$look-appearance
    done
    start -AppColors navy -PhoneTab guide; sleep 14; shot 43-navy-guide
}

ipad_words() {
    note "German and Arabic"
    start -AppColors black -AppleLanguages "(de)" -AppleLocale de_DE; sleep 14; shot 50-german-home
    tap Ansehen 8; shot 51-german-channel
    start -AppColors light -AppleLanguages "(ar)" -AppleLocale ar_AE; sleep 14; shot 52-arabic-home
    start -AppColors light -AppleLanguages "(ar)" -AppleLocale ar_AE -PhoneTab guide; sleep 14; shot 53-arabic-guide
}

ipad_tall() {
    note "standing up"
    start -AppColors black; sleep 14; shot 60-tall-home
    tap Groups 2; shot 61-tall-menu
    touch_ 0.9 0.5
    tap Watch 8; shot 62-tall-channel
    tap "Full screen" 3; shot 63-tall-full
    tap "Exit full screen" 3
    tap "Home screen" 2; tap Channels 3; shot 64-tall-channels
    tap List 2; shot 65-tall-channels-list; tap Pictures 1
    tap "TV guide" 3; shot 66-tall-guide
    tap Settings 3; shot 67-tall-settings
    start -AppColors light; sleep 14; shot 68-tall-light-home
}

# Ao lado de outra app (o desenho do iPhone), com as cores do iPad.
ipad_narrow() {
    for look in black light navy; do
        note "narrow, $look"
        start -PadWidth 400 -AppColors $look; sleep 14; shot 70-narrow-$look-home
        touch_ 0.24 0.19 8; shot 71-narrow-$look-channel
        for page in guide favorites search menu; do start -PadWidth 400 -AppColors $look -PhoneTab $page; sleep 10; shot 72-narrow-$look-$page; done
    done
}

# MARK: O iPhone, antes e agora

iphone() { # <pasta>
    mkdir -p "$OUT/$1"
    start; sleep 18; shot "$1/home"
    # (O cartão do último canal é um botão inteiro.)
    touch_ 0.4 0.28 12; shot "$1/channel"
    for page in guide favorites search menu recordings; do
        start -PhoneTab $page; sleep 10
        # (A grelha só dá pelo guia que chega no minuto seguinte.)
        [ $page = guide ] && sleep $((65 - 10#$(date +%S)))
        shot "$1/$page"
    done
    start; sleep 14; touch_ 0.4 0.28 8; lie; touch_ 0.5 0.4; shot "$1/full"; stand
}

# O leitor do iPhone (os botões ao alto e deitado, a folha do "Mais", a fila dos canais, dois canais, e em árabe e alemão).
iphone_player() {
    note "iPhone, the player: standing up"
    mkdir -p "$OUT/iphone-player"
    start; sleep 18; touch_ 0.4 0.28 12; shot iphone-player/01-standing
    # Um toque na imagem esconde os botões; outro mostra-os. Dois seguidos num dos lados saltam 30 segundos.
    touch_ 0.5 0.14; shot iphone-player/02-hidden
    touch_ 0.5 0.14; sees Subtitles "a touch on the picture"
    "$TOOL" twice Simulator 0.12 0.14; sleep 0.3; shot iphone-player/03-jump
    tap Channels 2; shot iphone-player/04-list-at-the-channel
    tap More 2; shot iphone-player/05-more
    swipe 0.5 0.8 0.5 0.3; shot iphone-player/06-more-all
    tap Close 2
    tap Audio 2; shot iphone-player/07-audio; tap Cancel 2
    running "the player"

    note "iPhone, the player: lying down"
    tap "Full screen" 4; wide_ || lie
    shot iphone-player/10-lying
    tap Channels 2; shot iphone-player/11-lying-channels
    tap "Reel 24" 9; shot iphone-player/12-lying-changed
    tap All 2; shot iphone-player/13-lying-groups; touch_ 0.9 0.3
    tap More 2; shot iphone-player/14-lying-more; tap Close 2
    stand

    note "iPhone, the player: two channels"
    tap More 2; tap "Second channel" 3; shot iphone-player/20-second
    tap Entertainment; tap "Atlas Plus" 10; shot iphone-player/21-two-standing
    lie; shot iphone-player/22-two-lying; stand
    tap "Close this channel" 2
    tap Back 3; shot iphone-player/23-small-player
    running "two channels"

    note "iPhone in Arabic and German"
    start -AppleLanguages "(ar)" -AppleLocale ar_AE; sleep 18; shot iphone-player/30-arabic-home
    touch_ 0.4 0.28 12; shot iphone-player/31-arabic-standing
    lie; shot iphone-player/32-arabic-lying; stand
    for page in guide menu; do start -AppleLanguages "(ar)" -AppleLocale ar_AE -PhoneTab $page; sleep 12; shot iphone-player/33-arabic-$page; done
    start -AppleLanguages "(de)" -AppleLocale de_DE; sleep 18; touch_ 0.4 0.28 12; shot iphone-player/34-german-standing
    lie; shot iphone-player/35-german-lying; stand
}

part() { [[ " ${PARTS:-ipad player compare} " == *" $1 "* ]]; }

part ipad && device '^ *iPad (Air 11|Pro 11|\(A16\))' && {
    install "$NOW"
    ipad_tall
    ipad_narrow
    start; sleep 8; lie
    ipad_wide
    ipad_looks
    ipad_words
    xcrun simctl spawn "$SIM" log show --last 40m --info --predicate 'subsystem == "cc.slokker.goattv"' --style compact > build/ipad.log 2>/dev/null
}
part player && device '^ *iPhone 1[67]' && {
    install "$NOW"
    iphone_player
}
if part compare && [ -n "$BEFORE" ]; then
    device '^ *iPhone 1[67]' && {
        note "iPhone, before and now"
        install "$BEFORE"; iphone iphone-before
        install "$NOW"; iphone iphone-now
        for page in home guide favorites search menu recordings channel full; do
            note "iPhone $page: $("$TOOL" diff "$OUT/iphone-before/$page.png" "$OUT/iphone-now/$page.png") % changed"
        done
    }
fi
# (Metade do tamanho chega para as ver, e descarregam-se depressa.)
find "$OUT" -name "*.png" -print0 | xargs -0 sips -Z 1640 >/dev/null 2>&1
ls -R "$OUT" | head -120
exit $FAILED
