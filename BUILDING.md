# Compilar

## Requisitos

- JDK 17 (probado con Temurin 17.0.20)
- Android SDK con `platforms;android-36` y `build-tools;35.0.0` o posterior
- Android Studio Ladybug o posterior (opcional)
- ~3 GB libres para la caché de Gradle

El *wrapper* descarga Gradle 8.9; AGP 8.6.1, Kotlin 2.0.21.

## Pasos

```bash
# 1. Indicar el SDK (o abrir el proyecto en Android Studio, que lo crea solo)
echo "sdk.dir=/ruta/al/Android/Sdk" > local.properties

# 2. APK de prueba (debug), una por ABI más una universal
#    Variantes: "github" (con actualizador automático) y "play" (sin permiso de Internet)
./gradlew :app:assembleGithubDebug
#    -> app/build/outputs/apk/github/debug/app-github-universal-debug.apk

# 3. Pruebas unitarias (JVM)
./gradlew :core:testDebugUnitTest

# 4. Pruebas en dispositivo (motores Office, PDF y OCR)
./gradlew :engine-office:connectedDebugAndroidTest :engine-pdf:connectedDebugAndroidTest :engine-ocr:connectedDebugAndroidTest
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
./gradlew :app:assembleGithubRelease   # APK para GitHub Releases (con actualizador)
./gradlew :app:bundlePlayRelease       # AAB para Google Play (docs/09)
```

**Guarda una copia de seguridad del keystore y de su contraseña fuera del PC.** Si se pierde, las versiones de GitHub ya instaladas no podrán actualizarse (Android exige la misma firma) y en Google Play habrá que pedir el cambio de clave de subida.

Sin firma, la release se genera sin firmar. R8 (minificación) está activado; las reglas de los motores van en `engine-*/consumer-rules.pro`.

## Documentos de prueba

`testdata/make_fixtures.py` genera los DOCX/XLSX/PPTX de las pruebas (requiere `python-docx`, `openpyxl`, `python-pptx`). Ya están copiados en `engine-office/src/androidTest/assets/`.

## Pruebas manuales en dispositivo

`tools/ui.py` maneja la app por adb (tocar por texto, escribir, capturas) y `tools/smoke.sh <0|1> <etiqueta>` recorre las pantallas principales en vertical (0) u horizontal (1). Cambian la rotación del teléfono: restaura después tu configuración (`settings put system accelerometer_rotation 1`).
