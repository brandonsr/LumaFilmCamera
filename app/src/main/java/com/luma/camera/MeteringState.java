package com.luma.camera;

/** Continuous exposure history. Fresh arrival alone does not make a sensor frame current. */
final class MeteringState {
  private long timestamp, previousTimestamp, observedAt;
  private double energy, previousEnergy;
  private Integer compensation;
  private int samples;
  private boolean settled, focusing, timestampFresh;

  void reset() {
    samples = 0;
    timestamp = previousTimestamp = observedAt = 0;
  }

  void observe(
      int iso,
      long time,
      int boost,
      long sensorTimestamp,
      long now,
      boolean realtime,
      Integer comp,
      boolean aeSettled,
      boolean afScanning) {
    if (iso <= 0 || time <= 0 || boost <= 0 || sensorTimestamp <= timestamp) return;
    if (!java.util.Objects.equals(compensation, comp)) samples = 0;
    previousEnergy = energy;
    previousTimestamp = timestamp;
    energy = (double) iso * time * boost;
    timestamp = sensorTimestamp;
    observedAt = now;
    compensation = comp;
    settled = aeSettled;
    focusing = afScanning;
    // Reject results queued before a pause/session switch, even if delivered just now.
    long age = now - sensorTimestamp / 1000000;
    timestampFresh = !realtime || age >= -50 && age <= Math.max(350, time / 1000000 + 150);
    samples++;
  }

  boolean fresh(long now, Integer expected) {
    return samples > 0
        && timestampFresh
        && now - observedAt <= 250
        && (expected == null
            || compensation == null
            || java.util.Objects.equals(compensation, expected));
  }

  boolean ready(long now, Integer expected) {
    return ready(now, expected, true);
  }

  boolean ready(long now, Integer expected, boolean requireFocus) {
    return fresh(now, expected)
        && settled
        && (!requireFocus || !focusing)
        && samples >= 2
        && timestamp > previousTimestamp
        && timestamp - previousTimestamp <= 350000000L
        && previousEnergy > 0
        && Math.abs(Math.log(energy / previousEnergy) / Math.log(2)) <= .12;
  }
}
