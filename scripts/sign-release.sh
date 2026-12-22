#!/usr/bin/env bash
set -euo pipefail
if [ "$#" -ne 5 ]; then
  echo "Uso: sign-release.sh APK_SEM_ASSINATURA APK_FINAL KEYSTORE ARQUIVO_SENHA BUILD_TOOLS" >&2
  exit 2
fi
source_apk=$1
target_apk=$2
keystore=$3
password_file=$4
build_tools=$5
aligned=$(mktemp --suffix=.apk)
trap 'rm -f "$aligned"' EXIT
"$build_tools/zipalign" -f -p 4 "$source_apk" "$aligned"
java -jar "$build_tools/lib/apksigner.jar" sign --ks "$keystore" --ks-key-alias vasos --ks-pass "file:$password_file" --key-pass "file:$password_file" --out "$target_apk" "$aligned"
java -jar "$build_tools/lib/apksigner.jar" verify --verbose --print-certs "$target_apk"
"$build_tools/zipalign" -c -p 4 "$target_apk"

