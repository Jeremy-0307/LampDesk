#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
mkdir -p .tools
cd .tools
m=https://dl.google.com/dl/android/maven2/com/android/tools
get(){
  if ! test -s "$1"; then
    curl --retry 2 -fsSL "$2" -o "$1.part"
    mv "$1.part" "$1"
  fi
}
get aapt2.jar "$m/build/aapt2/8.7.3-12006047/aapt2-8.7.3-12006047-osx.jar"
get r8.jar "$m/r8/8.7.18/r8-8.7.18.jar"
get apksig.jar "$m/build/apksig/8.7.3/apksig-8.7.3.jar"
if ! test -f android.jar; then
  get android.txt 'https://android.googlesource.com/platform/prebuilts/sdk/+/refs/heads/main/35/public/android.jar?format=TEXT'
  /usr/bin/base64 -D -i android.txt -o android.jar.tmp
  unzip -tq android.jar.tmp
  mv android.jar.tmp android.jar
  rm android.txt
fi
unzip -oq aapt2.jar aapt2
chmod +x aapt2
cd ..; shasum -a 256 -c tools/SHASUMS
