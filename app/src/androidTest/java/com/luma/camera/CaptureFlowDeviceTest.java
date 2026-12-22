package com.luma.camera;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

/** Real UI shutter, real export, and the next shutter: only test-owned photos are removed. */
public class CaptureFlowDeviceTest {
  private final android.app.Instrumentation instrumentation =
      InstrumentationRegistry.getInstrumentation();

  private Object get(Object owner, String name) throws Exception {
    Field field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(owner);
  }

  private void set(Object owner, String name, Object value) throws Exception {
    Field field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    field.set(owner, value);
  }

  private void invoke(Object owner, String name) throws Exception {
    Method method = owner.getClass().getDeclaredMethod(name);
    method.setAccessible(true);
    method.invoke(owner);
  }

  private void ui(Work work) throws Exception {
    AtomicReference<Throwable> error = new AtomicReference<>();
    instrumentation.runOnMainSync(
        () -> {
          try {
            work.run();
          } catch (Throwable t) {
            error.set(t);
          }
        });
    if (error.get() != null) throw new AssertionError(error.get());
  }

  interface Work {
    void run() throws Exception;
  }

  @Test
  public void repeatedPhotoAndPortraitShotsRestoreTheUiShutterAfterSaving() throws Exception {
    android.content.Context context = instrumentation.getTargetContext();
    RecipeStore store = new RecipeStore(context);
    PhotoFormat previousFormat = store.photoFormat();
    boolean previousHdr = store.hdr();
    store.hdr(true);
    String recipeId = "capture-flow-test-" + UUID.randomUUID();
    Set<Uri> photos = new HashSet<>();
    Activity activity =
        instrumentation.startActivitySync(
            new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      waitForShutter(activity, null);
      @SuppressWarnings("unchecked")
      List<CameraEngine.Lens> lenses = (List<CameraEngine.Lens>) get(activity, "lenses");
      for (boolean portrait : new boolean[] {false, true}) {
        CameraEngine.Lens lens =
            lenses.stream()
                .filter(
                    l ->
                        !l.front()
                            && l.physicalId() == null
                            && l.title().startsWith("Auto")
                            && (!portrait || l.supportsPortrait()))
                .findFirst()
                .orElse(null);
        if (lens == null) continue;
        ui(
            () -> {
              Recipe recipe = Recipe.defaults().get(1);
              recipe.id = recipeId;
              recipe.name = "Capture flow test";
              set(activity, "recipe", recipe);
              set(activity, "portrait", portrait);
              set(activity, "lens", lens);
              ((TextView) get(activity, "modeButton")).setText(portrait ? "Retrato ▾" : "Foto ▾");
              invoke(activity, "updateRecipe");
              invoke(activity, "openCamera");
            });
        waitForShutter(activity, null);
        assertEquals(!portrait, ((View) get(activity, "hdrButton")).isEnabled());
        for (int shot = 0; shot < 2; shot++) {
          PhotoFormat format = shot == 0 ? PhotoFormat.PNG : PhotoFormat.JPG;
          store.photoFormat(format);
          Uri previous = (Uri) get(activity, "lastPhoto");
          ui(
              () -> {
                View shutter = (View) get(activity, "shutter");
                assertTrue(shutter.isEnabled());
                assertTrue(shutter.performClick());
              });
          Uri saved = waitForShutter(activity, previous);
          assertNotNull(saved);
          photos.add(saved);
          assertNotEquals(previous, saved);
          assertEquals(format.mime, context.getContentResolver().getType(saved));
          PhotoLibrary.Photo photo =
              new PhotoLibrary(context)
                  .load().stream().filter(p -> p.uri().equals(saved)).findFirst().orElseThrow();
          assertEquals(
              "The recipe must be developed, not an original fallback",
              "photo",
              photo.metadata().kind);
          assertEquals(recipeId, photo.metadata().recipe.id);
          if (!portrait)
            assertFalse(
                "HDR or reference processing must be recorded",
                photo.metadata().processing.isEmpty());
        }
      }
      assertTrue("Photo mode must save two new photos", photos.size() >= 2);
    } finally {
      store.hdr(previousHdr);
      store.photoFormat(previousFormat);
      ui(activity::finish);
      // If an assertion interrupted a save, identify it by the unique recipe snapshot.
      for (PhotoLibrary.Photo photo : new PhotoLibrary(context).load())
        if (photo.metadata().recipe.id.equals(recipeId)) photos.add(photo.uri());
      try (PhotoCatalog catalog = new PhotoCatalog(context)) {
        for (Uri uri : photos) {
          context.getContentResolver().delete(uri, null, null);
          catalog.getWritableDatabase().delete("photos", "uri = ?", new String[] {uri.toString()});
        }
      }
    }
  }

  private Uri waitForShutter(Activity activity, Uri previous) throws Exception {
    long until = SystemClock.elapsedRealtime() + 45000;
    AtomicReference<Uri> saved = new AtomicReference<>();
    AtomicReference<Boolean> ready = new AtomicReference<>(false);
    AtomicReference<String> status = new AtomicReference<>();
    while (SystemClock.elapsedRealtime() < until) {
      ui(
          () -> {
            Uri uri = (Uri) get(activity, "lastPhoto");
            saved.set(uri);
            ready.set(
                (boolean) get(activity, "previewReady")
                    && !(boolean) get(activity, "capturing")
                    && ((View) get(activity, "shutter")).isEnabled()
                    && (previous == null || uri != null && !uri.equals(previous)));
            status.set(((TextView) get(activity, "statusLabel")).getText().toString());
          });
      if (ready.get()) return saved.get();
      SystemClock.sleep(80);
    }
    fail("Camera/export did not restore the shutter: " + status.get());
    return null;
  }
}
