package com.luma.camera;

/** Exposure-invariant gradient alignment and conservative, linear-light HDR fusion. */
final class HdrMath {
  private static final int[] NONE = new int[0];
  private static final double[] NO_RATIOS = new double[0];
  private static final float[] NO_CONFIDENCE = new float[0];
  private static final float[] LINEAR = new float[256];
  private static final int[] ENCODE = new int[65536];

  static {
    for (int i = 0; i < 256; i++) {
      double v = i / 255.0;
      LINEAR[i] = (float) (v <= .04045 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4));
    }
    for (int i = 0; i < ENCODE.length; i++) {
      double v = i / 65535.0;
      ENCODE[i] =
          (int) Math.round(255 * (v <= .0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - .055));
    }
  }

  static final class Image {
    final int width, height;
    final int[] pixels;
    final float[] log;

    Image(int width, int height, int[] pixels) {
      this.width = width;
      this.height = height;
      this.pixels = pixels;
      log = new float[pixels.length];
      for (int i = 0; i < pixels.length; i++)
        log[i] = (float) Math.log(.015 + luminance(pixels[i]));
    }
  }

  record Shift(int x, int y, double score) {
    boolean usable() {
      return score >= .6;
    }
  }

  static Shift align(Image base, Image alt, int radius, int initialX, int initialY) {
    double best = -2;
    int bx = initialX, by = initialY;
    for (int dy = initialY - radius; dy <= initialY + radius; dy++)
      for (int dx = initialX - radius; dx <= initialX + radius; dx++) {
        double score = score(base, alt, dx, dy, 3);
        double ranked = score - .00001 * (dx * dx + dy * dy);
        if (ranked > best) {
          best = ranked;
          bx = dx;
          by = dy;
        }
      }
    return new Shift(bx, by, score(base, alt, bx, by, 2));
  }

  static double score(Image b, Image a, int dx, int dy, int stride) {
    double cross = 0, bb = 0, aa = 0;
    int samples = 0;
    int x0 = Math.max(2, 2 - dx), x1 = Math.min(b.width - 2, a.width - 2 - dx);
    int y0 = Math.max(2, 2 - dy), y1 = Math.min(b.height - 2, a.height - 2 - dy);
    for (int y = y0; y < y1; y += stride)
      for (int x = x0; x < x1; x += stride) {
        int bi = y * b.width + x, ai = (y + dy) * a.width + x + dx;
        if (max(b.pixels[bi]) > 248
            || max(a.pixels[ai]) > 248
            || max(b.pixels[bi]) < 12
            || max(a.pixels[ai]) < 8) continue;
        double bx = b.log[bi + 1] - b.log[bi - 1], by = b.log[bi + b.width] - b.log[bi - b.width];
        double ax = a.log[ai + 1] - a.log[ai - 1], ay = a.log[ai + a.width] - a.log[ai - a.width];
        // Limit the influence of a single moving, high-contrast edge.
        double norm = Math.max(.05, Math.sqrt((bx * bx + by * by) * (ax * ax + ay * ay)));
        cross += (bx * ax + by * ay) / norm;
        bb += (bx * bx + by * by) / norm;
        aa += (ax * ax + ay * ay) / norm;
        if (norm > .05) samples++;
      }
    if (samples < 12 || bb * aa < 1e-6) return -1;
    return cross / Math.sqrt(bb * aa);
  }

  static int max(int pixel) {
    return Math.max((pixel >> 16) & 255, Math.max((pixel >> 8) & 255, pixel & 255));
  }

  static float luminance(int pixel) {
    return .2126f * LINEAR[(pixel >> 16) & 255]
        + .7152f * LINEAR[(pixel >> 8) & 255]
        + .0722f * LINEAR[pixel & 255];
  }

  /**
   * Confidence combines patch agreement and per-pixel radiance agreement. Moving areas use base.
   */
  static float agreement(int base, int alternate, double ratio) {
    if (!(ratio > 0)) return 0;
    double b = luminance(base), a = luminance(alternate) / ratio;
    double error = Math.abs(b - a) / (.025 + Math.max(b, a));
    double reliable = 1 - smooth(.12, .5, error);
    // Blend into highlight recovery continuously, including partially clipped color channels.
    if (ratio < .7) {
      double clipped = smooth(230, 252, max(base));
      reliable = reliable * (1 - clipped) + clipped;
    }
    return (float) (reliable * (1 - smooth(244, 254, max(alternate))));
  }

  /** Feather only inside safe areas. No blur may leak alternate pixels into a moving subject. */
  static float[] feather(float[] confidence, int width, int height) {
    float[] distance = new float[confidence.length];
    for (int i = 0; i < distance.length; i++) distance[i] = confidence[i] < .6f ? 0 : 32;
    final float diagonal = 1.41421356f;
    for (int y = 0; y < height; y++)
      for (int x = 0; x < width; x++) {
        int i = y * width + x;
        if (x > 0) distance[i] = Math.min(distance[i], distance[i - 1] + 1);
        if (y > 0) {
          distance[i] = Math.min(distance[i], distance[i - width] + 1);
          if (x > 0) distance[i] = Math.min(distance[i], distance[i - width - 1] + diagonal);
          if (x + 1 < width)
            distance[i] = Math.min(distance[i], distance[i - width + 1] + diagonal);
        }
      }
    for (int y = height - 1; y >= 0; y--)
      for (int x = width - 1; x >= 0; x--) {
        int i = y * width + x;
        if (x + 1 < width) distance[i] = Math.min(distance[i], distance[i + 1] + 1);
        if (y + 1 < height) {
          distance[i] = Math.min(distance[i], distance[i + width] + 1);
          if (x > 0) distance[i] = Math.min(distance[i], distance[i + width - 1] + diagonal);
          if (x + 1 < width)
            distance[i] = Math.min(distance[i], distance[i + width + 1] + diagonal);
        }
      }
    for (int i = 0; i < distance.length; i++) distance[i] = (float) smooth(2, 18, distance[i]);
    return distance;
  }

  static int referenceTone(int pixel, double strength) {
    return strength == 0 ? pixel : fuse(pixel, NONE, NO_RATIOS, NO_CONFIDENCE, 0, strength);
  }

  static double shadowStrength(Image image) {
    int[] histogram = new int[256];
    for (int pixel : image.pixels) histogram[Math.min(255, Math.round(luminance(pixel) * 255))]++;
    int target = (int) Math.ceil(image.pixels.length * .65), sum = 0, p = 0;
    while (p < 255 && (sum += histogram[p]) < target) p++;
    return Math.max(0, Math.min(.2, (.22 - p / 255.0) * .9));
  }

  static int fuse(int base, int[] alternates, double[] ratios, float[] confidence, int count) {
    return fuse(base, alternates, ratios, confidence, count, 0);
  }

  static int fuse(
      int base,
      int[] alternates,
      double[] ratios,
      float[] confidence,
      int count,
      double shadowLift) {
    float r = LINEAR[(base >> 16) & 255], g = LINEAR[(base >> 8) & 255], b = LINEAR[base & 255];
    double baseWeight = 1;
    double rr = r, gg = g, bb = b, weight = 1;
    boolean recovered = false;
    for (int i = 0; i < count; i++) {
      int alt = alternates[i];
      double ratio = ratios[i];
      double trust = confidence[i] * agreement(base, alt, ratio);
      if (trust <= .001 || ratio <= 0 || max(alt) < 6) continue;
      double w;
      if (ratio < .7) {
        double clipped = smooth(210, 250, max(base));
        w = trust * clipped * 12;
        baseWeight = Math.min(baseWeight, 1 - .98 * trust * smooth(235, 253, max(base)));
      } else {
        // More photons help shadows; midtones/edges remain anchored to the sharp reference.
        w = trust * (1 - smooth(.02, .18, luminance(base))) * Math.min(2, ratio);
      }
      if (w <= .001) continue;
      rr += w * LINEAR[(alt >> 16) & 255] / ratio;
      gg += w * LINEAR[(alt >> 8) & 255] / ratio;
      bb += w * LINEAR[alt & 255] / ratio;
      weight += w;
      recovered = true;
    }
    if (!recovered && shadowLift == 0) return base;
    // The same scene-wide tone curve also applies to reference-only/moving areas, so a motion
    // mask cannot introduce a brightness seam. Geometry and high-frequency detail stay anchored.
    rr = (rr - r + baseWeight * r) / (weight - 1 + baseWeight);
    gg = (gg - g + baseWeight * g) / (weight - 1 + baseWeight);
    bb = (bb - b + baseWeight * b) / (weight - 1 + baseWeight);
    double luma = .2126 * rr + .7152 * gg + .0722 * bb;
    if (luma > 0 && luma < 1 && shadowLift > 0) {
      double lift = 1 + shadowLift * (1 - luma) / (luma + .08);
      rr *= lift;
      gg *= lift;
      bb *= lift;
    }
    // A single monotonic shoulder, no spatial sharpening or local-contrast halos.
    double peak = Math.max(rr, Math.max(gg, bb));
    double target = peak <= .65 ? peak : .65 + .35 * (1 - Math.exp(-(peak - .65) / .35));
    double scale = peak > 0 ? target / peak : 1;
    return 0xff000000 | encode(rr * scale) << 16 | encode(gg * scale) << 8 | encode(bb * scale);
  }

  private static int encode(double value) {
    return ENCODE[(int) Math.max(0, Math.min(65535, Math.round(value * 65535)))];
  }

  static double smooth(double lo, double hi, double value) {
    double v = Math.max(0, Math.min(1, (value - lo) / (hi - lo)));
    return v * v * (3 - 2 * v);
  }
}
