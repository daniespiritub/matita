# 10 · Auditoría de calidad (2026-12-15)

Objetivo: que quien abra Matita piense «esto es lo que estaba buscando». Revisión de **toda** la app con dos métodos:
- lectura del código, completa, por áreas (textos, hojas, presentaciones, PDF, resto de la app);
- uso real en el S21, pantalla por pantalla, en vertical y en horizontal.

Comparación con Google Docs/Sheets/Slides, Word/Excel/PowerPoint móvil, Adobe Acrobat, Drive, Xodo, WPS, Samsung Notes, Adobe Scan y Lens.

**Gravedad**
- **B**: bloqueante (se pierden datos o la app se cierra).
- **A**: alta (falta algo que todo el mundo espera, o es claramente torpe).
- **M**: media.
- **D**: detalle que marca la diferencia.

**Estado:** ✅ hecho y probado · ⏳ en curso · vacío = pendiente.

**Orden de trabajo**
1. Todas las B, empezando por la pérdida de datos.
2. Las A que más se notan: deshacer en todas partes, zoom, horizontal, búsqueda, orden y selección.
3. M y D, área por área.

---

## 0 · Toda la app (lo más grave)

| | Grav. | Problema |
|---|---|---|
| ✅ | B | Los documentos se borraban al desinstalar o cambiar de móvil, sin aviso ni copia. Ahora: **copia de seguridad** en un ZIP que guardas donde quieras y **restaurar** sin duplicar (Ajustes); aviso en Mis documentos si nunca has hecho copia; Android pregunta si conservar los datos al desinstalar; al pasar a un móvil nuevo por cable o Wi-Fi (Smart Switch, «copiar apps y datos») los documentos viajan, nunca a la nube. Probado en el S21: copia de 11 documentos, restaurar devuelve solo el que faltaba. |
| ✅ | B | Documentos protegidos sin acceso en Sencillo y Equilibrado. Ahora hay un botón «Protegidos» en Mis documentos, en todos los modos. |
| ✅ | B | Recientes y favoritos se perdían al tocar algo en la zona protegida. Cada zona tiene ya su propia lista (test). |
| ✅ | A | Con guardado automático, «No guardar» engañaba. Ahora al abrir se guarda una copia del original: «No guardar» lo devuelve a como estaba al abrirlo (o al último «Guardar»), el aviso lo explica y el menú ofrece «Deshacer todos los cambios». Probado en el S21 comprobando el archivo. Antes: el original ya se sobrescribió cada 15 s. Comprobado en el S21. Hace falta una copia del original al abrir y la opción «Volver a como estaba». |
| ✅ | A | Sin bloqueo de pantalla, proteger no hacía nada. Ahora explica que hace falta un PIN/patrón/huella y abre los ajustes del teléfono; quien ya tenía documentos protegidos nunca se queda fuera. |
| ✅ | A | Renombrar con un punto («Carta a la Sra. López») quita la extensión del archivo. |
| ✅ | A | Papelera de documentos protegidos invisible. Ahora tiene su propia papelera. |
| ✅ | A | ✅ Ordenar (fecha, nombre, tamaño, tipo; se recuerda) y selección múltiple (compartir, mover, eliminar con deshacer). Pendiente: cuadrícula con miniaturas. Antes: no se podía ordenar, no hay selección múltiple ni cuadrícula con miniaturas. En horizontal la cabecera ocupa media pantalla. |
| ✅ | A | Compartir texto hacia Matita crea un documento nuevo; «Abrir con» acepta ODF, RTF, xlsm, ppt y archivos sin tipo. Antes: compartir texto no hacía nada; faltan tipos en «Abrir con» (octet-stream, ODF, RTF, xlsm, ppt). |
| ✅ | A | Los recientes abiertos desde WhatsApp o Gmail dejaban de abrirse al reiniciar. Ahora se guarda una copia en Mis documentos › Recibidos (sin duplicar) y se avisa. | |
| ✅ | A | Al volver atrás se perdían búsqueda, filtro y posición. Cada pantalla conserva su estado mientras está en la pila. | |
| ✅ | A | El diálogo de actualización saltaba encima de cualquier pantalla. Ahora espera a Inicio o Ajustes. | |
| ✅ | A | Actualizador en Android 9–12: si Android no da la firma del APK descargado se lee por la vía antigua; si sigue sin darla decide el instalador del sistema (rechaza firmas distintas). | |
| ✅ | M | Iconos de la barra de estado invisibles con tema forzado; destello al arrancar. Ahora siguen el tema de la app y el fondo de la ventana también. | |
| ✅ | M | Tope ×2 y, al 100 %, se respeta el escalado no lineal de Android 14. Antes: tamaño de letra sin tope (×4,5 posible), se pierde el escalado de Android 14. |
| ✅ | M | El snackbar quedaba bajo la barra de navegación. |
| ✅ | M | Operaciones de la biblioteca sin captura de errores (duplicar, carpeta, papelera). |
| ✅ | M | Renombrar o mover carpetas rompía recientes; renombrar sin cambios creaba «(2)». Test. Antes: renombrar sin cambios crea «(2)». |
| ✅ | M | La edad se puede escribir y los botones −/+ repiten al mantener; atrás y tamaño de letra en la bienvenida. Antes: la edad en el onboarding empieza en 30 (42 toques para 72); el onboarding no tiene atrás ni tamaño de letra. |
| ✅ | M | Inicio en horizontal: herramientas a la izquierda y documentos a la derecha; columnas según el ancho; «Herramientas fijadas»; icono propio para «Extraer imágenes». Antes: herramientas enterradas bajo recientes en horizontal; «Fijadas» y «Favoritos» se confunden; mismo candado en Proteger y Quitar contraseña; icono de recortar en «Extraer imágenes»; 4 columnas fijas. |
| ✅ | M | La zona protegida pide desbloquear al volver tras 30 s y se oculta en multitarea y capturas (FLAG_SECURE). Antes: zona protegida abierta al volver a la app; sin FLAG_SECURE en multitarea. |
| ✅ | M | Buscador en modo sencillo; Ajustes con borrar recientes, espacio ocupado, copia e «Informar de un problema». Antes: sencillo sin buscador; Ajustes sin borrar recientes, espacio ocupado, copia ni «Informar de un problema». |
| ✅ | M | Ko-fi solo en la versión de GitHub; licencias mostradas como lista legible. Antes: en Play, el enlace a Ko-fi puede chocar con la política de pagos; las licencias son markdown en bruto. |
| ✅ | D | Con un filtro o una búsqueda sin resultados, Mis documentos decía «Todavía no hay documentos». Ahora: «No hay documentos de este tipo», «No se encontró nada» o «Esta carpeta está vacía». |
| ✅ | D | Plurales, nombre por defecto según idioma, texto del perfil correcto en Ajustes, accesibilidad de «fijada», recientes de archivos borrados se limpian. Antes: sin plurales («1 archivos»); «documento» fijo en español; «Puedes cambiarlo en Ajustes» dicho dentro de Ajustes; accesibilidad del 📌; vista previa del tamaño de letra. |

