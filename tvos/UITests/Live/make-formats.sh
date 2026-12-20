#!/bin/bash
# Um canal de cada formato para o teste dos formatos (GoatTVUITests.testFormats): os ficheiros em <pasta>, e o RTMP, o
# RTSP e o UDP ao ritmo real. Precisa do ffmpeg e do mediamtx. Uso: make-formats.sh <pasta>
set -euo pipefail
out="$1"; here="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$out"; cd "$out"
ff() { ffmpeg -hide_banner -loglevel error -y "$@"; }
# A duração vai nas fontes: um -t antes de outro -i passava a ser dele, e o ficheiro nunca acabava.
picture=(-f lavfi -i testsrc2=size=640x360:rate=25:duration=90 -f lavfi -i sine=frequency=440:sample_rate=48000:duration=90)
x264=(-c:v libx264 -preset veryfast -g 50 -pix_fmt yuv420p)
printf '1\n00:00:01,000 --> 00:01:20,000\nSubtitle inside the file\n' > text.srt

ff "${picture[@]}" "${x264[@]}" -c:a aac -ac 2 -f mpegts live.ts
ff "${picture[@]}" "${x264[@]}" -c:a dca -strict -2 -ac 2 -f mpegts dts.ts
head -c 16 /dev/urandom > hls.key
printf 'http://127.0.0.1:8768/hls.key\nhls.key\n' > hls.keyinfo
# Diretos a sério: um HLS que acaba era, para a app, um canal que caiu.
live=(-re -stream_loop -1)
window=(-c copy -f hls -hls_time 4 -hls_list_size 10 -hls_flags delete_segments)
nohup ffmpeg -hide_banner -loglevel error "${live[@]}" -i dts.ts "${window[@]}" hls-dts.m3u8 > hls-dts.log 2>&1 &
nohup ffmpeg -hide_banner -loglevel error "${live[@]}" -i live.ts "${window[@]}" -hls_key_info_file hls.keyinfo hls-aes.m3u8 > hls-aes.log 2>&1 &
ff "${picture[@]}" -c:v libvpx-vp9 -deadline realtime -cpu-used 8 -g 50 -b:v 800k -c:a libopus -ac 2 -f dash -seg_duration 4 dash-vp9.mpd
ff -i live.ts -c copy -f mp4 index-at-the-end.mp4
ff "${picture[@]}" -i text.srt -map 0:v -map 1:a -map 2:s -c:v libx265 -preset ultrafast -x265-params log-level=error -pix_fmt yuv420p10le \
  -c:a ac3 -ac 2 -c:s srt hevc-ac3-srt.mkv
ff "${picture[@]}" -c:v wmv2 -b:v 1M -c:a wmav2 -f asf movie.wmv
ff "${picture[@]}" -c:v mpeg2video -b:v 2M -c:a mp2 -f vob movie.mpg
ff -f lavfi -i sine=frequency=440:sample_rate=44100 -t 90 -c:a libmp3lame radio.mp3

# Com .mp4 ou .mkv no fim a lista toma-os por filmes, que a app não mostra: aqui são canais sem extensão.
cp index-at-the-end.mp4 index-at-the-end
cp hevc-ac3-srt.mkv hevc-ac3-srt

cat > mediamtx.yml <<YML
rtmpAddress: 127.0.0.1:1935
rtspAddress: 127.0.0.1:8554
hls: no
webrtc: no
srt: no
paths:
  all_others:
YML
nohup mediamtx mediamtx.yml > mediamtx.log 2>&1 &
sleep 3
# Sem ser em ciclo: na volta os tempos baralham o mediamtx ("too many reordered frames"), que corta a ligação.
nohup ffmpeg -hide_banner -loglevel error -re -f lavfi -i testsrc2=size=640x360:rate=25 -re -f lavfi -i sine=frequency=440:sample_rate=48000 \
  "${x264[@]}" -bf 0 -c:a aac -ac 2 -f flv rtmp://127.0.0.1:1935/cam > rtmp.log 2>&1 &
nohup ffmpeg -hide_banner -loglevel error -re -stream_loop -1 -i live.ts -c copy -f mpegts "udp://127.0.0.1:5004?pkt_size=1316" > udp.log 2>&1 &
nohup python3 "$here/files.py" . 8768 > files.log 2>&1 &

h=http://127.0.0.1:8768
{
  echo '#EXTM3U'
  while read -r name url; do printf '#EXTINF:-1 tvg-id="%s" group-title="Formats",%s\n%s\n' "$name" "$name" "$url"; done <<LIST
udp udp://@127.0.0.1:5004
rtmp rtmp://127.0.0.1:1935/cam
rtsp rtsp://127.0.0.1:8554/cam
hls-dts $h/hls-dts.m3u8
hls-aes $h/hls-aes.m3u8
dash-vp9-opus $h/dash-vp9.mpd
mp4-index-at-the-end $h/index-at-the-end
mkv-hevc-ac3-srt $h/hevc-ac3-srt
wmv $h/movie.wmv
mpeg2-ps $h/movie.mpg
mp3 $h/radio.mp3
ts-without-a-type $h/plain/live.ts
LIST
} > formats.m3u
ls -la
