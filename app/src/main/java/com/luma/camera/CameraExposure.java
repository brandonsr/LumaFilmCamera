package com.luma.camera;

import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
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
  private CaptureResult latest;
  private long measuredAt, announcedAt;
  private int sampleCount, sequence;
  private boolean closed;
  private ExposurePlan.Plan shotPlan;
  private Integer expectedCompensation;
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
    expectedCompensation = request.get(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION);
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
    int[] bands = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_ANTIBANDING_MODES);
    if (bands != null
        && Arrays.stream(bands).anyMatch(n -> n == CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_AUTO)
        && supports(CaptureRequest.CONTROL_AE_ANTIBANDING_MODE))
      set(
          request,
          CaptureRequest.CONTROL_AE_ANTIBANDING_MODE,
          CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_AUTO);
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
    measuredAt = SystemClock.elapsedRealtime();
    sampleCount++;
    if (measuredAt - announcedAt > 600) {
      announcedAt = measuredAt;
      Integer iso = sample.get(CaptureResult.SENSOR_SENSITIVITY);
      Long time = sample.get(CaptureResult.SENSOR_EXPOSURE_TIME);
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
      Runnable capture) {
    final int token = ++sequence, initialCount = sampleCount;
    final long started = SystemClock.elapsedRealtime();
    shotPlan = null;
    try {
      if (supports(CaptureRequest.CONTROL_AF_TRIGGER)
          && !Objects.equals(
              repeating.get(CaptureRequest.CONTROL_AF_MODE), CaptureRequest.CONTROL_AF_MODE_OFF))
        set(repeating, CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
      if (supports(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER))
        set(
            repeating,
            CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
            CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_START);
      session.capture(repeating.build(), callback, handler);
    } catch (CameraAccessException | IllegalArgumentException | IllegalStateException ignored) {
      // Continuous AE still provides readings when a vendor does not implement the trigger.
    } finally {
      if (supports(CaptureRequest.CONTROL_AF_TRIGGER))
        set(repeating, CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
      if (supports(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER))
        set(
            repeating,
            CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
            CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_IDLE);
    }
    handler.postDelayed(
        new Runnable() {
          long lockRequested;

          @Override
          public void run() {
            if (closed || token != sequence) return;
            long now = SystemClock.elapsedRealtime();
            Integer ae = latest == null ? null : latest.get(CaptureResult.CONTROL_AE_STATE);
            Integer af = latest == null ? null : latest.get(CaptureResult.CONTROL_AF_STATE);
            Integer measuredCompensation =
                latest == null ? null : latest.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION);
            boolean compensationMatches =
                measuredCompensation == null
                    || expectedCompensation == null
                    || measuredCompensation.equals(expectedCompensation);
            Long timestamp = latest == null ? null : latest.get(CaptureResult.SENSOR_TIMESTAMP);
            boolean afterShutter = !realtime || timestamp == null || timestamp / 1000000 >= started;
            boolean fresh =
                sampleCount >= initialCount + 2
                    && now - measuredAt < 1000
                    && compensationMatches
                    && afterShutter;
            boolean settled =
                ae == null
                    ? sampleCount >= initialCount + 3
                    : ae == CaptureResult.CONTROL_AE_STATE_CONVERGED
                        || ae == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED
                        || ae == CaptureResult.CONTROL_AE_STATE_LOCKED;
            boolean focusing =
                Objects.equals(af, CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN)
                    || Objects.equals(af, CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN);
            if (now - started < 2500
                && (!fresh || !settled || (focusing && now - started < 1000))) {
              handler.postDelayed(this, 60);
              return;
            }
            if (fresh && lock && lockRequested == 0) {
              try {
                set(repeating, CaptureRequest.CONTROL_AE_LOCK, true);
                session.setRepeatingRequest(repeating.build(), callback, handler);
                lockRequested = now;
                handler.postDelayed(this, 60);
                return;
              } catch (CameraAccessException
                  | IllegalArgumentException
                  | IllegalStateException ignored) {
                lockRequested = -1;
              }
            }
            if (lockRequested > 0
                && !Objects.equals(ae, CaptureResult.CONTROL_AE_STATE_LOCKED)
                && now - lockRequested < 450) {
              handler.postDelayed(this, 60);
              return;
            }
            if (fresh && manual && latest != null) {
              Integer iso = latest.get(CaptureResult.SENSOR_SENSITIVITY);
              Long time = latest.get(CaptureResult.SENSOR_EXPOSURE_TIME);
              Integer boost = latest.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST);
              if (iso != null
                  && time != null
                  && iso > 0
                  && time > 0
                  && (boost == null || boost > 0 && (boost == 100 || boostControl)))
                shotPlan =
                    ExposurePlan.calculate(setting, iso, time, boost == null ? 100 : boost, limits);
            }
            if (shotPlan != null)
              info.accept(
                  "Disparo · "
                      + measurement(shotPlan.iso(), shotPlan.time())
                      + (shotPlan.isoLimited() ? " · ISO ajustado al límite del lente" : "")
                      + (shotPlan.timeLimited() ? " · límite de luz/velocidad del sensor" : ""));
            else if (setting.constrained()
                && !(priority && setting.mode() == IsoSetting.Mode.FIXED))
              info.accept(
                  "El lente no permite aplicar "
                      + setting.label()
                      + "; se usará exposición e ISO Auto.");
            capture.run();
          }
        },
        100);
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
  }
}
