#!/usr/bin/env python3
"""Gera guide.xml para a lista de demonstração (demo.m3u), com programas à volta da hora atual, e as imagens deles.

Uso: make-guide.py <pasta da demo>. Os títulos são de filmes abertos da Blender Foundation. As imagens são desenhadas aqui (um
sol redondo num céu): uma cena, a mesma apertada em 840×1040 como há guias que as mandam (o sol tem de ficar redondo no ecrã),
um cartaz ao alto, e uma que não existe.
"""
import datetime
import os
import re
import struct
import sys
import zlib
from xml.sax.saxutils import escape, quoteattr


def png(path, width, height, shape):
    """Uma imagem de [width]×[height] píxeis com o que se via numa de forma [shape] (largura ÷ altura)."""
    rows = bytearray()
    for y in range(height):
        rows.append(0)
        v = y / height
        for x in range(width):
            u = x / width
            sun = ((u - 0.7) * shape) ** 2 + (v - 0.35) ** 2 < 0.03
            hill = v > 0.72 + 0.1 * (2 * u - 1) ** 2
            rows += bytes((250, 200, 90) if sun else (30, 60, 80) if hill else (int(40 + 120 * v), int(70 + 60 * v), int(150 - 40 * v)))
    chunk = lambda kind, data: struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    head = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", head) + chunk(b"IDAT", zlib.compress(bytes(rows), 6)) + chunk(b"IEND", b""))

SHOWS = [
    ("Tears of Steel", "A group of scientists tries to save the world from robots in Amsterdam."),
    ("Sintel", "A young woman searches for the baby dragon she raised."),
    ("Elephants Dream", "Two men explore a strange, endless machine."),
    ("Big Buck Bunny", "A giant rabbit takes on three bullying rodents."),
    ("Cosmos Laundromat", "A suicidal sheep meets a mysterious salesman."),
    ("Spring", "A shepherd girl and her dog face ancient spirits."),
    ("Agent 327", "A secret agent goes undercover in a barbershop."),
    ("Caminandes", "A llama tries to get to the other side of a fence."),
]

folder = sys.argv[1]
os.makedirs(f"{folder}/pictures", exist_ok=True)
png(f"{folder}/pictures/scene.png", 640, 360, 16 / 9)
png(f"{folder}/pictures/squeezed.png", 840, 1040, 16 / 9)
png(f"{folder}/pictures/poster.png", 300, 450, 2 / 3)
PICTURES = "http://127.0.0.1:8765/pictures/"
m3u = open(f"{folder}/demo.m3u", encoding="utf-8").read()
channels = re.findall(r'tvg-id="([^"]+)" tvg-name="([^"]+)" tvg-logo="([^"]+)"', m3u)

now = datetime.datetime.now(datetime.timezone.utc).replace(minute=0, second=0, microsecond=0)
fmt = lambda t: t.strftime("%Y%m%d%H%M%S +0000")
out = ['<?xml version="1.0" encoding="UTF-8"?>', '<tv generator-info-name="goattv-demo">']
for cid, name, logo in channels:
    out.append(f'  <channel id={quoteattr(cid)}><display-name>{escape(name)}</display-name><icon src={quoteattr(logo)}/></channel>')
for i, (cid, _, _) in enumerate(channels):
    # De ontem a depois de amanhã: o guia da TV salta de dia em dia.
    t = now - datetime.timedelta(hours=30)
    k = i
    while t < now + datetime.timedelta(hours=42):
        title, desc = SHOWS[k % len(SHOWS)]
        length = datetime.timedelta(minutes=(30, 60, 90)[(k + i) % 3])
        film = length > datetime.timedelta(minutes=75)
        picture = "poster.png" if film else ("scene.png", "squeezed.png", "", "missing.png")[i % 4]
        episode = "" if film else f'<episode-num system="onscreen">S1 E{k + 1}</episode-num>'
        icon = f"<icon src={quoteattr(PICTURES + picture)}/>" if picture else ""
        out.append(f'  <programme start="{fmt(t)}" stop="{fmt(t + length)}" channel={quoteattr(cid)}>'
                   f'<title>{escape(title)}</title><desc>{escape(desc)}</desc>{episode}{icon}</programme>')
        t += length
        k += 1
out.append("</tv>")
open(f"{folder}/guide.xml", "w", encoding="utf-8").write("\n".join(out) + "\n")
print(f"guide.xml: {len(channels)} canais")
