#!/usr/bin/env bash
# Opens real files through the system picker in the RELEASE build (R8) and checks for crashes.
# usage: tools/release_check.sh <rotation 0|1> <tag>
export MSYS_NO_PATHCONV=1 PYTHONIOENCODING=utf-8
A=${ADB:-/c/Users/D/AppData/Local/Android/Sdk/platform-tools/adb.exe}; PKG=io.github.daniespiritub.matita
cd "$(dirname "$0")/.."
ui() { python tools/ui.py "$@" >/dev/null; }
$A shell settings put system accelerometer_rotation 0; $A shell settings put system user_rotation "$1"
for f in prueba.docx prueba.xlsx prueba.pptx contrato.pdf; do
  $A shell am force-stop $PKG; $A shell am start -n $PKG/io.matita.app.MainActivity >/dev/null; sleep 2
  ui tap "Omitir por ahora"; sleep 1           # first launch only
  ui tap "Abrir"; ui tap "Abrir un documento"; sleep 2
  python tools/ui.py tap "$f" >/dev/null || { ui key BACK; ui tap "Mostrar raíces"; ui tap "Descargas"; sleep 1; ui tap "$f"; }; sleep 5
  python tools/ui.py shot "$2-$f"
done
echo "[$2] fatal: $($A logcat -d -b crash | grep -c FATAL)"; $A logcat -d -b crash | grep -A8 FATAL | head -20
