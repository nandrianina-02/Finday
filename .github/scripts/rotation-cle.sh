#!/usr/bin/env bash
# Rotation de clé (APK Signature Scheme v3) : les versions publiées jusqu'à la
# 1.0.126 portent la clé de test, celles d'après la clé de publication. Android
# refuse une mise à jour signée par une autre clé ; sans rotation, chaque
# utilisateur devrait désinstaller, donc perdre ses données. La lignée signée
# par l'ancienne clé prouve que la nouvelle lui succède : Android 9 et plus
# accepte alors la mise à jour, et refuse ensuite un APK signé par l'ancienne
# seule (capacité « rollback » laissée à faux). Android 8 lit la signature v2,
# faite par l'ancienne clé : la mise à jour y passe aussi.
#
# Usage : rotation-cle.sh <apk>...  (FINDAY_KEYSTORE_FILE, FINDAY_KEY_ALIAS,
# FINDAY_KEYSTORE_PASSWORD et FINDAY_KEY_PASSWORD dans l'environnement)
set -euo pipefail
outils="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)"
apksigner="$outils/apksigner"
zipalign="$outils/zipalign"
echo "Outils de signature : $(basename "$outils")"

ancienne=(--ks app/test.p12 --ks-type PKCS12 --ks-key-alias finday --ks-pass pass:android --key-pass pass:android)
nouvelle=(--ks "$FINDAY_KEYSTORE_FILE" --ks-type PKCS12 --ks-key-alias "$FINDAY_KEY_ALIAS" --ks-pass env:FINDAY_KEYSTORE_PASSWORD --key-pass env:FINDAY_KEY_PASSWORD)
lignee="$RUNNER_TEMP/lignee-finday.bin"
if [ ! -f "$lignee" ]; then
  "$apksigner" rotate --out "$lignee" --old-signer "${ancienne[@]}" --new-signer "${nouvelle[@]}"
fi

# Empreintes SHA-1 des deux certificats (publics) : vérifiées après signature.
ANCIENNE_SHA1="d85370aaac9e4447b074e3543948b1ea54189518"
NOUVELLE_SHA1="eec043435dbc2691ad3786cea482a7d5cf0d2b5a"

for apk in "$@"; do
  sortie="${apk%.apk}.rotation.apk"
  # Rotation dès Android 9 (28) : par défaut, les outils récents ne la portent qu'à partir
  # d'Android 13, et un téléphone Android 9 à 12 qui a déjà une version signée par la
  # nouvelle clé verrait alors l'ancienne et refuserait la mise à jour.
  "$apksigner" sign --out "$sortie" "${ancienne[@]}" --next-signer "${nouvelle[@]}" \
    --lineage "$lignee" --rotation-min-sdk-version 28 \
    --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
    --alignment-preserved true "$apk"
  mv "$sortie" "$apk"
  rm -f "$apk.idsig"

  recent="$("$apksigner" verify --print-certs --min-sdk-version 28 "$apk")"
  ancien="$("$apksigner" verify --print-certs --min-sdk-version 26 --max-sdk-version 27 "$apk")"
  if ! grep -qi "SHA-1 digest: $NOUVELLE_SHA1" <<<"$recent"; then
    echo "::error::$(basename "$apk") : Android 9 et plus ne voient pas la clé de publication."
    echo "$recent"
    exit 1
  fi
  if ! grep -qi "SHA-1 digest: $ANCIENNE_SHA1" <<<"$ancien"; then
    echo "::error::$(basename "$apk") : Android 8 ne voit pas l'ancienne clé."
    echo "$ancien"
    exit 1
  fi
  # Les bibliothèques natives non compressées doivent rester alignées sur 16 Ko dans l'archive.
  if ! "$zipalign" -c -P 16 4 "$apk" >/dev/null 2>&1; then
    echo "::warning::$(basename "$apk") : alignement de l'archive sur 16 Ko non confirmé par zipalign."
  fi
  echo "$(basename "$apk") : clé de publication avec lignée depuis la clé de test." >> "$GITHUB_STEP_SUMMARY"
done
