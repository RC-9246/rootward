package io.local.rootward.shizuku;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.widget.SeekBar;
import java.util.List;

final class SessionPlot extends View {
  private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final List<SessionSeries.Sample> samples;
  private final SessionSeries.Metric metric;
  private final SeekBar selector;
  final double low, high;
  private final float inset;

  SessionPlot(Context context, List<SessionSeries.Sample> samples, SessionSeries.Metric metric, SeekBar selector) {
    super(context);
    this.samples = samples;
    this.metric = metric;
    this.selector = selector;
    inset = 8 * getResources().getDisplayMetrics().density;
    double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
    for (SessionSeries.Sample sample : samples) {
      double value = metric.value(sample);
      if (!Double.isNaN(value)) { min = Math.min(min, value); max = Math.max(max, value); }
    }
    low = min;
    high = max;
    setContentDescription(metric.label + "随时间变化，下面的滑杆可逐点读取");
    setClickable(true);
  }

  private float x(int index) {
    long start = samples.get(0).time;
    long duration = samples.get(samples.size() - 1).time - start;
    return duration <= 0 ? getWidth() / 2f
        : inset + (float)((samples.get(index).time - start) / (double)duration) * (getWidth() - 2 * inset);
  }

  @Override protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    int grid = getContext().getColor(R.color.chart_grid);
    pen.setColor(grid);
    pen.setStrokeWidth(inset / 5);
    canvas.drawLine(inset, inset, getWidth() - inset, inset, pen);
    canvas.drawLine(inset, getHeight() - inset, getWidth() - inset, getHeight() - inset, pen);
    float marker = x(selector.getProgress());
    canvas.drawLine(marker, 0, marker, getHeight(), pen);
    float previousX = 0, previousY = Float.NaN;
    pen.setColor(getContext().getColor(R.color.chart_line));
    pen.setStrokeWidth(inset / 3);
    for (int i = 0; i < samples.size(); i++) {
      double value = metric.value(samples.get(i));
      if (Double.isNaN(value)) { previousY = Float.NaN; continue; }
      float y = high == low ? getHeight() / 2f
          : inset + (float)((high - value) / (high - low)) * (getHeight() - 2 * inset);
      float x = x(i);
      if (!Float.isNaN(previousY)) canvas.drawLine(previousX, previousY, x, y, pen);
      canvas.drawCircle(x, y, i == selector.getProgress() ? inset / 1.6f : inset / 4, pen);
      previousX = x;
      previousY = y;
    }
  }

  @Override public boolean onTouchEvent(MotionEvent event) {
    if (event.getActionMasked() == MotionEvent.ACTION_UP) {
      int nearest = 0;
      for (int i = 1; i < samples.size(); i++) {
        if (Math.abs(x(i) - event.getX()) < Math.abs(x(nearest) - event.getX())) nearest = i;
      }
      selector.setProgress(nearest);
      performClick();
    }
    return true;
  }

  @Override public boolean performClick() { super.performClick(); return true; }
}
