package com.luma.camera;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** A visual frame picker that keeps the photo as the main content. */
final class FrameChoice extends View {
  private final FrameStyle frame;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

  FrameChoice(Context context, FrameStyle frame) {
    super(context);
    this.frame = frame;
    setContentDescription(frame.title);
    setTooltipText(frame.title);
    setFocusable(true);
    setClickable(true);
  }

  @Override
  public void setSelected(boolean selected) {
    super.setSelected(selected);
    invalidate();
  }

  @Override
  protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(Ui.PANEL);
    c.drawRoundRect(2 * d, 2 * d, w - 2 * d, h - 2 * d, 14 * d, 14 * d, paint);
    if (isSelected()) {
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(2 * d);
      paint.setColor(Ui.ACCENT);
      c.drawRoundRect(3 * d, 3 * d, w - 3 * d, h - 3 * d, 13 * d, 13 * d, paint);
      paint.setStyle(Paint.Style.FILL);
    }
    float left = w * .24f, top = h * .15f, right = w * .76f, bottom = h * .85f;
    paint.setColor(frame.paper);
    c.drawRoundRect(left, top, right, bottom, 1.5f * d, 1.5f * d, paint);
    float edge = frame == FrameStyle.DARKROOM ? 2 * d : 5 * d,
        foot = frame.instant() ? 12 * d : edge;
    paint.setColor(0xff758b73);
    c.drawRect(left + edge, top + edge, right - edge, bottom - foot, paint);
    paint.setColor(0xffb8c7a3);
    c.drawCircle(w * .48f, h * .39f, 5 * d, paint);
    if (frame == FrameStyle.FILM_35) {
      paint.setColor(0xffb7b29e);
      for (int n = 0; n < 5; n++) {
        float y = top + 4 * d + n * 8 * d;
        c.drawRect(left + d, y, left + 3 * d, y + 4 * d, paint);
        c.drawRect(right - 3 * d, y, right - d, y + 4 * d, paint);
      }
    }
  }
}
