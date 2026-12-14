# 01 · Investigación de competidores (Android)

> Fase 1 de "la suite": suite ofimática Android gratuita, sin anuncios y offline-first.
> Fecha de la investigación: 2026-12-14. Todas las cifras llevan fuente; lo que no se pudo verificar se marca como **[no verificado]**.

## 0. Método y limitaciones

- Las fichas de Google Play no se pudieron leer con herramientas automáticas (la página llega truncada), así que valoraciones, "Seguridad de los datos" y reseñas se tomaron de fuentes secundarias: agregadores (Capterra, G2, Trustpilot, AlternativeTo), foros oficiales, prensa y documentación del fabricante. **Las quejas citadas son indicativas, no una muestra estadística.**
- Los informes de Exodus Privacy (rastreadores por APK) devolvieron contenido basura/anti-bot durante esta sesión, así que **no hay recuento de rastreadores verificado** para ninguna app.
- Los tamaños de APK salen de APKMirror/F-Droid/GitHub Releases y cambian según la variante (ABI, DPI, bundle). Se dan como rangos.

## 1. Tabla resumen

| App | Licencia | Anuncios | Cuenta obligatoria | Muro de pago relevante | Tamaño APK aprox. | Offline |
|---|---|---|---|---|---|---|
| WPS Office | Propietaria | Sí | No para lo básico | PDF avanzado, sin anuncios = Premium | 123–167 MB (más en algunas variantes) | Sí (local) |
| Microsoft Word/Excel/PowerPoint (+ app M365 Copilot) | Propietaria | No | Sí para editar | Pantallas >10,1″ y funciones premium | Word: ~205–300 MB | Parcial |
| Collabora Office | MPL-2.0 | No | No | No | ~74 MB | Sí |
| ONLYOFFICE Documents | Comercial gratuita (los editores de escritorio y servidor son AGPL-3.0) | No | No para "En el dispositivo" | No (cloud propio aparte) | ~91–283 MB según variante | Sí |
| OfficeSuite / MobiOffice | Propietaria | Sí | No para lo básico | Premium 39,99 $/año | [no verificado] | Sí |
| Google Docs/Sheets/Slides | Propietaria | No | Sí (cuenta Google) | No (almacenamiento sí) | [no verificado] | Sí, por archivo |
| Artefact (ex ClearPDF) | Apache-2.0 (el README dice MIT o Apache-2.0) | No | No | No | 77–120 MB por ABI; universal 346 MB | Sí |
| LibreOffice Viewer | MPL-2.0 | No | No | No | 75–90 MiB por ABI | Sí |
| Polaris Office | Propietaria | Sí | [no verificado] | Exportar a PDF y editar PDF | [no verificado] | Parcial |
| Xodo PDF | Propietaria | [no verificado] | No para lo básico | Pro: formularios, OCR, escaneos ilimitados | [no verificado] | Sí |

---

## 2. Fichas por competidor

### 2.1 WPS Office (Kingsoft / WPS Software)

