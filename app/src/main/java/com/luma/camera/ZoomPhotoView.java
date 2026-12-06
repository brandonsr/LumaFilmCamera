package com.luma.camera;

import android.content.Context;
import android.graphics.*;
import android.view.*;

final class ZoomPhotoView extends View {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private Bitmap bitmap;
  private float zoom = 1, offsetX, offsetY, lastX, lastY;
  private final ScaleGestureDetector scale;
  private final GestureDetector gestures;

  ZoomPhotoView(Context context) {
    super(context);
    setContentDescription(
        "Fotografía. Pellizca para ampliar; toca dos veces para acercar o restablecer.");
    scale =
        new ScaleGestureDetector(
            context,
            new ScaleGestureDetector.SimpleOnScaleGestureListener() {
              @Override
              public boolean onScale(ScaleGestureDetector detector) {
                zoomAt(
                    zoom * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                return true;
              }
            });
    gestures =
        new GestureDetector(
            context,
            new GestureDetector.SimpleOnGestureListener() {
              @Override
              public boolean onDown(MotionEvent e) {
                return true;
              }

              @Override
              public boolean onDoubleTap(MotionEvent e) {
                if (zoom > 1.1f) reset();
                else zoomAt(2.5f, e.getX(), e.getY());
                return true;
              }
            });
  }

  void photo(Bitmap bitmap) {
    this.bitmap = bitmap;
    reset();
  }

  private void reset() {
    zoom = 1;
    offsetX = offsetY = 0;
    invalidate();
  }

  private float fit() {
    return bitmap == null
        ? 1
        : Math.min(
            getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
  }

  private void zoomAt(float value, float x, float y) {
    float next = Math.max(1, Math.min(6, value)), ratio = next / zoom;
    offsetX = (offsetX - (x - getWidth() * .5f)) * ratio + (x - getWidth() * .5f);
    offsetY = (offsetY - (y - getHeight() * .5f)) * ratio + (y - getHeight() * .5f);
    zoom = next;
    clamp();
    invalidate();
  }

  private void clamp() {
    if (bitmap == null) return;
    float halfW = Math.max(0, (bitmap.getWidth() * fit() * zoom - getWidth()) * .5f),
        halfH = Math.max(0, (bitmap.getHeight() * fit() * zoom - getHeight()) * .5f);
    offsetX = Math.max(-halfW, Math.min(halfW, offsetX));
    offsetY = Math.max(-halfH, Math.min(halfH, offsetY));
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    clamp();
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    if (bitmap == null) return;
    float width = bitmap.getWidth() * fit() * zoom, height = bitmap.getHeight() * fit() * zoom;
    canvas.drawBitmap(
        bitmap,
        null,
        new RectF(
            (getWidth() - width) * .5f + offsetX,
            (getHeight() - height) * .5f + offsetY,
            (getWidth() + width) * .5f + offsetX,
            (getHeight() + height) * .5f + offsetY),
        paint);
  }

  @Override
  public boolean onTouchEvent(MotionEvent event) {
    scale.onTouchEvent(event);
    gestures.onTouchEvent(event);
    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
      lastX = event.getX();
      lastY = event.getY();
    } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
      if (!scale.isInProgress() && event.getPointerCount() == 1) {
        offsetX += event.getX() - lastX;
        offsetY += event.getY() - lastY;
        clamp();
        invalidate();
      }
      lastX = event.getX();
      lastY = event.getY();
    } else if (event.getActionMasked() == MotionEvent.ACTION_POINTER_UP) {
      int index = event.getActionIndex() == 0 ? 1 : 0;
      lastX = event.getX(index);
      lastY = event.getY(index);
    } else if (event.getActionMasked() == MotionEvent.ACTION_UP) performClick();
    return true;
  }

  @Override
  public boolean performClick() {
    super.performClick();
    return true;
  }
}
