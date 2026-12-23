#!/usr/bin/env python3
"""Gera long.m3u: 20 000 canais em 400 grupos, com os vídeos da lista de demonstração, para o teste das listas compridas.

Uso: make-long.py <pasta da demo>.
"""
import re
import sys

folder = sys.argv[1]
urls = re.findall(r"^https://\S+\.m3u8$", open(f"{folder}/demo.m3u", encoding="utf-8").read(), re.M)
with open(f"{folder}/long.m3u", "w", encoding="utf-8") as out:
    out.write("#EXTM3U\n")
    for i in range(1, 20_001):
        out.write(f'#EXTINF:-1 tvg-id="c{i}" group-title="Group {(i - 1) // 50 + 1}",Channel {i}\n{urls[i % len(urls)]}?c={i}\n')
