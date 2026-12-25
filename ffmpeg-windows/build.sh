#!/usr/bin/env bash
# Compila as DLL do FFmpeg da app do Windows (avcodec, avformat, avutil, swresample e swscale) e o que é preciso para as
# usar, em out/. Precisa de Linux com o mingw-w64 e o nasm; corre no GitHub Actions (.github/workflows/ffmpeg-windows.yml).
# LGPL: só o que o FFmpeg traz sem --enable-gpl, em DLL à parte da nossa. Nunca abre ligações (--disable-network): quem lê
# os canais é o Kotlin, como nas outras plataformas.
set -euo pipefail
cd "$(dirname "$0")"
VERSION=n8.1.4
HOST=x86_64-w64-mingw32

[ -d src ] || git clone --depth 1 --branch "$VERSION" https://github.com/FFmpeg/FFmpeg.git src

# A placa gráfica descodifica estes (D3D11VA); os outros, e estes numa placa que não os faça, vão pelo processador.
HW=
for c in h264 hevc mpeg2 vp9 av1 vc1 wmv3; do HW+="${HW:+,}${c}_d3d11va,${c}_d3d11va2"; done

BUILD="$PWD/build"
OUT="$PWD/out"
rm -rf "$OUT"
mkdir -p "$BUILD" "$OUT"
(
    cd "$BUILD"
    ../src/configure --prefix="$OUT" --target-os=mingw32 --arch=x86_64 --cpu=x86-64-v2 --cross-prefix=$HOST- --enable-cross-compile \
        --enable-shared --disable-static --enable-w32threads --disable-debug --optflags=-O3 \
        --disable-autodetect --enable-zlib --enable-d3d11va \
        --disable-network --disable-programs --disable-doc --disable-avdevice --disable-avfilter \
        --disable-everything --enable-demuxers --enable-parsers --enable-decoders --enable-bsfs --enable-hwaccel="$HW" \
        --extra-ldflags="-static -static-libgcc" \
        || { tail -40 ffbuild/config.log; exit 1; }
    make -j"$(nproc)" install >/dev/null
)
ls -l "$OUT/bin"
# Só podem precisar do que o Windows já traz.
for f in "$OUT"/bin/*.dll; do echo "$(basename "$f"): $($HOST-objdump -p "$f" | awk '/DLL Name/{print $3}' | tr '\n' ' ')"; done
grep -E "^License|D3D11|x86asm|^ *CONFIG_(H264|HEVC|MPEG2|AV1)_D3D11VA2_HWACCEL" "$BUILD/ffbuild/config.log" "$BUILD/config.h" "$BUILD/config_components.h" 2>/dev/null | head -8 || true
