package com.luma.camera;

import java.nio.ByteBuffer;
import java.util.Locale;

/** A shared, interpolated 33³ RGB look for CPU export and the GLES 2 atlas preview. */
public final class FilmColor {
  public static final int SIZE = 33, TILE_SIZE = SIZE + 2;
  public static final int TEXTURE_WIDTH = TILE_SIZE * 6, TEXTURE_HEIGHT = TILE_SIZE * 6;
  public static final int NOISE_SIZE = 256;
  private static final int GREEN_STRIDE = SIZE * SIZE, BLUE_STRIDE = SIZE;
  private static final byte[] NOISE = makeNoise();
  private static final int[] BASE = new int[256];
  private static final float[] FRACTION = new float[256];

  static {
    for (int i = 0; i < 256; i++) {
      float value = i / 255f;
      float shaped =
          value <= .5f ? (float) Math.sqrt(value * .5f) : 1 - (float) Math.sqrt((1 - value) * .5f);
      float p = shaped * (SIZE - 1);
      BASE[i] = Math.min(SIZE - 2, (int) p);
      FRACTION[i] = p - BASE[i];
    }
  }

  public final boolean natural;
  public final float grain;
  private final int[] cube = new int[SIZE * SIZE * SIZE];
  private final float[] noiseAmplitude = new float[256];

  public FilmColor(Recipe recipe) {
    String simulation = recipe.simulation.toLowerCase(Locale.ROOT);
    natural = simulation.equals("natural");
    grain = natural ? 0 : recipe.grain;
    for (int i = 0; i < 256; i++) noiseAmplitude[i] = (i - 127.5f) * grain;
    Profile profile = Profile.of(simulation);
    for (int g = 0; g < SIZE; g++)
      for (int b = 0; b < SIZE; b++)
        for (int r = 0; r < SIZE; r++)
          cube[g * GREEN_STRIDE + b * BLUE_STRIDE + r] =
              transform(node(r), node(g), node(b), recipe, profile);
  }

  // Dense samples near black/white preserve saturated shadow and highlight gradients.
  private static float node(int index) {
    float value = index / (SIZE - 1f);
    return value <= .5f ? 2 * value * value : 1 - 2 * (1 - value) * (1 - value);
  }

  public int pixel(int rgb, int x, int y) {
    if (natural) return 0xff000000 | (rgb & 0xffffff);
    int r = (rgb >>> 16) & 255, g = (rgb >>> 8) & 255, b = rgb & 255;
    float fr = FRACTION[r], fg = FRACTION[g], fb = FRACTION[b];
    int offset = BASE[r] + BASE[g] * GREEN_STRIDE + BASE[b] * BLUE_STRIDE;
    int c000 = cube[offset], c100 = cube[offset + 1];
    int c010 = cube[offset + GREEN_STRIDE], c110 = cube[offset + GREEN_STRIDE + 1];
    int c001 = cube[offset + BLUE_STRIDE], c101 = cube[offset + BLUE_STRIDE + 1];
    int c011 = cube[offset + GREEN_STRIDE + BLUE_STRIDE];
    int c111 = cube[offset + GREEN_STRIDE + BLUE_STRIDE + 1];
    float a = (1 - fr) * (1 - fg), c = (1 - fr) * fg;
    float d = fr * (1 - fg), e = fr * fg;
    float w000 = a * (1 - fb), w001 = a * fb;
    float w100 = d * (1 - fb), w101 = d * fb;
    float w010 = c * (1 - fb), w011 = c * fb;
    float w110 = e * (1 - fb), w111 = e * fb;
    float rr = 0, gg = 0, bb = 0;
    // No rounding or clipping between saturation, hue and tone operations. Round only on output.
    for (int channel = 0; channel < 3; channel++) {
      int shift = channel * 8;
      float value =
          ((c000 >>> shift) & 255) * w000
              + ((c100 >>> shift) & 255) * w100
              + ((c010 >>> shift) & 255) * w010
              + ((c110 >>> shift) & 255) * w110
              + ((c001 >>> shift) & 255) * w001
              + ((c101 >>> shift) & 255) * w101
              + ((c011 >>> shift) & 255) * w011
              + ((c111 >>> shift) & 255) * w111;
      if (channel == 0) bb = value;
      else if (channel == 1) gg = value;
      else rr = value;
    }
    float luma = (.2126f * rr + .7152f * gg + .0722f * bb) / 255;
    float noise =
        grain == 0
            ? 0
            : noiseAmplitude[NOISE[(y & 255) * NOISE_SIZE + (x & 255)] & 255]
                * (.35f + .65f * 4 * luma * (1 - luma));
    return pack(rr + noise, gg + noise, bb + noise);
  }

