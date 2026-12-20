#!/usr/bin/env python3
"""Uma pasta por HTTP com Range (o http.server do Python não o faz), para o teste dos formatos (timeshift-sim.yml).

Uso: files.py <pasta> <porta>
/plain/<ficheiro> dá o ficheiro como um direto sem tamanho nem tipo, como um endereço que não diz o que é: uns 8 s de uma
vez e o resto ao ritmo real (os ficheiros são de 90 s).
"""
import os, re, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

root, port = os.path.abspath(sys.argv[1]), int(sys.argv[2])
types = {".m3u8": "application/vnd.apple.mpegurl", ".mpd": "application/dash+xml", ".mp4": "video/mp4", ".ts": "video/mp2t"}


class Files(BaseHTTPRequestHandler):
    def do_GET(self):
        name = self.path.split("?")[0].lstrip("/")
        plain = name.startswith("plain/")
        path = os.path.abspath(os.path.join(root, name[6:] if plain else name))
        if not path.startswith(root + os.sep) or not os.path.isfile(path):
            self.send_error(404)
            return
        size = os.path.getsize(path)
        asked = None if plain else re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
        first = int(asked[1]) if asked else 0
        last = min(size - 1, int(asked[2])) if asked and asked[2] else size - 1
        if first >= size:
            self.send_error(416)
            return
        self.send_response(206 if asked else 200)
        if not plain:
            self.send_header("Content-Type", types.get(os.path.splitext(path)[1], "application/octet-stream"))
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(last - first + 1))
            if asked:
                self.send_header("Content-Range", f"bytes {first}-{last}/{size}")
        self.end_headers()
        with open(path, "rb") as f:
            f.seek(first)
            left = last - first + 1
            began, sent = time.monotonic(), 0
            while left > 0:
                if plain:
                    time.sleep(max(0, sent / (size / 90) - 8 - (time.monotonic() - began)))
                    sent += 65536
                data = f.read(min(left, 65536))
                if not data:
                    break
                try:
                    self.wfile.write(data)
                except OSError:
                    return
                left -= len(data)


ThreadingHTTPServer(("127.0.0.1", port), Files).serve_forever()
