# Luma Camera · Android

Aplicación nativa de cámara en **Java 17 / Camera2 / OpenGL ES 2.0**, lista para abrir como proyecto Gradle en Android Studio. Android **10 o posterior**. La interfaz está en español. La versión **1.6.0** añade HDR de tres tomas a resolución completa, prioridad de rostros y controles de procesamiento según las capacidades del lente. La versión **1.5.0** añade importación de tres fuentes, medios pasos y medición continua con protección de luces. La versión **1.4.1** añade PNG/JPG seleccionable en Ajustes, con una explicación para escoger. La versión **1.4.0** simplifica la experiencia de cámara, recetas y galería: mantiene el encabezado principal, reduce el texto permanente y da más espacio a las imágenes. Conserva el motor de color y las mejoras de captura de **1.3.0**, exposición e ISO por receta, lentes, retrato nativo y marcos.

## Abrir y ejecutar

1. En Android Studio, selecciona **Open** y abre esta carpeta (`CameraApp`).
2. Usa **JDK 17** como Gradle JDK. Instala Android SDK Platform **36**, Build Tools **35.0.0**, **NDK 27.2.12479018** y **CMake 3.22.1** desde SDK Manager si Studio lo solicita.
3. Espera la sincronización Gradle y ejecuta la configuración del módulo **app** en un teléfono Android. La primera sincronización requiere internet.
4. Concede el permiso de cámara. Las fotos se guardan en **Pictures/Luma**, visibles en la galería del teléfono. No se solicita acceso general al almacenamiento.

Desde una terminal con JDK y Android SDK configurados:

```bash
./gradlew assembleDebug testDebugUnitTest lintDebug
```

El APK se genera en `app/build/outputs/apk/debug/app-debug.apk`. El wrapper de Gradle está incluido. `local.properties` es específico de cada equipo y no forma parte del proyecto distribuible.

### Instalar o actualizar por USB

Activa la depuración USB, conecta el teléfono y autoriza el equipo en el aviso de Android. Con `adb` de Android SDK Platform Tools disponible en la terminal:

```bash
adb devices
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.luma.camera/.MainActivity
```

`install -r` actualiza la instalación existente y conserva las recetas y preferencias, siempre que el APK use la misma firma. Si hay varios dispositivos conectados, añade `-s NUMERO_DE_SERIE` después de `adb` en los comandos de instalación y apertura.

### Conectar e instalar por Wi-Fi

Con el equipo y el teléfono en la misma red, activa **Opciones de desarrollador → Depuración inalámbrica → Vincular dispositivo con código**. Usa Android SDK Platform Tools actualizado y ejecuta:

```bash
adb pair IP:PUERTO_DE_VINCULACION
```

Introduce el código en la terminal. Comprueba después `adb devices -l`; ADB puede descubrir y conectar automáticamente el equipo emparejado. Si no aparece, vuelve a la pantalla principal de Depuración inalámbrica y usa su dirección de conexión:

