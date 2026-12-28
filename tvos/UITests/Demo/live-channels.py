#!/usr/bin/env python3
"""Canais de demonstração que dão em direto a sério, como os de um fornecedor (ver scripts/live-channels.sh).

Uso: live-channels.py <pasta com os .ts> <porta>
Quem pede /<nome>.ts recebe esse bocado de filme às voltas, sem nunca acabar: uns segundos logo de entrada, para abrir depressa, e daí em
diante um segundo por segundo. É o ffmpeg que o dá, e é ele que faz o relógio do emissor seguir sempre em frente. Começa sempre no princípio
do bocado, para as imagens das provas serem as mesmas. Cada ligação fica no registo, com quantas havia ao mesmo tempo.

/clock.ts é o canal com arquivo de um fornecedor que só deixa uma ligação: outra ao mesmo tempo leva 403. Com ?utc=… dá o que já passou, 60 vezes
mais depressa do que o relógio, a partir dessa hora (o relógio da imagem diz se falta ou se sobra alguma coisa a quem o grava), e a primeira
ligação ao arquivo cai a meio.
"""
import os
import re
import subprocess
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

folder, port = sys.argv[1], int(sys.argv[2])
lock = threading.Lock()
watching = []
CLOCK, CLOCK_SECONDS, ARCHIVE_SPEED, DROP_SECONDS = "clock.ts", 600, 60, 6
archive = {"first": None, "opened": 0}


def note(what, name):
    print(time.strftime("%H:%M:%S"), what, name, f"({len(watching)} at once)", flush=True)


class Live(BaseHTTPRequestHandler):
    def do_GET(self):
        name = os.path.basename(self.path.split("?")[0])
        file = os.path.join(folder, name)
        if not name.endswith(".ts") or not os.path.isfile(file):
            self.send_error(404)
            return
        utc = re.search(r"[?&]utc=(\d+)", self.path) if name == CLOCK else None
        start, drop, what = 0, None, name
        with lock:
            refused = name == CLOCK and CLOCK in watching
            if refused:
                note("403 (one connection only)", name)
            else:
                watching.append(name)
                if utc:
                    archive["first"] = archive["first"] or int(utc[1])
                    archive["opened"] += 1
                    start = (int(utc[1]) - archive["first"]) % CLOCK_SECONDS
                    drop = time.monotonic() + DROP_SECONDS if archive["opened"] == 1 else None
                    what = f"{name} archive from {start} s"
                note("open", what)
        if refused:
            self.send_error(403)
            return
        # (O -readrate do ffmpeg não passa de umas poucas vezes o relógio: no arquivo é aqui que se conta o tempo.)
        pace = [] if utc else ["-readrate", "1", "-readrate_initial_burst", "4"]
        speed = os.path.getsize(file) / CLOCK_SECONDS * ARCHIVE_SPEED if utc else None
        film = subprocess.Popen(["ffmpeg", "-v", "error", *pace, "-ss", str(start), "-stream_loop", "-1", "-i", file,
                                 "-c", "copy", "-f", "mpegts", "-"], stdin=subprocess.DEVNULL, stdout=subprocess.PIPE)
        began, sent = time.monotonic(), 0
        try:
            self.send_response(200)
            self.send_header("Content-Type", "video/mp2t")
            self.end_headers()
            while data := film.stdout.read1(1 << 16):
                self.wfile.write(data)
                sent += len(data)
                if speed and (ahead := sent / speed - (time.monotonic() - began)) > 0:
                    time.sleep(ahead)
                if drop and time.monotonic() > drop:
                    what += ", dropped on purpose"
                    break
        except (BrokenPipeError, ConnectionResetError):
            pass
        finally:
            film.kill()
            film.wait()
            with lock:
                watching.remove(name)
                note("closed", what)

    def log_message(self, *args):
        pass


ThreadingHTTPServer(("127.0.0.1", port), Live).serve_forever()
