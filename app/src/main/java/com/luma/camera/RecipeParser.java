package com.luma.camera;

import java.util.*;
import java.util.regex.*;

/** Parses the settings on the explicitly selected recipe, including stacked/mobile labels. */
public final class RecipeParser {
  private RecipeParser() {}

  private static final String LABELS =
      "Film Simulation|Simulation|Highlight(?: Tone|s)?|Shadow(?: Tone|s)?|Colou?r|White Balance|WB"
          + " Shift Red|WB Shift Blue|WB Shift|White Balance Shift|Grain(?: Effect)?|ISO(?:"
          + " Sensitivity)?";
  private static final Pattern ROW =
      Pattern.compile("(?i)^(" + LABELS + ")(?:\\s*[:=]\\s*|\\s+)(.+)$");
  private static final Pattern LABEL = Pattern.compile("(?i)^(" + LABELS + ")\\s*[:=]?$");
  private static final String[] SIMULATIONS = {
    "Classic Negative",
    "Classic Chrome",
    "Nostalgic Neg",
    "Reala Ace",
    "Eterna Bleach Bypass",
    "Eterna",
    "Acros",
    "Monochrome",
    "Velvia",
    "Astia",
    "Pro Neg. Hi",
    "Pro Neg. Std",
    "Provia"
  };

  static String normalize(String text) {
    return (text == null ? "" : text)
        .replaceAll("[−–—]", "-")
        .replace('＋', '+')
        .replace('：', ':')
        .replace('\u00a0', ' ')
        .replace('\u202f', ' ')
        .replace("\u200b", "")
        .replace("\r\n", "\n");
  }

