# Luma Film Camera

Cámara nativa para Android con recetas de color inspiradas en película, vista previa en tiempo real y exportación a resolución completa. Interfaz en español, biblioteca de recetas y galería con marcos de estilo instantánea.

**Android 10+ · Java 17 · Camera2 · OpenGL ES 2.0 · Versión 1.4.0**

[Descargar APK](https://github.com/brandonsr/LumaFilmCamera/releases/latest) · [Notas de la versión](https://github.com/brandonsr/LumaFilmCamera/releases/tag/v1.4.0) · [Guía técnica](docs/technical-guide.md)

## Capturas reales

Capturas originales de **Luma Camera 1.4.0 ejecutándose en un Samsung SM-S931B**, tomadas el 6 de diciembre de 2026. Los archivos están incluidos en el repositorio, sin recrear la interfaz ni modificar las capturas. Las miniaturas de los perfiles iniciales son ilustraciones de la propia app; el visor y el editor de marcos muestran una ilustración de prueba, no una fotografía tomada con la cámara.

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
    <th>Visor de galería</th>
    <th>Editor de marcos</th>
    <th>Ajustes</th>
  </tr>
  <tr>
    <td><img src="docs/screenshots/photo.png" width="260" alt="Visor interno mostrando una ilustración de prueba y accesos a marcos y compartir"></td>
    <td><img src="docs/screenshots/frames.png" width="260" alt="Editor de marcos con instantánea rosa, ancho, texto opcional y fecha"></td>
    <td><img src="docs/screenshots/settings.png" width="260" alt="Ajustes de conservación del JPEG original e información de cámaras disponibles"></td>
  </tr>
</table>

La cámara también adapta sus controles a la orientación horizontal:

<img src="docs/screenshots/camera-landscape.png" width="960" alt="Luma en horizontal con vista previa a la izquierda y controles de cámara a la derecha">

## Funciones

- **Color en tiempo real:** LUT 3D de 33³ muestras, trece bases emuladas, ajustes de balance de blancos, luces, sombras, color y grano. El perfil Natural conserva el color original.
- **Recetas personales:** seis perfiles iniciales, búsqueda, filtros, edición y almacenamiento local. Importación iniciada por el usuario desde artículos de Fuji X Weekly, con revisión de los parámetros antes de guardar.
- **Captura a resolución completa:** JPEG al mayor tamaño anunciado por cada lente y copia con receta en PNG RGB sin pérdida. Conservación opcional del original y metadatos de receta en el PNG.
- **Controles de cámara:** selección frontal/trasera y de lentes anunciados por Camera2, compensación de exposición, ISO según receta, cuadrícula y luz continua cuando el dispositivo la admite.
- **Retrato nativo:** extensión Bokeh del fabricante en Android 12 o posterior, cuando la cámara la anuncia.
- **Galería integrada:** álbumes por receta, zoom, navegación y compartir. Ocho marcos con ancho ajustable; texto y fecha opcionales en los estilos instantánea. Cada exportación crea una copia y conserva todos los píxeles de la foto.
- **Cuatro orientaciones:** interfaz vertical y horizontal, incluidas sus posiciones inversas.

## Instalar

1. Descarga `LumaFilmCamera-1.4.0.apk` desde [Releases](https://github.com/brandonsr/LumaFilmCamera/releases/latest).
2. Abre el archivo en un dispositivo con **Android 10 o posterior** y permite la instalación desde esa aplicación si Android lo solicita.
3. Concede el permiso de cámara. Las fotos se guardan en `Pictures/Luma` mediante MediaStore, sin solicitar acceso general a las fotos del teléfono.

También puedes instalarlo por USB con Android Platform Tools:

```bash
adb install -r LumaFilmCamera-1.4.0.apk
adb shell am start -n com.luma.camera/.MainActivity
```

El APK publicado corresponde a la variante **release**, con depuración desactivada. Usa el mismo certificado de desarrollo Android que la instalación local de 1.4.0 para conservar la compatibilidad de actualización; la clave privada queda fuera del repositorio. Una instalación firmada con otro certificado no puede actualizarse directamente con este APK.

La cámara, los perfiles iniciales y los ajustes de las recetas guardadas funcionan sin conexión. Explorar Fuji X Weekly e imágenes de referencia remotas requiere internet.

## Compilar

Requisitos: **JDK 17**, Android SDK Platform **36** y Build Tools **35.0.0**. El wrapper de **Gradle 8.13** está incluido; Android Gradle Plugin es **8.11.1**.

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

La compilación release genera `app/build/outputs/apk/release/app-release-unsigned.apk`; para distribuirla se debe alinear y firmar con una clave propia. Las claves, las herramientas locales y los archivos generados están excluidos de Git.

## Verificación

La versión 1.4.0 cuenta con **32 pruebas JVM aprobadas** y Android Lint con **0 errores y 41 advertencias**. En el Samsung SM-S931B se aprobaron siete pruebas instrumentales de la variante debug sobre navegación de recetas, rotación, galería, marcos y disparos consecutivos. La guía técnica conserva los resultados y el alcance de las verificaciones anteriores.

```bash
./gradlew testDebugUnitTest lintDebug

# Con un dispositivo conectado y el permiso de cámara concedido:
./gradlew connectedDebugAndroidTest
```

## Alcance y créditos

Las recetas son emulaciones visuales: no reproducen los algoritmos propietarios de Fujifilm. Los lentes disponibles, el retrato y la resolución máxima dependen de lo que exponga el fabricante mediante Camera2. La app no incluye vídeo ni RAW. El PNG conserva la resolución capturada; su tamaño y tiempo de revelado dependen de la foto y el dispositivo.

Proyecto independiente de **Fujifilm** y **Fuji X Weekly**. Las marcas y los contenidos de las páginas consultadas pertenecen a sus titulares. Las imágenes de referencia online se consultan desde su fuente y no se incluyen en este repositorio.

Consulta la [guía técnica](docs/technical-guide.md) para conocer el motor de color, la exposición, la exportación, las limitaciones por dispositivo y la estructura del código.
