package com.luma.camera;

import android.content.Context;
import android.graphics.*;
import android.view.View;

final class FramePreviewView extends View {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final FrameRenderer renderer = new FrameRenderer();
  private Bitmap bitmap;
  private FrameStyle style = FrameStyle.INSTANT_WHITE;
  private float amount = 1;
  private String caption = "", date = "";

  FramePreviewView(Context context) {
    super(context);
    setContentDescription(
        "Vista previa del marco. La imagen completa se conserva dentro del borde.");
  }

  void photo(Bitmap bitmap) {
    this.bitmap = bitmap;
    invalidate();
  }

  void options(FrameStyle style, float amount, String caption, String date) {
    this.style = style;
    this.amount = amount;
    this.caption = caption;
    this.date = date;
    invalidate();
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    if (bitmap == null) return;
    FrameStyle.Layout layout = style.layout(bitmap.getWidth(), bitmap.getHeight(), amount);
    float scale =
        Math.min((getWidth() - 24f) / layout.width(), (getHeight() - 24f) / layout.height());
    if (scale <= 0) return;
    canvas.save();
    canvas.translate(
        (getWidth() - layout.width() * scale) * .5f, (getHeight() - layout.height() * scale) * .5f);
    canvas.scale(scale, scale);
    renderer.background(canvas, style, layout);
    canvas.drawBitmap(bitmap, layout.left(), layout.top(), paint);
    renderer.lettering(canvas, style, layout, caption, date);
    canvas.restore();
  }
}
