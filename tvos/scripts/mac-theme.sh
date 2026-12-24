#!/bin/sh
# O Mac tem à parte as cores dele, os logótipos e o aviso de parado (Mac/). O resto destes três ficheiros da Apple TV e do iPhone
# serve-lhe tal e qual: copia-se para Mac/Look/Shared sem os tipos que ele substitui. Corre sozinho ao gerar o projeto (preGenCommand
# em macos.yml), a partir de tvos/.
set -e
cd "$(dirname "$0")/.."
mkdir -p Mac/Look/Shared

# without <ficheiro> <tipo>…: o ficheiro sem esses tipos (e sem o comentário por cima deles).
without() {
    file=$1
    shift
    tr -d '\r' < "$file" | awk -v names="$*" '
      BEGIN { wanted = split(names, n, " ") }
      function starts(line,   i) { for (i = 1; i <= wanted; i++) if (line ~ "^(enum|struct) " n[i] "[ :{]") return 1; return 0 }
      /^\/\/\// { held = held $0 "\n"; next }
      starts($0) { skip = 1; found++; held = "" }
      !skip { printf "%s", held; held = ""; print }
      skip && /^\}$/ { skip = 0 }
      END { if (found != wanted) { print "mac-theme.sh: missing one of: " names > "/dev/stderr"; exit 1 } }
    '
}

without GoatTV/UI/Theme.swift Theme ChannelLogo > Mac/Look/Shared/ThemeParts.swift
without GoatTV/UI/RootView.swift BrandMark > Mac/Look/Shared/RootParts.swift
without GoatTV/UI/PlayerParts.swift IdleOverlay > Mac/Look/Shared/PlayerParts.swift
