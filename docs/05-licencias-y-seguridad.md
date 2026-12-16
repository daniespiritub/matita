# 05 · Auditoría de licencias y seguridad

Fuente: dependencias resueltas del *runtime* de la APK release (`./gradlew :app:dependencies --configuration releaseRuntimeClasspath`, 140 artefactos; lista en `docs/_deps.txt`).

## 1. Licencias de lo que realmente se distribuye

| Licencia | Componentes | Obligaciones al redistribuir |
|---|---|---|
| Apache-2.0 | Apache POI, XMLBeans, Commons, Log4j API, SparseBitSet, PdfBox-Android, AndroidX/Compose/Material Icons, Kotlin, coroutines, Okio, Guava ListenableFuture, AutoValue annotations | Incluir el texto de la licencia y **los NOTICE** (hecho: `LICENSES/Apache-2.0.txt`, `THIRD_PARTY_NOTICES.md`, pantalla *Acerca de › Licencias*); indicar cambios en archivos modificados (no hay modificaciones). |
| BSD-3-Clause | curvesapi | Conservar aviso de copyright y licencia (hecho). |
| MIT (Bouncy Castle) | bcprov, bcpkix, bcutil | Conservar aviso (hecho). |
| Apache-2.0 / BSD-2 / IJG / libpng / zlib | OCR: Tesseract4Android, Tesseract, Leptonica y librerías de imagen incluidas; modelos tessdata_fast | Avisos incluidos en `THIRD_PARTY_NOTICES.md` (hecho). |
| SIL OFL 1.1 | Fuente Figtree | Incluir copyright y licencia (hecho); no vender la fuente sola; compatible con GPL al ir incrustada. |

**No hay** componentes GPL, LGPL, AGPL, MPL ni licencias comerciales en la APK actual. No se incluyen fuentes, iconos ni imágenes de terceros propietarios: el icono y los gráficos son propios; los iconos de interfaz son Material Icons (Apache-2.0).

Componentes **evaluados y no incluidos** (ver `02-tecnologias-y-licencias-fuentes.md`): LibreOfficeKit/Collabora (MPL-2.0, futuro módulo opcional), ONLYOFFICE (AGPL + restricciones, descartado), ML Kit (propietario, descartado), OpenCV (Apache-2.0, no necesario), Tesseract4Android (Apache-2.0, previsto para OCR), llama.cpp (MIT, previsto para IA local).

## 2. Licencia del proyecto: GPL-3.0-or-later (decidida 2026-12-14)

- Todas las dependencias (Apache-2.0, BSD, MIT) son compatibles con GPL-3.0.
- La GPL garantiza que cualquier versión redistribuida siga siendo libre y con código fuente: coherente con «100 % gratuita y sin funciones bloqueadas».
- Es compatible con añadir después LibreOfficeKit (MPL-2.0 permite combinarse con GPL) y llama.cpp (MIT).
- Alternativa si se prefiere permitir derivados cerrados: Apache-2.0.
- Recomendación adicional: una política de marca propia cuando se elija el nombre (la GPL no protege el nombre).

Decisión tomada: GPL-3.0-or-later. Aplicación práctica:
- `LICENSE` con el texto completo; cabecera `SPDX-License-Identifier: GPL-3.0-or-later` en cada archivo fuente.
- Aviso legal visible en la app (*Ajustes › Acerca de*), como pide la GPL para programas interactivos.
- Al publicar cada APK hay que ofrecer el código fuente exacto de esa versión (p. ej., etiqueta de git en el repositorio público).
- Si se aceptan contribuciones externas, conviene un acuerdo de contribución (o DCO) para conservar la posibilidad de gestionar la licencia en el futuro.

## 3. Riesgos de seguridad y medidas

| Riesgo | Medida aplicada |
|---|---|
| **Bombas ZIP** en DOCX/XLSX/PPTX | `ZipSecureFile` de POI (ratio mínimo de compresión y tamaño máximo por entrada, activo por defecto). |
| **XXE / entidades externas** en XML | POI y XMLBeans crean los *parsers* con procesamiento seguro y sin DTD externos. |
| PDF malformados / enormes | PdfBox con memoria mixta y volcado a disco; errores capturados y mostrados en lenguaje sencillo; el original nunca se modifica. |
| Archivo con extensión falsa | Detección por firma binaria antes de elegir el motor. |
| Rutas maliciosas (`../`) | `LibraryRepository.resolve()` rechaza rutas fuera de la biblioteca (test `noPathEscape`). |
| Escrituras a medias / corrupción | Escritura en temporal + `fsync` + renombrado atómico (test de regresión para *writers* que cierran el flujo). |
| PDF descifrados en disco | Copia temporal en caché privada, borrada al cerrar y como máximo a las 24 h. |
| Fuga de datos | Internet solo para el canal de actualizaciones (HTTPS, sin identificadores, desactivable); ninguna otra conexión; `allowBackup=false` y nada a la nube; solo la transferencia directa entre móviles incluye Mis documentos y ajustes (nunca los protegidos); la copia manual es un ZIP que guarda el usuario; perfil y uso solo en DataStore local. |
| Documentos protegidos | Carpeta privada aparte, acceso tras BiometricPrompt (huella/cara o PIN del teléfono); no aparecen en Recientes. Cifrado en reposo: el del sistema (File-Based Encryption). **No** hay todavía cifrado adicional propio por archivo. |
| **PdfBox-Android sin mantenimiento** (última versión 2023-01, basada en PDFBox 2.0.27) | Riesgo aceptado temporalmente y documentado. Plan: *fork* propio actualizado a PDFBox 2.0.3x. Bouncy Castle se fuerza a una versión sin los CVE de 2024 (ver `engine-pdf/build.gradle.kts`). |
| Contraseñas PDF | «Quitar contraseña» exige la contraseña correcta; no hay ataques de fuerza bruta. |
| Actualización maliciosa | SHA-256 del manifiesto + mismo paquete + versión mayor + mismo certificado de firma; solo HTTPS; confirmación de Android (ver `08-actualizaciones.md`). |
