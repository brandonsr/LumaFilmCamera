package com.luma.camera;

import static org.junit.Assert.*;

import android.graphics.*;
import android.os.*;
import androidx.exifinterface.media.ExifInterface;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.security.MessageDigest;
import org.junit.Test;

public class DevelopingDeviceTest {
  private final android.app.Instrumentation instrumentation =
      InstrumentationRegistry.getInstrumentation();

  @Test
  public void fastAndBoundedPathsPreserveEveryPixelForAllEightExifOrientations() throws Exception {
    File source =
        File.createTempFile(
            "develop_source", ".jpg", instrumentation.getTargetContext().getCacheDir());
    File output =
        File.createTempFile(
            "develop_result", ".png", instrumentation.getTargetContext().getCacheDir());
    Bitmap raw = null;
    try {
      makeJpeg(source, 1103, 769);
      raw = BitmapFactory.decodeFile(source.getAbsolutePath());
      int sw = raw.getWidth(), sh = raw.getHeight();
      int[] pixels = new int[sw * sh];
      raw.getPixels(pixels, 0, sw, 0, 0, sw, sh);
      for (int orientation = 1; orientation <= 8; orientation++) {
        ExifInterface exif = new ExifInterface(source);
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, Integer.toString(orientation));
        exif.saveAttributes();
        Recipe recipe = Recipe.defaults().get(orientation % 2 == 0 ? 1 : 4);
        FilmColor color = new FilmColor(recipe);
        for (boolean fast : new boolean[] {false, true}) {
          try (OutputStream stream = new FileOutputStream(output)) {
            PhotoDeveloping.render(source, recipe, stream, "Pixel parity", text -> {}, fast);
          }
          Bitmap result = BitmapFactory.decodeFile(output.getAbsolutePath());
          try {
            int width = Orientation.swapsAxes(orientation) ? sh : sw;
            int height = Orientation.swapsAxes(orientation) ? sw : sh;
            assertEquals(width, result.getWidth());
            assertEquals(height, result.getHeight());
            int[] row = new int[width];
            for (int y = 0; y < height; y++) {
              result.getPixels(row, 0, width, 0, y, width, 1);
              for (int x = 0; x < width; x++) {
                int offset =
                    Orientation.sourceY(x, y, sw, sh, orientation) * sw
                        + Orientation.sourceX(x, y, sw, sh, orientation);
                if (row[x] != color.pixel(pixels[offset], x, y))
                  fail(
                      "Pixel changed EXIF=" + orientation + " fast=" + fast + " at " + x + "," + y);
              }
            }
          } finally {
            result.recycle();
          }
        }
      }
    } finally {
      if (raw != null) raw.recycle();
      source.delete();
      output.delete();
    }
  }

  @Test
  public void benchmarkTwelveMegapixelVerticalDeveloping() throws Exception {
    File source =
        File.createTempFile(
            "develop_benchmark", ".jpg", instrumentation.getTargetContext().getCacheDir());
    File output =
        File.createTempFile(
            "develop_benchmark", ".png", instrumentation.getTargetContext().getCacheDir());
    try {
      makeJpeg(source, 4080, 3060);
      ExifInterface exif = new ExifInterface(source);
      exif.setAttribute(ExifInterface.TAG_ORIENTATION, "6");
      exif.saveAttributes();
      byte[] referenceHash = null;
      for (boolean fast : new boolean[] {false, true}) {
        long start = SystemClock.elapsedRealtime();
        try (OutputStream stream = new FileOutputStream(output)) {
          PhotoDeveloping.render(
              source, Recipe.defaults().get(1), stream, "Benchmark", text -> {}, fast);
        }
        Bundle status = new Bundle();
        status.putString(
            "stream",
            "\n12.5 MP EXIF6 fast="
                + fast
                + " "
                + (SystemClock.elapsedRealtime() - start)
                + " ms; PNG "
                + output.length()
                + " bytes\n");
        instrumentation.sendStatus(0, status);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(output)) {
          byte[] buffer = new byte[65536];
          int n;
          while ((n = input.read(buffer)) != -1) digest.update(buffer, 0, n);
        }
        byte[] hash = digest.digest();
        if (referenceHash == null) referenceHash = hash;
        else
          assertArrayEquals(
              "Both 12.5 MP PNGs must be byte-for-byte identical", referenceHash, hash);
      }
    } finally {
      source.delete();
      output.delete();
    }
  }

  private void makeJpeg(File file, int width, int height) throws IOException {
    Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    try {
      int[] row = new int[width];
      for (int y = 0; y < height; y++) {
        for (int x = 0; x < width; x++) {
          int noise = ((x * 37 + y * 17) ^ (x * y)) & 31;
          row[x] =
              Color.rgb(
                  (x * 199 / width + noise) & 255,
                  (y * 221 / height + noise) & 255,
                  ((x + y) * 163 / (width + height) + noise) & 255);
        }
        bitmap.setPixels(row, 0, width, 0, y, width, 1);
      }
      try (OutputStream out = new FileOutputStream(file)) {
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 100, out));
      }
    } finally {
      bitmap.recycle();
    }
  }
}
