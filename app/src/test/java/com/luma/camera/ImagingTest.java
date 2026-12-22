package com.luma.camera;

import static org.junit.Assert.*;

import java.io.*;
import java.util.*;
import org.junit.Test;

public class ImagingTest {
  @Test
  public void pngRoundTripPreservesEveryPixelIncludingChunkBoundaries() throws Exception {
    int w = 347, h = 493;
    Random random = new Random(4);
    int[][] pixels = new int[h][w];
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (PngWriter writer = new PngWriter(bytes, w, h, "Receta de prueba · español")) {
      for (int y = 0; y < h; y++) {
        for (int x = 0; x < w; x++) pixels[y][x] = 0xff000000 | random.nextInt(0x1000000);
        writer.writeRow(pixels[y]);
      }
    }
    // AGP compiles against Android's Java API, which omits desktop ImageIO. Invoke the
    // independent desktop decoder reflectively in the host JVM, never in the Android app.
    Object decoded =
        Class.forName("javax.imageio.ImageIO")
            .getMethod("read", InputStream.class)
            .invoke(null, new ByteArrayInputStream(bytes.toByteArray()));
    assertEquals(w, decoded.getClass().getMethod("getWidth").invoke(decoded));
    assertEquals(h, decoded.getClass().getMethod("getHeight").invoke(decoded));
    java.lang.reflect.Method getRgb = decoded.getClass().getMethod("getRGB", int.class, int.class);
    for (int y = 0; y < h; y++)
      for (int x = 0; x < w; x++) assertEquals(pixels[y][x], getRgb.invoke(decoded, x, y));
  }

  @Test
  public void allExifOrientationsAreExactPermutations() {
    // Source: A B C / D E F. Expected upright output for each EXIF orientation.
    String[] expected = {
      "ABCDEF", "CBAFED", "FEDCBA", "DEFABC", "ADBECF", "DAEBFC", "FCEBDA", "CFBEAD"
    };
    String source = "ABCDEF";
    int sw = 3, sh = 2;
    for (int o = 1; o <= 8; o++) {
      int ow = Orientation.swapsAxes(o) ? sh : sw, oh = Orientation.swapsAxes(o) ? sw : sh;
      StringBuilder result = new StringBuilder();
      for (int y = 0; y < oh; y++)
        for (int x = 0; x < ow; x++)
          result.append(
              source.charAt(
                  Orientation.sourceY(x, y, sw, sh, o) * sw
                      + Orientation.sourceX(x, y, sw, sh, o)));
      assertEquals("EXIF " + o, expected[o - 1], result.toString());
    }
  }

  @Test
  public void regionBoundsCoverAllMappedPixels() {
    int sw = 13, sh = 7;
    for (int o = 1; o <= 8; o++) {
      int ow = Orientation.swapsAxes(o) ? sh : sw, oh = Orientation.swapsAxes(o) ? sw : sh;
      for (int y0 = 0; y0 < oh; y0 += 3) {
        int count = Math.min(3, oh - y0);
        int ax = Orientation.sourceX(0, y0, sw, sh, o),
            ay = Orientation.sourceY(0, y0, sw, sh, o),
            bx = Orientation.sourceX(ow - 1, y0 + count - 1, sw, sh, o),
            by = Orientation.sourceY(ow - 1, y0 + count - 1, sw, sh, o);
        for (int y = y0; y < y0 + count; y++)
          for (int x = 0; x < ow; x++) {
            int sx = Orientation.sourceX(x, y, sw, sh, o),
                sy = Orientation.sourceY(x, y, sw, sh, o);
            assertTrue(sx >= Math.min(ax, bx) && sx <= Math.max(ax, bx));
            assertTrue(sy >= Math.min(ay, by) && sy <= Math.max(ay, by));
          }
      }
    }
  }

  @Test
  public void naturalProfileIsIdentityWithoutResizingOrNoise() {
    FilmColor filter = new FilmColor(Recipe.defaults().get(0));
    Random random = new Random(17);
    for (int n = 0; n < 10000; n++) {
      int rgb = 0xff000000 | random.nextInt(0x1000000);
      assertEquals(rgb, filter.pixel(rgb, n % 100, n / 100));
    }
  }

  @Test
  public void monochromeHasEqualChannels() {
    FilmColor filter = new FilmColor(Recipe.defaults().get(4));
    for (int x = 0; x < 256; x++) {
      int p = filter.pixel(0xff000000 | (x << 16) | ((255 - x) << 8) | 77, x, 0);
      assertEquals((p >> 16) & 255, (p >> 8) & 255);
      assertEquals((p >> 8) & 255, p & 255);
    }
  }

  @Test
  public void parserRecognizesWebSettingsAndClampsUnsafeValues() {
    Recipe r =
        RecipeParser.parse(
            "Example | FUJI X WEEKLY",
            "Classic Negative\n"
                + "Highlight: -1\n"
                + "Shadow: +2\n"
                + "Color: +4\n"
                + "White Balance: 6500K, +2 Red & -5 Blue\n"
                + "Grain Effect: Strong, Small",
            "https://fujixweekly.com/example/",
            "");
    assertEquals("Example", r.name);
    assertEquals("Classic Negative", r.simulation);
    assertEquals(-1, r.highlights, 0);
    assertEquals(2, r.shadows, 0);
    assertEquals(4, r.color);
    assertEquals(6500, r.kelvin);
    assertEquals(2, r.red);
    assertEquals(-5, r.blue);
    assertEquals(.035f, r.grain, .00001);
    Recipe extreme =
        RecipeParser.parse(
            "Extreme", "Classic Chrome\nHighlights: +99999\nShadows: -9999\nColor: 9999", "", "");
    assertEquals(4, extreme.highlights, 0);
    assertEquals(-2, extreme.shadows, 0);
    assertEquals(4, extreme.color);
  }

  @Test
  public void parserRejectsIndexPagesAndAcceptsRecipePages() {
    assertFalse(RecipeParser.isRecipe("Film Simulation Recipes\nChoose your sensor"));
    assertTrue(RecipeParser.isRecipe("Classic Chrome\nHighlight: -2\nShadow: +1"));
  }

  @Test
  public void incompletePngIsRejected() throws Exception {
    PngWriter writer = new PngWriter(new ByteArrayOutputStream(), 4, 2, "");
    writer.writeRow(new int[4]);
    assertThrows(IOException.class, writer::close);
  }
}
