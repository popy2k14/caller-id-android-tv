#!/bin/sh
# Ubuntu/WSL: sudo apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java openjdk-21-jdk-headless
# Usage: KS_PASS=<password> ./build.sh   (creates signing.jks on first use, keep that file private)
set -e
cd "$(dirname "$0")"
: "${KS_PASS:?set KS_PASS to the keystore password}"
export KS_PASS
JAR=/usr/share/java/com.android.android-23.jar
KEY="${KS_FILE:-signing.jks}"
rm -rf build; mkdir -p build/classes build/gen
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I $JAR
javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath $JAR -d build/classes src/io/github/popy2k14/calleridtv/*.java $(find build/gen -name R.java)
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/classes
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass:env KS_PASS -alias release \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Caller ID for Android TV" 2>/dev/null

# Two variants: Play Protect refuses to install downloaded apps with a notification listener,
# so only the second APK contains it.
make_apk() { # $1 = manifest, $2 = APK name
  aapt package -f -M "$1" -S res -I $JAR -F build/raw.apk
  (cd build && aapt add raw.apk classes.dex >/dev/null)
  zipalign -f 4 build/raw.apk build/aligned.apk
  apksigner sign --ks "$KEY" --ks-pass env:KS_PASS --out "$2" build/aligned.apk
  apksigner verify "$2" && echo "$2 ok"
}
mkdir -p build/standard
sed '/WHATSAPP begin/,/WHATSAPP end/d' AndroidManifest.xml > build/standard/AndroidManifest.xml
make_apk build/standard/AndroidManifest.xml CallerIdForAndroidTV.apk
make_apk AndroidManifest.xml CallerIdForAndroidTV-WhatsApp.apk
