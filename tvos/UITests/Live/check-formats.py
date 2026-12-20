#!/usr/bin/env python3
"""Lê o registo da app do teste dos formatos: cada canal (entre as marcas FORMAT do teste) tem de chegar a tocar.

Uso: check-formats.py <app.log>
"""
import re, sys

names, parts = [], {}
for line in open(sys.argv[1], errors="replace"):
    mark = re.search(r"FORMAT (\S+)", line)
    if mark:
        names.append(mark[1])
        parts[mark[1]] = []
    elif names:
        parts[names[-1]].append(line)
        # O canal que se abriu é mesmo este (um cartão no ecrã ou um canal em falta na lista trocava-os).
        opened = re.search(r'Journal: Open "([^"]+)"', line)
        if opened and opened[1] != names[-1]:
            parts[names[-1]].append(f"opened {opened[1]} instead: did not open it")
bad = 0
for name in names:
    text = parts[name]
    played = any("Player: playing" in l for l in text)
    trouble = [l.strip()[-160:] for l in text if re.search(r"Player: (failed|GoatCore (failed|ended)|no picture|live stuck)|GoatFreeze:|did not open it|closed unexpectedly", l)]
    print(f"{'PLAYS' if played and not trouble else 'TROUBLE' if played else 'FAILS'}  {name}")
    for l in trouble:
        print("       ", l)
    bad += not played or bool(trouble)
print(f"{len(names)} formats, {bad} with problems")
sys.exit(1 if bad or not names else 0)
