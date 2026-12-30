# 06 · Pruebas (actualizado 2026-12-14)

Dispositivo: Samsung Galaxy S21 (SM-G991B), Android 15. Todas las pruebas de interfaz se hicieron **en vertical y en horizontal**, en la APK debug y en la **APK release (R8)**.

## Automatizadas

| Suite | Dónde | Resultado |
|---|---|---|
| `core` · `ModePolicyTest` (límites de edad, omitir, valores configurables) | JVM | 3/3 ✅ |
| `core` · `BackupTest` (copia y restauración, sin duplicados, ZIP ajeno, rutas `../`, recientes separados por zona) | JVM | 3/3 ✅ |
| `core` · `LibraryRepositoryTest` (nombres únicos, renombrar sigue en recientes, papelera y restaurar, búsqueda sin acentos, rutas `../` bloqueadas, recientes persistentes, *writer* que cierra el flujo) | JVM | 5/5 ✅ |
| `engine-office` · `CellInputTest`, `SheetSessionTest` (números, fechas, %, moneda y códigos según el idioma; ordenar con fórmulas; CSV de Excel español) | JVM | 12/12 ✅ |
| `engine-office` · `EnginePocTest` (DOCX/XLSX/PPTX reales: abrir, editar, guardar, reabrir; DOCX nuevo; CSV; **imágenes y filas de tabla** insertar/borrar; **listas por estilo** desactivar/reactivar con `numId 0`; **borrar la imagen correcta** entre varias del mismo párrafo; **añadir forma y cuadro de texto** en PPTX; **mover dentro de un grupo**) | S21 | 10/10 ✅ |
| `app` · `TextEditorTest` (negrita en selección mixta, cambios durante el guardado) | S21 | 2/2 ✅ |
| `engine-ocr` · `OcrEngineTest` (texto de una imagen; PDF buscable A4 con capa de texto) | S21 | 2/2 ✅ |
| `engine-pdf` · `PdfToolsTest` (unir, reordenar, girar, proteger AES-256, contraseña errónea, quitar contraseña, imágenes→PDF, extraer imágenes, firma, texto Unicode, resaltado, comentario, compresión de foto, posición de cada letra para resaltar por texto, **unir con contraseñas**, **marca de copia**, **comprimir sin tocar logotipos**) | S21 | 7/7 ✅ |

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
| OCR: texto de una foto (carta en español), copiar/guardar | ✅ | ✅ | — |
| Variante Play: sin permiso de Internet, textos de actualización por Play | ✅ | ✅ | ✅ |
| DOCX: insertar imagen desde el selector, guardar, reabrir | ✅ | ✅ | ✅ |
| DOCX: añadir fila y escribir en ella; quitar fila con texto pide confirmación | ✅ | ✅ | — |
| DOCX: lista con estilo «List Bullet» se ve con viñetas y se puede desactivar | ✅ | ✅ | — |
| Ajustes rediseñados, estados iniciales de herramientas, hoja con cuadrícula fina | ✅ | ✅ | — |
| Smoke test de todas las pantallas sin cierres | ✅ | ✅ | — |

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
11. OCR: la confianza se leía después de liberar la imagen (siempre 0) y las páginas del PDF buscable salían de 45 cm (sin DPI en el JPEG).
12. Tras insertar una imagen el editor no se redibujaba (vista de Android reutilizada): ahora se reconstruye con el documento nuevo.
13. Imágenes demasiado altas en horizontal: altura limitada al 60 % de la pantalla.
14. «Hace 0 minutos» → «Hace un momento».
15. Cada resaltado o comentario en un PDF creaba un archivo nuevo («(anotado) (2)», «(anotado) (anotado)»…). Ahora el primero crea la copia y los siguientes se guardan en esa misma copia; el original sigue sin tocarse. Probado en el S21 en vertical y horizontal.
16. Los resaltados y notas guardados no se veían en el visor de Matita (el `PdfRenderer` de Android no dibuja anotaciones), aunque sí en Adobe o Chrome. Ahora el visor los lee con PdfBox y los pinta encima de la página. Test: `PdfToolsTest` comprueba que se leen de vuelta.
17. Resaltar en PDF obligaba a dibujar un recuadro. Ahora sigue el texto como un resaltador: desde donde empieza el dedo hasta donde termina, en orden de lectura, ajustado a palabras completas y con un rectángulo por línea (se ve mientras arrastras). En páginas sin texto (escaneos) sigue funcionando el recuadro. Test: `PdfToolsTest.glyphsFollowText`.
18. Cada resaltado se guardaba nada más soltar el dedo. Ahora los resaltados quedan pendientes en pantalla, con «Deshacer» y «Guardar»; se guardan todos juntos al pulsar «Guardar», y si sales o cambias de herramienta sin guardar, Matita pregunta (Guardar / No guardar / Cancelar). Probado en el S21.
19. En modo resaltar no se podía bajar por la hoja (un dedo resalta). Ahora dos dedos desplazan la hoja (y hacen zoom) sin resaltar nada; fuera de ese modo un dedo sigue desplazando como siempre. Probado en el S21 con un gesto real de dos dedos.
20. Borrar resaltados: en modo resaltar, tocar un resaltado (nuevo o ya guardado) lo quita; «Deshacer» lo devuelve y el borrado se aplica al pulsar «Guardar» junto con los nuevos. Test: `PdfToolsTest` quita un resaltado guardado y añade otro en la misma operación, sin tocar la nota.
21. Zoom rehecho: antes la página ampliada tapaba la barra de arriba y el zoom partía del centro, así que no siempre se llegaba al principio o al final de la página. Ahora la página se agranda de verdad, el zoom se centra entre los dedos y se recorre arriba/abajo y a los lados. Al girar el teléfono el zoom vuelve a tamaño normal.
22. Con dos dedos, cada pequeña variación de distancia entre ellos programaba una corrección diferida que deshacía el desplazamiento (la hoja se movía menos que los dedos). Ahora todo se aplica al momento: la hoja sigue exactamente a los dedos. Probado en el S21 en vertical y en horizontal con gestos reales de dos dedos; smoke test sin cierres en las dos orientaciones.
23. Color del resaltador: amarillo, verde, azul, rosa y naranja en la barra de resaltar; cada resaltado guarda su propio color (comprobado en el archivo con pypdf y al reabrir) y la app recuerda el último color. Cada color tiene nombre para TalkBack. Test: `PdfToolsTest` guarda dos colores y los lee de vuelta. Probado en vertical y horizontal.

