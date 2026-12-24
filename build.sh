#!/bin/bash
# Builds PowerWatch.apk with the Android SDK tools (Git Bash on Windows): build.sh
# Signed with the debug key, or with your own: KEYSTORE_PROPERTIES=path/to/keystore.properties ./build.sh
set -e
cd "$(dirname "$0")"
SDK="$(cygpath -m "$LOCALAPPDATA")/Android/Sdk"; BT="$SDK/build-tools/36.0.0"; AJ="$SDK/platforms/android-36/android.jar"
JB="/c/Program Files/Android/Android Studio/jbr/bin"
rm -rf out; mkdir out
"$JB/javac.exe" -nowarn -encoding UTF-8 -d out/test src/local/powerwatch/{Core,HaCore,VoltCore,DtekCore,WifiCore,PlanCore,Json,Html,Sources,Places,Pics,SumyFont}.java test/CoreTest.java
"$JB/java.exe" -cp out/test local.powerwatch.CoreTest
"$BT/aapt2.exe" compile --dir res -o out/res.zip
"$BT/aapt2.exe" link -I "$AJ" --manifest AndroidManifest.xml --java out/gen -o out/u.apk out/res.zip
"$JB/javac.exe" -nowarn -Xlint:-options --release 8 -encoding UTF-8 -cp "$AJ" -d out/cls $(find src out/gen -name '*.java')
"$JB/jar.exe" cf out/c.jar -C out/cls .
"$JB/java.exe" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --min-api 21 --lib "$AJ" --output out out/c.jar
(cd out && "$JB/jar.exe" uf u.apk classes.dex)
"$BT/zipalign.exe" -f 4 out/u.apk out/a.apk
sign() { "$JB/java.exe" -jar "$BT/lib/apksigner.jar" sign "$@" --v4-signing-enabled false --out PowerWatch.apk out/a.apk 2>/dev/null; }
if [ -n "$KEYSTORE_PROPERTIES" ]; then
  # A release: storeFile, storePassword, keyAlias and keyPassword from that file. The passwords are never printed.
  prop() { sed -n "s/^$1[ ]*=[ ]*//p" "$KEYSTORE_PROPERTIES" | tr -d '\r' | sed 's/\\\(.\)/\1/g'; }
  export KS_PASS="$(prop storePassword)" KEY_PASS="$(prop keyPassword)"
  sign --ks "$(prop storeFile)" --ks-key-alias "$(prop keyAlias)" --ks-pass env:KS_PASS --key-pass env:KEY_PASS
else
  sign --ks "$(cygpath -m "$USERPROFILE")/.android/debug.keystore" --ks-pass pass:android
fi
"$JB/java.exe" -jar "$BT/lib/apksigner.jar" verify --min-sdk-version 21 PowerWatch.apk 2>/dev/null
rm -rf out; ls -l PowerWatch.apk
