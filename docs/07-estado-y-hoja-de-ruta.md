# 07 · Estado y hoja de ruta

## Estado por fase (v0.1.0-alpha)

| Fase | Estado |
|---|---|
| 1. Investigación, licencias, PoC de motores | ✅ Hecha (docs 01–03, 05; PoC en dispositivo) |
| 2. Arquitectura base, registro local, selección de modo | ✅ |
| 3. Gestor de archivos y navegación | ✅ (SAF, biblioteca, carpetas, papelera, favoritos, protegidos, abrir desde otras apps) |
| 4. Documentos, hojas y presentaciones | ✅ con POI (ver limitaciones) |
| 5. PDF, escáner y OCR | ✅ PDF · ✅ escáner (sin validar con papel real) · ❌ **OCR no implementado** |
| 6. Accesibilidad y asistentes | ✅ base (pendiente prueba completa con TalkBack) |
| 7. Personalización e IA local | ✅ personalización · ❌ **IA no implementada** |
| 8. Optimización, seguridad, APK | ✅ release R8 firmada con clave local de prueba; pendiente medición de rendimiento |

## Limitaciones conocidas de esta versión

- Vista del texto sin paginación; exportación PDF con maquetación propia (no idéntica a Word).
- Listas cuyo formato viene del estilo (sin numeración en el párrafo) se ven como texto normal; se conservan en el archivo.
- Tablas de Word: se edita el texto de las celdas; no se añaden/quitan filas ni se insertan imágenes en el texto.
- Presentaciones: vista aproximada (sin colores de tema, degradados, SmartArt, gráficos ni animaciones; todo ello se conserva al guardar).
- Hojas: gráficos solo como imagen; filtros solo de vista; las funciones de fórmula usan nombres en inglés.
- ODT/ODS/ODP/RTF/PPT y Office con contraseña: no soportados.
- Firma digital criptográfica: no implementada (solo firma manuscrita visual, indicado en pantalla).
- Rotación de página PDF ≠ 0: la firma se coloca correctamente pero la imagen no se gira con la página.

## Próximos pasos propuestos (por impacto)

1. **OCR** con Tesseract4Android 4.9.0 (Apache-2.0, JitPack) + `tessdata_fast` spa/eng/ita (~9 MB, Apache-2.0): «Extraer texto de una foto» y PDF escaneados con texto buscable (`TessPdfRenderer`). Añade código nativo → aquí sí ganan sentido las APK por ABI ya configuradas.
2. Validación del escáner con documentos reales y ajuste del detector.
3. Pruebas de usabilidad con personas de 8–85 años; revisar umbrales de `ModePolicy`.
4. Recorrido completo con TalkBack y Switch Access.
5. Inserción de imágenes y filas en DOCX; listas por estilo.
6. *Fork* mantenido de PdfBox-Android sobre PDFBox 2.0.3x.
7. Módulo opcional de **alta fidelidad** con LibreOfficeKit compilado en CI Linux (ODF, paginación real, PDF idéntico).
8. **IA local opcional** con llama.cpp (MIT) y modelos Apache-2.0 descargables aparte (Qwen2.5-0.5B ≈ 491 MB Q4_K_M): resumir, explicar, traducir, tarjetas de estudio. Requiere decidir cómo descargar el modelo sin añadir el permiso de Internet a la app principal (p. ej., importar el archivo del modelo con el selector, o un módulo/APK separado).
9. Más idiomas (pt, fr, de): solo hay que añadir traducciones a la tabla de cadenas.