  /**
   * Color-only evaluation before LUT sampling; also useful for independent interpolation checks.
   */
  static int reference(int rgb, Recipe recipe) {
    return transform(
        ((rgb >>> 16) & 255) / 255f,
        ((rgb >>> 8) & 255) / 255f,
        (rgb & 255) / 255f,
        recipe,
        Profile.of(recipe.simulation.toLowerCase(Locale.ROOT)));
  }

  private static int transform(float r, float g, float b, Recipe recipe, Profile p) {
    if (recipe.simulation.equalsIgnoreCase("Natural")) return pack(r * 255, g * 255, b * 255);
    // White balance is applied before hue selection, so recipe WB changes the whole palette.
    float warmth = (float) Math.log(recipe.kelvin / 5500f);
    r *= Math.exp(warmth * .42f + recipe.red * .024f);
    b *= Math.exp(-warmth * .42f + recipe.blue * .024f);
    float l = .2126f * r + .7152f * g + .0722f * b;
    if (p.mono) {
      // Spectral response and optional imported R/Y/G filter are encoded once in the profile.
      l = p.shadow[0] * r + p.shadow[1] * g + p.shadow[2] * b;
      int value = clamp(tone(l, recipe, p) * 255);
      return 0xff000000 | value << 16 | value << 8 | value;
    }
    // Smooth hue-selective channel mixing. Neutrals stay stable; foliage, sky and skin can differ.
    float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
    float chroma = max - min;
    if (chroma > .00001f) {
      float hue =
          max == r ? (g - b) / chroma : max == g ? 2 + (b - r) / chroma : 4 + (r - g) / chroma;
      hue = (hue / 6 + 1) % 1;
      float hueShift = 0, chromaScale = 1;
      for (int i = 0; i < 6; i++) {
        float distance = Math.abs(hue - i / 6f);
        distance = Math.min(distance, 1 - distance);
        float w = Math.max(0, 1 - distance * 6);
        w = w * w * (3 - 2 * w);
        hueShift += w * p.hue[i];
        chromaScale += w * (p.chroma[i] - 1);
      }
      float h = ((hue + hueShift + 1) % 1) * 6;
      float x = chroma * (1 - Math.abs(h % 2 - 1));
      float nr, ng, nb;
      if (h < 1) {
        nr = chroma;
        ng = x;
        nb = 0;
      } else if (h < 2) {
        nr = x;
        ng = chroma;
        nb = 0;
      } else if (h < 3) {
        nr = 0;
        ng = chroma;
        nb = x;
      } else if (h < 4) {
        nr = 0;
        ng = x;
        nb = chroma;
      } else if (h < 5) {
        nr = x;
        ng = 0;
        nb = chroma;
      } else {
        nr = chroma;
        ng = 0;
        nb = x;
      }
      float nl = .2126f * nr + .7152f * ng + .0722f * nb;
      float saturation = Math.max(0, p.saturation + recipe.color * .095f) * chromaScale;
      r = l + (nr - nl) * saturation;
      g = l + (ng - nl) * saturation;
      b = l + (nb - nl) * saturation;
    }
    float toned = tone(l, recipe, p);
    // Retain hue through the tone curve; compress chroma at gamut limits instead of clipping RGB.
    float lift = Math.max(0, Math.min(.25f, p.lift + recipe.fade));
    float contrastScale = l > .000001f ? (toned - lift) / ((1 - lift) * l) : 1;
    r = (r - l) * contrastScale;
    g = (g - l) * contrastScale;
    b = (b - l) * contrastScale;
    float envelope = 4 * toned * (1 - toned);
    float shadows = envelope * (1 - toned) * (1 - toned), lights = envelope * toned * toned;
    r += p.shadow[0] * shadows + p.light[0] * lights;
    g += p.shadow[1] * shadows + p.light[1] * lights;
    b += p.shadow[2] * shadows + p.light[2] * lights;
    float neutral = .2126f * r + .7152f * g + .0722f * b;
    r -= neutral;
    g -= neutral;
    b -= neutral;
    float ratio = 0;
    for (float v : new float[] {r, g, b}) {
      if (v > 0) ratio = Math.max(ratio, v / Math.max(.000001f, 1 - toned));
      else if (v < 0) ratio = Math.max(ratio, -v / Math.max(.000001f, toned));
    }
    // Smooth gamut compression has no abrupt clip boundary as a saturated color approaches white.
    float extent = 1 / (float) Math.sqrt(1 + ratio * ratio);
    return pack((toned + r * extent) * 255, (toned + g * extent) * 255, (toned + b * extent) * 255);
  }

