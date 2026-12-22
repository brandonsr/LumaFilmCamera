package com.luma.camera;

import android.graphics.*;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Alignment is analyzed at reduced size; fusion/recipe/output always use every original pixel. */
final class HdrDeveloping {
  private record Alternate(
      UprightRegionReader reader, int dx, int dy, double ratio, float[] trust, int mw, int mh) {}

  static void render(
      HdrCapture capture,
      Recipe recipe,
      OutputStream output,
      String metadata,
      PhotoExporter.Progress progress,
      PhotoFormat format)
      throws Exception {
    List<Alternate> alternatives = new ArrayList<>();
    ExecutorService pool =
        Executors.newFixedThreadPool(
            Math.min(4, Math.max(1, Runtime.getRuntime().availableProcessors() - 1)));
    try (UprightRegionReader base = new UprightRegionReader(capture.reference())) {
      progress.update("HDR · alineando exposiciones…");
      HdrMath.Image thumb = thumbnail(capture.reference());
      double shadowLift = HdrMath.shadowStrength(thumb);
      android.util.Log.i("LumaHDR", "Scene shadow curve=" + shadowLift);
      HdrCapture.Frame reference = capture.frames().get(0);
      if (!(reference.energy() > 0))
        throw new IOException("falta la exposición real de referencia");
      for (int i = 1; i < capture.frames().size(); i++) {
        HdrCapture.Frame frame = capture.frames().get(i);
        double ratio = frame.energy() / reference.energy();
        // The capped bright frame may equal reference: it can still reduce shadow noise.
        // Ratios always come from sensor metadata, including equal exposures.
        if (!(ratio > .03 && ratio < 8)) continue;
        UprightRegionReader reader = new UprightRegionReader(frame.file());
        boolean retained = false;
        try {
          if (reader.width != base.width || reader.height != base.height) continue;
          HdrMath.Image image = thumbnail(frame.file());
          if (image.width != thumb.width || image.height != thumb.height) continue;
          HdrMath.Shift small = HdrMath.align(thumb, image, 7, 0, 0);
          if (!small.usable()) {
            android.util.Log.i("LumaHDR", "Reject thumbnail " + i + " " + small);
            continue;
          }
          double sx = (double) base.width / thumb.width, sy = (double) base.height / thumb.height;
          int dx = (int) Math.round(small.x() * sx), dy = (int) Math.round(small.y() * sy);
          HdrMath.Shift full =
              refine(base, reader, thumb, dx, dy, (int) Math.ceil(Math.max(sx, sy)));
          if (!full.usable()) {
            android.util.Log.i("LumaHDR", "Reject full resolution " + i + " " + full);
            continue;
          }
          float[] trust =
              motion(thumb, image, (double) full.x() / sx, (double) full.y() / sy, ratio);
          int safe = 0;
          for (float value : trust) if (value > .25) safe++;
          if (safe < trust.length / 20) {
            android.util.Log.i(
                "LumaHDR", "Reject motion " + i + " safe=" + safe + "/" + trust.length);
            continue;
          }
          alternatives.add(
              new Alternate(reader, full.x(), full.y(), ratio, trust, thumb.width, thumb.height));
          retained = true;
          android.util.Log.i(
              "LumaHDR",
              "Frame "
                  + i
                  + " ratio="
                  + ratio
                  + " shift="
                  + full.x()
                  + ","
                  + full.y()
                  + " score="
                  + full.score());
        } finally {
          if (!retained) reader.close();
        }
      }
      if (alternatives.isEmpty())
        throw new IOException(
            "movimiento o exposiciones sin detalle suficiente para una fusión segura");
      int width = base.width, height = base.height;
      int rows = Math.max(8, Math.min(96, 524288 / width));
      FilmColor color = new FilmColor(recipe);
      int[] row = new int[width];
      try (RgbWriter writer = RgbWriter.create(output, width, height, metadata, format)) {
        for (int y = 0; y < height; y += rows) {
          int count = Math.min(rows, height - y), top = y;
          int baseTop = Math.max(0, y - 1), baseBottom = Math.min(height, y + count + 1);
          int[] pixels = base.rows(baseTop, baseBottom - baseTop);
          List<int[]> others = new ArrayList<>();
          List<Rect> regions = new ArrayList<>();
          for (Alternate a : alternatives) {
            int left = Math.max(0, a.dx), right = Math.min(width, width + a.dx);
            int first = Math.max(0, y + a.dy), last = Math.min(height, y + count + a.dy);
            Rect area = new Rect(left, first, right, last);
            regions.add(area);
            others.add(
                area.isEmpty()
                    ? new int[0]
                    : a.reader.pixels(left, first, area.width(), area.height()));
          }
          int[] developed = new int[width * count];
          List<Future<?>> tasks = new ArrayList<>();
          int workers = Math.min(4, count);
          for (int t = 0; t < workers; t++) {
            int start = t * count / workers, end = (t + 1) * count / workers;
            tasks.add(
                pool.submit(
                    () -> {
                      int[] alts = new int[alternatives.size()];
                      double[] ratios = new double[alts.length];
                      float[] confidence = new float[alts.length];
                      for (int j = start; j < end; j++)
                        for (int x = 0; x < width; x++) {
                          int yy = top + j, at = (yy - baseTop) * width + x;
                          for (int k = 0; k < alternatives.size(); k++) {
                            Alternate a = alternatives.get(k);
                            Rect area = regions.get(k);
                            int ax = x + a.dx, ay = yy + a.dy;
                            ratios[k] = a.ratio;
                            if (!area.contains(ax, ay)) {
                              confidence[k] = 0;
                              continue;
                            }
                            alts[k] =
                                others.get(k)[(ay - area.top) * area.width() + ax - area.left];
                            confidence[k] = trust(a, x, yy, width, height);
                            // Residual subpixel/rolling-shutter motion must never average
                            // high-frequency edges.
                            if (x > 0 && x + 1 < width && yy > 0 && yy + 1 < height) {
                              float edge =
                                  Math.max(
                                      Math.abs(
                                          HdrMath.luminance(pixels[at - 1])
                                              - HdrMath.luminance(pixels[at + 1])),
                                      Math.abs(
                                          HdrMath.luminance(pixels[at - width])
                                              - HdrMath.luminance(pixels[at + width])));
                              confidence[k] *=
                                  (float)
                                      (1
                                          - (1 - HdrMath.smooth(235, 253, HdrMath.max(pixels[at])))
                                              * HdrMath.smooth(.025, .1, edge));
                            }
                          }
                          // Write into a separate buffer: neighbor edge tests must see the
                          // unchanged reference.
                          developed[j * width + x] =
                              color.pixel(
                                  HdrMath.fuse(
                                      pixels[at],
                                      alts,
                                      ratios,
                                      confidence,
                                      alts.length,
                                      shadowLift),
                                  x,
                                  yy);
                        }
                    }));
          }
          for (Future<?> task : tasks) task.get();
          for (int j = 0; j < count; j++) {
            System.arraycopy(developed, j * width, row, 0, width);
            writer.writeRow(row);
          }
          progress.update(
              "HDR · " + (100 * (y + count) / height) + "% · " + width + " × " + height);
        }
      }
    } finally {
      pool.shutdown();
      if (!pool.awaitTermination(30, TimeUnit.SECONDS)) pool.shutdownNow();
      for (Alternate a : alternatives) a.reader.close();
    }
  }