- **Funciones:** documentos, hojas de cálculo, presentaciones y PDF en una app; buena compatibilidad con formatos y aceptable en equipos antiguos según reseñas de Capterra ([Capterra](https://www.capterra.com/p/126794/WPS-Office/reviews/)).
- **Modelo de negocio:** contiene anuncios y compras dentro de la app. Valoración en Play de 4,4 con ~5,95 M reseñas, según el resumen del buscador de la ficha ([Play](https://play.google.com/store/apps/details?id=cn.wps.moffice_eng)). Existe además "WPS Office Lite" ([APKMirror](https://www.apkmirror.com/apk/wps-software-pte-ltd/wps-office-beta/)).
- **Tamaño:** WPS Office Lite 18.24.1 pesa 166,86 MB (enero 2026); las variantes Lite 26.x, entre 123 y 128 MB ([APKMirror](https://www.apkmirror.com/apk/wps-software-pte-ltd/wps-office-beta/wps-office-lite-26-4-3-release/)). Es muy pesado para un móvil de gama baja.
- **Privacidad:** su política declara que recoge identificadores (IP, Android ID, ID de publicidad) y datos de uso ([política WPS](https://www.wps.com/privacy-policy-new/)). En 2024 se divulgó en la app Android una vulnerabilidad de sobrescritura de archivos (patrón "Dirty Stream"), ya corregida ([TuxCare](https://tuxcare.com/blog/xiaomi-and-wps-vulnerabilities-file-overwrite-risks-alert/)). En 2022 hubo polémica en China por modificar archivos locales; Kingsoft lo negó ([TMTPost](https://en.tmtpost.com/post/6178087)). La versión de Windows tuvo un fallo explotado activamente (CVE-2024-7262) ([ESET](https://eset.com/blog/en/research/analysis-of-two-arbitrary-code-execution-vulnerabilities-affecting-wps-office/)). Eso no afecta a Android, pero sí a la confianza en la marca.
- **Quejas recurrentes:**
  - Facturación y suscripción: cobros inesperados tras pruebas gratuitas y dificultad para cancelar y conseguir reembolsos ([Trustpilot](https://www.trustpilot.com/review/wps.com?page=7)).
  - Anuncios demasiado frecuentes, incluso tras pagar según algunos usuarios ([Trustpilot](https://ca.trustpilot.com/review/wps.com?page=5)).
  - Muro de pago en funciones PDF, con un aviso de Premium "cada vez que quieres hacer algo" ([Trustpilot](https://ca.trustpilot.com/review/wps.com?page=6)).
  - Dudas sobre la privacidad en Android ([AlternativeTo](https://alternativeto.net/software/wps-office/about)).

### 2.2 Microsoft 365: app "Microsoft 365 Copilot" + Word/Excel/PowerPoint

- **Cambio estructural 2025–2026:** la app "Office" pasó a llamarse "Microsoft 365 Copilot" el 15 de enero de 2025 ([Microsoft](https://support.microsoft.com/office/22eac811-08d6-4df3-92dd-77f193e354a5)). Con el giro "AI-first" se retiró de esa app la edición de Word, Excel y PowerPoint y la lista completa de archivos. Ahora redirige a las apps independientes Word, Excel, PowerPoint y OneDrive ([Microsoft, feb. 2026](https://support.microsoft.com/microsoft-365-copilot/understand-changes-to-microsoft-365-copilot-mobile-app)). El aviso MC1184413 también elimina "Hacer disponible sin conexión" de la app Copilot ([mc.merill.net](https://mc.merill.net/message/MC1184413)).
- **Cuenta y muro de pago:** se puede iniciar sesión con una cuenta Microsoft gratuita. En planes no cualificados la edición está limitada a pantallas de hasta 10,1″ ([Microsoft](https://support.microsoft.com/help/9ef8b63a-05fd-4f9c-bac5-29da046833ea)). Crear o editar exige iniciar sesión ([SourceForge](https://sourceforge.net/app/microsoft-word/android/)).
- **Tamaño:** Word 16.0.20708.20010 (noviembre 2026) ocupa 234 MB; las builds de 2026 van de ~205 a ~298 MB, según los resultados de búsqueda de APKMirror ([APKMirror](https://www.apkmirror.com/apk/microsoft-corporation/word)). Para tener las tres apps hacen falta más de 600 MB.
- **Quejas recurrentes:**
  - Copilot desplaza las funciones básicas ([PCWorld](https://www.pcworld.com/article/2954732/users-arent-happy-with-copilot-ai-taking-over-the-microsoft-365-app.html)).
  - Antes una sola app bastaba; ahora hay que manejar varias apps pesadas ([WindowsForum](https://windowsforum.com/threads/microsoft-365-copilot-on-mobile-ai-first-editing-moves-to-standalone-apps.386666/)).
  - Login obligatorio para editar.
- **Licencia:** propietaria.

### 2.3 Collabora Office (Android)

- **Qué es:** el motor de LibreOffice con una interfaz basada en Collabora Online dentro de un WebView. Licencia "MPL v2 y otras" ([APKCombo](https://apkcombo.com/collabora-office/com.collabora.libreoffice/)). Tiene más de 1 M de instalaciones.
- **Versiones:** 25.04.9.1, con APK de 74,03 MB (marzo 2026) ([APKMirror](https://www.apkmirror.com/?p=12748085)). En el foro oficial aparecen anuncios de "Collabora Office 26.04 for Mobile" (septiembre–octubre 2026) ([foro](https://forum.collaboraonline.com/t/what-is-the-status-of-collabora-office-android/3593)).
- **Modelo:** sin anuncios ni cuenta.
- **Quejas recurrentes:**
  - Las hojas de cálculo van "muy, muy lentas", con desplazamiento a tirones; Microsoft va fluido en el mismo móvil ([foro Collabora](https://forum.collaboraonline.com/t/spreadsheets-and-documents-exhibit-slow-and-choppy-scrolling/1391)).
  - Congelaciones y alto consumo de RAM en un Pixel 6a ([GrapheneOS](https://discuss.grapheneos.org/d/7765-collabora-and-openoffice-are-to-heavy-to-run-on-pixel-6a)).
  - Lentitud al volver a la app tras cambiar a otra ([foro](https://forum.collaboraonline.com/t/very-slow-performance-on-android-when-switching-away-from-and-then-back-to-the-app/1897)).
  - En 2025 un usuario describió menús incompletos, archivos de solo lectura y sensación de prototipo ([foro](https://forum.collaboraonline.com/t/what-is-the-status-of-collabora-office-android/3593)).
  - Pérdida de trabajo si no se guarda, según reseñas de iOS (misma base de código) ([App Store](https://apps.apple.com/app/collabora-office/id1440482071)).
- **Lo que hizo bien:** Collabora encontró un cuello de botella en `WebView.loadUrl` con cadenas largas y en la versión 25.04 dice haber acelerado mucho la carga ([Collabora](https://www.collaboraonline.com/?p=49511)).
- **Lección para la suite:** la fidelidad del motor LibreOffice no compensa una interfaz web lenta en gama baja. Ver el archivo 02 para las implicaciones de compilarlo.

### 2.4 ONLYOFFICE Documents (Android)

- **Funciones:** editores de documentos, hojas y presentaciones; formularios PDF. La sección "En el dispositivo" trabaja sin conexión con DOCX/XLSX/PPTX/ODF/Pages/HWP. Se integra con Nextcloud, ownCloud, kDrive, OneDrive, Dropbox y WebDAV ([Help Center](https://helpcenter.onlyoffice.com/mobile/android/documents/overview.aspx)). Los formularios PDF solo se editan si se crearon en el portal ONLYOFFICE.
- **Licencia:** según su blog oficial de mayo 2026, las apps iOS/Android son **gratuitas bajo licencia comercial**. Los Desktop Editors y Docs Community son AGPLv3 ([ONLYOFFICE](https://onlyoffice.com/blog/2026/05/onlyoffice-license-and-trademark-policy)). El repositorio `ONLYOFFICE/documents-app-android` devuelve 404 en GitHub (comprobado 2026-12-14). Un mirror en Gitee lo mostraba como AGPL-3.0 ([Gitee](https://gitee.com/office-research/documents-app-android)) y en Lemmy se comentó su retirada ([Lemmy](https://lemmy.4d2.org/post/4249793/5638713)).
- **Tamaño:** 9.4.1 (junio 2026) figura con ~91 MB y ~283 MB según la variante ([APKMirror](https://www.apkmirror.com/apk/ascensio-system-sia/onlyoffice-documents/onlyoffice-documents-9-4-0-release/onlyoffice-documents-9-4-0-android-apk-download/)). Otra fuente indica 179 MB ([chrome-stats](https://chrome-stats.com/d/com.onlyoffice.documents)).
- **Quejas recurrentes:**
  - Documentos que no abren o fallan al abrir.
  - Lag y pulsaciones de teclado perdidas.
  - Sin texto predictivo ([chrome-stats](https://chrome-stats.com/d/com.onlyoffice.documents)).
  - En el foro hay hilos sobre bloqueos al abrir, apertura lenta y archivos que solo abren tras borrar la caché ([foro ONLYOFFICE](https://forum.onlyoffice.com/c/mobile-apps/36?page=1)).
- **Riesgo de licencia:** la disputa por los términos de logo AGPL §7 (Euro-Office/Nextcloud contra ONLYOFFICE; Software Freedom Conservancy lo califica de "badgeware") hace inviable reutilizar su código sin conflicto ([SFC](https://sfconservancy.org/blog/2026/apr/16/badgeware-onlyoffice-nextcloud-affero-gpl); [Nextcloud](https://nextcloud.com/es/blog/euro-office-license-compliance-and-what-open-source-means/)). Detalle en el archivo 02.

### 2.5 OfficeSuite → "MobiOffice" (MobiSystems)

- **Funciones:** suite completa con PDF. Se renombró a MobiOffice ([Trustpilot](https://ca.trustpilot.com/review/www.mobisystems.com)).
- **Modelo:** gratuita con anuncios y Premium a 39,99 $/año ([App Store](https://apps.apple.com/us/app/officesuite-docs-pdf-editor/id924005506?uo=4)). Al intentar modificar documentos pide actualizar a Premium ([SourceForge](https://sourceforge.net/app/officesuite/)).
- **Quejas recurrentes:**
  - Muchos anuncios en la versión gratuita ([SoftwareAdvice](https://www.softwareadvice.com/productivity/officesuite-profile/)).
  - "Propensa a cerrarse por los anuncios" ([App Store](https://apps.apple.com/app/924005506)).
  - Pocas fuentes incluso con Premium y pago anual extra por más fuentes ([Capterra](https://www.capterra.com/p/176449/OfficeSuite/reviews/)).
  - Paso de compra única a suscripción, calificado de "bait-and-switch" ([App Store](https://apps.apple.com/app/id924005506)).
  - Cambio de nombre percibido como cobro extra ([Trustpilot](https://ca.trustpilot.com/review/www.mobisystems.com)).
- **Tamaño y licencia:** tamaño [no verificado]; licencia propietaria.

### 2.6 Google Docs / Sheets / Slides

- **Offline:** la ayuda oficial dice que en Android se puede crear, ver y editar sin conexión. Hay que marcar cada archivo como disponible sin conexión, o activar en Ajustes que los recientes lo estén ([Google](https://support.google.com/docs/answer/6388102?hl=en&co=GENIE.Platform%3DAndroid)). La página no menciona la cuenta. Que las apps exigen una cuenta Google es conocimiento general **[no verificado con fuente oficial en esta sesión]**.
- **Quejas recurrentes:**
  - Sincronización offline poco fiable y sin forzar sync ([App Store](https://apps.apple.com/PH/app/id842842640)).
  - Archivos no preparados de antemano que no están disponibles en un avión ([Capterra p.7](https://www.capterra.com/p/160756/Google-Docs/reviews/?page=7)).
  - DOCX que no abren o pierden formato ([Capterra p.4](https://www.capterra.com/p/160756/Google-Docs/reviews/?page=4)).
  - Lentitud con archivos grandes o con imágenes ([Capterra p.2](https://www.capterra.com/p/160756/Google-Docs/reviews/?page=2)).
- **Licencia:** propietaria. Sin anuncios.

### 2.7 "Artefact": identificado, es real

- **Qué es:** app Android de código abierto, antes "ClearPDF". Repositorio actual: `ArtefactApp/Artefact` (antes `Chethan616/Artefact`), con ~1 047 estrellas, licencia Apache-2.0 según la API de GitHub. El README declara "MIT o Apache-2.0" ([GitHub](https://github.com/ArtefactApp/Artefact); [SourceForge mirror](https://sourceforge.net/mirror/artefact/)).
- **Funciones:**
  - PDF: lectura, OCR, anotaciones, formularios, firma, edición de texto, unir/dividir/comprimir/proteger.
  - Word: edición básica de párrafos.
  - Excel: rejilla con fórmulas que se recalculan; exporta XLSX, CSV y PDF.
  - PowerPoint: solo ver, presentar y exportar a PDF; los .ppt muestran solo texto.
  - Extras: notas, listas, notas de voz y una vista previa flotante.
  - Sin anuncios, sin cuenta, sin Internet.
- **Técnica:** motores en Rust (PdfCraft, WordCraft, GridCraft, DeckCraft), Kotlin/Compose y UniFFI. **El OCR usa ML Kit**, que es propietario. Requiere Android 10+.
- **Estado:** v3.0.0-beta.12 del 2026-12-02. Las APK de GitHub Releases pesan: arm64-v8a 96,9 MB, armeabi-v7a 77,5 MB, x86_64 110,8 MB, universal 346 MB (API de GitHub). Distribución por GitHub/Obtainium; no consta en Play ni en F-Droid.
- **Lección:** es el competidor conceptual más cercano a la suite (gratis, offline, sin anuncios, Compose). Sus puntos débiles:
  - Beta.
  - PowerPoint sin edición.
  - Depende de ML Kit, lo que bloquea F-Droid y el "100 % FOSS".
  - ~97 MB por ABI, mucho para gama baja.

### 2.8 LibreOffice Viewer (The Document Foundation)

- **Estado:** F-Droid publica la 26.2.7.3 (9 noviembre 2026), con APK de 83 MiB en arm64 y 75–90 MiB en las demás ABIs. Licencia MPL-2.0, Android 5.0+. Abre ODF, DOCX/XLSX/PPTX y DOC/XLS/PPT. La edición es "experimental, no apta para producción" ([F-Droid](https://f-droid.org/en/packages/org.documentfoundation.libreoffice/)).
- **Lección:** es la prueba de que LibreOfficeKit compila para Android. Pero la interfaz (heredada de Fennec, OpenGL ES 2) se mantiene poco ([docs.libreoffice.org](https://docs.libreoffice.org/android.html)).

### 2.9 Polaris Office

- **Modelo:**
  - Anuncios en los menús, no en la pantalla de edición ([TechRadar](https://www.techradar.com/reviews/polaris-office)).
  - Precios en EE. UU.: Smart 3,99 $/mes, Pro 5,99 $/mes y plan "AI" a 12,99 $/mes. También hay "Remove Ads" ([App Store](https://apps.apple.com/us/app/id698070860?l=en-us)).
  - La versión gratuita no exporta a PDF y da poco almacenamiento, según un blog de WPS, que es competidor y por tanto fuente con sesgo ([WPS blog](https://www.wps.com/blog/polaris-office-review/)).
- **Quejas:** los anuncios son intrusivos ([Capterra](https://www.capterra.com/p/210473/Polaris-Office/reviews/)).
- **Pendiente:** la exigencia de cuenta y el tamaño están **[no verificados]**.

### 2.10 Xodo PDF (Apryse)

- **Modelo:** lo básico es gratis y hay una suscripción para funciones avanzadas ([Apryse](https://support.apryse.com/support/solutions/articles/35000202072-introducing-xodo-mobile-subscription)).
- **Quejas:**
  - Límite de 3 escaneos diarios ([Capterra](https://www.capterra.com/p/210439/Xodo/)).
  - "Espera 100 $ al año por rellenar formularios PDF en Android" ([AlternativeTo](https://alternativeto.net/software/xodo/about)).
- **Lección:** rellenar formularios y escanear son funciones que los usuarios consideran básicas y les molesta pagar por ellas.

### 2.11 Escáneres de código abierto (referencia para el módulo de escaneo)

| Proyecto | Licencia | Estado | Notas |
|---|---|---|---|
| OSS Document Scanner (ahora `ossappscollective`) | MIT | ~2,7 k★, activo (dic. 2026) | OCR offline con modelos abiertos y descarga única; sincroniza con WebDAV/Drive/OneDrive ([IzzyOnDroid](https://apt.izzysoft.de/ftp/repo/fdroid/index/apk/com.akylas.documentscanner)) |
| MakeACopy | Apache-2.0 | 653★, activo; F-Droid 4.6.1 (jul. 2026) | Variante con PaddleOCR (F-Droid/Play) y otra con Tesseract (GitHub); Android 10+ ([F-Droid](https://f-droid.org/en/packages/de.schliweb.makeacopy/index.html)) |
| FairScan | GPL-3.0 | ~1,1 k★, activo | "Simple y respetuoso", procesa en local ([Play](https://play.google.com/store/apps/details?id=org.fairscan.app)) |

---

## 3. Síntesis

### 3.1 Problemas recurrentes y decisión de producto

| # | Problema observado | Dónde | Decisión concreta para la suite |
|---|---|---|---|
| P1 | Anuncios invasivos, incluso tras pagar | WPS, MobiOffice, Polaris | **Cero SDK de anuncios y cero analítica de terceros**. Que lo garantice el CI: lista de dependencias permitidas y build F-Droid reproducible. |
| P2 | Suscripciones, cobros en pruebas, cancelación difícil | WPS, MobiOffice, Xodo | Sin compras dentro de la app. Las donaciones, si las hay, por enlace externo y nunca en un flujo de trabajo. |
| P3 | Muro de pago en PDF (editar, formularios, exportar, escaneos/día) | WPS, Xodo, Polaris | Unir, dividir, rotar, proteger, rellenar AcroForm, firmar con imagen, exportar a PDF y escanear sin límite, todo **gratis en v1**. |
| P4 | Login obligatorio para editar o para usar | Microsoft, Google | Sin cuentas. Ningún flujo requiere red. |
| P5 | Apps de 120–300 MB (cada una) | WPS, Word, ONLYOFFICE, Artefact | **Presupuesto de APK**: ≤ 40 MB por ABI en el núcleo. Los módulos pesados (OCR por idioma, IA, LibreOfficeKit) se descargan aparte de forma opcional y verificable. |
| P6 | Lentitud, lag y bloqueos en gama media y baja, sobre todo en hojas de cálculo | Collabora, ONLYOFFICE | Interfaz nativa Compose (sin WebView para editar). Hojas virtualizadas y carga perezosa. Pruebas obligatorias en un móvil de 3 GB de RAM. |
| P7 | Pérdida de trabajo, sync poco fiable | Collabora (iOS), Google | Autoguardado con diario (journal) local y versiones; recuperación tras cierre forzado. "Guardar" nunca sobrescribe sin copia previa. |
| P8 | DOCX/XLSX que pierden formato | Google, varios | Política de **fidelidad conservadora**: lo que la suite no entiende se conserva intacto al guardar (round-trip). Aviso visible si una edición puede degradar el formato. Suite de regresión con documentos reales. |
| P9 | Interfaz recargada y Copilot por todas partes | Microsoft | Pantalla inicial con 4 acciones grandes (Abrir, Nuevo, Escanear, PDF). Modo "sencillo" con texto grande. Sin IA en la interfaz por defecto. |
| P10 | Privacidad: identificadores publicitarios, polémicas de acceso a archivos | WPS | Permisos mínimos (Storage Access Framework, sin `MANAGE_EXTERNAL_STORAGE`). Sin `INTERNET` en el núcleo; si un módulo descarga modelos, que lo haga a petición y con hash verificado. |
| P11 | Dependencia de ML Kit o Play Services | Artefact, Scanly | OCR con Tesseract y escaneo con OpenCV o algoritmo propio. Nada de GMS, para que sea compatible con F-Droid y móviles sin Google (Huawei, GrapheneOS). |

### 3.2 Necesidades no satisfechas

1. **Suite completa, gratuita, sin cuenta y de verdad ligera.** Las opciones FOSS son o pesadas y lentas (Collabora, LibreOffice Viewer) o incompletas y en beta (Artefact). Las ligeras tienen anuncios.
2. **Herramientas PDF del día a día sin pagar**: formularios, firma, unir/dividir y OCR.
3. **Escáner a PDF con OCR en español e italiano, offline y sin Google.** Los escáneres FOSS existen, pero separados de la suite.
4. **Uso por personas mayores o poco técnicas:** tipografía grande, pocas opciones y botones claros. **[No verificado con datos de reseñas]**: es una inferencia a partir de las quejas de complejidad y de la falta de un "modo sencillo" en los competidores; conviene validarlo con usuarios reales.
5. **Funcionar en móviles baratos** (2–4 GB de RAM, almacenamiento lleno) sin congelarse.

### 3.3 Oportunidades → decisión

| Oportunidad | Decisión |
|---|---|
| Posicionarse como "la suite que nunca te pide nada" | Mensaje de producto: sin anuncios, sin cuenta, sin Internet, sin pagos. Ficha de Play con "Seguridad de los datos" vacía y publicación en F-Droid. |
| Hueco entre Artefact (beta, ML Kit) y Collabora (pesada) | Kotlin/Compose nativo con POI y PdfBox-Android. LibreOfficeKit solo como módulo opcional "alta fidelidad". |
| El PDF es el gancho de entrada (la gente busca "unir PDF", "firmar PDF") | Módulo PDF completo en v1, antes que la edición avanzada de presentaciones. |
| Usuarios hispanohablantes e italianos | OCR con `spa`/`ita` empaquetado o de descarga única y verificada; interfaz traducida desde el día 1. |
| Accesibilidad como diferenciador | TalkBack probado; tamaños de toque ≥ 48 dp; modo de texto grande. |

### 3.4 Funciones que NO vale la pena añadir (al menos en v1–v2)

- **Colaboración en tiempo real y nube propia.** Contradice "offline-first", exige servidores y cuentas y es el terreno de Google y Microsoft. Como mucho, abrir y guardar vía SAF (que ya cubre Drive, Nextcloud, etc.).
- **Asistente de IA generativo en la interfaz principal.** Es la queja contra Microsoft. Un modelo de 0,5–1,5 B pesa 0,4–1,3 GB (ver archivo 02). Si se añade algún día, que sea un módulo opcional, apagado por defecto y para tareas concretas (resumir, reescribir).
- **Plantillas en línea, tiendas de fuentes, "temas premium".** Generan dependencia de red y presión para monetizar.
- **Traducción en la nube, dictado en la nube y conversión de formatos en servidores.** Rompen la promesa de privacidad.
- **Edición avanzada de PowerPoint (animaciones, transiciones, SmartArt) y macros/VBA.** Mucho coste y poco uso en móvil. Bastan ver, presentar, editar texto e imágenes de diapositivas simples y exportar a PDF.
- **Paridad total de formato DOCX en edición.** Es inalcanzable con POI; el objetivo es conservar en el round-trip, no reproducirlo todo.
- **Gestor de archivos propio completo, papelera en la nube, "limpiador".** Son funciones de relleno típicas de apps con anuncios.
- **Escáner de códigos QR, notas de voz o listas de la compra** (como hacen Artefact o Scanly). Diluyen el producto.