  private static float tone(float value, Recipe r, Profile p) {
    float v = Math.max(0, Math.min(1, value));
    v = (float) Math.pow(v, p.gamma);
    // Smooth toe/shoulder with bounded endpoints, avoiding the former hard midtone/shadow kink.
    v += (p.contrast - 1) * 2 * v * (1 - v) * (2 * v - 1);
    float shadow = Math.max(0, 1 - v * 2), highlight = Math.max(0, v * 2 - 1);
    v -= r.shadows * .10f * shadow * shadow * v;
    v += r.highlights * .10f * highlight * highlight * (1 - v);
    float lift = Math.max(0, Math.min(.25f, p.lift + r.fade));
    return lift + Math.max(0, Math.min(1, v)) * (1 - lift);
  }

  private static int pack(float r, float g, float b) {
    return 0xff000000 | clamp(r) << 16 | clamp(g) << 8 | clamp(b);
  }

  private static int clamp(float value) {
    return Math.max(0, Math.min(255, Math.round(value)));
  }

  public ByteBuffer texture() {
    ByteBuffer result = ByteBuffer.allocateDirect(TEXTURE_WIDTH * TEXTURE_HEIGHT * 4);
    for (int b = 0; b < SIZE; b++)
      for (int g = -1; g <= SIZE; g++)
        for (int r = -1; r <= SIZE; r++) {
          int green = Math.max(0, Math.min(SIZE - 1, g));
          int red = Math.max(0, Math.min(SIZE - 1, r));
          int rgb = cube[green * GREEN_STRIDE + b * BLUE_STRIDE + red];
          // Replicated gutters prevent adjacent slices bleeding into each other with mediump UVs.
          int offset =
              ((b / 6 * TILE_SIZE + g + 1) * TEXTURE_WIDTH + b % 6 * TILE_SIZE + r + 1) * 4;
          result.put(offset, (byte) (rgb >>> 16));
          result.put(offset + 1, (byte) (rgb >>> 8));
          result.put(offset + 2, (byte) rgb);
          result.put(offset + 3, (byte) 255);
        }
    result.position(0);
    return result;
  }

  public static ByteBuffer noiseTexture() {
    ByteBuffer result = ByteBuffer.allocateDirect(NOISE.length);
    result.put(NOISE).position(0);
    return result;
  }

  private static byte[] makeNoise() {
    int[] raw = new int[NOISE_SIZE * NOISE_SIZE];
    for (int y = 0; y < NOISE_SIZE; y++)
      for (int x = 0; x < NOISE_SIZE; x++) {
        int hash = x * 374761393 + y * 668265263;
        hash = (hash ^ (hash >>> 13)) * 1274126177;
        raw[y * NOISE_SIZE + x] = (hash >>> 16) & 255;
      }
    byte[] result = new byte[raw.length];
    // Correlated fine grain, rather than independent bright/dark spikes at every edge pixel.
    for (int y = 0; y < NOISE_SIZE; y++)
      for (int x = 0; x < NOISE_SIZE; x++) {
        int sum = 0;
        for (int dy = -1; dy <= 1; dy++)
          for (int dx = -1; dx <= 1; dx++)
            sum +=
                raw[((y + dy) & 255) * NOISE_SIZE + ((x + dx) & 255)]
                    * (dy == 0 ? 2 : 1)
                    * (dx == 0 ? 2 : 1);
        result[y * NOISE_SIZE + x] = (byte) clamp(127.5f + (sum / 16f - 127.5f) * 1.7f);
      }
    return result;
  }

  // Two bilinear R/G samples plus interpolation in B implement the same 3D lookup as pixel().
  // A square atlas avoids large texture coordinates on GLES 2 devices with mediump fragments.
  static final String LOOK_GLSL =
      """
      uniform sampler2D uLook;
      uniform sampler2D uNoise;
      uniform float uNatural;
      uniform float uGrain;
      vec2 lookUv(vec2 rg, float slice) {
        vec2 tile = vec2(mod(slice, 6.), floor(slice / 6.));
        return (tile * 35. + rg * 32. + 1.5) / 210.;
      }
      vec3 film(vec3 c, vec2 position) {
        if (uNatural > .5) return c;
        c = clamp(c, 0., 1.);
        vec3 coord = mix(sqrt(c * .5), 1. - sqrt((1. - c) * .5), step(.5, c));
        float blue = coord.b * 32.;
        float lo = min(31., floor(blue));
        vec3 a = texture2D(uLook, lookUv(coord.rg, lo)).rgb;
        vec3 b = texture2D(uLook, lookUv(coord.rg, lo + 1.)).rgb;
        c = mix(a, b, blue - lo);
        float l = dot(c, vec3(.2126, .7152, .0722));
        float n = texture2D(uNoise, (mod(floor(position), 256.) + .5) / 256.).r - .5;
        return clamp(c + n * uGrain * (.35 + .65 * 4. * l * (1. - l)), 0., 1.);
      }
      """;