  static double referenceTone(File file) throws IOException {
    return HdrMath.shadowStrength(thumbnail(file));
  }

  private static HdrMath.Image thumbnail(File file) throws IOException {
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(file.getAbsolutePath(), o);
    int sample = 1;
    while (Math.max(o.outWidth, o.outHeight) / sample > 640) sample *= 2;
    o.inJustDecodeBounds = false;
    o.inSampleSize = sample;
    o.inPreferredConfig = Bitmap.Config.ARGB_8888;
    o.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB);
    Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), o);
    if (bitmap == null) throw new IOException("No se pudo analizar el HDR");
    try {
      int w = bitmap.getWidth(), h = bitmap.getHeight();
      int orientation = new ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
      int width = Orientation.swapsAxes(orientation) ? h : w,
          height = Orientation.swapsAxes(orientation) ? w : h;
      int[] source = new int[w * h], pixels = new int[w * h];
      bitmap.getPixels(source, 0, w, 0, 0, w, h);
      for (int y = 0; y < height; y++)
        for (int x = 0; x < width; x++)
          pixels[y * width + x] =
              source[
                  Orientation.sourceY(x, y, w, h, orientation) * w
                      + Orientation.sourceX(x, y, w, h, orientation)];
      return new HdrMath.Image(width, height, pixels);
    } finally {
      bitmap.recycle();
    }
  }

  private static HdrMath.Shift refine(
      UprightRegionReader base,
      UprightRegionReader alt,
      HdrMath.Image guide,
      int dx,
      int dy,
      int radius)
      throws IOException {
    radius = Math.min(16, Math.max(2, radius));
    List<HdrMath.Image> b = new ArrayList<>(), a = new ArrayList<>();
    // Refine around actual features, rather than nine arbitrary patches which may all
    // land on a blank wall or blurred background even when the global alignment is sound.
    List<double[]> features = new ArrayList<>();
    for (int yy = 4; yy < guide.height - 4; yy += 8)
      for (int xx = 4; xx < guide.width - 4; xx += 8) {
        double energy = 0;
        for (int fy = yy - 3; fy <= yy + 3; fy++)
          for (int fx = xx - 3; fx <= xx + 3; fx++) {
            int at = fy * guide.width + fx;
            if (HdrMath.max(guide.pixels[at]) >= 245 || HdrMath.max(guide.pixels[at]) < 16)
              continue;
            double gx = guide.log[at + 1] - guide.log[at - 1],
                gy = guide.log[at + guide.width] - guide.log[at - guide.width];
            energy += gx * gx + gy * gy;
          }
        features.add(
            new double[] {
              energy,
              (xx + .5) * base.width / guide.width - 64,
              (yy + .5) * base.height / guide.height - 64
            });
      }
    features.sort((one, two) -> Double.compare(two[0], one[0]));
    List<int[]> positions = new ArrayList<>();
    for (double[] feature : features) {
      int x = (int) Math.round(feature[1]), y = (int) Math.round(feature[2]);
      if (x < 0
          || y < 0
          || x + 128 > base.width
          || y + 128 > base.height
          || x + dx - radius < 0
          || y + dy - radius < 0
          || x + dx + 128 + radius > alt.width
          || y + dy + 128 + radius > alt.height) continue;
      boolean adjacent = false;
      for (int[] p : positions)
        if (Math.abs(x - p[0]) < 160 && Math.abs(y - p[1]) < 160) {
          adjacent = true;
          break;
        }
      if (adjacent) continue;
      positions.add(new int[] {x, y});
      b.add(new HdrMath.Image(128, 128, base.pixels(x, y, 128, 128)));
      int size = 128 + radius * 2;
      a.add(
          new HdrMath.Image(size, size, alt.pixels(x + dx - radius, y + dy - radius, size, size)));
      if (positions.size() >= 9) break;
    }
    double best = -2;
    int bx = dx, by = dy;
    for (int yy = -radius; yy <= radius; yy++)
      for (int xx = -radius; xx <= radius; xx++) {
        double score = 0;
        int n = 0;
        for (int k = 0; k < b.size(); k++) {
          double s = HdrMath.score(b.get(k), a.get(k), radius + xx, radius + yy, 3);
          if (s >= 0) {
            score += s;
            n++;
          }
        }
        double value = n == 0 ? -1 : score / n;
        value -= .00001 * (xx * xx + yy * yy);
        if (value > best) {
          best = value;
          bx = dx + xx;
          by = dy + yy;
        }
      }
    return new HdrMath.Shift(bx, by, best);
  }

  private static float[] motion(
      HdrMath.Image b, HdrMath.Image a, double dx, double dy, double ratio) {
    float[] map = new float[b.pixels.length];
    int ix = (int) Math.round(dx), iy = (int) Math.round(dy), block = 8;
    for (int y0 = 0; y0 < b.height; y0 += block)
      for (int x0 = 0; x0 < b.width; x0 += block) {
        double agree = 0, cross = 0, bb = 0, aa = 0;
        int n = 0, clipped = 0;
        for (int y = y0; y < Math.min(b.height - 1, y0 + block); y++)
          for (int x = x0; x < Math.min(b.width - 1, x0 + block); x++) {
            int ax = x + ix, ay = y + iy;
            if (ax < 1 || ay < 1 || ax + 1 >= a.width || ay + 1 >= a.height || x < 1 || y < 1)
              continue;
            int bi = y * b.width + x, ai = ay * a.width + ax;
            agree += HdrMath.agreement(b.pixels[bi], a.pixels[ai], ratio);
            n++;
            if (HdrMath.max(b.pixels[bi]) >= 245) {
              clipped++;
              continue;
            }
            double bx = b.log[bi + 1] - b.log[bi - 1],
                by = b.log[bi + b.width] - b.log[bi - b.width];
            double gx = a.log[ai + 1] - a.log[ai - 1],
                gy = a.log[ai + a.width] - a.log[ai - a.width];
            cross += bx * gx + by * gy;
            bb += bx * bx + by * by;
            aa += gx * gx + gy * gy;
          }
        double correlation = bb * aa > .0001 ? cross / Math.sqrt(bb * aa) : 1;
        double stable = n == 0 ? 0 : HdrMath.smooth(.55, .9, agree / n);
        if (clipped < n * .65) stable *= HdrMath.smooth(.25, .75, correlation);
        if (ratio > 1 && aa < bb * .25) stable = 0; // Do not borrow blurred shadow detail.
        for (int y = y0; y < Math.min(b.height, y0 + block); y++)
          Arrays.fill(
              map, y * b.width + x0, y * b.width + Math.min(b.width, x0 + block), (float) stable);
      }
    return HdrMath.feather(map, b.width, b.height);
  }

  private static float trust(Alternate a, int x, int y, int width, int height) {
    double xx = (x + .5) * a.mw / width - .5, yy = (y + .5) * a.mh / height - .5;
    int x0 = Math.max(0, Math.min(a.mw - 1, (int) Math.floor(xx))), x1 = Math.min(a.mw - 1, x0 + 1);
    int y0 = Math.max(0, Math.min(a.mh - 1, (int) Math.floor(yy))), y1 = Math.min(a.mh - 1, y0 + 1);
    float fx = (float) Math.max(0, xx - x0), fy = (float) Math.max(0, yy - y0);
    return (a.trust[y0 * a.mw + x0] * (1 - fx) + a.trust[y0 * a.mw + x1] * fx) * (1 - fy)
        + (a.trust[y1 * a.mw + x0] * (1 - fx) + a.trust[y1 * a.mw + x1] * fx) * fy;
  }
}
