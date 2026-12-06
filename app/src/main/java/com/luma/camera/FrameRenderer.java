package com.luma.camera;

import android.graphics.*;

/** Preview and full-size export share this renderer; all artwork is drawn by the app. */
final class FrameRenderer {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

  void background(Canvas canvas, FrameStyle style, FrameStyle.Layout l) {
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(style.paper);
    canvas.drawRect(0, 0, l.width(), l.height(), paint);
    float unit = Math.min(l.photoWidth(), l.photoHeight());
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(Math.max(1, unit * .002f));
    paint.setColor(style == FrameStyle.INSTANT_BLACK ? 0xff45443a : 0x405f5137);
    canvas.drawRect(
        unit * .008f, unit * .008f, l.width() - unit * .008f, l.height() - unit * .008f, paint);
    paint.setStyle(Paint.Style.FILL);
    if (style == FrameStyle.AGED_PAPER || style == FrameStyle.INSTANT_CREAM) {
      paint.setColor(0x24896b3e);
      for (int i = 0; i < 320; i++) {
        float x = fraction(i * 92821 + 17) * l.width(), y = fraction(i * 68917 + 31) * l.height();
        // Paper texture belongs to the border, never to the photograph.
        if (x < l.left()
            || x >= l.left() + l.photoWidth()
            || y < l.top()
            || y >= l.top() + l.photoHeight())
          canvas.drawCircle(x, y, unit * (.0007f + fraction(i * 571 + 5) * .002f), paint);
      }
    }
    if (style == FrameStyle.DARKROOM) {
      paint.setColor(0xff252820);
      float margin = Math.max(1, unit * .006f);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(unit * .004f);
      canvas.drawRect(
          l.left() - margin,
          l.top() - margin,
          l.left() + l.photoWidth() + margin,
          l.top() + l.photoHeight() + margin,
          paint);
      paint.setStyle(Paint.Style.FILL);
    }
    if (style == FrameStyle.FILM_35) {
      paint.setColor(0xffd9cda9);
      float holeWidth = l.left() * .45f, holeHeight = unit * .035f, step = unit * .065f;
      for (float y = step * .5f; y < l.height() - holeHeight; y += step) {
        float x = (l.left() - holeWidth) * .5f;
        canvas.drawRoundRect(
            x, y, x + holeWidth, y + holeHeight, unit * .006f, unit * .006f, paint);
        canvas.drawRoundRect(
            l.width() - x - holeWidth,
            y,
            l.width() - x,
            y + holeHeight,
            unit * .006f,
            unit * .006f,
            paint);
      }
    }
  }

  void lettering(
      Canvas canvas, FrameStyle style, FrameStyle.Layout l, String caption, String date) {
    float unit = Math.min(l.photoWidth(), l.photoHeight());
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(style == FrameStyle.INSTANT_BLACK ? 0xffe1dbc7 : 0xff5a5346);
    if (style.instant()) {
      String text = caption.trim();
      if (!date.isEmpty()) text += text.isEmpty() ? date : "  ·  " + date;
      if (!text.isEmpty()) {
        paint.setTypeface(Typeface.create("casual", Typeface.NORMAL));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(Math.min(unit * .034f, l.bottom() * .24f));
        while (paint.measureText(text) > l.photoWidth() * .9f && paint.getTextSize() > unit * .012f)
          paint.setTextSize(paint.getTextSize() * .94f);
        while (paint.measureText(text) > l.photoWidth() * .94f && text.length() > 1)
          text = text.substring(0, text.length() - 2) + "…";
        Paint.FontMetrics metrics = paint.getFontMetrics();
        float center = l.top() + l.photoHeight() + l.bottom() * .52f;
        canvas.drawText(
            text, l.width() * .5f, center - (metrics.ascent + metrics.descent) * .5f, paint);
      }
    } else if (style == FrameStyle.FILM_35) {
      paint.setColor(0xffd3a15d);
      paint.setTypeface(Typeface.MONOSPACE);
      paint.setTextAlign(Paint.Align.LEFT);
      paint.setTextSize(unit * .024f);
      canvas.drawText("LUMA  /  35", l.left(), l.top() * .67f, paint);
      paint.setTextAlign(Paint.Align.RIGHT);
      canvas.drawText("24  ▸", l.left() + l.photoWidth(), l.height() - l.bottom() * .32f, paint);
    }
  }

  private float fraction(int seed) {
    int hash = (seed ^ (seed >>> 13)) * 1274126177;
    return ((hash >>> 8) & 65535) / 65535f;
  }
}
