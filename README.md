# Luma Film Camera

Cámara nativa para Android con recetas de color inspiradas en película, vista previa en tiempo real y exportación a resolución completa. Interfaz en español, biblioteca de recetas y galería con marcos de estilo instantánea.

**Android 10+ · Java 17 · Camera2 · OpenGL ES 2.0 · Versión 1.4.1**

[Descargar APK](https://github.com/brandonsr/LumaFilmCamera/releases/latest) · [Notas de la versión](https://github.com/brandonsr/LumaFilmCamera/releases/tag/v1.4.1) · [Guía técnica](docs/technical-guide.md)

## Capturas reales

Ocho capturas originales de **Luma Camera 1.4.1 ejecutándose en un Samsung SM-S931B**, tomadas el 6 de diciembre de 2026. Los archivos están incluidos en el repositorio, sin recrear la interfaz ni modificar las capturas. El visor y el editor de marcos muestran una fotografía tomada con la app durante esta sesión. Las miniaturas de los perfiles iniciales son ilustraciones de la propia app, identificadas como tales.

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

## Funciones

- **Color en tiempo real:** LUT 3D de 33³ muestras, trece bases emuladas, ajustes de balance de blancos, luces, sombras, color y grano. El perfil Natural conserva el color original.
- **Recetas personales:** seis perfiles iniciales, búsqueda, filtros, edición y almacenamiento local. Importación iniciada por el usuario desde artículos de Fuji X Weekly, con revisión de los parámetros antes de guardar.
- **Captura a resolución completa:** JPEG al mayor tamaño anunciado por cada lente y copia con receta en PNG sin pérdida o JPG de calidad alta, seleccionable en Ajustes. Ambos conservan las dimensiones completas y los metadatos de receta. Conservación opcional del original.
- **Controles de cámara:** selección frontal/trasera y de lentes anunciados por Camera2, compensación de exposición, ISO según receta, cuadrícula y luz continua cuando el dispositivo la admite.
- **Retrato nativo:** extensión Bokeh del fabricante en Android 12 o posterior, cuando la cámara la anuncia.
- **Galería integrada:** álbumes por receta, zoom, navegación y compartir. Ocho marcos con ancho ajustable; texto y fecha opcionales en los estilos instantánea. Cada exportación crea una copia a resolución completa en el formato elegido.
- **Cuatro orientaciones:** interfaz vertical y horizontal, incluidas sus posiciones inversas.

## Elegir PNG o JPG

En **Ajustes → Formato de guardado**, selecciona:

- **PNG:** sin pérdida adicional al guardar el resultado de la receta; ideal para archivar o seguir editando. Los archivos suelen ser más grandes. Es la opción predeterminada.
- **JPG:** calidad 97, color 4:4:4 y menos espacio; práctico para uso diario y compartir. Añade compresión con pérdida y puede perder algo de detalle.

Los dos conservan la resolución completa. La elección se aplica a las nuevas fotos con receta y copias con marco; no convierte fotos anteriores. **Natural** conserva directamente el JPEG de la cámara. El tamaño y la velocidad dependen de cada imagen. Puedes conservar también el JPEG original con su ajuste independiente.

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

## Instalar

1. Descarga `LumaFilmCamera-1.4.1.apk` desde [Releases](https://github.com/brandonsr/LumaFilmCamera/releases/latest).
2. Abre el archivo en un dispositivo con **Android 10 o posterior** y permite la instalación desde esa aplicación si Android lo solicita.
3. Concede el permiso de cámara. Las fotos se guardan en `Pictures/Luma` mediante MediaStore, sin solicitar acceso general a las fotos del teléfono.

También puedes instalarlo por USB con Android Platform Tools:

```bash
adb install -r LumaFilmCamera-1.4.1.apk
adb shell am start -n com.luma.camera/.MainActivity
```

El APK publicado corresponde a la variante **release**, con depuración desactivada. Usa el mismo certificado de desarrollo Android que la publicación 1.4.0 y la instalación local de 1.4.1 para conservar la compatibilidad de actualización; la clave privada queda fuera del repositorio. Una instalación firmada con otro certificado no puede actualizarse directamente con este APK.

La cámara, los perfiles iniciales y los ajustes de las recetas guardadas funcionan sin conexión. Explorar Fuji X Weekly e imágenes de referencia remotas requiere internet.

## Compilar

Requisitos: **JDK 17**, Android SDK Platform **36**, Build Tools **35.0.0**, **NDK 27.2.12479018** y **CMake 3.22.1**. El wrapper de **Gradle 8.13** está incluido; Android Gradle Plugin es **8.11.1**.

```bash
git clone https://github.com/brandonsr/LumaFilmCamera.git
cd LumaFilmCamera
```

Configura `ANDROID_HOME` o crea un archivo local `local.properties` con `sdk.dir=/ruta/al/Android/Sdk`. También puedes abrir el proyecto en Android Studio y seleccionar JDK 17 como Gradle JDK.

```bash
./gradlew assembleDebug testDebugUnitTest lintDebug
```

El APK de desarrollo queda en `app/build/outputs/apk/debug/app-debug.apk`.

```bash
./gradlew assembleRelease
```

El codificador JPG se compila con **NDK 27.2.12479018 y CMake 3.22.1**, instalables desde SDK Manager de Android Studio. Incluye ARM de 32/64 bits y x86/x86_64; no necesita descargar el códec durante la compilación.

La compilación release genera `app/build/outputs/apk/release/app-release-unsigned.apk`; para distribuirla se debe alinear y firmar con una clave propia. Las claves, las herramientas locales y los archivos generados están excluidos de Git.

## Verificación

La versión 1.4.1 cuenta con **32 pruebas JVM aprobadas**, Android Lint con **0 errores y 41 advertencias** y **12 pruebas instrumentales de la variante debug aprobadas** en el Samsung SM-S931B. Se probaron la selección persistente, las ocho orientaciones EXIF, exportación y recuperación de recetas en ambos formatos, marcos, fallos de escritura, JPG de 50 MP y disparos reales consecutivos en Foto/Retrato con PNG y JPG. La variante debug está instalada por Wi-Fi; el APK instalado coincide por SHA-256 con el generado. El APK release publicado se comprueba por separado: versión, firma, arquitecturas y alineación de 16 KiB. La guía técnica conserva los resultados y el alcance de las verificaciones anteriores.

```bash
./gradlew testDebugUnitTest lintDebug

# Con un dispositivo conectado y el permiso de cámara concedido:
./gradlew connectedDebugAndroidTest
```

## Alcance y créditos

Las recetas son emulaciones visuales: no reproducen los algoritmos propietarios de Fujifilm. Los lentes disponibles, el retrato y la resolución máxima dependen de lo que exponga el fabricante mediante Camera2. La app no incluye vídeo ni RAW. PNG y JPG conservan la resolución capturada; su tamaño y tiempo de revelado dependen de la foto y el dispositivo.

JPEG mediante [libjpeg-turbo 3.1.3](https://github.com/libjpeg-turbo/libjpeg-turbo/releases/tag/3.1.3), incluido como fuente con sus licencias. This software is based in part on the work of the Independent JPEG Group.

Proyecto independiente de **Fujifilm** y **Fuji X Weekly**. Las marcas y los contenidos de las páginas consultadas pertenecen a sus titulares. Las imágenes de referencia online se consultan desde su fuente y no se incluyen en este repositorio.

Consulta la [guía técnica](docs/technical-guide.md) para conocer el motor de color, la exposición, la exportación, las limitaciones por dispositivo y la estructura del código.
