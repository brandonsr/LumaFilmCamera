package com.luma.camera;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.hardware.camera2.*;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.Face;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.RggbChannelVector;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.hardware.camera2.params.TonemapCurve;
import android.os.*;
import android.util.Range;
import java.util.*;
import java.util.function.Consumer;

/** Scene metering stays automatic. A settled reading supplies the full-resolution exposure. */
final class CameraExposure {
  private final CameraCharacteristics characteristics;
  private final CameraEngine.Lens lens;
  private final List<CaptureRequest.Key<?>> keys;
  private final List<CaptureRequest.Key<?>> logicalKeys;
  private final Handler handler;
  private final Consumer<String> info;
  private IsoSetting setting = IsoSetting.auto();
  private CaptureResult latest, shotMeter;
  private final MeteringState metering = new MeteringState();
  private long lastMeteringWaitMs;
  private long measuredAt, announcedAt;
  private int sampleCount, sequence;
  private boolean closed, shotFace;
  private ExposurePlan.Plan shotPlan;
  private Integer expectedCompensation;
  private Rect faceRegion, appliedFace;
  private long faceSeenAt, faceAppliedAt;
  private final int faceMode;
  private final boolean manual, lock, priority, boostControl, realtime;
  private final ExposurePlan.Limits limits;

  CameraExposure(
      CameraManager manager,
      CameraEngine.Lens lens,
      List<CaptureRequest.Key<?>> physicalKeys,
      Handler handler,
      Consumer<String> info)
      throws CameraAccessException {
    this.lens = lens;
    this.handler = handler;
    this.info = info;
    characteristics =
        manager.getCameraCharacteristics(
            lens.physicalId() == null ? lens.cameraId() : lens.physicalId());
    realtime =
        Objects.equals(
            characteristics.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE),
            CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME);
    keys =
        lens.physicalId() == null ? characteristics.getAvailableCaptureRequestKeys() : physicalKeys;
    logicalKeys =
        manager.getCameraCharacteristics(lens.cameraId()).getAvailableCaptureRequestKeys();
    int[] faceModes =
        characteristics.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES);
    faceMode = faceModes == null ? 0 : Arrays.stream(faceModes).max().orElse(0);
    int[] caps = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
    Range<Integer> iso = characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
    Range<Long> times = characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
    Long maxFrame = characteristics.get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION);
    manual =
        caps != null
            && Arrays.stream(caps)
                .anyMatch(
                    n -> n == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
            && iso != null
            && times != null
            && maxFrame != null
            && supports(CaptureRequest.CONTROL_AE_MODE)
            && supports(CaptureRequest.SENSOR_SENSITIVITY)
            && supports(CaptureRequest.SENSOR_EXPOSURE_TIME)
            && supports(CaptureRequest.SENSOR_FRAME_DURATION);
    lock =
        Boolean.TRUE.equals(characteristics.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE))
            && supports(CaptureRequest.CONTROL_AE_LOCK);
    boolean p = false;
    if (Build.VERSION.SDK_INT >= 36 && lens.physicalId() == null) {
      int[] modes = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_PRIORITY_MODES);
      p =
          modes != null
              && Arrays.stream(modes)
                  .anyMatch(
                      n -> n == CaptureRequest.CONTROL_AE_PRIORITY_MODE_SENSOR_SENSITIVITY_PRIORITY)
              && supports(CaptureRequest.CONTROL_AE_PRIORITY_MODE)
              && supports(CaptureRequest.SENSOR_SENSITIVITY);
    }
    priority = p;
    boostControl = supports(CaptureRequest.CONTROL_POST_RAW_SENSITIVITY_BOOST);
    Range<Integer> boosts =
        characteristics.get(CameraCharacteristics.CONTROL_POST_RAW_SENSITIVITY_BOOST_RANGE);
    StreamConfigurationMap map =
        characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
    if (Build.VERSION.SDK_INT >= 31 && lens.maximumSensorMode())
      map =
          characteristics.get(
              CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION);
    long minFrame = 0;
    try {
      if (map != null) minFrame = map.getOutputMinFrameDuration(ImageFormat.JPEG, lens.photoSize());
    } catch (IllegalArgumentException ignored) {
    }
    limits =
        new ExposurePlan.Limits(
            iso == null ? 1 : iso.getLower(),
            iso == null ? 1000000 : iso.getUpper(),
            times == null ? 1 : times.getLower(),
            times == null ? 1000000000L : times.getUpper(),
            minFrame,
            maxFrame == null ? 1000000000L : maxFrame,
            boosts == null ? 100 : boosts.getLower(),
            boosts == null ? 100 : boosts.getUpper());
  }

  private boolean supports(CaptureRequest.Key<?> key) {
    return keys != null && keys.contains(key);
  }

  private <T> void set(CaptureRequest.Builder b, CaptureRequest.Key<T> key, T value) {
    if (lens.physicalId() == null) b.set(key, value);
    else {
      // Some multi-camera HALs keep AE active on routed sensors unless the logical request
      // also carries the manual controls. Mirror supported keys, then set the physical value.
      if (logicalKeys != null && logicalKeys.contains(key)) b.set(key, value);
      b.setPhysicalCameraKey(key, value, lens.physicalId());
    }
  }

  void recipe(IsoSetting value) {
    setting = value;
    shotPlan = null;
  }

  void preview(CaptureRequest.Builder request) {
    if (supports(CaptureRequest.CONTROL_AE_MODE))
      set(request, CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
    Integer compensation = request.get(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION);
    if (!Objects.equals(expectedCompensation, compensation)) metering.reset();
    expectedCompensation = compensation;
    if (lock) set(request, CaptureRequest.CONTROL_AE_LOCK, false);
    if (Build.VERSION.SDK_INT >= 36 && priority) {
      boolean fixed = setting.mode() == IsoSetting.Mode.FIXED;
      request.set(
          CaptureRequest.CONTROL_AE_PRIORITY_MODE,
          fixed
              ? CaptureRequest.CONTROL_AE_PRIORITY_MODE_SENSOR_SENSITIVITY_PRIORITY
              : CaptureRequest.CONTROL_AE_PRIORITY_MODE_OFF);
      request.set(
          CaptureRequest.SENSOR_SENSITIVITY,
          fixed ? Math.max(limits.minIso(), Math.min(limits.maxIso(), setting.minimum())) : null);
    }
    if (faceMode != 0 && supports(CaptureRequest.STATISTICS_FACE_DETECT_MODE))
      set(request, CaptureRequest.STATISTICS_FACE_DETECT_MODE, faceMode);
    applyFace(request);
    int[] bands = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_ANTIBANDING_MODES);
    if (bands != null
        && Arrays.stream(bands).anyMatch(n -> n == CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_AUTO)
        && supports(CaptureRequest.CONTROL_AE_ANTIBANDING_MODE))
      set(
          request,
          CaptureRequest.CONTROL_AE_ANTIBANDING_MODE,
          CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_AUTO);
  }

  /**
   * Called only on the camera handler; a disappearing face expires instead of locking old metering.
   */
  boolean updateFace(CaptureRequest.Builder request) {
    if (!supports(CaptureRequest.CONTROL_AE_REGIONS)) return false;
    Integer max = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
    if (max == null || max == 0) return false;
    long now = SystemClock.elapsedRealtime();
    Rect face = now - faceSeenAt <= 800 ? faceRegion : null;
    if (Objects.equals(appliedFace, face) || now - faceAppliedAt < 500) return false;
    // Ignore small detector jitter: changing regions on every frame prevents AE convergence.
    if (face != null
        && appliedFace != null
        && Math.abs(face.centerX() - appliedFace.centerX()) < face.width() / 5
        && Math.abs(face.centerY() - appliedFace.centerY()) < face.height() / 5
        && Math.abs(face.width() - appliedFace.width()) < face.width() / 4) return false;
    appliedFace = face == null ? null : new Rect(face);
    faceAppliedAt = now;
    metering.reset();
    applyFace(request);
    return true;
  }

  private void applyFace(CaptureRequest.Builder request) {
    Integer max = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
    if (max == null || max == 0 || !supports(CaptureRequest.CONTROL_AE_REGIONS)) return;
    Rect active = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
    if (active == null) return;
    Rect crop = latest == null ? null : latest.get(CaptureResult.SCALER_CROP_REGION);
    Rect area = crop == null ? new Rect(active) : new Rect(crop);
    if (!area.intersect(active) || area.isEmpty()) return;
    Rect face = appliedFace == null ? null : new Rect(appliedFace);
    if (face == null || !face.intersect(area) || face.isEmpty()) {
      set(
          request,
          CaptureRequest.CONTROL_AE_REGIONS,
          new MeteringRectangle[] {new MeteringRectangle(area, 0)});
      Integer af = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
      if (af != null && af > 0 && supports(CaptureRequest.CONTROL_AF_REGIONS))
        set(
            request,
            CaptureRequest.CONTROL_AF_REGIONS,
            new MeteringRectangle[] {new MeteringRectangle(area, 0)});
      return;
    }
    MeteringRectangle subject = new MeteringRectangle(face, 800);
    // A low-weight full scene region keeps the sky/background involved when the HAL supports it.
    set(
        request,
        CaptureRequest.CONTROL_AE_REGIONS,
        max > 1
            ? new MeteringRectangle[] {subject, new MeteringRectangle(area, 200)}
            : new MeteringRectangle[] {subject});
    Integer maxAf = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
    if (maxAf != null && maxAf > 0 && supports(CaptureRequest.CONTROL_AF_REGIONS))
      set(request, CaptureRequest.CONTROL_AF_REGIONS, new MeteringRectangle[] {subject});
  }

  boolean hasFace() {
    return faceRegion != null && SystemClock.elapsedRealtime() - faceSeenAt <= 800;
  }

  void observe(TotalCaptureResult result) {
    if (closed) return;
    CaptureResult sample =
        lens.physicalId() == null
            ? result
            : result.getPhysicalCameraResults().get(lens.physicalId());
    // Logical readings cannot stand in for a different physical sensor's exposure.
    if (sample == null) return;
    latest = sample;
    Face[] faces = sample.get(CaptureResult.STATISTICS_FACES);
    // Physical face coordinates must come from the same physical result, never from another lens.
    if (faces != null) {
      Face best = null;
      for (Face f : faces)
        if (f.getScore() >= 50
            && (best == null
                || (long) f.getBounds().width() * f.getBounds().height()
                    > (long) best.getBounds().width() * best.getBounds().height())) best = f;
      if (best != null) {
        faceRegion = best.getBounds();
        faceSeenAt = SystemClock.elapsedRealtime();
      }
    }
    measuredAt = SystemClock.elapsedRealtime();
    sampleCount++;
    Integer iso = sample.get(CaptureResult.SENSOR_SENSITIVITY);
    Long time = sample.get(CaptureResult.SENSOR_EXPOSURE_TIME);
    Integer boost = sample.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST);
    Long timestamp = sample.get(CaptureResult.SENSOR_TIMESTAMP);
    Integer ae = sample.get(CaptureResult.CONTROL_AE_STATE);
    Integer af = sample.get(CaptureResult.CONTROL_AF_STATE);
    if (timestamp != null && (iso != null && time != null || !manual))
      metering.observe(
          iso == null ? 1 : iso,
          time == null ? 1 : time,
          boost == null ? 100 : boost,
          timestamp,
          measuredAt,
          realtime,
          sample.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION),
          ae == null
              || ae == CaptureResult.CONTROL_AE_STATE_CONVERGED
              || ae == CaptureResult.CONTROL_AE_STATE_LOCKED
              || ae == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED,
          Objects.equals(af, CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN)
              || Objects.equals(af, CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN));
    if (measuredAt - announcedAt > 600) {
      announcedAt = measuredAt;

      String policy =
          !setting.constrained()
              ? setting.mode() == IsoSetting.Mode.UNRECOGNIZED
                  ? " · ISO de receta sin reconocer; Auto"
                  : ""
              : " · "
                  + setting.label()
                  + (priority && setting.mode() == IsoSetting.Mode.FIXED
                      ? " (prioridad ISO)"
                      : manual ? " al disparar" : " no controlable; Auto del lente");
      info.accept("AE · " + measurement(iso, time) + policy);
    }
  }

  void resumeFocus(CameraCaptureSession session, CaptureRequest.Builder request)
      throws CameraAccessException {
    if (!supports(CaptureRequest.CONTROL_AF_TRIGGER)
        || Objects.equals(
            request.get(CaptureRequest.CONTROL_AF_MODE), CaptureRequest.CONTROL_AF_MODE_OFF))
      return;
    set(request, CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL);
    try {
      session.capture(request.build(), null, handler);
    } finally {
      set(request, CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
    }
  }

  void prepare(
      CameraCaptureSession session,
      CaptureRequest.Builder repeating,
      CameraCaptureSession.CaptureCallback callback,
      Runnable capture,
      Runnable unavailable) {
    final int token = ++sequence;
    final long started = SystemClock.elapsedRealtime();
    shotPlan = null;
    lastMeteringWaitMs = 0;
    if (Objects.equals(
            repeating.get(CaptureRequest.CONTROL_AF_MODE), CaptureRequest.CONTROL_AF_MODE_AUTO)
        && supports(CaptureRequest.CONTROL_AF_TRIGGER)) {
      try {
        set(repeating, CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
        session.capture(repeating.build(), callback, handler);
      } catch (CameraAccessException | IllegalArgumentException | IllegalStateException ignored) {
      } finally {
        set(repeating, CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
      }
    }
    // Continuous AF/AE has already done the work. Do not restart it on every shutter press.
    if (metering.ready(started, expectedCompensation) && makePlan()) {
      announcePlan();
      capture.run();
      return;
    }
    info.accept("Midiendo luz…");
    handler.post(
        new Runnable() {
          long lockRequested;

          public void run() {
            if (closed || token != sequence) return;
            long now = SystemClock.elapsedRealtime();
            boolean ready = metering.ready(now, expectedCompensation, now - started < 500);
            if (ready && makePlan()) {
              lastMeteringWaitMs = now - started;
              announcePlan();
              capture.run();
              return;
            }
            // Limited hardware can keep native AE, but only after an acknowledged lock.
            if (ready && !manual && lock && lockRequested == 0) {
              try {
                set(repeating, CaptureRequest.CONTROL_AE_LOCK, true);
                session.setRepeatingRequest(repeating.build(), callback, handler);
                lockRequested = now;
              } catch (CameraAccessException
                  | IllegalArgumentException
                  | IllegalStateException ignored) {
                lockRequested = -1;
              }
            }
            Integer ae = latest == null ? null : latest.get(CaptureResult.CONTROL_AE_STATE);
            if (ready
                && !manual
                && (lockRequested > 0 && Objects.equals(ae, CaptureResult.CONTROL_AE_STATE_LOCKED)
                    || !lock)) {
              lastMeteringWaitMs = now - started;
              capture.run();
              return;
            }
            if (now - started >= 1200) {
              lastMeteringWaitMs = now - started;
              // Never fall through to an unmetered, single-frame AE shot in a new JPEG session.
              unavailable.run();
              return;
            }
            handler.postDelayed(this, 30);
          }
        });
  }

  private boolean makePlan() {
    if (!manual || latest == null) return false;
    Integer iso = latest.get(CaptureResult.SENSOR_SENSITIVITY);
    Long time = latest.get(CaptureResult.SENSOR_EXPOSURE_TIME);
    Integer boost = latest.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST);
    if (iso == null
        || time == null
        || iso <= 0
        || time <= 0
        || boost != null && (boost <= 0 || boost != 100 && !boostControl)) return false;
    shotMeter = latest;
    shotFace = hasFace();
    shotPlan = ExposurePlan.calculate(setting, iso, time, boost == null ? 100 : boost, limits);
    return true;
  }

  private void announcePlan() {
    info.accept(
        "Disparo · "
            + measurement(shotPlan.iso(), shotPlan.time())
            + (shotPlan.isoLimited() ? " · ISO ajustado al límite del lente" : "")
            + (shotPlan.timeLimited() ? " · límite de luz/velocidad del sensor" : ""));
  }

  boolean matchesFrame(long timestamp) {
    if (latest == null
        || !metering.ready(SystemClock.elapsedRealtime(), expectedCompensation, false))
      return false;
    Long sensor = latest.get(CaptureResult.SENSOR_TIMESTAMP);
    return sensor != null && Math.abs(timestamp - sensor) <= 150000000L;
  }

  void resetMetering() {
    metering.reset();
    latest = null;
  }

  void optimizeHdrReference() {
    // Auto ISO may trade available sensor sensitivity for a faster face exposure, keeping
    // measured brightness. A recipe's fixed/ranged ISO remains the user's constraint.
    ExposurePlan.Plan improved = HdrBracket.reference(shotPlan, limits, setting, shotFace);
    if (improved != shotPlan) {
      shotPlan = improved;
      announcePlan();
    }
  }

  boolean supportsHdr() {
    return manual;
  }

  void bracket(CaptureRequest.Builder shot, int index) {
    if (shotPlan == null) return;
    ExposurePlan.Plan base = shotPlan;
    try {
      if (index != 0) shotPlan = HdrBracket.frame(base, limits, index, shotFace);
      still(shot);
      // Carry the measured white point into the new JPEG session; locking a fresh AWB state
      // could instead lock a default/unknown white point on some HALs.
      RggbChannelVector gains =
          shotMeter == null ? null : shotMeter.get(CaptureResult.COLOR_CORRECTION_GAINS);
      ColorSpaceTransform transform =
          shotMeter == null ? null : shotMeter.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
      int[] capabilities =
          characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
      boolean colorManual =
          capabilities != null
              && Arrays.stream(capabilities)
                  .anyMatch(
                      n ->
                          n
                              == CameraCharacteristics
                                  .REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING);
      if (colorManual
          && gains != null
          && transform != null
          && supports(CaptureRequest.CONTROL_AWB_MODE)
          && supports(CaptureRequest.COLOR_CORRECTION_MODE)
          && supports(CaptureRequest.COLOR_CORRECTION_GAINS)
          && supports(CaptureRequest.COLOR_CORRECTION_TRANSFORM)) {
        set(shot, CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF);
        set(
            shot,
            CaptureRequest.COLOR_CORRECTION_MODE,
            CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX);
        set(shot, CaptureRequest.COLOR_CORRECTION_GAINS, gains);
        set(shot, CaptureRequest.COLOR_CORRECTION_TRANSFORM, transform);
      }
      // Use a known sRGB response when available instead of frame-dependent vendor contrast.
      int[] toneModes = characteristics.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES);
      Integer maxPoints = characteristics.get(CameraCharacteristics.TONEMAP_MAX_CURVE_POINTS);
      if (toneModes != null
          && Arrays.stream(toneModes).anyMatch(n -> n == CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE)
          && maxPoints != null
          && maxPoints >= 16
          && supports(CaptureRequest.TONEMAP_MODE)
          && supports(CaptureRequest.TONEMAP_CURVE)) {
        int n = Math.min(64, maxPoints);
        float[] curve = new float[n * 2];
        for (int j = 0; j < n; j++) {
          double v = Math.pow(j / (n - 1.0), 2);
          curve[j * 2] = (float) v;
          curve[j * 2 + 1] =
              (float) (v <= .0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - .055);
        }
        set(shot, CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE);
        set(shot, CaptureRequest.TONEMAP_CURVE, new TonemapCurve(curve, curve, curve));
      }
      Float focus = shotMeter == null ? null : shotMeter.get(CaptureResult.LENS_FOCUS_DISTANCE);
      if (focus != null
          && supports(CaptureRequest.LENS_FOCUS_DISTANCE)
          && supports(CaptureRequest.CONTROL_AF_MODE)) {
        set(shot, CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
        set(shot, CaptureRequest.LENS_FOCUS_DISTANCE, focus);
      }
    } finally {
      shotPlan = base;
    }
  }

  void still(CaptureRequest.Builder shot) {
    if (shotPlan != null) {
      if (Build.VERSION.SDK_INT >= 36 && priority)
        shot.set(
            CaptureRequest.CONTROL_AE_PRIORITY_MODE, CaptureRequest.CONTROL_AE_PRIORITY_MODE_OFF);
      set(shot, CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
      set(shot, CaptureRequest.SENSOR_SENSITIVITY, shotPlan.iso());
      set(shot, CaptureRequest.SENSOR_EXPOSURE_TIME, shotPlan.time());
      set(shot, CaptureRequest.SENSOR_FRAME_DURATION, shotPlan.frame());
      if (boostControl)
        set(shot, CaptureRequest.CONTROL_POST_RAW_SENSITIVITY_BOOST, shotPlan.boost());
    } else if (lock
        && latest != null
        && Objects.equals(
            latest.get(CaptureResult.CONTROL_AE_STATE), CaptureResult.CONTROL_AE_STATE_LOCKED))
      set(shot, CaptureRequest.CONTROL_AE_LOCK, true);
  }

  boolean manualShot() {
    return shotPlan != null;
  }

  static String measurement(Integer iso, Long time) {
    String speed =
        time == null || time <= 0
            ? ""
            : time < 1000000000L
                ? " · 1/" + Math.max(1, Math.round(1000000000.0 / time)) + " s"
                : String.format(Locale.US, " · %.2f s", time / 1000000000.0);
    return (iso == null ? "ISO Auto" : "ISO " + iso) + speed;
  }

  void close() {
    closed = true;
    sequence++;
    latest = null;
    metering.reset();
  }
}
