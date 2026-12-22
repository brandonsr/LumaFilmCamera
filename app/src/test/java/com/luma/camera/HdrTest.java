package com.luma.camera;

import static org.junit.Assert.*;

import java.util.Random;
import org.junit.Test;

public class HdrTest {
  private int gray(double linear) {
    int v =
        (int)
            Math.round(
                255
                    * (linear <= .0031308
                        ? 12.92 * linear
                        : 1.055 * Math.pow(linear, 1 / 2.4) - .055));
    v = Math.max(0, Math.min(255, v));
    return 0xff000000 | v << 16 | v << 8 | v;
  }

  @Test
  public void alignsTranslatedExposureRatherThanAveragingUnregisteredEdges() {
    int w = 128, h = 112, dx = 4, dy = -3;
    int[] base = new int[w * h], shortFrame = new int[w * h];
    Random random = new Random(813);
    double[] scene = new double[w * h];
    for (int i = 0; i < scene.length; i++) {
      scene[i] = .07 + .7 * random.nextDouble();
      base[i] = gray(scene[i]);
    }
    for (int y = 0; y < h; y++)
      for (int x = 0; x < w; x++) {
        int bx = x - dx, by = y - dy;
        shortFrame[y * w + x] =
            bx >= 0 && bx < w && by >= 0 && by < h ? gray(scene[by * w + bx] / 4) : gray(.01);
      }
    HdrMath.Shift shift =
        HdrMath.align(new HdrMath.Image(w, h, base), new HdrMath.Image(w, h, shortFrame), 7, 0, 0);
    assertEquals(dx, shift.x());
    assertEquals(dy, shift.y());
    assertTrue(shift.toString(), shift.usable());
  }

  @Test
  public void flatSceneCannotInventAnAlignment() {
    int[] flat = new int[128 * 96];
    java.util.Arrays.fill(flat, gray(.3));
    HdrMath.Image image = new HdrMath.Image(128, 96, flat);
    assertFalse(HdrMath.align(image, image, 5, 0, 0).usable());
  }

  @Test
  public void shortExposureRecoversDifferentValuesInsideClippedHighlight() {
    int white = gray(1);
    int a = HdrMath.fuse(white, new int[] {gray(.3)}, new double[] {.25}, new float[] {1}, 1);
    int b = HdrMath.fuse(white, new int[] {gray(.5)}, new double[] {.25}, new float[] {1}, 1);
    assertTrue(HdrMath.max(a) < HdrMath.max(b));
    assertTrue(HdrMath.max(a) < 255);
    assertTrue(HdrMath.max(a) > 220);
  }

  @Test
  public void motionAndUnalignedAreasKeepExactReferencePixels() {
    int base = 0xff8f7361;
    assertEquals(
        base, HdrMath.fuse(base, new int[] {0xffee1111}, new double[] {2}, new float[] {0}, 1));
    assertEquals(
        base, HdrMath.fuse(base, new int[] {0xff111111}, new double[] {2}, new float[] {1}, 1));
    assertEquals(0, HdrMath.agreement(gray(.1), gray(.8), 2), .001);
  }

  @Test
  public void bracketKeepsRecipeIsoAndLimitsExtraShutterForFaces() {
    ExposurePlan.Limits limits =
        new ExposurePlan.Limits(25, 3200, 1000, 1000000000L, 10000000, 1000000000L, 100, 100);
    ExposurePlan.Plan base = new ExposurePlan.Plan(400, 12000000, 12000000, 100, false, false);
    ExposurePlan.Plan shortFrame = HdrBracket.frame(base, limits, 1, true);
    assertEquals(400, shortFrame.iso());
    assertEquals(3000000, shortFrame.time());
    ExposurePlan.Plan face = HdrBracket.frame(base, limits, 2, true);
    assertTrue(face.time() <= 16666667);
    ExposurePlan.Plan landscape = HdrBracket.frame(base, limits, 2, false);
    assertEquals(24000000, landscape.time());
    ExposurePlan.Plan slow = new ExposurePlan.Plan(400, 90000000, 90000000, 100, false, false);
    assertEquals(slow.time(), HdrBracket.frame(slow, limits, 2, true).time());
  }

