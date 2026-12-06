package com.luma.camera;

import java.util.Locale;
import java.util.regex.*;

/** ISO intent from the recipe, independent of any phone's supported sensitivity range. */
public record IsoSetting(Mode mode, int minimum, int maximum, String source) {
  public enum Mode {
    AUTO,
    FIXED,
    RANGE,
    UNRECOGNIZED
  }

  public static IsoSetting auto() {
    return new IsoSetting(Mode.AUTO, 0, 0, "Auto");
  }

  public static IsoSetting parse(String source) {
    String original = source == null ? "" : source.trim();
    if (original.length() > 200) original = original.substring(0, 200);
    String value =
        original
            .toLowerCase(Locale.ROOT)
            .replaceAll("[−–—]", "-")
            .replaceAll("(?<=\\d)[,\\u00a0\\u202f](?=\\d{3}\\b)", "")
            .replaceAll("\\biso\\b", "")
            .trim();
    if (value.isEmpty() || value.matches("auto(?:matic)?|automático|automatica")) return auto();
    Matcher range =
        Pattern.compile("^(?:auto(?:matic)?\\s*[,:(]?\\s*)?(\\d+)\\s*(?:-|to|a)\\s*(\\d+)\\s*\\)?$")
            .matcher(value);
    if (range.matches()) {
      int min = positive(range.group(1)), max = positive(range.group(2));
      if (min > 0 && max >= min) return new IsoSetting(Mode.RANGE, min, max, original);
    }
    Matcher upper =
        Pattern.compile(
                "^(?:auto(?:matic)?\\s*[,:(]?\\s*)?(?:up"
                    + " to|hasta|maximum|max\\.?|[<≤]=?)\\s*(\\d+)\\s*\\)?$")
            .matcher(value);
    if (upper.matches() && positive(upper.group(1)) > 0)
      return new IsoSetting(Mode.RANGE, 0, positive(upper.group(1)), original);
    Matcher lower =
        Pattern.compile(
                "^(\\d+)\\s*(?:\\(minimum\\)|minimum|and (?:up|higher)|or (?:higher|greater)|&"
                    + " (?:up|higher)|\\+)$")
            .matcher(value);
    if (lower.matches() && positive(lower.group(1)) > 0)
      return new IsoSetting(Mode.RANGE, positive(lower.group(1)), 0, original);
    if (value.matches("\\d+") && positive(value) > 0) {
      int fixed = positive(value);
      return new IsoSetting(Mode.FIXED, fixed, fixed, original);
    }
    return new IsoSetting(Mode.UNRECOGNIZED, 0, 0, original);
  }

  private static int positive(String value) {
    try {
      int n = Integer.parseInt(value);
      return n >= 1 && n <= 1000000 ? n : 0;
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  public boolean constrained() {
    return mode == Mode.FIXED || mode == Mode.RANGE;
  }

  public int choose(int metered) {
    int n = Math.max(1, metered);
    if (minimum > 0 && constrained()) n = Math.max(minimum, n);
    if (maximum > 0 && constrained()) n = Math.min(maximum, n);
    return n;
  }

  public String label() {
    return switch (mode) {
      case AUTO -> "ISO Auto";
      case FIXED -> "ISO " + minimum;
      case RANGE ->
          minimum == 0
              ? "ISO Auto ≤ " + maximum
              : maximum == 0 ? "ISO Auto ≥ " + minimum : "ISO Auto " + minimum + "–" + maximum;
      case UNRECOGNIZED -> "ISO sin reconocer: " + source;
    };
  }
}
