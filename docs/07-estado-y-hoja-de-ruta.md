# 07 · Estado y hoja de ruta

## Estado por fase (v0.1.0-alpha, 2026-12-14)

| Fase | Estado |
|---|---|
| 1. Investigación, licencias, PoC de motores | ✅ Hecha (docs 01–03, 05; PoC en dispositivo) |
| 2. Arquitectura base, registro local, selección de modo | ✅ |
| 3. Gestor de archivos y navegación | ✅ (SAF, biblioteca, carpetas, papelera, favoritos, protegidos, abrir desde otras apps) |
| 4. Documentos, hojas y presentaciones | ✅ con POI (ver limitaciones) |
| 5. PDF, escáner y OCR | ✅ PDF · ✅ escáner (sin validar con papel real) · ✅ OCR sin conexión (Tesseract: fotos, PDF escaneados, PDF con texto buscable) |
| 6. Accesibilidad y asistentes | ✅ base (pendiente prueba completa con TalkBack) |
| 7. Personalización e IA local | ✅ personalización · ❌ **IA no implementada** |
| 8. Optimización, seguridad, APK | ✅ release R8 firmada con la clave de producción (guardada solo en el PC); variantes `github` (con actualizador) y `play` (sin permiso de Internet, AAB); targetSdk 36; pendiente medición de rendimiento |

## Limitaciones conocidas de esta versión

- Vista del texto sin paginación; exportación PDF con maquetación propia (no idéntica a Word).
- Imágenes en documentos de texto: se ven, se insertan (después del párrafo del cursor, a lo ancho de la página) y se borran; todavía no se pueden mover ni cambiar de tamaño. Formatos que Android no dibuja (EMF/WMF) aparecen como un recuadro gris y se conservan.
- Tablas de Word: se edita el texto, se añaden filas (copian el formato de la última) y se quita la última; no se añaden ni quitan columnas.
- Presentaciones: vista aproximada (sin colores de tema, degradados, SmartArt, gráficos ni animaciones; todo ello se conserva al guardar).
- Hojas: gráficos solo como imagen; filtros solo de vista; las funciones de fórmula usan nombres en inglés.
- ODT/ODS/ODP/RTF/PPT y Office con contraseña: no soportados.
- Firma digital criptográfica: no implementada (solo firma manuscrita visual, indicado en pantalla).
- Rotación de página PDF ≠ 0: la firma se coloca correctamente pero la imagen no se gira con la página.

## Próximos pasos propuestos (por impacto)

1. Validación del escáner y del OCR con documentos reales (papel, poca luz, letra manuscrita) y ajuste del detector.
2. Pruebas de usabilidad con personas de 8–85 años; revisar umbrales de `ModePolicy`.
3. Recorrido completo con TalkBack y Switch Access.
4. Publicación en Google Play (ver [docs/09](09-google-play.md)): cuenta de desarrollador, prueba cerrada, ficha.
5. Imágenes en DOCX: mover y cambiar tamaño; columnas en tablas.
6. *Fork* mantenido de PdfBox-Android sobre PDFBox 2.0.3x.
7. Módulo opcional de **alta fidelidad** con LibreOfficeKit compilado en CI Linux (ODF, paginación real, PDF idéntico).
8. **IA local opcional** con llama.cpp (MIT) y modelos Apache-2.0 descargables aparte (Qwen2.5-0.5B ≈ 491 MB Q4_K_M): resumir, explicar, traducir, tarjetas de estudio. Requiere decidir cómo obtener el modelo sin añadir el permiso de Internet a la variante de Play (p. ej., importar el archivo del modelo con el selector, o un módulo/APK separado).
9. Más idiomas (pt, fr, de): solo hay que añadir traducciones a la tabla de cadenas (también para el OCR: modelos `tessdata_fast` de cada idioma).
