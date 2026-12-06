package com.luma.camera;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Intent;
import android.graphics.*;
import android.hardware.camera2.*;
import android.os.*;
import android.util.Size;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.*;
import org.junit.Test;

/** Uses the real capture path. Files remain in app cache and are removed after inspection. */
public class LensDeviceTest {
  private final android.app.Instrumentation instrumentation =
      InstrumentationRegistry.getInstrumentation();

  private Object field(Object object, String name) throws Exception {
    Field f = object.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(object);
  }

  @Test
  public void everyAdvertisedLensCanPreviewAndCaptureAtItsMaximumSize() throws Exception {
    exercise(false);
  }

  @Test
  public void everyAvailableNativePortraitCanCaptureAtItsMaximumSize() throws Exception {
    exercise(true);
  }

  private void exercise(boolean portrait) throws Exception {
    Activity activity =
        instrumentation.startActivitySync(
            new Intent(instrumentation.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    CameraEngine camera = null;
    BlockingQueue<Object> events = new LinkedBlockingQueue<>();
    List<String> failures = new ArrayList<>();
    Map<String, Set<String>> physicalResults = new ConcurrentHashMap<>();
    Map<String, TotalCaptureResult> captureResults = new ConcurrentHashMap<>();
    try {
      SurfaceTexture texture = null;
      for (int i = 0; i < 80; i++) {
        texture = (SurfaceTexture) field(activity, "texture");
        if (texture != null && field(activity, "previewSize") != null) break;
        SystemClock.sleep(100);
      }
      assertNotNull("GL camera surface", texture);
      ((CameraEngine) field(activity, "camera")).close();
      SystemClock.sleep(700);
      camera =
          new CameraEngine(
              activity,
              new CameraEngine.Listener() {
                public void ready(CameraEngine.Lens lens, Size size, int rotation) {
                  events.add(size);
                }

                public void captured(File file, CameraEngine.Lens lens) {
                  events.add(file);
                }

                public void error(String message) {
                  events.add(message);
                }

                public void captureResult(CameraEngine.Lens lens, TotalCaptureResult result) {
                  captureResults.put(lens.key(), result);
                }

                public void cameraResult(
                    CameraEngine.Lens lens, String active, Set<String> physical) {
                  physicalResults.put(lens.key(), physical);
                  android.util.Log.i(
                      "LumaLensTest", lens.key() + " active=" + active + " physical=" + physical);
                }
              });
      List<CameraEngine.Lens> lenses = camera.lenses();
      assertFalse(lenses.isEmpty());
      if (portrait)
        org.junit.Assume.assumeTrue(
            "El dispositivo no expone captura Bokeh JPEG",
            lenses.stream().anyMatch(CameraEngine.Lens::supportsPortrait));
      CameraManager manager = activity.getSystemService(CameraManager.class);
      for (String id : manager.getCameraIdList()) {
        android.hardware.camera2.params.StreamConfigurationMap map =
            manager
                .getCameraCharacteristics(id)
                .get(
                    android.hardware.camera2.CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] jpegSizes = map == null ? null : map.getOutputSizes(ImageFormat.JPEG);
        if (jpegSizes == null || jpegSizes.length == 0) continue;
        boolean listed =
            lenses.stream().anyMatch(l -> l.cameraId().equals(id) && l.physicalId() == null);
        assertTrue("Public JPEG camera must use direct access: " + id, listed);
      }
      for (CameraEngine.Lens lens : lenses) {
        if (portrait && !lens.supportsPortrait()) continue;
        events.clear();
        camera.open(lens, texture, portrait);
        Object ready = events.poll(20, TimeUnit.SECONDS);
        if (!(ready instanceof Size)) {
          failures.add(lens.key() + " preview: " + ready);
          camera.close();
          SystemClock.sleep(600);
          continue;
        }
        SystemClock.sleep(900); // Let real AF/AE settle before inspecting the capture path.
        camera.capture(0);
        Object shot = events.poll(65, TimeUnit.SECONDS);
        if (shot instanceof File file) {
          try {
            String quality = "";
            if (!portrait) {
              for (int i = 0; i < 20 && !captureResults.containsKey(lens.key()); i++)
                SystemClock.sleep(50);
              TotalCaptureResult result = captureResults.get(lens.key());
              assertNotNull("Still capture metadata " + lens.key(), result);
              CaptureResult sensor =
                  lens.physicalId() == null
                      ? result
                      : result.getPhysicalCameraResults().get(lens.physicalId());
              assertNotNull("Sensor metadata " + lens.key(), sensor);
              quality =
                  " ISP edge="
                      + sensor.get(CaptureResult.EDGE_MODE)
                      + " noise="
                      + sensor.get(CaptureResult.NOISE_REDUCTION_MODE)
                      + " aberration="
                      + sensor.get(CaptureResult.COLOR_CORRECTION_ABERRATION_MODE);
            }
            BitmapFactory.Options dimensions = new BitmapFactory.Options();
            dimensions.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), dimensions);
            Size expected = portrait ? lens.portraitSize() : lens.photoSize();
            assertEquals(
                lens.key() + " full-size pixels",
                (long) expected.getWidth() * expected.getHeight(),
                (long) dimensions.outWidth * dimensions.outHeight);
            if (!portrait && lens.physicalId() != null)
              assertTrue(
                  "Physical module result must match " + lens.physicalId(),
                  physicalResults
                      .getOrDefault(lens.key(), Collections.emptySet())
                      .contains(lens.physicalId()));
            Bundle status = new Bundle();
            status.putString(
                "stream",
                "\n"
                    + (portrait ? "Portrait " : "Photo ")
                    + lens.key()
                    + " "
                    + lens.title()
                    + " "
                    + dimensions.outWidth
                    + "x"
                    + dimensions.outHeight
                    + quality
                    + " OK\n");
            instrumentation.sendStatus(0, status);
          } finally {
            file.delete();
          }
        } else failures.add(lens.key() + " capture: " + shot);
        camera.close();
        SystemClock.sleep(700);
      }
      assertTrue(String.join("\n", failures), failures.isEmpty());
    } finally {
      if (camera != null) camera.destroy();
      for (Object event : events) if (event instanceof File file) file.delete();
      instrumentation.runOnMainSync(activity::finish);
    }
  }
}
