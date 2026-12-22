package com.luma.camera;

import android.hardware.camera2.*;
import android.media.Image;
import android.os.Handler;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.Consumer;

/** Joins JPEGs and result metadata by SENSOR_TIMESTAMP, not by callback arrival order. */
final class HdrBurst extends CameraCaptureSession.CaptureCallback {
  private final File cache;
  private final String physical;
  private final Handler handler;
  private final Consumer<HdrCapture> completed;
  private final Consumer<TotalCaptureResult> observed;
  private final Map<Long, File> images = new HashMap<>();
  private final Map<Integer, HdrCapture.Frame> results = new HashMap<>();
  private final Map<Integer, Long> started = new HashMap<>();
  private final Set<Integer> failed = new HashSet<>();
  private boolean closed;
  private final Runnable deadline =
      () -> finish("HDR incompleto; se conservó la toma de referencia.");

  HdrBurst(
      File cache,
      String physical,
      Handler handler,
      Consumer<HdrCapture> completed,
      Consumer<TotalCaptureResult> observed) {
    this.cache = cache;
    this.physical = physical;
    this.handler = handler;
    this.completed = completed;
    this.observed = observed;
  }

  void image(Image image) throws IOException {
    if (closed) return;
    File file = File.createTempFile("luma_hdr_", ".jpg", cache);
    try (FileOutputStream out = new FileOutputStream(file)) {
      ByteBuffer bytes = image.getPlanes()[0].getBuffer();
      while (bytes.hasRemaining()) out.getChannel().write(bytes);
    } catch (IOException e) {
      file.delete();
      throw e;
    }
    File old = images.put(image.getTimestamp(), file);
    if (old != null) old.delete();
    check();
  }

  @Override
  public void onCaptureStarted(
      CameraCaptureSession session, CaptureRequest request, long timestamp, long number) {
    if (!closed) started.put((Integer) request.getTag(), timestamp);
  }

  @Override
  public void onCaptureCompleted(
      CameraCaptureSession session, CaptureRequest request, TotalCaptureResult result) {
    if (closed) return;
    if (Objects.equals(request.getTag(), 0)) observed.accept(result);
    CaptureResult actual =
        physical == null ? result : result.getPhysicalCameraResults().get(physical);
    if (actual != null) {
      if (Objects.equals(request.getTag(), 0))
        android.util.Log.i(
            "LumaHDR",
            "Sensor processing "
                + physical
                + " edge="
                + actual.get(CaptureResult.EDGE_MODE)
                + " nr="
                + actual.get(CaptureResult.NOISE_REDUCTION_MODE)
                + " ois="
                + actual.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE)
                + " awb="
                + actual.get(CaptureResult.CONTROL_AWB_MODE)
                + " tone="
                + actual.get(CaptureResult.TONEMAP_MODE)
                + " faceMode="
                + actual.get(CaptureResult.STATISTICS_FACE_DETECT_MODE));
      Long timestamp = actual.get(CaptureResult.SENSOR_TIMESTAMP);
      Integer iso = actual.get(CaptureResult.SENSOR_SENSITIVITY);
      Long time = actual.get(CaptureResult.SENSOR_EXPOSURE_TIME);
      Integer boost = actual.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST);
      if (timestamp != null && iso != null && time != null && iso > 0 && time > 0)
        results.put(
            (Integer) request.getTag(),
            new HdrCapture.Frame(null, timestamp, iso, time, boost == null ? 100 : boost));
    }
    check();
  }

  @Override
  public void onCaptureFailed(
      CameraCaptureSession session, CaptureRequest request, CaptureFailure failure) {
    if (closed) return;
    failed.add((Integer) request.getTag());
    handler.removeCallbacks(deadline);
    handler.postDelayed(deadline, 2000);
    check();
  }

  @Override
  public void onCaptureSequenceCompleted(CameraCaptureSession session, int id, long frame) {
    if (closed) return;
    handler.removeCallbacks(deadline);
    handler.postDelayed(deadline, 3000);
    check();
  }

  @Override
  public void onCaptureSequenceAborted(CameraCaptureSession session, int id) {
    if (!closed) {
      handler.removeCallbacks(deadline);
      handler.postDelayed(deadline, 2000);
    }
  }

  private void check() {
    if (closed) return;
    int count = failed.size();
    for (int i = 0; i < 3; i++) {
      HdrCapture.Frame f = results.get(i);
      if (f != null && images.containsKey(f.timestamp())) count++;
    }
    if (count >= 3)
      finish(failed.isEmpty() ? "" : "HDR parcial: un fotograma no estuvo disponible.");
  }

  void finish(String warning) {
    if (closed) return;
    closed = true;
    handler.removeCallbacks(deadline);
    List<HdrCapture.Frame> frames = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      HdrCapture.Frame f = results.get(i);
      if (f != null) {
        File file = images.remove(f.timestamp());
        if (file != null)
          frames.add(new HdrCapture.Frame(file, f.timestamp(), f.iso(), f.time(), f.boost()));
      }
      // A base JPEG is still usable if the HAL omits its metadata. Never infer a fusion ratio.
      if (i == 0 && frames.isEmpty()) {
        File base = images.remove(started.get(0));
        if (base != null) {
          try {
            ExifInterface exif = new ExifInterface(base);
            frames.add(
                new HdrCapture.Frame(
                    base,
                    started.get(0),
                    exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0),
                    (long) (1e9 * exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0)),
                    100));
          } catch (IOException e) {
            base.delete();
          }
        }
        // Without a measured reference, do not accidentally treat the short frame as reference.
        if (frames.isEmpty()) break;
      }
    }
    for (File file : images.values()) file.delete();
    images.clear();
    completed.accept(frames.isEmpty() ? null : new HdrCapture(frames, warning));
  }

  void cancel() {
    if (closed) return;
    closed = true;
    handler.removeCallbacks(deadline);
    for (File file : images.values()) file.delete();
    images.clear();
  }
}
