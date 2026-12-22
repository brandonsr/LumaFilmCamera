package com.luma.camera;

import android.graphics.*;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Decode once when memory permits; larger bounded regions otherwise. Never downsample. */
final class PhotoDeveloping {
  static void render(
      File jpeg,
      Recipe recipe,
      OutputStream output,
      String metadata,
      PhotoExporter.Progress progress,
      boolean fast)
      throws Exception {
    render(jpeg, recipe, output, metadata, progress, fast, PhotoFormat.PNG);
  }

  static void render(
      File jpeg,
      Recipe recipe,
      OutputStream output,
      String metadata,
      PhotoExporter.Progress progress,
      boolean fast,
      PhotoFormat format)
      throws Exception {
    render(jpeg, recipe, output, metadata, progress, fast, format, 0);
  }

  static void render(
      File jpeg,
      Recipe recipe,
      OutputStream output,
      String metadata,
      PhotoExporter.Progress progress,
      boolean fast,
      PhotoFormat format,
      double shadowLift)
      throws Exception {
    int orientation =
        new ExifInterface(jpeg.getAbsolutePath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inSampleSize = 1;
    options.inPreferredConfig = Bitmap.Config.ARGB_8888;
    options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB);
    BitmapRegionDecoder decoder = BitmapRegionDecoder.newInstance(jpeg.getAbsolutePath(), false);
    if (decoder == null) throw new IOException("No se pudo decodificar el JPEG");
    Bitmap full = null;
    ExecutorService pool = null;
    try {
      int sw = decoder.getWidth(), sh = decoder.getHeight();
      int width = Orientation.swapsAxes(orientation) ? sh : sw;
      int height = Orientation.swapsAxes(orientation) ? sw : sh;
      Runtime runtime = Runtime.getRuntime();
      long available = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory());
      // Leave room for the GL preview, gallery caches, decoding scratch space and row batches.
      long imageBytes = (long) sw * sh * 4;
      if (fast && imageBytes <= Math.min(runtime.maxMemory() / 3, available - 64L * 1024 * 1024)) {
        try {
          full = BitmapFactory.decodeFile(jpeg.getAbsolutePath(), options);
        } catch (OutOfMemoryError ignored) {
          /* The region path keeps every source pixel. */
        }
      }
      int blockRows = fast ? Math.max(32, Math.min(512, 2097152 / Math.max(sw, sh))) : 32;
      int workers = fast ? Math.min(4, Math.max(1, runtime.availableProcessors() - 1)) : 1;
      if (workers > 1) pool = Executors.newFixedThreadPool(workers);
      FilmColor color = new FilmColor(recipe);
      int[] row = new int[width];
      try (RgbWriter png = RgbWriter.create(output, width, height, metadata, format)) {
        for (int y0 = 0; y0 < height; y0 += blockRows) {
          int count = Math.min(blockRows, height - y0);
          int ax = Orientation.sourceX(0, y0, sw, sh, orientation);
          int ay = Orientation.sourceY(0, y0, sw, sh, orientation);
          int bx = Orientation.sourceX(width - 1, y0 + count - 1, sw, sh, orientation);
          int by = Orientation.sourceY(width - 1, y0 + count - 1, sw, sh, orientation);
          Rect rect =
              new Rect(
                  Orientation.regionStart(Math.min(ax, bx)),
                  Orientation.regionStart(Math.min(ay, by)),
                  Orientation.regionEnd(Math.max(ax, bx), sw),
                  Orientation.regionEnd(Math.max(ay, by), sh));
          Bitmap tile = full == null ? decoder.decodeRegion(rect, options) : full;
          if (tile == null) throw new IOException("No se pudo leer una región de la imagen");
          int tw = rect.width();
          int[] pixels;
          try {
            pixels = new int[tw * rect.height()];
            tile.getPixels(
                pixels,
                0,
                tw,
                full == null ? 0 : rect.left,
                full == null ? 0 : rect.top,
                tw,
                rect.height());
          } finally {
            if (full == null) tile.recycle();
          }
          int[] developed = new int[width * count];
          List<Future<?>> tasks = new ArrayList<>();
          final int first = y0;
          for (int worker = 0; worker < workers; worker++) {
            final int begin = worker * count / workers, end = (worker + 1) * count / workers;
            Runnable work =
                () -> {
                  for (int dy = begin; dy < end; dy++) {
                    int y = first + dy;
                    int sx = Orientation.sourceX(0, y, sw, sh, orientation) - rect.left;
                    int sy = Orientation.sourceY(0, y, sw, sh, orientation) - rect.top;
                    int step =
                        Orientation.swapsAxes(orientation)
                            ? (orientation == 6 || orientation == 7 ? -tw : tw)
                            : (orientation == 2 || orientation == 3 ? -1 : 1);
                    int offset = sy * tw + sx;
                    for (int x = 0; x < width; x++, offset += step)
                      developed[dy * width + x] =
                          color.pixel(HdrMath.referenceTone(pixels[offset], shadowLift), x, y);
                  }
                };
            if (pool == null) work.run();
            else tasks.add(pool.submit(work));
          }
          for (Future<?> task : tasks) task.get();
          for (int dy = 0; dy < count; dy++) {
            System.arraycopy(developed, dy * width, row, 0, width);
            png.writeRow(row);
          }
          progress.update(
              "Revelando · " + (100 * (y0 + count) / height) + "% · " + width + " × " + height);
        }
      }
    } finally {
      if (pool != null) {
        pool.shutdown();
        // Keep task arrays alive until any remaining workers complete after a failure.
        if (!pool.awaitTermination(30, TimeUnit.SECONDS)) pool.shutdownNow();
      }
      if (full != null) full.recycle();
      decoder.recycle();
    }
  }
}
