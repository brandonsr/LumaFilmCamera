package com.luma.camera;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Intent;
import android.graphics.*;
import android.hardware.camera2.*;
import android.os.*;
import android.util.*;
import androidx.exifinterface.media.ExifInterface;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

/** Checks actual JPEG ISO against the metered shot plan, never publishing test photographs. */
public class ExposureDeviceTest {
  private final android.app.Instrumentation instrumentation =
      InstrumentationRegistry.getInstrumentation();

  private Object field(Object object, String name) throws Exception {
    Field f = object.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(object);
  }

  private void report(String text) {
    Bundle status = new Bundle();
    status.putString("stream", "\n" + text + "\n");
    instrumentation.sendStatus(0, status);
  }

  @Test
  public void jpegIsoMatchesRecipeAndMeteredCompensationOnSupportedLenses() throws Exception {
    Activity activity =
        instrumentation.startActivitySync(
            new Intent(instrumentation.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    CameraEngine camera = null;
    BlockingQueue<Object> events = new LinkedBlockingQueue<>();
    AtomicReference<TotalCaptureResult> shotResult = new AtomicReference<>();
    try {
      SurfaceTexture texture = null;
      for (int i = 0; i < 100; i++) {
        texture = (SurfaceTexture) field(activity, "texture");
        if (texture != null && field(activity, "previewSize") != null) break;
        SystemClock.sleep(100);
      }
      assertNotNull(texture);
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

                public void exposureInfo(String message) {
                  android.util.Log.i("LumaExposureTest", message);
                }

                public void captureResult(CameraEngine.Lens lens, TotalCaptureResult result) {
                  shotResult.set(result);
                }
              });
      int tested = 0;
      for (CameraEngine.Lens lens : camera.lenses()) {
        String only = InstrumentationRegistry.getArguments().getString("lens", "");
        if (!only.isEmpty() && !only.equals(lens.key())) continue;
        camera.close();
        SystemClock.sleep(700);
        events.clear();
        shotResult.set(null);
        camera.open(lens, texture);
        Object ready = events.poll(20, TimeUnit.SECONDS);
        assertTrue(lens.key() + " preview: " + ready, ready instanceof Size);
        CameraExposure control = (CameraExposure) field(camera, "exposureControl");
        boolean manual = (boolean) field(control, "manual");
        boolean priority = (boolean) field(control, "priority");
        ExposurePlan.Limits limits = (ExposurePlan.Limits) field(control, "limits");
        report(
            "Exposure "
                + lens.key()
                + " manual="
                + manual
                + " priority="
                + priority
                + " ISO="
                + limits.minIso()
                + ".."
                + limits.maxIso());
        if (!manual) continue;
        tested++;
        String[] settings = {"160", "800", "Auto 200-800"};
        for (String iso : settings) {
          for (int ev :
              lens.title().startsWith("Auto") && iso.equals("800")
                  ? new int[] {-1, 0, 1}
                  : new int[] {0}) {
            Recipe recipe = Recipe.defaults().get(1);
            recipe.iso = IsoSetting.parse(iso);
            camera.recipe(recipe);
            camera.exposure(ev);
            SystemClock.sleep(900);
            events.clear();
            // JPEG delivery can precede its metadata callback. Never reuse the previous shot.
            shotResult.set(null);
            camera.capture(0);
            Object event = events.poll(50, TimeUnit.SECONDS);
            assertTrue(lens.key() + " " + iso + " capture: " + event, event instanceof File);
            File file = (File) event;
            try {
              ExposurePlan.Plan plan = (ExposurePlan.Plan) field(control, "shotPlan");
              assertNotNull(lens.key() + " must meter and transfer exposure", plan);
              ExifInterface exif = new ExifInterface(file);
              int actual = exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, -1);
              double time = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1);
              for (int i = 0; i < 30 && shotResult.get() == null; i++) SystemClock.sleep(50);
              TotalCaptureResult result = shotResult.get();
              assertNotNull("Still capture metadata", result);
              CaptureResult physical =
                  lens.physicalId() == null
                      ? result
                      : result.getPhysicalCameraResults().get(lens.physicalId());
              assertNotNull("Requested physical sensor metadata", physical);
              Integer sensorIso = physical.get(CaptureResult.SENSOR_SENSITIVITY);
              Long sensorTime = physical.get(CaptureResult.SENSOR_EXPOSURE_TIME);
              report(
                  "Raw capture "
                      + lens.key()
                      + " recipe="
                      + iso
                      + " EV="
                      + ev
                      + " sensorISO="
                      + physical.get(CaptureResult.SENSOR_SENSITIVITY)
                      + " sensorTime="
                      + physical.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                      + " sensorBoost="
                      + physical.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST)
                      + " logicalISO="
                      + result.get(CaptureResult.SENSOR_SENSITIVITY)
                      + " logicalTime="
                      + result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                      + " EXIFISO="
                      + actual
                      + " EXIFTime="
                      + time
                      + " focal="
                      + exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)
                      + " plan="
                      + plan);
              assertTrue("Real JPEG ISO", actual > 0);
              assertNotNull("Actual sensor ISO", sensorIso);
              assertNotNull("Actual sensor shutter", sensorTime);
              assertEquals(
                  lens.key() + " physical sensor must apply recipe ISO",
                  (double) plan.iso(),
                  sensorIso.doubleValue(),
                  Math.max(2, plan.iso() * .06));
              assertEquals(
                  lens.key() + " physical sensor must apply metered shutter",
                  (double) plan.time(),
                  sensorTime.doubleValue(),
                  Math.max(100000, plan.time() * .08));
              double expectedIso = plan.iso() * plan.boost() / 100.0;
              assertEquals(
                  lens.key() + " JPEG ISO must match requested gain",
                  expectedIso,
                  actual,
                  Math.max(2, expectedIso * .06));
              assertEquals(
                  lens.key() + " JPEG shutter must match metered plan",
                  plan.time() / 1e9,
                  time,
                  Math.max(.0001, plan.time() / 1e9 * .08));
              if (recipe.iso.mode() == IsoSetting.Mode.FIXED && !plan.isoLimited())
                assertEquals(
                    Math.max(limits.minIso(), Math.min(limits.maxIso(), recipe.iso.minimum())),
                    plan.iso());
              else if (!plan.isoLimited())
                assertTrue(
                    plan.iso() >= Math.max(limits.minIso(), 200)
                        && plan.iso() <= Math.min(limits.maxIso(), 800));
              CaptureResult metered = (CaptureResult) field(control, "shotMeter");
              assertNotNull("Measurement used for this shot", metered);
              Integer appliedEv = metered.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION);
              Integer expectedEv = (Integer) field(control, "expectedCompensation");
              if (appliedEv != null)
                assertEquals("EV reached the metering sensor", expectedEv, appliedEv);
              BitmapFactory.Options size = new BitmapFactory.Options();
              size.inJustDecodeBounds = true;
              BitmapFactory.decodeFile(file.getAbsolutePath(), size);
              assertEquals(
                  (long) lens.photoSize().getWidth() * lens.photoSize().getHeight(),
                  (long) size.outWidth * size.outHeight);
              report(
                  lens.key()
                      + " recipe="
                      + iso
                      + " EV="
                      + ev
                      + " JPEG ISO="
                      + actual
                      + " time="
                      + time
                      + " plan="
                      + plan
                      + " meteringWaitMs="
                      + field(control, "lastMeteringWaitMs")
                      + " OK");
            } finally {
              file.delete();
            }
            Object resumed = events.poll(20, TimeUnit.SECONDS);
            assertTrue(
                lens.key() + " preview must recover after each photo: " + resumed,
                resumed instanceof Size);
          }
        }
      }
      assertTrue("At least one lens must verify real sensor ISO", tested > 0);
    } finally {
      if (camera != null) camera.destroy();
      for (Object event : events) if (event instanceof File file) file.delete();
      instrumentation.runOnMainSync(activity::finish);
    }
  }
}
