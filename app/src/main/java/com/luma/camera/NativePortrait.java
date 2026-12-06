package com.luma.camera;

import android.content.Context;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.Image;
import android.media.ImageReader;
import android.os.*;
import android.util.Size;
import android.view.Surface;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.Executor;

/** Manufacturer's bokeh pipeline. Extension sizes are queried independently of normal JPEG. */
@android.annotation.TargetApi(31)
final class NativePortrait implements AutoCloseable {
  interface Listener {
    void ready(Size preview, int rotation);

    void captured(File file);

    void error(String message);
  }

  static Size maximumSize(CameraManager manager, String id) {
    if (Build.VERSION.SDK_INT < 31) return null;
    try {
      CameraExtensionCharacteristics c = manager.getCameraExtensionCharacteristics(id);
      if (!c.getSupportedExtensions().contains(CameraExtensionCharacteristics.EXTENSION_BOKEH))
        return null;
      if (c.getExtensionSupportedSizes(
              CameraExtensionCharacteristics.EXTENSION_BOKEH, SurfaceTexture.class)
          .isEmpty()) return null;
      return c
          .getExtensionSupportedSizes(
              CameraExtensionCharacteristics.EXTENSION_BOKEH, ImageFormat.JPEG)
          .stream()
          .max(Comparator.comparingLong(NativePortrait::area))
          .orElse(null);
    } catch (CameraAccessException | RuntimeException e) {
      return null;
    }
  }

  private static long area(Size size) {
    return (long) size.getWidth() * size.getHeight();
  }

  private final Context context;
  private final CameraManager manager;
  private final CameraDevice device;
  private final CameraEngine.Lens lens;
  private final SurfaceTexture texture;
  private final Handler handler;
  private final Executor executor;
  private final Listener listener;
  private CameraExtensionSession session;
  private ImageReader reader;
  private Surface surface;
  private boolean closed, busy;
  private final Runnable timeout = this::timeout;

  private void timeout() {
    if (!closed && busy) {
      // A timed-out extension cannot safely accept another request: a late JPEG would be ambiguous.
      close();
      listener.error(
          "El retrato no completó el disparo. Vuelve a seleccionar el lente para reintentarlo.");
    }
  }

  NativePortrait(
      Context context,
      CameraManager manager,
      CameraDevice device,
      CameraEngine.Lens lens,
      SurfaceTexture texture,
      Handler handler,
      Listener listener) {
    this.context = context;
    this.manager = manager;
    this.device = device;
    this.lens = lens;
    this.texture = texture;
    this.handler = handler;
    this.executor = command -> handler.post(command);
    this.listener = listener;
  }

