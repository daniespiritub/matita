# Compilar

## Requisitos

- JDK 17 (probado con Temurin 17.0.20)
- Android SDK con `platforms;android-35` y `build-tools;35.0.0`
- Android Studio Ladybug o posterior (opcional)
- ~3 GB libres para la caché de Gradle

El *wrapper* descarga Gradle 8.9; AGP 8.6.1, Kotlin 2.0.21.

## Pasos

```bash
# 1. Indicar el SDK (o abrir el proyecto en Android Studio, que lo crea solo)
echo "sdk.dir=/ruta/al/Android/Sdk" > local.properties

# 2. APK de prueba (debug), una por ABI más una universal
./gradlew :app:assembleDebug
#    -> app/build/outputs/apk/debug/app-universal-debug.apk

# 3. Pruebas unitarias (JVM)
./gradlew :core:testDebugUnitTest

# 4. Pruebas en dispositivo (motor Office y motor PDF)
./gradlew :engine-office:connectedDebugAndroidTest :engine-pdf:connectedDebugAndroidTest
```

## Release firmada

Crear `signing.properties` en la raíz (nunca se sube a git):

```properties
storeFile=keystore/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

o definir `MATITA_KEYSTORE_FILE`, `MATITA_KEYSTORE_PASSWORD`, `MATITA_KEY_ALIAS`, `MATITA_KEY_PASSWORD`. Luego:

```bash
./gradlew :app:assembleRelease
```

Sin firma, la release se genera sin firmar. R8 (minificación) está activado; las reglas de los motores van en `engine-*/consumer-rules.pro`.

## Documentos de prueba

`testdata/make_fixtures.py` genera los DOCX/XLSX/PPTX de las pruebas (requiere `python-docx`, `openpyxl`, `python-pptx`). Ya están copiados en `engine-office/src/androidTest/assets/`.

## Pruebas manuales en dispositivo

`tools/ui.py` maneja la app por adb (tocar por texto, escribir, capturas) y `tools/smoke.sh <0|1> <etiqueta>` recorre las pantallas principales en vertical (0) u horizontal (1). Cambian la rotación del teléfono: restaura después tu configuración (`settings put system accelerometer_rotation 1`).
