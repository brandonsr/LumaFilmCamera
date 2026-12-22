package com.luma.camera;

/** Transfer a metered exposure to the final sensor request, keeping brightness at recipe ISO. */
final class ExposurePlan {
  record Limits(
      int minIso,
      int maxIso,
      long minTime,
      long maxTime,
      long minFrame,
      long maxFrame,
      int minBoost,
      int maxBoost) {}

  record Plan(int iso, long time, long frame, int boost, boolean isoLimited, boolean timeLimited) {}

  static Plan calculate(
      IsoSetting setting, int measuredIso, long measuredTime, int measuredBoost, Limits limits) {
    if (measuredIso <= 0 || measuredTime <= 0 || measuredBoost <= 0)
      throw new IllegalArgumentException("Missing exposure measurement");
    int wanted = setting.choose(measuredIso);
    int iso = Math.max(limits.minIso, Math.min(limits.maxIso, wanted));
    int boost =
        Math.max(
            limits.minBoost,
            Math.min(limits.maxBoost, setting.constrained() ? 100 : measuredBoost));
    double wantedTime = measuredTime * ((double) measuredIso / iso) * measuredBoost / boost;
    // A very high recipe ISO can require a shutter faster than the sensor permits.
    // Lower ISO only in that impossible case, rather than knowingly clipping the photograph.
    if (wantedTime < limits.minTime) {
      int safeIso =
          (int)
              Math.floor(
                  measuredTime
                      * (double) measuredIso
                      * measuredBoost
                      / (limits.minTime * (double) boost));
      iso = Math.max(limits.minIso, Math.min(iso, safeIso));
      wantedTime = measuredTime * ((double) measuredIso / iso) * measuredBoost / boost;
    }
    long maxTime = Math.min(limits.maxTime, limits.maxFrame);
    long time = Math.max(limits.minTime, Math.min(maxTime, Math.round(wantedTime)));
    long frame = Math.min(limits.maxFrame, Math.max(limits.minFrame, time));
    return new Plan(
        iso,
        time,
        frame,
        boost,
        iso != wanted,
        wantedTime < limits.minTime || wantedTime > maxTime);
  }
}
