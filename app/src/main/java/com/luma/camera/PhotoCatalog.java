package com.luma.camera;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.net.Uri;
import android.util.Log;
import java.util.*;

/** Local index; portable recipe metadata is also kept in MediaStore and processed PNGs. */
final class PhotoCatalog extends SQLiteOpenHelper {
  PhotoCatalog(Context context) {
    super(context.getApplicationContext(), "luma-gallery.db", null, 1);
  }

  @Override
  public void onCreate(SQLiteDatabase db) {
    db.execSQL("CREATE TABLE photos (uri TEXT PRIMARY KEY, metadata TEXT NOT NULL)");
  }

  @Override
  public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}

  Map<String, PhotoMetadata> all() {
    Map<String, PhotoMetadata> result = new HashMap<>();
    try (Cursor c =
        getReadableDatabase()
            .query("photos", new String[] {"uri", "metadata"}, null, null, null, null, null)) {
      while (c.moveToNext()) {
        PhotoMetadata metadata = PhotoMetadata.decode(c.getString(1));
        if (metadata != null) result.put(c.getString(0), metadata);
      }
    }
    return result;
  }

  void put(Uri uri, PhotoMetadata metadata) {
    ContentValues values = new ContentValues();
    values.put("uri", uri.toString());
    values.put("metadata", metadata.encode());
    getWritableDatabase()
        .insertWithOnConflict("photos", null, values, SQLiteDatabase.CONFLICT_REPLACE);
  }

  static void remember(Context context, Uri uri, PhotoMetadata metadata) {
    try (PhotoCatalog catalog = new PhotoCatalog(context)) {
      catalog.put(uri, metadata);
    } catch (RuntimeException e) {
      Log.w("LumaGallery", "Photo saved; local index will be rebuilt from embedded metadata", e);
    }
  }
}
