package com.luma.camera;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;

final class Ui {
  static final int BG = 0xff101410,
      PANEL = 0xff1d251f,
      LINE = 0xff344036,
      TEXT = 0xfff0f1e7,
      MUTED = 0xffa3afa3,
      ACCENT = 0xffd9e9b1;

  static int dp(Context c, float n) {
    return Math.round(c.getResources().getDisplayMetrics().density * n);
  }

  static GradientDrawable background(int color, float radius, Context c) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(c, radius));
    return d;
  }

  static TextView text(Context c, String value, float size, int color) {
    TextView t = new TextView(c);
    t.setText(value);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setFontFeatureSettings("kern");
    return t;
  }

  static TextView button(Context c, String value, boolean filled, Runnable click) {
    TextView t = text(c, value, 14, filled ? BG : TEXT);
    t.setGravity(Gravity.CENTER);
    t.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
    t.setTypeface(null, Typeface.BOLD);
    t.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(0x28d9e9b1), background(filled ? ACCENT : PANEL, 16, c), null));
    t.setMinHeight(dp(c, 48));
    t.setClickable(true);
    t.setFocusable(true);
    t.setOnClickListener(v -> click.run());
    return t;
  }

  static TextView iconButton(Context c, String icon, String label, Runnable click) {
    TextView t = button(c, "", false, click);
    UiIcon drawable = new UiIcon(icon, TEXT);
    drawable.setBounds(0, 0, dp(c, 24), dp(c, 24));
    t.setCompoundDrawables(drawable, null, null, null);
    t.setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12));
    t.setContentDescription(label);
    t.setTooltipText(label);
    return t;
  }

  static TextView action(Context c, String label, String icon, boolean filled, Runnable click) {
    TextView t = button(c, label, filled, click);
    UiIcon drawable = new UiIcon(icon, filled ? BG : TEXT);
    drawable.setBounds(0, 0, dp(c, 20), dp(c, 20));
    t.setCompoundDrawables(drawable, null, null, null);
    t.setCompoundDrawablePadding(dp(c, 8));
    t.setSingleLine(true);
    return t;
  }

  static TextView chip(Context c, String label, boolean selected, Runnable click) {
    TextView t = button(c, label, false, click);
    t.setTextSize(12);
    t.setMinHeight(dp(c, 44));
    t.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
    select(t, selected);
    return t;
  }

  static void select(TextView t, boolean selected) {
    t.setSelected(selected);
    t.setTextColor(selected ? BG : MUTED);
    t.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(0x28d9e9b1),
            background(selected ? ACCENT : PANEL, 22, t.getContext()),
            null));
  }

  static void info(Context c, String title, String message) {
    new AlertDialog.Builder(c)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton("Listo", null)
        .show();
  }

  static LinearLayout column(Context c) {
    LinearLayout l = new LinearLayout(c);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  static LinearLayout row(Context c) {
    LinearLayout l = new LinearLayout(c);
    l.setOrientation(LinearLayout.HORIZONTAL);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  static LinearLayout.LayoutParams match(int height, Context c) {
    return new LinearLayout.LayoutParams(-1, height < 0 ? height : dp(c, height));
  }

  static void gap(LinearLayout layout, int n) {
    View v = new View(layout.getContext());
    layout.addView(v, new LinearLayout.LayoutParams(1, dp(layout.getContext(), n)));
  }

  static void weight(LinearLayout row, View child) {
    row.addView(child, new LinearLayout.LayoutParams(0, -2, 1));
  }
}
