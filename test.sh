#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
sh build.sh
mkdir -p build/test-classes
javac --release 17 --add-modules jdk.httpserver -cp build/classes -d build/test-classes src/test/java/healthmonitor/*.java
java --add-modules jdk.httpserver -cp build/classes:build/test-classes healthmonitor.HealthMonitorTest

java --add-modules jdk.httpserver -cp build/classes:build/test-classes healthmonitor.MonitorServerTest
