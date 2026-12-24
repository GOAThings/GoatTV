#!/usr/bin/env bash
# Compila o libgoatffmpeg.so (o FFmpeg e o goatffmpeg.c num só ficheiro) para cada arquitetura, em out/<abi>/.
# Precisa de Linux e do NDK (ANDROID_NDK_HOME); corre no GitHub Actions (.github/workflows/ffmpeg-android.yml), e o
# resultado guarda-se em app/src/main/jniLibs. LGPL: só o que o FFmpeg traz sem --enable-gpl.
set -euo pipefail
cd "$(dirname "$0")"
VERSION=n8.1.4
API=23
DAV1D=1.5.5
TOOLS="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"

# Os de hoje: o que a box não descodifica (um perfil a mais, um aparelho sem HEVC), que era de um segundo FFmpeg na app.
VIDEO=h264,hevc,vp8,vp9,libdav1d
VIDEO+=,wmv1,wmv2,wmv3,vc1,mss1,mss2,msmpeg4v1,msmpeg4v2,msmpeg4v3,mpeg4,mpeg1video,mpeg2video,h261,h263,h263i,h263p,flv,flashsv,flashsv2
VIDEO+=,vp3,theora,vp5,vp6,vp6a,vp6f,vp7,rv10,rv20,rv30,rv40,rv60,svq1,svq3,cavs,dirac,cinepak,indeo2,indeo3,indeo4,indeo5
VIDEO+=,mjpeg,mjpegb,dvvideo,prores,huffyuv,ffvhuff,ffv1,msvideo1,msrle,qtrle,rpza,smc,rawvideo
AUDIO=wmav1,wmav2,wmapro,wmalossless,wmavoice,cook,ra_144,ra_288,sipr,ralf,atrac3,atrac3p,nellymoser,speex,qdm2,qdmc,imc,iac,on2avc
AUDIO+=,mp1,mp2,mp3,aac,aac_latm,ac3,eac3,dca,mlp,truehd,opus,vorbis,flac,alac,ape,wavpack,tta,mpc7,mpc8,tak,shorten,mace3,mace6
AUDIO+=,gsm,gsm_ms,g723_1,g729,amrnb,amrwb,dvaudio,s302m
AUDIO+=,adpcm_swf,adpcm_ms,adpcm_ima_wav,adpcm_ima_qt,adpcm_yamaha,adpcm_g722,adpcm_g726,adpcm_ct
AUDIO+=,pcm_alaw,pcm_mulaw,pcm_u8,pcm_s8,pcm_s16le,pcm_s16be,pcm_s24le,pcm_s24be,pcm_s32le,pcm_s32be,pcm_f32le,pcm_f32be,pcm_bluray,pcm_dvd

[ -d src ] || git clone --depth 1 --branch "$VERSION" https://github.com/FFmpeg/FFmpeg.git src
# O AV1 é do dav1d (VideoLAN, BSD-2): o FFmpeg só o sabe descodificar com ele ou com a placa do aparelho.
[ -d dav1d ] || git clone --depth 1 --branch "$DAV1D" https://code.videolan.org/videolan/dav1d.git dav1d

for ABI in ${ABIS:-arm64-v8a armeabi-v7a x86_64 x86}; do
    EXTRA=()
    case $ABI in
        arm64-v8a) ARCH=aarch64; CC=aarch64-linux-android$API-clang; CPU=(aarch64 armv8-a) ;;
        armeabi-v7a) ARCH=arm; CC=armv7a-linux-androideabi$API-clang; EXTRA=(--cpu=armv7-a); CPU=(arm armv7-a) ;;
        # Só para emuladores: sem assembly não faz falta o nasm (e no x86 de 32 bits dava text relocations).
        x86_64) ARCH=x86_64; CC=x86_64-linux-android$API-clang; EXTRA=(--disable-asm); CPU=(x86_64 x86-64) ;;
        x86) ARCH=x86; CC=i686-linux-android$API-clang; EXTRA=(--disable-asm); CPU=(x86 i686) ;;
    esac
    BUILD="$PWD/build/$ABI"
    OUT="$PWD/out/$ABI"
    mkdir -p "$BUILD" "$OUT"
    ASM=true; [[ $ABI == x86* ]] && ASM=false
    cat > "$BUILD/meson.txt" <<CROSS
[binaries]
c = '$TOOLS/$CC'
ar = '$TOOLS/llvm-ar'
strip = '$TOOLS/llvm-strip'
[host_machine]
system = 'android'
cpu_family = '${CPU[0]}'
cpu = '${CPU[1]}'
endian = 'little'
CROSS
    meson setup "$BUILD/dav1d" dav1d --cross-file "$BUILD/meson.txt" --prefix "$BUILD/install" --libdir lib --buildtype release --default-library static \
        -Denable_tools=false -Denable_tests=false -Denable_asm=$ASM -Dlogging=false >"$BUILD/meson.log" || { tail -40 "$BUILD/meson.log"; exit 1; }
    ninja -C "$BUILD/dav1d" install >/dev/null
    (
        cd "$BUILD"
        PKG_CONFIG_LIBDIR="$BUILD/install/lib/pkgconfig" ../../src/configure --prefix="$BUILD/install" --target-os=android --arch=$ARCH --enable-cross-compile \
            --cc="$TOOLS/$CC" --nm="$TOOLS/llvm-nm" --ar="$TOOLS/llvm-ar" --ranlib="$TOOLS/llvm-ranlib" --strip="$TOOLS/llvm-strip" \
            --enable-static --disable-shared --enable-pic --enable-small --optflags=-O3 --disable-debug \
            --disable-autodetect --enable-zlib --enable-libdav1d --pkg-config=pkg-config --pkg-config-flags=--static --disable-network --disable-programs --disable-doc \
            --disable-avdevice --disable-avfilter --disable-everything \
            --enable-demuxers --enable-parsers --enable-decoder="$VIDEO,$AUDIO" \
            --extra-cflags="-fvisibility=hidden -ffunction-sections -fdata-sections" "${EXTRA[@]}" \
            || { tail -40 ffbuild/config.log; exit 1; }
        make -j"$(nproc)" install >/dev/null
    )
    L="$BUILD/install/lib"
    "$TOOLS/$CC" -shared -fPIC -O2 -Wall -fvisibility=hidden -I"$BUILD/install/include" goatffmpeg.c -o "$OUT/libgoatffmpeg.so" \
        "$L/libavformat.a" "$L/libavcodec.a" "$L/libswscale.a" "$L/libswresample.a" "$L/libavutil.a" "$L/libdav1d.a" \
        -lz -lm -landroid -llog -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-Bsymbolic -Wl,--no-undefined -Wl,-z,max-page-size=16384 -s
    ls -l "$OUT/libgoatffmpeg.so"
    "$TOOLS/llvm-readelf" -d "$OUT/libgoatffmpeg.so" | grep -E "NEEDED|TEXTREL" || true
    "$TOOLS/llvm-nm" -D --defined-only "$OUT/libgoatffmpeg.so" | wc -l
done
