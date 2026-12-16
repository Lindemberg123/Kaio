#!/usr/bin/env bash
# Compila o APK debug do Kaio Mods.
# Requer: JDK 17, Android SDK (platform 37, build-tools 37, cmake 3.22.1, NDK 27)
# apontado em local.properties (sdk.dir=...) ou ANDROID_HOME, e rede para o Gradle
# baixar as dependencias na primeira vez.
set -euo pipefail
cd "$(dirname "$0")"

# Os binarios nao ficam neste repo (so texto): restaura do upstream/base64
# se estiverem faltando. Veja ferramentas/restaurar-binarios.sh.
if [ ! -f fusionApp/src/main/assets/dotnet-arm64.zip ] || \
   [ ! -f fusionApp/src/main/assets/mods/KaioCore.dll ]; then
  bash ferramentas/restaurar-binarios.sh
fi

if [ -z "${JAVA_HOME:-}" ]; then
  for candidato in "$HOME/workspace/prime-dash-jogo/tools/jdk-17.0.21.1+2" /usr/lib/jvm/java-17-openjdk-amd64; do
    if [ -x "$candidato/bin/java" ]; then JAVA_HOME="$candidato"; break; fi
  done
fi
export JAVA_HOME="${JAVA_HOME:?Defina JAVA_HOME com um JDK 17}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$PWD/.gradle-home}"

# Gradle baixado a mao (o wrapper usa HttpURLConnection, que nao fala com alguns proxies);
# se nao existir, usa o wrapper normal.
if [ -x ".tools/gradle-9.7.1/bin/gradle" ]; then
  GRADLE=".tools/gradle-9.7.1/bin/gradle"
else
  GRADLE="./gradlew"
fi

# Downloads em runtime (libunity unstripped + libs Unity do FusionCore.UnityDependencies):
# sem isso o jogo abre com a libunity original e alguns mods podem nao funcionar.
# E o mesmo switch do fork original, renomeado.
"$GRADLE" :fusionApp:assembleDebug -PkaioPermitirDownloads=true --console=plain "$@"

APK="fusionApp/build/outputs/apk/debug/fusionApp-debug.apk"
echo "APK: $APK"
ls -lh "$APK"
