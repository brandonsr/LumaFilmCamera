package com.luma.camera;

import java.util.UUID;
import java.util.regex.*;

/** Parses only the page explicitly opened by the user; never crawls a catalogue. */
public final class RecipeParser {
  private RecipeParser() {}

  public static Recipe parse(String title, String text, String url, String image) {
    String normalized = text.replace('\u2212', '-').replace('\u2013', '-').replace('\u00a0', ' ');
    String sim = "Classic Chrome";
    String[] sims = {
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
    // Prefer an explicitly labelled setting over mentions in the article.
    Matcher setting =
        Pattern.compile("(?im)^(?:film simulation|simulation)\\s*[:：]\\s*([^\\n]+)")
            .matcher(normalized);
    String scan = setting.find() ? setting.group(1) : normalized;
    for (String s : sims)
      if (Pattern.compile("(?im)^\\s*" + Pattern.quote(s) + "(?:\\b|\\s|$)").matcher(scan).find()) {
        sim = s;
        break;
      }
    Recipe r =
        new Recipe(
            UUID.randomUUID().toString(),
            title.replaceAll("(?i)\\s*[|–—]\\s*FUJI X WEEKLY.*", "").trim(),
            sim,
            "Importada de la página de origen. Revisa los valores antes de aplicar.");
    if (r.name.length() > 140) r.name = r.name.substring(0, 140);
    r.sourceUrl = url;
    r.imageUrl = image;
    r.sourceText = text.substring(0, Math.min(text.length(), 80000));
    r.iso = isoSetting(normalized);
    r.highlights = number(normalized, "Highlight(?:s| Tone)?", -2, 4);
    r.shadows = number(normalized, "Shadow(?:s| Tone)?", -2, 4);
    r.color = number(normalized, "Colou?r", -4, 4);
    Matcher wb =
        Pattern.compile(
                "(?i)([+-]?\\d+)\\s*(?:Red|R)\\b\\s*[,/& ]+\\s*([+-]?\\d+)\\s*(?:Blue|B)\\b")
            .matcher(normalized);
    if (wb.find()) {
      r.red = bounded(wb.group(1), -9, 9);
      r.blue = bounded(wb.group(2), -9, 9);
    }
    Matcher temp = Pattern.compile("(?i)\\b([2-9]\\d{3}|10000)\\s*K\\b").matcher(normalized);
    if (temp.find()) r.kelvin = bounded(temp.group(1), 2500, 10000);
    else if (Pattern.compile("(?im)^White Balance\\s*:\\s*Shade").matcher(normalized).find())
      r.kelvin = 7000;
    Matcher grain =
        Pattern.compile("(?im)^Grain(?: Effect)?\\s*:\\s*(Strong|Weak)").matcher(normalized);
    if (grain.find()) r.grain = grain.group(1).equalsIgnoreCase("Strong") ? .035f : .016f;
    return r;
  }

  private static int number(String t, String key, int min, int max) {
    Matcher m = Pattern.compile("(?im)^\\s*" + key + "\\s*[:：]\\s*([+-]?\\d+)").matcher(t);
    return m.find() ? bounded(m.group(1), min, max) : 0;
  }

  public static IsoSetting isoSetting(String text) {
    Matcher iso =
        Pattern.compile("(?im)^\\s*ISO(?: Sensitivity)?\\s*[:：]\\s*([^\\r\\n]+)")
            .matcher(text == null ? "" : text);
    return iso.find() ? IsoSetting.parse(iso.group(1)) : IsoSetting.auto();
  }

  private static int bounded(String v, int min, int max) {
    try {
      return Math.max(min, Math.min(max, Integer.parseInt(v)));
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  public static boolean isRecipe(String text) {
    return Pattern.compile("(?im)^\\s*(?:Highlight(?:s| Tone)?|Shadow(?:s| Tone)?)\\s*:")
        .matcher(text)
        .find();
  }
}