## 1 · Editor de textos

| | Grav. | Problema |
|---|---|---|
| ✅ | B | Buscar robaba el foco y lo escrito acababa en el documento. Ahora el resultado solo se marca y el teclado sigue en el buscador; al cerrar, el cursor queda en el resultado. Probado en el S21. |
| ✅ | B | Negrita/cursiva sobre una selección mixta invertía cada trozo. Ahora, como Word: si falta en alguna parte, se aplica a toda. Test `TextEditorTest`. |
| ✅ | B | Lo escrito mientras se guardaba se daba por guardado. Ahora sigue marcado como pendiente. Test `TextEditorTest`. |
| ✅ | B | Al borrar una imagen se eliminaba otra del mismo párrafo. Ahora cada imagen se identifica por su contenido y el texto vuelve a su sitio entre imágenes. Test `EnginePocTest.deletesTheRightPicture`. |
| ✅ | B | PDF con imágenes: tamaño en píxeles y bucle infinito de páginas. Ahora en puntos, ajustadas al ancho y nunca más altas que la página; «Convertir a PDF» también incluye las imágenes. Comprobado el PDF generado en el S21. |
| ✅ | B | Exportar/imprimir/enviar PDF podía cerrar la app y no mostraba progreso. Ahora lee el documento en el hilo principal, muestra «Preparando el PDF…» y avisa si no hay memoria en vez de cerrarse. |
| ✅ | B | En horizontal con el teclado, el documento desaparecía (doble hueco del teclado). Corregido, y al abrirse el teclado el documento se desplaza hasta la línea del cursor. Probado en el S21. |
| ✅ | A | Formato, deshacer, dictado e imagen actuaban sobre el cuerpo aunque el cursor estuviera en una tabla, el encabezado o el pie. Ahora siguen al campo con el cursor: en encabezado, pie y celdas la barra lo dice («texto simple») y solo ofrece lo que vale allí; deshacer y dictado actúan donde estás. Probado en el S21. |
| ✅ | A | Al editar una letra, todo el párrafo heredaba el formato de la primera palabra. El motor ya no reconstruye el párrafo: edita en su sitio, cada trozo conserva sus propiedades (también las que el editor no muestra) y lo nuevo toma el formato del carácter anterior, como en Word. Tests `WordFidelityTest` (5). |
| ✅ | A | Notas al pie, comentarios, campos y marcadores se quedan donde estaban al editar el párrafo; los enlaces se conservan, se ven y se pueden crear, cambiar o quitar. Tests `WordFidelityTest`; en el S21, enlace creado y guardado como hipervínculo real. |
| ✅ | A | Listas numeradas: se leen del archivo (1., a), i., A.…), se ven con su número y nivel, se crean y se guardan como numeración real de Word; cada lista nueva empieza en 1. Intro en un elemento vacío termina la lista; Retroceso al principio quita el número. Tests `WordFidelityTest.numberedListsLevelsIndentSpacingMargins`, `TextEditorTest.numberedListsBehaveLikeWord`. |
| ✅ | A | Herramientas: superíndice y subíndice, enlace, salto de página, «Guardar una copia», insertar tabla (filas × columnas), lista numerada, sangría (niveles de lista), interlineado (1 / 1,15 / 1,5 / 2), fuente (las de Word, vistas con la familia más parecida) y márgenes (predefinidos o por lado en cm). Probado en el S21. |
| ✅ | A | «Cambiar nombre» y «Guardar una copia» en el menú del editor. |
| ✅ | A | El tamaño mostrado es el real (el del texto o el de su estilo) y el texto se ve a ese tamaño; el menú de estilos muestra los estilos del documento, cada uno con su aspecto y con el nombre de Word en el idioma de la persona. |
| ✅ | A | Insertar imagen reconstruía todo el editor. Ahora la imagen entra en el texto como párrafo propio, sin reconstruir: lo escrito y el historial se conservan y se puede deshacer. Test `TextEditorTest.pictureInsertedInPlace`. |
| ✅ | A | Rendimiento con documentos largos. Medido en el S21 con un documento de 1.500 párrafos (~420.000 caracteres): antes ni se abría (el control de «zip bomb» de POI rechazaba el archivo, muy repetitivo) y, ya abierto, cada letra tardaba 1,6 s por fotograma (Android vuelve a maquetar cada estilo que queda detrás del cursor). Ahora: el límite de POI es de 500:1 con techo de 1 GB por parte (test `WordFidelityTest.repetitiveLongDocumentOpens`); los textos largos se muestran en trozos de ~24 párrafos que se ven como un solo texto (Retroceso/Supr en el borde los unen y un solo «Deshacer» lo devuelve; buscar y exportar los recorren todos; test `TextEditorTest.longTextInPiecesBehavesAsOne`); y cada paso del historial copia solo su trozo, no el documento entero. Resultado en la versión de depuración: 31 ms por fotograma (9 ms en un documento corto). Limitación: no se puede seleccionar de una vez texto de dos trozos distintos. |
| ✅ | A | Acceso a vistas fuera del hilo principal (al insertar imagen se leía el texto en segundo plano). Ya no: en segundo plano solo se prepara la imagen. |
| ✅ | M | Deshacer es global (lo último que cambiaste, esté donde esté); al deshacer hasta lo guardado vuelve a «Guardado»; el cursor va donde estaba el cambio. Se corrigió además que la tecla de Samsung reescribía la palabra en curso al deshacer. Test `TextEditorTest.undoBackToSavedIsSaved`; probado en el S21. |
| ✅ | M | Buscar/reemplazar: no vuelve a la primera coincidencia al reemplazar; una sola fila; contador; Intro = siguiente; busca también en tablas, encabezado y pie. |
| ✅ | M | Documento nuevo: el cursor empieza en el texto, no en el encabezado. |
| ✅ | M | Tablas: con el cursor en una celda, filas encima/debajo, columnas a izquierda/derecha y borrar fila, columna o tabla (cada celda conserva su formato); las tablas anchas se desplazan de lado. Las tablas con celdas combinadas admiten filas, y lo explica si se intenta cambiar columnas. Tests `WordFidelityTest.tableRowsColumnsAnywhereInsertAndDelete`, `TextEditorTest.tableRowsAndColumnsWhereTheCursorIs`; probado en el S21. |
| ✅ | M | Editar encabezado o celda ya no borra imágenes (logotipos): se edita el texto en su sitio. Test `WordFidelityTest.headerEditKeepsItsLogo`. |
| ✅ | M | Compartir un .doc sin editar lo envía tal cual. |
| ✅ | M | Zoom con dos dedos y recordado entre documentos; botón «100 %». Probado en el S21. |
| ✅ | M | Índices y controles de contenido se ven con su texto (solo lectura, sobre fondo gris y con su nombre) y se conservan intactos. |
| ⏳ | M | Accesibilidad: ✅ cada muestra de color dice su nombre; ✅ las celdas dicen fila y columna; ✅ pistas con contraste suficiente; ✅ con TalkBack activado en el S21 (17-12-2026): se abre un documento con doble toque y el foco va por partes con sentido: encabezado, el texto, cada celda de la tabla, «Añadir fila», pie y botones de arriba. Pendiente: el recorrido entero con gestos de una persona; los gestos de TalkBack no se pueden simular por adb (los toques simulados a veces activan en vez de enfocar). |
| ✅ | M | Cuando la barra tiene más botones a la derecha, un degradado y una flecha lo indican. |
| ✅ | D | ✅ Intro y Retroceso en títulos y listas como en Word; ✅ dictado con espacio y mayúscula al empezar frase (test); ✅ atajos de teclado físico (Ctrl+B/I/U/Z/Y/S/F); ✅ «Justificar» se ve justificado en pantalla (Android solo justifica un campo entero: se activa cuando los demás párrafos caben en una línea, como títulos; si no, se guarda justificado pero en pantalla queda a la izquierda); ✅ cambiar solo la alineación ya se puede deshacer y marca «sin guardar» (antes no, test `alignmentCanBeUndone`); ✅ PDF: párrafo a párrafo con su alineación (centrado y justificado), espacio entre párrafos, tamaño y márgenes de página del documento (Carta, A4…), encabezado en varias líneas, filas de tabla más altas que una página que continúan en la siguiente, números de las listas en «Convertir a PDF», y «Abrir» en el aviso tras guardarlo (test `pdfKeepsAlignmentAndPageSize`). |

