#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_SDK_ROOT:?Set ANDROID_SDK_ROOT to an SDK containing Platform 35 and Build Tools 36.0.0}"
: "${JAVA_HOME:?Set JAVA_HOME to a JDK installation}"
: "${WATER_SIGNING_KEY:?Set WATER_SIGNING_KEY to your Android debug keystore}"
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"
tools="$ANDROID_SDK_ROOT/build-tools/36.0.0"
android="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
artifact="${1:-$PWD/build/Dread-Drop-Android.apk}"
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
mkdir -p "$temp/gen" "$temp/classes" "$temp/dex" "$temp/checks" "$(dirname "$artifact")"
"$tools/aapt2" compile --dir res -o "$temp/resources.zip"
"$tools/aapt2" link -o "$temp/unsigned.apk" -I "$android" --manifest AndroidManifest.xml \
    --min-sdk-version 27 --target-sdk-version 35 --version-code 7 --version-name 1.6 -A assets --java "$temp/gen" "$temp/resources.zip"
javac --release 8 -d "$temp/checks" src/app/watercheck/WaterPlan.java checks/WaterPlanCheck.java
java -cp "$temp/checks" app.watercheck.WaterPlanCheck
javac --release 8 -classpath "$android" -d "$temp/classes" src/app/watercheck/*.java "$temp/gen/app/watercheck/R.java"
jar cf "$temp/classes.jar" -C "$temp/classes" .
"$tools/d8" --min-api 27 --lib "$android" --output "$temp/dex" "$temp/classes.jar"
(cd "$temp/dex" && zip -q "$temp/unsigned.apk" classes.dex)
"$tools/zipalign" -f -P 16 4 "$temp/unsigned.apk" "$temp/aligned.apk"
"$tools/apksigner" sign --ks "$WATER_SIGNING_KEY" --ks-key-alias androiddebugkey \
    --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false --out "$artifact" "$temp/aligned.apk"
"$tools/apksigner" verify --verbose "$artifact"
