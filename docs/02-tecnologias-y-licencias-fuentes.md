# 02 · Tecnologías, licencias y fuentes

> Fase 1 de "la suite". Estado verificado a **2026-12-14** con Maven Central, JitPack, la API de GitHub, Hugging Face y la documentación oficial. Lo que no se pudo verificar se marca **[no verificado]**. Esto no es asesoramiento legal.

## Resumen ejecutivo

| Componente | Versión actual | Licencia | Coordenadas / origen | Impacto aprox. | Veredicto |
|---|---|---|---|---|---|
| PdfBox-Android | 2.0.27.0 (2023-01-02) | Apache-2.0 | `com.tom-roush:pdfbox-android:2.0.27.0` (Maven Central) | AAR 3,25 MB + BouncyCastle 1.72 | **Usar**, con riesgo de mantenimiento |
| Apache POI | 6.0.1 (Maven Central, 2026-12-13); 5.5.1 (2025-11-30) | Apache-2.0 | `org.apache.poi:poi-ooxml` (+ shading de poi-on-android) | ~15–25 MB de JARs antes de R8 | **Usar**: 5.5.1 si minSdk 26; 6.x exige minSdk 34 en la práctica |
| Tesseract4Android | 4.9.0 (2025-06-11) | Apache-2.0 | `cz.adaptech.tesseract4android:tesseract4android:4.9.0` (JitPack) | AAR 12,8 MB (todas las ABIs) + tessdata | **Usar** |
| tessdata_fast | — | Apache-2.0 | GitHub `tesseract-ocr/tessdata_fast` | eng 4,1 MB · spa 2,3 MB · ita 2,7 MB | **Usar** |
| OpenCV | 5.1.0 / 4.14.0 | Apache-2.0 | `org.opencv:opencv:<v>` (Maven Central) | AAR de 122–153 MB (todas las ABIs, con prefab) | Opcional; mejor un build recortado |
| llama.cpp | v1.1.1 (2026-12-04) | MIT | Código fuente (CMake/NDK); ejemplo `examples/llama.android` | Librería de pocos MB; **modelos de 0,4–3 GB** | Fase posterior, opcional |
| Vosk | `vosk-android` 0.3.75 (Maven Central) | Apache-2.0 | `com.alphacephei:vosk-android:0.3.75` | AAR 13,5 MB + modelo de 39–48 MB | Opcional |
| LibreOfficeKit (core) | LO 26.2.x | MPL-2.0 (+ externos) | Build propio, solo Linux/macOS | +75–90 MiB por ABI | Módulo/edición "alta fidelidad", no en el núcleo |
| Collabora Office | 25.04.x / 26.04 | MPL-2.0 | Monorepo en gerrit.collaboraoffice.com | APK ~74 MB | Referencia; no conviene usarlo como base |
| ONLYOFFICE | — | AGPL-3.0 + términos §7 de logo; las apps móviles son **comerciales** | — | — | **Evitar** |
| ML Kit | text-recognition 16.0.1 (bundled) | Propietaria (términos Google) | `com.google.mlkit:*` | ~4 MB por script y ABI | **Descartar** (no FOSS, telemetría) |

---

## 1. LibreOffice core / LibreOfficeKit en Android

