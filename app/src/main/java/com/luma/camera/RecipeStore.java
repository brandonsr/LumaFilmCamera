package com.luma.camera;

import android.content.*;
import java.util.*;
import org.json.*;

public final class RecipeStore {
  private final android.content.SharedPreferences prefs;

  public RecipeStore(Context context) {
    prefs = context.getSharedPreferences("luma", Context.MODE_PRIVATE);
  }

  public List<Recipe> all() {
    List<Recipe> result = Recipe.defaults();
    try {
      JSONArray array = new JSONArray(prefs.getString("recipes", "[]"));
      for (int i = 0; i < array.length(); i++) result.add(Recipe.fromJson(array.getJSONObject(i)));
    } catch (JSONException ignored) {
    }
    return result;
  }

  public void save(Recipe recipe) {
    List<Recipe> list = all();
    list.removeIf(r -> r.id.equals(recipe.id));
    list.add(recipe);
    JSONArray array = new JSONArray();
    try {
      for (Recipe r : list) if (!isBuiltIn(r.id)) array.put(r.toJson());
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
    prefs.edit().putString("recipes", array.toString()).apply();
  }

  public void delete(String id) {
    List<Recipe> list = all();
    JSONArray array = new JSONArray();
    try {
      for (Recipe r : list) if (!isBuiltIn(r.id) && !r.id.equals(id)) array.put(r.toJson());
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
    prefs.edit().putString("recipes", array.toString()).apply();
  }

  public boolean isBuiltIn(String id) {
    return Recipe.defaults().stream().anyMatch(r -> r.id.equals(id));
  }

  public String selected() {
    return prefs.getString("selected", "chrome");
  }

  public void selected(String id) {
    prefs.edit().putString("selected", id).apply();
  }

  public PhotoFormat photoFormat() {
    try {
      return PhotoFormat.valueOf(prefs.getString("photoFormat", "PNG"));
    } catch (IllegalArgumentException e) {
      return PhotoFormat.PNG;
    }
  }

  public void photoFormat(PhotoFormat format) {
    prefs.edit().putString("photoFormat", format.name()).apply();
  }

  public boolean hdr() {
    return prefs.getBoolean("hdr", true);
  }

  public void hdr(boolean enabled) {
    prefs.edit().putBoolean("hdr", enabled).apply();
  }

  public boolean keepOriginal() {
    return prefs.getBoolean("keepOriginal", true);
  }

  public void keepOriginal(boolean value) {
    prefs.edit().putBoolean("keepOriginal", value).apply();
  }
}
