package com.luma.camera;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

public class ExposureTest {
  private final ExposurePlan.Limits limits =
      new ExposurePlan.Limits(50, 3200, 100000, 1000000000L, 33333333, 1000000000L, 100, 800);

  @Test
  public void importsPublishedAutoIsoAsAnUpperLimitRatherThanFixed6400() {
    Recipe recipe =
        RecipeParser.parse(
            "Example",
            "Film Simulation: Classic Chrome\n"
                + "High ISO NR: -4\n"
                + "Highlight: 0\n"
                + "Shadow: +1\n"
                + "ISO: Auto, up to ISO 6400\n"
                + "Exposure Compensation: 0 to +2/3",
            "",
            "");
    assertEquals(IsoSetting.Mode.RANGE, recipe.iso.mode());
    assertEquals(0, recipe.iso.minimum());
    assertEquals(6400, recipe.iso.maximum());
    assertEquals(100, recipe.iso.choose(100));
    assertEquals(6400, recipe.iso.choose(12800));
  }

  @Test
  public void fixedRangesAndLocaleSeparatorsAreRecognized() {
    assertEquals(IsoSetting.Mode.FIXED, IsoSetting.parse("ISO 800").mode());
    for (String value :
        new String[] {
          "Auto 160–6400", "Auto, ISO 160 to ISO 6,400", "160-6400", "Auto (160-6400)"
        }) {
      IsoSetting iso = IsoSetting.parse(value);
      assertEquals(value, IsoSetting.Mode.RANGE, iso.mode());
      assertEquals(160, iso.minimum());
      assertEquals(6400, iso.maximum());
    }
    assertEquals(640, IsoSetting.parse("640 (minimum)").minimum());
    assertEquals(IsoSetting.Mode.AUTO, IsoSetting.parse("Auto").mode());
  }

  @Test
  public void commentsAndHighIsoNoiseReductionCannotTurnIntoCaptureIso() {
    assertEquals(
        IsoSetting.Mode.AUTO,
        RecipeParser.isoSetting("Kodachrome ISO 64 emulsion\nHigh ISO NR: -4\nISO 800 in a comment")
            .mode());
    for (String value :
        new String[] {
          "99999999999999999999", "0", "6400 or 12800 depending on DR", "Auto 6400-160"
        }) assertEquals(value, IsoSetting.Mode.UNRECOGNIZED, IsoSetting.parse(value).mode());
  }

  @Test
  public void isoAndOriginalTextSurviveRecipeAndPhotoMetadataRoundTrips() throws Exception {
    Recipe recipe = new Recipe("r", "ISO test", "Classic Chrome", "");
    recipe.iso = IsoSetting.parse("Auto, ISO 160-6400");
    assertEquals(recipe.iso, recipe.copy().iso);
    PhotoMetadata photo = new PhotoMetadata(recipe, "photo", "", "", 123);
    assertEquals(recipe.iso, PhotoMetadata.decode(photo.encode()).recipe.iso);
    JSONObject old = recipe.toJson();
    old.remove("iso");
    old.put("sourceText", "High ISO NR: -4\nISO: 800\nHighlight: -1");
    assertEquals(IsoSetting.parse("800"), Recipe.fromJson(old).iso);
    old.remove("sourceText");
    assertEquals(IsoSetting.Mode.AUTO, Recipe.fromJson(old).iso.mode());
  }

  @Test
  public void fixedIsoCompensatesWithShutterInsteadOfChangingBrightness() {
    ExposurePlan.Plan plan =
        ExposurePlan.calculate(IsoSetting.parse("800"), 200, 20000000, 100, limits);
    assertEquals(800, plan.iso());
    assertEquals(5000000, plan.time());
    assertEquals(200L * 20000000, (long) plan.iso() * plan.time());
    assertFalse(plan.isoLimited());
    assertFalse(plan.timeLimited());
  }

  @Test
  public void autoRangeKeepsLowMeteredIsoAndOnlyChangesItOutsideBounds() {
    ExposurePlan.Plan inside =
        ExposurePlan.calculate(
            IsoSetting.parse("Auto, up to ISO 6400"), 100, 10000000, 100, limits);
    assertEquals(100, inside.iso());
    assertEquals(10000000, inside.time());
    ExposurePlan.Plan above =
        ExposurePlan.calculate(IsoSetting.parse("Auto 100-800"), 1600, 10000000, 100, limits);
    assertEquals(800, above.iso());
    assertEquals(20000000, above.time());
    ExposurePlan.Plan below =
        ExposurePlan.calculate(IsoSetting.parse("Auto 400-800"), 100, 20000000, 100, limits);
    assertEquals(400, below.iso());
    assertEquals(5000000, below.time());
  }

  @Test
  public void hardwareLimitsAreReportedAndFrameCanContainTheExposure() {
    ExposurePlan.Plan plan =
        ExposurePlan.calculate(IsoSetting.parse("6400"), 400, 100000000, 100, limits);
    assertTrue(plan.isoLimited());
    assertEquals(3200, plan.iso());
    assertTrue(plan.frame() >= plan.time());
    ExposurePlan.Plan dark =
        ExposurePlan.calculate(IsoSetting.parse("50"), 3200, 1000000000, 100, limits);
    assertTrue(dark.timeLimited());
    assertEquals(1000000000, dark.time());
    assertTrue(dark.frame() >= dark.time());
    assertThrows(
        IllegalArgumentException.class,
        () -> ExposurePlan.calculate(IsoSetting.auto(), 0, 0, 100, limits));
  }

  @Test
  public void autoPreservesMeteredDigitalBoostAndAlreadyCompensatedExposure() {
    ExposurePlan.Plan auto = ExposurePlan.calculate(IsoSetting.auto(), 400, 10000000, 200, limits);
    assertEquals(200, auto.boost());
    assertEquals(10000000, auto.time());
    ExposurePlan.Plan fixed =
        ExposurePlan.calculate(IsoSetting.parse("800"), 400, 10000000, 200, limits);
    assertEquals(100, fixed.boost());
    assertEquals(10000000, fixed.time());
    // Metering already contains the user's EV. No second EV multiplier is applied by the plan.
    ExposurePlan.Plan brighter =
        ExposurePlan.calculate(IsoSetting.parse("800"), 400, 20000000, 200, limits);
    assertEquals(fixed.time() * 2, brighter.time());
  }
}
