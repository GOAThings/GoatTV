#!/bin/sh
# O Mac tem as cores dele (Mac/Look/Theme.swift). O resto do Theme.swift da Apple TV e do iPhone serve-lhe tal e qual: copia-se sem o
# "enum Theme". Corre sozinho ao gerar o projeto (preGenCommand em macos.yml), a partir de tvos/.
set -e
cd "$(dirname "$0")/.."
awk '
  /^\/\/\/ As cores do GoatTV \(as mesmas do Android\)\.$/ { next }
  /^enum Theme \{$/ { skip = 1; found = 1 }
  !skip { print }
  skip && /^\}$/ { skip = 0 }
  END { exit !found }
' GoatTV/UI/Theme.swift > Mac/Look/ThemeParts.swift