## 2 · Hoja de cálculo

| | Grav. | Problema |
|---|---|---|
| ✅ | B | Tocar otra celda con una fórmula a medias la escribía en la celda equivocada. Ahora tocar una celda **añade su referencia en el cursor**, como en Excel (probado: `=B2*C2` tocando celdas). |
| ✅ | B | Cambiar o añadir hoja mientras se escribe ponía el texto en A1 de la otra hoja. |
| ✅ | B | Lo editado durante el guardado se marcaba como guardado; acceso al libro desde dos hilos. Ahora se serializa en memoria en el mismo hilo y solo se marca guardado si no hubo cambios. |
| ✅ | B | Recuperar un CSV fallaba siempre. |
| ✅ | B | Renombrar una hoja con un nombre repetido cerraba la app. Ahora avisa bajo el campo (también si pasa de 31 caracteres o tiene símbolos no válidos). |
| ✅ | B | Lo tecleado sin confirmar se perdía al salir. Ahora pregunta, y se conserva al pasar a segundo plano. |
| ✅ | B | Función sobre un rango se escribía dentro del rango (circular). Ahora va debajo, como Autosuma, con el cursor dentro de los paréntesis. |
| ✅ | A | Tocar la celda seleccionada no permitía escribir. Ahora el segundo toque abre la edición. |
| ✅ | B | Ordenar corrompía fórmulas, fechas y códigos. Ahora cada celda conserva su valor y tipo, las fórmulas se mueven con su fila (como en Excel), los números van antes que el texto, se respetan acentos y las vacías quedan al final. Tests `SheetSessionTest`. |
| ✅ | B | Editar una fecha la convertía en texto y no se reconocían fechas, % ni moneda. Ahora se reconocen fechas (en el orden del idioma), horas, porcentajes y moneda; al editar se muestra un texto que vuelve exactamente al mismo valor; «'» delante fuerza texto, como en Excel. Probado en el S21. |
| ✅ | B | «1.234» en español de España se guardaba como 1,234. Ahora los números siguen el idioma del teléfono (España/Italia: 1.234,5; Latinoamérica y EE. UU.: 1,234.5) y se aceptan decimales con punto del teclado numérico. Tests `CellInputTest`. |
| ✅ | B | CSV: se perdían ceros a la izquierda y cifras de números largos, se cambiaba el separador «;» y fallaban los acentos de Excel en Windows. Ahora se detectan codificación y separador, se conservan al guardar (con BOM para Excel), los códigos y números largos quedan como texto y un campo con «=» no se ejecuta. Tests `SheetSessionTest`. |
| ✅ | A | Deshacer y Rehacer (celda a celda o del libro entero, con límite de memoria); eliminar filas se puede deshacer. Probado en el S21. |
| ✅ | A | Mantener pulsada una celda abre su menú: cortar, copiar, pegar (las fórmulas mueven sus referencias, como en Excel; el texto de otras apps se reparte en filas y columnas), borrar contenido, rellenar hacia abajo, insertar/eliminar filas y columnas. Probado: `=B2*C2` pegada en F2 da `=D2*E2`. |
| ✅ | A | Mantener pulsado y arrastrar selecciona un rango; tocar una cabecera selecciona la fila o columna. Probado en el S21. |
| ✅ | A | Insertar y eliminar columnas, ancho de columna e inmovilizar la primera fila (se guarda en el archivo). Tests. |
| ✅ | A | Fórmulas en el idioma del teléfono: SUMA/SOMMA, «;» y decimales con coma donde corresponde; el inglés también vale. Tests `FormulaLocaleTest`. |
| ✅ | A | Sugerencias de funciones al escribir y ayuda de argumentos en el idioma («SUMA(número1; [número2]; …)»). Probado en el S21. |
| ✅ | A | Funciones que el motor no calcula muestran el valor guardado en el archivo en vez de «#ERROR». |
| ✅ | A | La celda activa siempre queda a la vista (Intro, Buscar, Ir a celda, deshacer). |
| ✅ | A | Zoom con dos dedos (50–250 %). Probado en el S21. |
| ✅ | A | Se ven color de texto, relleno, bordes, celdas combinadas y texto ajustado del archivo. |
| ✅ | A | El texto largo se extiende sobre las celdas vacías de al lado y un número que no cabe muestra «###», como en Excel. |
| ✅ | A | Rendimiento: solo se recalcula lo que depende de la celda cambiada; las sugerencias ya no recorren 2000 filas en cada tecla. |
| ✅ | A | PDF/imprimir con anchos del archivo, horizontal si hace falta, cabecera repetida y paginado; Buscar e Ir a celda; gráficos sin ceros inventados ni columnas de texto ni filas sin nombre; TalkBack lee «B2, 15». |
| ✅ | M | Relleno con su título y «Sin relleno»; el color aplicado se ve bajo la selección; ordenar avisa por qué columna; moneda del país del teléfono; en horizontal con teclado se ocultan las barras; la pestaña muestra que tiene opciones. Antes: relleno ilegible y mal titulado; el color recién aplicado no se ve; ordenar y filtrar poco claros; moneda siempre €; en horizontal con teclado no queda rejilla; pestañas con opciones ocultas. |
| ✅ | D | Suma/Promedio/Recuento de la selección, Autosuma (Σ), rellenar hacia abajo, botones que se marcan según la celda, ✓ y ✗ solo al escribir, decimales según el idioma. Pendiente: series automáticas (1, 2, 3…). Antes: barra de suma/promedio de la selección, Autosuma, rellenar series, botones que no se marcan, ✓ y ✗ siempre activos, decimales con punto. |

