#!/bin/bash
# Compila a GoatTV de iPhone (ou a de Apple TV, com "tv") e abre-a no simulador de um Mac Intel, com os canais de
# demonstração (UITests/Demo): run-simulator.sh [tv] [--shared]. O --shared volta a compilar o núcleo em Kotlin.
# Não usa contas, certificados nem chaves. Descarrega o Java se o Mac não o tiver.
set -eo pipefail
cd "$(dirname "$0")/.."
mkdir -p build
TV=; SHARED=
for a in "$@"; do case "$a" in tv) TV=1 ;; --shared) SHARED=1 ;; *) echo "Unknown option: $a"; exit 1 ;; esac; done
if [ -n "$TV" ]; then
  SPEC=project.yml PROJECT=GoatTV.xcodeproj SDK=appletvsimulator DEVICE="GoatTV 1080p" APP=cc.slokker.goattv SLICE=tvossimx64 DD=build/sim-tv
else
  SPEC=iphone.yml PROJECT=GoatTVPhone.xcodeproj SDK=iphonesimulator DEVICE=iPhone APP=cc.slokker.goattv.phone SLICE=iossimx64 DD=build/sim
fi
step() { echo; echo "== $(date +%H:%M:%S) $1"; }

if ! /usr/libexec/java_home -v 17+ > /dev/null 2>&1; then
  JDK="$HOME/.goat-jdk"
  if [ ! -x "$JDK/Contents/Home/bin/java" ]; then
    step "Java"
    curl -fsSL --retry 3 -o /tmp/jdk.tar.gz "https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_mac_hotspot_21.0.13.1_2.tar.gz"
    echo "1b5eff1741bb83d32e2e19aade71452bb42e40f047c01d3e178d438304c9a26d  /tmp/jdk.tar.gz" | shasum -a 256 -c -
    mkdir -p "$JDK" && tar -xzf /tmp/jdk.tar.gz -C "$JDK" --strip-components 1
  fi
  export JAVA_HOME="$JDK/Contents/Home" PATH="$JDK/Contents/Home/bin:$PATH"
fi

# O núcleo partilhado. O Gradle tira a arquitetura da marca do processador e só conhece Intel e Apple: num Mac virtual com
# AMD, o Java corre com essa pergunta desviada para hw.machine (x86_64). Tem de ser o java diretamente, porque o /bin/sh
# do gradlew tira o DYLD_*.
shared() {
  export GOATSHARED_SLICES=$SLICE
  case "$(sysctl -n machdep.cpu.brand_string)" in Intel*|Apple*) scripts/build-shared.sh; return ;; esac
  cat > build/cpu.c <<'C'
#include <string.h>
#include <sys/types.h>
#include <sys/sysctl.h>
static int cpu_mib(const char *name, int *mib, size_t *len) {
  return sysctlnametomib(strcmp(name, "machdep.cpu.brand_string") == 0 ? "hw.machine" : name, mib, len);
}
__attribute__((used, section("__DATA,__interpose")))
static struct { const void *to, *from; } swap = { cpu_mib, sysctlnametomib };
C
  xcrun clang -arch x86_64 -dynamiclib -o build/cpu.dylib build/cpu.c
  local java="${JAVA_HOME:-$(/usr/libexec/java_home -v 17+)}/bin/java" lib="$PWD/build/cpu.dylib"
  (cd .. && DYLD_INSERT_LIBRARIES="$lib" "$java" -jar gradle/wrapper/gradle-wrapper.jar --stacktrace \
    --configure-on-demand --no-configuration-cache :shared:assembleGoatSharedReleaseXCFramework) > build/shared.log 2>&1 \
    || { grep -vE '^\s+at (java|jdk|sun)' build/shared.log | tail -35; return 1; }
  mkdir -p GoatCore/Frameworks
  rm -rf GoatCore/Frameworks/GoatShared.xcframework
  cp -R ../shared/build/XCFrameworks/release/GoatShared.xcframework GoatCore/Frameworks/
}

# Uma fatia de cada vez (cada uma demora minutos), guardadas em build/ para trocar entre o iPhone e a Apple TV.
KEPT="build/shared-$SLICE.xcframework"
if [ ! -d "$KEPT" ] || [ -n "$SHARED" ]; then
  step "Shared core (slow the first time)"
  shared
  rm -rf "$KEPT" && cp -R GoatCore/Frameworks/GoatShared.xcframework "$KEPT"
fi
mkdir -p GoatCore/Frameworks
rm -rf GoatCore/Frameworks/GoatShared.xcframework && cp -R "$KEPT" GoatCore/Frameworks/GoatShared.xcframework

step "Project"
[ -x /tmp/xcodegen/xcodegen/bin/xcodegen ] || scripts/fetch-xcodegen.sh
/tmp/xcodegen/xcodegen/bin/xcodegen generate --spec $SPEC
# A Apple TV pede um processador arm64, que este simulador não tem: sai só do Info.plist gerado aqui.
[ -z "$TV" ] || plutil -remove UIRequiredDeviceCapabilities GoatTV/Info.plist

step "Simulator"
sim() { xcrun simctl list devices "$1" | grep "$DEVICE" | grep -oE '[0-9A-F-]{36}' | head -1 || true; }
SIM=$(sim booted)
# Um simulador de cada vez, pela memória.
[ -n "$SIM" ] || xcrun simctl shutdown all || true
[ -n "$SIM" ] || SIM=$(sim available)
# A Apple TV de 1080p em vez da de 4K: um quarto dos pontos para o simulador desenhar, e a janela nunca mostra mais do que 1080p.
[ -n "$SIM" ] || [ -z "$TV" ] || SIM=$(xcrun simctl create "$DEVICE" com.apple.CoreSimulator.SimDeviceType.Apple-TV-4K-3rd-generation-1080p)
[ -n "$SIM" ] || { echo "No $DEVICE simulator installed"; exit 1; }
open "$(xcode-select -p)/Applications/Simulator.app"
xcrun simctl bootstatus "$SIM" -b

step "App"
xcodebuild -project $PROJECT -scheme GoatTV -configuration Debug -sdk $SDK \
  -destination "id=$SIM" -derivedDataPath $DD CODE_SIGNING_ALLOWED=NO build > build/sim.log 2>&1 \
  || { grep -A3 "error:" build/sim.log | head -40; tail -15 build/sim.log; exit 1; }

step "Demo channels"
mkdir -p build/demo && cp -R UITests/Demo/. build/demo/
# O simulador descodifica no processador do Mac virtual, que não aguenta os 1080p a 60 fps da Mux: fica a versão de 720p.
sed -i "" "s|x36xhzz/x36xhzz.m3u8|x36xhzz/url_0/193039199_mp4_h264_aac_hd_7.m3u8|" build/demo/demo.m3u
xcrun python3 UITests/Demo/make-guide.py build/demo
curl -fs -o /dev/null http://127.0.0.1:8765/demo.m3u \
  || (cd build/demo && nohup xcrun python3 -m http.server 8765 --bind 127.0.0.1 > /dev/null 2>&1 &)
sleep 3
xcrun simctl install "$SIM" $DD/Build/Products/Debug-$SDK/GoatTV.app
xcrun simctl launch "$SIM" $APP -UITestPlaylist http://127.0.0.1:8765/demo.m3u
step "DONE"