24. **Los documentos se perdían al desinstalar o cambiar de móvil.** Nueva copia de seguridad (ZIP con carpetas, guardado donde elija el usuario) y restauración que nunca sobrescribe ni duplica; recordatorio en Mis documentos; Android pregunta si conservar los datos al desinstalar; transferencia directa entre móviles (sin nube). Tests: `BackupTest` (copia y restauración en un «móvil nuevo», segunda restauración sin duplicados, ZIP ajeno rechazado sin copiar nada, rutas `../` ignoradas). Probado en el S21.
25. Recientes y favoritos se borraban al operar en la zona protegida (las dos bibliotecas escribían el mismo `recents.json`). Test de regresión.
26. Documentos protegidos inaccesibles en los modos Sencillo y Equilibrado; papelera de protegidos invisible; sin bloqueo de pantalla no pasaba nada al proteger. Corregido y probado en vertical y horizontal.
27. Los avisos (snackbar) salían debajo de la barra de navegación.

28. Editor de textos: buscar escribía en el documento; negrita en selección mixta invertía trozos; lo tecleado durante el guardado se daba por guardado; borrar una imagen quitaba otra; PDF con imágenes gigantes y páginas sin fin (cierre por memoria); en horizontal el teclado tapaba el documento. Todo corregido. Tests: `TextEditorTest` (app, en el S21) y `EnginePocTest.deletesTheRightPicture`; PDF generado comprobado con pypdf y renderizado.
29. Los tests instrumentados de la app desinstalaban la app al terminar (se borraban los documentos de prueba). `gradle.properties` lo impide ahora; comprobado.

30. Presentaciones: **añadir forma o cuadro de texto cerraba la app** (POI usa `java.awt`); caché de imágenes que mezclaba fotos; guardado desde otro hilo; sin deshacer; mover dentro de un grupo hacía saltar la forma; «Aplicar» sin cambios perdía formato. Todo corregido. Tests: `EnginePocTest.addTextBoxAndShape`, `moveShapeInsideGroup`. Probado en el S21 (forma, deshacer, rehacer, deshacer hasta «Guardado», giro con historial).

31. PDF: memoria agotada con zoom (páginas de 51 MB, 8 en caché); Organizar se cerraba con un PDF dañado; bucles de contraseña al quitarla y al unir; comprimir agrandaba archivos y emborronaba logotipos; se podía sobrescribir un archivo ajeno con nombre «(anotado)». Todo corregido. Tests: `mergeWithPasswords`, `copyTags`, `compressKeepsLogos`. Comprimir sin ganancia probado en el S21.

