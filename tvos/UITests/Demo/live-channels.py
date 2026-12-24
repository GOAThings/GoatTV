#!/usr/bin/env python3
"""Canais de demonstração que dão em direto a sério, como os de um fornecedor (ver scripts/live-channels.sh).

Uso: live-channels.py <pasta com os .ts> <porta>
Quem pede /<nome>.ts recebe esse bocado de filme às voltas, sem nunca acabar: uns segundos logo de entrada, para abrir depressa, e daí em
diante um segundo por segundo. É o ffmpeg que o dá, e é ele que faz o relógio do emissor seguir sempre em frente. Começa sempre no princípio
do bocado, para as imagens das provas serem as mesmas. Cada ligação fica no registo, com quantas havia ao mesmo tempo.
"""
import os
import subprocess
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

folder, port = sys.argv[1], int(sys.argv[2])
lock = threading.Lock()
watching = []


def note(what, name):
    print(time.strftime("%H:%M:%S"), what, name, f"({len(watching)} at once)", flush=True)


class Live(BaseHTTPRequestHandler):
    def do_GET(self):
        name = os.path.basename(self.path.split("?")[0])
        file = os.path.join(folder, name)
        if not name.endswith(".ts") or not os.path.isfile(file):
            self.send_error(404)
            return
        with lock:
            watching.append(name)
            note("open", name)
        film = subprocess.Popen(["ffmpeg", "-v", "error", "-readrate", "1", "-readrate_initial_burst", "4", "-stream_loop", "-1", "-i", file,
                                 "-c", "copy", "-f", "mpegts", "-"], stdin=subprocess.DEVNULL, stdout=subprocess.PIPE)
        try:
            self.send_response(200)
            self.send_header("Content-Type", "video/mp2t")
            self.end_headers()
            while data := film.stdout.read1(1 << 16):
                self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError):
            pass
        finally:
            film.kill()
            film.wait()
            with lock:
                watching.remove(name)
                note("closed", name)

    def log_message(self, *args):
        pass


ThreadingHTTPServer(("127.0.0.1", port), Live).serve_forever()
