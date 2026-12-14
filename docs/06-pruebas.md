# 06 · Pruebas (2026-12-14)

Dispositivo: Samsung Galaxy S21 (SM-G991B), Android 15. Todas las pruebas de interfaz se hicieron **en vertical y en horizontal**, en la APK debug y en la **APK release (R8)**.

## Automatizadas

| Suite | Dónde | Resultado |
|---|---|---|
| `core` · `ModePolicyTest` (límites de edad, omitir, valores configurables) | JVM | 3/3 ✅ |
| `core` · `LibraryRepositoryTest` (nombres únicos, renombrar sigue en recientes, papelera y restaurar, búsqueda sin acentos, rutas `../` bloqueadas, recientes persistentes, *writer* que cierra el flujo) | JVM | 5/5 ✅ |
| `engine-office` · `EnginePocTest` (DOCX/XLSX/PPTX reales: abrir, editar, guardar, reabrir; DOCX nuevo; CSV) | S21 | 5/5 ✅ |
| `engine-pdf` · `PdfToolsTest` (unir, reordenar, girar, proteger AES-256, contraseña errónea, quitar contraseña, imágenes→PDF, extraer imágenes, firma, texto Unicode, resaltado, comentario, compresión de foto) | S21 | 3/3 ✅ |

Validación cruzada: los DOCX/XLSX/PPTX guardados por la app se reabrieron con python-docx, openpyxl y python-pptx; los PDF exportados y firmados, con pypdf (texto seleccionable intacto, imagen de firma incrustada).

## En dispositivo (manuales guiadas por `tools/ui.py`)

| Flujo | Vertical | Horizontal | Release |
|---|---|---|---|
| Bienvenida → perfil (alias, edad 70 con +/−) → **modo sencillo automático** | ✅ | ✅ | — |
| Omitir bienvenida → modo equilibrado | — | — | ✅ |
| Inicio, Mis documentos, Ajustes | ✅ | ✅ | ✅ |
| Crear documento, escribir, guardar → DOCX válido | ✅ | ✅ | — |
| Abrir DOCX/XLSX/PPTX reales | ✅ | ✅ | ✅ |
| Guardar como PDF desde el editor | ✅ | — | — |
| **Asistente «Firmar y enviar»** (elegir PDF con el selector del sistema → dibujar firma → colocarla → copia firmada → botones de envío) | ✅ | ✅ | ✅ |
| Visor PDF | ✅ | ✅ | ✅ |

## Fallos encontrados por las pruebas y corregidos

1. Diapositivas nuevas heredaban «Click to edit Master…» (motor).
2. El formato «se derramaba» a los párrafos siguientes al cargar un DOCX (spans inclusivos aplicados durante la construcción).
3. El render de diapositivas pintaba toda la pantalla de blanco (`drawColor` sin recorte en lienzos de Compose).
4. Teclado a pantalla completa en horizontal tapaba el documento (`IME_FLAG_NO_EXTRACT_UI`).
5. Etiquetas de la barra de formato cortadas en modo sencillo.
6. Contenido bajo la barra de navegación lateral en horizontal (insets).
7. Diapositiva recortada en horizontal (ajuste a ancho y alto).
8. **Todas las operaciones PDF guardadas en «Mis documentos» fallaban**: PdfBox cierra el flujo y el `fsync` posterior fallaba. Corregido con un flujo protegido + test de regresión.
9. Firma en horizontal: panel demasiado alto, trazo fuera del panel, colocación sin diseño apaisado.
10. Bouncy Castle 1.72 con CVE → forzado a 1.80.

## Lo que NO se ha probado todavía (pendiente, dicho claramente)

- **Escáner con la cámara sobre papel real** (compila y la pantalla de permisos funciona, pero la detección de bordes y la captura automática no se han validado con documentos físicos).
- Dictado por voz y lectura en voz alta (dependen de los servicios del teléfono).
- TalkBack activado recorriendo toda la app (las etiquetas de accesibilidad están puestas, no se ha hecho la prueba completa).
- Archivos grandes (cientos de páginas, hojas de >100 000 filas), consumo de batería y memoria medidos.
- Otras versiones de Android (solo Android 15) y móviles de gama baja.
- Tablets.
- **Pruebas de usabilidad con personas de distintas edades**: imprescindibles para validar los umbrales de edad y el modo sencillo; requieren participantes reales.
