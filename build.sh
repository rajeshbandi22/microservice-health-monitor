#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
mkdir -p build/classes
javac --release 17 -d build/classes src/main/java/healthmonitor/HealthMonitor.java
jar --create --file build/health-monitor.jar --main-class healthmonitor.HealthMonitor -C build/classes .
