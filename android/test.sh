#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build/check
javac -d build/check src/local/lampdesk/{Signal,Route,Burst,Train,LightCheck}.java test/SignalTest.java
java -ea -cp build/check local.lampdesk.SignalTest