```bash
adb connect IP:PUERTO_DE_CONEXION
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

El puerto de conexión puede ser distinto del puerto del diálogo de vinculación. No se guardan códigos de emparejamiento en este proyecto. En este equipo se comprobó la conexión con Platform Tools **37.0.1**; el ADB del sistema **34.0.5** emparejaba, pero no descubría el teléfono. Consulta las [instrucciones oficiales de ADB inalámbrico](https://developer.android.com/tools/adb#connect-to-a-device-over-wi-fi).

## Funciones

- Vista previa de cámara con el color de la receta mediante una LUT 3D interpolada en GPU, cuadrícula, exposición y luz continua cuando el hardware la permite. El revelado usa la misma LUT y el mismo patrón de grano.
- Interfaz y vista previa adaptadas a las cuatro orientaciones: vertical, horizontal y sus posiciones inversas. En horizontal, los controles pasan a un panel lateral sin reiniciar la cámara ni cambiar el lente seleccionado.
- Orientación de captura calculada al pulsar el disparador, tanto para la cámara trasera como para la frontal.
- Selección de cámaras frontales, traseras, cámaras lógicas y sus rutas físicas anunciadas por Camera2. Las cámaras públicas se abren directamente, aunque también pertenezcan a una cámara lógica; solo los módulos sin acceso público usan rutas físicas. Estas rutas reintentan con un flujo lógico auxiliar si el fabricante rechaza la sesión aislada. El enfoque se elige entre los modos del módulo, incluidos los lentes de foco fijo, y se aplican controles físicos cuando el fabricante los expone. La etiqueta muestra la focal real en milímetros, sin inventar factores de zoom. La vista previa solo se marca lista después de recibir un resultado real de captura.
- Retrato mediante la extensión **Bokeh** del fabricante en Android 12 o posterior, disponible por cámara y con su mayor tamaño JPEG anunciado. El desenfoque se genera en el teléfono y después se aplica la receta.
- Captura JPEG al mayor tamaño que anuncia cada lente: lista estándar, tamaños de alta resolución y mapa de sensor de máxima resolución en Android 12+. Para evitar límites por combinación de streams, el disparo utiliza una sesión dedicada de JPEG; la vista previa se interrumpe brevemente y vuelve después. Tras una captura manual por una ruta física, se cierra y reabre el dispositivo de cámara para restablecer la vista previa; el disparador espera a que estén listos tanto la cámara como el guardado.
- JPEG original a calidad solicitada 100, sin redimensionado, con los metadatos del fabricante. La copia con receta se exporta como **PNG RGB sin pérdida o JPG calidad 97 / 4:4:4**, según Ajustes, conservando las dimensiones completas. No es una captura de pantalla de la vista previa.
- Revelado paralelo con hasta cuatro trabajadores. Decodificación completa una sola vez cuando cabe dentro del presupuesto de memoria; franjas mayores y acotadas para imágenes grandes. Nunca se reduce la resolución. Se mantiene el grano determinista; PNG usa compresión sin pérdida y JPG compresión con pérdida de calidad alta; escritura agrupada para reducir llamadas a zlib y al almacenamiento. Corrección física de las ocho orientaciones EXIF, incluidas las reflejadas. La receta y su URL quedan en un bloque de texto UTF-8 del PNG. El PNG no conserva todo el EXIF original; el JPG revelado conserva los principales valores de exposición y cámara y la orientación normalizada. Para conservar todos los metadatos del fabricante, guarda el JPEG original.
- Biblioteca sin conexión con seis perfiles iniciales (incluido color original), búsqueda, filtros y recetas personales persistentes. Las ilustraciones iniciales son originales, generadas con Canvas y etiquetadas como tales.
- Navegador integrado para **[Fuji X Weekly](https://fujixweekly.com/recipes/)**, **[FujiRecipes](https://fujirecipes.co/recipes)** y **[FujiStyle](https://www.fujistyleapp.com/fujifilm-recipes/)** con sus recetas, fotografías y créditos en la página original. Abre un artículo o ficha, pulsa **Importar**, revisa sus parámetros, guarda y selecciona **Aplicar y abrir cámara**. La importación es iniciada por el usuario; no hay rastreo masivo ni catálogo ajeno empaquetado.
- Imagen de referencia de la página importada, cuando su metadato Open Graph está disponible. Las imágenes de la fuente requieren conexión; los valores de recetas guardadas funcionan sin conexión.
- Ajustes manuales de simulación base, luces, sombras, color, temperatura, desplazamientos rojo/azul, grano y negros levantados. Al ajustar un perfil inicial se crea una copia personal.
- Si falla el revelado, se conserva y muestra el JPEG original. Si falla la publicación en la galería, el archivo permanece en caché y puede recuperarse desde Ajustes mientras el sistema no borre esa caché.
- Galería dentro de la app, con álbumes por receta y vista de todas las imágenes de Luma. Distingue originales JPEG, fotos con receta y copias con marco.
- Visor interno con zoom mediante pellizco, doble toque, desplazamiento, navegación entre fotos y opción de compartir.
- Ocho marcos originales de estilo vintage e instantánea, con ancho ajustable y texto y fecha opcionales en los diseños de instantánea. Cada exportación crea una copia en el formato elegido en Ajustes, ampliando el lienzo sin recortar ni reducir la resolución de la fotografía. PNG conserva los píxeles sin pérdida; JPG añade compresión de calidad alta.

### Interfaz en 1.4.0

- Encabezado de cámara conservado. Indicadores breves de ISO/velocidad y megapíxeles; al tocar la exposición se consultan los datos completos. Se retiraron LIVE y la explicación permanente del pie. Los avisos de guardado son transitorios; los errores y las advertencias siguen disponibles.
- Botones directos Foto/Retrato, selector de lentes de la cámara activa y accesos con iconos a galería, cuadrícula y cambio frontal/trasera. Los dos accesos frontales se distinguen por su resolución. La barra EV mantiene el rango y sus cinco posiciones. En vertical el pie ocupa 134 dp en lugar de 177 dp; en horizontal los controles conservan un panel lateral.
- Biblioteca con tarjetas en dos o tres columnas, búsqueda, filtros con selección visible y accesos a las tres fuentes. Detalles de receta en fichas y una acción principal para usarla; explicaciones y datos técnicos se consultan al tocar.
- Galería con cuadrícula de fotos más densa, visor con acciones compactas y datos de archivo tras el botón de información. La barra inferior del visor pasa de 156 a 76 dp en vertical. Los extremos del álbum desactivan la navegación correspondiente.
- Selector visual de los ocho marcos, desplazamiento al marco seleccionado, ancho, texto/fecha para instantáneas y una única acción de guardar copia. La foto original y las dimensiones de exportación se conservan.
- Iconos nativos dibujados con Canvas, etiquetas de accesibilidad, tooltips y respuesta al tocar. Ajustes e importación muestran la información extensa bajo demanda.

### Color y bordes en 1.3.0

- Las trece bases emuladas tienen perfiles propios. Classic Chrome contiene menos croma y cambia verdes/azules; Classic Negative combina mayor contraste y sombras frías con luces cálidas; Nostalgic Neg. abre los medios tonos y calienta las luces. Velvia, Astia, Reala Ace, Provia, las dos Pro Neg., Eterna y Bleach Bypass tienen respuestas distintas. Acros y Monochrome usan respuestas espectrales y curvas diferentes. Los controles de cada receta se suman a su base; las recetas personales guardadas se benefician del motor nuevo sin reimportarlas.
- LUT 3D de 33³ muestras, con más precisión cerca del negro y del blanco, interpolación trilineal con márgenes replicados entre las zonas de la textura para evitar mezclas con coordenadas de baja precisión, ajustes selectivos de matiz/croma, curvas continuas y compresión suave de colores fuera de gama. Se evita redondear la saturación a ocho bits antes de aplicar el tono. Natural no añade emulación de película; el procesamiento HDR, cuando está activo, se aplica antes.
- Grano fino correlacionado y atenuado en sombras profundas/luces, para reducir el ruido de un solo píxel sobre los contornos. El revelado continúa trabajando a resolución completa, sin un filtro de desenfoque espacial sobre la fotografía.
- En Foto se solicita `EDGE_MODE_OFF` si está anunciado, para reducir halos del realce de bordes del fabricante. En captura individual se solicitan reducción de ruido y corrección de aberración cromática `HIGH_QUALITY`, solo cuando están disponibles. HDR usa reducción de ruido `FAST` y corrección de píxeles calientes `HIGH_QUALITY`; las tomas adicionales aportan información para sombras. Se activa estabilización óptica cuando el lente la anuncia. Se comprueban las capacidades de la cámara lógica y del módulo físico. Si no están disponibles, se conserva el valor del fabricante. Las extensiones de Retrato siguen controlando su propio procesado.
- El visor de galería habilita la sugerencia de mipmaps para mejorar el dibujo de fotos reducidas en pantalla. Esto no cambia las dimensiones del archivo ni de las copias con marco.

Los controles de [realce y corrección de Camera2](https://developer.android.com/reference/android/hardware/camera2/CaptureRequest) dependen del fabricante; la [sugerencia de mipmaps](https://developer.android.com/reference/android/graphics/Bitmap#setHasMipMap(boolean)) puede ser ignorada por el renderizador. Estas medidas buscan reducir los artefactos descritos; la evaluación visual frente a las fotografías problemáticas del usuario sigue pendiente. No reconstruyen detalle perdido ni modifican fotografías anteriores.

## Importación (1.5.0)

El lector DOM incluido en `assets/recipe-page.js` toma el artículo WordPress, la ficha dinámica visible de FujiRecipes o el contenido principal de FujiStyle. Reconstruye etiquetas/valores de filas, tablas y listas sin confundir el título del sitio con el de la receta. Conserva fuente, imagen y texto; no consulta API privadas ni importa catálogos completos. Admite ISO, desplazamientos WB con número antes/después de R/B y por etiquetas Red/Blue, y luces/sombras decimales. Esos medios pasos se guardan como números y pueden editarse en incrementos de 0,5. No se asigna silenciosamente Classic Chrome si la simulación no se reconoce. Los parámetros no emulados quedan en el texto fuente.

La navegación interna se limita a HTTPS en los dominios exactos de las tres fuentes. Errores HTTP y de conexión permanecen visibles y deshabilitan importar. Una verificación humana se detecta y debe completarse por la persona en la web; no se importa la pantalla de verificación. Las webs pueden cambiar o restringir el acceso. Se conserva la revisión de la receta antes de guardarla.

## Formato de guardado (1.4.1)

**Ajustes → Formato de guardado** permite elegir PNG o JPG y muestra una explicación breve según la selección. PNG es el valor inicial y evita otra compresión con pérdida después de revelar; conviene para archivar o editar. JPG usa calidad 97 y color 4:4:4 para conservar la resolución de color en bordes; conviene para compartir y ahorrar espacio, con una pequeña pérdida de detalle por compresión. Ningún formato reduce las dimensiones. La elección persiste y se aplica a nuevas fotos con receta y copias con marco. Natural sin HDR guarda directamente el JPEG del fabricante; con HDR exporta el resultado procesado.

El códec JPG usa la API incremental de [libjpeg-turbo 3.1.3](https://github.com/libjpeg-turbo/libjpeg-turbo/releases/tag/3.1.3), con DCT entero y sin optimización Huffman ni modo progresivo que puedan requerir memoria proporcional a toda la imagen. Java envía lotes de 16 filas y el destino escribe bloques de 64 KiB. Comparte el revelado por regiones existente; no convierte un PNG intermedio ni crea un bitmap completo de salida. La fuente de libjpeg-turbo está fijada por SHA-256 en el repositorio y se compila para los cuatro ABI Android con NDK/CMake. La biblioteca nativa se alinea a páginas de 16 KiB.

La receta queda también en EXIF UserComment del JPG y puede recuperarse sin el índice local. Se normaliza la orientación porque los píxeles ya están girados y se copian los principales valores de cámara/exposición del original. El original conserva todos los metadatos del fabricante si se mantiene activado **Guardar original JPEG**. Un fallo de revelado o escritura conserva el original; no se cambia silenciosamente de resolución. Cambiar el ajuste no transforma archivos existentes.

This software is based in part on the work of the Independent JPEG Group. Los avisos completos de libjpeg-turbo se incluyen como assets en el APK y en el archivo fuente distribuido.

## Galería y marcos

1. Pulsa **Galería** en la cámara. Selecciona un álbum en **Por receta** o usa **Todas las fotos**.
2. Abre una imagen. Usa un pellizco o doble toque para ampliarla, y las flechas para recorrer la selección.
3. Pulsa **Añadir marco** y desplaza horizontalmente la lista de estilos.
4. Ajusta el ancho del marco. En las instantáneas puedes añadir un texto y la fecha de la fotografía.
5. Pulsa **Guardar copia con marco**. La copia aparece en el mismo álbum de receta y en `Pictures/Luma`; la imagen de origen se conserva.

| Estilo | Apariencia |
| --- | --- |
| Instantánea blanca | Papel blanco con margen inferior amplio, de estilo Polaroid |
| Instantánea crema | Papel cálido con textura sutil |
| Instantánea negra | Borde oscuro con texto claro |
| Instantánea salvia | Papel verde suave |
| Instantánea rosa | Papel rosa apagado |
| Papel envejecido | Papel beige con pequeñas marcas de textura |
| Borde de laboratorio | Margen fino con doble borde |
| Película 35 mm | Borde negro, perforaciones y numeración de película |

Los diseños se dibujan en la app y no utilizan recursos de Snapseed o Polaroid. La vista previa y la exportación comparten el mismo renderizador. El archivo final conserva las dimensiones de la imagen dentro del marco; sus dimensiones totales aumentan según el borde elegido. El guardado se realiza por franjas para limitar el uso de memoria. Mantén la app abierta hasta terminar.

La galería muestra las fotos creadas por Luma en `Pictures/Luma`, sin solicitar acceso general a las fotos del teléfono. La receta se conserva como una instantánea de sus ajustes en el índice local, y también en el texto del PNG o el EXIF UserComment del JPG y en MediaStore cuando está disponible. Borrar o modificar una receta de la biblioteca no elimina la información de las fotos anteriores.

En fotos de versiones anteriores se intenta recuperar la receta desde los metadatos del PNG y asociar el JPEG original mediante su nombre de captura. Cuando no hay información suficiente, la imagen aparece en **Sin receta registrada**. Las imágenes de referencia de Fuji X Weekly no forman parte de esta galería. Los archivos eliminados desde otra aplicación dejan de aparecer al volver a abrirla.

## Foto y Retrato

Pulsa **Foto ▾** junto a los controles de exposición y selecciona **Retrato**. Si el lente actual no lo admite, se selecciona una cámara compatible, dando preferencia al mismo lado del teléfono. El indicador muestra los megapíxeles del modo activo. En Ajustes puedes consultar el tamaño de retrato de cada cámara.

Retrato usa `CameraExtensionSession` y `EXTENSION_BOKEH` del fabricante; necesita Android 12 o posterior, vista previa compatible y salida JPEG. Si Android no expone esta extensión, la app indica que no está disponible. La disponibilidad en la cámara del sistema no garantiza que esté abierta a otras aplicaciones. No se aplica un desenfoque artificial genérico como sustituto. La extensión gestiona luz y exposición automáticamente; los controles manuales de Luma se desactivan en este modo.

La resolución máxima de Retrato puede ser menor que la del modo Foto: se muestra antes de usarlo y en la vista previa. Cada modo solicita su máximo anunciado, sin redimensionar el archivo. Al seleccionar un lente que no ofrece retrato, la app vuelve a Foto y lo indica. Las recetas, la galería y los marcos funcionan con ambos modos.

El revelado evita decodificar el JPEG decenas de veces cuando hay memoria para leerlo completo, distribuye el cálculo de color entre núcleos y agrupa la escritura PNG. Para fotos grandes mantiene el procesamiento por regiones, con el mismo número de píxeles. El mensaje de guardado muestra el tiempo de revelado y publicación; no incluye el tiempo que tarda el sensor en capturar. La velocidad depende de las dimensiones, el contenido, el almacenamiento y la temperatura del teléfono.

## Exposición automática e ISO de la receta

La barra **EV** conserva sus cinco posiciones. La medición continua conserva un historial de resultados del sensor: necesita dos exposiciones estables, con compensación coincidente y timestamps actuales. Cuando ya existe una lectura válida, no reinicia AF/AE ni espera un bloqueo adicional al pulsar. Si la escena cambia, espera en pasos de 30 ms hasta 1,2 s; después solicita repetir el disparo en lugar de pasar a una captura sin medir. El enfoque continuo tiene un presupuesto de 500 ms; AF AUTO se activa explícitamente cuando no hay enfoque continuo. En lentes manuales se transfieren ISO/tiempo/ganancia a la sesión JPEG máxima. La cámara lógica y el módulo físico reciben los controles compatibles, conservando la recuperación de sesiones Samsung.

La vista previa, **antes de aplicar la receta**, se analiza en un framebuffer RGB de 64 × 48 cada 200 ms. Esa reducción es solo para medición: las fotos conservan su resolución. El histograma detecta áreas blancas recortadas mayores del 2,5 %, ignora puntos brillantes aislados y aplica hasta −1 EV en tercios de paso, con histéresis. Solo actúa con lecturas estables y timestamps de imagen/sensor coincidentes. La barra EV explícita distinta de cero cancela esta corrección; su valor no se altera. Los detalles de exposición indican cuándo hay protección de luces. Retrato sigue usando el procesamiento del fabricante.

El ISO de receta se compensa con el tiempo de exposición, sin volver a aplicar el EV ya medido. Si exigiría una velocidad más rápida que el mínimo físico del sensor, se baja el ISO solo lo necesario, aunque se salga del valor/rango de la receta; se informa del límite y el EXIF conserva el ISO real. Esto evita multiplicar la exposición al mantener un ISO alto con una velocidad que el sensor no puede alcanzar. En oscuridad, un ISO bajo puede seguir agotando la velocidad máxima y producir subexposición.

La investigación de [HDR en iPhone, Apple](https://support.apple.com/guide/iphone/adjust-hdr-camera-settings-iph2cafe2ebc/ios) confirma que combina capturas de distintas exposiciones para conservar luces y sombras. Desde 1.6.0 Luma añade fusión de varias tomas, además de medición continua y protección de luces. No incorpora el procesamiento propietario de Apple. Sin HDR, la protección de un solo JPEG no puede recuperar zonas ya recortadas; con HDR debe existir una toma utilizable y alineable que conserve ese detalle. Ningún modo garantiza una exposición perfecta en cualquier escena. Referencias Camera2: [AE y controles de captura](https://developer.android.com/reference/android/hardware/camera2/CaptureRequest), [estados y timestamps del sensor](https://developer.android.com/reference/android/hardware/camera2/CaptureResult).

Al importar se lee específicamente el campo **ISO**, tanto en línea como separado de su etiqueta. Si la fuente no publica ISO, se conserva Auto. Por ejemplo, [Kodachrome 64 para X-Trans V](https://fujixweekly.com/2022/11/28/kodachrome-64-fujifilm-x-t5-x-trans-v-film-simulation-recipe/) publica un límite Auto de 6400; esto **no fija ISO 6400** en todas las fotos. Se distinguen Auto libre, un valor fijo, rango Auto, límite superior y mínimo. Las menciones al ISO en el texto del artículo y el ajuste High ISO NR no se usan como sensibilidad de captura.

El ISO se muestra en el detalle y se puede editar como **Auto**, **800** o **Auto 160-6400**. Se guarda con la receta y en la instantánea de metadatos de cada foto. Las recetas importadas anteriormente intentan recuperar el ISO desde el texto de origen ya guardado; no hace falta volver a descargarlo. Los valores no reconocidos quedan visibles y se usa Auto hasta corregirlos.

La vista previa muestra ISO y velocidad medidos. Si el ISO de la receta se aplicará solo al disparar, lo indica. En Android 16 o posterior, los lentes que anuncian prioridad ISO nativa pueden mantener un ISO fijo con el resto de la exposición automático. En otros lentes con control manual se calcula la velocidad a partir de la lectura AE para el disparo. Se ajustan ISO y velocidad a los límites reales del sensor y se indica cuando no permiten mantener la exposición solicitada. ISO muy bajo en poca luz puede requerir sostener el teléfono con firmeza; ningún ajuste garantiza una exposición perfecta en todas las escenas.

Algunos módulos físicos no exponen controles de sensibilidad; se avisa y mantienen su AE/ISO automático. El modo Retrato delega exposición e ISO al fabricante y avisa si no puede aplicar el ISO pedido. No se simula un cambio de ISO modificando el brillo del PNG. El JPEG original conserva el EXIF real del fabricante. Las cifras ISO de un teléfono no reproducen el comportamiento de ganancia, ruido o rango dinámico de una cámara Fujifilm.

Referencia técnica: [controles de autoexposición, prioridad ISO y sensor de Camera2](https://developer.android.com/reference/android/hardware/camera2/CaptureRequest).

## HDR, rostros y procesamiento del sensor (1.6.0)

El ajuste HDR está activado por defecto y se guarda independientemente del formato y del original. El botón del visor lo cambia sin reiniciar el lente. Solo se ofrece en Foto con controles manuales del sensor y sin linterna. Retrato sigue usando Bokeh del fabricante, sin superponer una ráfaga manual incompatible.

`HdrBracket` parte de la lectura AE estable: captura referencia, corta de hasta −2 EV y adicional de hasta +1 EV. Mantiene el ISO de referencia salvo que el obturador mínimo requiera bajarlo en la corta. La adicional no supera 1/60 s si hay un rostro o 1/30 s sin él, a menos que la referencia ya sea más lenta; no se alarga por encima de esa referencia. En poca luz la adicional puede repetir su exposición y ayudar a reducir ruido. Con ISO Auto y un rostro, se aprovecha la sensibilidad disponible para acortar la referencia manteniendo su energía; un ISO fijo/rango de receta sigue siendo una restricción.

`CameraEngine` envía las tres solicitudes en una sesión JPEG de tamaño máximo. `HdrBurst` copia cada JPEG a caché, lo cierra inmediatamente y lo asocia al resultado del sensor mediante `SENSOR_TIMESTAMP`, no por orden de callbacks. La fusión usa ISO, tiempo y ganancia **reales** del mismo módulo físico. No cambia al lente Auto ni reduce dimensiones para conseguir HDR. La recuperación Samsung después de un JPEG manual físico sigue cerrando/reabriendo la cámara cuando es necesario.

`HdrDeveloping` analiza miniaturas orientadas de hasta 640 píxeles para buscar traslación por correlación de gradientes logarítmicos. Refina la traslación en parches a tamaño completo elegidos por sus gradientes y separados espacialmente, evitando buscar solo sobre paredes o fondos lisos. Las miniaturas solo sirven para alineación y máscaras; la fusión lee regiones con `inSampleSize = 1`, halo JPEG y mapeo EXIF, y exporta todas las filas originales. No mantiene tres bitmaps completos en memoria. Las zonas de movimiento/incoherencia se excluyen con máscaras conservadoras, dilatación del rechazo y comprobación de radiancia por píxel. Los bordes de alto contraste que aún contienen detalle favorecen gradualmente la referencia para evitar promedios que reduzcan nitidez. La máscara usa una transformada de distancia con transición continua dentro de las zonas seguras, y pesos continuos al recuperar canales recortados; no mezcla las tomas alternativas dentro de las zonas de movimiento ni deja saltos rectangulares entre bloques de análisis. Se fusiona en luz lineal aproximada y se comprimen suavemente las altas luces antes de aplicar `FilmColor` una sola vez. Una curva global, continua y monótona levanta moderadamente las sombras según el percentil 65 de luminancia de la escena; conserva el negro y reduce progresivamente su efecto hacia las luces. La misma curva se aplica a zonas fusionadas y zonas de referencia para evitar costuras de brillo alrededor del movimiento. Si se descarta toda la fusión, el revelado de referencia conserva esa corrección tonal de HDR, sin etiquetarlo como una fusión realizada. No se añade realce espacial de bordes.

La detección facial usa `STATISTICS_FACE_DETECT_MODE` anunciado por cada módulo; no envía imágenes a ningún servicio. Selecciona el rostro principal con confianza al menos 50, estabiliza la región para no reiniciar AE por pequeños movimientos y la expira tras 800 ms sin detección. Solicita AE con peso 800 en el rostro y, si caben dos regiones, 200 en la escena completa. El AF compatible también usa esa zona. En HDR, la protección automática global de luces se limita a −1/3 EV cuando hay rostro: se deja a la toma corta conservar el fondo. El EV explícito del usuario mantiene su prioridad. Si el módulo no ofrece detección/regiones, no se inventa una detección y se mantiene la medición de escena.

Procesamiento Camera2, solo donde se anuncia:

- Estabilización óptica activada; realce de bordes desactivado para evitar halos.
- JPEG de calidad 100 a tamaño máximo; HDR solicita NR `FAST`, corrección de píxeles calientes y aberración cromática de calidad alta. La capacidad lógica y física se comprueba antes de asignar controles.
- HDR transfiere distancia de enfoque medida y desactiva AF durante la ráfaga si hay control de lente. Si existe procesamiento manual, transfiere ganancias y matriz de balance de blancos reales, evitando bloquear un estado AWB desconocido en una sesión nueva.
- Donde se permite, usa una curva sRGB conocida con hasta 64 puntos para reducir cambios de contraste del ISP entre exposiciones. Si esos controles no están expuestos, conserva el procesamiento del HAL y los umbrales conservadores de fusión.

Se publica primero el JPEG de referencia. Si faltan tomas, hay movimiento excesivo, no existe detalle alineable, falla la fusión o falta memoria, se revela esa referencia y se registra que HDR se descartó. Un fallo de revelado conserva el original. PNG y JPG incluyen el estado de procesamiento junto a la receta; Galería lo muestra en Información y los marcos lo conservan. Natural con HDR también crea el resultado procesado; Natural sin HDR conserva el JPEG directo. El ISO/tiempo EXIF del JPG compuesto corresponde a su referencia; el metadato de procesamiento identifica la fusión.

El resultado es SDR de 8 bits en PNG/JPG, sin RAW/DNG ni mapa de ganancia Ultra HDR. La alineación es por traslación y no sustituye el flujo óptico o demosaicing RAW propietario: rotación fuerte, sujetos rápidos, desenfoque de referencia y cambios de iluminación pueden obligar a usar la referencia. No puede prometerse igualdad con Smart HDR, Deep Fusion o ProVisual Engine, ni recuperar fondos recortados en todas las tomas.

Investigación aplicada: [HDR de iPhone, Apple](https://support.apple.com/guide/iphone/adjust-hdr-camera-settings-iph2cafe2ebc/ios), [procesamiento multifotograma de Samsung](https://news.samsung.com/global/closing-the-distance-between-you-and-a-great-shot), [ráfagas HDR y tratamiento conservador del movimiento, Google Research](https://research.google/blog/introducing-the-hdr-burst-photography-dataset/), [solicitudes y controles Camera2](https://developer.android.com/reference/android/hardware/camera2/CaptureRequest), [metadatos reales del sensor](https://developer.android.com/reference/android/hardware/camera2/CaptureResult) y [captura de ráfagas](https://developer.android.com/reference/android/hardware/camera2/CameraCaptureSession). Se aplican los principios de captura múltiple y protección del detalle; no se reutilizan algoritmos propietarios ni se afirma una comparación controlada contra esas cámaras.

## Precisión y límites reales

Las recetas son **emulaciones visuales**, no los algoritmos ni LUT propietarios de Fujifilm. Los seis perfiles de partida son interpretaciones propias, no reproducciones de recetas publicadas. La base y los ajustes se traducen a perfiles de matiz, croma, curvas, balance y grano mediante una LUT 3D; no se puede prometer equivalencia con un sensor Fuji. DR, Color Chrome, claridad, nitidez, reducción de ruido y el tratamiento de altas luces del sensor no se emulan; se avisa antes de importar y en el detalle.

La app conserva las dimensiones capturadas. Eso **no garantiza que Android permita usar todos los megapíxeles comerciales o todos los módulos**: depende del Camera HAL del fabricante. Algunos fabricantes reservan cámaras o modos de 48/108/200 MP para su app del sistema. Algunas rutas físicas anuncian JPEG pero rechazan la sesión; en ese caso se muestra un error y se puede elegir Auto u otra cámara. No hay reducción silenciosa ni ampliación artificial. Las focales se muestran tal como se anuncian; Auto es una cámara lógica y puede compartir hardware con otros botones.

La vista previa usa un stream más pequeño para fluidez y mantiene su proporción sin recortar. La interfaz y la vista previa siguen las cuatro orientaciones del teléfono; en horizontal los controles se colocan al lado de la imagen. Se conserva la transformación que Camera2 ya entrega para la orientación del sensor y el espejo frontal, compensando únicamente el giro de la pantalla. La orientación del JPEG se calcula según la posición al pulsar el disparador. El archivo final es completo y no se espeja artificialmente. El grano de la vista previa es orientativo: utiliza coordenadas de pantalla y el archivo utiliza sus píxeles nativos. La exposición depende del rango que permita el lente. La luz es **continua**, no flash sincronizado. No se incluye vídeo, RAW ni un modo profesional manual.

PNG ocupa más espacio y puede tardar en sensores grandes. Mantén la app abierta hasta terminar de guardar; no hay un servicio de revelado en segundo plano. Si desactivas conservar originales, el JPEG se elimina de la galería **solo después** de terminar el PNG; ante un fallo se mantiene.

La importación lee el DOM visible de una página HTTPS de Fuji X Weekly y propone los campos reconocidos; no es una API oficial. Puede dejar de reconocer valores si cambia el sitio. Siempre se puede consultar la fuente y corregir los parámetros en el editor. No se accede a contenido de pago ni se utiliza un puente JavaScript nativo. Los enlaces externos se abren en el navegador del teléfono.

## Estructura

| Archivo | Responsabilidad |
| --- | --- |
| `CameraEngine.java` | Descubrimiento, acceso directo y rutas físicas con reintento, vista previa, exposición, sesión JPEG máxima y ciclo de vida |
| `CameraExposure.java` / `ExposurePlan.java` / `MeteringState.java` | Historial AE, timestamps, lectura estable, prioridad ISO, límites físicos y exposición del disparo |
| `SceneMeter.java` | Histograma de vista previa sin receta, histéresis y protección de luces acotada |
| `IsoSetting.java` | Lectura y representación de ISO fijo y rangos Auto de las recetas |
| `NativePortrait.java` | Capacidades Bokeh por cámara, sesiones de retrato nativo y captura JPEG al máximo del modo |
| `FilmPreview.java` | Vista previa OES, transformación de orientación y LUT de color en GPU |
| `CameraOrientation.java` | Compensación del giro de pantalla sin duplicar la transformación de Camera2 y cálculo de orientación del JPEG |
| `Orientation.java` | Mapeo de las ocho orientaciones EXIF para exportar los píxeles en posición correcta |
| `FilmColor.java` | Perfiles, LUT 3D interpolada y grano compartidos por GPU y CPU |
| `PhotoExporter.java` / `PhotoDeveloping.java` | MediaStore, recuperación del original, decodificación adaptativa, color paralelo y orientación |
| `PhotoFormat.java` / `RgbWriter.java` | Preferencia de formato y escritura incremental compartida por revelado y marcos |
| `JpegWriter.java` / `cpp/jpeg_writer.c` | JNI de libjpeg-turbo: calidad 97, 4:4:4, DCT entero y memoria acotada a filas, sin redimensionar |
| `JpegMetadata.java` | EXIF normalizado, exposición e instantánea de receta en JSON ASCII escapado para preservar Unicode |
| `PngWriter.java` | Codificador PNG incremental RGB sin pérdida, CRC y metadatos UTF-8 |
| `RecipeBrowserActivity.java` / `RecipeParser.java` / `RecipeSource.java` / `assets/recipe-page.js` | Navegación por tres fuentes y lectura DOM explícita de artículos, fichas y ajustes |
| `RecipeStore.java` | Persistencia local de recetas y preferencias |
| `MainActivity.java` | Cámara, biblioteca, detalle, editor y ajustes |
| `GalleryActivity.java` | Álbumes por receta, visor interno y editor de marcos |
| `PhotoLibrary.java` / `PhotoCatalog.java` | Consulta de imágenes de Luma, agrupación y persistencia SQLite |
| `PhotoMetadata.java` / `PngMetadata.java` | Instantáneas de receta y recuperación de metadatos anteriores |
| `FrameStyle.java` / `FrameRenderer.java` | Geometría y dibujo compartido de los ocho diseños |
| `FrameExporter.java` / `UprightRegionReader.java` | Exportación de marcos por franjas con orientación corregida |
| `Ui.java` / `UiIcon.java` / `FrameChoice.java` | Controles compartidos, iconos nativos y muestras visuales de marcos |
| `GalleryImages.java` / `ZoomPhotoView.java` / `FramePreviewView.java` | Carga de vistas previas, caché de imágenes, zoom y previsualización de marcos |

## Verificación

**Publicación 1.6.0, 22 de diciembre de 2026:** compilaciones debug y release correctas; 54 pruebas JVM aprobadas y Lint con 0 errores / 48 advertencias. El APK release se verificó por paquete, versión, firma compatible con las publicaciones anteriores, depuración desactivada, cuatro ABI y alineación ZIP/ELF de 16 KiB. El artefacto y su checksum están en [GitHub Releases](https://github.com/brandonsr/LumaFilmCamera/releases/tag/v1.6.0). Esta publicación no repitió la instalación ni las pruebas de cámara; los resultados de dispositivo descritos a continuación corresponden al desarrollo de la variante debug.

**Verificación de desarrollo de 1.6.0, 22 de diciembre de 2026 (variante debug):** instalada por USB en el Samsung SM-S931B (SDK 37). Compilación de app y pruebas correcta, **54 pruebas JVM aprobadas**, Lint **0 errores / 48 advertencias**, firma y alineación de 16 KiB verificadas. El SHA-256 del APK instalado coincide con el generado (`8c1bcc1c52f0c3c7b1449837c94d18312dcb07c292e929842f1ce65cf3436c1d`). Los diez casos de `HdrTest` cubren alineación con exposición/traslación, rechazo sin detalle, recuperación de valores en zonas recortadas, rechazo de movimiento, límites de ISO/obturador, energía de la referencia con prioridad de rostro, metadatos, curva tonal monótona y transiciones continuas de máscara/pesos.

Pasaron **23 casos instrumentales distintos**: los 22 del conjunto general terminaron en 261.359 s, y el caso adicional `HdrSceneDeviceTest` reprocesó una pareja real de exposiciones guardada a 3060 × 4080 en 5.010 s. Este caso requiere archivos de evaluación colocados explícitamente en caché; se omite si no están presentes. Después del ajuste de las máscaras pasaron cuatro casos dirigidos de HDR y disparos Foto/Retrato en 65.126 s; la compilación final, que conserva la prioridad de rostro durante toda la ráfaga, aprobó los tres casos de `HdrDeviceTest` en 48.606 s. No se presentan las repeticiones como casos distintos. Incluyen los seis accesos a resolución máxima, extensión Bokeh, ISO/tiempo/EV reales, color CPU/GPU, orientaciones, PNG/JPG, metadatos, marcos, galería y navegación. Las fotos y preferencias de las pruebas tienen identificadores propios y se limpian/restauran sin borrar las del usuario.

En las ráfagas reales, los seis accesos entregaron referencia, corta y adicional a su tamaño máximo: Ultra 4000 × 3000; Principal físico y Auto 4080 × 3060; Tele 3648 × 2736; frontal 4000 × 3000 y segundo acceso frontal 3392 × 2544. La corta recibió aproximadamente un cuarto de la energía de referencia, comprobado con metadatos del mismo sensor y EXIF. En las escenas oscuras la adicional frecuentemente repitió la referencia para no alargar el obturador. Se verificaron la recuperación de vista previa y el enfoque/sesión después de cada ráfaga. La prueba sintética con movimiento y traslación recuperó gradaciones en un fondo que estaba blanco en la referencia, conservó la zona móvil y publicó resultado Natural con HDR en PNG y JPG, incluyendo recuperación de metadatos sin índice/Description y referencia si falta una toma.

El sensor confirmó `EDGE_MODE_OFF`, NR `FAST` y detección facial `SIMPLE` en los seis accesos; OIS activado en principal/Auto/Tele y desactivado en módulos que no lo ofrecen. Los accesos públicos aceptaron la curva tonal manual; los físicos conservaron el modo tonal anunciado por su HAL. Una región facial **sintética**, con coordenadas reales del sensor, comprobó que AE reconoce peso 800 y que la prioridad queda fijada para toda la ráfaga. Esto verifica el camino de control, no la detección de una persona: la escena real preparada en el escritorio no contenía un rostro humano detectado. Falta una evaluación visual controlada de personas a contraluz y exteriores, y no hubo comparación objetiva contra un iPhone o la cámara Samsung.

La revisión visual de una escena real de escritorio permitió ajustar la elevación de sombras y detectar/corregir saltos rectangulares de las máscaras junto a luces saturadas. Se añadieron pesos continuos y una transición basada en distancia, con pruebas de continuidad. La revisión visual del reprocesamiento de la misma pareja real confirmó sombras más visibles y ausencia de los bloques observados junto a la luz intensa en esa escena. La reducción a miniaturas se limita al análisis; las imágenes resultantes conservan todos los píxeles, con las dimensiones intercambiadas cuando corresponde por orientación EXIF. Estas comprobaciones no certifican HDR de sensores de 50/200 MP ni todos los modelos Android; la prueba de 50.3 MP del codificador JPG sigue siendo una prueba de escritura acotada, no de captura/fusión HDR a ese tamaño.

**Versión 1.5.0, 22 de diciembre de 2026:** instalada por USB en el Samsung SM-S931B (SDK 37). Compilación de app y pruebas correcta, **44 pruebas JVM aprobadas**, Lint **0 errores / 47 advertencias**, firma y alineación de 16 KiB verificadas; el SHA-256 del APK instalado coincide con el generado. Los seis casos de `RecipeImportTest` cubren las tres fuentes, medios pasos, ISO, WB, alias, rechazo de URLs/simulaciones incorrectas y valores neutrales de JSON antiguos sin campos opcionales. Los seis de `MeteringTest` cubren frescura, timestamps, estabilidad, EV, histograma, histéresis y el ajuste de ISO cuando la velocidad física impide mantenerlo.

**21 casos instrumentales distintos aprobados**, combinando el conjunto general y repeticiones dirigidas. El conjunto general aprobó 20 casos; se corrigió la sincronización del propio test web para esperar la URL nueva y aislar las fichas HTML sintéticas de la navegación de red pendiente, conservando las mismas comprobaciones de valores, título e imagen. Los dos casos web pasaron juntos al repetir. Tras el ajuste final de compatibilidad JSON, **nueve casos de importación, medición GL, formatos, metadatos, marcos y Foto/Retrato pasaron juntos en 28.744 s**. Los controles físicos de exposición, lentes, color, orientación, galería y revelado se verificaron en el conjunto general con el mismo motor de cámara/color. Las fotos de prueba se eliminaron y se restablecieron las preferencias; los datos del usuario se conservaron.

En la última revisión se leyeron recetas públicas reales de las tres fuentes: **Summer Drift** (FujiStyle: Classic Chrome, H −1, S −1, WB 5700 K / R −3 / B −2), **Snowy Alpine Chrome** (FujiRecipes: Classic Chrome, H −1, S −1, WB 5320 K / R +3 / B +2) y **Kodak Gold 200** (Fuji X Weekly: Classic Chrome, H −1,5, S +0,5, R +4 / B −5 e ISO Auto hasta 6400). Se verificaron también la ficha dinámica visible, etiquetas separadas, filas estructuradas y la detección de verificación humana mediante HTML sintético local. No se guardaron esas recetas en la biblioteca del usuario.

Las **20 capturas de exposición** del conjunto general, en los seis accesos del Samsung con ISO fijo/rango y EV, registraron **17 esperas adicionales de medición de 0 ms y tres de 515–519 ms**. Se comprobaron resolución máxima, ISO y tiempo de sensor/EXIF, controles físicos y recuperación de la vista previa. La cifra mide solo la espera adicional de medición: no incluye captura, revelado ni publicación, no compara una escena controlada con otra versión ni con un iPhone, y no garantiza esa velocidad en cualquier iluminación. `SceneMeterDeviceTest` recibió muestras reales del medidor GL sin errores y, con estadísticas de recorte sintéticas y timestamps reales, comprobó que el sensor aplica compensación negativa y que el EV explícito del usuario cancela la protección automática. No sustituye una evaluación visual de fotos problemáticas del usuario en exteriores.

**Versión 1.4.1, 6 de diciembre de 2026:** instalada por Wi-Fi en el Samsung SM-S931B (SDK 37). Compilación de las cuatro ABI nativas, app y pruebas correcta; **32 pruebas JVM aprobadas**, Lint **0 errores / 41 advertencias** y **12 pruebas instrumentales aprobadas en 43.857 s** (`PhotoFormatDeviceTest`, `DevelopingDeviceTest`, `GalleryDeviceTest` y `CaptureFlowDeviceTest`). APK firmado verificado, alineación ZIP/ELF de 16 KiB comprobada y SHA-256 instalado igual al generado.

Las cinco pruebas nuevas verifican selector y explicación en Ajustes; JPG con dimensiones impares y las ocho orientaciones EXIF, idéntico entre rutas adaptativa y acotada, color 4:4:4 y error medio por canal inferior a 2.5/255 frente al revelado sin pérdida; publicación PNG/JPG y copias con marco, EXIF ISO/tiempo, recuperación de receta Unicode sin índice/Description; exportación incremental de **8193 × 6145 (50.3 MP)**; y propagación de imágenes incompletas/fallos del destino. En la prueba sintética de 50.3 MP, solo el codificador JPG tardó **304 ms**, con crecimiento observado del heap nativo de **356 208 bytes** y archivo de **1 838 728 bytes**. No incluye captura, filtro de receta, escritura EXIF ni publicación y no representa el tamaño o tiempo de una escena real.

`CaptureFlowDeviceTest` ahora aplica una receta de color real y hace un disparo PNG y otro JPG en cada modo, Foto y Retrato. Comprueba que el resultado es una foto revelada, no el original de recuperación, y que vuelve a habilitarse el disparador. Se revisó visualmente Ajustes. Las preferencias se restablecieron y las fotos de prueba se eliminaron. La primera ejecución detectó un borrado duplicado en la limpieza de la prueba nueva; se corrigió usando un conjunto de URI y las doce pruebas pasaron juntas al repetir. El código de exportación no requirió cambios tras esas pruebas.

**Versión 1.4.0, 6 de diciembre de 2026:** instalada por Wi-Fi en el Samsung SM-S931B. Compilación de app y pruebas correcta, **32 pruebas JVM aprobadas**, Lint con **0 errores / 41 advertencias** y **7 pruebas instrumentales aprobadas en 28.349 s** (`UiFlowDeviceTest`, `RotationDeviceTest`, `GalleryDeviceTest` y `CaptureFlowDeviceTest`). Se revisaron ocho capturas de pantalla y se verificó que el APK instalado coincide con el generado. Las mediciones y pruebas de 1.3.0 que siguen corresponden al motor de color y la captura anterior.

`UiFlowDeviceTest` recorre los controles directos Foto/Retrato, cuadrícula, cambio frontal/trasera, selección frontal, búsqueda sin resultados y restablecimiento, aplicación de receta y selección visual de marco. Guarda capturas locales de revisión de cámara y marcos en vertical/horizontal, biblioteca, detalle, ajustes y visor. Comprueba también que texto y fecha del editor no quedan recortados en horizontal. Usa una imagen sintética temporal para la galería y restablece la receta seleccionada del usuario al terminar. Las fotografías de prueba se eliminaron; las del usuario se conservaron.


**Versión 1.3.0, 6 de diciembre de 2026:** instalada por ADB inalámbrico en el **Samsung SM-S931B (SDK 37)**. Compilación de app y pruebas correcta, **32 pruebas JVM aprobadas** y Lint con **0 errores / 53 advertencias**. Se verificaron los seis accesos de cámara a tamaño máximo, los cuatro accesos con Retrato nativo, color GPU/CPU, disparos consecutivos, orientación, galería y marcos. **Las doce pruebas instrumentales pasaron:** once en la ejecución conjunta y la de exposición en una repetición después de corregir su lectura de metadatos atrasados. El JPEG de la captura era correcto; la prueba reutilizaba a veces el resultado anterior. Se mantuvieron las mismas comprobaciones de ISO físico, EXIF, tiempo y EV en los seis accesos, sin relajar tolerancias. La exposición de la app no requirió cambios. Las mediciones de versiones anteriores aparecen más abajo como historial.

En las seis capturas de Foto, el resultado real del sensor reportó **`EDGE_MODE_OFF` (0)** y **`NOISE_REDUCTION_MODE_HIGH_QUALITY` (2)**. Principal, Auto y Tele reportaron además corrección de aberración cromática **`HIGH_QUALITY` (2)**; Ultra y los dos accesos frontales conservaron **OFF (0)**. Esto comprueba los modos aplicados, sin atribuirles por sí solos una mejora visual de las fotos problemáticas.

La medición actual con una imagen sintética de **4080 × 3060**, EXIF 6, tardó **14.045 s** por regiones y un trabajador, frente a **1.981 s** con la ruta adaptativa paralela (**7.09×**). Ambos PNG de **17 359 080 bytes** fueron idénticos mediante SHA-256. Se conserva la resolución y no se compara este resultado con el tiempo de disparo ni con una versión completa anterior.


`FilmColorTest` añade ocho pruebas de paletas distintas con los mismos controles, croma, interpolación frente a la transformación continua, rampas sin inversiones, respuestas monocromas, grano correlacionado, balance de blancos y distribución del atlas. Conserva las verificaciones existentes de orientación, PNG sin pérdida, tamaño, exposición y marcos. Se retiró la prueba que exigía reproducir el color anterior, sustituido en esta versión.

Además se ejecutó la función GLSL compartida en una superficie EGL de la GPU local (Mesa / Intel UHD): **737 280 comparaciones de canales**, diferencia máxima **1/255**, media **0.008/255**, con y sin grano, en `highp` y `mediump`. También compiló el fragmento OES usado por la cámara. Se usaron entradas RGB sintéticas idénticas para CPU y GPU; esto verifica el cálculo de color, no la óptica ni el ISP del teléfono. `ColorDeviceTest` también pasó en la GPU Adreno 830 del Samsung: quince bases/variantes, con y sin grano, en `highp` y `mediump`, dentro del límite de tres niveles por canal y media inferior a 0.6. La primera ejecución detectó mezcla entre zonas vecinas del atlas en baja precisión; los márgenes replicados la corrigieron, sin relajar los límites de la prueba.

**Versión 1.2.2, 20 de octubre de 2026, Samsung SM-S931B (SDK 37): 11 pruebas instrumentales aprobadas, 25 pruebas JVM aprobadas y Lint con 0 errores / 53 advertencias. La versión corregida está instalada en el teléfono.** Se comprobaron capturas reales a resolución máxima en los seis accesos anunciados, los cuatro accesos con Retrato nativo, ISO fijo/rango y EV en todos los lentes con control manual, disparos consecutivos desde la interfaz, orientación, galería y los ocho marcos.

Durante las pruebas se detectó que el teleobjetivo ignoraba el ISO si los controles se enviaban solo al módulo físico; se corrigió enviándolos también a la cámara lógica. Se resolvió además el fallo del controlador al volver de un JPEG manual físico a la vista previa: ahora se libera y reabre el dispositivo, con protección frente a callbacks antiguos y reintentos limitados al cambiar de lente. El disparador espera a que terminen el guardado y la recuperación de la cámara.

En la medición final de una imagen sintética de **4080 × 3060 (12,5 MP)** con EXIF 6, la ruta de referencia tardó **12.19 s** y la optimizada **1.83 s** (**6.66×**). Los PNG de 18 362 825 bytes resultaron **idénticos byte por byte**, comprobados mediante SHA-256. La referencia usa franjas de 32 filas y un trabajador, con el mismo filtro y codificador PNG; esta comparación mide el revelado, no una versión completa anterior ni el tiempo total de disparo/publicación. No garantiza la misma velocidad en otras escenas, temperaturas o dispositivos.

| Acceso Camera2 | Foto comprobada | Retrato nativo comprobado |
| --- | --- | --- |
| Ultra gran angular `2` | 4000 × 3000 | 4000 × 3000 |
| Principal físico `0:5` | 4080 × 3060 | Se usa el acceso lógico Auto |
| Auto `0` | 4080 × 3060 | 4080 × 3060 |
| Teleobjetivo físico `0:6` | 3648 × 2736 | No anunciado para esta ruta |
| Frontal `1` | 4000 × 3000 | 4000 × 3000 |
| Frontal `3` | 3392 × 2544 | 3392 × 2544 |

Auto y Principal comparten hardware; los dos accesos frontales tampoco implican dos sensores frontales distintos. Son los tamaños que Android expone a esta aplicación, no los megapíxeles comerciales del teléfono. `ExposureDeviceTest` comparó el ISO y el tiempo realmente reportados por el sensor físico y por el EXIF con el plan de captura, incluidos valores 160, 800 y Auto 200–800 y EV −1/0/+1 en Auto. Se observaron redondeos normales del fabricante (por ejemplo 160 → 159 y 800 → 795–799) y límites de tiempo de exposición en poca luz; no se reescribió el EXIF para hacer coincidir resultados. Retrato conserva el ISO automático del fabricante.

`CaptureFlowDeviceTest` comprobó dos disparos seguidos en Foto y dos en Retrato desde el botón real, con exportación y recuperación del disparador. Las fotos de esa prueba se identifican por una receta temporal única y se eliminan junto con su índice; los demás JPEG de prueba permanecen en caché y se borran al inspeccionarlos. Las imágenes sintéticas de galería y marcos también se eliminan. Las fotografías existentes del usuario no se modifican. Las verificaciones anteriores que siguen son históricas.

Versión **1.2.1**, **19 de octubre de 2026**: compilación de app y pruebas instrumentales, **25 pruebas JVM aprobadas**, Lint con **0 errores y 53 advertencias**. Se verificaron la firma y versión del APK final. No se instaló ni se probó esta revisión en el teléfono; las verificaciones de hardware siguen pendientes.

La versión **1.2.1** añade `ExposureTest`: interpretación del ISO publicado sin confundirlo con reducción de ruido, formatos de rango y límites, persistencia y migración de recetas antiguas, instantáneas de galería, conservación de brillo al variar ISO/velocidad, límites del sensor y ausencia de doble compensación EV. Esas verificaciones correspondían a la revisión local del 19 de octubre; los resultados posteriores en el Samsung se registran al comienzo de esta sección.

Versión **1.2**, **19 de octubre de 2026**: `assembleDebug assembleDebugAndroidTest testDebugUnitTest lintDebug` terminó con **BUILD SUCCESSFUL**, **17 pruebas JVM aprobadas**, **0 errores y 50 advertencias de Lint**. Se verificó la firma y la versión del APK generado. Las pruebas instrumentales nuevas están compiladas, pero **no se ejecutaron**: ADB no detectó el Samsung y el emulador no llegó a estar disponible antes de los reinicios del entorno. No hay una medición de velocidad en el teléfono ni confirmación todavía de la corrección de sus lentes o de la disponibilidad de Bokeh. La actualización **no se ha instalado en el Samsung**.

La versión **1.2** añade `LensDeviceTest`, que abre cada lente anunciado, espera un resultado de vista previa, dispara por la ruta real, verifica las dimensiones máximas y comprueba los metadatos de la cámara física. También prueba cada retrato nativo disponible; si no hay ninguno, esa prueba se omite explícitamente. Los JPEG de prueba quedan en caché y se eliminan al terminar.

`DevelopingDeviceTest` compara todos los píxeles exportados en las ocho orientaciones EXIF, tanto en la ruta rápida como en la ruta por regiones, contra una decodificación completa de referencia. Incluye una medición de 12,5 MP verticales que compara franjas de 32 filas y un solo trabajador con la ruta adaptativa; ambas usan el nuevo codificador PNG y el mismo filtro. La medición no equivale a comparar dos versiones completas de la app y no establece una velocidad universal.

`ImagingTest` amplía la lectura independiente de PNG para cruzar los límites de los lotes de entrada. En 1.2, una prueba adicional comparaba 240 000 píxeles con la fórmula anterior. En 1.3.0 se sustituyó por las pruebas del motor de color nuevo.

La verificación histórica de **1.1** que sigue a continuación no certifica los cambios de **1.2**. El 19 de octubre aún faltaba comprobar la corrección de lentes y el retrato en el Samsung; una compilación o un emulador no certificaban sus módulos físicos. Los resultados del 20 de octubre se registran arriba.


Verificación de compilación de la versión **1.1**, realizada el **18 de octubre de 2026**: `assembleDebug assembleDebugAndroidTest testDebugUnitTest lintDebug` terminó con **BUILD SUCCESSFUL**; **16 pruebas JVM aprobadas**, sin fallos ni omisiones. Android Lint reportó **0 errores y 45 advertencias** (principalmente internacionalización, constructores de vistas, asignaciones durante dibujo, gravedad relativa y versiones de herramientas).

En el **Samsung SM-S931B conectado**, una prueba instrumental adicional pasó por vertical, horizontal, horizontal inverso y vertical inverso. Verificó la adaptación de la interfaz, controles visibles sin superposición, coordenadas de textura, conservación del lente seleccionado y continuidad de la misma cámara abierta, sin tomar fotografías. Se confirmó que la matriz real de Camera2 ya incluía el giro del sensor y se eliminó el giro adicional incorrecto.

La actualización se instaló en ese teléfono y se revisó visualmente la distribución horizontal. **El usuario confirmó que el movimiento de la vista previa y la rotación de la interfaz funcionan correctamente después de la corrección.** Esa confirmación corresponde al dispositivo probado; no implica que se hayan comprobado todos los lentes, las resoluciones máximas o la orientación de los archivos guardados.

Las pruebas JVM de `ImagingTest` cubren lectura independiente del PNG con ImageIO (incluidos límites de bloques IDAT), igualdad píxel a píxel, ocho orientaciones EXIF, límites de regiones, identidad del perfil natural, canales monocromos, importación y archivos incompletos. La compilación y Android Lint verifican además el proyecto y las llamadas API.

`CameraOrientationTest` añade cuatro pruebas sobre orientación del JPEG en ambas cámaras, conservación de la transformación del productor en posición natural, ausencia de un espejo adicional y compensación de la matriz observada en el Samsung. `RotationDeviceTest` comprueba la interfaz y la continuidad de la cámara en un teléfono conectado.

`FrameStyleTest` comprueba que los ocho diseños conservan el tamaño de la foto en distintas proporciones y resoluciones, que el ancho solo modifica el lienzo y que la lectura de metadatos PNG no carga los píxeles de la imagen. **Las cuatro pruebas de `GalleryDeviceTest` pasaron en el Samsung SM-S931B**: comparación de todos los píxeles de la imagen dentro de cada uno de los ocho marcos, orientación correcta de JPEG con los ocho valores EXIF, agrupación por receta y recuperación de un PNG antiguo con su JPEG original después de borrar la receta, y edición/guardado al rotar, incluida la reutilización de una vista previa en caché. La lectura por regiones incluye píxeles vecinos para evitar diferencias de color en los límites de franjas JPEG. Se utilizaron imágenes sintéticas, eliminadas al terminar; las fotografías existentes del usuario no se modificaron.

Para repetir las pruebas:

```bash
# Pruebas JVM y revisión estática, sin teléfono.
./gradlew testDebugUnitTest lintDebug

