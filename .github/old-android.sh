#!/bin/bash
# old-android.sh phone|tv — para .github/workflows/old-android.yml: abre a app num emulador, com três canais inventados e um guia servidos aqui,
# toca um e abre o guia. Falha se a app fechar. As imagens e o registo ficam em shots.
KIND=$1; APP=cc.slokker.itv.debug; ADB=$ANDROID_HOME/platform-tools/adb; mkdir -p shots www; bad=0
# Os canais: um padrão de teste com um tom baixo; o guia: uma hora de cada vez, de ontem a amanhã.
ffmpeg -nostdin -loglevel error -f lavfi -i testsrc2=s=1280x720:r=25 -f lavfi -i sine=f=300 -t 180 -c:v libx264 -preset ultrafast -g 25 -pix_fmt yuv420p -c:a aac -b:a 96k -f mpegts www/a.ts
{ echo '#EXTM3U x-tvg-url="http://127.0.0.1:8765/guide.xml"'
  for i in 1 2 3; do echo "#EXTINF:-1 tvg-id=\"c$i\" group-title=\"Test\" catchup=\"append\" catchup-days=\"3\" catchup-source=\"?utc={utc}&end={utcend}\",Channel $i"; echo "http://127.0.0.1:8765/a.ts?c=$i"; done; } > www/list.m3u
{ echo '<?xml version="1.0" encoding="UTF-8"?><tv>'; for i in 1 2 3; do echo "<channel id=\"c$i\"><display-name>Channel $i</display-name></channel>"; done
  for i in 1 2 3; do for h in $(seq -24 24); do
    echo "<programme channel=\"c$i\" start=\"$(date -u -d "$(date -u +%Y-%m-%dT%H:00) $h hours" +%Y%m%d%H%M%S) +0000\" stop=\"$(date -u -d "$(date -u +%Y-%m-%dT%H:00) $((h + 1)) hours" +%Y%m%d%H%M%S) +0000\"><title>Programme $i/$((h + 24))</title><desc>A test.</desc></programme>"; done; done; echo '</tv>'; } > www/guide.xml
(cd www && python3 -m http.server 8765 > /dev/null 2>&1 &)
$ANDROID_HOME/emulator/emulator -avd old -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect > shots/emulator.txt 2>&1 &
timeout 420 $ADB wait-for-device; for i in $(seq 1 150); do [ "$($ADB shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = 1 ] && break; sleep 3; done
s() { $ADB shell "$@" | tr -d '\r'; }
echo "Android $(s getprop ro.build.version.release), $(s getprop ro.product.model)"
s settings put global window_animation_scale 1 > /dev/null; s input keyevent 82; $ADB reverse tcp:8765 tcp:8765 > /dev/null; sleep 10
$ADB install -r $(find app/build/outputs/apk/debug -name "*.apk" | head -1) || exit 1
shot() { $ADB exec-out screencap -p > shots/$1.png; }
# (Os textos da app não se leem de fora: toca-se no sítio deles, num ecrã de 1920x1080 e, no tablet, de 1920x1200.)
tap() { s input tap $1 $2; }
alive() {
  local n; n=$($ADB logcat -d | grep -A1 "FATAL EXCEPTION" | grep -c "Process: $APP")
  if [ -z "$(s "ps | grep $APP")" ] || [ "$n" != 0 ]; then echo "CLOSED at: $1 ($n)"; bad=1; else echo "open: $1"; fi
}
start() { s am start -n $APP/cc.slokker.itv.MainActivity "$@" > /dev/null; }
$ADB logcat -c; start --es demo_m3u http://127.0.0.1:8765/list.m3u --es demo_name Test; sleep 45; shot 1-open; alive "first start"
if [ $KIND = tv ]; then
  s input keyevent 23; sleep 12; shot 2-bar; alive "a channel"; s input keyevent 20; sleep 3; s input keyevent 23; sleep 12; shot 3-second; alive "OK twice"
  s input keyevent 4; sleep 2; s input keyevent 172; sleep 10; shot 4-guide; alive "the guide"
  s input keyevent 4; sleep 3; s input keyevent 82; sleep 6; shot 5-menu; alive "the menu key"
else
  tap 217 735; sleep 15; shot 2-channel; alive "a channel"
  # (A sair do ecrã inteiro o telemóvel fica ao alto.)
  s input keyevent 4; sleep 5; tap 337 1865; sleep 10; shot 3-guide; alive "the guide"
  tap 957 1865; sleep 6; shot 4-settings; alive "the settings"
  # O mesmo, num tablet. (O ecrã inicial do Android 7 não aguenta a mudança: fica desligado.)
  s pm disable-user com.android.launcher3 > /dev/null; s am force-stop $APP; s wm size 1920x1200; s wm density 240; sleep 4; start; sleep 25; shot 5-tablet; alive "a tablet"
  tap 488 445; sleep 15; shot 6-tablet-channel; alive "a channel on a tablet"
  s input keyevent 4; sleep 3; tap 143 345; sleep 12; shot 7-tablet-guide; alive "the guide on a tablet"
  tap 139 629; sleep 8; shot 8-tablet-settings; alive "the settings on a tablet"
fi
echo "--- the player"; $ADB logcat -d | grep -iE "GoatCore" | tail -12 | cut -c1-200
echo "--- faults"; $ADB logcat -d | grep -A25 "FATAL EXCEPTION" | cut -c1-220 | head -80; $ADB logcat -d | grep -E "NoSuchMethodError|NoClassDefFoundError|VerifyError" | sort -u | cut -c1-220 | head -20
$ADB logcat -d > shots/logcat.txt; $ADB emu kill > /dev/null 2>&1
exit $bad
