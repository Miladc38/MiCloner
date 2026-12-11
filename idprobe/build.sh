#!/bin/bash
# Builds the tiny "ID probe" app (unsigned; Mi Cloner re-signs it when cloning) into
# app/src/main/assets/probe/idprobe.apk. Plain Java, aapt2 + javac + d8 (no Gradle module needed).
set -e
cd "$(dirname "$0")"
[ -f /workspace/tools/setup-android-env.sh ] && source /workspace/tools/setup-android-env.sh >/dev/null 2>&1
: "${ANDROID_HOME:?set ANDROID_HOME}"
SDK=$ANDROID_HOME; JAR=$SDK/platforms/android-35/android.jar; BT=$SDK/build-tools/35.0.0
AAPT2=${AAPT2_OVERRIDE:-$BT/aapt2}
rm -rf build && mkdir -p build/gen build/classes build/dex
$AAPT2 compile --dir res -o build/res.zip
$AAPT2 link -I $JAR --manifest AndroidManifest.xml --java build/gen -o build/probe.apk build/res.zip
javac -nowarn -source 11 -target 11 -cp $JAR -d build/classes $(find src build/gen -name '*.java') 2>&1 | grep -v "warning" || true
$BT/d8 --release --min-api 26 --lib $JAR --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q ../probe.apk classes.dex)
mkdir -p ../app/src/main/assets/probe && cp build/probe.apk ../app/src/main/assets/probe/idprobe.apk
ls -l ../app/src/main/assets/probe/idprobe.apk
