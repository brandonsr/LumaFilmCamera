package com.luma.camera;

import org.json.*;

/** A recipe snapshot belongs to the photograph, even if the recipe is later renamed or deleted. */
public final class PhotoMetadata {
  public final Recipe recipe;
  public final String kind, frame, source, processing;
  public final long capturedAt;

  public PhotoMetadata(Recipe recipe, String kind, String frame, String source, long capturedAt) {
    this(recipe, kind, frame, source, capturedAt, "");
  }

  public PhotoMetadata(
      Recipe recipe, String kind, String frame, String source, long capturedAt, String processing) {
    this.processing = processing;
    this.recipe = recipe;
    this.kind = kind;
    this.frame = frame;
    this.source = source;
    this.capturedAt = capturedAt;
  }

  public String encode() {
    try {
      JSONObject snapshot = recipe.toJson();
      snapshot.remove("sourceText");
      return new JSONObject()
          .put("luma", 1)
          .put("recipe", snapshot)
          .put("kind", kind)
          .put("frame", frame)
          .put("source", source)
          .put("capturedAt", capturedAt)
          .put("processing", processing)
          .toString();
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  public static PhotoMetadata decode(String value) {
    if (value == null) return null;
    try {
      int start = value.indexOf('{'), end = value.lastIndexOf('}');
      if (start < 0 || end < start) return null;
      JSONObject json = new JSONObject(value.substring(start, end + 1));
      if (json.has("recipe"))
        return new PhotoMetadata(
            Recipe.fromJson(json.getJSONObject("recipe")),
            json.optString("kind", "photo"),
            json.optString("frame"),
            json.optString("source"),
            json.optLong("capturedAt"),
            json.optString("processing"));
      if (json.has("id") && json.has("simulation"))
        return new PhotoMetadata(Recipe.fromJson(json), "photo", "", "", 0);
    } catch (JSONException ignored) {
    }
    return null;
  }

  public PhotoMetadata original() {
    return new PhotoMetadata(recipe, "original", "", source, capturedAt);
  }
}