## 3 · Presentaciones

| | Grav. | Problema |
|---|---|---|
| ✅ | B | La caché de imágenes mezclaba fotos de distintas diapositivas y documentos. Ahora se identifican por su contenido y su tamaño, con límite de memoria (las miniaturas ya no se ven borrosas al ampliar). |
| ✅ | B | Se guardaba en segundo plano mientras se editaba. Ahora todo acceso al documento es en el hilo principal y se escribe una copia en memoria; exportar a PDF muestra el progreso por diapositiva y no se cierra sin memoria. |
| ✅ | B | Sin deshacer. Ahora Deshacer y Rehacer (hasta 30 pasos, con límite de memoria); deshacer hasta lo guardado vuelve a «Guardado»; el aviso falso se ha corregido. Probado en el S21 en vertical y horizontal. |
| ✅ | B | Mover una forma dentro de un grupo la hacía saltar. Ahora se convierte a las coordenadas del grupo. Test `EnginePocTest.moveShapeInsideGroup`. |
| ✅ | B | «Aplicar» sin cambios reescribía el texto y perdía formato. Ahora, si no cambias nada, no se toca. |
| ✅ | A | Guardar como PDF o imprimir: progreso por diapositiva y, sin memoria, un aviso en vez de cerrarse (corregido con el punto B de guardado). |
| ✅ | A | Se dibujan los colores del tema (con sus aclarados y oscurecidos), los fondos lisos, degradados y con imagen, y el diseño del patrón y del diseño de diapositiva (bandas, logotipos, líneas). Probado en el S21 con una presentación con tema. |
| ✅ | A | Las tablas se ven con su texto y su cuadrícula; gráficos y SmartArt se ven como un recuadro con su nombre (se conservan intactos en el archivo). |
| ✅ | A | Texto con ajuste de línea, tamaño, negrita, cursiva, color, alineación, nivel y viñeta de cada párrafo tal como los hereda del patrón; márgenes internos, posición vertical y «reducir al desbordar». |
| ✅ | A | Formas con contorno, rotación y volteo, las geometrías habituales (elipse, triángulos, rombo, flechas, polígonos, estrella, galón, más, líneas y conectores) y las imágenes con su recorte. |
| ✅ | A | Los tiradores de las esquinas cambian el tamaño (las imágenes mantienen su proporción). Probado en el S21. |
| ✅ | A | El texto se escribe sobre la propia diapositiva, con su tamaño, color y alineación, y una barra de formato (tamaño, negrita, cursiva, color, alineación). Un toque sobre el texto seleccionado lo edita. Probado en el S21. |
| ✅ | A | Zoom con dos dedos en la diapositiva y botón «Ajustar». |
| ✅ | A | En horizontal las miniaturas pasan a un lado y la diapositiva ocupa el resto. Probado en el S21. |
| ✅ | A | Miniaturas: mantener pulsado y arrastrar las reordena; mantener pulsado sin mover abre su menú (duplicar, ocultar, mover, borrar). Probado en el S21. |
| ✅ | A | Notas del orador editables (y se ven al presentar). Test `SlidesFidelityTest.notesHiddenAndDuplicate`. |
| ✅ | A | Fotos derechas según la cámara (EXIF), como máximo 1920 px y en JPEG (PNG solo si tienen transparencia). |
| ✅ | A | Presentaciones nuevas en 16:9 con temas de color (blanco, arena, cielo, menta, noche) que siguen formas, textos y fondos. Test `SlidesFidelityTest.newDeckThemeAndColours`. |
| ✅ | A | Presentar: pantalla completa real, salta las diapositivas ocultas, mandos y teclados (siguiente, anterior, pantalla negra con B), vista del presentador (notas, tiempo, siguiente diapositiva) y, con una pantalla externa conectada, las diapositivas van a ella y el móvil queda como vista del presentador. Probado en el S21 (la pantalla externa no se ha probado con un proyector real). |
| ✅ | B | **Nuevo:** añadir una forma o un cuadro de texto cerraba la app (la biblioteca usa `java.awt`, que Android no tiene). Ahora se escriben directamente. Test `EnginePocTest.addTextBoxAndShape`; probado en el S21. |
| ✅ | M | ✅ Arrastrar solo si empiezas sobre la forma; ✅ el cuadro de texto nuevo vacío desaparece; ✅ título «Fondo de la diapositiva»; ✅ duplicar conserva notas y visibilidad; ✅ barra sin ✕ (acciones de diapositiva en las miniaturas); ✅ un toque sobre lo seleccionado edita; ✅ diapositivas ocultas; ✅ presentaciones muy grandes: probado en el S21 con 150 diapositivas con fotos (36,6 MB): abre en ~7 s, ~95 MB de memoria Java al recorrer todas las miniaturas, sin cierres; las diapositivas ya leídas se guardan (48) y volver a ellas pasa de 27 a 13 ms por fotograma; presentar ya no lee todas las diapositivas para saber cuáles están ocultas; «Guardar como PDF» de las 150 en ~9 s (el PDF ocupa más que el original porque Android guarda las imágenes sin compresión JPEG). La presentación a pantalla completa cubre también la zona de la cámara (antes se veía el editor por arriba). |
| ✅ | D | ✅ Pantalla final al presentar; ✅ selección, tiradores, bordes de marcador y umbral de deslizamiento en dp (iguales en cualquier pantalla), selección en dos tonos y marcadores claros sobre fondos oscuros, el texto del marcador no se sale de su cuadro; ✅ accesibilidad: con TalkBack, Voice Access o accesos con interruptores cada elemento de la diapositiva es un elemento propio con su texto o tipo («Imagen», «Tabla»…), estado «Seleccionada» y acciones en lugar de arrastrar (mover a la izquierda/derecha/arriba/abajo, más grande, más pequeño, editar texto); las miniaturas dicen «Diapositiva 3 de 12, seleccionada»; el diálogo de cambios sin guardar pone los botones uno debajo de otro (letra grande). Comprobado en el S21 con el árbol de accesibilidad; el recorrido hablado con TalkBack sigue pendiente (ver editor de textos). |

