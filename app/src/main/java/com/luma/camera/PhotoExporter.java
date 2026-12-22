package com.luma.camera;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.provider.MediaStore;
import androidx.exifinterface.media.ExifInterface;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Full-resolution export with adaptive decoding and streaming PNG/JPG output. */
public final class PhotoExporter {
  public interface Progress {
    void update(String message);
  }

  public record Result(
      Uri photo, Uri original, int width, int height, String warning, String processing) {
    public Result(Uri photo, Uri original, int width, int height, String warning) {
      this(photo, original, width, height, warning, "");
    }
  }

  private final Context context;

  public PhotoExporter(Context context) {
    this.context = context.getApplicationContext();
  }

  public Result export(File jpeg, Recipe recipe, boolean keepOriginal, Progress progress)
      throws Exception {
    return export(jpeg, recipe, keepOriginal, new RecipeStore(context).photoFormat(), progress);
  }

  public Result export(
      File jpeg, Recipe recipe, boolean keepOriginal, PhotoFormat format, Progress progress)
      throws Exception {
    return export(jpeg, null, recipe, keepOriginal, format, progress);
  }

  public Result export(
      HdrCapture hdr, Recipe recipe, boolean keepOriginal, PhotoFormat format, Progress progress)
      throws Exception {
    return export(hdr.reference(), hdr, recipe, keepOriginal, format, progress);
  }

  private Result export(
      File jpeg,
      HdrCapture hdr,
      Recipe recipe,
      boolean keepOriginal,
      PhotoFormat format,
      Progress progress)
      throws Exception {
    String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
    // The source is published first. A failed render must never lose the captured photograph.
    progress.update("Guardando original a resolución completa…");
    PhotoMetadata originalMetadata =
        new PhotoMetadata(recipe, "original", "", "", System.currentTimeMillis());
    Uri original = publishOriginal(jpeg, "LUMA_" + stamp + "_original.jpg", originalMetadata);
    if (recipe.simulation.equals("Natural") && hdr == null)
      return new Result(original, original, dimensions(jpeg)[0], dimensions(jpeg)[1], "");
    Uri filtered = null;
    try {
      progress.update("Revelando «" + recipe.name + "» sin reducir píxeles…");
      ExifInterface exif = new ExifInterface(jpeg.getAbsolutePath());
      int orientation =
          exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
      BitmapFactory.Options bounds = new BitmapFactory.Options();
      bounds.inJustDecodeBounds = true;
      BitmapFactory.decodeFile(jpeg.getAbsolutePath(), bounds);
      int ow = Orientation.swapsAxes(orientation) ? bounds.outHeight : bounds.outWidth;
      int oh = Orientation.swapsAxes(orientation) ? bounds.outWidth : bounds.outHeight;
      filtered =
          insert(
              "LUMA_" + stamp + "_" + recipe.id.replaceAll("[^a-zA-Z0-9]", "") + format.extension,
              format.mime,
              ow,
              oh);
      PhotoMetadata photoMetadata =
          new PhotoMetadata(
              recipe,
              "photo",
              "",
              original.toString(),
              originalMetadata.capturedAt,
              hdr == null ? "" : "HDR · " + hdr.frames().size() + " tomas · fusión selectiva");
      String metadata =
          photoMetadata.encode()
              + "\nISO: "
              + exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)
              + "; exposure: "
              + exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME);
      boolean merged = false;
      if (hdr != null && hdr.frames().size() > 1) {
        try (OutputStream out = requireOutput(filtered)) {
          HdrDeveloping.render(hdr, recipe, out, metadata, progress, format);
          merged = true;
        } catch (Exception | OutOfMemoryError e) {
          android.util.Log.w("LumaHDR", "Reference retained instead of unsafe fusion", e);
        }
      }
      if (!merged) {
        if (hdr != null) {
          photoMetadata =
              new PhotoMetadata(
                  recipe,
                  "photo",
                  "",
                  original.toString(),
                  originalMetadata.capturedAt,
                  "Referencia · HDR descartado por movimiento, falta de detalle o límite del"
                      + " lente");
          metadata = photoMetadata.encode();
        }
        try (OutputStream out = requireOutput(filtered)) {
          PhotoDeveloping.render(
              jpeg,
              recipe,
              out,
              metadata,
              progress,
              true,
              format,
              hdr == null ? 0 : HdrDeveloping.referenceTone(jpeg));
        }
      }
      if (format == PhotoFormat.JPG)
        JpegMetadata.write(context, filtered, exif, photoMetadata, ow, oh);
      finish(filtered);
      register(filtered, photoMetadata);
      if (!keepOriginal) {
        try {
          context.getContentResolver().delete(original, null, null);
          original = null;
        } catch (RuntimeException e) {
          // Publishing succeeded; an original-cleanup error must not remove the finished
          // photograph.
          return new Result(
              filtered,
              original,
              ow,
              oh,
              "La receta se guardó. El JPEG original también se conservó porque no pudo"
                  + " eliminarse.");
        }
      }
      return new Result(
          filtered, original, ow, oh, hdr == null ? "" : hdr.warning(), photoMetadata.processing);
    } catch (Exception | OutOfMemoryError e) {
      if (filtered != null) context.getContentResolver().delete(filtered, null, null);
      int[] dim = dimensions(jpeg);
      return new Result(
          original,
          original,
          dim[0],
          dim[1],
          "Se guardó el original. No se pudo revelar la receta: " + e.getMessage());
    }
  }

  private int[] dimensions(File f) {
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(f.getAbsolutePath(), o);
    return new int[] {o.outWidth, o.outHeight};
  }

  private Uri publishOriginal(File file, String name, PhotoMetadata metadata) throws IOException {
    int[] dim = dimensions(file);
    Uri uri = insert(name, "image/jpeg", dim[0], dim[1]);
    try (InputStream in = new FileInputStream(file);
        OutputStream out = requireOutput(uri)) {
      byte[] buffer = new byte[65536];
      int n;
      while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
      finish(uri);
      register(uri, metadata);
      return uri;
    } catch (IOException e) {
      context.getContentResolver().delete(uri, null, null);
      throw e;
    }
  }

  private Uri insert(String name, String mime, int w, int h) throws IOException {
    ContentValues v = new ContentValues();
    v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
    v.put(MediaStore.Images.Media.MIME_TYPE, mime);
    v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Luma");
    v.put(MediaStore.Images.Media.IS_PENDING, 1);
    v.put(MediaStore.Images.Media.WIDTH, w);
    v.put(MediaStore.Images.Media.HEIGHT, h);
    Uri uri = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
    if (uri == null) throw new IOException("No se pudo crear la foto en la galería");
    return uri;
  }

  private OutputStream requireOutput(Uri uri) throws IOException {
    OutputStream out = context.getContentResolver().openOutputStream(uri, "wt");
    if (out == null) throw new IOException("No se pudo abrir la foto para escritura");
    return out;
  }

  private void finish(Uri uri) {
    ContentValues v = new ContentValues();
    v.put(MediaStore.Images.Media.IS_PENDING, 0);
    context.getContentResolver().update(uri, v, null, null);
  }

  private void register(Uri uri, PhotoMetadata metadata) {
    PhotoCatalog.remember(context, uri, metadata);
    try {
      ContentValues values = new ContentValues();
      values.put(MediaStore.Images.Media.DESCRIPTION, metadata.encode());
      context.getContentResolver().update(uri, values, null, null);
    } catch (RuntimeException e) {
      android.util.Log.w(
          "LumaGallery", "Recipe remains available in the local index and image metadata", e);
    }
  }
}
