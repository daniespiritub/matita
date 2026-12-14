#!/usr/bin/env bash
# On-device smoke test in one orientation: 0 = portrait, 1 = landscape.
# usage: tools/smoke.sh <rotation> <tag>
set -u
export MSYS_NO_PATHCONV=1 PYTHONIOENCODING=utf-8
A=${ADB:-/c/Users/D/AppData/Local/Android/Sdk/platform-tools/adb.exe}
R=$1; T=$2; PKG=io.github.daniespiritub.matita.debug
cd "$(dirname "$0")/.."
$A shell settings put system accelerometer_rotation 0
$A shell settings put system user_rotation "$R"
$A logcat -c
$A shell am force-stop $PKG
$A shell am start -n $PKG/io.matita.app.MainActivity >/dev/null; sleep 3
ui() { python tools/ui.py "$@"; }
ui shot "$T-01-home"
ui tap "Mis documentos" >/dev/null && sleep 2 && ui shot "$T-02-library"
for f in prueba.docx prueba.xlsx prueba.pptx; do
  ui tap "$f" >/dev/null && sleep 4 && ui shot "$T-03-${f/./-}"
  ui key BACK; sleep 1
done
ui key BACK; sleep 1
ui tap "Ajustes" >/dev/null && sleep 2 && ui shot "$T-04-settings"; ui key BACK
crash=$($A logcat -d -b crash | grep -c "FATAL")
echo "[$T] crashes: $crash"
$A logcat -d -b crash | grep -A12 FATAL | head -30
