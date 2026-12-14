# 04 · Arquitectura

## Módulos

```
app/            Interfaz (Jetpack Compose + Material 3), navegación, editores, escáner, asistentes
core/           Perfil local, selección de modo, ajustes (DataStore), biblioteca de archivos, papelera, recientes
engine-office/  Motor ofimático sobre Apache POI: DOCX/DOC/TXT, XLSX/XLS/CSV, PPTX + detección de formato
engine-pdf/     Operaciones PDF reales sobre PdfBox-Android
```

Dependencias: `app → core, engine-office, engine-pdf`. Los motores no conocen la interfaz; `core` no conoce los motores. Cada módulo se prueba por separado (unitarios en JVM para `core`, instrumentados en dispositivo para los motores).

## Decisiones y justificación

| Tecnología | Uso | Por qué |
|---|---|---|
| Kotlin + Coroutines | Todo | Estándar Android; operaciones pesadas fuera del hilo principal y cancelables. |
| Jetpack Compose + Material 3 | Interfaz | Tipografía escalable, temas (claro/oscuro/alto contraste) y semántica para TalkBack desde un solo sitio. |
| **EditText nativo** (no Compose) | Cuerpo del editor de texto | Compose aún no tiene editor de texto enriquecido; `EditText` aporta IME completo, **corrector ortográfico del sistema**, selección, accesibilidad y rendimiento con documentos largos. |
| Arquitectura | Estado en `AppViewModel` + sesiones de documento | MVVM ligero. Sin DI ni Room: el volumen de datos (perfil, ajustes, recientes) no lo justifica; menos tamaño y tiempo de compilación. |
| DataStore Preferences | Perfil, ajustes, uso local | Asíncrono, transaccional, sin esquema. |
| JSON (`org.json` del sistema) | Recientes, índice de papelera | Sin dependencias; escritura atómica. |
| Storage Access Framework | Abrir/guardar fuera de la app | Sin permisos de almacenamiento; respeta Android 10+. |
| Almacenamiento privado | «Mis documentos», protegidos, papelera | Aislado de otras apps; cifrado por el sistema (FBE). |
| BiometricPrompt | Bloqueo de app y documentos protegidos | Huella/cara o PIN del propio teléfono; la app no guarda contraseñas. |
| CameraX | Escáner | Compatible con móviles económicos; análisis a baja resolución. |
| Visión por computador propia | Bordes, perspectiva, filtros | OpenCV añadiría 30–40 MB por ABI. Detección por umbral de Otsu + componente conexa + esquinas extremas; perspectiva con `Matrix.setPolyToPoly`; umbral adaptativo con imagen integral; eliminación de sombras por estimación de iluminación. |
| Apache POI 5.5.1 | Office | Ver `03-viabilidad-motores.md`. |
| PdfBox-Android 2.0.27 | PDF | Única biblioteca Apache-2.0 madura para manipular PDF en Android. Sin mantenimiento desde 2023 → riesgo documentado en `05-licencias-y-seguridad.md`. |
| `PdfRenderer` (Android) | Ver PDF | Nativo (pdfium), rápido y sin coste de tamaño. |
| TextToSpeech / RecognizerIntent | Leer en voz alta / dictado | Servicios del sistema, funcionan sin conexión si el teléfono tiene voces/modelos descargados. |

## Flujo de un documento

1. Se abre por SAF, desde «Mis documentos» o desde otra app (`VIEW`/`SEND`).
2. `DocumentIO.detect()` lee la **firma binaria** del archivo (no se fía de la extensión).
3. `EditorRouter` elige editor; formatos no soportados muestran una pantalla honesta.
4. Al guardar: se genera el archivo completo en un temporal y luego se sustituye (escritura atómica). Si el origen es de solo lectura (p. ej. WhatsApp) se guarda **una copia** en «Mis documentos» y se avisa.
5. Cambios sin guardar → copia de **recuperación** privada cada 15 s; se ofrece al reabrir tras un cierre inesperado. Con autoguardado activado se guarda directamente si el archivo lo permite.
6. Las operaciones PDF nunca sobrescriben el original: crean «nombre (firmado).pdf», etc.

## Modos de interfaz

`ModePolicy` (core) decide el modo **inicial** por edad (valores configurables: 5–12 sencillo, 13–49 avanzado, 50–64 equilibrado, 65+ sencillo, sin edad → equilibrado). Nunca se cambia después sin acción del usuario (probado en `ModePolicyTest`, y editar el perfil no toca el modo). Los tres modos usan el mismo registro de herramientas (`Tool`) y los mismos motores: cambia la presentación, no la capacidad.

## Personalización local

- Contadores de uso por herramienta en DataStore → fila «Usas a menudo» separada (la cuadrícula principal no se mueve).
- Accesos fijados por el usuario (modo avanzado).
- El modo sencillo nunca reordena sus botones.
- Todo borrable desde Ajustes; nada sale del teléfono (la app **no declara permiso de Internet**).

## Rendimiento

- Hojas: celdas virtualizadas por filas (`LazyColumn`), filas cargadas por bloques de 100, caché de celdas por versión.
- PDF: páginas renderizadas bajo demanda con caché LRU; documentos grandes en memoria mixta con volcado a disco (`MemoryUsageSetting.setupMixed`).
- Imágenes del escáner y de presentaciones decodificadas con `inSampleSize`.
- Módulos pesados (cámara, TTS) solo se crean al entrar en su pantalla.
- `largeHeap` para documentos grandes en móviles con poca memoria por proceso.