  /**
   * Original visual interpretations, not Fujifilm's proprietary transforms. Hue order: R Y G C B M.
   */
  private record Profile(
      float saturation,
      float contrast,
      float gamma,
      float lift,
      float[] hue,
      float[] chroma,
      float[] shadow,
      float[] light,
      boolean mono,
      boolean acros) {
    static Profile color(
        float sat,
        float contrast,
        float gamma,
        float lift,
        float[] hue,
        float[] chroma,
        float[] shadow,
        float[] light) {
      return new Profile(sat, contrast, gamma, lift, hue, chroma, shadow, light, false, false);
    }

    static float[] v(float... values) {
      return values;
    }

    static Profile of(String s) {
      if (s.contains("acros") || s.contains("monochrome")) {
        boolean acros = s.contains("acros");
        float[] weights = acros ? v(.27f, .67f, .06f) : v(.30f, .59f, .11f);
        if (s.matches(".*(?:\\+|\\()\\s*r(?:\\)|\\s|$).*")) weights = v(.60f, .32f, .08f);
        else if (s.matches(".*(?:\\+|\\()\\s*y(?:\\)|\\s|$).*")) weights = v(.40f, .53f, .07f);
        else if (s.matches(".*(?:\\+|\\()\\s*g(?:\\)|\\s|$).*")) weights = v(.15f, .78f, .07f);
        return new Profile(
            0, acros ? 1.30f : 1.08f, acros ? .96f : 1.03f, 0, v(), v(), weights, v(), true, acros);
      }
      if (s.contains("classic negative"))
        return color(
            .91f,
            1.32f,
            1.02f,
            .006f,
            v(.021f, -.013f, .029f, -.012f, .016f, .008f),
            v(1.10f, .90f, .86f, .88f, .86f, .95f),
            v(-.023f, .018f, .010f),
            v(.041f, .012f, -.031f));
      if (s.contains("classic chrome"))
        return color(
            .75f,
            1.14f,
            1.02f,
            .008f,
            v(.012f, -.010f, -.028f, -.014f, -.024f, .005f),
            v(1.03f, .88f, .82f, .90f, .82f, .90f),
            v(-.009f, .005f, .020f),
            v(.019f, .004f, -.020f));
      if (s.contains("nostalgic"))
        return color(
            1.02f,
            1.10f,
            .90f,
            .024f,
            v(.010f, -.018f, -.020f, -.014f, -.010f, .012f),
            v(1.07f, .95f, .82f, .88f, .84f, .92f),
            v(.025f, -.012f, -.015f),
            v(.052f, .016f, -.040f));
      if (s.contains("bleach"))
        return color(
            .38f,
            1.46f,
            1.06f,
            .003f,
            v(0, 0, .014f, 0, -.008f, 0),
            v(1, 1, .90f, 1, 1, 1),
            v(-.019f, .003f, .020f),
            v(.008f, 0, -.006f));
      if (s.contains("eterna"))
        return color(
            .70f,
            .80f,
            .96f,
            .026f,
            v(.006f, -.008f, -.015f, -.012f, -.016f, 0),
            v(.96f, .86f, .86f, .91f, .88f, .91f),
            v(-.014f, .008f, .014f),
            v(.016f, .006f, -.016f));
      if (s.contains("velvia"))
        return color(
            1.38f,
            1.28f,
            1.01f,
            0,
            v(-.006f, -.012f, .018f, .010f, .015f, -.008f),
            v(1.06f, 1.02f, 1.13f, 1.03f, 1.11f, 1.07f),
            v(.004f, -.008f, .010f),
            v(.005f, 0, -.005f));
      if (s.contains("astia"))
        return color(
            1.05f,
            .93f,
            .94f,
            .008f,
            v(.007f, -.005f, -.011f, -.005f, .010f, .006f),
            v(.85f, .93f, 1.06f, 1.02f, 1.08f, .93f),
            v(.010f, -.002f, .004f),
            v(.012f, .003f, -.010f));
      if (s.contains("reala"))
        return color(
            1.10f,
            1.16f,
            .97f,
            .002f,
            v(.003f, -.008f, -.017f, -.006f, -.010f, .003f),
            v(.96f, 1.02f, 1.07f, 1.04f, .96f, .98f),
            v(-.007f, .009f, .007f),
            v(.008f, .003f, -.009f));
      if (s.contains("pro neg") || s.contains("pro negative")) {
        boolean hi = s.contains("hi");
        return color(
            hi ? .91f : .84f,
            hi ? 1.20f : .89f,
            hi ? 1.02f : .98f,
            hi ? .002f : .013f,
            v(.004f, -.004f, -.008f, 0, -.006f, .004f),
            v(.84f, .89f, .93f, .95f, .94f, .90f),
            v(.002f, 0, .007f),
            v(.006f, .002f, -.006f));
      }
      return color(
          1.06f, 1.06f, 1, 0, v(0, 0, 0, 0, 0, 0), v(1, 1, 1, 1, 1, 1), v(0, 0, 0), v(0, 0, 0));
    }
  }
}
