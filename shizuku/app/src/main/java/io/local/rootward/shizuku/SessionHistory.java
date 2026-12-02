package io.local.rootward.shizuku;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.database.sqlite.SQLiteException;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class SessionHistory {
  private static final ExecutorService reader = Executors.newSingleThreadExecutor();
  private final Activity activity;
  private final Context context;
  private final LinearLayout body;
  private final ScrollView scroll;
  private final AlertDialog dialog;
  private final long until = System.currentTimeMillis();
  private final SimpleDateFormat clock = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA);
  private final ArrayDeque<Long> pages = new ArrayDeque<>();
  private SessionSeries.Filter filter = SessionSeries.Filter.ALL;
  private SessionSeries.Metric metric = SessionSeries.Metric.LEVEL;
  private SessionSeries.Page page;
  private int request;
  private boolean detail;

  static void open(Activity activity) { new SessionHistory(activity).list(); }

  private SessionHistory(Activity activity) {
    this.activity = activity;
    context = activity.getApplicationContext();
    pages.push(Long.MAX_VALUE);
    body = new LinearLayout(activity);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(dp(16), dp(4), dp(16), dp(12));
    scroll = DisplayLayout.scrollForm(body);
    dialog = new AlertDialog.Builder(activity).setTitle("单段电池曲线").setView(scroll)
        .setNegativeButton("关闭", null).setNeutralButton("返回列表", null).create();
    dialog.show();
    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> showList());
    dialog.setOnKeyListener((d, key, event) -> {
      if (key != android.view.KeyEvent.KEYCODE_BACK || !detail) return false;
      if (event.getAction() == android.view.KeyEvent.ACTION_UP) showList();
      return true;
    });
  }

  private int dp(int n) { return Math.round(n * activity.getResources().getDisplayMetrics().density); }
  private String clock(long time) { return clock.format(new Date(time)); }
  private TextView label(String text) {
    TextView view = new TextView(activity);
    view.setTextSize(16);
    view.setText(text);
    body.addView(view);
    return view;
  }
  private void button(String text, Runnable click) {
    Button button = new Button(activity);
    button.setAllCaps(false);
    button.setSingleLine(false);
    button.setMaxLines(Integer.MAX_VALUE);
    button.setText(text);
    button.setMinHeight(dp(48));
    button.setOnClickListener(v -> click.run());
    body.addView(button);
  }
  private void reset(boolean isDetail) {
    detail = isDetail;
    body.removeAllViews();
    scroll.scrollTo(0, 0);
    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(isDetail ? View.VISIBLE : View.GONE);
  }
  private interface Query<T> { T run(Archive archive); }
  private interface Result<T> { void show(T value); }
  private <T> void load(boolean isDetail, Query<T> query, Result<T> render) {
    reset(isDetail);
    int token = ++request;
    label("正在读取本机记录…");
    reader.execute(() -> {
      try (Archive db = new Archive(context)) {
        T result = query.run(db);
        activity.runOnUiThread(() -> { if (current(token)) render.show(result); });
      } catch (SQLiteException e) {
        activity.runOnUiThread(() -> {
          if (current(token)) { reset(isDetail); label("暂时无法读取本机记录。"); button("重新读取列表", this::list); }
        });
      }
    });
  }
  private boolean current(int token) {
    return request == token && dialog.isShowing() && !activity.isDestroyed() && !activity.isFinishing();
  }
  private void list() {
    long before = pages.peek();
    SessionSeries.Filter selection = filter;
    load(false, db -> db.sessionPage(until, before, selection), result -> {
      page = result;
      showList();
    });
  }
  private void showList() {
    ++request;
    reset(false);
    button("筛选 · " + filter.label, () -> new AlertDialog.Builder(activity).setTitle("电源筛选")
        .setItems(new String[]{"全部电源", "仅接电", "仅离电"}, (d, which) -> {
          filter = SessionSeries.Filter.values()[which];
          pages.clear(); pages.push(Long.MAX_VALUE); list();
        }).show());
    if (page == null || page.spans.isEmpty()) {
      label("近 30 天没有符合筛选条件的记录。开启「开始记录与提醒」后会保存样本。");
    } else {
      label("近 30 天 · 第 " + pages.size() + " 页。电源变化、服务重启、时钟回拨或超过 150 秒的缺测会另起一段。");
      for (SessionSeries.Span span : page.spans) {
        button(clock(span.first.time) + "　" + span.first.source() + "\n" + span.levels() + "　"
            + UsageWindow.duration(span.last.time - span.first.time), () -> samples(span, span.first.id));
      }
      if (page.hasOlder) button("更早的记录", () -> {
        pages.push(page.spans.get(page.spans.size() - 1).first.id);
        list();
      });
    }
    if (pages.size() > 1) button("更新的记录", () -> { pages.pop(); list(); });
  }
  private void samples(SessionSeries.Span span, long fromId) {
    load(true, db -> db.sessionSamples(span, fromId), values -> draw(span, values, 0));
  }

  private void draw(SessionSeries.Span span, ArrayList<SessionSeries.Sample> points, int selected) {
    reset(true);
    label(span.first.source() + "　" + span.levels() + "\n" + clock(span.first.time) + " 至 " + clock(span.last.time)
        + "\n" + span.count + " 个样本　覆盖 " + UsageWindow.duration(span.last.time - span.first.time));
    if (points.isEmpty()) { label("该段样本已过期，请重新打开历史。"); return; }
    if (span.peak != SessionSeries.UNKNOWN) label("最高温度 " + SessionSeries.Metric.TEMP.display(span.peak / 10d));
    if (span.first.charge > 0 && span.last.charge > 0)
      label(String.format(Locale.CHINA, "剩余电荷净变化 %+.1f mAh", (span.last.charge - (long)span.first.charge) / 1000d));
    SessionSeries.Sample first = points.get(0), last = points.get(points.size()-1);
    label("本页 " + clock(first.time) + " 至 " + clock(last.time));
    SeekBar seek = new SeekBar(activity);
    seek.setMax(points.size() - 1); seek.setProgress(selected);
    button("曲线 · " + metric.label, () -> new AlertDialog.Builder(activity).setTitle("查看指标")
        .setItems(new String[]{"电量", "温度", "电池端电流"}, (d, which) -> {
          metric = SessionSeries.Metric.values()[which]; draw(span, points, seek.getProgress());
        }).show());
    SessionPlot chart = new SessionPlot(activity, points, metric, seek);
    if (Double.isInfinite(chart.low)) label("本页未上报" + metric.label);
    else {
      label("纵轴 " + metric.display(chart.low) + " 至 " + metric.display(chart.high) + "　横轴为采样时间");
      body.addView(chart, new LinearLayout.LayoutParams(-1, dp(136)));
    }
    TextView info = label("");
    Runnable inspect = () -> {
      int index = seek.getProgress();
      SessionSeries.Sample p = points.get(index);
      String screen = p.interactive == 1 ? "可交互" : p.interactive == 0 ? "非交互" : "交互状态未知";
      info.setText(clock(p.time) + "　" + (index + 1) + "/" + points.size()
          + "\n电量 " + SessionSeries.Metric.LEVEL.display(SessionSeries.Metric.LEVEL.value(p))
          + "　温度 " + SessionSeries.Metric.TEMP.display(SessionSeries.Metric.TEMP.value(p))
          + "\n电池端电流 " + SessionSeries.Metric.CURRENT.display(SessionSeries.Metric.CURRENT.value(p))
          + "\n" + p.state() + " · " + screen);
      seek.setContentDescription("选择采样点，" + info.getText());
      chart.invalidate();
    };
    inspect.run();
    seek.setMinimumHeight(dp(48));
    seek.setEnabled(points.size() > 1);
    seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar bar, int value, boolean user) { inspect.run(); }
      public void onStartTrackingTouch(SeekBar bar) {}
      public void onStopTrackingTouch(SeekBar bar) {}
    });
    body.addView(seek);
    if (first.id > span.first.id) button("上一页样本", () -> samples(span, first.id - SessionSeries.BATCH));
    if (last.id < span.last.id) button("下一页样本", () -> samples(span, last.id + 1));
    int pos = page.spans.indexOf(span);
    if (pos > 0) button("更新一段", () -> openSpan(pos - 1));
    if (pos + 1 < page.spans.size()) button("更早一段", () -> openSpan(pos + 1));
  }
  private void openSpan(int pos) {
    SessionSeries.Span span = page.spans.get(pos);
    samples(span, span.first.id);
  }
}
