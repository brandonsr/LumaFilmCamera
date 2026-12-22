package com.luma.camera;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.ImageReader;
import android.os.*;
import android.util.*;
import android.view.Surface;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.Executor;

/** Camera2: physical routing and dedicated, maximum-size still sessions. */
public final class CameraEngine {
  public record Lens(
      String cameraId,
      String physicalId,
      String title,
      boolean front,
      Size photoSize,
      boolean maximumSensorMode,
      float focalLength,
      Size portraitSize) {
    public boolean supportsPortrait() {
      return portraitSize != null;
    }

    public Lens forPortrait() {
      return new Lens(
          cameraId, physicalId, title, front, portraitSize, false, focalLength, portraitSize);
    }

    public String key() {
      return cameraId + ":" + physicalId;
    }

    public String resolution() {
      return String.format(
          Locale.US,
          "%.1f MP · %d × %d",
          photoSize.getWidth() * photoSize.getHeight() / 1e6,
          photoSize.getWidth(),
          photoSize.getHeight());
    }
  }

  public interface Listener {
    void ready(Lens lens, Size preview, int rotation);

    void error(String message);

    void captured(File jpeg, Lens lens);

    default void captured(HdrCapture capture, Lens lens) {
      captured(capture.reference(), lens);
      for (int i = 1; i < capture.frames().size(); i++) capture.frames().get(i).file().delete();
    }

    default void exposureInfo(String message) {}

    default void cameraResult(Lens lens, String activePhysicalId, Set<String> physicalResults) {}

    default void captureResult(Lens lens, TotalCaptureResult result) {}
  }

  private final Context context;
  private final CameraManager manager;
  private final Listener listener;
  private final HandlerThread thread = new HandlerThread("Luma-Camera");
  private final Handler handler, main = new Handler(Looper.getMainLooper());
  private CameraDevice device, closingForPreview;
  private int previewEpoch;
  private int openRetries;
  private CameraCaptureSession session;
  private ImageReader reader;
  private SurfaceTexture texture;
  private Surface previewSurface;
  private Lens selected;
  private int generation, ev;
  private boolean busy, torch;
  private final SceneMeter highlightGuard = new SceneMeter();
  private CaptureRequest.Builder repeating;
  private CameraCaptureSession.CaptureCallback previewCallback;
  private CameraExposure exposureControl;
  private IsoSetting recipeIso = IsoSetting.auto();
  private Runnable timeout;
  private NativePortrait portraitSession;
  private boolean portrait, hdrEnabled;
  private volatile boolean hdrAvailable;
  private HdrBurst burst;
  private ImageReader logicalAnchor;
  private boolean needsLogicalAnchor;
  private List<CaptureRequest.Key<?>> physicalRequestKeys = Collections.emptyList();

  public CameraEngine(Context c, Listener l) {
    context = c;
    listener = l;
    manager = c.getSystemService(CameraManager.class);
    thread.start();
    handler = new Handler(thread.getLooper());
  }

  private void report(String text) {
    main.post(() -> listener.error(text));
  }

  public List<Lens> lenses() throws CameraAccessException {
    List<Lens> result = new ArrayList<>();
    String[] ids = manager.getCameraIdList();
    Set<String> publicIds = new HashSet<>(Arrays.asList(ids));
    Set<String> physical = new HashSet<>();
    // Public cameras must be opened directly, even when also listed as physical children.
    for (String id : ids) {
      Lens lens = describe(id, null, manager.getCameraCharacteristics(id));
      if (lens != null) result.add(lens);
    }
    for (String id : ids) {
      CameraCharacteristics c = manager.getCameraCharacteristics(id);
      for (String p : c.getPhysicalCameraIds()) {
        if (publicIds.contains(p)) continue;
        try {
          Lens lens = describe(id, p, manager.getCameraCharacteristics(p));
          if (lens != null && physical.add(p)) result.add(lens);
        } catch (CameraAccessException | IllegalArgumentException ignored) {
          /* A vendor can advertise an inaccessible auxiliary camera. */
        }
      }
    }
    result.sort(
        Comparator.comparing(Lens::front)
            .thenComparingDouble(Lens::focalLength)
            .thenComparing(Lens::key));
    return result;
  }