32. Escáner: salir perdía las páginas sin preguntar y varias páginas agotaban la memoria. Ahora cada página va a un borrador en disco (JPEG + miniatura), se pregunta al salir y se ofrece continuar un escaneo interrumpido. Probado en el S21 (continuar 2 páginas, aviso al salir, PDF buscable creado y borrador vaciado).

33. Hojas: ordenar corrompía fórmulas (seguían apuntando a la fila vieja), fechas y códigos; las fechas editadas pasaban a texto; «1.234» se leía con el separador equivocado; CSV perdía ceros, cifras, separador y acentos. Nuevo intérprete de lo tecleado según el idioma (números, %, moneda, fechas, horas, códigos, «'» para texto) y CSV con detección de codificación y separador. Tests JVM: `CellInputTest` (7) y `SheetSessionTest` (5). Probado en el S21 con idioma español (EE. UU.): fecha día/mes, 1,234.5 y 15 %.

34. PDF (lector y herramientas): ir a página, miniaturas, índice, última página, pantalla completa, doble toque, selección de texto, enlaces, búsqueda sin acentos, subrayado/tachado y lista de comentarios; Cancelar que limpia lo escrito, progreso, contraseña compartida con las herramientas, rangos de páginas y «Mover a…» en Organizar, «a imágenes» con anotaciones, varias firmas por copia, texto añadido arrastrable, resaltados sin guardar que sobreviven a que Android cierre la app. Test `PageRangeTest`. Probado en el S21 en vertical y horizontal (PDF de 300 páginas creado para la prueba: páginas 298-300 movidas al principio, firma en las páginas 11 y 12, texto colocado y guardado en su sitio, resaltado recuperado tras matar el proceso). Lápiz: trazo guardado como anotación Ink, releído y borrado con un toque (test `penStrokes`). Se encontró y corrigió durante la prueba: el chip de herramienta elegido era invisible sobre la barra; Intro en el campo de páginas cerraba la pantalla (con teclado físico) y la carpeta de imágenes aparecía en Recientes con icono «?».

35. Editor de textos: el motor edita cada párrafo en su sitio (cada trozo conserva su formato, notas, comentarios, campos y enlaces se quedan donde estaban; superíndice, enlaces, saltos de página e imágenes nuevas). Encontrado y corregido durante las pruebas: leer el superíndice con POI añadía un `<w:vertAlign/>` vacío (XML no válido) a cada trozo del documento; el teclado de Samsung reescribía la palabra en curso al deshacer; un deshacer «fantasma» por las marcas del cursor; el enlace se extendía sobre lo escrito después; borrar una imagen y escribir detrás de otra perdía la segunda (alineación por LCS). Tests: `WordFidelityTest` (5, JVM), `EnginePocTest` (10, S21), `TextEditorTest` (5, S21). En el S21: barra según el campo, deshacer global hasta «Guardado», superíndice, enlace y salto guardados y comprobados en el XML, zoom con dos dedos.

36. Editor de textos (2): listas numeradas con niveles, sangría, interlineado, fuente, estilos del documento con su tamaño real, márgenes, tablas (insertar; filas y columnas donde está el cursor; borrar tabla), índices visibles, dictado y atajos. Encontrado y corregido durante las pruebas: una cadena inglesa con apóstrofo rompía la compilación de recursos (el filtro de salida lo ocultaba); `View.post` no se ejecutaba en vistas sin ventana (tests) y la detección de Retroceso se disparaba con los cambios del propio editor. Tests: `WordFidelityTest` (7, JVM), `TextEditorTest` (8, S21). En el S21: numeración guardada y releída del archivo, menú de estilos, columna y fila añadidas y guardadas (3 × 4 con su cuadrícula), tabla nueva con el cursor en su primera celda, tabla borrada y editor reconstruido tras guardar.

37. Presentaciones: dibujo fiel (colores del tema, fondos, diseño del patrón, formas con contorno y rotación, tablas, recortes, texto heredado) y edición (horizontal con miniaturas al lado, mover y redimensionar, zoom, texto sobre la diapositiva con formato, notas, miniaturas con menú y arrastre, ocultar), temas y 16:9, presentador (pantalla completa, mandos, notas y tiempo, pantalla externa). Tests: `SlidesFidelityTest` (2, JVM). En el S21 con una presentación de prueba construida a mano (tema, banda en el patrón, degradado, estrella, flecha, forma girada, elipse, línea, tabla y gráfico). Encontrado y corregido durante las pruebas: la pulsación larga en una miniatura la abría en vez de mostrar el menú (orden de los gestos) y el texto sobre una diapositiva pequeña (horizontal con teclado) era ilegible.

38. Escáner y OCR: foto compartida a Matita → diálogo (Escanear / Imágenes a PDF / Texto de una foto); escanear con borrador pendiente (continuar sin perder la foto compartida); lupa al mover una esquina; filtro; reordenar con flechas; tocar una página para recortarla de nuevo (conserva recorte y filtro); nombre del PDF; guardar con texto reconocido. OCR: idioma, texto corregible, compartir, teclado en horizontal; «Hacer una foto» y «Permitir la cámara» con el permiso denegado para siempre → «Abrir los ajustes» (comprobado que abre los ajustes de Matita). Encontrado y corregido durante las pruebas: con páginas hechas y la cámara denegada no había forma de terminar; continuar un borrador descartaba la foto compartida; la lupa no centraba la esquina en los bordes; en horizontal con teclado el texto del OCR quedaba oculto. No probado: cámara en vivo (flash, ráfaga, recuadro en horizontal), porque el permiso de cámara del móvil de pruebas sigue denegado a propósito.

39. PDF, pulido: modo noche y vuelta a normal; Atrás en Resaltar sin cambios vuelve a leer (no cierra el documento); la explicación de Resaltar completa la primera vez y en una línea la segunda; en Organizar, página girada dentro de su recuadro; «Un archivo por página» → «Abrir la carpeta» abre la carpeta con las páginas; «Imágenes a PDF» → «Cambiar nombre» (texto seleccionado al abrir, Intro guarda) → «Carta escaneada.pdf». Encontrado y corregido durante las pruebas: el diálogo de nombre no seleccionaba el texto, así que lo escrito se añadía delante del nombre automático.

40. Editor de textos con un documento de 1.500 párrafos con negrita y cursiva roja (generado para la prueba): se abre, escribir 10 palabras pasa de 114 s (1,6 s por fotograma) a ~18 s con las pausas (31 ms por fotograma en depuración; 9 ms en un documento corto), perfilado con simpleperf; el borde entre trozos no se ve; Retroceso al inicio de un trozo une los párrafos y un «Deshacer» lo devuelve; buscar «rrafo 1200.» lo encuentra y lleva a él. «Justificar» en pantalla. «Guardar como PDF» → «Abrir» abre el PDF; comprobado con pypdf que el párrafo centrado sale centrado y la página es Carta como el documento. Encontrado y corregido durante las pruebas: el documento largo no se abría (límite de POI); cambiar solo la alineación no creaba paso de deshacer y el autoguardado había dejado `prueba.docx` justificado (restaurado desde `testdata/fixtures`). Tests: `TextEditorTest` (11), `WordFidelityTest` (8).

41. Presentaciones grandes: archivo de 150 diapositivas con una foto cada una (36,6 MB, generado con `BigDeckGenerator`, que solo corre con `MATITA_BIGDECK`): abrir, recorrer las miniaturas varias veces (memoria y fotogramas con `dumpsys`), perfilado con simpleperf (leer cada diapositiva del XML era lo más caro), presentar 20 diapositivas, guardar como PDF. Presentación en vertical y horizontal: ya no se ve el editor por la zona de la cámara. Selección en dp con dos tonos. Árbol de accesibilidad (uiautomator): cada elemento de la diapositiva aparece con su texto y las miniaturas como «Diapositiva 1 de 2».

42. TalkBack en el editor de textos (con permiso del dueño del móvil, y apagado después dejando sus otros servicios de accesibilidad): doble toque abre el documento; el foco por toque separa encabezado, texto, cada celda, «Añadir fila», pie y la barra superior. No se pudo hacer el recorrido con deslizamientos: TalkBack no reconoce los gestos inyectados por adb y algunos toques simulados activaron botones (se añadió una fila y se guardó; `prueba.docx` restaurado desde `testdata/fixtures`). Queda para una persona con el móvil en la mano.

43. Versión 0.2.0 de producción (firmada, R8): instalada encima de la 0.1.0 en el S21 (misma firma «CN=Matita», los datos se conservan). Crear documento, guardar, «Guardar como PDF» → «Abrir»; resaltar y guardar el PDF; hoja con fórmula (=2*21 → 42); presentación nueva con tema; foto compartida → «Texto de una foto». Encontrado y corregido: `withExtension` cortaba el nombre en la hora («Documento 28 dic 2026 04.06 (anotado)» se guardaba como «Documento 28 dic 2026 04.pdf», test `WithExtensionTest`); una imagen compartida con dirección sin nombre se tomaba por archivo no compatible (ahora usa el tipo que envía la otra app); si ninguna foto se puede abrir, el OCR lo dice en vez de «No se encontró texto». El OCR en producción se comprobó por estructura (librerías nativas, idiomas y métodos JNI presentes tras R8); el reconocimiento real se probó con la versión de depuración, mismo código.

44. Comparativa con WPS Office (2026-12-30) en el S21, mismos archivos en Descargas/Comparativa. Documento largo de 1.500 párrafos: WPS 5 ms por fotograma al escribir; Matita 0.2.0 de producción 15 ms. Encontrado y corregido: guardar un documento abierto desde fuera de Mis documentos (Descargas, otra app) fallaba siempre con «Algo ha fallado con este archivo» porque el archivo temporal tenía un prefijo de una letra (`File.createTempFile` exige 3); también afectaba a abrir algunos PDF externos. Test `DocumentIOTest.savingADocumentOutsideTheLibraryWorks`.

45. PDF, herramientas nuevas: en el S21 rectángulo, flecha, ✓, fecha y sello «APROBADO» con fecha sobre contrato.pdf → Guardar → la copia anotada los muestra igual (releídos del archivo). Marca de agua «CONFIDENCIAL» en las 12 páginas de libro.pdf. Pasar página con el volumen (1 → 3 → 2) y desactivarlo. Tests `PdfToolsTest.shapesMarksAndStamps` (crea las 10 clases de marca, comprueba su apariencia propia, las relee y las borra) y `watermarkOnEveryPage`.
46. Textos, aspecto fiel y herramientas: prueba.docx en el S21 muestra «Informe de prueba» en el azul del estilo Título 1 (0x365F91), espacio entre párrafos como en Word y viñetas alineadas con la línea. «Vista de página» enseña la página con encabezado y pie, igual que el PDF, con «Imprimir». Tests `WordFidelityTest.styleColourAndSpacing` (color y espaciado leídos del estilo y de los valores por defecto), `TextEditorTest.styleColourIsShownNotWritten` (el color del estilo se ve pero no se escribe como color del texto) y `copyFormatPaintsTheNextSelection`.
47. Hojas, herramientas de datos: en el S21 sobre una copia de prueba.xlsx — «Resaltar» D2:D4 mayor que 5,5 (la vista previa marca 1 de 3 antes de aplicar) y barras de datos, visibles en la cuadrícula; «Valores permitidos» con la lista sembrada de la columna (Lápiz, Cuaderno, Regla): al elegir la celda aparecen como botones, y «Goma» se rechaza diciendo qué se permite; «Quitar duplicados» A2:A6 (adivina que no hay títulos) quita 1 fila; gráfico de barras insertado en el archivo, releído tras el guardado automático («1 gráfico»); proteger con contraseña bloquea la edición con aviso, desproteger rechaza la contraseña errónea y acepta la buena. Tests JVM `SheetSessionTest` (14): reglas guardadas y mostradas tras reabrir (incluidas escala de color y barras), duplicados y texto, quitar duplicados con fórmulas, validación de lista y de número, protección con y sin contraseña, gráficos releídos con los valores actuales de las celdas.
48. Presentaciones: en el S21 sobre una copia de prueba.pptx — «Transición» con la vista previa en bucle (de la diapositiva anterior a esta), «Empujar» aplicada y vista a mitad en la presentación; tabla insertada eligiendo el tamaño en la cuadrícula, con el estilo de Office (cabecera en el color de acento y bandas), rellenada en el editor de celdas («Siguiente» del teclado pasa de celda, «Listo» en la última, atrás conserva lo escrito); tirador de giro sobre el título (gira ~60°, el marco gira con él) y deshacer; «Leer en lista» con las notas. Tests en Android `SlidesToolsTest` (4): transiciones escritas y releídas (sin duplicarse), tabla insertada, editada, ampliada, reducida y reescrita entera, giro de formas y de un marcador sin posición propia, y gráficos y barras de Hojas en Android (sin java.awt).

## Lo que NO se ha probado todavía (pendiente, dicho claramente)

- **Escáner con la cámara sobre papel real** (compila y la pantalla de permisos funciona, pero la detección de bordes y la captura automática no se han validado con documentos físicos).
- Dictado por voz y lectura en voz alta (dependen de los servicios del teléfono).
- TalkBack activado recorriendo toda la app (las etiquetas de accesibilidad están puestas, no se ha hecho la prueba completa).
- Archivos grandes (cientos de páginas, hojas de >100 000 filas), consumo de batería y memoria medidos.
- Otras versiones de Android (solo Android 15) y móviles de gama baja.
- Tablets.
- **Pruebas de usabilidad con personas de distintas edades**: imprescindibles para validar los umbrales de edad y el modo sencillo; requieren participantes reales.
