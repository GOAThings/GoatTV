#!/bin/bash
# practice.sh APP — a app já pronta (a pasta com o GoatTV.exe) corre uma vez sozinha, calada, com canais a fingir, e o Java guarda o código que ela
# usou em APP/app/goattv.aot: a partir daí abre em pouco mais de metade do tempo. Sem esse ficheiro abre na mesma, só mais devagar. JDK: a pasta de um JDK 25.
set -euo pipefail
APP="$1"; cd "$(dirname "$0")/../.."; CFG="$APP/app/GoatTV.cfg"; CACHE="$APP/app/goattv.aot"; PORT=8798; WEB=8765
D=$(mktemp -d); mkdir "$D/www"; cp "$CFG" "$D/GoatTV.cfg"; SERVER=
finish() {
    cp "$D/GoatTV.cfg" "$CFG"
    [ -n "${LOOK:-}" ] && { mkdir -p "$LOOK"; cp "$D/log.txt" "$LOOK/practice-log.txt"; cp "$D"/data/files/*.txt "$D"/data/files/*.log "$APP"/../../GoatTV/files/*.txt "$APP"/*.log "$LOOK/"; } 2>/dev/null || true
    [ -n "$SERVER" ] && kill "$SERVER" 2>/dev/null || true; rm -rf "$D"; }
trap finish EXIT
# 60 canais em três grupos, com guia de há duas horas até amanhã.
cp app/src/debug/assets/goatcore/h264_aac.ts "$D/www/live.ts"; cp app/src/main/res/mipmap-xxxhdpi/ic_launcher.png "$D/www/logo.png"
{ echo "#EXTM3U x-tvg-url=\"http://127.0.0.1:$WEB/guide.xml\""; for i in $(seq 1 60); do
    echo "#EXTINF:-1 tvg-id=\"c$i\" tvg-logo=\"http://127.0.0.1:$WEB/logo.png\" group-title=\"Group $((i % 3 + 1))\",Channel $i"; echo "http://127.0.0.1:$WEB/live.ts?$i"; done; } > "$D/www/demo.m3u"
NOW=$(date +%s); { echo '<?xml version="1.0" encoding="UTF-8"?><tv>'; for i in $(seq 1 60); do echo "<channel id=\"c$i\"><display-name>Channel $i</display-name></channel>"; done
    for h in $(seq -2 24); do a=$(date -u -d "@$((NOW + h * 3600))" +%Y%m%d%H0000); b=$(date -u -d "@$((NOW + h * 3600 + 3600))" +%Y%m%d%H0000)
        for i in $(seq 1 60); do echo "<programme start=\"$a +0000\" stop=\"$b +0000\" channel=\"c$i\"><title>Programme $((h + 3))</title><desc>What it is about.</desc><icon src=\"http://127.0.0.1:$WEB/logo.png\"/></programme>"; done; done; echo '</tv>'; } > "$D/www/guide.xml"
"$(cygpath -u "$JDK")/bin/jwebserver.exe" -b 127.0.0.1 -p $WEB -d "$(cygpath -w "$D/www")" > "$D/web.txt" 2>&1 & SERVER=$!
grep -v "AOTCache\|ErrorFile" "$D/GoatTV.cfg" > "$CFG"
{ echo "java-options=-Dgoat.practice=true"; echo "java-options=-Dgoat.data=$(cygpath -m "$D")/data"; echo "java-options=-XX:ErrorFile=$(cygpath -m "$D")/data/files/native_crash.txt"; echo "java-options=-XX:AOTCacheOutput=$(cygpath -m "$CACHE")"; } >> "$CFG"
( cd "$APP"; x=0; ./GoatTV.exe --silent --quiet --remote $PORT --demo "http://127.0.0.1:$WEB/demo.m3u" --size 1000x700 --at 0,0 > "$D/log.txt" 2>&1 || x=$?; echo "fechou-se com $x" >> "$D/log.txt" ) &
g() { curl -s -m 8 "http://127.0.0.1:$PORT/$1" > /dev/null || true; }
c() { g "click?x=$1&y=$2&button=1&count=1&hold=0"; sleep "${3:-2}"; }
look() { [ -n "${LOOK:-}" ] && { mkdir -p "$LOOK"; curl -s -m 20 -G --data-urlencode "file=$(cygpath -m "$(cd "$LOOK" && pwd)")/practice-$1.png" "http://127.0.0.1:$PORT/shot" > /dev/null || true; }; return 0; }
up=; for _ in $(seq 1 120); do curl -s -m 3 "http://127.0.0.1:$PORT/move?x=5&y=5" > /dev/null && { up=1; break; }; sleep 0.5; done
[ -n "$up" ] || { echo "a app não abriu"; tail -30 "$D/log.txt"; exit 1; }
sleep 12; look 1
# Um canal, os botões do leitor, os menus deles, outro canal, e as páginas todas do menu do lado.
c 281 256 9; look 2; g "move?x=500&y=400"; sleep 0.4; g "move?x=510&y=405"; sleep 0.6; look 3; for k in 34 34 77 27; do g "key?code=$k"; sleep 2.5; look "key-$k"; done; g "key?code=27"; sleep 2
for y in 121 203 244 285 162; do c 112 $y 3; look "page-$y"; for _ in 1 2 3; do g "wheel?x=600&y=450&by=3"; sleep 0.4; done; done; c 31 83 3; look page-home  # (na página do guia o menu do lado fica só com os ícones)
powershell.exe -NoProfile -Command "Get-Process GoatTV -ErrorAction SilentlyContinue | Where-Object MainWindowHandle -ne 0 | ForEach-Object { [void]\$_.CloseMainWindow() }"
# Ao fechar, o Java ainda trabalha no ficheiro um bocado, noutro processo.
for _ in $(seq 1 90); do [ -f "$CACHE" ] && ! ls "$APP"/app/*.aot.config > /dev/null 2>&1 && break; sleep 2; done; sleep 3; rm -f "$APP"/app/*.aot.config
[ -f "$CACHE" ] || { echo "o Java não guardou nada"; tail -5 "$D/log.txt"; exit 1; }
echo "arranque: $(du -m "$CACHE" | cut -f1) MB"
