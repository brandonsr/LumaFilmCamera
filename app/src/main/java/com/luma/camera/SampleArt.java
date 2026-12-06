package com.luma.camera;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Original code-drawn reference, deliberately labelled as an illustration in the UI. */
public final class SampleArt extends View {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private Bitmap bitmap;

  public SampleArt(Context c, Recipe recipe) {
    super(c);
    setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    setRecipe(recipe);
  }

  public void setRecipe(Recipe recipe) {
    Bitmap b = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    paint.setShader(
        new LinearGradient(0, 0, 0, 400, 0xffa9c2bf, 0xffeee1bf, Shader.TileMode.CLAMP));
    c.drawRect(0, 0, 600, 400, paint);
    paint.setShader(null);
    paint.setColor(0xfff7e5af);
    c.drawCircle(444, 98, 36, paint);
    path(
        c,
        0xff849d8e,
        new float[] {0, 230, 140, 116, 290, 243, 390, 160, 600, 275, 600, 400, 0, 400});
    path(
        c,
        0xff425d4b,
        new float[] {0, 303, 90, 224, 220, 292, 360, 221, 600, 325, 600, 400, 0, 400});
    paint.setColor(0xffc79c72);
    c.drawRect(244, 243, 412, 366, paint);
    path(c, 0xff914d39, new float[] {225, 249, 327, 185, 433, 249});
    paint.setColor(0xffe1cca0);
    c.drawRect(256, 257, 399, 360, paint);
    paint.setColor(0xff3b5049);
    c.drawRect(278, 278, 305, 316, paint);
    c.drawRect(348, 278, 375, 316, paint);
    c.drawRect(318, 302, 340, 360, paint);
    path(c, 0xffd2b995, new float[] {321, 360, 337, 360, 400, 400, 286, 400});
    for (int i = 0; i < 12; i++) {
      float x = i * 56f - 16;
      paint.setColor(0xff233f34);
      c.drawRect(x, 280, x + 5, 400, paint);
      path(c, 0xff2b4c3a, new float[] {x - 28, 345, x + 2, 239 + (i % 3) * 14, x + 32, 345});
    }
    int[] pixels = new int[600 * 400];
    b.getPixels(pixels, 0, 600, 0, 0, 600, 400);
    FilmColor color = new FilmColor(recipe);
    for (int y = 0; y < 400; y++)
      for (int x = 0; x < 600; x++) pixels[y * 600 + x] = color.pixel(pixels[y * 600 + x], x, y);
    b.setPixels(pixels, 0, 600, 0, 0, 600, 400);
    if (bitmap != null) bitmap.recycle();
    bitmap = b;
    invalidate();
  }

  private void path(Canvas c, int color, float[] points) {
    paint.setColor(color);
    Path p = new Path();
    p.moveTo(points[0], points[1]);
    for (int i = 2; i < points.length; i += 2) p.lineTo(points[i], points[i + 1]);
    p.close();
    c.drawPath(p, paint);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    if (bitmap != null)
      canvas.drawBitmap(bitmap, null, new Rect(0, 0, getWidth(), getHeight()), paint);
  }
}
