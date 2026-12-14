# Matita

Suite ofimática para Android **gratuita, sin publicidad, sin suscripciones, sin cuentas y sin conexión**, pensada para que la use cualquier persona, de cualquier edad.

> *Matita* significa «lápiz» en italiano. Identificador de la app: `io.github.daniespiritub.matita`.

## Qué hace (v0.1.0-alpha)

- **Documentos de texto**: abrir, editar y guardar DOCX y TXT (y texto de DOC antiguos), conservando todo lo que no se toca del archivo original. Negrita, cursiva, subrayado, tachado, tamaño, color, resaltado, alineación, listas, títulos, tablas (texto), encabezado, pie, números de página, buscar y reemplazar, recuento, deshacer/rehacer, dictado, lectura en voz alta, autoguardado, recuperación tras cierre, exportar a PDF, imprimir y compartir.
- **Hojas de cálculo**: XLSX, XLS y CSV; fórmulas (motor de Apache POI), formatos, colores, formatos numéricos, ordenar, filtrar, varias hojas, autocompletado y gráficos (como imagen).
- **Presentaciones**: PPTX; editar textos, añadir/duplicar/eliminar/reordenar diapositivas, formas, imágenes, fondos, plantillas propias, modo presentación, exportar a PDF.
- **PDF**: leer, buscar, resaltar, comentar, añadir texto, firma manuscrita, formularios, unir, organizar, separar, girar, proteger (AES-256), quitar contraseña (conociéndola), comprimir, extraer texto e imágenes, PDF↔imágenes, convertir documentos a PDF.
- **Escáner**: cámara con detección automática de bordes y captura automática, corrección de perspectiva, filtros (nítido, B/N, gris), varias páginas → PDF.
- **Mis documentos**: carpetas, búsqueda sin acentos, filtros por tipo, favoritos, recientes, papelera (30 días), documentos protegidos con huella/PIN, abrir archivos recibidos de otras apps.
- **Tres modos** (sencillo, equilibrado, avanzado) elegidos al inicio según la edad y cambiables siempre; **asistentes guiados** (firmar y enviar, escanear y enviar, fotos a PDF, unir PDF, imprimir, enviar).
- **Accesibilidad**: TalkBack, tamaño de texto, alto contraste, tema oscuro, reducción de animaciones, botones grandes con texto.
- **Idiomas**: español, inglés e italiano.

Lo que **todavía no** existe está listado en la app (*Ajustes › Acerca de*) y en [`docs/07-estado-y-hoja-de-ruta.md`](docs/07-estado-y-hoja-de-ruta.md): OCR, formatos ODF/RTF/PPT, maquetación idéntica a Office, firma digital con certificado e IA local.

## Privacidad

Internet solo para buscar actualizaciones (desactivable; nunca se envían datos ni documentos). Sin publicidad, rastreadores ni estadísticas. Perfil y datos solo en el teléfono. Detalles en [PRIVACY.md](PRIVACY.md) y [docs/08](docs/08-actualizaciones.md).

## Apoya el proyecto

Gratis y sin anuncios. Si te ayuda: [Ko-fi](https://ko-fi.com/danivex) · [Instagram](https://instagram.com/dani.bpe) · ⭐ dale una estrella al repositorio en GitHub.

## Compilar

Ver [BUILDING.md](BUILDING.md). Resumen:

```bash
./gradlew :app:assembleDebug
```

## Estructura

```
app/            Interfaz (Compose), editores, escáner, asistentes
core/           Perfil, modos, ajustes, biblioteca, papelera
engine-office/  Motor DOCX/XLSX/PPTX sobre Apache POI
engine-pdf/     Motor PDF sobre PdfBox-Android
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

## Licencia

**GPL-3.0-or-later.** Este programa es software libre: puedes redistribuirlo y modificarlo bajo los términos de la Licencia Pública General de GNU, versión 3 o (a tu elección) cualquier versión posterior. Se distribuye SIN NINGUNA GARANTÍA. Texto completo en [LICENSE](LICENSE); justificación en `docs/05`.

Quien distribuya una APK (también modificada) debe ofrecer el código fuente completo correspondiente bajo la misma licencia.

Componentes de terceros y sus licencias: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
