package io.local.rootward.shizuku;

import android.app.ActivityManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import io.github.rootleaf.ui.ThemePack;
import io.github.rootleaf.ui.PerformanceMode;

/** Shared detail-page chrome. Only the navigation controls use translucent material.
 *  Everything behind diagnostic text, warnings and plotted values stays solid. */
final class CareSurface {
  static final int BACK = 1, PALETTE = 2, REFRESH = 3, HEART = 4, CAPACITY = 5, DRIVER = 6,
      CALENDAR = 7, CLOCK = 8, GOAL = 9, SPEED = 10, TEMPERATURE = 11, COMPARE = 12,
      EXPORT = 13, ARCHIVE = 14, WARNING = 15;
  private CareSurface() {}

  static boolean isAcc(Context context) {
    String id = context.getPackageName();
    return "io.local.accpanel".equals(id) || "io.local.accpanel.preview".equals(id);
  }

  private static int dp(View v, int n) {
    return Math.round(v.getResources().getDisplayMetrics().density * n);
  }

  static void title(TextView label, ThemePack theme) {
    label.setTextColor(theme.ink);
    label.setTextSize(PerformanceMode.enabled(label.getContext()) ? 30 : Math.max(28, theme.titleSize));
    label.setTypeface(theme.titleFace);
    label.setLetterSpacing(-.018f);
    label.setPaddingRelative(dp(label, 4), 0, dp(label, 4), dp(label, 4));
    if (Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
  }

  static void section(TextView label, ThemePack theme, int kind) {
    label.setTextSize(17);
    label.setTypeface(theme.titleFace);
    label.setTextColor(theme.ink);
    label.setCompoundDrawablePadding(dp(label, 8));
    label.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
    if (!PerformanceMode.enabled(label.getContext()))
      label.setCompoundDrawablesRelative(new Symbol(label, kind, 21, theme.accent), null, null, null);
    label.setPaddingRelative(0, dp(label, 1), 0, dp(label, 6));
    if (Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
  }

  static void card(View card, ThemePack theme, boolean prominent) {
    GradientDrawable panel = new GradientDrawable();
    boolean simple = PerformanceMode.enabled(card.getContext());
    panel.setCornerRadius(dp(card, simple ? 12 : Math.max(18, Math.min(theme.radius, 28))));
    panel.setColor(!simple && prominent ? theme.soft : theme.surface);
    if (!simple) panel.setStroke(1, (theme.rule & 0xffffff) | 0x85000000);
    card.setBackground(panel);
    card.setPadding(dp(card, 16), dp(card, 15), dp(card, 16), dp(card, 15));
  }

  static void styleButton(Button b, ThemePack theme, boolean onTint) {
    int dim = theme.muted;
    b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
        new int[]{dim, theme.accent}));
    b.setBackgroundTintList(null);
    GradientDrawable body = new GradientDrawable();
    boolean simple = PerformanceMode.enabled(b.getContext());
    body.setColor(!simple && onTint ? theme.surface : theme.soft);
    body.setCornerRadius(dp(b, simple ? 9 : 17));
    b.setBackground(new RippleDrawable(ColorStateList.valueOf((theme.accent & 0xffffff)
        | 0x32000000), body, null));
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setMinHeight(dp(b, 48));
    b.setMinimumHeight(dp(b, 48));
    b.setAllCaps(false);
    b.setSingleLine(false);
    b.setTextSize(15);
    b.setLetterSpacing(0);
    b.setGravity(Gravity.CENTER);
    b.setPaddingRelative(dp(b, 9), dp(b, 5), dp(b, 9), dp(b, 5));
  }

  static void icon(Button b, ThemePack theme, int kind) {
    if (PerformanceMode.enabled(b.getContext())) return;
    b.setCompoundDrawablesRelative(new Symbol(b, kind, 20, theme.accent), null, null, null);
    b.setCompoundDrawablePadding(dp(b, 6));
    b.setPaddingRelative(dp(b, 15), dp(b, 5), dp(b, 15), dp(b, 5));
  }

