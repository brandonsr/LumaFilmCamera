package com.luma.camera;

import java.util.*;
import org.json.JSONException;
import org.json.JSONObject;

/** User editable, device-independent interpretation of a film recipe. */
public final class Recipe {
  public String id, name, simulation, description, sourceUrl = "", imageUrl = "", sourceText = "";
  public int color, red, blue, kelvin = 5500;
  public float highlights, shadows;
  public float grain, fade;
  public IsoSetting iso = IsoSetting.auto();

  public Recipe(String id, String name, String simulation, String description) {
    this.id = id;
    this.name = name;
    this.simulation = simulation;
    this.description = description;
  }

  public Recipe copy() {
    try {
      return fromJson(toJson());
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  public JSONObject toJson() throws JSONException {
    JSONObject j = new JSONObject();
    j.put("id", id);
    j.put("name", name);
    j.put("simulation", simulation);
    j.put("description", description);
    j.put("sourceUrl", sourceUrl);
    j.put("imageUrl", imageUrl);
    j.put("sourceText", sourceText);
    j.put("color", color);
    j.put("highlights", highlights);
    j.put("shadows", shadows);
    j.put("red", red);
    j.put("blue", blue);
    j.put("kelvin", kelvin);
    j.put("grain", grain);
    j.put("fade", fade);
    j.put("iso", iso.source());
    return j;
  }

  public static Recipe fromJson(JSONObject j) {
    Recipe r =
        new Recipe(
            j.optString("id", UUID.randomUUID().toString()),
            j.optString("name", "Mi receta"),
            j.optString("simulation", "Classic Chrome"),
            j.optString("description", "Receta personal"));
    r.sourceUrl = j.optString("sourceUrl");
    r.imageUrl = j.optString("imageUrl");
    r.sourceText = j.optString("sourceText");
    r.iso =
        j.has("iso") ? IsoSetting.parse(j.optString("iso")) : RecipeParser.isoSetting(r.sourceText);
    r.color = clamp(j.optInt("color"), -4, 4);
    r.highlights = (float) Math.max(-2, Math.min(4, j.optDouble("highlights", 0)));
    r.shadows = (float) Math.max(-2, Math.min(4, j.optDouble("shadows", 0)));
    r.red = clamp(j.optInt("red"), -9, 9);
    r.blue = clamp(j.optInt("blue"), -9, 9);
    r.kelvin = clamp(j.optInt("kelvin", 5500), 2500, 10000);
    r.grain = Math.max(0, Math.min(.12f, (float) j.optDouble("grain", 0)));
    r.fade = Math.max(0, Math.min(.2f, (float) j.optDouble("fade", 0)));
    return r;
  }

  private static int clamp(int v, int min, int max) {
    return Math.max(min, Math.min(max, v));
  }

  public static List<Recipe> defaults() {
    List<Recipe> list = new ArrayList<>();
    Recipe r = new Recipe("natural", "Sin receta", "Natural", "El color original de tu cámara.");
    list.add(r);
    r =
        new Recipe(
            "chrome",
            "Cromo suave",
            "Classic Chrome",
            "Color discreto, verdes suaves y un toque cálido. Interpretación propia.");
    r.color = -1;
    r.highlights = -1;
    r.shadows = 1;
    r.red = 2;
    r.blue = -2;
    r.fade = .025f;
    r.grain = .014f;
    list.add(r);
    r =
        new Recipe(
            "gold",
            "Luz dorada",
            "Classic Negative",
            "Tardes cálidas y sombras con carácter. Interpretación propia.");
    r.color = 1;
    r.highlights = -1;
    r.shadows = 2;
    r.kelvin = 6500;
    r.red = 2;
    r.blue = -3;
    r.grain = .022f;
    list.add(r);
    r =
        new Recipe(
            "soft",
            "Día de verano",
            "Astia",
            "Piel delicada, luz abierta y color luminoso. Interpretación propia.");
    r.highlights = -2;
    r.shadows = -1;
    r.color = 1;
    r.red = 1;
    r.fade = .035f;
    list.add(r);
    r =
        new Recipe(
            "mono",
            "Plata 400",
            "Acros",
            "Blanco y negro profundo con grano fino. Interpretación propia.");
    r.highlights = -1;
    r.shadows = 2;
    r.grain = .035f;
    r.fade = .018f;
    list.add(r);
    r =
        new Recipe(
            "cinema",
            "Cine tranquilo",
            "Eterna",
            "Contraste sereno, sombras abiertas y tonos apagados. Interpretación propia.");
    r.color = -2;
    r.highlights = -2;
    r.shadows = -1;
    r.fade = .045f;
    list.add(r);
    return list;
  }
}
