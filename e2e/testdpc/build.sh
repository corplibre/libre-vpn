#!/bin/sh
# Builds e2e/out/testdpc.apk without Gradle.
set -eu
src=$(cd "$(dirname "$0")" && pwd)
out=$src/../out/dpc
BT=$ANDROID_HOME/build-tools/36.0.0
JAR=$ANDROID_HOME/platforms/android-35/android.jar
rm -rf "$out" && mkdir -p "$out/classes"
$BT/aapt2 compile --dir "$src/res" -o "$out/res.zip"
$BT/aapt2 link -I $JAR --manifest "$src/AndroidManifest.xml" -o "$out/unsigned.apk" "$out/res.zip"
javac -nowarn --release 8 -cp $JAR -d "$out/classes" "$src"/src/test/dpc/*.java
$BT/d8 --lib $JAR --output "$out" "$out"/classes/test/dpc/*.class
(cd "$out" && zip -q unsigned.apk classes.dex)
$BT/zipalign -f 4 "$out/unsigned.apk" "$out/aligned.apk"
keytool -genkeypair -keystore "$out/k.jks" -storepass android -keypass android -alias k -keyalg RSA -dname CN=test -validity 30 2>/dev/null
$BT/apksigner sign --ks "$out/k.jks" --ks-pass pass:android --out "$out/../testdpc.apk" "$out/aligned.apk"
