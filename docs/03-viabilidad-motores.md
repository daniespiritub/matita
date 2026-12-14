# 03 · Viabilidad de los motores ofimáticos (Fase 1)

Fecha: 2026-12-14 · Dispositivo de prueba: Samsung Galaxy S21 (SM-G991B), Android 15.

## 1. Pregunta

¿Cómo abrir, editar y guardar DOCX, XLSX y PPTX reales **dentro** de nuestra app, sin depender de otra aplicación, sin internet y con licencias reutilizables?

## 2. Opciones evaluadas

| Opción | Fidelidad de formato | Integración Android | Tamaño | Construcción | Licencia | Veredicto |
|---|---|---|---|---|---|---|
| **LibreOfficeKit** (LibreOffice core, `android/`) | Muy alta (renderizado real de páginas) | JNI/NDK; el visor oficial es experimental | 75–90 MiB **por ABI** | Solo Linux/macOS, NDK 27–29, ~12 h por ABI (referencia F-Droid), 50–80 GB de disco estimados | MPL-2.0 (+ terceros) | **Inviable ahora en este equipo** (Windows, C: con 2,7 GB libres). Viable como módulo opcional "alta fidelidad" compilado en CI Linux. |
| **Collabora Office Android** | Muy alta | WebView + LOKit; quejas recurrentes de lentitud | Similar | Igual que LOKit + `online` | MPL-2.0; marcas de Collabora deben retirarse | Igual que LOKit, con más capas. Descartado como base. |
| **ONLYOFFICE** | Alta | Editores móviles bajo licencia comercial (política 2026) | — | — | AGPL-3.0 + condición de logotipos; apps móviles no libres | **Descartado** (licencia). |
| **Apache POI** (Java) | Modelo completo del archivo; **sin renderizado** en Android (depende de java.awt) | Biblioteca JVM, sin NDK | ~15–25 MB de jars (≈14 MB de APK final con R8) | Gradle normal | Apache-2.0 | **Elegido para la v0.1** |

## 3. Prueba de concepto realizada (no simulada)

Test instrumentado `engine-office/src/androidTest/.../EnginePocTest.kt`, ejecutado en el S21:

| Prueba | Qué hace | Resultado |
|---|---|---|
| `docxRoundTrip` | Abre un DOCX real (títulos, negrita, cursiva, color, tabla, encabezado, pie), edita un párrafo, inserta otro, cambia una celda y el encabezado, añade números de página, guarda y reabre | ✅ Formato del párrafo conservado, párrafos no tocados idénticos, **todas las partes del paquete originales presentes** |
| `newDocx` | Crea un DOCX desde cero con estilos propios (Título 1, lista) | ✅ |
| `xlsxRoundTrip` | Abre XLSX con fórmulas entre hojas **sin valores en caché** (openpyxl), evalúa, edita, añade fórmula y formato, guarda, reabre | ✅ `SUM`, `IF`, referencias entre hojas, recalculado y guardado en caché |
| `pptxRoundTrip` | Lee posiciones heredadas de diseños/maestros, edita viñetas, añade diapositiva con fondo, reordena, guarda, reabre | ✅ (detectó un bug real: texto «Click to edit…» heredado en diapositivas nuevas → corregido) |
| `csvParse` | CSV con `;`, comillas y comillas escapadas | ✅ |

Los archivos guardados en el teléfono se extrajeron con `adb` y se reabrieron con **bibliotecas independientes** (python-docx, openpyxl, python-pptx): todo correcto, incluidos los valores de fórmulas guardados (18,95 · 6,3167 · 37,9).

También se verificó la **APK release con R8** abriendo documentos reales por el selector del sistema.

## 4. Hallazgos técnicos sobre POI en Android

- POI 5.5.1 funciona en Android 8+ **sin reempaquetar** para los usos de este proyecto (contrario a lo que sugieren guías antiguas): XMLBeans usa SAX/DOM, disponibles en Android.
- **No se puede usar** nada que toque `java.awt` / `javax.imageio`: renderizado de diapositivas, `getAnchor()`, `setFillColor(Color)`, `createPicture()` (redimensiona con AWT), `autoSizeColumn`. Se sustituyeron por acceso directo al XML (posiciones `a:xfrm`, rellenos `a:srgbClr`, imágenes `p:pic`).
- R8 necesita `-keep` de los paquetes de esquemas (reflexión de XMLBeans) y `-dontwarn` de las clases que `poi-ooxml-lite` no incluye. Reglas en `engine-office/consumer-rules.pro`.
- POI 6.x exige APIs de Java 17 que Android solo ofrece desde la API 34; se mantiene la rama 5.x para soportar Android 8.

## 5. Consecuencias honestas de la elección

| Aspecto | Con POI (v0.1) |
|---|---|
| Conservación del archivo | **Muy buena**: solo se reescriben los párrafos/celdas/formas que el usuario cambia; el resto del paquete OOXML se escribe tal cual. |
| Vista en pantalla | Maquetación **propia** de la app (no paginada como Word, diapositivas aproximadas). Se indica en la app. |
| Exportar a PDF | Con el motor de texto de Android: correcto pero no idéntico a Office. Se indica en la app. |
| ODT/ODS/ODP, RTF, PPT | **No soportados** en v0.1. La app lo dice y ofrece "abrir con otra app". |
| DOC (Word 97) | Importación del texto (HWPF) y guardado como copia DOCX. |
| XLS | Lectura y escritura completas (HSSF). |

## 6. Plan para alta fidelidad

1. Abstracción ya preparada: los editores dependen de sesiones (`WordSession`, `SheetSession`, `SlidesSession`) y del enrutador por formato; un segundo motor puede convivir.
2. Módulo opcional `engine-lokit` compilado en **GitHub Actions (Linux)**, publicado como APK/AAB separado o *feature module*, para: renderizado paginado fiel, ODF, RTF, PPT y exportación PDF idéntica.
3. Requisitos de redistribución de LOKit (MPL-2.0): publicar el código fuente de los archivos MPL modificados, conservar avisos de terceros, eliminar marcas "LibreOffice".
