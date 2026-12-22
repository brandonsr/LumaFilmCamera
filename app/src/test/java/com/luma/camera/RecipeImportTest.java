package com.luma.camera;

import static org.junit.Assert.*;

import org.junit.Test;

public class RecipeImportTest {
  @Test
  public void legacyJsonWithoutToneFieldsKeepsNeutralDefaults() throws Exception {
    Recipe r =
        Recipe.fromJson(
            new org.json.JSONObject("{\"id\":\"legacy\",\"simulation\":\"Classic Chrome\"}"));
    assertEquals(0, r.highlights, 0);
    assertEquals(0, r.shadows, 0);
    assertEquals(0, r.copy().highlights, 0);
  }

  @Test
  public void weeklySettingsKeepFractionalTonesAndIso() {
    Recipe r =
        RecipeParser.parse(
            "Kodak Gold 200 | FUJI X WEEKLY",
            "Film Simulation: Classic Chrome\n"
                + "Grain Effect: Strong, Small\n"
                + "White Balance: Daylight, +4 Red & -5 Blue\n"
                + "Highlight: -1.5\n"
                + "Shadow: +0.5\n"
                + "Color: +3\n"
                + "ISO: Auto, up to ISO 6400",
            "https://fujixweekly.com/example/",
            "");
    assertEquals("Kodak Gold 200", r.name);
    assertEquals(-1.5f, r.highlights, 0);
    assertEquals(.5f, r.shadows, 0);
    assertEquals(4, r.red);
    assertEquals(-5, r.blue);
    assertEquals(6400, r.iso.maximum());
    assertEquals(r.highlights, r.copy().highlights, 0);
    assertEquals(r.shadows, r.copy().shadows, 0);
  }

  @Test
  public void fujiRecipesStackedSettingsAndReverseWbOrder() {
    Recipe r =
        RecipeParser.parse(
            "Snowy Alpine Chrome",
            "FILM SIMULATION\n"
                + "Classic Chrome\n"
                + "WHITE BALANCE\n"
                + "5320K\n"
                + "WB SHIFT\n"
                + "R +3 / B +2\n"
                + "HIGHLIGHT TONE\n"
                + "−1\n"
                + "SHADOW TONE\n"
                + "-1\n"
                + "COLOR\n"
                + "＋4\n"
                + "GRAIN EFFECT\n"
                + "Off\n"
                + "HIGH ISO NR\n"
                + "-4",
            "https://fujirecipes.co/recipes/example",
            "https://images.fujirecipes.co/sample.jpg");
    assertEquals("Classic Chrome", r.simulation);
    assertEquals(5320, r.kelvin);
    assertEquals(3, r.red);
    assertEquals(2, r.blue);
    assertEquals(-1, r.highlights, 0);
    assertEquals(4, r.color);
    assertEquals(IsoSetting.Mode.AUTO, r.iso.mode());
  }

  @Test
  public void fujiStyleSeparateShiftLabelsAndDecimals() {
    Recipe r =
        RecipeParser.parse(
            "Summer Drift",
            "Film Simulation\n\n"
                + "Classic Chrome\n"
                + "White Balance\n"
                + "5700 K\n"
                + "R\n"
                + "WB Shift Red\n"
                + "-3\n"
                + "B\n"
                + "WB Shift Blue\n"
                + "-2\n"
                + "Grain Effect\n"
                + "Off\n"
                + "Color\n"
                + "+3\n"
                + "Highlight\n"
                + "-1.0\n"
                + "Shadow\n"
                + "-1.0",
            "https://www.fujistyleapp.com/fujifilm-recipes/example/",
            "");
    assertEquals(5700, r.kelvin);
    assertEquals(-3, r.red);
    assertEquals(-2, r.blue);
    assertEquals(-1, r.shadows, 0);
    assertEquals(3, r.color);
  }

  @Test
  public void noSilentDefaultSimulationOrNoiseReductionAsIso() {
    assertFalse(RecipeParser.isRecipe("Checking your browser\nConfirm you are human"));
    assertFalse(
        RecipeParser.isRecipe("FILM SIMULATION\nUnknown New Profile\nHighlight: -1\nShadow: +1"));
    assertThrows(
        IllegalArgumentException.class,
        () -> RecipeParser.parse("Index", "Highlight: -1\nShadow: +1", "", ""));
    assertEquals(
        IsoSetting.Mode.AUTO,
        RecipeParser.isoSetting("High ISO NR\n-4\nISO 800 in a comment").mode());
    assertEquals(
        "Classic Negative",
        RecipeParser.parse(
                "Alias", "Film Simulation: Classic Neg.\nHighlight: 0\nShadow: 0", "", "")
            .simulation);
  }

  @Test
  public void sourceChecksRejectLookalikesAndOtherSchemes() {
    for (String url :
        new String[] {
          "https://fujixweekly.com/recipes/",
          "https://fujirecipes.co/recipes/one",
          "https://www.fujistyleapp.com/fujifilm-recipes/one/"
        }) assertTrue(url, RecipeSource.allowed(url));
    for (String url :
        new String[] {
          "https://fujixweekly.com.evil.example/",
          "https://fujistyleapp.com@evil.example/",
          "http://fujirecipes.co/",
          "javascript:alert(1)",
          "https://fujirecipes.co:444/"
        }) assertFalse(url, RecipeSource.allowed(url));
  }
}
