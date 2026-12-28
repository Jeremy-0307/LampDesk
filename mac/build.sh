#!/bin/zsh
set -euo pipefail
cd "${0:A:h}"
mkdir -p .build/LightBar.iconset
swiftc -swift-version 5 -target arm64-apple-macosx14.0 -D CHECK Radio.swift Screen.swift Checks.swift -o .build/checks
.build/checks .build
APP="Light Bar.app"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp Info.plist "$APP/Contents/Info.plist"
iconutil -c icns .build/LightBar.iconset -o "$APP/Contents/Resources/LightBar.icns"
swiftc -swift-version 5 -target arm64-apple-macosx14.0 -O Radio.swift Screen.swift App.swift -o "$APP/Contents/MacOS/LampDesk"
plutil -lint "$APP/Contents/Info.plist"
codesign --force --sign - "$APP"
codesign --verify --strict --verbose "$APP"