  static Map<String, String> settings(String text) {
    String[] lines = normalize(text).split("\\R");
    Map<String, String> values = new LinkedHashMap<>();
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i].trim();
      Matcher label = LABEL.matcher(line);
      if (label.matches()) {
        int next = i + 1;
        while (next < lines.length && lines[next].isBlank()) next++;
        if (next < lines.length && !LABEL.matcher(lines[next].trim()).matches())
          values.putIfAbsent(key(label.group(1)), lines[next].trim());
        continue;
      }
      Matcher row = ROW.matcher(line);
      if (row.matches()) {
        String k = key(row.group(1)), value = row.group(2).trim();
        if (k.equals("iso")
            && !line.contains(":")
            && !line.contains("=")
            && IsoSetting.parse(value).mode() == IsoSetting.Mode.UNRECOGNIZED) continue;
        values.putIfAbsent(k, value);
      }
    }
    return values;
  }

  private static String key(String label) {
    String s = label.toLowerCase(Locale.ROOT);
    if (s.startsWith("highlight")) return "highlight";
    if (s.startsWith("shadow")) return "shadow";
    if (s.equals("color") || s.equals("colour")) return "color";
    if (s.contains("simulation")) return "simulation";
    if (s.startsWith("iso")) return "iso";
    if (s.startsWith("grain")) return "grain";
    if (s.endsWith("shift red")) return "red";
    if (s.endsWith("shift blue")) return "blue";
    if (s.contains("shift")) return "shift";
    return "wb";
  }

  private static String simulation(String value) {
    String plain = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    for (String sim : SIMULATIONS) {
      String match = sim.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
      if (plain.equals(match)
          || plain.startsWith(match + "r")
          || plain.startsWith(match + "y")
          || plain.startsWith(match + "g")) return sim;
    }
    if (plain.equals("classicneg")) return "Classic Negative";
    if (plain.equals("nostalgicnegative")) return "Nostalgic Neg";
    if (plain.startsWith("velviavivid")) return "Velvia";
    if (plain.startsWith("astiasoft")) return "Astia";
    if (plain.startsWith("proviastandard")) return "Provia";
    return null;
  }

  private static String findSimulation(String text, Map<String, String> values) {
    String value = values.get("simulation");
    if (value != null) return simulation(value);
    for (String line : normalize(text).split("\\R")) {
      String sim = simulation(line.trim());
      if (sim != null) return sim;
    }
    return null;
  }

  public static Recipe parse(String title, String text, String url, String image) {
    Map<String, String> values = settings(text);
    String sim = findSimulation(text, values);
    if (!isRecipe(text) || sim == null)
      throw new IllegalArgumentException(
          "La página no contiene una simulación y ajustes reconocibles");
    String name =
        (title == null ? "Receta importada" : title)
            .replaceAll("(?i)\\s*[|–—]\\s*(?:FUJI X WEEKLY|Fujifilm Recipe|Fuji Recipes).*", "")
            .trim();
    Recipe r =
        new Recipe(
            UUID.randomUUID().toString(),
            name,
            sim,
            "Importada de la página de origen. Revisa los valores antes de aplicar.");
    if (r.name.length() > 140) r.name = r.name.substring(0, 140);
    r.sourceUrl = url;
    r.imageUrl = image;
    r.sourceText =
        (text == null ? "" : text).substring(0, Math.min(text == null ? 0 : text.length(), 80000));
    r.iso = isoSetting(text);
    r.highlights = number(values.get("highlight"), -2, 4);
    r.shadows = number(values.get("shadow"), -2, 4);
    r.color = Math.round(number(values.get("color"), -4, 4));
    String wb = values.getOrDefault("wb", ""), shift = values.getOrDefault("shift", wb);
    r.red =
        values.containsKey("red")
            ? Math.round(number(values.get("red"), -9, 9))
            : shift(shift, "Red|R");
    r.blue =
        values.containsKey("blue")
            ? Math.round(number(values.get("blue"), -9, 9))
            : shift(shift, "Blue|B");
    Matcher temp = Pattern.compile("(?i)\\b([2-9]\\d{3}|10000)\\s*K\\b").matcher(wb);
    if (temp.find()) r.kelvin = Integer.parseInt(temp.group(1));
    else if (wb.toLowerCase(Locale.ROOT).startsWith("shade")) r.kelvin = 7000;
    else if (wb.toLowerCase(Locale.ROOT).startsWith("cloud")) r.kelvin = 6500;
    else if (wb.toLowerCase(Locale.ROOT).startsWith("incandescent")) r.kelvin = 3200;
    String grain = values.getOrDefault("grain", "").toLowerCase(Locale.ROOT);
    if (grain.startsWith("strong")) r.grain = .035f;
    else if (grain.startsWith("weak")) r.grain = .016f;
    return r;
  }

  private static int shift(String text, String colors) {
    Matcher before = Pattern.compile("(?i)([+-]?\\d+)\\s*(?:" + colors + ")\\b").matcher(text);
    if (before.find()) return Math.round(number(before.group(1), -9, 9));
    Matcher after = Pattern.compile("(?i)\\b(?:" + colors + ")\\s*:?\\s*([+-]?\\d+)").matcher(text);
    return after.find() ? Math.round(number(after.group(1), -9, 9)) : 0;
  }

  private static float number(String value, int min, int max) {
    Matcher m =
        Pattern.compile("^[+-]?\\d+(?:[.,]\\d+)?").matcher(value == null ? "" : value.trim());
    if (!m.find()) return 0;
    try {
      return Math.max(min, Math.min(max, Float.parseFloat(m.group().replace(',', '.'))));
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  public static IsoSetting isoSetting(String text) {
    return IsoSetting.parse(settings(text).getOrDefault("iso", "Auto"));
  }

  public static boolean isRecipe(String text) {
    return findSimulation(text, settings(text)) != null && hasSettings(text);
  }

  static boolean hasSettings(String text) {
    Map<String, String> values = settings(text);
    return values.containsKey("highlight")
        && values.containsKey("shadow")
        && Pattern.compile("^[+-]?\\d").matcher(values.get("highlight")).find()
        && Pattern.compile("^[+-]?\\d").matcher(values.get("shadow")).find();
  }
}