**Arquitectura.** En Android, las librerías de LibreOffice y los componentes UNO se compilan como archivos estáticos y se enlazan en **una sola librería**, `liblo-native-code.so`. El motivo es que el enlazador dinámico de Android limita cuántas librerías se pueden abrir con dlopen ([README.cross](https://raw.githubusercontent.com/LibreOffice/core/master/README.cross)). La app de ejemplo (`android/`) usa LibreOfficeKit (LOK) por JNI desde un único hilo (`LOKitThread`). LibreOffice corre en un hilo nativo "soffice", renderiza por teselas de 256×256 sobre OpenGL ES 2 y su interfaz deriva de Fennec, el antiguo Firefox para Android ([android/README.md](https://raw.githubusercontent.com/LibreOffice/core/master/android/README.md)). La documentación oficial la califica de **"experimental"** y advierte que solo incluye los servicios esenciales para que la APK no crezca, así que pueden faltar servicios ([docs.libreoffice.org/android](https://docs.libreoffice.org/android.html)).

**Requisitos de compilación (verificados):**
- **Sistema anfitrión:** Linux (sobre todo openSUSE). macOS se probó en el pasado. Desde Windows, en palabras del README, compilar "probablemente te volverá loco" ([README.cross](https://raw.githubusercontent.com/LibreOffice/core/master/README.cross)). Como el PC de desarrollo es Windows 10, harían falta una VM Linux, WSL2 **[no verificado que WSL2 funcione]** o un runner de CI Linux.
- **NDK:** el `configure.ac` de master rechaza NDK < 27 y solo da por probadas las versiones **27.\*–29.\*** ("only versions 27.* to 29.* have been used successfully"). El API level por defecto es **21** (`--with-android-api-level`) ([configure.ac](https://raw.githubusercontent.com/LibreOffice/core/master/configure.ac)).
- **Configuración** (`autogen.input`): `--with-distro=LibreOfficeAndroid` (ARMv7), `LibreOfficeAndroidAarch64`, `LibreOfficeAndroidX86` o `LibreOfficeAndroidX86_64`, más `--with-android-sdk=…` y `--with-android-ndk=…`. Opcional: `--enable-android-editing`.
- **Receta real reproducible (F-Droid, LibreOffice Viewer 26.2.7.3):**
  - NDK `29.0.14206865`.
  - `./autogen.sh --enable-release-build --with-vendor=F-Droid --with-android-package-name=… --with-distro=LibreOfficeAndroidAarch64 --enable-android-editing`.
  - Luego `make fetch` y `make`.
  - Paquetes del sistema: ant, autotools, bison, flex, gperf, nasm, JUnit 4, cabeceras de fontconfig/NSS/libxml/libxslt, xsltproc, etc.
  - **Timeout de 43 200 s (12 h) por build.** Son 4 builds por versión, una por ABI ([fdroiddata](https://gitlab.com/fdroid/fdroiddata/-/raw/master/metadata/org.documentfoundation.libreoffice.yml)).
- **Disco y tiempo:** no hay cifra oficial actual **[no verificado]**. Referencias:
  - Un blog no oficial pide ≥ 26 GB para el repo más un build de escritorio, y ≥ 8 GB de RAM ideal ([niocs](https://niocs.github.io/LOBook/misc/devsetup.html)).
  - Enlazar con símbolos completos requiere unos 16 GB de RAM más swap ([docs](https://docs.libreoffice.org/android.html)).
  - *Estimación propia:* reservar 50–80 GB por ABI y varias horas por build.
- **Tamaño resultante:** 75–90 MiB por ABI. arm64 = 83 MiB ([F-Droid](https://f-droid.org/en/packages/org.documentfoundation.libreoffice/)).
- **Mantenimiento:** el repo `LibreOffice/core` tiene actividad diaria (push del 2026-12-14). Históricamente el viewer se compila desde master y no se mantiene en ramas de release ([lista dev](https://lists.freedesktop.org/archives/libreoffice/2023-February/089927.html)).

**Obligaciones MPL-2.0:**
- Si se distribuye el binario, hay que ofrecer el código fuente de los archivos MPL, modificados o no (§3.2).
- Hay que conservar los avisos.
- Los archivos MPL no pueden cambiar de licencia, pero pueden convivir en un "Larger Work" con cualquier otra licencia (§3.3).
- La MPL-2.0 es compatible con GPL, LGPL y AGPL salvo que un archivo lleve el aviso "Incompatible With Secondary Licenses" **[no verificado archivo a archivo en LibreOffice]**.
- **Ojo:** `liblo-native-code.so` enlaza estáticamente librerías externas de `external/`, que tienen sus propias licencias. Hace falta auditar los avisos de terceros de la distro Android antes de publicar **[no verificado qué externos LGPL entran en la build Android]**. GitHub detecta el repo como GPL-3.0 porque `COPYING` es GPLv3; también incluye `COPYING.MPL` y `COPYING.LGPL`.

**Marca:**
- La política de TDF permite describir un derivado como "based on" o "derivative of" LibreOffice. El nombre del producto debe distinguirse claramente de LibreOffice ([TDF Trademark Policy, copia 2021](https://webcf.waybackmachine.org/web/20211020003559/https://wiki.documentfoundation.org/TradeMark_Policy)).
- **No usar el nombre ni el logo de LibreOffice como marca de la suite.** Verificar el texto vigente antes de publicar.

**Conclusión:** LOK es viable, pero solo como **módulo opcional "Abrir con alta fidelidad"** (edición o flavor aparte). No debe ir en el núcleo: multiplica por ~3 el presupuesto de APK y obliga a mantener un pipeline de CI Linux de horas por ABI.

## 2. Collabora Online / Collabora Office Android

- **Código:**
  - El desarrollo se movió a Gerrit. El repo de GitHub `CollaboraOnline/online` hoy solo contiene `docker/`, `kubernetes/` y los avisos, y GitHub queda para issues y artefactos ([GitHub](https://github.com/CollaboraOnline/online)).
  - `COPYING` dice MPL-2.0 (verificado).
  - El monorepo se clona con `git clone https://gerrit.collaboraoffice.com/online` e incluye `engine/` (el core) y la app.
- **Compilación de la app Android** ([guía oficial](https://www.collaboraoffice.org/post/build-code-android)):
  - Linux o macOS; **no se puede compilar en Windows**.
  - NDK ≥ 27, usado hasta la 30; los ejemplos usan `29.0.14206865`.
  - Distros `CPAndroidAarch64`, `CPAndroid`, `CPAndroidX86_64` y `CPAndroidX86`.
  - Después: `./configure --enable-androidapp` y `./gradlew build`.
- **Rebranding:** el build lo contempla:
  - `--with-app-name` cambia el nombre.
  - `--disable-branding` genera una app sin marca.
  - `--with-app-branding=<dir>` acepta `branding.css`/`branding.js` e imágenes propias.
  - Los iconos de `android/app/src/main/res` son de Collabora y hay que sustituirlos.
- **Marca:**
  - "Collabora", "Collabora Office", "Collabora Online", "CODE" y el logo son marcas.
  - Su política (cláusula 7) exige **retirar todas las marcas al distribuir binarios modificados**.
  - Collabora decide a su discreción si se cumple ([Trademark Policy](https://www.collaboraonline.com/trademark-policy/)).
- **Conclusión:** técnicamente se puede compilar y renombrar. Pero la interfaz WebView es justo lo que causa las quejas de lentitud (archivo 01), así que **no conviene como base de la suite**.

## 3. ONLYOFFICE (core, DocumentServer, apps móviles)

- **Licencia:** el núcleo y el servidor se publican bajo AGPLv3 con dos condiciones añadidas por §7 desde ~2021:
  - Obligación de conservar el logo de ONLYOFFICE.
  - Ninguna licencia de marca sobre ese logo.
- **Disputa:** Software Freedom Conservancy lo llama "badgeware" y "restricción adicional" ([SFC, abr. 2026](https://sfconservancy.org/blog/2026/apr/16/badgeware-onlyoffice-nextcloud-affero-gpl)). Nextcloud retiró esos términos en su fork Euro-Office ([Nextcloud](https://nextcloud.com/es/blog/euro-office-license-compliance-and-what-open-source-means/)). ONLYOFFICE lo califica de infracción.
- **Política de mayo 2026:**
  - Los forks necesitan identidad de marca propia.
  - Hay que acreditar a ONLYOFFICE en la interfaz interactiva.
  - Se aplica el derecho letón.
  - **Las apps iOS/Android son "gratuitas bajo licencia comercial"**, es decir, el editor móvil **no** es de código abierto ([ONLYOFFICE](https://onlyoffice.com/blog/2026/05/onlyoffice-license-and-trademark-policy)).
  - `github.com/ONLYOFFICE/documents-app-android` devuelve 404 (comprobado hoy).
- **Implicaciones de integrarlo:** obligaría a que toda la app fuera AGPL-3.0, arrastrando la disputa del logo y el riesgo legal. **Descartado.**

## 4. Apache POI en Android

- **Versiones** ([changes](https://poi.apache.org/changes.html), [download](https://poi.apache.org/download.html), Maven Central):
  - **6.0.0** (2026-10-22): mínimo **JDK 17**, log4j-api 2.26.1, xmlbeans 5.4.1.
  - **6.0.1**: ya en Maven Central (`lastUpdated` 2026-12-13); su changelog incluye una corrección para Android en builds de `poi-ooxml-lite`.
  - **5.5.1** (2025-11-30): última de la rama 5.x, con base Java 8.
  - Las versiones anteriores a 5.4.0 están afectadas por CVE-2025-31672.
- **¿Funciona en Android? Sí, con parches.** El proyecto de referencia es [centic9/poi-on-android](https://github.com/centic9/poi-on-android) (Apache-2.0, activo: push del 2026-11-23):
  1. **StAX / `javax.xml.stream`:** Android no lo trae. El proyecto `poishadow` genera un JAR "shaded" que **reubica** `javax.xml.stream`, `javax.xml.namespace` y `XMLConstants` a `org.apache.poi.javax.…` e incluye `com.fasterxml:aalto-xml:1.3.3`. Al arrancar hay que ejecutar:
     ```
     System.setProperty("org.apache.poi.javax.xml.stream.XMLInputFactory",  "com.fasterxml.aalto.stax.InputFactoryImpl");
     System.setProperty("org.apache.poi.javax.xml.stream.XMLOutputFactory", "com.fasterxml.aalto.stax.OutputFactoryImpl");
     System.setProperty("org.apache.poi.javax.xml.stream.XMLEventFactory",  "com.fasterxml.aalto.stax.EventFactoryImpl");
     ```
  2. **`java.awt`:** no existe en Android. El shading reubica `java.awt.Color`, `Dimension2D`, `AffineTransform`, `BufferedImage`, `FontRenderContext` y `TextLayout` a reimplementaciones propias. Siguen fallando partes de POI: anchos de columna automáticos, imágenes y operaciones gráficas. Hay que evitar `autoSizeColumn` y el render de diapositivas (`SlideShow.draw`) y renderizar con la propia interfaz.
  3. **log4j:** solo se incluye `log4j-api` 2.26.1, sin `log4j-core`. Basta con un no-op o un puente a Logcat **[no verificado el comportamiento exacto del StatusLogger en Android]**.
  4. **Recuento de métodos y desugaring:** la app de ejemplo activa `multiDexEnabled`, `coreLibraryDesugaring` (`desugar_jdk_libs:2.1.5`) y `minifyEnabled`.
  5. **Dependencias excluidas del shading:** `curvesapi`, `commons-codec` y `commons-lang3`. Hay que añadirlas a mano si se usan.
- **minSdk:**
  - El README todavía dice minSdk 26.
  - Pero el commit del 2026-11-23 *"Set minimum Java to 17 and minimumApi to 34 for Apache POI 6.0.0"* subió la app de ejemplo a **minSdk 34**. **Inferencia:** POI 6 usa APIs de Java 17 que solo trae Android 14.
  - **Decisión recomendada:** usar **POI 5.5.1 shaded** (como en la etiqueta 5.5.1 del proyecto, con minSdk 26) para cubrir Android 8+. Pasar a 6.x solo si el minSdk sube a 34.
- **Tamaño (JARs de 6.0.0 en Maven Central):**
  - `poi` 3,1 MB, `poi-ooxml` 2,1 MB, `poi-ooxml-lite` 6,1 MB (o `poi-ooxml-full` 14,3 MB), más xmlbeans, commons-compress/io/collections4/math3 y SparseBitSet.
  - Total: ~15–25 MB antes de R8. R8 recorta menos de lo esperado, porque xmlbeans carga tipos de esquema por reflexión y exige reglas `-keep` amplias **[estimación]**.
  - Usar `poi-ooxml-lite`, no `-full`.
- **Rendimiento:** XSSF/XWPF cargan todo el DOM en memoria. Para XLSX grandes hay que leer en streaming (`XSSFReader` + SAX) y evitar `XSSFWorkbook` completo en gama baja.

## 5. PdfBox-Android (TomRoush)

- **Coordenadas:** `implementation 'com.tom-roush:pdfbox-android:2.0.27.0'` en Maven Central (verificado: `latest` = `release` = 2.0.27.0, `lastUpdated` 2023-01-02, AAR de 3 254 019 bytes).
  - Ojo: en algunas páginas circula la errata `com.tom_roush`.
  - Inicializar con `PDFBoxResourceLoader.init(context)`.
- **Licencia:** Apache-2.0. Arrastra BouncyCastle 1.72 (`bcprov`/`bcpkix`/`bcutil-jdk15to18`, licencia tipo MIT).
- **Base:** PDFBox 2.0.27. Upstream ya va por **2.0.37 y 3.0.8**, de modo que el port lleva casi 4 años sin release (último push al repo: 2024-03-18). Tiene 115 issues abiertos. Es un **riesgo de mantenimiento y de seguridad**: valorar un fork interno que actualice a 2.0.3x.
- **API mínima:** 19 "para funcionalidad completa".
- **JPX/JPEG2000:** es opcional con `com.gemalto.jp2:jp2-android:1.0.3`, pero **no está en Maven Central** (404 comprobado) y JCenter está cerrado. Habría que recompilarlo o vendorizarlo. Sin esa librería, las imágenes JPX se ignoran.
- **Funciones** (heredadas de la API de PDFBox 2.0; el README solo dice "la mayoría de funciones están implementadas", así que **hay que validarlas con pruebas**):
  - Unir: `PDFMergerUtility`.
  - Dividir: `Splitter`.
  - Cifrar y descifrar: `StandardProtectionPolicy` y la carga con contraseña.
  - Extraer texto: `PDFTextStripper`.
  - Extraer imágenes: recorrer `PDResources`/`PDImageXObject`.
  - Rellenar AcroForm: `PDAcroForm.getField().setValue()` y aplanar.
  - Renderizar: `PDFRenderer` a `Bitmap`. Es lento comparado con PdfRenderer o PDFium.

## 6. Android PdfRenderer (plataforma)

- **API 21+:** solo renderiza (`openPage` → `render(Bitmap)`), **una página abierta a la vez**. Lanza `SecurityException` con PDFs protegidos por contraseña. El FD debe ser seekable. Google recomienda aislar PDFs no confiables en un proceso separado ([PdfRenderer](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer)).
- **Android 15 (V):** añade selección, búsqueda, anotaciones, tipo de formulario (AcroForm/XFA), `LoadParams` con contraseña y `write(…, removePasswordProtection)`.
- **Android 11–14:** lo mismo, vía `PdfRendererPreV` con S Extensions 13 ([PdfRendererPreV](https://developer.android.com/reference/android/graphics/pdf/PdfRendererPreV)).
- **Jetpack `androidx.pdf`:** 1.0.0-beta01 (agosto 2026). Lectura y render desde minSdk 28. `EditablePdfViewerFragment` añade anotaciones y formularios ([release notes](https://developer.android.com/jetpack/androidx/releases/pdf?hl=en)). Es de Google pero con licencia Apache-2.0 (AndroidX) **[no verificado si depende de GMS: AndroidX normalmente no]**.
- **Uso en la suite:** PdfRenderer o androidx.pdf **para ver**, que es rápido, nativo y no añade tamaño. PdfBox-Android **para modificar**.

## 7. Tesseract4Android (adaptech-cz)

- **Versión:** 4.9.0, publicada el 2025-06-11. Incluye Tesseract 5.5.1, Leptonica 1.85.0, libjpeg v9f y libpng 1.6.48.
  - La 4.8.0 (2024-12-01) añadió **páginas de 16 KB** (requisito de Android 15+), NDK r27c y subió el minSdk a 21.
  - El repo sigue activo (push del 2026-02-05) ([releases](https://github.com/adaptech-cz/Tesseract4Android/releases)).
- **Coordenadas (JitPack, no Maven Central):**
  ```
  // settings.gradle → repositories { maven { url = uri("https://jitpack.io") } }
  implementation 'cz.adaptech.tesseract4android:tesseract4android:4.9.0'        // monohilo
  implementation 'cz.adaptech.tesseract4android:tesseract4android-openmp:4.9.0' // multihilo
  ```
  Verificado: la API de JitPack para `cz.adaptech/tesseract4android` devuelve `latestOk 4.9.0`, `status ok`. La alias `com.github.adaptech-cz` marca la 4.9.0 como "Error", así que hay que usar el groupId `cz.adaptech…`.
- **Tamaño:** AAR de 12 848 454 bytes (OpenMP: 14 081 889). Por defecto compila las 4 ABIs (`abiFilters` comentado); con splits por ABI la parte nativa baja a ~3–4 MB por ABI **[estimación]**.
- **Licencia:** Apache-2.0. Las librerías incluidas tienen licencias permisivas propias (Leptonica, libjpeg IJG, libpng), que exigen avisos.
- **tessdata** (tamaños verificados por HEAD a GitHub raw, rama `main`):

  | Idioma | tessdata_fast | tessdata_best | tessdata (legacy+LSTM) |
  |---|---|---|---|
  | eng | 4,11 MB | 15,4 MB | 23,5 MB |
  | spa | 2,29 MB | 13,6 MB | 18,3 MB |
  | ita | 2,70 MB | 8,86 MB | 15,95 MB |
  | osd | 10,6 MB | 10,6 MB | 10,6 MB |

  Licencia de tessdata_fast: **Apache-2.0** ([repo](https://github.com/tesseract-ocr/tessdata_fast)). Requiere `traineddata` v4 en un subdirectorio `tessdata/` dentro de `filesDir` cuando se apunta a API ≥ 29.
- **Recomendación:** empaquetar `eng`, `spa` e `ita` fast (~9 MB en total). No empaquetar `osd`; detectar la orientación con heurística propia o como descarga opcional.

## 8. OpenCV Android SDK

- **Licencia:** Apache-2.0 desde 4.5.0, confirmado en el POM de 5.1.0.
- **Maven Central oficial desde 4.9.0:** `org.opencv:opencv:<v>`. Versiones publicadas: 4.9.0–4.14.0, 5.0.0, 5.0.0.1 y **5.1.0** (`latest`; `lastUpdated` 2026-11-10).
- **Tamaño del AAR:** 4.13.0 = 121,7 MB; 4.14.0 = 123,4 MB; 5.0.0 = 153,0 MB; 5.1.0 = 147,9 MB. Incluyen todas las ABIs y el prefab. El peso por ABI dentro de la APK **[no verificado]**.
- **Alternativa ligera:** [nihui/opencv-mobile](https://github.com/nihui/opencv-mobile) compara 242 MB del SDK oficial 4.9.0 con 17,6 MB de su build mínimo.
- **Recomendación:** para detectar bordes y corregir la perspectiva del escáner bastan `imgproc` y `core`. Usar un build recortado, o implementar la detección de cuadriláteros en Kotlin/C++ propio. No meter el AAR oficial completo.

## 9. llama.cpp en Android (IA local opcional)

- **Estado:** licencia MIT. Release **v1.1.1** (2026-12-04); el proyecto pasó de etiquetas `b####` a semver. Actividad diaria.
- **Android:** `docs/android.md` documenta tres vías ([android.md](https://raw.githubusercontent.com/ggml-org/llama.cpp/master/docs/android.md)):
  - **(a) Binding Kotlin** en `examples/llama.android`, mantenido con Arm. Detecta las capacidades de la CPU (hasta SME2) y expone un `InferenceEngine` con resultados como `Flow`.
  - **(b)** Termux.
  - **(c)** Compilación cruzada con CMake y NDK: `-DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DLLAMA_OPENSSL=OFF`.
  - KleidiAI es opcional para arm64.
- **Modelos pequeños realistas** (tamaño GGUF Q4_K_M verificado en Hugging Face; licencia según la etiqueta HF):

  | Modelo | Q4_K_M | Licencia | Restricciones |
  |---|---|---|---|
  | Qwen2.5-0.5B-Instruct | 491 MB | Apache-2.0 | Ninguna relevante |
  | Qwen2.5-1.5B-Instruct | 1 117 MB | Apache-2.0 | Ninguna relevante |
  | Qwen2.5-3B-Instruct | — | "other" (licencia propia de Qwen, **no** Apache) | Revisar; evitar |
  | Qwen3.5-0.8B (feb. 2026) | 533 MB | Apache-2.0 | Ninguna relevante |
  | Qwen3.5-2B | 1 281 MB | Apache-2.0 | Ninguna relevante |
  | Llama-3.2-1B-Instruct | 808 MB | Llama 3.2 Community License | Atribución "Built with Llama", política de uso aceptable y licencia aparte si se superan 700 M de usuarios activos mensuales **[términos de memoria, no re-verificados hoy]** |
  | Gemma 3 1B / 270M | 806 MB (1B) | Gemma Terms of Use | Política de usos prohibidos que debe trasladarse a los usuarios; no es OSI |
  | Gemma 4 E2B-it (mar. 2026) | 3 107 MB | **Apache-2.0** | Demasiado grande para gama baja |
  | Phi-4-mini-instruct (3,8B) | 2 492 MB | MIT | Grande |
  | SmolLM2-1.7B / Granite-4.0-1B | — | Apache-2.0 | Alternativas |

- **Requisitos realistas:** con un modelo de 0,5–0,8 B (≈0,5 GB) la inferencia es usable en 4 GB de RAM; los de 1,5–2 B piden ≥ 6 GB **[estimación]**. Nunca empaquetarlo en la APK: descarga opcional con hash verificado.

## 10. Reconocimiento de voz offline

- **Vosk:**
  - Licencia Apache-2.0 (repo `alphacep/vosk-api`, push del 2026-12-10).
  - `com.alphacephei:vosk-android:0.3.75` en Maven Central (AAR de 13,5 MB).
  - Modelos pequeños, todos Apache-2.0: `vosk-model-small-en-us-0.15` (40 MB), `small-es-0.42` (39 MB) y `small-it-0.22` (48 MB).
  - Ojo: **otros modelos son AGPL, GPL, LGPL o CC-BY-NC-SA**, así que hay que revisarlos uno a uno ([modelos](https://alphacephei.com/vosk/models)).
- **`SpeechRecognizer` de Android:**
  - `createOnDeviceSpeechRecognizer()` e `isOnDeviceRecognitionAvailable()` existen desde la API 31. `EXTRA_PREFER_OFFLINE` pide un motor offline.
  - Dependen del servicio de reconocimiento instalado, que en la práctica es el de Google, y de que el paquete de idioma esté descargado. Si no hay soporte, devuelven `ERROR_LANGUAGE_NOT_SUPPORTED` ([SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer)).
  - **No es garantizable** en móviles sin GMS **[comportamiento por fabricante no verificado]**.
- **Recomendación:** si se añade dictado, Vosk como módulo opcional. SpeechRecognizer solo como alternativa "si está disponible".

## 11. ML Kit (Document Scanner y Text Recognition): por qué se descarta

- **Document Scanner:** la interfaz, los modelos y los recursos se entregan **vía Google Play services**; no funciona sin GMS ([ML Kit Doc Scanner](https://developers.google.com/ml-kit/vision/doc-scanner)).
- **Text Recognition v2:**
  - Versión *bundled*: `com.google.mlkit:text-recognition:16.0.1`, ~4 MB por script y arquitectura.
  - Versión *unbundled*: `com.google.android.gms:play-services-mlkit-text-recognition:19.0.2`, que descarga el modelo vía GMS ([docs](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)).
- **Telemetría:** los SDK de ML Kit recogen información del dispositivo y de la app y métricas de rendimiento para diagnóstico y analítica, y usan Firebase Installations y Remote Config ([divulgación de datos](https://developers.google.com/ml-kit/android-data-disclosure)).
- **Conflictos con el objetivo:**
  - Es binario propietario.
  - Envía telemetría, lo que choca con "sin rastreo".
  - Depende de GMS en el escáner.
  - La política de F-Droid prohíbe librerías propietarias como Play Services o Firebase ([Inclusion Policy](https://f-droid.org/docs/Inclusion_Policy/)).
  - Artefact y Scanly lo usan, y por eso no son "100 % FOSS".

## 12. "PDFly" y "Scanly"

- **PDFly:** no se encontró ninguna app Android de código abierto con ese nombre. En Play hay apps propietarias con anuncios ("PDFly – Scanner & Tools", `com.pdfly.sacnner`, de Stravio; "PDFly – Reader & Viewer", `com.pdfly.file`) ([chrome-stats](https://chrome-stats.com/d/com.pdfly.sacnner)). El único "pdfly" abierto y verificable es **py-pdf/pdfly**: una CLI de Python (BSD-3-Clause, 581★, activa) **que no es Android**. **No hay un PDFly Android FOSS verificable.**
- **Scanly:** existe. Es `Azyrn/Scanly` (Apache-2.0, archivado) y se trasladó a `Azyrn/scanly-app` (Apache-2.0, 6★, push del 2026-12-12). Incluye escaneo, OCR, herramientas PDF, "AI Scan" y voz a texto. Su OCR offline usa **ML Kit** y su extracción con IA usa **Gemini**, que es nube ([AlternativeTo](https://alternativeto.net/software/scanly/about)). Sirve de referencia de interfaz, **no de base FOSS/offline**.

---

## 13. Matriz de compatibilidad de licencias (una sola APK distribuida)

Cada celda responde: **¿se pueden combinar ambos componentes en el mismo APK?** y qué licencia acaba teniendo el conjunto.

| ↓ componente / → combinado con | MIT | Apache-2.0 | BSD | MPL-2.0 | LGPL-3.0 | GPL-3.0 | AGPL-3.0 |
|---|---|---|---|---|---|---|---|
| **MIT** | ✅ | ✅ | ✅ | ✅ (archivos MPL siguen MPL) | ✅ (*) | ✅ → GPL-3 | ✅ → AGPL-3 |
| **Apache-2.0** | ✅ | ✅ | ✅ | ✅ | ✅ (*) | ✅ → GPL-3 (no con GPL-2-only) | ✅ → AGPL-3 |
| **BSD** | ✅ | ✅ | ✅ | ✅ | ✅ (*) | ✅ → GPL-3 | ✅ → AGPL-3 |
| **MPL-2.0** | ✅ | ✅ | ✅ | ✅ | ✅ vía §3.3 / secundaria | ✅ vía licencia secundaria (salvo aviso "Incompatible…") | ✅ ídem |
| **LGPL-3.0** | ✅ (*) | ✅ (*) | ✅ (*) | ✅ | ✅ | ✅ → GPL-3 | ✅ → AGPL-3 |
| **GPL-3.0** | → GPL-3 | → GPL-3 | → GPL-3 | → GPL-3 (MPL vía secundaria) | → GPL-3 | ✅ | ✅ (§13: el conjunto mezcla GPL-3 y AGPL-3) |
| **AGPL-3.0** | → AGPL | → AGPL | → AGPL | → AGPL | → AGPL | ✅ (§13) | ✅ (ojo: ONLYOFFICE añade términos §7 conflictivos) |

(*) LGPL: el usuario debe poder sustituir la librería. Con un `.so` dinámico en Android es sencillo. Si se enlaza **estáticamente** (como hace LibreOfficeKit dentro de `liblo-native-code.so`), hay que ofrecer los objetos para re-enlazar o el código fuente completo.

**Obligaciones prácticas del stack propuesto:**
- Apache-2.0 (POI, PdfBox-Android, Tesseract4Android, tessdata, OpenCV, Vosk): incluir LICENSE y los NOTICE (POI y PDFBox los traen) e indicar cambios.
- MIT/BSD (llama.cpp, BouncyCastle, Leptonica, libpng, libjpeg): avisos de copyright.
- MPL-2.0 (LibreOfficeKit): publicar el código fuente de esos archivos y avisos, y auditar los `external/`.
- Pesos de modelos: son una licencia aparte del código y se aplican a quien distribuye el modelo. Preferir Apache-2.0 o MIT (Qwen2.5 0.5B/1.5B, Qwen3.5 0.8B/2B, Gemma 4 E2B, SmolLM2, Phi-4-mini).
- Pantalla "Licencias de código abierto" generada automáticamente (por ejemplo con el plugin AboutLibraries **[no verificado qué plugin]**) y comprobada en CI.

## 14. Recomendación de licencia para el proyecto

Stack previsto: Kotlin/Compose + Apache POI + PdfBox-Android + Tesseract4Android (todos Apache-2.0), más LibreOfficeKit (MPL-2.0) y llama.cpp (MIT) como opcionales. **Todo es compatible tanto con Apache-2.0 como con GPL-3.0-or-later.** La elección depende de qué se quiere proteger:

- **Recomendación principal: GPL-3.0-or-later para la app.**
  - El riesgo real de una suite gratuita es que alguien la recompile, le meta anuncios y rastreadores y la suba a Play (es el problema P1 del archivo 01). La GPL obliga a esos clones a publicar su código bajo la misma licencia, lo que hace visibles los SDK añadidos.
  - Permite reutilizar código GPL-3.0 de proyectos afines, como FairScan.
  - Acepta todas las dependencias del stack: Apache-2.0 → GPL-3 es compatible; MPL-2.0 entra vía licencia secundaria; MIT y BSD sin problema.
  - Es plenamente compatible con F-Droid y Google Play.
- **Complemento imprescindible:** registrar o usar un **nombre y logo propios con una política de marca** (como hacen TDF y Collabora), para que los forks deban cambiar de nombre. La GPL no impide los anuncios; la marca sí impide que suplanten el nombre.
- **Alternativa: Apache-2.0** si se prioriza que empresas o terceros integren módulos (por ejemplo, el motor de conversión) en productos propietarios. Una opción mixta: app GPL-3.0-or-later y librerías internas reutilizables (`:engine-office`, `:pdf-tools`) en Apache-2.0.
- **Evitar en cualquier caso:** código AGPL (ONLYOFFICE, y MuPDF, que también es AGPL **[no investigado en este documento]**), SDK propietarios (ML Kit, Play Services, Firebase) y modelos con licencias "other" o no comerciales.
