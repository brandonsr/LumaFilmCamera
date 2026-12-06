package com.luma.camera;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.*;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.lang.reflect.*;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

/**
 * Exercises the redesigned navigation and saves local review images, without keeping test photos.
 */
public class UiFlowDeviceTest {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context context = instrumentation.getTargetContext();

  @Test
  public void recipeSearchApplyAndVisualFramePickerRemainUsable() throws Exception {
    RecipeStore store = new RecipeStore(context);
    String selected = store.selected();
    Activity activity =
        instrumentation.startActivitySync(
            new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    Uri fixture = null;
    Activity gallery = null;
    try {
      waitFor(() -> (boolean) get(activity, "previewReady"));
      shot("camera");
      ui(
          () -> {
            Object guide = get(activity, "grid");
            boolean before = (boolean) get(guide, "visible");
            View toggle = findDescription((View) get(activity, "cameraFooter"), "Cuadrícula");
            assertNotNull(toggle);
            toggle.performClick();
            assertEquals(!before, get(guide, "visible"));
            toggle.performClick();
          });
      @SuppressWarnings("unchecked")
      java.util.List<CameraEngine.Lens> lenses =
          (java.util.List<CameraEngine.Lens>) get(activity, "lenses");
      if (lenses.stream().anyMatch(l -> !l.front() && l.supportsPortrait())) {
        ui(() -> ((View) get(activity, "portraitButton")).performClick());
        waitFor(
            () -> (boolean) get(activity, "portrait") && (boolean) get(activity, "previewReady"));
        ui(() -> ((View) get(activity, "modeButton")).performClick());
        waitFor(
            () -> !(boolean) get(activity, "portrait") && (boolean) get(activity, "previewReady"));
      }
      if (lenses.stream().anyMatch(CameraEngine.Lens::front)) {
        ui(
            () ->
                findDescription(
                        (View) get(activity, "cameraFooter"), "Cambiar cámara frontal o trasera")
                    .performClick());
        waitFor(
            () ->
                ((CameraEngine.Lens) get(activity, "lens")).front()
                    && (boolean) get(activity, "previewReady"));
        ViewGroup options = (ViewGroup) get(activity, "lensRow");
        if (options.getChildCount() > 1) {
          ui(() -> options.getChildAt(1).performClick());
          waitFor(() -> (boolean) get(activity, "previewReady"));
        }
        ui(
            () ->
                findDescription(
                        (View) get(activity, "cameraFooter"), "Cambiar cámara frontal o trasera")
                    .performClick());
        waitFor(
            () ->
                !((CameraEngine.Lens) get(activity, "lens")).front()
                    && (boolean) get(activity, "previewReady"));
      }
      ui(() -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
      waitFor(
          () -> {
            View root = (View) get(activity, "root");
            return root.getWidth() > root.getHeight();
          });
      shot("camera-landscape");
      ui(() -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
      waitFor(
          () -> {
            View root = (View) get(activity, "root");
            return root.getWidth() < root.getHeight();
          });
      ui(() -> invoke(activity, "library"));
      waitFor(() -> "Recetas".equals(get(activity, "screen")));
      shot("recipes");
      EditText search = (EditText) findType((View) get(activity, "overlay"), EditText.class);
      assertNotNull(search);
      ui(() -> search.setText("__no_recipe_should_match__"));
      assertNotNull(findText((View) get(activity, "overlay"), "Sin resultados"));
      ui(() -> search.setText(""));
      Recipe recipe = Recipe.defaults().get(1);
      ui(
          () -> {
            Method detail = MainActivity.class.getDeclaredMethod("detail", Recipe.class);
            detail.setAccessible(true);
            detail.invoke(activity, recipe);
          });
      shot("recipe-detail");
      ui(
          () -> {
            View use = findText((View) get(activity, "overlay"), "Usar receta");
            assertNotNull(use);
            use.performClick();
          });
      waitFor(
          () ->
              "camera".equals(get(activity, "screen")) && (boolean) get(activity, "previewReady"));
      assertEquals(recipe.id, ((Recipe) get(activity, "recipe")).id);
      ui(() -> invoke(activity, "settings"));
      shot("settings");
      ui(activity::finish);
      fixture = fixture();
      gallery =
          instrumentation.startActivitySync(
              new Intent(context, GalleryActivity.class)
                  .putExtra("photo", fixture.toString())
                  .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      Activity target = gallery;
      waitFor(
          () ->
              get(target, "photoView") != null && get(get(target, "photoView"), "bitmap") != null);
      shot("photo");
      ui(() -> invoke(target, "showEditor"));
      waitFor(() -> ((View) get(target, "saveButton")).isEnabled());
      ui(
          () -> {
            View picker = ((View) get(target, "root")).findViewWithTag("frame-INSTANT_ROSE");
            assertNotNull(picker);
            picker.performClick();
            assertTrue(picker.isSelected());
          });
      assertEquals(FrameStyle.INSTANT_ROSE, get(target, "frame"));
      shot("frames");
      ui(() -> target.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
      waitFor(
          () -> {
            View root = (View) get(target, "root");
            return root.getWidth() > root.getHeight();
          });
      shot("frames-landscape");
      ui(
          () -> {
            for (String name : new String[] {"captionField", "dateSwitch"}) {
              View control = (View) get(target, name);
              Rect visible = new Rect();
              assertTrue(name + " is visible", control.getGlobalVisibleRect(visible));
              assertEquals(
                  name + " is not clipped in landscape", control.getHeight(), visible.height());
            }
          });
    } finally {
      Activity finalGallery = gallery;
      ui(
          () -> {
            if (finalGallery != null) finalGallery.finish();
            activity.finish();
          });
      store.selected(selected);
      if (fixture != null) {
        context.getContentResolver().delete(fixture, null, null);
        try (PhotoCatalog catalog = new PhotoCatalog(context)) {
          catalog
              .getWritableDatabase()
              .delete("photos", "uri = ?", new String[] {fixture.toString()});
        }
      }
    }
  }

  private Uri fixture() throws Exception {
    Recipe recipe = new Recipe("ui-review-" + UUID.randomUUID(), "Luz de verano", "Astia", "");
    PhotoMetadata metadata = new PhotoMetadata(recipe, "photo", "", "", System.currentTimeMillis());
    ContentValues values = new ContentValues();
    values.put(MediaStore.Images.Media.DISPLAY_NAME, "LUMA_UI_" + UUID.randomUUID() + ".png");
    values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
    values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Luma");
    values.put(MediaStore.Images.Media.IS_PENDING, 1);
    values.put(MediaStore.Images.Media.DESCRIPTION, metadata.encode());
    Uri uri =
        context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
    assertNotNull(uri);
    Bitmap image = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888);
    try {
      Canvas canvas = new Canvas(image);
      Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
      canvas.drawColor(0xffacc8c5);
      paint.setColor(0xfff3dfb5);
      canvas.drawCircle(690, 210, 105, paint);
      paint.setColor(0xffc77962);
      canvas.drawRect(190, 380, 800, 1200, paint);
      paint.setColor(0xffeed0a6);
      canvas.drawRect(240, 430, 750, 1200, paint);
      paint.setColor(0xff536e62);
      canvas.drawRoundRect(340, 610, 640, 1080, 145, 145, paint);
      paint.setColor(0xffcfac79);
      canvas.drawRect(0, 1080, 900, 1200, paint);
      paint.setColor(0xff4f6b50);
      for (int n = 0; n < 6; n++)
        canvas.drawOval(-120 + n * 35, 600 + n * 65, 130 + n * 25, 900 + n * 70, paint);
      try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
        assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, out));
      }
      values.clear();
      values.put(MediaStore.Images.Media.IS_PENDING, 0);
      context.getContentResolver().update(uri, values, null, null);
      PhotoCatalog.remember(context, uri, metadata);
      return uri;
    } catch (Exception error) {
      context.getContentResolver().delete(uri, null, null);
      throw error;
    } finally {
      image.recycle();
    }
  }

  private void shot(String name) throws Exception {
    instrumentation.waitForIdleSync();
    SystemClock.sleep(350);
    Bitmap image = instrumentation.getUiAutomation().takeScreenshot();
    assertNotNull(image);
    try (OutputStream output =
        new FileOutputStream(new File(context.getCacheDir(), "review-ui-" + name + ".png"))) {
      image.compress(Bitmap.CompressFormat.PNG, 100, output);
    } finally {
      image.recycle();
    }
  }

  private Object get(Object object, String name) throws Exception {
    Field field = object.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(object);
  }

  private void invoke(Object object, String name) throws Exception {
    Method method = object.getClass().getDeclaredMethod(name);
    method.setAccessible(true);
    method.invoke(object);
  }

  private View findText(View view, String value) {
    if (view instanceof TextView && ((TextView) view).getText().toString().equals(value))
      return view;
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int n = 0; n < group.getChildCount(); n++) {
        View found = findText(group.getChildAt(n), value);
        if (found != null) return found;
      }
    }
    return null;
  }

  private View findType(View view, Class<?> type) {
    if (type.isInstance(view)) return view;
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int n = 0; n < group.getChildCount(); n++) {
        View found = findType(group.getChildAt(n), type);
        if (found != null) return found;
      }
    }
    return null;
  }

  private View findDescription(View view, String description) {
    if (description.contentEquals(
        view.getContentDescription() == null ? "" : view.getContentDescription())) return view;
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++) {
        View found = findDescription(group.getChildAt(i), description);
        if (found != null) return found;
      }
    }
    return null;
  }

  private interface Work {
    void run() throws Exception;
  }

  private interface Condition {
    boolean ready() throws Exception;
  }

  private void ui(Work work) throws Exception {
    AtomicReference<Throwable> error = new AtomicReference<>();
    instrumentation.runOnMainSync(
        () -> {
          try {
            work.run();
          } catch (Throwable problem) {
            error.set(problem);
          }
        });
    if (error.get() != null) throw new AssertionError(error.get());
  }

  private void waitFor(Condition condition) throws Exception {
    for (int n = 0; n < 120; n++) {
      AtomicReference<Boolean> ready = new AtomicReference<>(false);
      ui(() -> ready.set(condition.ready()));
      if (ready.get()) return;
      SystemClock.sleep(100);
    }
    fail("Timed out waiting for UI");
  }
}
