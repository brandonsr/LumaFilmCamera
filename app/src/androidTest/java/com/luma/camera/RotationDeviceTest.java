package com.luma.camera;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Rect;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import android.view.View;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Field;
import java.nio.FloatBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class RotationDeviceTest {
  private final android.app.Instrumentation instrumentation =
      InstrumentationRegistry.getInstrumentation();

  private Object field(Object owner, String name) throws Exception {
    Field field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(owner);
  }

  @Test
  public void previewAndControlsFollowAllFourOrientationsWithoutReopeningCamera() throws Exception {
    Intent intent =
        new Intent(instrumentation.getTargetContext(), MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    Activity activity = instrumentation.startActivitySync(intent);
    try {
      waitForPreview(activity);
      Object engine = field(activity, "camera"),
          device = field(engine, "device"),
          lens = field(activity, "lens");
      assertNotNull(device);
      int[] orientations = {
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
        ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
        ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT,
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
      };
      for (int orientation : orientations) {
        instrumentation.runOnMainSync(() -> activity.setRequestedOrientation(orientation));
        SystemClock.sleep(900);
        instrumentation.waitForIdleSync();
        AtomicReference<Throwable> error = new AtomicReference<>();
        instrumentation.runOnMainSync(
            () -> {
              try {
                View root = (View) field(activity, "root"),
                    finder = (View) field(activity, "viewfinder");
                View header = (View) field(activity, "cameraHeader"),
                    footer = (View) field(activity, "cameraFooter"),
                    shutter = (View) field(activity, "shutter");
                assertTrue("Preview width", finder.getWidth() > 200);
                assertTrue("Preview height", finder.getHeight() > 200);
                boolean landscape =
                    orientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        || orientation == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
                assertEquals("Interface rotates", landscape, root.getWidth() > root.getHeight());
                Rect hb = new Rect(), fb = new Rect(), vb = new Rect(), sb = new Rect();
                assertTrue(header.getGlobalVisibleRect(hb));
                assertTrue(footer.getGlobalVisibleRect(fb));
                assertTrue(finder.getGlobalVisibleRect(vb));
                assertTrue(shutter.getGlobalVisibleRect(sb));
                assertFalse("Header does not cover preview", Rect.intersects(hb, vb));
                assertFalse("Controls do not cover preview", Rect.intersects(fb, vb));
                assertFalse("Header and controls stay separate", Rect.intersects(hb, fb));
                assertSame("Keep selected lens", lens, field(activity, "lens"));
                assertSame("Keep camera while rotating", device, field(engine, "device"));
              } catch (Throwable t) {
                error.set(t);
              }
            });
        if (error.get() != null)
          throw new AssertionError("Orientation " + orientation, error.get());
        assertTextureRotation(activity);
      }
    } finally {
      instrumentation.runOnMainSync(activity::finish);
    }
  }

  private void waitForPreview(Activity activity) throws Exception {
    for (int attempt = 0; attempt < 40; attempt++) {
      AtomicReference<Object> size = new AtomicReference<>();
      instrumentation.runOnMainSync(
          () -> {
            try {
              size.set(field(activity, "previewSize"));
            } catch (Exception ignored) {
            }
          });
      if (size.get() != null) return;
      SystemClock.sleep(150);
    }
    fail("Camera did not become ready");
  }

  private void assertTextureRotation(Activity activity) throws Exception {
    GLSurfaceView preview = (GLSurfaceView) field(activity, "preview");
    int display = activity.getWindowManager().getDefaultDisplay().getRotation() * 90;
    CountDownLatch done = new CountDownLatch(1);
    AtomicReference<Throwable> error = new AtomicReference<>();
    preview.queueEvent(
        () -> {
          try {
            FloatBuffer uv = ((FloatBuffer) field(preview, "uv")).duplicate();
            uv.position(0);
            float[] actual = new float[8];
            uv.get(actual);
            assertArrayEquals(
                "Compensate only display rotation",
                CameraOrientation.textureCoordinates(display),
                actual,
                .0001f);
            float[] matrix = (float[]) field(preview, "cameraMatrix");
            assertEquals("Valid producer matrix", 1f, matrix[15], .0001f);
          } catch (Throwable t) {
            error.set(t);
          } finally {
            done.countDown();
          }
        });
    assertTrue(done.await(5, TimeUnit.SECONDS));
    if (error.get() != null) throw new AssertionError(error.get());
  }
}