  void start() {
    try {
      CameraExtensionCharacteristics extension =
          manager.getCameraExtensionCharacteristics(lens.cameraId());
      Size photo = lens.portraitSize();
      Size preview =
          extension
              .getExtensionSupportedSizes(
                  CameraExtensionCharacteristics.EXTENSION_BOKEH, SurfaceTexture.class)
              .stream()
              .min(
                  Comparator.comparingDouble(
                      s ->
                          Math.abs(
                                      (double) s.getWidth() / s.getHeight()
                                          - (double) photo.getWidth() / photo.getHeight())
                                  * 10000
                              + (area(s) > 1920L * 1440 ? 100 : -area(s) / 1e6)))
              .orElseThrow(() -> new IllegalArgumentException("Sin vista previa de retrato"));
      texture.setDefaultBufferSize(preview.getWidth(), preview.getHeight());
      surface = new Surface(texture);
      reader = ImageReader.newInstance(photo.getWidth(), photo.getHeight(), ImageFormat.JPEG, 2);
      reader.setOnImageAvailableListener(r -> receive(r), handler);
      OutputConfiguration previewOutput = new OutputConfiguration(surface);
      OutputConfiguration photoOutput = new OutputConfiguration(reader.getSurface());
      if (Build.VERSION.SDK_INT >= 33) {
        previewOutput.setMirrorMode(OutputConfiguration.MIRROR_MODE_AUTO);
        photoOutput.setMirrorMode(OutputConfiguration.MIRROR_MODE_NONE);
      }
      device.createExtensionSession(
          new ExtensionSessionConfiguration(
              CameraExtensionCharacteristics.EXTENSION_BOKEH,
              Arrays.asList(previewOutput, photoOutput),
              executor,
              new CameraExtensionSession.StateCallback() {
                @Override
                public void onConfigured(CameraExtensionSession ready) {
                  if (closed) {
                    closeSession(ready);
                    return;
                  }
                  session = ready;
                  try {
                    CaptureRequest.Builder request =
                        device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                    request.addTarget(surface);
                    ready.setRepeatingRequest(
                        request.build(),
                        executor,
                        new CameraExtensionSession.ExtensionCaptureCallback() {});
                    Integer rotation =
                        manager
                            .getCameraCharacteristics(lens.cameraId())
                            .get(CameraCharacteristics.SENSOR_ORIENTATION);
                    listener.ready(preview, rotation == null ? 0 : rotation);
                  } catch (CameraAccessException | RuntimeException e) {
                    fail(e.getMessage());
                  }
                }

                @Override
                public void onConfigureFailed(CameraExtensionSession failed) {
                  closeSession(failed);
                  if (!closed)
                    fail(
                        "El fabricante rechazó el retrato de este lente. Selecciona Foto u otro"
                            + " lente.");
                }
              }));
    } catch (CameraAccessException | RuntimeException e) {
      fail(e.getMessage());
    }
  }

  void capture(int displayRotation) {
    if (closed || session == null || busy) {
      listener.error("Espera a que el retrato esté listo.");
      return;
    }
    try {
      CaptureRequest.Builder request =
          device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
      request.addTarget(reader.getSurface());
      request.set(CaptureRequest.JPEG_QUALITY, (byte) 100);
      Integer sensor =
          manager
              .getCameraCharacteristics(lens.cameraId())
              .get(CameraCharacteristics.SENSOR_ORIENTATION);
      request.set(
          CaptureRequest.JPEG_ORIENTATION,
          CameraOrientation.jpegRotation(
              sensor == null ? 0 : sensor, displayRotation, lens.front()));
      busy = true;
      handler.postDelayed(timeout, 60000);
      session.capture(
          request.build(),
          executor,
          new CameraExtensionSession.ExtensionCaptureCallback() {
            @Override
            public void onCaptureFailed(CameraExtensionSession session, CaptureRequest request) {
              if (!closed) fail("No se pudo completar el retrato. Vuelve a seleccionar el lente.");
            }
          });
    } catch (CameraAccessException | RuntimeException e) {
      fail(e.getMessage());
    }
  }

  private void receive(ImageReader source) {
    File file = null;
    try (Image image = source.acquireNextImage()) {
      if (image == null || closed || !busy) return;
      file = File.createTempFile("luma_capture_portrait_", ".jpg", context.getCacheDir());
      ByteBuffer data = image.getPlanes()[0].getBuffer();
      try (FileOutputStream out = new FileOutputStream(file)) {
        while (data.hasRemaining()) out.getChannel().write(data);
      }
      handler.removeCallbacks(timeout);
      busy = false;
      listener.captured(file);
    } catch (IOException | RuntimeException e) {
      if (file != null) file.delete();
      if (!closed) fail(e.getMessage());
    }
  }

  private void fail(String reason) {
    close();
    listener.error("Retrato: " + reason);
  }

  @Override
  public void close() {
    closed = true;
    busy = false;
    handler.removeCallbacks(timeout);
    if (session != null) {
      closeSession(session);
      session = null;
    }
    if (reader != null) {
      reader.close();
      reader = null;
    }
    if (surface != null) {
      surface.release();
      surface = null;
    }
  }

  private static void closeSession(CameraExtensionSession session) {
    try {
      session.close();
    } catch (CameraAccessException | IllegalStateException ignored) {
    }
  }
}
