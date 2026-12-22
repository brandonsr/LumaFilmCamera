package com.luma.camera;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.provider.MediaStore;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

final class FrameExporter {
  private final Context context;

  FrameExporter(Context context) {
    this.context = context.getApplicationContext();
  }

  PhotoLibrary.Photo export(
      PhotoLibrary.Photo source,
      FrameStyle style,
      float amount,
      String caption,
      String date,
      PhotoExporter.Progress progress)
      throws IOException {
    PhotoFormat format = new RecipeStore(context).photoFormat();
    Uri output = null;
    try (UprightRegionReader image = new UprightRegionReader(context, source.uri())) {
      FrameStyle.Layout layout = style.layout(image.width, image.height, amount);
      PhotoMetadata metadata =
          new PhotoMetadata(
              source.metadata().recipe,
              "frame",
              style.name(),
              source.uri().toString(),
              source.metadata().capturedAt > 0 ? source.metadata().capturedAt : source.added(),
              source.metadata().processing);
      String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
      String name =
          "LUMA_" + stamp + "_frame_" + style.name().toLowerCase(Locale.ROOT) + format.extension;
      ContentValues values = new ContentValues();
      values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
      values.put(MediaStore.Images.Media.MIME_TYPE, format.mime);
      values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Luma");
      values.put(MediaStore.Images.Media.IS_PENDING, 1);
      values.put(MediaStore.Images.Media.WIDTH, layout.width());
      values.put(MediaStore.Images.Media.HEIGHT, layout.height());
      values.put(MediaStore.Images.Media.DESCRIPTION, metadata.encode());
      output =
          context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
      if (output == null) throw new IOException("No se pudo crear la copia con marco");
      OutputStream stream = context.getContentResolver().openOutputStream(output);
      if (stream == null) throw new IOException("No se pudo guardar la copia");
      FrameRenderer renderer = new FrameRenderer();
      try (OutputStream owned = stream;
          RgbWriter png =
              RgbWriter.create(owned, layout.width(), layout.height(), metadata.encode(), format)) {
        int[] row = new int[layout.width()];
        for (int y0 = 0; y0 < layout.height(); y0 += 32) {
          int count = Math.min(32, layout.height() - y0);
          Bitmap tile = Bitmap.createBitmap(layout.width(), count, Bitmap.Config.ARGB_8888);
          try {
            Canvas canvas = new Canvas(tile);
            canvas.translate(0, -y0);
            renderer.background(canvas, style, layout);
            int first = Math.max(y0, layout.top()),
                last = Math.min(y0 + count, layout.top() + image.height);
            if (last > first) {
              int[] pixels = image.rows(first - layout.top(), last - first);
              tile.setPixels(
                  pixels, 0, image.width, layout.left(), first - y0, image.width, last - first);
            }
            renderer.lettering(canvas, style, layout, caption, date);
            for (int y = 0; y < count; y++) {
              tile.getPixels(row, 0, layout.width(), 0, y, layout.width(), 1);
              png.writeRow(row);
            }
          } finally {
            tile.recycle();
          }
          if (y0 % 256 == 0)
            progress.update("Guardando marco · " + (100 * y0 / layout.height()) + "%");
        }
      }
      if (format == PhotoFormat.JPG)
        JpegMetadata.write(context, output, null, metadata, layout.width(), layout.height());
      ContentValues ready = new ContentValues();
      ready.put(MediaStore.Images.Media.IS_PENDING, 0);
      context.getContentResolver().update(output, ready, null, null);
      PhotoCatalog.remember(context, output, metadata);
      return new PhotoLibrary.Photo(
          output,
          name,
          format.mime,
          layout.width(),
          layout.height(),
          System.currentTimeMillis(),
          metadata);
    } catch (IOException | RuntimeException | OutOfMemoryError e) {
      if (output != null) context.getContentResolver().delete(output, null, null);
      if (e instanceof IOException) throw (IOException) e;
      throw new IOException("No se pudo crear el marco. La foto original se conserva.", e);
    }
  }
}
