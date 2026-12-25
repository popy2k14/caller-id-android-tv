#!/bin/sh
# Ubuntu/WSL: sudo apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java openjdk-21-jdk-headless
# Usage: KS_PASS=<password> ./build.sh   (creates signing.jks on first use, keep that file private)
set -e
cd "$(dirname "$0")"
: "${KS_PASS:?set KS_PASS to the keystore password}"
export KS_PASS
JAR=/usr/share/java/com.android.android-23.jar
APK=CallerIdForAndroidTV.apk
KEY="${KS_FILE:-signing.jks}"
rm -rf build; mkdir -p build/classes build/gen
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I $JAR
javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath $JAR -d build/classes src/io/github/popy2k14/calleridtv/*.java $(find build/gen -name R.java)
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/classes
aapt package -f -M AndroidManifest.xml -S res -I $JAR -F build/raw.apk
(cd build && aapt add raw.apk classes.dex >/dev/null)
zipalign -f 4 build/raw.apk build/aligned.apk
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass:env KS_PASS -alias release \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Caller ID for Android TV" 2>/dev/null
apksigner sign --ks "$KEY" --ks-pass env:KS_PASS --out $APK build/aligned.apk
apksigner verify --verbose $APK | head -4
