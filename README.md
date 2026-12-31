<img src="docs/img/logo-matita.png" alt="Logo de Matita: una m blanca en 3D cuyo último trazo es un lápiz" width="128">

# Matita

Suite ofimática para Android **gratuita, sin publicidad, sin suscripciones, sin cuentas y sin conexión**, pensada para que la use cualquier persona, de cualquier edad.

> *Matita* significa «lápiz» en italiano. Identificador de la app: `io.github.daniespiritub.matita`.

## Novedades de la v0.2.0

Revisión de calidad completa (detalle en [`docs/10-auditoria-calidad.md`](docs/10-auditoria-calidad.md)):

- **Textos**: documentos largos fluidos (de 1,6 s a 31 ms por letra en un documento de 1.500 párrafos), más fieles a Word (listas numeradas, sangrías, interlineado, estilos, fuentes, superíndice, enlaces, saltos de página, tablas con filas y columnas), «Justificar» en pantalla y PDF con el tamaño y los márgenes del documento.
- **Presentaciones**: se dibujan con los colores del tema, fondos, diseño del patrón, formas, tablas y recortes; texto sobre la diapositiva, zoom, miniaturas con menú y arrastre, notas, temas 16:9 y modo presentador (notas, tiempo, mandos, pantalla externa).
- **PDF**: lápiz, subrayado y tachado, aspecto noche y sepia, organizar por rangos, firmas guardadas y varias por documento, borradores que no se pierden.
- **Escáner y OCR**: flash, varias páginas seguidas, ordenar y recortar de nuevo, nombre del PDF, lupa; OCR con cámara, idioma y texto corregible; las fotos compartidas preguntan qué hacer.
- **Accesibilidad**: elementos de las diapositivas y páginas legibles con TalkBack, medidas en dp, avisos con acción.

## Qué hace (v0.4.0)

- **Documentos de texto**: abrir, editar y guardar DOCX y TXT (y texto de DOC antiguos), conservando todo lo que no se toca del archivo original. Negrita, cursiva, subrayado, tachado, tamaño, color, resaltado, alineación, listas (también las de estilo de Word), títulos, tablas (texto, añadir y quitar filas), imágenes (ver, insertar, borrar), encabezado, pie, números de página, buscar y reemplazar, recuento, deshacer/rehacer, dictado, lectura en voz alta, modo lectura, comentarios, control de cambios de Word (ver, aceptar, rechazar y marcar los propios), índice, columnas, autoguardado, recuperación tras cierre, exportar a PDF, imprimir y compartir.
- **Hojas de cálculo**: XLSX, XLS y CSV; fórmulas (motor de Apache POI), formatos, colores, formatos numéricos, ordenar, filtrar, varias hojas, autocompletado, formato condicional, valores permitidos, tablas resumen y gráficos dentro del archivo.
- **Presentaciones**: PPTX; editar textos, añadir/duplicar/eliminar/reordenar diapositivas, formas, tablas, imágenes, gráficos, fondos, transiciones, plantillas propias, modo presentación, exportar a PDF.
- **PDF**: leer, buscar, resaltar, comentar, añadir texto, editar el texto impreso, firma manuscrita, formularios (se rellenan con «Mis datos», cifrados en el móvil), sellos, marca de agua, recortar, unir, organizar, separar, girar, proteger (AES-256), quitar contraseña (conociéndola), comprimir, extraer texto e imágenes, PDF↔imágenes, PDF a Word, convertir documentos a PDF.
- **Otros formatos**: ODT, ODS, ODP, RTF y PPT se abren como copia editable; guardar como ODT y ODS.
- **Plantillas**: cartas, currículum, informe, acta, factura, presupuesto, horario, tareas y presentaciones, creadas en el móvil.
- **Escáner**: cámara con detección automática de bordes y captura automática, corrección de perspectiva, filtros (nítido, B/N, gris), varias páginas → PDF con texto buscable; carné por ambas caras en una hoja a tamaño real.
- **Texto de una foto (OCR)**: sin conexión, con Tesseract (español, italiano e inglés incluidos); fotos, páginas de PDF escaneados y PDF escaneados con texto seleccionable.
- **Mis documentos**: carpetas, búsqueda sin acentos, también dentro de los documentos, versiones anteriores, filtros por tipo, favoritos, recientes, papelera (30 días), documentos protegidos con huella/PIN, abrir archivos recibidos de otras apps.
- **Tres modos** (sencillo, equilibrado, avanzado) elegidos al inicio según la edad y cambiables siempre; **asistentes guiados** (firmar y enviar, escanear y enviar, fotos a PDF, unir PDF, imprimir, enviar).
- **Accesibilidad**: TalkBack, tamaño de texto, alto contraste, tema oscuro, reducción de animaciones, botones grandes con texto.
- **Idiomas**: español, inglés e italiano.

