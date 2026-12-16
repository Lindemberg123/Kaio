#!/usr/bin/env bash
# Restaura os arquivos binários do Kaio Mods antes do build.
#
# Este repositório só guarda texto (o push é feito por uma ferramenta que
# aceita apenas arquivos UTF-8), então os binários ficam assim:
#   1. Grandes e idênticos ao upstream (dotnet/BepInEx zips, .so nativos,
#      gradle-wrapper.jar, imagens de login): baixados do repositório
#      Cricri124/CriCri-Mods no commit fixado abaixo. A lista está em
#      binarios/upstream.txt.
#   2. Pequenos e próprios do Kaio (KaioCore.dll, Metavibora.dll, ícone,
#      mockups): guardados como texto base64 em binarios/<caminho>.b64 e
#      decodificados para o caminho original.
# No fim, o SHA-256 de TODOS os binários restaurados é conferido contra
# binarios/hashes.txt. Se algo não bater, o script falha (set -e).
set -euo pipefail
cd "$(dirname "$0")/.."

UPSTREAM_REPO="Cricri124/CriCri-Mods"
UPSTREAM_SHA="799ab53dab9d4d93469ddde17ae4b88c14a93cae"

hash_esperado() {
  awk -v f="$1" '$2 == f {print $1}' binarios/hashes.txt
}

confere() { # arquivo -> 0 se existe e o hash bate
  local esperado
  esperado="$(hash_esperado "$1")"
  [ -n "$esperado" ] && [ -f "$1" ] && \
    [ "$(sha256sum "$1" | awk '{print $1}')" = "$esperado" ]
}

# 1) Binários grandes do upstream (pula os que já estão certos no disco).
while IFS= read -r arquivo; do
  case "$arquivo" in ''|'#'*) continue ;; esac
  if confere "$arquivo"; then
    echo "ok (já estava certo): $arquivo"
    continue
  fi
  echo "baixando do upstream: $arquivo"
  mkdir -p "$(dirname "$arquivo")"
  curl -fsSL --retry 3 -o "$arquivo.tmp" \
    "https://raw.githubusercontent.com/${UPSTREAM_REPO}/${UPSTREAM_SHA}/${arquivo}"
  mv "$arquivo.tmp" "$arquivo"
done < binarios/upstream.txt

# 2) Binários pequenos próprios, em base64.
find binarios -name '*.b64' -type f | sort | while IFS= read -r b64; do
  destino="${b64#binarios/}"
  destino="${destino%.b64}"
  echo "decodificando: $b64 -> $destino"
  mkdir -p "$(dirname "$destino")"
  base64 -d "$b64" > "$destino.tmp"
  mv "$destino.tmp" "$destino"
done

# 3) Conferência final de todos os hashes.
echo "conferindo SHA-256 de todos os binários..."
grep -v '^#' binarios/hashes.txt | sha256sum -c -
echo "binários restaurados e conferidos."
