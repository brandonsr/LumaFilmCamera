package com.luma.camera;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.*;
import java.util.concurrent.*;

final class GalleryImages implements Closeable {
  interface Loaded {
    void ready(Bitmap bitmap);

    void failed();
  }

  private final Context context;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService threads = Executors.newFixedThreadPool(2);
  private final LruCache<String, Bitmap> cache =
      new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
          return value.getAllocationByteCount();
        }
      };
  private volatile boolean closed;

  GalleryImages(Context context) {
    this.context = context.getApplicationContext();
  }

  void load(Uri uri, int limit, Loaded loaded) {
    String key = uri + ":" + limit;
    Bitmap saved = cache.get(key);
    if (saved != null) {
      loaded.ready(saved);
      return;
    }
    threads.execute(
        () -> {
          try {
            Bitmap bitmap =
                ImageDecoder.decodeBitmap(
                    ImageDecoder.createSource(context.getContentResolver(), uri),
                    (decoder, info, source) -> {
                      decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                      int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                      decoder.setTargetSampleSize(
                          Math.max(1, (int) Math.ceil(longest / (double) limit)));
                      decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                    });
            // Let the hardware renderer filter minified photos rather than skip fine line detail.
            bitmap.setHasMipMap(true);
            if (!closed) {
              cache.put(key, bitmap);
              main.post(
                  () -> {
                    if (!closed) loaded.ready(bitmap);
                  });
            }
          } catch (IOException | RuntimeException | OutOfMemoryError e) {
            main.post(
                () -> {
                  if (!closed) loaded.failed();
                });
          }
        });
  }

  void thumbnail(Uri uri, ImageView view) {
    String key = uri.toString();
    view.setTag(key);
    view.setImageDrawable(null);
    load(
        uri,
        500,
        new Loaded() {
          public void ready(Bitmap bitmap) {
            if (key.equals(view.getTag())) view.setImageBitmap(bitmap);
          }

          public void failed() {
            if (key.equals(view.getTag())) view.setContentDescription("Imagen no disponible");
          }
        });
  }

  @Override
  public void close() {
    closed = true;
    threads.shutdownNow();
    cache.evictAll();
  }
}
