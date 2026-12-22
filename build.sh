#!/bin/bash
# Ubuntu: apt install aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 default-jdk-headless
set -euo pipefail; cd "$(dirname "$0")"
J=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf build; mkdir -p build/classes
javac -nowarn -source 8 -target 8 -encoding UTF-8 -bootclasspath $J -d build/classes src/de/tvtontest/*.java
dalvik-exchange --dex --min-sdk-version=21 --output=build/classes.dex build/classes
aapt package -f -M AndroidManifest.xml -S res -I $J -F build/u.apk
(cd build && unzip -qo u.apk AndroidManifest.xml && python3 ../patch_manifest.py AndroidManifest.xml 0x01010599 0x01010601 && zip -q u.apk AndroidManifest.xml classes.dex)
zipalign -f 4 build/u.apk build/a.apk
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=TV-Ton-Test Debug"
apksigner sign --ks debug.keystore --ks-pass pass:android --min-sdk-version 21 --out TV-Ton-Test.apk build/a.apk
