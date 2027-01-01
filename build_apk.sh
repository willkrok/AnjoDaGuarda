#!/usr/bin/env bash
# Uso: ./build_apk.sh   (antes: chave.py abrir anjodaguarda <codigo>)
set -e
cd "$(dirname "$0")"
export JAVA_HOME=$(ls -d /home/tista/cftv_build/tools/jdk-17* | head -1)
export ANDROID_HOME=/home/tista/cftv_build/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
export PATH="$JAVA_HOME/bin:$PATH"
echo "sdk.dir=$ANDROID_HOME" > local.properties
if pgrep -x ffmpeg >/dev/null && pgrep -af ffmpeg | grep -q -- '-c:v lib'; then echo "VPS comprimindo video; aguarde."; exit 1; fi
if pgrep -af gradle | grep -v $$ | grep -q GradleDaemon; then echo "Outro build gradle rodando; aguarde."; exit 1; fi
[ -f "${ANJO_COFRE:-/dev/shm/assinaturaapk/anjodaguarda}/keystore.properties" ] || { echo "Cofre fechado: chave.py abrir anjodaguarda <codigo>"; exit 1; }
chmod +x gradlew
./gradlew --no-daemon assembleRelease
mkdir -p saida
V=$(grep versionCode app/build.gradle.kts | grep -o '[0-9]*')
cp app/build/outputs/apk/release/app-release.apk saida/AnjoDaGuarda_v$V.apk
echo "APK: saida/AnjoDaGuarda_v$V.apk"