  private Lens describe(String id, String physical, CameraCharacteristics c) {
    StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
    if (map == null) return null;
    List<Size> normal = new ArrayList<>();
    Size[] sizes = map.getOutputSizes(ImageFormat.JPEG);
    if (sizes != null) Collections.addAll(normal, sizes);
    Size[] hi = map.getHighResolutionOutputSizes(ImageFormat.JPEG);
    if (hi != null) Collections.addAll(normal, hi);
    Size best = normal.stream().max(Comparator.comparingLong(CameraEngine::area)).orElse(null);
    if (best == null) return null;
    boolean max = false;
    if (Build.VERSION.SDK_INT >= 31) {
      StreamConfigurationMap big =
          c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION);
      if (big != null) {
        Size[] extra = big.getOutputSizes(ImageFormat.JPEG);
        if (extra != null)
          for (Size s : extra)
            if (area(s) > area(best)) {
              best = s;
              max = true;
            }
        Size[] high = big.getHighResolutionOutputSizes(ImageFormat.JPEG);
        if (high != null)
          for (Size s : high)
            if (area(s) > area(best)) {
              best = s;
              max = true;
            }
      }
    }
    boolean front =
        Objects.equals(
            c.get(CameraCharacteristics.LENS_FACING), CameraCharacteristics.LENS_FACING_FRONT);
    float[] focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
    float f = focal == null || focal.length == 0 ? 0 : focal[0];
    String type =
        front
            ? "Frontal"
            : physical == null && !c.getPhysicalCameraIds().isEmpty()
                ? "Auto"
                : f < 2.5 ? "Ultra gran angular" : f > 6 ? "Teleobjetivo" : "Principal";
    return new Lens(
        id,
        physical,
        type + " · " + String.format(Locale.US, "%.1f mm", f),
        front,
        best,
        max,
        f,
        physical == null ? NativePortrait.maximumSize(manager, id) : null);
  }

  private static long area(Size s) {
    return (long) s.getWidth() * s.getHeight();
  }

  private CameraCharacteristics characteristics() throws CameraAccessException {
    return manager.getCameraCharacteristics(
        selected.physicalId() == null ? selected.cameraId() : selected.physicalId());
  }

  @SuppressLint("MissingPermission")
  public void open(Lens lens, SurfaceTexture texture) {
    open(lens, texture, false);
  }

  @SuppressLint("MissingPermission")
  public void open(Lens lens, SurfaceTexture texture, boolean portrait) {
    handler.post(
        () -> {
          closeInternal();
          this.selected = lens;
          this.texture = texture;
          this.portrait = portrait;
          this.needsLogicalAnchor = false;
          openRetries = 0;
          physicalRequestKeys = Collections.emptyList();
          int token = generation;
          if (context.checkSelfPermission(Manifest.permission.CAMERA)
              != PackageManager.PERMISSION_GRANTED) {
            report("Permite el acceso a la cámara para fotografiar.");
            return;
          }
          try {
            if (lens.physicalId() != null) {
              List<CaptureRequest.Key<?>> keys =
                  manager
                      .getCameraCharacteristics(lens.cameraId())
                      .getAvailablePhysicalCameraRequestKeys();
              if (keys != null) physicalRequestKeys = keys;
            }
            if (!portrait) {
              exposureControl =
                  new CameraExposure(
                      manager,
                      lens,
                      physicalRequestKeys,
                      handler,
                      text -> {
                        String details =
                            text
                                + (highlightBias() < 0
                                    ? String.format(
                                        Locale.US,
                                        " · protección de luces %.1f EV",
                                        highlightBias())
                                    : "");
                        main.post(() -> listener.exposureInfo(details));
                      });
              exposureControl.recipe(recipeIso);
              hdrAvailable = exposureControl.supportsHdr();
            }
            openDevice(token);
          } catch (CameraAccessException | SecurityException | IllegalArgumentException e) {
            report("Cámara no disponible: " + e.getMessage());
          }
        });
  }

  @SuppressLint("MissingPermission")
  private void openDevice(int token) {
    if (token != generation) return;
    try {
      manager.openCamera(
          selected.cameraId(),
          new CameraDevice.StateCallback() {
            @Override
            public void onOpened(CameraDevice d) {
              if (token != generation) {
                d.close();
                return;
              }
              device = d;
              startPreview(token);
            }

            @Override
            public void onClosed(CameraDevice d) {
              if (token == generation && d == closingForPreview) {
                closingForPreview = null;
                handler.postDelayed(
                    () -> {
                      if (token == generation && device == null) openDevice(token);
                    },
                    150);
              }
            }

            @Override
            public void onDisconnected(CameraDevice d) {
              d.close();
              if (token == generation
                  && d != closingForPreview
                  && (device == null || device == d)) {
                closeInternal();
                report("La cámara se desconectó. Vuelve a seleccionar el lente.");
              }
            }

            @Override
            public void onError(CameraDevice d, int error) {
              d.close();
              if (token == generation
                  && d != closingForPreview
                  && (device == null || device == d)) {
                if ((error == CameraDevice.StateCallback.ERROR_CAMERA_IN_USE
                        || error == CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE)
                    && openRetries++ < 3) {
                  if (device == d) device = null;
                  handler.postDelayed(
                      () -> {
                        if (token == generation) openDevice(token);
                      },
                      350);
                  return;
                }
                closeInternal();
                report(
                    "No se pudo abrir este lente ("
                        + error
                        + "). Prueba la cámara Auto u otro lente.");
              }
            }
          },
          handler);
    } catch (CameraAccessException | SecurityException | IllegalArgumentException e) {
      report("Cámara no disponible: " + e.getMessage());
    }
  }

  private void startPreview(int token) {
    if (device == null || token != generation) return;
    if (portrait) {
      startPortrait(token);
      return;
    }
    CameraDevice owner = device;
    int epoch = ++previewEpoch;
    exposureControl.resetMetering();
    try {
      if (session != null) {
        session.close();
        session = null;
      }
      if (previewSurface != null) {
        previewSurface.release();
        previewSurface = null;
      }
      CameraCharacteristics c = characteristics();
      StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
      Size[] choices = map == null ? null : map.getOutputSizes(SurfaceTexture.class);
      if (choices == null || choices.length == 0)
        throw new IllegalArgumentException("No hay vista previa compatible");
      double ratio = (double) selected.photoSize().getWidth() / selected.photoSize().getHeight();
      Size preview =
          Arrays.stream(choices)
              .filter(s -> s.getWidth() <= 1920 && s.getHeight() <= 1440)
              .min(
                  Comparator.comparingDouble(
                      s ->
                          Math.abs((double) s.getWidth() / s.getHeight() - ratio) * 10000
                              - area(s) / 1e6))
              .orElse(choices[0]);
      texture.setDefaultBufferSize(preview.getWidth(), preview.getHeight());
      previewSurface = new Surface(texture);
      OutputConfiguration output = new OutputConfiguration(previewSurface);
      // Camera2's producer matrix supplies sensor orientation and the usual front mirror.
      if (Build.VERSION.SDK_INT >= 33) output.setMirrorMode(OutputConfiguration.MIRROR_MODE_AUTO);
      if (selected.physicalId() != null) output.setPhysicalCameraId(selected.physicalId());
      createSession(
          Collections.singletonList(output),
          new CameraCaptureSession.StateCallback() {
            @Override
            public void onConfigured(CameraCaptureSession s) {
              if (token != generation || device != owner || epoch != previewEpoch) {
                s.close();
                return;
              }
              session = s;
              try {
                repeating = request(CameraDevice.TEMPLATE_PREVIEW);
                repeating.addTarget(previewSurface);
                addAnchorTarget(repeating);
                configure(repeating, false);
                int rotation =
                    c.get(CameraCharacteristics.SENSOR_ORIENTATION) == null
                        ? 90
                        : c.get(CameraCharacteristics.SENSOR_ORIENTATION);
                Lens readyLens = selected;
                previewCallback =
                    new CameraCaptureSession.CaptureCallback() {
                      private boolean delivered;

                      @Override
                      public void onCaptureCompleted(
                          CameraCaptureSession s,
                          CaptureRequest request,
                          TotalCaptureResult result) {
                        if (token != generation || epoch != previewEpoch) return;
                        exposureControl.observe(result);
                        if (!busy && exposureControl.updateFace(repeating)) {
                          try {
                            configure(repeating, false);
                            s.setRepeatingRequest(repeating.build(), this, handler);
                          } catch (CameraAccessException
                              | IllegalArgumentException
                              | IllegalStateException e) {
                            android.util.Log.w("LumaHDR", "Face regions unavailable", e);
                          }
                        }
                        if (delivered) return;
                        delivered = true;
                        dispatchResult(readyLens, result);
                        main.post(
                            () -> {
                              if (generation == token && epoch == previewEpoch)
                                listener.ready(readyLens, preview, rotation);
                            });
                      }

                      @Override
                      public void onCaptureFailed(
                          CameraCaptureSession s, CaptureRequest request, CaptureFailure failure) {
                        if (token != generation || epoch != previewEpoch || delivered) return;
                        delivered = true;
                        if (!retryPhysicalPreview(token))
                          report("El lente rechazó la vista previa (" + failure.getReason() + ").");
                      }
                    };
                exposureControl.resumeFocus(session, repeating);
                session.setRepeatingRequest(repeating.build(), previewCallback, handler);
              } catch (CameraAccessException | IllegalArgumentException | IllegalStateException e) {
                if (retryPhysicalPreview(token)) return;
                report("Vista previa: " + e.getMessage());
              }
            }

            @Override
            public void onConfigureFailed(CameraCaptureSession s) {
              s.close();
              if (epoch != previewEpoch) return;
              if (retryPhysicalPreview(token)) return;
              if (token == generation)
                report(
                    "El fabricante no permite vista previa en este lente. Selecciona Auto u otro"
                        + " lente.");
            }
          });
    } catch (CameraAccessException | IllegalArgumentException | IllegalStateException e) {
      if (retryPhysicalPreview(token)) return;
      report("No se pudo iniciar la cámara: " + e.getMessage());
    }
  }

  private void createSession(
      List<OutputConfiguration> outputs, CameraCaptureSession.StateCallback callback)
      throws CameraAccessException {
    Executor executor = command -> handler.post(command);
    if (needsLogicalAnchor && selected.physicalId() != null) {
      ensureLogicalAnchor();
      outputs = new ArrayList<>(outputs);
      outputs.add(new OutputConfiguration(logicalAnchor.getSurface()));
    }
    device.createCaptureSession(
        new SessionConfiguration(
            SessionConfiguration.SESSION_REGULAR, outputs, executor, callback));
  }

  private void configure(CaptureRequest.Builder b, boolean still) throws CameraAccessException {
    CameraCharacteristics c = characteristics();
    b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
    int[] modes = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
    int af =
        modes != null
                && Arrays.stream(modes)
                    .anyMatch(m -> m == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            : modes != null
                    && Arrays.stream(modes).anyMatch(m -> m == CaptureRequest.CONTROL_AF_MODE_AUTO)
                ? CaptureRequest.CONTROL_AF_MODE_AUTO
                : CaptureRequest.CONTROL_AF_MODE_OFF;
    physicalControl(b, CaptureRequest.CONTROL_AF_MODE, af);
    b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
    // Physical streams require unit logical zoom; a previous logical crop must not select a lens.
    if (Build.VERSION.SDK_INT >= 30 && selected.physicalId() != null)
      b.set(CaptureRequest.CONTROL_ZOOM_RATIO, 1f);
    if (Build.VERSION.SDK_INT >= 31) {
      int[] cropModes = c.get(CameraCharacteristics.SCALER_AVAILABLE_ROTATE_AND_CROP_MODES);
      if (cropModes != null
          && Arrays.stream(cropModes)
              .anyMatch(mode -> mode == CaptureRequest.SCALER_ROTATE_AND_CROP_NONE)) {
        b.set(CaptureRequest.SCALER_ROTATE_AND_CROP, CaptureRequest.SCALER_ROTATE_AND_CROP_NONE);
      }
    }
    Range<Integer> range = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
    Rational step = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
    if (range != null && step != null && step.floatValue() > 0)
      physicalControl(
          b,
          CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,
          range.clamp(Math.round((ev + highlightBias()) / step.floatValue())));
    if (Boolean.TRUE.equals(c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)))
      physicalControl(
          b,
          CaptureRequest.FLASH_MODE,
          torch ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
    if (exposureControl != null) {
      exposureControl.preview(b);
      if (still) exposureControl.still(b);
    }
    qualityControl(
        b,
        c,
        CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION,
        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
    // Avoid the ISP sharpener's bright/dark halos. Prefer real sensor detail to edge overshoot.
    qualityControl(
        b,
        c,
        CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES,
        CaptureRequest.EDGE_MODE,
        CaptureRequest.EDGE_MODE_OFF);
    if (still) {
      qualityControl(
          b,
          c,
          CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES,
          CaptureRequest.NOISE_REDUCTION_MODE,
          CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY);
      qualityControl(
          b,
          c,
          CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES,
          CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
          CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY);
    }
    if (still) b.set(CaptureRequest.JPEG_QUALITY, (byte) 100);
  }

  private void qualityControl(
      CaptureRequest.Builder builder,
      CameraCharacteristics physical,
      CameraCharacteristics.Key<int[]> available,
      CaptureRequest.Key<Integer> key,
      int mode)
      throws CameraAccessException {
    int[] supported = physical.get(available);
    if (supported == null || Arrays.stream(supported).noneMatch(value -> value == mode)) return;
    CameraCharacteristics logical = manager.getCameraCharacteristics(selected.cameraId());
    int[] logicalModes = logical.get(available);
    List<CaptureRequest.Key<?>> keys = logical.getAvailableCaptureRequestKeys();
    if (keys != null
        && keys.contains(key)
        && logicalModes != null
        && Arrays.stream(logicalModes).anyMatch(value -> value == mode)) builder.set(key, mode);
    if (selected.physicalId() != null && physicalRequestKeys.contains(key))
      builder.setPhysicalCameraKey(key, mode, selected.physicalId());
  }

  public void recipe(Recipe recipe) {
    IsoSetting iso = recipe.iso;
    handler.post(
        () -> {
          recipeIso = iso;
          if (exposureControl != null) exposureControl.recipe(iso);
          refresh();
        });
  }

  public void exposure(int value) {
    handler.post(
        () -> {
          ev = value;
          highlightGuard.reset();
          refresh();
        });
  }

  private float highlightBias() {
    // Let face AE expose the subject. The short HDR frame handles the bright background.
    return hdrEnabled && exposureControl != null && exposureControl.hasFace()
        ? Math.max(-1 / 3f, highlightGuard.ev())
        : highlightGuard.ev();
  }

  public boolean hdrAvailable() {
    return hdrAvailable;
  }

  public void hdr(boolean enabled) {
    handler.post(
        () -> {
          hdrEnabled = enabled;
          refresh();
        });
  }

  public void torch(boolean value) {
    handler.post(
        () -> {
          torch = value;
          refresh();
        });
  }

  private void refresh() {
    try {
      if (repeating != null && session != null && !busy) {
        configure(repeating, false);
        session.setRepeatingRequest(repeating.build(), previewCallback, handler);
      }
    } catch (CameraAccessException | IllegalArgumentException | IllegalStateException e) {
      report("No se pudo cambiar la exposición: " + e.getMessage());
    }
  }

  public void meter(SceneMeter.Stats stats, long timestamp) {
    handler.post(
        () -> {
          if (portrait
              || busy
              || session == null
              || exposureControl == null
              || !exposureControl.matchesFrame(timestamp)) return;
          if (highlightGuard.update(stats, SystemClock.elapsedRealtime(), ev)) refresh();
        });
  }

  public void capture(int displayRotation) {
    handler.post(
        () -> {
          if (portrait) {
            if (portraitSession == null) report("Espera a que el retrato esté listo.");
            else portraitSession.capture(displayRotation);
            return;
          }
          if (device == null || session == null || busy) {
            report("Espera a que la cámara esté lista.");
            return;
          }
          busy = true;
          int token = generation;
          timeout =
              () -> {
                if (token == generation && busy) {
                  if (burst != null) {
                    burst.finish("Tiempo de HDR agotado; se conservó la toma de referencia.");
                    return;
                  }
                  busy = false;
                  releaseReader();
                  report(
                      "El lente no completó la captura a su resolución máxima. Prueba otro lente;"
                          + " no se redujo la resolución.");
                  startPreview(token);
                }
              };
          handler.postDelayed(timeout, 45000);
          exposureControl.prepare(
              session,
              repeating,
              previewCallback,
              () -> {
                if (token == generation && busy) {
                  if (hdrEnabled && !torch && exposureControl.supportsHdr()) {
                    exposureControl.optimizeHdrReference();
                    stillHdr(token, displayRotation);
                  } else still(token, displayRotation);
                }
              },
              () -> failCapture(token, "La luz o el enfoque siguen cambiando. Vuelve a disparar."));
        });
  }

  private void stillHdr(int token, int displayRotation) {
    if (token != generation || device == null) return;
    try {
      if (session != null) {
        session.stopRepeating();
        session.close();
        session = null;
      }
      Lens shotLens = selected;
      Size size = selected.photoSize();
      // Images are copied to disk and closed immediately; never hold three full decoded bitmaps.
      reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.JPEG, 2);
      HdrBurst collector =
          new HdrBurst(
              context.getCacheDir(),
              selected.physicalId(),
              handler,
              capture -> {
                burst = null;
                if (token != generation) {
                  if (capture != null) capture.delete();
                  return;
                }
                if (timeout != null) handler.removeCallbacks(timeout);
                busy = false;
                releaseReader();
                if (capture == null)
                  report(
                      "El lente no entregó la referencia HDR. Vuelve a disparar o desactiva HDR.");
                else main.post(() -> listener.captured(capture, shotLens));
                restorePreview(token);
              },
              result -> {
                if (token == generation) {
                  dispatchResult(shotLens, result);
                  main.post(() -> listener.captureResult(shotLens, result));
                }
              });
      burst = collector;
      reader.setOnImageAvailableListener(
          r -> {
            try (android.media.Image image = r.acquireNextImage()) {
              if (image != null && token == generation && burst == collector)
                collector.image(image);
            } catch (Exception e) {
              collector.finish("No se completó la ráfaga HDR: " + e.getMessage());
            }
          },
          handler);
      OutputConfiguration output = new OutputConfiguration(reader.getSurface());
      if (Build.VERSION.SDK_INT >= 33) output.setMirrorMode(OutputConfiguration.MIRROR_MODE_NONE);
      if (selected.physicalId() != null) output.setPhysicalCameraId(selected.physicalId());
      if (Build.VERSION.SDK_INT >= 31 && selected.maximumSensorMode())
        output.addSensorPixelModeUsed(CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION);
      createSession(
          Collections.singletonList(output),
          new CameraCaptureSession.StateCallback() {
            @Override
            public void onConfigured(CameraCaptureSession s) {
              if (token != generation || device == null || burst != collector || reader == null) {
                s.close();
                return;
              }
              session = s;
              try {
                List<CaptureRequest> requests = new ArrayList<>();
                Integer sensor = characteristics().get(CameraCharacteristics.SENSOR_ORIENTATION);
                for (int i = 0; i < 3; i++) {
                  CaptureRequest.Builder shot = request(CameraDevice.TEMPLATE_STILL_CAPTURE);
                  shot.addTarget(reader.getSurface());
                  addAnchorTarget(shot);
                  configure(shot, true);
                  exposureControl.bracket(shot, i);
                  // Fusion supplies shadow noise reduction; avoid an aggressive per-frame texture
                  // blur.
                  qualityControl(
                      shot,
                      characteristics(),
                      CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES,
                      CaptureRequest.NOISE_REDUCTION_MODE,
                      CaptureRequest.NOISE_REDUCTION_MODE_FAST);
                  qualityControl(
                      shot,
                      characteristics(),
                      CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES,
                      CaptureRequest.HOT_PIXEL_MODE,
                      CaptureRequest.HOT_PIXEL_MODE_HIGH_QUALITY);
                  shot.setTag(i);
                  shot.set(
                      CaptureRequest.JPEG_ORIENTATION,
                      CameraOrientation.jpegRotation(
                          sensor == null ? 0 : sensor, displayRotation, shotLens.front()));
                  if (Build.VERSION.SDK_INT >= 31 && selected.maximumSensorMode())
                    shot.set(
                        CaptureRequest.SENSOR_PIXEL_MODE,
                        CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION);
                  requests.add(shot.build());
                }
                s.captureBurst(requests, collector, handler);
              } catch (CameraAccessException | IllegalArgumentException | IllegalStateException e) {
                if (!retryHdr(token, displayRotation))
                  collector.finish("HDR no disponible: " + e.getMessage());
              }
            }

            @Override
            public void onConfigureFailed(CameraCaptureSession s) {
              s.close();
              if (token == generation && burst == collector && !retryHdr(token, displayRotation))
                collector.finish("El lente no admite HDR a resolución máxima.");
            }
          });
    } catch (CameraAccessException | IllegalArgumentException | IllegalStateException e) {
      if (!retryHdr(token, displayRotation)) failCapture(token, e.getMessage());
    }
  }

  private boolean retryHdr(int token, int rotation) {
    if (token != generation || selected.physicalId() == null || needsLogicalAnchor) return false;
    needsLogicalAnchor = true;
    if (burst != null) {
      burst.cancel();
      burst = null;
    }
    releaseReader();
    stillHdr(token, rotation);
    return true;
  }

  private void still(int token, int displayRotation) {
    if (token != generation || device == null) return;
    try {
      if (session != null) {
        session.stopRepeating();
        session.close();
        session = null;
      }
      Size size = selected.photoSize();
      Lens shotLens = selected;
      reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.JPEG, 2);
      reader.setOnImageAvailableListener(
          r -> {
            File file = null;
            try (android.media.Image image = r.acquireNextImage()) {
              if (image == null || token != generation) return;
              file = File.createTempFile("luma_capture_", ".jpg", context.getCacheDir());
              ByteBuffer data = image.getPlanes()[0].getBuffer();
              try (FileOutputStream out = new FileOutputStream(file)) {
                while (data.hasRemaining()) out.getChannel().write(data);
              }
              File completed = file;
              main.post(() -> listener.captured(completed, shotLens));
            } catch (Exception e) {
              if (file != null) file.delete();
              report("No se pudo guardar el disparo: " + e.getMessage());
            } finally {
              if (token == generation) {
                if (timeout != null) handler.removeCallbacks(timeout);
                busy = false;
                releaseReader();
                restorePreview(token);
              }
            }
          },
          handler);
      OutputConfiguration output = new OutputConfiguration(reader.getSurface());
      if (Build.VERSION.SDK_INT >= 33) output.setMirrorMode(OutputConfiguration.MIRROR_MODE_NONE);
      if (selected.physicalId() != null) output.setPhysicalCameraId(selected.physicalId());
      if (Build.VERSION.SDK_INT >= 31 && selected.maximumSensorMode()) {
        // A new OutputConfiguration has no explicitly added modes to remove.
        output.addSensorPixelModeUsed(CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION);
      }
      createSession(
          Collections.singletonList(output),
          new CameraCaptureSession.StateCallback() {
            @Override
            public void onConfigured(CameraCaptureSession s) {
              if (token != generation || device == null || reader == null) {
                s.close();
                return;
              }
              session = s;
              try {
                CaptureRequest.Builder shot = request(CameraDevice.TEMPLATE_STILL_CAPTURE);
                shot.addTarget(reader.getSurface());
                addAnchorTarget(shot);
                configure(shot, true);
                Integer sensor = characteristics().get(CameraCharacteristics.SENSOR_ORIENTATION);
                shot.set(
                    CaptureRequest.JPEG_ORIENTATION,
                    CameraOrientation.jpegRotation(
                        sensor == null ? 0 : sensor, displayRotation, shotLens.front()));
                if (Build.VERSION.SDK_INT >= 31 && selected.maximumSensorMode())
                  shot.set(
                      CaptureRequest.SENSOR_PIXEL_MODE,
                      CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION);
                s.capture(
                    shot.build(),
                    new CameraCaptureSession.CaptureCallback() {
                      @Override
                      public void onCaptureCompleted(
                          CameraCaptureSession cs, CaptureRequest req, TotalCaptureResult result) {
                        if (token == generation) {
                          dispatchResult(shotLens, result);
                          main.post(() -> listener.captureResult(shotLens, result));
                        }
                      }

                      @Override
                      public void onCaptureFailed(
                          CameraCaptureSession cs, CaptureRequest req, CaptureFailure failure) {
                        if (retryPhysicalStill(token, displayRotation)) return;
                        failCapture(
                            token,
                            "El sensor rechazó la captura máxima (" + failure.getReason() + ").");
                      }
                    },
                    handler);
              } catch (CameraAccessException | IllegalArgumentException | IllegalStateException e) {
                if (retryPhysicalStill(token, displayRotation)) return;
                failCapture(token, e.getMessage());
              }
            }

            @Override
            public void onConfigureFailed(CameraCaptureSession s) {
              s.close();
              if (retryPhysicalStill(token, displayRotation)) return;
              failCapture(
                  token,
                  "Este lente no admite la sesión JPEG máxima solicitada. Prueba Auto u otro"
                      + " lente.");
            }
          });
    } catch (CameraAccessException | IllegalArgumentException | IllegalStateException e) {
      if (retryPhysicalStill(token, displayRotation)) return;
      failCapture(token, e.getMessage());
    }
  }

  private void restorePreview(int token) {
    if (token != generation || device == null) return;
    // Some HALs cannot switch directly from a physical manual JPEG stream back to AE preview.
    // Fully release that device first; reuse the lens, metering policy and GL consumer.
    if (selected.physicalId() != null && exposureControl != null && exposureControl.manualShot()) {
      previewEpoch++;
      if (session != null) {
        session.close();
        session = null;
      }
      closingForPreview = device;
      device = null;
      openRetries = 0;
      closingForPreview.close();
    } else startPreview(token);
  }

  private void failCapture(int token, String message) {
    if (token != generation) return;
    if (timeout != null) handler.removeCallbacks(timeout);
    busy = false;
    if (burst != null) {
      burst.cancel();
      burst = null;
    }
    releaseReader();
    report("Captura: " + message);
    restorePreview(token);
  }

  private void releaseReader() {
    if (reader != null) {
      reader.close();
      reader = null;
    }
  }

  public void close() {
    handler.post(this::closeInternal);
  }

  private void closeInternal() {
    generation++;
    if (burst != null) {
      burst.cancel();
      burst = null;
    }
    previewEpoch++;
    highlightGuard.reset();
    hdrAvailable = false;
    if (closingForPreview != null) {
      closingForPreview.close();
      closingForPreview = null;
    }
    if (portraitSession != null) {
      portraitSession.close();
      portraitSession = null;
    }
    busy = false;
    if (exposureControl != null) {
      exposureControl.close();
      exposureControl = null;
    }
    previewCallback = null;
    repeating = null;
    if (timeout != null) handler.removeCallbacks(timeout);
    if (session != null) {
      session.close();
      session = null;
    }
    if (device != null) {
      device.close();
      device = null;
    }
    releaseReader();
    if (logicalAnchor != null) {
      logicalAnchor.close();
      logicalAnchor = null;
    }
    if (previewSurface != null) {
      previewSurface.release();
      previewSurface = null;
    }
  }

  public void destroy() {
    handler.post(
        () -> {
          closeInternal();
          thread.quitSafely();
        });
  }

  private void startPortrait(int token) {
    if (!selected.supportsPortrait() || Build.VERSION.SDK_INT < 31) {
      report("Este lente no ofrece retrato nativo. Selecciona Foto u otro lente.");
      return;
    }
    if (portraitSession != null) portraitSession.close();
    portraitSession =
        new NativePortrait(
            context,
            manager,
            device,
            selected,
            texture,
            handler,
            new NativePortrait.Listener() {
              public void ready(Size preview, int rotation) {
                if (generation == token) {
                  Lens lens = selected.forPortrait();
                  main.post(
                      () -> {
                        if (generation == token) {
                          listener.ready(lens, preview, rotation);
                          listener.exposureInfo(
                              "Retrato · exposición e ISO Auto del fabricante"
                                  + (recipeIso.constrained()
                                      ? " · " + recipeIso.label() + " no controlable en este modo"
                                      : ""));
                        }
                      });
                }
              }

              public void captured(File file) {
                Lens lens = selected.forPortrait();
                main.post(
                    () -> {
                      if (generation == token) listener.captured(file, lens);
                      else file.delete();
                    });
              }

              public void error(String message) {
                if (generation == token) report(message);
              }
            });
    portraitSession.start();
  }

  private boolean retryPhysicalPreview(int token) {
    if (token != generation || selected.physicalId() == null || needsLogicalAnchor) return false;
    // Some HALs need a logical stream alongside an explicitly routed physical stream.
    needsLogicalAnchor = true;
    startPreview(token);
    return true;
  }

  private boolean retryPhysicalStill(int token, int rotation) {
    if (token != generation || selected.physicalId() == null || needsLogicalAnchor) return false;
    needsLogicalAnchor = true;
    releaseReader();
    still(token, rotation);
    return true;
  }

  private void ensureLogicalAnchor() throws CameraAccessException {
    if (logicalAnchor != null) return;
    StreamConfigurationMap map =
        manager
            .getCameraCharacteristics(selected.cameraId())
            .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
    Size[] sizes = map == null ? null : map.getOutputSizes(ImageFormat.YUV_420_888);
    if (sizes == null || sizes.length == 0)
      throw new IllegalArgumentException("Sin stream lógico auxiliar");
    Size size = Arrays.stream(sizes).min(Comparator.comparingLong(CameraEngine::area)).get();
    logicalAnchor =
        ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.YUV_420_888, 2);
    logicalAnchor.setOnImageAvailableListener(
        r -> {
          try (android.media.Image ignored = r.acquireLatestImage()) {
          } catch (IllegalStateException ignored) {
          }
        },
        handler);
  }

  private void addAnchorTarget(CaptureRequest.Builder request) {
    if (needsLogicalAnchor && logicalAnchor != null) request.addTarget(logicalAnchor.getSurface());
  }

  private void dispatchResult(Lens lens, TotalCaptureResult result) {
    String active = result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
    Set<String> physical = new HashSet<>(result.getPhysicalCameraResults().keySet());
    main.post(() -> listener.cameraResult(lens, active, physical));
  }

  private CaptureRequest.Builder request(int template) throws CameraAccessException {
    return selected.physicalId() == null
        ? device.createCaptureRequest(template)
        : device.createCaptureRequest(template, Collections.singleton(selected.physicalId()));
  }

  private <T> void physicalControl(
      CaptureRequest.Builder builder, CaptureRequest.Key<T> key, T value) {
    builder.set(key, value);
    if (selected.physicalId() != null && physicalRequestKeys.contains(key))
      builder.setPhysicalCameraKey(key, value, selected.physicalId());
  }
}