## 4 · PDF

| | Grav. | Problema |
|---|---|---|
| ✅ | B | Memoria agotada con zoom o documentos largos. La caché se mide ahora en memoria real, cada página tiene un máximo de ~8 megapíxeles y, si falta memoria, se libera y se reintenta a menor tamaño en vez de cerrarse. |
| ✅ | B | Organizar cerraba la app con un PDF dañado. Ahora explica el problema en la pantalla. |
| ✅ | B | Quitar contraseña: bucle si era incorrecta. Ahora lo dice bajo el campo donde la escribiste. |
| ✅ | B | Unir con un PDF cifrado: bucle sin salida. Ahora pide la contraseña de ese archivo, por su nombre, y lo une. Test `mergeWithPasswords`. |
| ✅ | B | Comprimir podía agrandar el archivo y emborronar logotipos. Ahora los logotipos y dibujos se dejan intactos, y si no se gana espacio no se crea copia y se explica. Test `compressKeepsLogos`; probado en el S21. |
| ✅ | B | El guardado en la misma copia se decidía por el nombre y podía sobrescribir un archivo ajeno. Ahora la copia lleva una marca interna de Matita y solo se edita en el sitio si la tiene. Test `copyTags`. |
| ✅ | A | Cancelar no cancelaba. Ahora para entre páginas y borra lo que el trabajo ya había escrito (archivos y carpeta nueva; nunca el original); se ve «Página i de n» o «N imágenes encontradas…». |
| ✅ | A | Abrir un PDF grande era lento. Se lee una sola vez para geometría, marcas, enlaces e índice; el texto de cada página se carga solo cuando hace falta. |
| ✅ | A | Tras guardar se volvía a la página 1. La copia se abre en la misma página. |
| ✅ | A | Ir a página, barra de desplazamiento rápido, miniaturas, índice del documento y última página recordada por archivo. Probado en el S21. |
| ✅ | A | Un toque oculta las barras (lectura a pantalla completa); en horizontal la página ocupa todo el ancho. |
| ✅ | A | Doble toque amplía en ese punto; otro doble toque vuelve a la página entera. |
| ✅ | A | Mantener pulsado y arrastrar selecciona texto (copiar, resaltar, compartir). Los enlaces web piden confirmación y los internos llevan a su página. Probado en el S21. |
| ✅ | A | Búsqueda con ▲▼, contador, coincidencias marcadas e independiente de mayúsculas y acentos («cancion» encuentra «canción»). |
| ✅ | A | Texto añadido: tamaño y color a elegir; queda como borrador sobre la página, se arrastra a su sitio y se puede editar antes de escribirlo. En el PDF cae exactamente donde se vio. Probado en el S21. |
| ✅ | A | Firma y texto salen derechos en páginas giradas. |
| ✅ | A | Lápiz a mano alzada (anotación Ink real, visible y borrable en otros lectores; tinta azul, negra, roja o verde; tocar un trazo lo borra), subrayado, tachado, lista de comentarios y notas que se leen al tocarlas. Test `penStrokes`; probado en el S21. En horizontal la barra de herramientas ocupa menos (el chip elegido ahora se distingue). |
| ✅ | A | Formularios: cada campo con su etiqueta legible; listas, casillas y botones de opción. |
| ✅ | A | Herramientas: un PDF cifrado pide la contraseña (y la del visor ya no se vuelve a pedir); «Extraer imágenes» escribe cada imagen al disco según la encuentra y no crea carpetas vacías; «a imágenes» incluye resaltados y notas; Organizar acepta rangos («1-3, 7, 298-»), seleccionar todo/nada, y gira, elimina o **mueve a una posición** lo seleccionado de una vez; Firmar admite varias firmas (una por página) en la misma copia; «Proteger» aplica los permisos con contraseña de propietario. Test `PageRangeTest`; probado en el S21 con 300 páginas en vertical y horizontal. |
| ✅ | M | Firma: el trazo empieza donde cae el dedo, los puntos cuentan, líneas suavizadas, «Deshacer» y grosor según la pantalla; no se guardan firmas repetidas (máx. 6, «Recordar esta firma» opcional). Cerrar el documento ya no choca con una página dibujándose. Resaltar antes de cargar el texto espera al texto. Los resaltados sin guardar sobreviven a que Android cierre la app (se recuperan al reabrir el PDF; «No guardar» los borra). Leer en voz alta empieza en la página actual. Imprimir copia el archivo fuera del hilo principal. Probado en el S21. |
| ✅ | D | Pulido: el aviso de «sin texto» del visor dice dónde reconocerlo; comprimir sin ganancia no crea copia; dividir ofrece «Abrir la carpeta»; el resultado de una herramienta se puede renombrar (el diálogo de nombre abre con el texto seleccionado e Intro confirma); comentar o añadir texto mantiene la herramienta; Atrás dentro de una herramienta sin cambios sale de ella, no del documento; 8 dp entre páginas; las páginas ya no se quedan en blanco tras guardar; aspecto de página normal, noche o sepia y pantalla siempre encendida al leer; con TalkBack cada página se lee con su texto y las herramientas dicen si están activas; en Organizar la página girada cabe en su recuadro; la explicación de una herramienta completa la primera vez y en una línea después (toca para verla); al unir, el nombre es el del primer archivo «+ 2». Probado en el S21 (salvo unir, que necesita el selector de archivos, y TalkBack). |

