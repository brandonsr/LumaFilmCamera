package com.luma.camera;

import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.hardware.camera2.*;
import android.opengl.GLES20;
import android.os.*;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.*;
import java.util.concurrent.*;
import org.junit.Test;

public class SceneMeterDeviceTest {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();

  private Object get(Object o, String name) throws Exception {
    Field f = o.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(o);
  }

  @Test
  public void rawGpuMeterRunsWithoutGlErrorsAndEvKeepsUserIntent() throws Exception {
    Activity activity =
        instrumentation.startActivitySync(
            new Intent(instrumentation.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      FilmPreview preview = (FilmPreview) get(activity, "preview");
      CameraEngine camera = (CameraEngine) get(activity, "camera");
      BlockingQueue<SceneMeter.Stats> samples = new LinkedBlockingQueue<>();
      preview.metering(
          (stats, timestamp) -> {
            samples.add(stats);
            camera.meter(stats, timestamp);
          });
      for (int i = 0; i < 4; i++) {
        SceneMeter.Stats stats = samples.poll(10, TimeUnit.SECONDS);
        assertNotNull("Raw GL meter must deliver frames", stats);
        assertTrue(stats.clipped() >= 0 && stats.clipped() <= 1);
        assertTrue(stats.p98() >= 0 && stats.p98() <= 1);
      }
      BlockingQueue<Integer> gl = new LinkedBlockingQueue<>();
      preview.queueEvent(() -> gl.add(GLES20.glGetError()));
      preview.requestRender();
      assertEquals(Integer.valueOf(GLES20.GL_NO_ERROR), gl.poll(5, TimeUnit.SECONDS));
      camera.exposure(1);
      SystemClock.sleep(900);
      SceneMeter guard = (SceneMeter) get(camera, "highlightGuard");
      assertEquals("Explicit EV must not be overridden", 0, guard.ev(), 0);
      CameraExposure exposure = (CameraExposure) get(camera, "exposureControl");
      if (exposure != null) {
        CaptureResult latest = (CaptureResult) get(exposure, "latest");
        assertNotNull(latest);
        Integer applied = latest.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION);
        if (applied != null) assertEquals(get(exposure, "expectedCompensation"), applied);
      }
      camera.exposure(0);
      // A synthetic clipped scene exercises the control path on real hardware, without
      // requiring the user's phone to face a particular bright scene.
      preview.metering((stats, timestamp) -> samples.add(stats));
      boolean appliedProtection = false;
      long until = SystemClock.elapsedRealtime() + 8000;
      while (SystemClock.elapsedRealtime() < until) {
        CaptureResult reading = (CaptureResult) get(exposure, "latest");
        if (reading != null) {
          Long stamp = reading.get(CaptureResult.SENSOR_TIMESTAMP);
          if (stamp != null) camera.meter(new SceneMeter.Stats(.3f, 1, .7f), stamp);
          Integer actual = reading.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION);
          if (actual != null && actual < 0 && guard.ev() < 0) {
            appliedProtection = true;
            break;
          }
        }
        SystemClock.sleep(80);
      }
      assertTrue(
          "The sensor must acknowledge negative EV for clipped highlights", appliedProtection);
      camera.exposure(1);
      SystemClock.sleep(500);
      assertEquals("User EV cancels automatic protection", 0, guard.ev(), 0);
      camera.exposure(0);
    } finally {
      instrumentation.runOnMainSync(activity::finish);
    }
  }
}
