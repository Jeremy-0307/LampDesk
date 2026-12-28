#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME=$(/usr/libexec/java_home -v17)
export PATH="$JAVA_HOME/bin:$PATH"
bash tools/fetch.sh
./test.sh
dir=$(mktemp -d "$PWD/build/apk.XXXXXX")
trap 'rm -rf "$dir"' EXIT
mkdir -p "$dir"/{classes,dex}
.tools/aapt2 compile --dir res -o "$dir/res.zip"
.tools/aapt2 link -A assets -I .tools/android.jar --manifest AndroidManifest.xml -o "$dir/unsigned.apk" "$dir/res.zip"
javac --release 11 -classpath .tools/android.jar -d "$dir/classes" src/local/lampdesk/*.java
java -cp .tools/r8.jar com.android.tools.r8.D8 --min-api 33 --lib .tools/android.jar --output "$dir/dex" "$dir"/classes/local/lampdesk/*.class
(cd "$dir/dex"; zip -q "$dir/unsigned.apk" classes.dex)
keydir="$HOME/.local/share/lampdesk/signing"
mkdir -p -m 700 "$keydir"
if ! test -f "$keydir/password"; then
   (umask 077; openssl rand -hex 24 > "$keydir/password")
fi
export KEY_SECRET=$(cat "$keydir/password")
if ! test -f "$keydir/local.p12"; then
   (umask 077; keytool -genkeypair -alias lampdesk -keystore "$keydir/local.p12" -storepass:env KEY_SECRET -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=LampDesk Local")
fi
java -cp .tools/apksig.jar tools/Sign.java "$keydir/local.p12" "$dir/unsigned.apk" "$dir/LampDesk.apk"
mv "$dir/LampDesk.apk" LampDesk.apk
.tools/aapt2 dump badging LampDesk.apk |grep -E 'package:|launchable-activity|uses-permission|SdkVersion'
shasum -a 256 LampDesk.apk
