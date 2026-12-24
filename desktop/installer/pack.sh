#!/bin/bash
# pack.sh OUT — o instalador do GoatTV para Windows (um .msi), com o Java da app lá dentro, a partir do que o Gradle deixou em desktop/build/app
# (`gradlew :desktop:runFile -Pgoat.release=true`, com a parte nativa já compilada). JDK: a pasta de um JDK 25. Precisa do WiX, que o jpackage usa.
#
# Instala-se só para quem o abre, em %LOCALAPPDATA%\Programs\GoatTV, sem pedir a palavra-passe de administrador; as definições ficam em
# %LOCALAPPDATA%\GoatTV e lá ficam ao atualizar e ao desinstalar. O UUID é sempre este: é por ele que uma versão troca a anterior.
set -euo pipefail
OUT="${1:?pack.sh OUT}"; cd "$(dirname "$0")/../.."; : "${JDK:?a pasta de um JDK 25}"; JB="$(cygpath -u "$JDK")/bin"
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT; mkdir -p "$W/in" "$OUT"
# Os jar da app, todos numa pasta (dois com o mesmo nome levam o do pacote à frente).
sed -n 's/^-cp "\(.*\)"\r\{0,1\}$/\1/p' desktop/build/app/run.txt | tr ';' '\n' | while read -r j; do
    n=$(basename "$j"); [ -e "$W/in/$n" ] && n="$(basename "$(dirname "$(dirname "$(dirname "$j")")")")-$n"; cp "$j" "$W/in/$n"
done
mkdir "$W/in/native"; cp desktop/build/app/native/*.dll "$W/in/native/"
echo "$(ls "$W/in"/*.jar | wc -l) jar, $(ls "$W/in/native" | wc -l) dll"
# Do Java só o que a app usa.
"$JB/jlink.exe" --add-modules java.se,jdk.unsupported,jdk.unsupported.desktop,jdk.crypto.ec,jdk.crypto.cryptoki,jdk.crypto.mscapi,jdk.charsets,jdk.localedata,jdk.zipfs,jdk.accessibility,jdk.management \
    --strip-debug --no-header-files --no-man-pages --strip-native-commands --compress zip-6 --output "$(cygpath -m "$W/java")"
V=$(grep -oE 'versionName *= *"[^"]+"' app/build.gradle.kts | head -1 | grep -oE '[0-9]+(\.[0-9]+)+')
# Sem limites, o Java só arruma a memória a partir de um quarto da do computador e nunca a devolve; uma lista de 60 000 canais precisa de uns 100 MB.
OPTIONS=(-Dgoat.native='$APPDIR/native' -XX:ErrorFile='$ROOTDIR/../../GoatTV/files/native_crash.txt' --enable-native-access=ALL-UNNAMED --sun-misc-unsafe-memory-access=allow
    -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -Xms32m -Xmx512m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -XX:G1PeriodicGCInterval=20000 -XX:ParallelGCThreads=2
    -XX:ConcGCThreads=1 -XX:G1ConcRefinementThreads=2 -XX:MarkStackSize=512k -XX:+UseCompactObjectHeaders)
JAVA=(); for o in "${OPTIONS[@]}"; do JAVA+=(--java-options "$o"); done
# (O que o WiX tiver a dizer só se vê com --verbose.)
"$JB/jpackage.exe" --verbose --type msi --name GoatTV --app-version "$V" --vendor GOAT --description GoatTV --copyright "GPL-3.0" --about-url https://github.com/GOAThings/GoatTV \
    --input "$(cygpath -m "$W/in")" --main-jar desktop.jar --main-class cc.slokker.itv.desktop.MainKt --runtime-image "$(cygpath -m "$W/java")" --icon desktop/installer/goat.ico \
    --dest "$(cygpath -m "$OUT")" "${JAVA[@]}" --win-per-user-install --install-dir 'Programs\GoatTV' --win-menu --win-shortcut --win-upgrade-uuid 06cd682c-546e-41c2-b39c-0b8d253c5b45 > "$W/jpackage.log" 2>&1 || { grep -E "error|warning (LGHT|CNDL)|Exception" "$W/jpackage.log" | cut -c1-400 | head -30; exit 1; }
mv "$OUT/GoatTV-$V.msi" "$OUT/goattv-$V.msi"; ls -l "$OUT"/*.msi
