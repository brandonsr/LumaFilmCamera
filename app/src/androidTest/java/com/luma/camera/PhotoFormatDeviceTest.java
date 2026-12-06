package com.luma.camera;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.View;
import android.widget.TextView;
import androidx.exifinterface.media.ExifInterface;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.lang.reflect.Method;
import java.util.*;
import org.junit.Test;

/** Synthetic, test-owned photos only. All user preferences are restored. */
public class PhotoFormatDeviceTest {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context context = instrumentation.getTargetContext();

  private File source(int w, int h) throws Exception {
    File file = File.createTempFile("format-source", ".jpg", context.getCacheDir());
    Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    try {
      Canvas canvas = new Canvas(bitmap);
      Paint p = new Paint();
      p.setShader(
          new LinearGradient(
              0,
              0,
              w,
              h,
              new int[] {0xff223b55, 0xffdaba73, 0xff384f35},
              null,
              Shader.TileMode.CLAMP));
      canvas.drawPaint(p);
      p.setShader(null);
      p.setColor(0xffd02030);
      canvas.drawRect(45, 0, 47, h, p);
      p.setColor(0xff3055dd);
      canvas.drawRect(0, 70, w, 72, p);
      try (OutputStream out = new FileOutputStream(file)) {
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 100, out));
      }
    } finally {
      bitmap.recycle();
    }
    return file;
  }

  @Test
  public void settingsSelectionPersistsAndExplainsBothFormats() throws Exception {
    RecipeStore store = new RecipeStore(context);
    PhotoFormat previous = store.photoFormat();
    Activity activity =
        instrumentation.startActivitySync(
            new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      instrumentation.runOnMainSync(
          () -> {
            try {
              Method settings = MainActivity.class.getDeclaredMethod("settings");
              settings.setAccessible(true);
              settings.invoke(activity);
              View root = activity.getWindow().getDecorView();
              TextView jpg = root.findViewWithTag("format-JPG"),
                  png = root.findViewWithTag("format-PNG");
              assertNotNull(jpg);
              assertNotNull(png);
              jpg.performClick();
              assertTrue(jpg.isSelected());
              assertFalse(png.isSelected());
              assertEquals(PhotoFormat.JPG, new RecipeStore(context).photoFormat());
              assertTrue(text(root).contains("compresión con pérdida"));
              assertTrue(text(root).contains("resolución completa"));
              png.performClick();
              assertTrue(png.isSelected());
              assertEquals(PhotoFormat.PNG, new RecipeStore(context).photoFormat());
              assertTrue(text(root).contains("Ideal para seguir editando"));
            } catch (ReflectiveOperationException e) {
              throw new AssertionError(e);
            }
          });
      instrumentation.waitForIdleSync();
      Bitmap screenshot = instrumentation.getUiAutomation().takeScreenshot();
      if (screenshot != null) {
        try (OutputStream out =
            new FileOutputStream(new File(context.getCacheDir(), "review-formats-settings.png"))) {
          screenshot.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
          screenshot.recycle();
        }
      }
    } finally {
      store.photoFormat(previous);
      instrumentation.runOnMainSync(activity::finish);
    }
  }

  private String text(View view) {
    StringBuilder out = new StringBuilder();
    if (view instanceof TextView) out.append(((TextView) view).getText());
    if (view instanceof android.view.ViewGroup) {
      android.view.ViewGroup group = (android.view.ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++)
        out.append('\n').append(text(group.getChildAt(i)));
    }
    return out.toString();
  }

  @Test
  public void jpegMatchesDevelopedPixelsForAllExifOrientationsAndBothMemoryPaths()
      throws Exception {
    File source = source(259, 173);
    File png = File.createTempFile("format-reference", ".png", context.getCacheDir());
    File jpg = File.createTempFile("format-result", ".jpg", context.getCacheDir());
    try {
      Recipe recipe = Recipe.defaults().get(1);
      for (int orientation = 1; orientation <= 8; orientation++) {
        ExifInterface exif = new ExifInterface(source);
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, Integer.toString(orientation));
        exif.saveAttributes();
        try (OutputStream out = new FileOutputStream(png)) {
          PhotoDeveloping.render(source, recipe, out, "", t -> {}, false);
        }
        Bitmap expected = BitmapFactory.decodeFile(png.getAbsolutePath());
        try {
          byte[] reference = null;
          for (boolean fast : new boolean[] {false, true}) {
            try (OutputStream out = new FileOutputStream(jpg)) {
              PhotoDeveloping.render(source, recipe, out, "", t -> {}, fast, PhotoFormat.JPG);
            }
            byte[] bytes = java.nio.file.Files.readAllBytes(jpg.toPath());
            if (reference == null) reference = bytes;
            else assertArrayEquals("Adaptive and bounded paths", reference, bytes);
            assert444(bytes);
            Bitmap actual = BitmapFactory.decodeFile(jpg.getAbsolutePath());
            try {
              assertEquals(expected.getWidth(), actual.getWidth());
              assertEquals(expected.getHeight(), actual.getHeight());
              double error = 0;
              int[] a = new int[actual.getWidth()], b = new int[a.length];
              for (int y = 0; y < actual.getHeight(); y++) {
                expected.getPixels(a, 0, a.length, 0, y, a.length, 1);
                actual.getPixels(b, 0, b.length, 0, y, b.length, 1);
                for (int x = 0; x < a.length; x++)
                  for (int shift = 0; shift <= 16; shift += 8)
                    error += Math.abs(((a[x] >> shift) & 255) - ((b[x] >> shift) & 255));
              }
              assertTrue(
                  "JPEG mean channel error " + error / (a.length * actual.getHeight() * 3),
                  error / (a.length * actual.getHeight() * 3) < 2.5);
            } finally {
              actual.recycle();
            }
          }
        } finally {
          expected.recycle();
        }
      }
    } finally {
      source.delete();
      png.delete();
      jpg.delete();
    }
  }

  private void assert444(byte[] bytes) {
    for (int i = 2; i < bytes.length - 12; ) {
      assertEquals(255, bytes[i] & 255);
      int marker = bytes[i + 1] & 255;
      int length = ((bytes[i + 2] & 255) << 8) | (bytes[i + 3] & 255);
      if (marker == 0xc0) {
        assertEquals(3, bytes[i + 9] & 255);
        for (int c = 0; c < 3; c++)
          assertEquals("Full chroma sampling", 0x11, bytes[i + 11 + c * 3] & 255);
        return;
      }
      assertNotEquals("SOF before compressed data", 0xda, marker);
      i += 2 + length;
    }
    fail("Missing JPEG frame header");
  }

  @Test
  public void bothFormatsPublishFullSizeRecipesAndFramesAndRecoverEmbeddedMetadata()
      throws Exception {
    RecipeStore store = new RecipeStore(context);
    PhotoFormat previous = store.photoFormat();
    Recipe recipe =
        new Recipe("format-test-" + UUID.randomUUID(), "Receta cálida · 日本", "Classic Chrome", "");
    Set<Uri> created = new LinkedHashSet<>();
    File file = source(481, 321);
    try {
      ExifInterface exif = new ExifInterface(file);
      exif.setAttribute(ExifInterface.TAG_ORIENTATION, "6");
      exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, "400");
      exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, "0.01");
      exif.saveAttributes();
      for (PhotoFormat format : PhotoFormat.values()) {
        store.photoFormat(format);
        PhotoExporter.Result result =
            new PhotoExporter(context).export(file, recipe, false, t -> {});
        created.add(result.photo());
        assertEquals("", result.warning());
        assertNull(result.original());
        assertEquals(321, result.width());
        assertEquals(481, result.height());
        assertEquals(format.mime, context.getContentResolver().getType(result.photo()));
        PhotoLibrary.Photo photo =
            new PhotoLibrary(context)
                .load().stream()
                    .filter(p -> p.uri().equals(result.photo()))
                    .findFirst()
                    .orElseThrow();
        assertTrue(photo.filename().endsWith(format.extension));
        assertEquals(recipe.id, photo.metadata().recipe.id);
        try (InputStream in = context.getContentResolver().openInputStream(photo.uri())) {
          Bitmap bitmap = BitmapFactory.decodeStream(in);
          assertNotNull(bitmap);
          assertEquals(321, bitmap.getWidth());
          assertEquals(481, bitmap.getHeight());
          bitmap.recycle();
        }
        if (format == PhotoFormat.JPG) {
          try (InputStream in = context.getContentResolver().openInputStream(photo.uri())) {
            ExifInterface saved = new ExifInterface(in);
            assertEquals(1, saved.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0));
            assertEquals(400, saved.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0));
            assertEquals(
                0.01, saved.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0), 0.00001);
            assertEquals(
                recipe.id,
                PhotoMetadata.decode(saved.getAttribute(ExifInterface.TAG_USER_COMMENT)).recipe.id);
          }
        }
        PhotoLibrary.Photo framed =
            new FrameExporter(context)
                .export(photo, FrameStyle.INSTANT_ROSE, 0.5f, "Luma", "2026", t -> {});
        created.add(framed.uri());
        assertEquals(format.mime, framed.mime());
        assertEquals("frame", framed.metadata().kind);
        assertTrue(framed.width() > photo.width());
        assertTrue(framed.height() > photo.height());
        // Force the gallery to recover from each file, with no index/MediaStore description.
        for (Uri uri : new Uri[] {photo.uri(), framed.uri()}) {
          try (PhotoCatalog catalog = new PhotoCatalog(context)) {
            catalog
                .getWritableDatabase()
                .delete("photos", "uri = ?", new String[] {uri.toString()});
          }
          ContentValues values = new ContentValues();
          values.putNull(MediaStore.Images.Media.DESCRIPTION);
          context.getContentResolver().update(uri, values, null, null);
          PhotoLibrary.Photo recovered =
              new PhotoLibrary(context)
                  .load().stream().filter(p -> p.uri().equals(uri)).findFirst().orElseThrow();
          assertEquals(recipe.id, recovered.metadata().recipe.id);
          assertEquals(recipe.name, recovered.metadata().recipe.name);
          assertEquals(uri.equals(framed.uri()) ? "frame" : "photo", recovered.metadata().kind);
        }
      }
      // Natural always keeps the manufacturer's original JPEG, regardless of this preference.
      store.photoFormat(PhotoFormat.PNG);
      PhotoExporter.Result natural =
          new PhotoExporter(context).export(file, Recipe.defaults().get(0), false, t -> {});
      created.add(natural.photo());
      assertEquals("image/jpeg", context.getContentResolver().getType(natural.photo()));
      assertEquals(natural.photo(), natural.original());
    } finally {
      store.photoFormat(previous);
      file.delete();
      // Include original/fallback files even if an assertion interrupted a render.
      for (PhotoLibrary.Photo photo : new PhotoLibrary(context).load())
        if (photo.metadata().recipe.id.equals(recipe.id)) created.add(photo.uri());
      try (PhotoCatalog catalog = new PhotoCatalog(context)) {
        for (Uri uri : created) {
          context.getContentResolver().delete(uri, null, null);
          catalog.getWritableDatabase().delete("photos", "uri = ?", new String[] {uri.toString()});
        }
      }
    }
  }

  @Test
  public void fiftyMegapixelJpegUsesBoundedMemoryAndKeepsExactDimensions() throws Exception {
    File file = File.createTempFile("format-large", ".jpg", context.getCacheDir());
    int w = 8193, h = 6145;
    int[] row = new int[w];
    for (int x = 0; x < w; x++) row[x] = Color.rgb(20 + x * 200 / w, 90, 180 - x * 120 / w);
    long before = Debug.getNativeHeapAllocatedSize(), peak = before;
    long start = SystemClock.elapsedRealtime();
    try {
      try (RgbWriter writer =
          RgbWriter.create(new FileOutputStream(file), w, h, "", PhotoFormat.JPG)) {
        for (int y = 0; y < h; y++) {
          writer.writeRow(row);
          if (y % 256 == 0) peak = Math.max(peak, Debug.getNativeHeapAllocatedSize());
        }
      }
      BitmapFactory.Options bounds = new BitmapFactory.Options();
      bounds.inJustDecodeBounds = true;
      BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
      assertEquals(w, bounds.outWidth);
      assertEquals(h, bounds.outHeight);
      assertTrue(
          "Encoder native heap growth " + (peak - before), peak - before < 32L * 1024 * 1024);
      Bundle status = new Bundle();
      status.putString(
          "stream",
          "\n50.3 MP JPG: "
              + (SystemClock.elapsedRealtime() - start)
              + " ms, native heap growth "
              + (peak - before)
              + " bytes, file "
              + file.length()
              + " bytes\n");
      instrumentation.sendStatus(0, status);
    } finally {
      file.delete();
    }
  }

  @Test
  public void jpegWriteFailuresAndIncompleteImagesAreReported() throws Exception {
    try {
      try (RgbWriter writer =
          RgbWriter.create(new ByteArrayOutputStream(), 31, 21, "", PhotoFormat.JPG)) {
        writer.writeRow(new int[31]);
      }
      fail("Incomplete images must fail");
    } catch (IOException expected) {
      assertTrue(expected.getMessage().contains("Incomplete"));
    }
    try {
      OutputStream broken =
          new OutputStream() {
            public void write(int b) throws IOException {
              throw new IOException("Storage failure");
            }
          };
      try (RgbWriter writer = RgbWriter.create(broken, 31, 21, "", PhotoFormat.JPG)) {
        for (int y = 0; y < 21; y++) writer.writeRow(new int[31]);
      }
      fail("Storage failure must propagate");
    } catch (IOException expected) {
      assertEquals("Storage failure", expected.getMessage());
    }
  }
}