  @Test
  public void minimumShutterMayLowerShortIsoWithoutExceedingLimits() {
    ExposurePlan.Limits limits =
        new ExposurePlan.Limits(50, 3200, 100000, 1000000000, 1000000, 1000000000, 100, 100);
    ExposurePlan.Plan base = new ExposurePlan.Plan(400, 100000, 1000000, 100, false, false);
    ExposurePlan.Plan shortFrame = HdrBracket.frame(base, limits, 1, false);
    assertEquals(100000, shortFrame.time());
    assertEquals(100, shortFrame.iso());
    assertTrue(shortFrame.frame() >= limits.minFrame());
  }

  @Test
  public void faceAutoIsoUsesSensorHeadroomWithoutLosingBrightness() {
    ExposurePlan.Limits limits =
        new ExposurePlan.Limits(50, 3200, 1000, 1000000000, 1000000, 1000000000, 100, 100);
    ExposurePlan.Plan base = new ExposurePlan.Plan(400, 60000000, 60000000, 100, false, false);
    ExposurePlan.Plan improved = HdrBracket.reference(base, limits, IsoSetting.auto(), true);
    assertTrue(improved.time() <= 16666667);
    assertTrue(improved.iso() > base.iso());
    assertEquals(
        (double) base.iso() * base.time(), (double) improved.iso() * improved.time(), 2000);
    assertSame(base, HdrBracket.reference(base, limits, IsoSetting.parse("400"), true));
    assertSame(base, HdrBracket.reference(base, limits, IsoSetting.auto(), false));
  }

  @Test
  public void hdrProcessingMetadataSurvivesRoundTripAndLegacyDefaults() {
    Recipe recipe = Recipe.defaults().get(0);
    PhotoMetadata metadata = new PhotoMetadata(recipe, "photo", "", "", 123, "HDR · tres tomas");
    assertEquals(metadata.processing, PhotoMetadata.decode(metadata.encode()).processing);
    assertEquals("", metadata.original().processing);
    assertEquals(
        "",
        PhotoMetadata.decode(new PhotoMetadata(recipe, "photo", "", "", 123).encode()).processing);
  }

  @Test
  public void shadowToneIsMonotonicAndSharedByMovingReferenceAreas() {
    int[] none = new int[0];
    double[] ratios = new double[0];
    float[] trust = new float[0];
    int last = -1;
    for (int v = 0; v < 256; v++) {
      int input = 0xff000000 | v << 16 | v << 8 | v;
      int result = HdrMath.fuse(input, none, ratios, trust, 0, .18);
      assertTrue("Monotonic tone", HdrMath.max(result) >= last);
      last = HdrMath.max(result);
    }
    int dark = gray(.04);
    int toned = HdrMath.fuse(dark, none, ratios, trust, 0, .18);
    assertTrue(HdrMath.max(toned) > HdrMath.max(dark) + 15);
    assertEquals(0xff000000, HdrMath.fuse(0xff000000, none, ratios, trust, 0, .18));
    int[] bright = new int[128];
    java.util.Arrays.fill(bright, gray(.5));
    assertEquals(0, HdrMath.shadowStrength(new HdrMath.Image(16, 8, bright)), .0001);
  }

  @Test
  public void confidenceFeathersContinuouslyWithoutLeakingIntoMotion() {
    int w = 128, h = 96;
    float[] mask = new float[w * h];
    java.util.Arrays.fill(mask, 1);
    for (int y = 24; y < 72; y++) java.util.Arrays.fill(mask, y * w + 32, y * w + 64, 0);
    float[] feather = HdrMath.feather(mask, w, h);
    assertEquals(0, feather[48 * w + 50], 0);
    assertEquals(0, feather[48 * w + 64], 0);
    assertEquals(1, feather[48 * w + 100], 0);
    for (int y = 1; y < h; y++)
      for (int x = 1; x < w; x++) {
        int at = y * w + x;
        assertTrue("No block seams", Math.abs(feather[at] - feather[at - 1]) < .11);
        assertTrue("No strip seams", Math.abs(feather[at] - feather[at - w]) < .11);
      }
    int previous = -1;
    for (int k = 0; k <= 100; k++) {
      int pixel =
          HdrMath.fuse(
              gray(1), new int[] {gray(.3)}, new double[] {.25}, new float[] {k / 100f}, 1, .1);
      if (previous >= 0)
        assertTrue(
            "Fusion weights cannot jump at a confidence threshold",
            Math.abs(HdrMath.max(pixel) - previous) <= 2);
      previous = HdrMath.max(pixel);
    }
  }
}
