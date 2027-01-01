#!/usr/bin/env bash
# Publica o APK já compilado como Release no GitHub; o app se atualiza a partir daí.
# Uso: ./publicar.sh "o que mudou"
set -e
cd "$(dirname "$0")"
V=$(grep versionCode app/build.gradle.kts | grep -o '[0-9]*')
N=$(grep versionName app/build.gradle.kts | grep -o '"[^"]*"' | tr -d '"')
APK=saida/AnjoDaGuarda_v$V.apk
[ -f "$APK" ] || { echo "Falta $APK (rode ./build_apk.sh)"; exit 1; }
GH=$(command -v gh || echo /home/tista/tools/gh_2.108.0_linux_amd64/bin/gh)
"$GH" release create "v$V" "$APK" --title "Anjo da Guarda $N" --notes "${1:-Versão $N}"
