#!/usr/bin/env bash
# Google Play refuse depuis novembre 2025 les applications ciblant Android 15
# ou plus dont les bibliothèques natives 64 bits ne sont pas alignées sur des
# pages de 16 Ko. Les .so viennent de dépendances (WebRTC, ML Kit) : on vérifie
# l'APK produit plutôt que de se fier aux notes de version.
set -euo pipefail
apk="$1"
dossier="$(mktemp -d)"
unzip -q -o "$apk" 'lib/arm64-v8a/*.so' -d "$dossier" 2>/dev/null || true
fautifs=0
total=0
for so in "$dossier"/lib/arm64-v8a/*.so; do
  [ -e "$so" ] || continue
  total=$((total + 1))
  # Plus petit alignement parmi les segments LOAD.
  min=""
  for a in $(readelf -lW "$so" | awk '$1 == "LOAD" { print $NF }'); do
    v=$((a))
    if [ -z "$min" ] || [ "$v" -lt "$min" ]; then min=$v; fi
  done
  if [ -z "$min" ] || [ "$min" -lt 16384 ]; then
    fautifs=$((fautifs + 1))
    echo "::warning::$(basename "$so") n'est pas aligné sur 16 Ko (alignement ${min:-inconnu})"
    echo "- $(basename "$so") : non aligné sur 16 Ko" >> "$GITHUB_STEP_SUMMARY"
  fi
done
echo "Bibliothèques natives arm64 : $total, non alignées sur 16 Ko : $fautifs" >> "$GITHUB_STEP_SUMMARY"
rm -rf "$dossier"
