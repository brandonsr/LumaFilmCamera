package com.luma.camera;

import java.nio.ByteBuffer;

/** Raw-preview highlight protection. Deliberately bounded; never evaluates the film look. */
final class SceneMeter {
  record Stats(float clipped, float p98, float mean) {}

  static Stats analyze(ByteBuffer rgba, int pixels) {
    int[] histogram = new int[256];
    int clipped = 0;
    double sum = 0;
    for (int p = 0; p < pixels; p++) {
      int i = p * 4, r = rgba.get(i) & 255, g = rgba.get(i + 1) & 255, b = rgba.get(i + 2) & 255;
      int y = (54 * r + 183 * g + 19 * b + 128) >> 8;
      histogram[y]++;
      sum += y;
      if (y >= 250) clipped++;
    }
    int count = 0, p98 = 255;
    for (int i = 0; i < 256; i++) {
      count += histogram[i];
      if (count >= Math.ceil(pixels * .98)) {
        p98 = i;
        break;
      }
    }
    return new Stats(clipped / (float) pixels, p98 / 255f, (float) (sum / (pixels * 255.0)));
  }

  private int steps;
  private long changedAt;

  float ev() {
    return -steps / 3f;
  }

  void reset() {
    steps = 0;
    changedAt = 0;
  }

  boolean update(Stats stats, long now, int userEv) {
    if (userEv != 0) {
      boolean changed = steps != 0;
      reset();
      return changed;
    }
    if (now - changedAt < 400) return false;
    int wanted = steps;
    // Ignore isolated lamps/reflections. At most one stop, to avoid sacrificing the subject.
    if (stats.clipped() > .025f) wanted = Math.min(3, steps + (stats.clipped() > .15f ? 2 : 1));
    else if (stats.p98() < .82f && now - changedAt >= 750) wanted = Math.max(0, steps - 1);
    if (wanted == steps) return false;
    steps = wanted;
    changedAt = now;
    return true;
  }
}
