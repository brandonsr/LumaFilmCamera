package com.luma.camera;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;

/** Bounded-memory access to upright JPEG or PNG rows without reducing dimensions. */
final class UprightRegionReader implements Closeable {
  private final ParcelFileDescriptor descriptor;
  private final BitmapRegionDecoder decoder;
  private final int orientation, sw, sh;
  final int width, height;

  UprightRegionReader(Context context, Uri uri) throws IOException {
    int o = 1;
    try (InputStream in = context.getContentResolver().openInputStream(uri)) {
      if (in != null) o = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
    }
    orientation = o;
    descriptor = context.getContentResolver().openFileDescriptor(uri, "r");
    if (descriptor == null) throw new IOException("No se pudo abrir la fotografía");
    BitmapRegionDecoder opened;
    try {
      opened = BitmapRegionDecoder.newInstance(descriptor.getFileDescriptor(), false);
    } catch (IOException | RuntimeException e) {
      descriptor.close();
      throw e;
    }
    if (opened == null) {
      descriptor.close();
      throw new IOException("No se pudo leer la fotografía");
    }
    decoder = opened;
    sw = decoder.getWidth();
    sh = decoder.getHeight();
    width = Orientation.swapsAxes(orientation) ? sh : sw;
    height = Orientation.swapsAxes(orientation) ? sw : sh;
  }

  int[] rows(int y0, int count) throws IOException {
    int ax = Orientation.sourceX(0, y0, sw, sh, orientation),
        ay = Orientation.sourceY(0, y0, sw, sh, orientation);
    int bx = Orientation.sourceX(width - 1, y0 + count - 1, sw, sh, orientation),
        by = Orientation.sourceY(width - 1, y0 + count - 1, sw, sh, orientation);
    Rect region =
        new Rect(
            Orientation.regionStart(Math.min(ax, bx)),
            Orientation.regionStart(Math.min(ay, by)),
            Orientation.regionEnd(Math.max(ax, bx), sw),
            Orientation.regionEnd(Math.max(ay, by), sh));
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inSampleSize = 1;
    options.inPreferredConfig = Bitmap.Config.ARGB_8888;
    options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB);
    Bitmap tile = decoder.decodeRegion(region, options);
    if (tile == null) throw new IOException("No se pudo leer una región de la foto");
    int tw = tile.getWidth();
    int[] pixels = new int[tw * tile.getHeight()];
    try {
      tile.getPixels(pixels, 0, tw, 0, 0, tw, tile.getHeight());
    } finally {
      tile.recycle();
    }
    int[] upright = new int[width * count];
    for (int y = 0; y < count; y++)
      for (int x = 0; x < width; x++) {
        int sx = Orientation.sourceX(x, y + y0, sw, sh, orientation) - region.left;
        int sy = Orientation.sourceY(x, y + y0, sw, sh, orientation) - region.top;
        upright[y * width + x] = pixels[sy * tw + sx];
      }
    return upright;
  }

  @Override
  public void close() throws IOException {
    decoder.recycle();
    descriptor.close();
  }
}
