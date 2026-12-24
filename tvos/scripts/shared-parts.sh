#!/bin/sh
# As cores, os logótipos e o aviso de parado do iPad e do Mac são outros (Wide/Look, Wide/Player/Idle.swift). O resto destes três
# ficheiros da Apple TV serve a todos tal e qual: copia-se para Wide/Look/Shared sem o que eles têm à parte. O logótipo e o aviso
# ficam com outro nome, porque no iPhone continuam a ser estes. Corre sozinho ao gerar os projetos (preGenCommand em iphone.yml e
# macos.yml), a partir de tvos/.
set -e
cd "$(dirname "$0")/.."
mkdir -p Wide/Look/Shared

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
      END { if (found != wanted) { print "shared-parts.sh: missing one of: " names > "/dev/stderr"; exit 1 } }
    '
}

# renamed <tipo> <nome>: o mesmo, com esse tipo com outro nome.
renamed() {
    awk -v from="$1" -v to="$2" '
      $0 ~ "^struct " from ": View \\{" { sub("struct " from, "struct " to); found = 1 }
      { print }
      END { if (!found) { print "shared-parts.sh: missing " from > "/dev/stderr"; exit 1 } }
    '
}

without GoatTV/UI/Theme.swift Theme | renamed ChannelLogo PhoneLogo > Wide/Look/Shared/ThemeParts.swift
without GoatTV/UI/RootView.swift BrandMark > Wide/Look/Shared/RootParts.swift
tr -d '\r' < GoatTV/UI/PlayerParts.swift | renamed IdleOverlay PhoneIdle > Wide/Look/Shared/PlayerParts.swift
# (O logótipo da abertura está sempre em cima de preto, também com as cores claras do iPad e do Mac.)
tr -d '\r' < GoatTV/UI/GoatLogo.swift | sed 's/Theme\.textDim/OnPicture.phoneDim/' > Wide/Look/Shared/GoatLogo.swift