  static void bar(LinearLayout toolbar, ThemePack theme, Button back, Button refresh, Button picker) {
    toolbar.removeAllViews();
    toolbar.setGravity(Gravity.CENTER_VERTICAL);
    toolbar.setBaselineAligned(false);
    toolbar.setPadding(dp(toolbar, 14), dp(toolbar, 5), dp(toolbar, 14), dp(toolbar, 5));
    toolbar.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
      @Override public void onLayoutChange(View v, int l, int t, int r, int b,
          int oldL, int oldT, int oldR, int oldB) {
        v.removeOnLayoutChangeListener(this);
        int inset = Math.max(dp(v, 14), (r - l - dp(v, 720)) / 2);
        if (v.getPaddingLeft() != inset) v.setPadding(inset, dp(v, 5), inset, dp(v, 5));
      }
    });
    Configuration config = toolbar.getResources().getConfiguration();
    boolean tight = config.screenWidthDp < (refresh == null ? 286 : 395) * config.fontScale;
    boolean terse = config.screenWidthDp < (refresh == null ? 206 : 276) * config.fontScale;
    Context c = toolbar.getContext();
    boolean simple = PerformanceMode.enabled(c);
    boolean solid = simple;
    if (simple) {
      toolbar.setBackgroundColor(theme.surface);
      toolbar.setElevation(0f);
    } else {
      ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
      AccessibilityManager access = (AccessibilityManager) c.getSystemService(Context.ACCESSIBILITY_SERVICE);
      solid = !toolbar.isHardwareAccelerated() && toolbar.isAttachedToWindow()
          || am != null && am.isLowRamDevice() || access != null && access.isTouchExplorationEnabled();
    }
    nav(back, theme, BACK, tight, terse, solid, simple);
    nav(picker, theme, PALETTE, tight, terse, solid, simple);
    toolbar.addView(back, new LinearLayout.LayoutParams(-2, -2));
    toolbar.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
    if (refresh != null) {
      nav(refresh, theme, REFRESH, tight, terse, solid, simple);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
      lp.setMarginEnd(dp(toolbar, 7));
      toolbar.addView(refresh, lp);
    }
    toolbar.addView(picker, new LinearLayout.LayoutParams(-2, -2));
  }

  private static void nav(Button button, ThemePack theme, int kind, boolean tight,
      boolean terse, boolean solid, boolean simple) {
    styleButton(button, theme, false);
    GradientDrawable lens = new GradientDrawable();
    if (solid) lens.setColor(theme.surface);
    else {
      lens.setOrientation(GradientDrawable.Orientation.TL_BR);
      lens.setColors(new int[]{(theme.surface & 0xffffff) | 0xf9000000,
          (theme.surface & 0xffffff) | 0xc9000000, (theme.soft & 0xffffff) | 0xdf000000});
      button.setElevation(dp(button, 1));
    }
    if (simple) {
      button.setElevation(0);
      button.setStateListAnimator(null);
    } else {
      lens.setCornerRadius(dp(button, 44));
      lens.setStroke(Math.max(1, dp(button, 1)), (theme.rule & 0xffffff) | 0x8c000000);
    }
    button.setBackground(new RippleDrawable(ColorStateList.valueOf((theme.accent & 0xffffff)
        | 0x38000000), lens, null));
    button.setPadding(dp(button, 12), 0, dp(button, 12), 0);
    button.setMinWidth(dp(button, 48));
    button.setMinimumWidth(dp(button, 48));
    if (terse) {
      if (button.getContentDescription() == null) button.setContentDescription(button.getText());
      button.setText("");
      button.setPadding(dp(button, 13), 0, dp(button, 13), 0);
    }
    if ((!tight && (!simple || kind == BACK)) || terse) {
      button.setCompoundDrawablesRelative(new Symbol(button, kind, terse ? 22 : 18, theme.accent), null, null, null);
      button.setCompoundDrawablePadding(terse ? 0 : dp(button, 5));
    } else {
      button.setCompoundDrawablesRelative(null, null, null, null);
    }
  }

  static void warning(TextView view, ThemePack theme, boolean active) {
    if (active) {
      boolean dark = (view.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
          == Configuration.UI_MODE_NIGHT_YES;
      int ink = dark ? 0xffffe4c4 : 0xff6c3000;
      GradientDrawable fill = new GradientDrawable();
      fill.setCornerRadius(dp(view, 14));
      fill.setColor(dark ? 0xff482813 : 0xffffedce);
      view.setTextColor(ink);
      view.setBackground(fill);
      view.setCompoundDrawablePadding(dp(view, 8));
      view.setCompoundDrawablesRelative(new Symbol(view, WARNING, 20, ink), null, null, null);
      view.setPadding(dp(view, 12), dp(view, 9), dp(view, 12), dp(view, 9));
      view.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    } else {
      view.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
      view.setCompoundDrawablesRelative(null, null, null, null);
      view.setTextColor(theme.ink);
      view.setBackground(null);
      view.setPadding(0, dp(view, 3), 0, dp(view, 5));
    }
  }

  /** Original 24-unit line symbols; geometry is cached, with no per-frame allocation. */
  private static final class Symbol extends Drawable {
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path path = new Path();
    final float scale;
    Symbol(View v, int kind, int size, int color) {
      int pixels = dp(v, size);
      setBounds(0, 0, pixels, pixels);
      scale = pixels / 24f;
      paint.setColor(color);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeCap(Paint.Cap.ROUND);
      paint.setStrokeJoin(Paint.Join.ROUND);
      paint.setStrokeWidth(2f);
      switch (kind) {
        case BACK: line(15,4,7,12,15,20); break;
        case PALETTE:
          path.moveTo(13,21); path.cubicTo(-2,21,0,3,12,3); path.cubicTo(22,3,24,16,17,15);
          path.cubicTo(9,13,18,21,13,21);
          dot(7,11); dot(11,7.5f); dot(16,9); break;
        case REFRESH:
          path.addArc(4,4,20,20,-48,291); line(9,2,10,8,4,8); break;
        case HEART:
          path.moveTo(12,21); path.cubicTo(-8,9,7,-2,12,7);
          path.cubicTo(17,-2,32,9,12,21); line(6,12,9,12,11,9,13,15,15,12,18,12); break;
        case CAPACITY:
          line(3,4,3,20,21,20); line(7,14,11,10,14,12,20,5); break;
        case DRIVER:
          path.addRoundRect(2.5f,6,19,18,3,3,Path.Direction.CW); line(22,10,22,14);
          line(12,8,9,12,13,12,10,16); break;
        case CALENDAR:
          path.addRoundRect(3,5,21,21,3,3,Path.Direction.CW);
          line(8,3,8,7); line(16,3,16,7); line(3,10,21,10); dot(8,15); dot(13,15); break;
        case CLOCK: circle(12,12,9); line(12,6,12,12,16,14); break;
        case GOAL: circle(12,12,9); circle(12,12,5); dot(12,12); break;
        case SPEED: path.addArc(3,5,21,23,150,240); line(12,14,16,9); dot(12,14); break;
        case TEMPERATURE:
          path.moveTo(9,5); path.cubicTo(9,1,15,1,15,5); path.lineTo(15,13);
          path.cubicTo(21,22,3,24,9,13); path.close(); line(12,9,12,17); break;
        case COMPARE: line(3,8,20,8,16,4); line(21,16,4,16,8,20); break;
        case EXPORT: line(4,11,4,20,20,20,20,11); line(12,14,12,3); line(7,8,12,3,17,8); break;
        case ARCHIVE:
          path.addRoundRect(3,4,21,9,1,1,Path.Direction.CW); line(5,10,5,20,19,20,19,10);
          line(10,13,14,13); break;
        default: line(12,3,22,21,2,21,12,3); line(12,9,12,13); dot(12,17);
      }
    }
    private void line(float... a) {
      path.moveTo(a[0], a[1]);
      for (int i = 2; i < a.length; i += 2) path.lineTo(a[i], a[i + 1]);
    }
    private void circle(float x, float y, float radius) { path.addCircle(x,y,radius,Path.Direction.CW); }
    private void dot(float x, float y) { circle(x,y,.46f); }
    @Override public void draw(Canvas c) {
      int count = c.save();
      c.scale(scale, scale);
      c.drawPath(path, paint);
      c.restoreToCount(count);
    }
    @Override public void setAlpha(int a) { paint.setAlpha(a); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
  }
}
