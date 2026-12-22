package com.luma.camera;

/** Keep recipe ISO where possible. Extra frames may never force an unsafe longer shutter. */
final class HdrBracket {
  static ExposurePlan.Plan reference(
      ExposurePlan.Plan base, ExposurePlan.Limits limits, IsoSetting setting, boolean face) {
    if (base == null || setting.constrained() || !face || base.time() <= 16666667) return base;
    double energy = (double) base.iso() * base.time();
    int iso = Math.min(limits.maxIso(), Math.max(base.iso(), (int) Math.ceil(energy / 16666667)));
    long time = Math.max(limits.minTime(), Math.round(energy / iso));
    return new ExposurePlan.Plan(
        iso, time, Math.max(limits.minFrame(), time), base.boost(), false, false);
  }

  static ExposurePlan.Plan frame(
      ExposurePlan.Plan base, ExposurePlan.Limits limits, int index, boolean face) {
    double energy = (double) base.iso() * base.time() * (index == 1 ? .25 : 2);
    long cap = index == 1 ? base.time() : Math.max(base.time(), face ? 16666667L : 33333333L);
    long time =
        Math.max(
            limits.minTime(),
            Math.min(
                Math.min(limits.maxTime(), limits.maxFrame()),
                Math.min(cap, Math.round(energy / base.iso()))));
    int iso = base.iso();
    if (index == 1 && time == limits.minTime())
      iso = Math.max(limits.minIso(), Math.min(iso, (int) Math.round(energy / time)));
    return new ExposurePlan.Plan(
        iso, time, Math.max(limits.minFrame(), time), base.boost(), iso != base.iso(), false);
  }
}
