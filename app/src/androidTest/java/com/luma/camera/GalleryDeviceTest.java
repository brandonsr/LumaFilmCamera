package com.luma.camera;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.*;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.View;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Uses only synthetic test pictures. Existing user photographs are never modified. */
public class GalleryDeviceTest {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context context = instrumentation.getTargetContext();
  private PhotoFormat previousFormat;

  @Before
  public void useLosslessFormatForPixelAssertions() {
    RecipeStore store = new RecipeStore(context);
    previousFormat = store.photoFormat();
    store.photoFormat(PhotoFormat.PNG);
  }

  private final List<Uri> created = new ArrayList<>();
  private final Recipe recipe =
      new Recipe(
          "test-gallery-" + UUID.randomUUID(),
          "Prueba de galería",
          "Classic Chrome",
          "Imagen sintética de prueba");

  private Bitmap sample(int w, int h) {
    Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    int[] row = new int[w];
    for (int y = 0; y < h; y++) {
      for (int x = 0; x < w; x++)
        row[x] = 0xff000000 | ((x * 17 & 255) << 16) | ((y * 23 & 255) << 8) | ((x + y) * 7 & 255);
      bitmap.setPixels(row, 0, w, 0, y, w, 1);
    }
    return bitmap;
  }

  private PhotoLibrary.Photo fixture(String name, Bitmap bitmap, boolean jpeg, String description)
      throws Exception {
    ContentValues values = new ContentValues();
    values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
    values.put(MediaStore.Images.Media.MIME_TYPE, jpeg ? "image/jpeg" : "image/png");
    values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Luma");
    values.put(MediaStore.Images.Media.IS_PENDING, 1);
    values.put(MediaStore.Images.Media.WIDTH, bitmap.getWidth());
    values.put(MediaStore.Images.Media.HEIGHT, bitmap.getHeight());
    Uri uri =
        context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
    assertNotNull(uri);
    created.add(uri);
    try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
      if (jpeg) assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 100, out));
      else
        try (PngWriter png =
            new PngWriter(out, bitmap.getWidth(), bitmap.getHeight(), description)) {
          int[] row = new int[bitmap.getWidth()];
          for (int y = 0; y < bitmap.getHeight(); y++) {
            bitmap.getPixels(row, 0, row.length, 0, y, row.length, 1);
            png.writeRow(row);
          }
        }
    }
    values.clear();
    values.put(MediaStore.Images.Media.IS_PENDING, 0);
    context.getContentResolver().update(uri, values, null, null);
    return new PhotoLibrary.Photo(
        uri,
        name,
        jpeg ? "image/jpeg" : "image/png",
        bitmap.getWidth(),
        bitmap.getHeight(),
        System.currentTimeMillis(),
        new PhotoMetadata(recipe, jpeg ? "original" : "photo", "", "", System.currentTimeMillis()));
  }

  @After
  public void cleanup() {
    if (previousFormat != null) new RecipeStore(context).photoFormat(previousFormat);
    try {
      for (PhotoLibrary.Photo photo : new PhotoLibrary(context).load())
        if (photo.metadata().recipe.id.equals(recipe.id) && !created.contains(photo.uri()))
          created.add(photo.uri());
    } catch (Exception ignored) {
    }
    try (PhotoCatalog catalog = new PhotoCatalog(context)) {
      for (Uri uri : created) {
        context.getContentResolver().delete(uri, null, null);
        catalog.getWritableDatabase().delete("photos", "uri = ?", new String[] {uri.toString()});
      }
    }
    new RecipeStore(context).delete(recipe.id);
  }

  @Test
  public void jpegExifOrientationIsPreservedInsideFrames() throws Exception {
    Bitmap source = sample(97, 61);
    PhotoLibrary.Photo photo =
        fixture("LUMA_TEST_" + UUID.randomUUID() + "_original.jpg", source, true, "");
    source.recycle();
    for (int orientation = 1; orientation <= 8; orientation++) {
      try (android.os.ParcelFileDescriptor fd =
          context.getContentResolver().openFileDescriptor(photo.uri(), "rw")) {
        androidx.exifinterface.media.ExifInterface exif =
            new androidx.exifinterface.media.ExifInterface(fd.getFileDescriptor());
        exif.setAttribute(
            androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
            Integer.toString(orientation));
        exif.saveAttributes();
      }
      Bitmap expected =
          ImageDecoder.decodeBitmap(
              ImageDecoder.createSource(context.getContentResolver(), photo.uri()),
              (decoder, info, s) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
              });
      PhotoLibrary.Photo framed =
          new FrameExporter(context)
              .export(photo, FrameStyle.INSTANT_WHITE, 1, "", "", message -> {});
      created.add(framed.uri());
      Bitmap result =
          ImageDecoder.decodeBitmap(
              ImageDecoder.createSource(context.getContentResolver(), framed.uri()),
              (decoder, info, s) -> decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE));
      FrameStyle.Layout l =
          FrameStyle.INSTANT_WHITE.layout(expected.getWidth(), expected.getHeight(), 1);
      assertEquals(l.width(), result.getWidth());
      assertEquals(l.height(), result.getHeight());
      for (int y = 0; y < expected.getHeight(); y++)
        for (int x = 0; x < expected.getWidth(); x++)
          assertEquals(
              "EXIF " + orientation,
              expected.getPixel(x, y),
              result.getPixel(l.left() + x, l.top() + y));
      expected.recycle();
      result.recycle();
    }
  }

  @Test
  public void allEightFramesKeepEveryPhotoPixelAndRecipe() throws Exception {
    Bitmap source = sample(97, 61);
    PhotoMetadata metadata = new PhotoMetadata(recipe, "photo", "", "", System.currentTimeMillis());
    PhotoLibrary.Photo photo =
        fixture("LUMA_TEST_" + UUID.randomUUID() + ".png", source, false, metadata.encode());
    for (FrameStyle style : FrameStyle.values()) {
      PhotoLibrary.Photo framed =
          new FrameExporter(context).export(photo, style, 1, "", "", message -> {});
      created.add(framed.uri());
      Bitmap image =
          ImageDecoder.decodeBitmap(
              ImageDecoder.createSource(context.getContentResolver(), framed.uri()),
              (decoder, info, s) -> decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE));
      FrameStyle.Layout layout = style.layout(97, 61, 1);
      assertEquals(layout.width(), image.getWidth());
      assertEquals(layout.height(), image.getHeight());
      for (int y = 0; y < 61; y++)
        for (int x = 0; x < 97; x++)
          assertEquals(
              "Photo pixels: " + style,
              source.getPixel(x, y),
              image.getPixel(x + layout.left(), y + layout.top()));
      assertEquals(recipe.id, framed.metadata().recipe.id);
      assertEquals("frame", framed.metadata().kind);
      image.recycle();
    }
    List<PhotoLibrary.Photo> library = new PhotoLibrary(context).load();
    PhotoLibrary.Album album =
        PhotoLibrary.albums(library).stream()
            .filter(a -> a.id().equals(recipe.id))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Recipe album missing"));
    assertEquals(9, album.photos().size());
    Bitmap unchanged =
        ImageDecoder.decodeBitmap(
            ImageDecoder.createSource(context.getContentResolver(), photo.uri()),
            (decoder, info, s) -> decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE));
    for (int y = 0; y < 61; y++)
      for (int x = 0; x < 97; x++) assertEquals(source.getPixel(x, y), unchanged.getPixel(x, y));
    source.recycle();
    unchanged.recycle();
  }

  @Test
  public void legacyPngAndOriginalAreGroupedAfterRecipeWasDeleted() throws Exception {
    Bitmap source = sample(80, 60);
    String stamp =
        "20990101_120000_" + String.format(Locale.US, "%03d", new Random().nextInt(1000));
    new RecipeStore(context).save(recipe);
    new RecipeStore(context).delete(recipe.id);
    PhotoLibrary.Photo png =
        fixture(
            "LUMA_" + stamp + "_legacy.png",
            source,
            false,
            "Luma Camera · " + recipe.name + "\n" + recipe.toJson() + "\nISO: 100");
    PhotoLibrary.Photo jpeg = fixture("LUMA_" + stamp + "_original.jpg", source, true, "");
    List<PhotoLibrary.Photo> library = new PhotoLibrary(context).load();
    for (Uri uri : Arrays.asList(png.uri(), jpeg.uri())) {
      PhotoLibrary.Photo found =
          library.stream()
              .filter(p -> p.uri().equals(uri))
              .findFirst()
              .orElseThrow(() -> new AssertionError("Photo missing"));
      assertEquals(recipe.id, found.metadata().recipe.id);
      assertEquals(recipe.name, found.metadata().recipe.name);
      if (uri.equals(jpeg.uri())) assertEquals("original", found.metadata().kind);
    }
    source.recycle();
  }

  @Test
  public void editorWorksAfterCachedPreviewAndRotationAndSavesANewCopy() throws Exception {
    Bitmap source = sample(320, 200);
    PhotoLibrary.Photo photo =
        fixture(
            "LUMA_TEST_" + UUID.randomUUID() + ".png",
            source,
            false,
            new PhotoMetadata(recipe, "photo", "", "", System.currentTimeMillis()).encode());
    source.recycle();
    Intent intent =
        new Intent(context, GalleryActivity.class)
            .putExtra("photo", photo.uri().toString())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    Activity activity = instrumentation.startActivitySync(intent);
    try {
      waitUntil(() -> "photo".equals(field(activity, "mode")));
      onMain(() -> invoke(activity, "showEditor"));
      waitUntil(
          () -> {
            Object button = field(activity, "saveButton");
            return button != null && ((View) button).isEnabled();
          });
      onMain(() -> invoke(activity, "showPhoto"));
      onMain(() -> invoke(activity, "showEditor"));
      waitUntil(() -> ((View) field(activity, "saveButton")).isEnabled());
      onMain(
          () -> {
            ((View) field(activity, "root")).findViewWithTag("frame-INSTANT_ROSE").performClick();
            ((EditText) field(activity, "captionField")).setText("Un buen día");
            ((Switch) field(activity, "dateSwitch")).setChecked(true);
            activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
          });
      SystemClock.sleep(700);
      instrumentation.waitForIdleSync();
      onMain(
          () -> {
            View preview = (View) field(activity, "framePreview"),
                options = (View) field(activity, "editorOptions");
            Rect p = new Rect(), o = new Rect();
            assertTrue(preview.getGlobalVisibleRect(p));
            assertTrue(options.getGlobalVisibleRect(o));
            assertFalse(Rect.intersects(p, o));
            ((View) field(activity, "saveButton")).performClick();
          });
      waitUntil(
          () ->
              "photo".equals(field(activity, "mode"))
                  && !photo.uri().toString().equals(field(activity, "selectedUri")));
      Uri result = Uri.parse((String) field(activity, "selectedUri"));
      created.add(result);
      PhotoLibrary.Photo saved =
          new PhotoLibrary(context)
              .load().stream()
                  .filter(p -> p.uri().equals(result))
                  .findFirst()
                  .orElseThrow(() -> new AssertionError("Saved copy missing"));
      assertEquals("INSTANT_ROSE", saved.metadata().frame);
      assertEquals(recipe.id, saved.metadata().recipe.id);
      try (InputStream in = context.getContentResolver().openInputStream(photo.uri())) {
        assertNotNull("Original remains readable", in);
      }
    } finally {
      instrumentation.runOnMainSync(activity::finish);
    }
  }

  private interface Action {
    void run() throws Exception;
  }

  private interface Condition {
    boolean get() throws Exception;
  }

  private Object field(Object owner, String name) throws Exception {
    Field field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(owner);
  }

  private void invoke(Object owner, String name) throws Exception {
    Method method = owner.getClass().getDeclaredMethod(name);
    method.setAccessible(true);
    method.invoke(owner);
  }

  private void onMain(Action action) throws Exception {
    AtomicReference<Throwable> error = new AtomicReference<>();
    instrumentation.runOnMainSync(
        () -> {
          try {
            action.run();
          } catch (Throwable e) {
            error.set(e);
          }
        });
    if (error.get() != null) throw new AssertionError(error.get());
  }

  private void waitUntil(Condition condition) throws Exception {
    for (int i = 0; i < 80; i++) {
      AtomicReference<Boolean> value = new AtomicReference<>(false);
      onMain(() -> value.set(condition.get()));
      if (value.get()) return;
      SystemClock.sleep(100);
    }
    fail("Timed out waiting for gallery state");
  }
}
