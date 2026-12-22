# Luma Film Camera

Fotografía para Android con color inspirado en película, recetas personalizables y HDR a resolución completa.

Luma combina una cámara nativa con una biblioteca de estilos de color y una galería integrada. Permite ver el aspecto de una receta antes de disparar, guardar la fotografía en PNG o JPG y crear copias con marcos de estilo instantánea. La interfaz está disponible en español.

**Versión 1.6.0 · Android 10 o posterior · PNG y JPG**

[Descargar APK](https://github.com/brandonsr/LumaFilmCamera/releases/latest) · [Novedades de 1.6.0](https://github.com/brandonsr/LumaFilmCamera/releases/tag/v1.6.0) · [Guía técnica](docs/technical-guide.md)

## Fotografía con recetas de color

Una receta reúne una base de color y ajustes de luces, sombras, balance de blancos, saturación y grano. Luma interpreta esos valores para crear una apariencia inspirada en película; la vista previa muestra el color en tiempo real y el revelado aplica la receta a la fotografía completa.

La biblioteca incluye seis perfiles iniciales, búsqueda y filtros de color, blanco y negro y recetas personales. El editor permite ajustar los perfiles o guardar nuevas combinaciones. Las recetas son emulaciones propias: no reproducen los algoritmos de las cámaras Fujifilm.

- **Cámara y lentes:** selección frontal/trasera y de los lentes que Android pone a disposición de la app, compensación de exposición, ISO según receta, cuadrícula y luz continua cuando el dispositivo la admite.
- **HDR de tres tomas:** combinación de exposiciones para conservar más información en luces y sombras antes de aplicar el estilo de color.
- **Retrato nativo:** desenfoque del fabricante mediante la extensión Bokeh, disponible en cámaras compatibles con Android 12 o posterior.
- **Archivos a resolución completa:** PNG sin pérdida o JPG de calidad alta, con conservación opcional del JPEG original.
- **Galería por receta:** álbumes, visor con zoom, navegación entre imágenes, información de procesamiento y opción de compartir.
- **Ocho marcos:** diseños de instantánea y película, ancho ajustable y texto y fecha opcionales en los estilos instantánea. Cada exportación crea una copia sin recortar la fotografía.

La interfaz se adapta a las cuatro orientaciones del teléfono. La captura, los perfiles iniciales y los valores de las recetas guardadas funcionan sin conexión.

## Importación de recetas

El navegador integrado permite consultar recetas de **Fuji X Weekly**, **FujiRecipes** y **FujiStyle**, manteniendo visibles la página original, sus imágenes y créditos.

El proceso parte de una receta concreta: abrir su artículo o ficha desde la biblioteca, pulsar **Importar**, revisar los parámetros reconocidos y guardar la receta. No se descargan catálogos completos. La importación conserva el enlace de origen y admite distintos formatos de balance de blancos, ISO y ajustes de luces y sombras en medios pasos.

Algunos parámetros de las cámaras originales no tienen equivalente en Luma; se conservan en el texto de origen para consulta. Una simulación desconocida no se sustituye automáticamente por otra. Las páginas e imágenes remotas requieren conexión, y las verificaciones que solicite una web deben completarse en esa página. Los cambios de las fuentes pueden afectar a la importación.

## HDR y exposición

El HDR está activado por defecto y se controla desde el botón **HDR** del visor o desde Ajustes. Captura una referencia, una exposición corta para las luces y una toma adicional para sombras o ruido. Las imágenes se alinean y combinan a resolución completa; después se aplica la receta. La vista previa muestra el color de la receta, mientras que la fusión HDR se realiza tras el disparo.

La medición continua aprovecha lecturas recientes de la cámara y aplica una protección moderada de altas luces. Cuando el lente ofrece detección facial, la app da prioridad al rostro principal para exposición y enfoque. La detección se realiza en el dispositivo. La compensación EV elegida manualmente mantiene su prioridad y el ISO se adapta a los límites físicos del sensor cuando es necesario.

El HDR requiere **modo Foto, luz continua apagada y un lente con control manual compatible**. Retrato utiliza el procesamiento del fabricante. Mantener el teléfono estable ayuda a la alineación: las zonas con movimiento o sin información fiable conservan la referencia, y si no es posible una fusión segura se revela esa toma. La información de la foto indica el procesamiento utilizado.

El resultado es un PNG o JPG convencional de 8 bits. No se generan archivos RAW ni Ultra HDR, ni se recupera detalle que esté perdido en todas las exposiciones.

## Formatos y conservación de originales

El formato se selecciona en **Ajustes → Formato de guardado** y se aplica a las nuevas fotos procesadas y copias con marco.

| Formato | Características | Uso habitual |
| --- | --- | --- |
| **PNG** | Sin compresión con pérdida adicional al guardar el revelado; archivos generalmente más grandes. Opción predeterminada. | Archivo y edición posterior. |
| **JPG** | Calidad 97 y color 4:4:4, con compresión con pérdida y archivos habitualmente más pequeños. | Uso diario y compartir. |

Ambos conservan las dimensiones de la captura. La receta queda registrada en el archivo y en la galería. El ajuste **Guardar original JPEG** permite conservar además la imagen de referencia con los metadatos del fabricante. Ante un fallo de revelado se conserva el original.

**Natural sin HDR** guarda directamente el JPEG de la cámara; **Natural con HDR** exporta el resultado procesado en el formato seleccionado. Cambiar el formato no convierte fotografías anteriores. Los archivos se guardan en `Pictures/Luma`; su tamaño y el tiempo de procesamiento dependen de la imagen y del dispositivo.

## Capturas de la aplicación

Interfaz de la **versión 1.4.1** en un Samsung SM-S931B, capturada el 6 de diciembre de 2026. Las opciones de HDR y las nuevas fuentes de recetas se incorporaron después y no aparecen en estas imágenes. El visor y los marcos muestran fotografías capturadas con Luma; las miniaturas de los perfiles iniciales son ilustraciones identificadas en la app.

<table>
  <tr>
    <th>Cámara</th>
    <th>Biblioteca de recetas</th>
    <th>Detalle de receta</th>
  </tr>
  <tr>
    <td><img src="docs/screenshots/camera.png" width="260" alt="Cámara de Luma con vista previa real, selector de lentes, exposición y disparador"></td>
    <td><img src="docs/screenshots/recipes.png" width="260" alt="Biblioteca de recetas con búsqueda, filtros e ilustraciones de los perfiles iniciales"></td>
    <td><img src="docs/screenshots/recipe-detail.png" width="260" alt="Detalle de Cromo suave con sus ajustes de ISO, balance de blancos, luces, sombras, color y grano"></td>
  </tr>
  <tr>
    <th>Álbumes por receta</th>
    <th>Visor de fotos</th>
    <th>Editor de marcos</th>
  </tr>
  <tr>
    <td><img src="docs/screenshots/gallery.png" width="260" alt="Galería de Luma con fotografías reales agrupadas en álbumes por receta"></td>
    <td><img src="docs/screenshots/photo.png" width="260" alt="Visor mostrando la fotografía de un árbol tomada con la receta 1971 Kodak y accesos a marcos y compartir"></td>
    <td><img src="docs/screenshots/frames.png" width="260" alt="Editor mostrando la fotografía real con marco de instantánea blanca, ancho, texto opcional y fecha"></td>
  </tr>
</table>

<table>
  <tr>
    <th>PNG seleccionado</th>
    <th>JPG seleccionado</th>
  </tr>
  <tr>
    <td><img src="docs/screenshots/settings.png" width="300" alt="Ajustes con PNG seleccionado y explicación del guardado sin pérdida"></td>
    <td><img src="docs/screenshots/settings-jpg.png" width="300" alt="Ajustes con JPG seleccionado y explicación de calidad alta, menos espacio y compresión con pérdida"></td>
  </tr>
</table>

## Descarga e instalación

1. Descargar `LumaFilmCamera-1.6.0.apk` desde [Releases](https://github.com/brandonsr/LumaFilmCamera/releases/latest).
2. Abrir el APK en un teléfono con Android 10 o posterior y habilitar la instalación desde la aplicación de descarga si Android lo solicita.
3. Conceder el permiso de cámara al iniciar Luma.

La app guarda sus fotos mediante MediaStore, sin solicitar acceso general a las fotografías del teléfono. El APK incluye ARM de 32 y 64 bits, x86 y x86_64. Se distribuye en modo release, con depuración desactivada y el mismo certificado de desarrollo de las publicaciones anteriores; la actualización directa requiere que coincida el certificado de la instalación existente.

Instalación opcional mediante Android Platform Tools:

```bash
adb install -r LumaFilmCamera-1.6.0.apk
```

El archivo `SHA256SUMS.txt` adjunto a la release permite comprobar la integridad de la descarga con `sha256sum -c SHA256SUMS.txt`.

## Desarrollo y documentación

Proyecto nativo en **Java 17, Camera2 y OpenGL ES 2.0**. Requisitos de compilación: Android SDK Platform **36**, Build Tools **35.0.0**, **NDK 27.2.12479018** y **CMake 3.22.1**. Se incluyen Gradle Wrapper **8.13** y el código fuente del codificador JPEG; Android Gradle Plugin es **8.11.1**.

```bash
git clone https://github.com/brandonsr/LumaFilmCamera.git
cd LumaFilmCamera

# Con JDK 17 y ANDROID_HOME o local.properties configurados:
./gradlew assembleDebug testDebugUnitTest lintDebug

# APK release sin firmar:
./gradlew assembleRelease
```

El APK debug se genera en `app/build/outputs/apk/debug/app-debug.apk`; el release sin firmar, en `app/build/outputs/apk/release/app-release-unsigned.apk`. La distribución requiere alineación y firma con una clave propia. Las claves y los archivos locales de compilación están excluidos de Git.

La [guía técnica](docs/technical-guide.md) documenta la arquitectura, el color, la exposición, la fusión HDR, los metadatos y las pruebas. La versión 1.6.0 cuenta con 54 pruebas JVM aprobadas; los resultados instrumentales en Samsung y su alcance se detallan en la [sección de verificación](docs/technical-guide.md#verificación).

## Compatibilidad y créditos

Los lentes disponibles, el retrato, los controles de exposición y la resolución máxima dependen de las capacidades que exponga el fabricante mediante Camera2. Conservar la resolución anunciada no garantiza acceso a todos los megapíxeles comerciales del teléfono. La app no incluye vídeo ni RAW, y el HDR puede requerir más tiempo de captura y procesamiento que una foto individual.

Proyecto independiente de **Fujifilm**, **Fuji X Weekly**, **FujiRecipes** y **FujiStyle**. Las marcas y los contenidos consultados pertenecen a sus titulares. Las imágenes de referencia online se consultan desde su fuente y no se incluyen en el repositorio.

JPEG mediante [libjpeg-turbo 3.1.3](app/src/main/cpp/vendor/README.md), incluido con sus licencias. This software is based in part on the work of the Independent JPEG Group.
