package com.luma.camera;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;
import java.util.*;
import java.util.regex.*;

final class PhotoLibrary {
  record Photo(
      Uri uri,
      String filename,
      String mime,
      int width,
      int height,
      long added,
      PhotoMetadata metadata) {
    String kindLabel() {
      return metadata.kind.equals("original")
          ? "JPEG original"
          : metadata.kind.equals("frame") ? "Con marco" : "Con receta";
    }
  }

  record Album(String id, String name, List<Photo> photos) {}

  private record Candidate(
      Uri uri, String name, String mime, int width, int height, long added, String description) {}

  private static final Pattern STAMP = Pattern.compile("^LUMA_(\\d{8}_\\d{6}_\\d{3})_");
  private final Context context;

  PhotoLibrary(Context context) {
    this.context = context.getApplicationContext();
  }

  List<Photo> load() throws IOException {
    String[] columns = {
      MediaStore.Images.Media._ID,
      MediaStore.Images.Media.DISPLAY_NAME,
      MediaStore.Images.Media.MIME_TYPE,
      MediaStore.Images.Media.WIDTH,
      MediaStore.Images.Media.HEIGHT,
      MediaStore.Images.Media.DATE_ADDED,
      MediaStore.Images.Media.DESCRIPTION
    };
    List<Candidate> files = new ArrayList<>();
    try (Cursor c =
        context
            .getContentResolver()
            .query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                columns,
                MediaStore.Images.Media.RELATIVE_PATH
                    + " LIKE ? AND "
                    + MediaStore.Images.Media.DISPLAY_NAME
                    + " LIKE ? AND "
                    + MediaStore.Images.Media.IS_PENDING
                    + " = 0",
                new String[] {"Pictures/Luma/%", "LUMA_%"},
                MediaStore.Images.Media.DATE_ADDED
                    + " DESC, "
                    + MediaStore.Images.Media._ID
                    + " DESC")) {
      if (c == null) throw new IOException("No se pudo consultar Pictures/Luma");
      while (c.moveToNext())
        files.add(
            new Candidate(
                ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0)),
                c.getString(1),
                c.getString(2),
                c.getInt(3),
                c.getInt(4),
                c.getLong(5) * 1000,
                c.getString(6)));
    }
    Map<String, PhotoMetadata> known;
    try (PhotoCatalog catalog = new PhotoCatalog(context)) {
      known = catalog.all();
    }
    Set<String> indexed = new HashSet<>(known.keySet());
    Map<String, PhotoMetadata> pairs = new HashMap<>();
    for (Candidate file : files) {
      PhotoMetadata metadata = known.get(file.uri.toString());
      if (metadata == null) metadata = PhotoMetadata.decode(file.description);
      if (metadata == null && "image/png".equals(file.mime)) {
        try (InputStream in = context.getContentResolver().openInputStream(file.uri)) {
          if (in != null) metadata = PhotoMetadata.decode(PngMetadata.description(in));
        } catch (IOException | RuntimeException ignored) {
        }
      }
      if (metadata == null && "image/jpeg".equals(file.mime)) {
        try (InputStream in = context.getContentResolver().openInputStream(file.uri)) {
          if (in != null)
            metadata =
                PhotoMetadata.decode(
                    new ExifInterface(in).getAttribute(ExifInterface.TAG_USER_COMMENT));
        } catch (IOException | RuntimeException ignored) {
        }
      }
      if (metadata != null) {
        known.put(file.uri.toString(), metadata);
        if (!metadata.kind.equals("original")) pairs.put(stamp(file.name), metadata);
      }
    }
    List<Photo> result = new ArrayList<>();
    List<Recipe> recipes = new RecipeStore(context).all();
    try (PhotoCatalog catalog = new PhotoCatalog(context)) {
      for (Candidate file : files) {
        PhotoMetadata metadata = known.get(file.uri.toString());
        if (metadata == null && file.name.endsWith("_original.jpg")) {
          PhotoMetadata pair = pairs.get(stamp(file.name));
          if (pair != null) metadata = pair.original();
        }
        if (metadata == null) {
          Recipe recipe = null;
          if (file.name.endsWith(".png") || file.name.endsWith(".jpg"))
            for (Recipe r : recipes)
              if (file.name.endsWith("_" + r.id.replaceAll("[^a-zA-Z0-9]", "") + ".png")
                  || file.name.endsWith("_" + r.id.replaceAll("[^a-zA-Z0-9]", "") + ".jpg")) {
                recipe = r;
                break;
              }
          if (recipe == null)
            recipe =
                new Recipe(
                    "unidentified",
                    "Sin receta registrada",
                    "Natural",
                    "Foto anterior sin metadatos suficientes para identificar la receta.");
          metadata =
              new PhotoMetadata(
                  recipe,
                  file.name.endsWith("_original.jpg") ? "original" : "photo",
                  "",
                  "",
                  file.added);
        }
        if (!indexed.contains(file.uri.toString())) catalog.put(file.uri, metadata);
        result.add(
            new Photo(
                file.uri, file.name, file.mime, file.width, file.height, file.added, metadata));
      }
    }
    return result;
  }

  static List<Album> albums(List<Photo> photos) {
    Map<String, List<Photo>> groups = new LinkedHashMap<>();
    for (Photo photo : photos)
      groups.computeIfAbsent(photo.metadata.recipe.id, key -> new ArrayList<>()).add(photo);
    List<Album> result = new ArrayList<>();
    for (Map.Entry<String, List<Photo>> group : groups.entrySet())
      result.add(
          new Album(
              group.getKey(), group.getValue().get(0).metadata.recipe.name, group.getValue()));
    return result;
  }

  private static String stamp(String name) {
    Matcher matcher = STAMP.matcher(name);
    return matcher.find() ? matcher.group(1) : name;
  }
}
