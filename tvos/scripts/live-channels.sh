#!/bin/bash
# Os canais de demonstração a darem em direto a sério: bocados de quatro filmes livres, às voltas e ao ritmo do relógio (ver
# UITests/Demo/live-channels.py). Os endereços da lista de sempre são filmes inteiros: chegam todos de uma vez, acabam, e o canal volta a ligar.
# O canal cujo bocado não se conseguir ir buscar fica com o endereço de sempre. Uso (de qualquer pasta):
#   scripts/live-channels.sh pieces [<um>]  corta os bocados que faltarem (ou só esse) para build/live
#   scripts/live-channels.sh list <lista>   a lista, com os endereços deles
#   scripts/live-channels.sh serve          dá-os em http://127.0.0.1:8766 (fica a correr)
set -u
cd "$(dirname "$0")/.."
SECONDS_EACH=150

BUNNY=https://test-streams.mux.dev/x36xhzz/url_0/193039199_mp4_h264_aac_hd_7.m3u8
STEEL=https://download.blender.org/demo/movies/ToS/tears_of_steel_720p.mov
DREAM=https://download.blender.org/ED/elephantsdream-720-h264-st-aac.mov
SINTEL=https://download.blender.org/durian/trailer/sintel_trailer-720p.mp4

# O bocado, o filme, a que segundo começa, e os canais que o dão. (Ficam com o endereço de sempre um HLS, um MP4 e o que não abre.)
pieces() {
    cat <<LIST
bunny-1 $BUNNY 92 Lumen Cinema
bunny-2 $BUNNY 215 Bright TV
bunny-3 $BUNNY 330 Fable Kids
steel-1 $STEEL 24 Orbit Movies
steel-2 $STEEL 300 Atlas Plus|Meadow
steel-3 $STEEL 480 Arena Sport 1
dream-1 $DREAM 60 Reel 24
dream-2 $DREAM 300 Daily World
sintel-1 $SINTEL 12 Nova Films
clock - 0 Dusk TV
LIST
}

# O canal do relógio: as horas e o número de cada imagem escritos nela, e um som. (É o que tem arquivo, ver live-channels.py.)
clock() {
    ffmpeg -v error -y -f lavfi -i testsrc2=size=640x360:rate=25:duration=600 -f lavfi -i sine=frequency=330:sample_rate=48000:duration=600 -c:v libx264 -preset veryfast \
        -b:v 350k -g 25 -pix_fmt yuv420p -c:a aac -b:a 64k -f mpegts "$1" </dev/null
}

case "${1:-}" in
pieces)
    mkdir -p build/live
    command -v ffmpeg >/dev/null || HOMEBREW_NO_AUTO_UPDATE=1 HOMEBREW_NO_INSTALL_CLEANUP=1 brew install ffmpeg >build/live/brew.log 2>&1
    while read -r name film start _; do
        [ -s "build/live/$name.ts" ] && continue
        [ -n "${2:-}" ] && [ "$name" != "$2" ] && continue
        if [ "$name" = clock ]; then clock build/live/clock.part && mv build/live/clock.part build/live/clock.ts & continue; fi
        ffmpeg -v error -y -rw_timeout 30000000 -ss "$start" -i "$film" -t $SECONDS_EACH -map 0:v:0 -map 0:a:0 -c copy -f mpegts "build/live/$name.part" \
            </dev/null && mv "build/live/$name.part" "build/live/$name.ts" &
    done < <(pieces)
    wait
    ls -la build/live
    ;;
list)
    while read -r name _ _ channels; do
        [ -s "build/live/$name.ts" ] && echo "$name $channels"
    done < <(pieces) > build/live/channels.txt
    awk -v pieces=build/live/channels.txt '
        BEGIN { while ((getline line < pieces) > 0) { name = line; sub(/ .*/, "", name); sub(/^[^ ]* /, "", line); n = split(line, of, "|"); for (i = 1; i <= n; i++) piece[of[i]] = name } }
        /^#EXTINF/ { channel = $0; sub(/^.*,/, "", channel); print; next }
        channel in piece { print "http://127.0.0.1:8766/" piece[channel] ".ts"; channel = ""; next }
        { print }' "$2"
    ;;
serve) exec python3 UITests/Demo/live-channels.py build/live 8766 ;;
esac
