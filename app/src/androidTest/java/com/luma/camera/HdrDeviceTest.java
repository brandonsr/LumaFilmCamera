package com.luma.camera;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Intent;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.MeteringRectangle;
import android.net.Uri;
import android.os.*;
import android.util.Size;
import androidx.exifinterface.media.ExifInterface;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class HdrDeviceTest {
  private final android.app.Instrumentation instrumentation =
      InstrumentationRegistry.getInstrumentation();

  private Object field(Object o, String name) throws Exception {
    Field f = o.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(o);
  }

  private void report(String message) {
    Bundle b = new Bundle();
    b.putString("stream", "\n" + message + "\n");
    instrumentation.sendStatus(0, b);
  }

  @Test
  public void realFullResolutionBracketOnEveryManualLens() throws Exception {
    Activity activity =
        instrumentation.startActivitySync(
            new Intent(instrumentation.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    CameraEngine camera = null;
    BlockingQueue<Object> events = new LinkedBlockingQueue<>();
    AtomicReference<TotalCaptureResult> referenceResult = new AtomicReference<>();
    try {
      SurfaceTexture texture = null;
      for (int i = 0; i < 150; i++) {
        texture = (SurfaceTexture) field(activity, "texture");
        if (texture != null && field(activity, "previewSize") != null) break;
        SystemClock.sleep(100);
      }
      assertNotNull(texture);
      ((CameraEngine) field(activity, "camera")).close();
      SystemClock.sleep(800);
      camera =
          new CameraEngine(
              activity,
              new CameraEngine.Listener() {
                public void ready(CameraEngine.Lens lens, Size size, int rotation) {
                  events.add(size);
                }

                public void captured(File file, CameraEngine.Lens lens) {
                  events.add("Unexpected single frame");
                  file.delete();
                }

                public void captured(HdrCapture capture, CameraEngine.Lens lens) {
                  events.add(capture);
                }

                public void error(String message) {
                  events.add(message);
                }

                public void captureResult(CameraEngine.Lens lens, TotalCaptureResult result) {
                  referenceResult.set(result);
                }
              });
      camera.hdr(true);
      camera.recipe(Recipe.defaults().get(0));
      int tested = 0;
      for (CameraEngine.Lens lens : camera.lenses()) {
        String only = InstrumentationRegistry.getArguments().getString("lens", "");
        if (!only.isEmpty() && !only.equals(lens.key())) continue;
        camera.close();
        SystemClock.sleep(800);
        events.clear();
        camera.open(lens, texture);
        Object ready = events.poll(25, TimeUnit.SECONDS);
        assertTrue(lens.key() + ": " + ready, ready instanceof Size);
        CameraExposure control = (CameraExposure) field(camera, "exposureControl");
        if (!control.supportsHdr()) continue;
        SystemClock.sleep(1800);
        AtomicBoolean injecting = new AtomicBoolean(false);
        boolean samples =
            InstrumentationRegistry.getArguments().getString("samples", "false").equals("true");
        if (samples) new File(activity.getCacheDir(), "hdr-evaluation-result.jpg").delete();
        if (!samples && lens.cameraId().equals("0") && lens.physicalId() == null) {
          CameraCharacteristics c =
              activity
                  .getSystemService(CameraManager.class)
                  .getCameraCharacteristics(lens.cameraId());
          Rect active = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
          Integer regions = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
          if (active != null && regions != null && regions > 0) {
            injecting.set(true);
            Handler handler = (Handler) field(camera, "handler");
            handler.post(
                new Runnable() {
                  public void run() {
                    if (!injecting.get()) return;
                    try {
                      Field face = CameraExposure.class.getDeclaredField("faceRegion");
                      face.setAccessible(true);
                      face.set(
                          control,
                          new Rect(
                              active.centerX() - active.width() / 8,
                              active.centerY() - active.height() / 8,
                              active.centerX() + active.width() / 8,
                              active.centerY() + active.height() / 8));
                      Field seen = CameraExposure.class.getDeclaredField("faceSeenAt");
                      seen.setAccessible(true);
                      seen.setLong(control, SystemClock.elapsedRealtime());
                    } catch (ReflectiveOperationException e) {
                      throw new AssertionError(e);
                    }
                    handler.postDelayed(this, 100);
                  }
                });
            SystemClock.sleep(850);
          }
        }
        events.clear();
        referenceResult.set(null);
        camera.capture(0);
        Object result = events.poll(50, TimeUnit.SECONDS);
        boolean faceInjected = injecting.getAndSet(false);
        assertTrue(lens.key() + ": " + result, result instanceof HdrCapture);
        HdrCapture capture = (HdrCapture) result;
        try {
          assertEquals(lens.key() + " " + capture.warning(), 3, capture.frames().size());
          for (int wait = 0; wait < 50 && referenceResult.get() == null; wait++)
            SystemClock.sleep(20);
          assertNotNull("Reference metadata delivered", referenceResult.get());
          CaptureResult actual =
              lens.physicalId() == null
                  ? referenceResult.get()
                  : referenceResult.get().getPhysicalCameraResults().get(lens.physicalId());
          assertNotNull(actual);
          CaptureResult meterForFace = (CaptureResult) field(control, "shotMeter");
          android.hardware.camera2.params.Face[] realFaces =
              meterForFace.get(CaptureResult.STATISTICS_FACES);
          report(
              "Actual detector faces "
                  + lens.key()
                  + ": "
                  + (realFaces == null ? "unavailable" : realFaces.length));
          if (faceInjected) {
            assertTrue(
                "Face priority frozen for the whole bracket", (boolean) field(control, "shotFace"));
            CaptureResult meter = (CaptureResult) field(control, "shotMeter");
            MeteringRectangle[] regions = meter.get(CaptureResult.CONTROL_AE_REGIONS);
            assertNotNull("Face metering regions acknowledged", regions);
            assertTrue(Arrays.stream(regions).anyMatch(r -> r.getMeteringWeight() >= 700));
            report(
                "Synthetic face region acknowledged by actual sensor AE: "
                    + Arrays.toString(regions));
          }
          report(
              "HDR ISP "
                  + lens.key()
                  + " edge="
                  + actual.get(CaptureResult.EDGE_MODE)
                  + " nr="
                  + actual.get(CaptureResult.NOISE_REDUCTION_MODE)
                  + " ois="
                  + actual.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE)
                  + " tone="
                  + actual.get(CaptureResult.TONEMAP_MODE)
                  + " awb="
                  + actual.get(CaptureResult.CONTROL_AWB_MODE)
                  + " face="
                  + actual.get(CaptureResult.STATISTICS_FACE_DETECT_MODE));
          assertEquals(
              Integer.valueOf(CaptureRequest.EDGE_MODE_OFF), actual.get(CaptureResult.EDGE_MODE));
          double energy = capture.frames().get(0).energy();
          assertTrue(energy > 0);
          Set<Long> timestamps = new HashSet<>();
          for (int i = 0; i < capture.frames().size(); i++) {
            HdrCapture.Frame frame = capture.frames().get(i);
            assertTrue(frame.file().length() > 10000);
            assertTrue(timestamps.add(frame.timestamp()));
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(frame.file().getAbsolutePath(), bounds);
            assertEquals(
                (long) lens.photoSize().getWidth() * lens.photoSize().getHeight(),
                (long) bounds.outWidth * bounds.outHeight);
            ExifInterface exif = new ExifInterface(frame.file());
            int iso = exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0);
            assertEquals(frame.iso(), iso, Math.max(2, frame.iso() * .06));
            if (samples)
              java.nio.file.Files.copy(
                  frame.file().toPath(),
                  new File(activity.getCacheDir(), "hdr-evaluation-frame-" + i + ".jpg").toPath(),
                  java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            report(
                "HDR "
                    + lens.key()
                    + " frame="
                    + i
                    + " "
                    + bounds.outWidth
                    + "x"
                    + bounds.outHeight
                    + " ISO="
                    + frame.iso()
                    + " t="
                    + frame.time()
                    + " ratio="
                    + frame.energy() / energy);
          }
          assertEquals(.25, capture.frames().get(1).energy() / energy, .08);
          assertTrue(
              capture.frames().get(2).time()
                  <= Math.max(capture.frames().get(0).time() * 1.1, 35000000));
          // Exercise the real pipeline on main Auto and front, without publishing test photos.
          if (lens.cameraId().equals("0") && lens.physicalId() == null
              || lens.cameraId().equals("1")) {
            File output = File.createTempFile("hdr_live_", ".jpg", activity.getCacheDir());
            try (OutputStream stream = new FileOutputStream(output)) {
              try {
                HdrDeveloping.render(
                    capture,
                    Recipe.defaults().get(0),
                    stream,
                    "HDR test",
                    x -> {},
                    PhotoFormat.JPG);
                report("HDR real render accepted " + lens.key() + " bytes=" + output.length());
                if (samples)
                  java.nio.file.Files.copy(
                      output.toPath(),
                      new File(activity.getCacheDir(), "hdr-evaluation-result.jpg").toPath(),
                      java.nio.file.StandardCopyOption.REPLACE_EXISTING);
              } catch (IOException e) {
                // A blank/dark or moving real scene is legitimately rejected, never mislabeled as
                // HDR.
                report(
                    "HDR real render conservative fallback " + lens.key() + ": " + e.getMessage());
                if (samples) {
                  try (OutputStream fallback =
                      new FileOutputStream(
                          new File(activity.getCacheDir(), "hdr-evaluation-result.jpg"))) {
                    PhotoDeveloping.render(
                        capture.reference(),
                        Recipe.defaults().get(0),
                        fallback,
                        "Reference tone test",
                        x -> {},
                        true,
                        PhotoFormat.JPG,
                        HdrDeveloping.referenceTone(capture.reference()));
                  }
                }
              }
            } finally {
              output.delete();
            }
          }
          tested++;
        } finally {
          capture.delete();
        }
        // Close/reopen recovery must actually deliver preview, including routed physical lenses.
        Object restored = events.poll(25, TimeUnit.SECONDS);
        assertTrue("Preview recovery " + lens.key() + ": " + restored, restored instanceof Size);
      }
      assertTrue(tested > 0);
    } finally {
      if (camera != null) camera.destroy();
      instrumentation.runOnMainSync(activity::finish);
    }
  }

  private int gray(double value) {
    value = Math.max(0, Math.min(1, value));
    int v =
        (int)
            Math.round(
                255
                    * (value <= .0031308
                        ? 12.92 * value
                        : 1.055 * Math.pow(value, 1 / 2.4) - .055));
    return 0xff000000 | v << 16 | v << 8 | v;
  }

  @Test
  public void syntheticBracketRecoversHighlightsAtFullSizeAndFallsBackForMotion() throws Exception {
    android.content.Context context = instrumentation.getTargetContext();
    List<HdrCapture.Frame> frames = new ArrayList<>();
    File output = File.createTempFile("hdr_result_", ".png", context.getCacheDir());
    int w = 640, h = 480;
    try {
      for (int k = 0; k < 3; k++) {
        double ratio = k == 1 ? .25 : k == 2 ? 2 : 1;
        Bitmap image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++)
          for (int x = 0; x < w; x++) {
            int xx = k == 0 ? x : x - 3, yy = k == 0 ? y : y + 2;
            double radiance =
                xx < 320 ? .06 + .45 * ((xx / 13 + yy / 11) % 2) : 1.1 + (xx - 320) / 240.0;
            // A moving dark patch exists only in the alternate frames.
            if (k != 0 && xx >= 90 && xx < 180 && yy >= 120 && yy < 230) radiance = .005;
            pixels[y * w + x] = gray(radiance * ratio);
          }
        image.setPixels(pixels, 0, w, 0, 0, w, h);
        File file = File.createTempFile("hdr_fixture_", ".jpg", context.getCacheDir());
        try (OutputStream out = new FileOutputStream(file)) {
          assertTrue(image.compress(Bitmap.CompressFormat.JPEG, 100, out));
        }
        image.recycle();
        frames.add(new HdrCapture.Frame(file, k + 1, 100, (long) (10000000 * ratio), 100));
      }
      HdrCapture capture = new HdrCapture(frames, "");
      Recipe natural = Recipe.defaults().get(0);
      assertEquals("Natural", natural.simulation);
      try (OutputStream out = new FileOutputStream(output)) {
        HdrDeveloping.render(capture, natural, out, "HDR fixture", x -> {}, PhotoFormat.PNG);
      }
      Bitmap result = BitmapFactory.decodeFile(output.getAbsolutePath());
      Bitmap base = BitmapFactory.decodeFile(frames.get(0).file().getAbsolutePath());
      assertNotNull(result);
      assertEquals(w, result.getWidth());
      assertEquals(h, result.getHeight());
      try {
        assertTrue(
            "Clipped sky must recover tonal differences",
            Color.red(result.getPixel(360, 300)) < Color.red(result.getPixel(550, 300)));
        assertEquals(
            "Motion must preserve reference", base.getPixel(130, 170), result.getPixel(130, 170));
        // No strip seams in a vertical gradient, including the 96-row boundaries.
        for (int y : new int[] {95, 96, 191, 192, 287, 288})
          assertEquals(result.getPixel(500, 300), result.getPixel(500, y), 0x020202);
      } finally {
        base.recycle();
        result.recycle();
      }
      String id = "hdr-export-test-" + UUID.randomUUID();
      natural.id = id;
      Set<Uri> published = new HashSet<>();
      try {
        for (PhotoFormat format : PhotoFormat.values()) {
          PhotoExporter.Result saved =
              new PhotoExporter(context).export(capture, natural, false, format, x -> {});
          published.add(saved.photo());
          assertEquals("", saved.warning());
          assertTrue(saved.processing(), saved.processing().startsWith("HDR"));
          assertEquals(w, saved.width());
          assertEquals(h, saved.height());
          assertEquals(format.mime, context.getContentResolver().getType(saved.photo()));
          PhotoLibrary.Photo photo =
              new PhotoLibrary(context)
                  .load().stream()
                      .filter(p -> p.uri().equals(saved.photo()))
                      .findFirst()
                      .orElseThrow();
          assertEquals(id, photo.metadata().recipe.id);
          assertTrue(photo.metadata().processing.startsWith("HDR"));
          // Embedded metadata survives losing the app's index and MediaStore description.
          try (PhotoCatalog catalog = new PhotoCatalog(context)) {
            catalog
                .getWritableDatabase()
                .delete("photos", "uri = ?", new String[] {saved.photo().toString()});
          }
          android.content.ContentValues empty = new android.content.ContentValues();
          empty.putNull(android.provider.MediaStore.Images.Media.DESCRIPTION);
          context.getContentResolver().update(saved.photo(), empty, null, null);
          photo =
              new PhotoLibrary(context)
                  .load().stream()
                      .filter(p -> p.uri().equals(saved.photo()))
                      .findFirst()
                      .orElseThrow();
          assertTrue(
              "Embedded HDR processing retained", photo.metadata().processing.startsWith("HDR"));
        }
        HdrCapture partial = new HdrCapture(List.of(frames.get(0)), "");
        PhotoExporter.Result fallback =
            new PhotoExporter(context).export(partial, natural, false, PhotoFormat.PNG, x -> {});
        published.add(fallback.photo());
        assertEquals("", fallback.warning());
        assertTrue(fallback.processing().startsWith("Referencia"));
        assertEquals(w, fallback.width());
        assertEquals(h, fallback.height());
      } finally {
        for (PhotoLibrary.Photo photo : new PhotoLibrary(context).load())
          if (photo.metadata().recipe.id.equals(id)) published.add(photo.uri());
        try (PhotoCatalog catalog = new PhotoCatalog(context)) {
          for (Uri uri : published) {
            context.getContentResolver().delete(uri, null, null);
            catalog
                .getWritableDatabase()
                .delete("photos", "uri = ?", new String[] {uri.toString()});
          }
        }
      }
    } finally {
      for (HdrCapture.Frame frame : frames) frame.file().delete();
      output.delete();
    }
  }

  @Test
  public void hdrToggleAndSettingsPersistWithoutChangingPhotoFormat() throws Exception {
    android.content.Context context = instrumentation.getTargetContext();
    RecipeStore store = new RecipeStore(context);
    boolean previous = store.hdr();
    PhotoFormat previousFormat = store.photoFormat();
    Activity activity =
        instrumentation.startActivitySync(
            new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      for (int i = 0; i < 150 && !(boolean) field(activity, "previewReady"); i++)
        SystemClock.sleep(100);
      assertTrue((boolean) field(activity, "previewReady"));
      instrumentation.runOnMainSync(
          () -> {
            android.widget.TextView button =
                activity.getWindow().getDecorView().findViewWithTag("hdr-toggle");
            assertNotNull(button);
            assertTrue(button.isEnabled());
            boolean initial = store.hdr();
            button.performClick();
            assertEquals(!initial, new RecipeStore(context).hdr());
            assertEquals(!initial, button.isSelected());
            button.performClick();
            assertEquals(initial, store.hdr());
            try {
              java.lang.reflect.Method settings = MainActivity.class.getDeclaredMethod("settings");
              settings.setAccessible(true);
              settings.invoke(activity);
              android.widget.Switch setting =
                  activity.getWindow().getDecorView().findViewWithTag("hdr-setting");
              assertNotNull(setting);
              setting.setChecked(!initial);
              assertEquals(!initial, new RecipeStore(context).hdr());
              assertEquals(previousFormat, store.photoFormat());
            } catch (ReflectiveOperationException e) {
              throw new AssertionError(e);
            }
          });
    } finally {
      store.hdr(previous);
      instrumentation.runOnMainSync(activity::finish);
    }
  }
}
