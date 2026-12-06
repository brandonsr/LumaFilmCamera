package com.luma.camera;

import static org.junit.Assert.*;

import java.nio.ByteBuffer;
import java.util.Random;
import org.junit.Test;

public class FilmColorTest {
  static final String[] BASES = {
    "Provia",
    "Velvia",
    "Astia",
    "Classic Chrome",
    "Classic Negative",
    "Nostalgic Neg.",
    "Reala Ace",
    "Eterna",
    "Eterna Bleach Bypass",
    "Pro Neg. Hi",
    "Pro Neg. Std",
    "Acros",
    "Monochrome"
  };
  private static final int[] PALETTE = {
    0xc68662, 0xf1c6a0, 0x70412f, 0xaf3039, 0xc89c32, 0x758d45, 0x285d43, 0x31796b, 0x5893bb,
    0x314d99, 0x88458e, 0x71665a, 0x202020, 0x808080, 0xdadada
  };

  private Recipe recipe(String simulation) {
    return new Recipe("test", "test", simulation, "");
  }

  @Test
  public void everyBaseHasADistinctPaletteWithIdenticalRecipeSliders() {
    int[][] colors = new int[BASES.length][PALETTE.length];
    for (int i = 0; i < BASES.length; i++) {
      FilmColor film = new FilmColor(recipe(BASES[i]));
      for (int j = 0; j < PALETTE.length; j++) colors[i][j] = film.pixel(PALETTE[j], 0, 0);
    }
    for (int a = 0; a < BASES.length; a++)
      for (int b = a + 1; b < BASES.length; b++) {
        double distance = 0;
        for (int j = 0; j < PALETTE.length; j++)
          for (int shift : new int[] {0, 8, 16})
            distance +=
                Math.abs(((colors[a][j] >>> shift) & 255) - ((colors[b][j] >>> shift) & 255));
        assertTrue(
            BASES[a] + " and " + BASES[b] + ": " + distance / (3 * PALETTE.length),
            distance / (3 * PALETTE.length) > 2.5);
      }
  }

  @Test
  public void velviaHasMoreChromaAndBleachHasLessThanProvia() {
    FilmColor vivid = new FilmColor(recipe("Velvia")), standard = new FilmColor(recipe("Provia"));
    FilmColor muted = new FilmColor(recipe("Eterna Bleach Bypass"));
    for (int rgb : new int[] {0x95664a, 0x617b45, 0x4f789b, 0x964757}) {
      assertTrue(chroma(vivid.pixel(rgb, 0, 0)) > chroma(standard.pixel(rgb, 0, 0)));
      assertTrue(chroma(muted.pixel(rgb, 0, 0)) < chroma(standard.pixel(rgb, 0, 0)));
    }
  }

  @Test
  public void interpolatedColorStaysCloseToUnquantizedTransform() {
    Random random = new Random(627);
    long total = 0;
    int count = 0, worst = 0;
    for (String base : BASES) {
      Recipe recipe = recipe(base);
      FilmColor film = new FilmColor(recipe);
      for (int n = 0; n < 3000; n++) {
        int rgb = random.nextInt(0x1000000);
        int expected = FilmColor.reference(rgb, recipe), actual = film.pixel(rgb, n, 0);
        for (int shift : new int[] {0, 8, 16}) {
          int error = Math.abs(((expected >>> shift) & 255) - ((actual >>> shift) & 255));
          worst = Math.max(worst, error);
          total += error;
          count++;
        }
      }
    }
    assertTrue("Average channel error: " + total / (double) count, total / (double) count < .55);
    assertTrue("Worst channel error: " + worst, worst <= 7);
  }

  @Test
  public void neutralRampsAreMonotonicWithoutToneKinksOrBanding() {
    for (String base : BASES) {
      Recipe recipe = recipe(base);
      recipe.shadows = 4;
      recipe.highlights = -2;
      FilmColor film = new FilmColor(recipe);
      int previous = film.pixel(0, 0, 0);
      for (int n = 1; n < 256; n++) {
        int current = film.pixel(n * 0x010101, 0, 0);
        for (int shift : new int[] {0, 8, 16}) {
          int step = ((current >>> shift) & 255) - ((previous >>> shift) & 255);
          assertTrue(base + " step=" + step + " at " + n, step >= 0 && step <= 3);
        }
        previous = current;
      }
    }
  }

  @Test
  public void monochromeColorFiltersChangeSpectralResponse() {
    FilmColor plain = new FilmColor(recipe("Acros"));
    FilmColor red = new FilmColor(recipe("Acros+R"));
    FilmColor green = new FilmColor(recipe("Acros+G"));
    assertTrue((red.pixel(0xff903030, 0, 0) & 255) > (plain.pixel(0xff903030, 0, 0) & 255));
    assertTrue((green.pixel(0xff309030, 0, 0) & 255) > (red.pixel(0xff309030, 0, 0) & 255));
    for (String base : new String[] {"Acros", "Monochrome", "Acros+R", "Acros+G", "Acros+Y"}) {
      Recipe recipe = recipe(base);
      recipe.red = 5;
      recipe.blue = -4;
      FilmColor film = new FilmColor(recipe);
      for (int color : PALETTE) {
        int rgb = film.pixel(color, 0, 0);
        assertEquals((rgb >>> 16) & 255, rgb & 255);
        assertEquals((rgb >>> 8) & 255, rgb & 255);
      }
    }
  }

