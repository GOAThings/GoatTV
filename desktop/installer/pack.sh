#!/bin/bash
# pack.sh OUT — o instalador do GoatTV para Windows (GoatTV-Setup-X.exe, ver goattv.iss), com o Java da app lá dentro, a partir do que o Gradle
# deixou em desktop/build/app (`gradlew :desktop:runFile -Pgoat.release=true`, com a parte nativa já compilada). JDK: a pasta de um JDK 25.
# ISCC: o compilador do Inno Setup 6. PRACTICE=no: sem o ensaio que a faz abrir mais depressa (practice.sh).
# TEST=yes: em vez do instalador, a pasta da app comprimida (GoatTV-test-X.7z), sem ensaio.
set -euo pipefail
OUT="${1:?pack.sh OUT}"; cd "$(dirname "$0")/../.."; : "${JDK:?a pasta de um JDK 25}"; JB="$(cygpath -u "$JDK")/bin"
ISCC="${ISCC:-/c/Program Files (x86)/Inno Setup 6/ISCC.exe}"; [ -n "${TEST:-}" ] || [ -x "$ISCC" ] || { echo "sem o Inno Setup em $ISCC"; exit 1; }
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT; mkdir -p "$W/in/native" "$OUT"
# Os jar da app, todos numa pasta (dois com o mesmo nome levam o do pacote à frente).
sed -n 's/^-cp "\(.*\)"\r\{0,1\}$/\1/p' desktop/build/app/run.txt | tr ';' '\n' | while read -r j; do
    n=$(basename "$j"); [ -e "$W/in/$n" ] && n="$(basename "$(dirname "$(dirname "$(dirname "$j")")")")-$n"; cp "$j" "$W/in/$n"
done
cp desktop/build/app/native/*.dll "$W/in/native/"
echo "$(ls "$W/in"/*.jar | wc -l) jar, $(ls "$W/in/native" | wc -l) dll"
# Do Java só o que a app usa, por comprimir: abre mais depressa, e o instalador comprime melhor. (O java.exe fica: é ele que, ao fechar, guarda o ensaio.)
"$JB/jlink.exe" --add-modules java.se,jdk.unsupported,jdk.unsupported.desktop,jdk.crypto.ec,jdk.crypto.cryptoki,jdk.crypto.mscapi,jdk.charsets,jdk.localedata,jdk.zipfs,jdk.accessibility,jdk.management,jdk.httpserver \
    --strip-debug --no-header-files --no-man-pages --compress zip-0 --output "$(cygpath -m "$W/java")"
V=$(grep -oE 'versionName *= *"[^"]+"' app/build.gradle.kts | head -1 | grep -oE '[0-9]+(\.[0-9]+)+')
# Sem limites, o Java só arruma a memória a partir de um quarto da do computador e nunca a devolve; uma lista de 60 000 canais precisa de uns 100 MB.
OPTIONS=(-Dgoat.native='$APPDIR/native' -XX:ErrorFile='$ROOTDIR/../../GoatTV/files/native_crash.txt' --enable-native-access=ALL-UNNAMED --sun-misc-unsafe-memory-access=allow
    -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -Xms32m -Xmx512m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -XX:G1PeriodicGCInterval=20000 -XX:ParallelGCThreads=2
    -XX:ConcGCThreads=1 -XX:G1ConcRefinementThreads=2 -XX:MarkStackSize=512k -XX:+UseCompactObjectHeaders
    # O que o ensaio guardou usa-se no sítio para que foi feito, em vez de ser refeito em cada arranque (menos 55 MB). Só serve com estas mesmas opções.
    -XX:+UnlockDiagnosticVMOptions -XX:ArchiveRelocationMode=0 -XX:AOTCache='$APPDIR/goattv.aot')
JAVA=(); for o in "${OPTIONS[@]}"; do JAVA+=(--java-options "$o"); done
"$JB/jpackage.exe" --type app-image --name GoatTV --app-version "$V" --vendor GOAT --description GoatTV --copyright "GPL-3.0" --input "$(cygpath -m "$W/in")" --main-jar desktop.jar \
    --main-class cc.slokker.itv.desktop.MainKt --runtime-image "$(cygpath -m "$W/java")" --icon desktop/icon/goattv.ico --dest "$(cygpath -m "$W/out")" "${JAVA[@]}"
if [ -n "${TEST:-}" ]; then (cd "$W/out" && 7z a -mx=5 -bso0 -bsp0 "$(cygpath -aw "$OLDPWD/$OUT")\\GoatTV-test-$V.7z" GoatTV); ls -l "$OUT"; exit; fi
# As licenças do que vai lá dentro.
mkdir -p "$W/out/GoatTV/licenses"; cp LICENSE third_party/* "$W/out/GoatTV/licenses/"
if [ "${PRACTICE:-yes}" = yes ]; then bash desktop/installer/practice.sh "$W/out/GoatTV"; fi
# As línguas do Inno Setup que a app também fala (a do Windows é que conta).
L="$(dirname "$ISCC")/Languages"; echo 'Name: "en"; MessagesFile: "compiler:Default.isl"' > "$W/languages.iss"
for l in ar:Arabic de:German es:Spanish fr:French it:Italian ja:Japanese ko:Korean nl:Dutch pl:Polish pt:Portuguese br:BrazilianPortuguese ru:Russian sv:Swedish tr:Turkish uk:Ukrainian; do
    [ -f "$L/${l#*:}.isl" ] && echo "Name: \"${l%%:*}\"; MessagesFile: \"compiler:Languages\\${l#*:}.isl\"" >> "$W/languages.iss"
done
powershell.exe -NoProfile -ExecutionPolicy Bypass -File desktop/installer/logo.ps1 "$(cygpath -w "$W/look")"
MSYS_NO_PATHCONV=1 "$ISCC" /Q "/DVersion=$V" "/DLook=$(cygpath -w "$W/look")" "/DApp=$(cygpath -w "$W/out/GoatTV")" "/DOut=$(cygpath -aw "$OUT")" "/DLanguages=$(cygpath -w "$W/languages.iss")" "$(cygpath -w desktop/installer/goattv.iss)"
echo "$(wc -l < "$W/languages.iss") línguas, por instalar $(du -sm "$W/out/GoatTV" | cut -f1) MB"; ls -l "$OUT"/*.exe