Lo que **todavía no** existe está listado en la app (*Ajustes › Acerca de*) y en [`docs/07-estado-y-hoja-de-ruta.md`](docs/07-estado-y-hoja-de-ruta.md): guardar en ODP/PPT/RTF, maquetación idéntica a Office, firma digital con certificado e IA local.

## Privacidad

Versión de GitHub: Internet solo para buscar actualizaciones (desactivable; nunca se envían datos ni documentos). Versión de Google Play: **sin permiso de Internet**; las actualizaciones llegan por Play. Sin publicidad, rastreadores ni estadísticas. Perfil y datos solo en el teléfono. Detalles en [PRIVACY.md](PRIVACY.md) y [docs/08](docs/08-actualizaciones.md).

## Apoya el proyecto

Gratis y sin anuncios. Si te ayuda: [Ko-fi](https://ko-fi.com/danivex) · [Instagram](https://instagram.com/dani.bpe) · ⭐ dale una estrella al repositorio en GitHub.

## Compilar

Ver [BUILDING.md](BUILDING.md). Resumen:

```bash
./gradlew :app:assembleGithubDebug     # APK con actualizador
./gradlew :app:bundlePlayRelease       # AAB para Google Play
```

## Estructura

```
app/            Interfaz (Compose), editores, escáner, asistentes
core/           Perfil, modos, ajustes, biblioteca, papelera
engine-office/  Motor DOCX/XLSX/PPTX sobre Apache POI
engine-pdf/     Motor PDF sobre PdfBox-Android
engine-ocr/     Reconocimiento de texto sin conexión (Tesseract4Android)
docs/           Investigación, viabilidad, arquitectura, licencias, pruebas
testdata/       Generador de documentos de prueba
tools/          Utilidades de prueba en dispositivo
```

## Documentación

1. [Investigación de aplicaciones existentes](docs/01-investigacion-competidores.md)
2. [Tecnologías y licencias (fuentes)](docs/02-tecnologias-y-licencias-fuentes.md)
3. [Viabilidad de los motores ofimáticos](docs/03-viabilidad-motores.md)
4. [Arquitectura](docs/04-arquitectura.md)
5. [Auditoría de licencias y seguridad](docs/05-licencias-y-seguridad.md)
6. [Pruebas](docs/06-pruebas.md)
7. [Estado y hoja de ruta](docs/07-estado-y-hoja-de-ruta.md)
8. [Actualizaciones automáticas](docs/08-actualizaciones.md)
9. [Publicar en Google Play](docs/09-google-play.md)

## Licencia

**GPL-3.0-or-later.** Este programa es software libre: puedes redistribuirlo y modificarlo bajo los términos de la Licencia Pública General de GNU, versión 3 o (a tu elección) cualquier versión posterior. Se distribuye SIN NINGUNA GARANTÍA. Texto completo en [LICENSE](LICENSE); justificación en `docs/05`.

Quien distribuya una APK (también modificada) debe ofrecer el código fuente completo correspondiente bajo la misma licencia.

Componentes de terceros y sus licencias: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