## 5 · Escáner y OCR

| | Grav. | Problema |
|---|---|---|
| ✅ | B | Salir del escáner perdía todas las páginas sin aviso. Ahora pregunta (Guardar como PDF / Cancelar / Descartar) y, si la app se cierra a mitad, al volver ofrece continuar el escaneo. Probado en el S21. |
| ✅ | B | Varias páginas agotaban la memoria (~20 MB cada una). Ahora cada página se guarda como JPEG en un borrador y en memoria solo queda una miniatura. Probado: PDF de 2 páginas con texto reconocido. |
| ✅ | A | Permiso de cámara denegado para siempre: el texto lo explica y el botón abre los ajustes de Matita; al volver se comprueba otra vez. Con páginas ya hechas aparece «Terminar» para no quedarse atascado. Lo mismo en «Hacer una foto» del OCR. Probado en el S21 (con la cámara denegada). |
| ✅ | A | Luz (flash) en la cámara; nombre del PDF editable antes de guardar; flechas para cambiar el orden de las páginas; tocar una página la recorta de nuevo desde la foto original, con el recorte y el filtro que tenía (también tras cerrar la app). Probado en el S21: nombre, orden y recortar de nuevo (la luz no, porque la cámara sigue denegada en el móvil de pruebas). |
| ✅ | A | Interruptor «Varias páginas»: cada foto se recorta y se limpia sola y la cámara sigue abierta; al final se revisan en la lista (y se pueden recortar de nuevo). No probado con la cámara real en el S21 (permiso denegado a propósito). |
| ✅ | A | OCR: «Hacer una foto» con la cámara del móvil, «Compartir» el texto, texto corregible antes de copiar o guardar, y idioma (automático, español, italiano, inglés) que vuelve a leer las fotos. Con el teclado abierto el texto ocupa toda la pantalla y «Listo» lo cierra. Probado en el S21 en vertical y horizontal. |
| ✅ | M | ✅ Recuadro de la cámara con la proporción correcta en horizontal (no probado con cámara real); ✅ lupa ×2 al mover una esquina del recorte, con el borde del papel dibujado; ✅ progreso página a página al reconocer el texto del PDF escaneado; ✅ selector de fotos del sistema (varias a la vez) en vez del de archivos; ✅ las fotos compartidas a Matita preguntan: Escanear, Imágenes a PDF o Texto de una foto. Probado en el S21 (salvo la cámara). |
