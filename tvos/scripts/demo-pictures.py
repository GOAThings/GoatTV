#!/usr/bin/env python3
"""Põe outras imagens nos programas do guia da lista de demonstração (guide.xml, feito pelo UITests/Demo/make-guide.py).

Uso: demo-pictures.py <pasta da demo> [pasta das imagens, lá dentro]. Cada filme fica sempre com a mesma (0.jpg a 7.jpg); sem a pasta,
os programas ficam sem imagem nenhuma.
"""
import re
import sys

folder = sys.argv[1]
pictures = sys.argv[2] if len(sys.argv) > 2 else None
titles = []


def icon(title):
    if title not in titles:
        titles.append(title)
    return f'<icon src="http://127.0.0.1:8765/{pictures}/{titles.index(title)}.jpg"/>' if pictures else ""


with open(f"{folder}/guide.xml", encoding="utf-8") as f:
    guide = f.read()
guide = re.sub(r"<icon [^>]*/></programme>", "</programme>", guide)
guide = re.sub(r"<title>(.*?)</title>(.*?)</programme>", lambda m: f"<title>{m[1]}</title>{m[2]}{icon(m[1])}</programme>", guide)
with open(f"{folder}/guide.xml", "w", encoding="utf-8") as f:
    f.write(guide)
