package com.luma.camera;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;

/** Keep the recipe inside the JPG too; never copy stale orientation or embedded thumbnails. */
final class JpegMetadata {
  private static final String[] CAMERA_TAGS = {
    ExifInterface.TAG_MAKE,
    ExifInterface.TAG_MODEL,
    ExifInterface.TAG_DATETIME,
    ExifInterface.TAG_DATETIME_ORIGINAL,
    ExifInterface.TAG_DATETIME_DIGITIZED,
    ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
    ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
    ExifInterface.TAG_EXPOSURE_TIME,
    ExifInterface.TAG_F_NUMBER,
    ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
    ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
    ExifInterface.TAG_FOCAL_LENGTH,
    ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
    ExifInterface.TAG_LENS_MODEL,
    ExifInterface.TAG_FLASH,
    ExifInterface.TAG_WHITE_BALANCE,
    ExifInterface.TAG_EXPOSURE_PROGRAM,
    ExifInterface.TAG_METERING_MODE
  };

  static void write(
      Context context, Uri uri, ExifInterface source, PhotoMetadata metadata, int width, int height)
      throws IOException {
    try (ParcelFileDescriptor file = context.getContentResolver().openFileDescriptor(uri, "rw")) {
      if (file == null) throw new IOException("No se pudo escribir el EXIF del JPG");
      ExifInterface exif = new ExifInterface(file.getFileDescriptor());
      if (source != null)
        for (String tag : CAMERA_TAGS) {
          String value = source.getAttribute(tag);
          if (value != null) exif.setAttribute(tag, value);
        }
      exif.setAttribute(ExifInterface.TAG_ORIENTATION, "1");
      exif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, Integer.toString(width));
      exif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, Integer.toString(height));
      exif.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, Integer.toString(width));
      exif.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, Integer.toString(height));
      exif.setAttribute(ExifInterface.TAG_COLOR_SPACE, "1");
      exif.setAttribute(ExifInterface.TAG_SOFTWARE, "Luma Camera");
      // ASCII JSON escapes preserve every recipe name on EXIF readers with ASCII UserComment.
      StringBuilder json = new StringBuilder();
      for (char c : metadata.encode().toCharArray()) {
        if (c > 127) json.append(String.format(java.util.Locale.US, "\\u%04x", (int) c));
        else json.append(c);
      }
      exif.setAttribute(ExifInterface.TAG_USER_COMMENT, json.toString());
      exif.saveAttributes();
    }
  }
}