  @Test
  public void grainIsStableCorrelatedAndDoesNotCreateIndependentPixelSpikes() {
    Recipe recipe = recipe("Acros");
    recipe.grain = .035f;
    FilmColor film = new FilmColor(recipe);
    int[] values = new int[256 * 256];
    long sum = 0, energy = 0, horizontal = 0;
    int center = new FilmColor(recipe("Acros")).pixel(0xff808080, 0, 0) & 255;
    for (int y = 0; y < 256; y++)
      for (int x = 0; x < 256; x++) {
        int actual = film.pixel(0xff808080, x, y);
        assertEquals(actual, film.pixel(0xff808080, x, y));
        int value = (actual & 255) - center;
        values[y * 256 + x] = value;
        assertTrue(Math.abs(value) <= 5);
        sum += value;
        energy += value * value;
        if (x > 0) {
          int delta = value - values[y * 256 + x - 1];
          horizontal += delta * delta;
        }
      }
    // Grain is added before final quantization: the grainless integer baseline can differ by 0.5.
    assertTrue("Mean grain shift: " + sum / 65536.0, Math.abs(sum / 65536.0) < .55);
    assertTrue(energy > 65536); // Grain remains visible, rather than being silently disabled.
    assertTrue(horizontal < energy); // Adjacent grains correlate; independent noise would be ~2×.
  }

  @Test
  public void wbAndRecipeControlsChangeTheLookWithoutSharingMutableData() {
    Recipe recipe = recipe("Classic Chrome");
    FilmColor before = new FilmColor(recipe);
    int neutral = before.pixel(0xff9e8b70, 0, 0);
    recipe.kelvin = 7000;
    recipe.red = 3;
    recipe.blue = -4;
    FilmColor warm = new FilmColor(recipe);
    int changed = warm.pixel(0xff9e8b70, 0, 0);
    assertTrue(((changed >>> 16) & 255) > ((neutral >>> 16) & 255));
    assertTrue((changed & 255) < (neutral & 255));
    assertEquals(neutral, before.pixel(0xff9e8b70, 0, 0));
  }

  @Test
  public void gpuAtlasLayoutMatchesCpuTrilinearSamplingIncludingSliceBoundaries() {
    Random random = new Random(825);
    for (String base : BASES) {
      FilmColor film = new FilmColor(recipe(base));
      ByteBuffer atlas = film.texture();
      for (int n = 0; n < 2000; n++) {
        int rgb = n < 256 ? n * 0x010101 : random.nextInt(0x1000000);
        float r = coordinate((rgb >>> 16) & 255);
        float g = coordinate((rgb >>> 8) & 255), b = coordinate(rgb & 255);
        int blue = Math.min(31, (int) b);
        int actual = film.pixel(rgb, 0, 0);
        for (int channel = 0; channel < 3; channel++) {
          float a = bilinear(atlas, r, g, blue, channel),
              c = bilinear(atlas, r, g, blue + 1, channel);
          int expected = Math.round(a + (c - a) * (b - blue));
          assertTrue(Math.abs(expected - ((actual >>> (16 - channel * 8)) & 255)) <= 1);
        }
      }
    }
  }

  private float coordinate(int value) {
    double c = value / 255.0;
    return (float) ((c <= .5 ? Math.sqrt(c * .5) : 1 - Math.sqrt((1 - c) * .5)) * 32);
  }

  private float bilinear(ByteBuffer atlas, float r, float g, int slice, int channel) {
    int x = (int) r, y = (int) g, xx = Math.min(32, x + 1), yy = Math.min(32, y + 1);
    float a =
        texel(atlas, x, y, slice, channel) * (1 - (r - x))
            + texel(atlas, xx, y, slice, channel) * (r - x);
    float b =
        texel(atlas, x, yy, slice, channel) * (1 - (r - x))
            + texel(atlas, xx, yy, slice, channel) * (r - x);
    return a * (1 - (g - y)) + b * (g - y);
  }

  private int texel(ByteBuffer atlas, int r, int g, int slice, int channel) {
    int x = slice % 6 * FilmColor.TILE_SIZE + r + 1;
    int y = slice / 6 * FilmColor.TILE_SIZE + g + 1;
    return atlas.get((y * FilmColor.TEXTURE_WIDTH + x) * 4 + channel) & 255;
  }

  private int chroma(int rgb) {
    int r = (rgb >>> 16) & 255, g = (rgb >>> 8) & 255, b = rgb & 255;
    return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
  }
}
