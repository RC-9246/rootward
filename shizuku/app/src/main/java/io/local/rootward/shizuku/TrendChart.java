package io.local.rootward.shizuku;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.SeekBar;
import android.widget.FrameLayout;
import io.github.rootleaf.ui.PerformanceMode;
import io.github.rootleaf.ui.ThemePack;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** A time-proportional plot. The accompanying native slider also exposes every raw sample. */
final class TrendChart extends FrameLayout implements TrendHistory.PlotSink {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private Path trace;
  private final View graph, cursor;
  private final int guide;
  private final Plot[] plots = new Plot[TrendHistory.Metric.values().length];
  private final TrendHistory history;
  private final SeekBar seek;
  private final ThemePack theme;
  private final float density;
  private float[] dots = new float[32];
  private int dotCount, run;
  private float prevX, prevY;
  private final int slop;
  private int pointer = -1;
  private float startX, startY;
  private boolean dragging, showBothTimes;
  private TrendHistory.Metric metric;
  private double low, high;
  private float left, right, top, bottom;
  private String startText, endText, topText, bottomText;
  private boolean drawScale;

  TrendChart(Context context, TrendHistory history, ThemePack theme, SeekBar seek) {
    super(context);
    this.history = history;
    this.theme = theme;
    this.seek = seek;
    guide = PerformanceMode.enabled(context) ? theme.ink : theme.muted;
    // Keep the heavy trace on its own display list while the cursor moves.
    graph = new View(context) {
      @Override protected void onDraw(Canvas c) { drawGraph(c); }
    };
    cursor = new View(context) {
      @Override protected void onDraw(Canvas c) { drawCursor(c); }
    };
    addView(graph, new LayoutParams(-1, -1));
    addView(cursor, new LayoutParams(-1, -1));
    density = getResources().getDisplayMetrics().density;
    paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12,
        getResources().getDisplayMetrics()));
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeJoin(Paint.Join.ROUND);
    slop = ViewConfiguration.get(context).getScaledTouchSlop();
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  void setMetric(TrendHistory.Metric next) {
    if (metric == next) return;
    metric = next;
    TrendHistory.Range range = history.range(next);
    low = range.low;
    high = range.high;
    // Avoid stretching sub-display-precision noise into a full-height swing.
    double margin = metric == TrendHistory.Metric.POWER ? 0.05 : 0.5;
    if (metric == TrendHistory.Metric.LEVEL) margin = 1;
    if (range.count > 0 && high - low < margin * 2) {
      double center = (low + high) / 2;
      low = center - margin;
      high = center + margin;
      if (metric == TrendHistory.Metric.LEVEL) {
        low = Math.max(0, low);
        high = Math.min(100, high);
      }
    }
    setVisibility(range.count > 0 ? VISIBLE : GONE);
    prepare();
  }

  private float x(long time) {
    return history.end == history.start ? (left + right) / 2
        : left + (right - left) * ((time - history.start) / (float) (history.end - history.start));
  }

  private float y(double value) {
    return top + (bottom - top) * (float) ((high - value) / (high - low));
  }

  @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    super.onSizeChanged(w, h, oldW, oldH);
    java.util.Arrays.fill(plots, null);
    prepare();
  }

  // A chart owns one immutable history. Invalidate its small per-metric cache on resize.
  private final class Plot {
    final Path path = trace;
    final float[] points = dots;
    final int count = dotCount;
    final float x0 = left, x1 = right, y0 = top, y1 = bottom;
    final String hi = topText, lo = bottomText, start = startText, end = endText;
    final boolean scale = drawScale, both = showBothTimes;
    void restore() {
      trace = path; dots = points; dotCount = count;
      left = x0; right = x1; top = y0; bottom = y1;
      topText = hi; bottomText = lo; startText = start; endText = end;
      drawScale = scale; showBothTimes = both;
    }
  }

  // Rebuild geometry only for a new metric or size, never during scrubbing.
  private void prepare() {
    if (getWidth() == 0 || metric == null || Double.isNaN(low)) return;
    graph.invalidate();
    cursor.invalidate();
    Plot saved = plots[metric.ordinal()];
    if (saved != null) { saved.restore(); return; }
    topText = metric.display(high);
    bottomText = metric.display(low);
    float scale = Math.max(paint.measureText(topText), paint.measureText(bottomText));
    drawScale = scale < getWidth() * .39f;
    left = drawScale ? scale + 10 * density : 6 * density;
    right = getWidth() - 6 * density;
    top = paint.getTextSize() * .65f + 4 * density;
    bottom = getHeight() - paint.getTextSize() * 1.7f - 8 * density;
    long span = history.end - history.start;
    String format = span >= 86400000L ? "MM-dd HH:mm" : span < 60000L ? "HH:mm:ss" : "HH:mm";
    SimpleDateFormat clock = new SimpleDateFormat(format, Locale.ROOT);
    startText = clock.format(new Date(history.start));
    endText = clock.format(new Date(history.end));
    if (span >= 86400000L && paint.measureText(startText + endText) > right - left - 8 * density) {
      clock.applyPattern("MM-dd");
      startText = clock.format(new Date(history.start));
      endText = clock.format(new Date(history.end));
    }
    showBothTimes = history.start < history.end
        && paint.measureText(startText + endText) < right - left - 6 * density;
    trace = new Path();
    dots = new float[32];
    run = dotCount = 0;
    history.plot(metric, Math.round(right - left), this);
    if (run == 1) dot(prevX, prevY);
    plots[metric.ordinal()] = new Plot();
  }

  @Override public void vertex(int index, boolean startsLine) {
    if (startsLine) {
      if (run == 1) dot(prevX, prevY);
      run = 0;
    }
    SessionSeries.Sample p = history.point(index);
    prevX = x(p.time);
    prevY = y(metric.value(p));
    if (run++ == 0) trace.moveTo(prevX, prevY);
    else trace.lineTo(prevX, prevY);
  }

  private void dot(float px, float py) {
    if (dotCount == dots.length) dots = java.util.Arrays.copyOf(dots, dots.length * 2);
    dots[dotCount++] = px;
    dots[dotCount++] = py;
  }

  private void drawGraph(Canvas canvas) {
    if (metric == null || Double.isNaN(low) || topText == null) return;
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(guide);
    paint.setTextAlign(Paint.Align.RIGHT);
    float centerOffset = -(paint.ascent() + paint.descent()) / 2;
    if (drawScale) {
      canvas.drawText(topText, left - 10 * density, top + centerOffset, paint);
      canvas.drawText(bottomText, left - 10 * density, bottom + centerOffset, paint);
    }
    float baseline = getHeight() - paint.descent();
    if (showBothTimes) {
      canvas.drawText(endText, right, baseline, paint);
      paint.setTextAlign(Paint.Align.LEFT);
      canvas.drawText(startText, left, baseline, paint);
    } else {
      paint.setTextAlign(Paint.Align.CENTER);
      canvas.drawText(endText, (right + left) / 2, baseline, paint);
    }

    paint.setColor(theme.rule);
    paint.setStrokeWidth(density);
    for (int i = 0; i <= 4; i++) {
      float row = top + (bottom - top) * i / 4;
      canvas.drawLine(left, row, right, row, paint);
    }
    if (low < 0 && high > 0) {
      paint.setColor(guide);
      canvas.drawLine(left, y(0), right, y(0), paint);
      if (drawScale && Math.min(y(0) - top, bottom - y(0)) > paint.getFontSpacing()) {
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("0", left - 10 * density, y(0) + centerOffset, paint);
      }
    }
    paint.setStyle(Paint.Style.STROKE);
    paint.setColor(theme.accent);
    paint.setStrokeWidth(2.3f * density);
    canvas.drawPath(trace, paint);
    paint.setStrokeWidth(5 * density);
    canvas.drawPoints(dots, 0, dotCount, paint);
  }

  void moveCursor() { cursor.invalidate(); }

  private void drawCursor(Canvas canvas) {
    if (metric == null || Double.isNaN(low) || topText == null) return;
    SessionSeries.Sample selected = history.point(seek.getProgress());
    float marker = x(selected.time);
    paint.setStrokeWidth(1.2f * density);
    paint.setColor(guide);
    canvas.drawLine(marker, top, marker, bottom, paint);
    double value = metric.value(selected);
    if (!Double.isNaN(value)) {
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(theme.accent);
      canvas.drawCircle(marker, y(value), 6 * density, paint);
      paint.setColor(theme.surface);
      canvas.drawCircle(marker, y(value), 3 * density, paint);
    }
  }

  private void inspect(float touchX) {
    float fraction = Math.max(0, Math.min(1, (touchX - left) / Math.max(1, right - left)));
    long target = history.start + Math.round(fraction * (double) (history.end - history.start));
    int next = history.nearest(target);
    if (next != seek.getProgress()) seek.setProgress(next);
  }

  private void endDrag() {
    if (dragging && getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
    dragging = false;
    pointer = -1;
  }

  @Override public boolean onTouchEvent(MotionEvent event) {
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      endDrag();
      if (history.rows.isEmpty() || !isEnabled()) return false;
      pointer = event.getPointerId(0);
      startX = event.getX();
      startY = event.getY();
    } else if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1
        || pointer != event.getPointerId(0)) {
      endDrag();
    } else if (action == MotionEvent.ACTION_MOVE) {
      float dx = Math.abs(event.getX() - startX), dy = Math.abs(event.getY() - startY);
      if (!dragging && Math.max(dx, dy) > slop) {
        if (dy >= dx) {
          endDrag();
          return true;
        }
        dragging = true;
        getParent().requestDisallowInterceptTouchEvent(true);
      }
      if (dragging) inspect(event.getX());
    } else if (action == MotionEvent.ACTION_UP) {
      inspect(event.getX());
      if (!dragging) performClick();
      endDrag();
    }
    return true;
  }

  @Override public boolean performClick() {
    super.performClick();
    return true;
  }
}
