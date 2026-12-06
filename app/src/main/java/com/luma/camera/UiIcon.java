package com.luma.camera;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Small native outline icons; no font glyph or bitmap dependency. */
final class UiIcon extends Drawable {
  private final String name;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

  UiIcon(String name, int color) {
    this.name = name;
    paint.setColor(color);
    paint.setStrokeWidth(1.7f);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeJoin(Paint.Join.ROUND);
  }

  @Override
  public void draw(Canvas canvas) {
    canvas.save();
    canvas.translate(getBounds().left, getBounds().top);
    canvas.scale(getBounds().width() / 24f, getBounds().height() / 24f);
    paint.setStyle(Paint.Style.STROKE);
    switch (name) {
      case "gallery":
        rect(canvas, 3, 4, 21, 20, 3);
        canvas.drawCircle(8, 9, 1.4f, paint);
        path(canvas, 4, 17, 9, 12, 13, 16, 16, 12, 21, 17);
        break;
      case "flip":
        rect(canvas, 4, 6, 20, 19, 3);
        path(canvas, 8, 6, 9, 3, 15, 3, 16, 6);
        path(canvas, 8, 13, 10, 10, 14, 10, 16, 12);
        path(canvas, 16, 9, 16, 12, 13, 12);
        path(canvas, 16, 14, 14, 17, 10, 17, 8, 15);
        break;
      case "grid":
        for (int i = 1; i < 3; i++) {
          float n = 4 + i * 16f / 3;
          canvas.drawLine(n, 4, n, 20, paint);
          canvas.drawLine(4, n, 20, n, paint);
        }
        rect(canvas, 4, 4, 20, 20, 2);
        break;
      case "back":
        path(canvas, 14, 5, 7, 12, 14, 19);
        break;
      case "next":
        path(canvas, 10, 5, 17, 12, 10, 19);
        break;
      case "info":
        canvas.drawCircle(12, 12, 9, paint);
        path(canvas, 12, 11, 12, 17);
        canvas.drawPoint(12, 7, paint);
        break;
      case "share":
        path(canvas, 12, 15, 12, 3);
        path(canvas, 8, 7, 12, 3, 16, 7);
        path(canvas, 5, 12, 5, 20, 19, 20, 19, 12);
        break;
      case "plus":
        path(canvas, 5, 12, 19, 12);
        path(canvas, 12, 5, 12, 19);
        break;
      case "search":
        canvas.drawCircle(10.5f, 10.5f, 6.5f, paint);
        path(canvas, 16, 16, 21, 21);
        break;
      case "globe":
        canvas.drawCircle(12, 12, 9, paint);
        canvas.drawOval(8, 3, 16, 21, paint);
        path(canvas, 3, 12, 21, 12);
        break;
      case "frame":
        rect(canvas, 4, 3, 20, 21, 1);
        rect(canvas, 7, 6, 17, 15, 0);
        break;
      case "camera":
        rect(canvas, 3, 6, 21, 20, 3);
        path(canvas, 7, 6, 9, 3, 15, 3, 17, 6);
        canvas.drawCircle(12, 13, 4, paint);
        break;
      case "edit":
        path(canvas, 4, 20, 5, 15, 16, 4, 20, 8, 9, 19, 4, 20);
        path(canvas, 14, 6, 18, 10);
        break;
      case "trash":
        path(canvas, 5, 6, 19, 6);
        path(canvas, 9, 6, 9, 3, 15, 3, 15, 6);
        path(canvas, 7, 6, 8, 21, 16, 21, 17, 6);
        path(canvas, 10, 10, 10, 17);
        path(canvas, 14, 10, 14, 17);
        break;
      case "reload":
        canvas.drawArc(4, 4, 20, 20, 40, 285, false, paint);
        path(canvas, 19, 3, 19, 8, 14, 8);
        break;
      default:
        canvas.drawCircle(12, 12, 8, paint);
    }
    canvas.restore();
  }

  private void rect(Canvas c, float l, float t, float r, float b, float radius) {
    c.drawRoundRect(l, t, r, b, radius, radius, paint);
  }

  private void path(Canvas c, float... points) {
    Path p = new Path();
    p.moveTo(points[0], points[1]);
    for (int i = 2; i < points.length; i += 2) p.lineTo(points[i], points[i + 1]);
    c.drawPath(p, paint);
  }

  @Override
  public void setAlpha(int alpha) {
    paint.setAlpha(alpha);
    invalidateSelf();
  }

  @Override
  public void setColorFilter(ColorFilter filter) {
    paint.setColorFilter(filter);
    invalidateSelf();
  }

  @Override
  public int getOpacity() {
    return PixelFormat.TRANSLUCENT;
  }
}
