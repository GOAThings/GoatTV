#!/bin/bash
# Mede a fluidez do simulador ligado: grava N segundos do ecrã (simctl io recordVideo), regista o CPU a meio (top)
# e conta as imagens diferentes (frames.swift). Começa a gravar 3 s depois de correr, para dar tempo de ir ao simulador.
# Uso: measure-sim.sh <nome> [segundos]. Os resultados ficam em build/measure/.
set -e
cd "$(dirname "$0")/.."
NAME=${1:-run} SECS=${2:-10}
mkdir -p build/measure
[ -x build/frames ] || xcrun swiftc -O -suppress-warnings scripts/frames.swift -o build/frames
OUT="build/measure/$NAME.mov"
rm -f "$OUT"
echo "Recording $SECS s in 3 s"
sleep 3
xcrun simctl io booted recordVideo --codec=h264 --force "$OUT" > /dev/null 2>&1 &
REC=$!
(sleep $((SECS / 2)); top -l 2 -n 6 -o cpu -stats pid,command,cpu | tail -7 > "build/measure/$NAME.top") &
TOP=$!
sleep "$SECS"
kill -INT "$REC"; wait "$REC" || true
wait "$TOP" || true
echo "== $NAME"
cat "build/measure/$NAME.top"
build/frames "$OUT" | tee "build/measure/$NAME.txt"