# Prueba instrumental en un teléfono conectado con el permiso de cámara concedido.
./gradlew connectedDebugAndroidTest
```

Pruebas adicionales recomendadas antes de distribuir:

1. Comparar dimensiones del JPEG y PNG en cada lente; probar modos máximos anunciados.
2. Verificar orientación con una escena asimétrica y texto, incluida cámara frontal.
3. Comprobar cámaras físicas y opción Auto en al menos un Pixel, Samsung y otro fabricante.
4. Probar permiso denegado, volver desde segundo plano, cambio de lente, poco espacio y error de red.
5. Abrir una receta actual de la fuente, comparar sus valores importados, aplicar y verificar el PNG.
6. Confirmar lectura del archivo por una galería externa y recuperar un JPEG pendiente si falla la publicación.

**Independiente de Fujifilm, Fuji X Weekly, FujiRecipes y FujiStyle.** Las marcas, fotografías y contenidos online pertenecen a sus respectivos titulares. Fuentes técnicas: [extensiones Bokeh y tamaños admitidos](https://developer.android.com/reference/android/hardware/camera2/CameraExtensionCharacteristics), [Camera2 multicámara](https://developer.android.com/media/camera/camera2/multi-camera), [características y tamaños de salida](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics), [modo de píxeles del sensor](https://developer.android.com/reference/android/hardware/camera2/CaptureRequest#SENSOR_PIXEL_MODE).
