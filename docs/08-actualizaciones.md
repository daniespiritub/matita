# 08 · Actualizaciones automáticas

## Cómo funciona

1. Una vez al día como máximo (al abrir la app, si está activado en *Ajustes › Actualizaciones*), la app descarga `update.json` del canal de versiones: `https://github.com/<repo>/releases/latest/download/update.json`. Es una petición GET simple: sin cuentas, cookies, identificadores ni analíticas.
2. Si `versionCode` es mayor que el instalado y la persona no saltó esa versión, muestra *Hay una versión nueva* con las notas en su idioma.
3. Al aceptar: descarga la APK de su arquitectura (o la universal) a la caché privada y comprueba **SHA-256**, **nombre de paquete**, **versión mayor** y **mismo certificado de firma** que la app instalada. Si algo no coincide, se borra y no se instala nada.
4. La APK se entrega al instalador de Android (`PackageInstaller`); **Android siempre pide confirmación**. Documentos y ajustes se conservan.

Solo se acepta HTTPS (configuración de seguridad de red); el modo debug permite además `http://127.0.0.1` para pruebas con `adb reverse`.

## Publicar una versión

```bash
./gradlew :app:assembleRelease -Pmatita.versionCode=2 -Pmatita.versionName=0.1.1 -Pmatita.githubRepo=OWNER/REPO
python tools/make_update_manifest.py app/build/outputs/apk/release 2 0.1.1 \
  https://github.com/OWNER/REPO/releases/download/v0.1.1 notes.json
# Crear la release v0.1.1 en GitHub y subir las APK + update.json como assets.
```

`matita.githubRepo` (en `gradle.properties`) activa también el botón «Dale una estrella en GitHub». Vacío = actualizaciones desactivadas y botón oculto.

## Prueba real (2026-12-14, Galaxy S21, Android 15, vertical y horizontal)

| Paso | Resultado |
|---|---|
| Comprobación automática al abrir | ✅ apareció «Versión 0.1.1-prueba» con notas |
| «Buscar ahora» en Ajustes | ✅ |
| Sin permiso de instalación → explicación + botón al ajuste | ✅ |
| Descarga (34 MB) + SHA-256 + firma | ✅ |
| Entrega al instalador de Android | ✅ («¿Deseas actualizar esta app?») |
| Instalación final | ⛔ **Bloqueada por Android**: `INSTALL_FAILED_VERIFICATION_FAILURE: Install not allowed` (servicio `com.google.android.verifier`) y, en otro intento, aviso de Play Protect «Se recomienda analizar la app». |
| La app informa del bloqueo / cancelación | ✅ mensaje claro y vuelta al estado inicial |

### Consecuencia importante

En móviles Android certificados, la **verificación de desarrolladores de Google** impide que una app instale actualizaciones de apps cuyo desarrollador no está registrado. No depende del código: afecta a cualquier app distribuida fuera de Play Store. `adb install` sigue funcionando porque está exento.

Opciones para que la actualización automática se complete:

1. Registrar el desarrollador y el paquete/clave de firma en la consola de verificación de desarrolladores de Android (requiere identidad del autor; decisión del propietario del proyecto).
2. Publicar en Google Play: Play gestiona las actualizaciones (el actualizador propio debe desactivarse en esa variante).
3. F-Droid: actualiza su propio cliente; su política desaconseja actualizadores propios (desactivar en esa variante).

Hasta entonces, si Android bloquea la instalación, la app lo explica y ofrece abrir la página de descargas.
