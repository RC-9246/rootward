package io.local.rootward.shizuku;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.database.sqlite.SQLiteException;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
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
  private final int normalWidth;
  private final long until = System.currentTimeMillis();
  private final SimpleDateFormat clock = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA);
  private final ArrayDeque<Long> pages = new ArrayDeque<>();
  private SessionSeries.Filter filter = SessionSeries.Filter.ALL;
  private SessionSeries.Metric metric = SessionSeries.Metric.LEVEL;
  private SessionSeries.Page page;
  private int request;
  private CancellationSignal pending;
  private boolean comparing;
  private int picking;
  private final SessionSeries.Span[] selected = new SessionSeries.Span[2];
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
    normalWidth = dialog.getWindow().getAttributes().width;
    dialog.setOnDismissListener(d -> cancelRead());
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
    boolean switched = detail != isDetail;
    detail = isDetail;
    if (dialog.getWindow().getAttributes().width != normalWidth)
      dialog.getWindow().setLayout(normalWidth, -2);
    body.removeAllViews();
    scroll.scrollTo(0, 0);
    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(isDetail ? View.VISIBLE : View.GONE);
    if (switched) io.github.rootleaf.ui.UiMotion.enter(scroll, isDetail ? 1 : -1);
  }
  private void cancelRead() {
    request++;
    if (pending != null) { pending.cancel(); pending = null; }
  }
  private interface Query<T> { T run(Archive archive, CancellationSignal signal); }
  private interface Result<T> { void show(T value); }
  private <T> void load(boolean isDetail, Query<T> query, Result<T> render) {
    reset(isDetail);
    cancelRead();
    int token = request;
    CancellationSignal signal = new CancellationSignal();
    pending = signal;
    label("正在读取本机记录…");
    reader.execute(() -> {
      if (signal.isCanceled()) return;
      try (Archive db = new Archive(context)) {
        T result = query.run(db, signal);
        activity.runOnUiThread(() -> { if (current(token)) { pending = null; render.show(result); } });
      } catch (OperationCanceledException cancelled) {
        // The user closed the dialog or requested a different page.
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
    load(false, (db, signal) -> db.sessionPage(until, before, selection, signal), result -> {
      page = result;
      showList();
    });
  }
  private void showList() {
    cancelRead();
    reset(false);
    selectionControls();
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
        String tag = comparing ? selectedTag(span) : "";
        button(tag + clock(span.first.time) + "　" + span.first.source() + "\n" + span.levels() + "　"
            + UsageWindow.duration(span.last.time - span.first.time), () -> {
              if (comparing) select(span); else samples(span, span.first.id);
            });
      }
      if (page.hasOlder) button("更早的记录", () -> {
        pages.push(page.spans.get(page.spans.size() - 1).first.id);
        list();
      });
    }
    if (pages.size() > 1) button("更新的记录", () -> { pages.pop(); list(); });
  }
  private String selectionName(int slot) { return slot == 0 ? "第一段" : "第二段"; }
  private String identify(SessionSeries.Span span) {
    return clock(span.first.time) + " 至 " + clock(span.last.time) + " · " + span.first.source();
  }
  private boolean same(SessionSeries.Span a, SessionSeries.Span b) {
    return a != null && b != null && a.first.id == b.first.id && a.first.time == b.first.time
        && a.first.segment == b.first.segment;
  }
  private String selectedTag(SessionSeries.Span span) {
    for (int i = 0; i < 2; i++) if (same(selected[i], span)) return "已选" + selectionName(i) + "　";
    return "";
  }
  private void endComparison() {
    comparing = false;
    selected[0] = selected[1] = null;
    showList();
  }
  private void selectionControls() {
    if (!comparing) {
      button("比较两段记录", () -> { comparing = true; picking = 0; showList(); });
      return;
    }
    StringBuilder choices = new StringBuilder("请选择").append(selectionName(picking)).append("，可以筛选或翻页。");
    for (int i = 0; i < 2; i++) {
      choices.append("\n").append(selectionName(i)).append(" · ")
          .append(selected[i] == null ? "待选" : identify(selected[i]));
    }
    label(choices.toString());
    if (selected[0] != null && selected[1] != null) button("查看比较结果", this::comparison);
    button("退出比较", this::endComparison);
  }
  private void select(SessionSeries.Span span) {
    if (same(span, selected[1 - picking])) {
      android.widget.Toast.makeText(activity, "请选择另一段记录", android.widget.Toast.LENGTH_SHORT).show();
      return;
    }
    selected[picking] = span;
    if (selected[0] != null && selected[1] != null) comparison();
    else { picking = 1 - picking; showList(); }
  }

  private void comparison() {
    reset(true);
    dialog.getWindow().setLayout(-1, -2);
    label("两段记录对比");
    button("更换第一段", () -> { picking = 0; showList(); });
    button("更换第二段", () -> { picking = 1; showList(); });
    SessionSeries.Span a = selected[0], b = selected[1];
    comparisonRow("观测时段和电源", identify(a), identify(b));
    comparisonRow("有效覆盖", SessionStats.elapsed(a.stats.duration), SessionStats.elapsed(b.stats.duration));
    comparisonRow("电量范围", a.stats.range(), b.stats.range());
    comparisonRow("最高电池温度", SessionSeries.Metric.TEMP.display(a.peak == SessionSeries.UNKNOWN ? Double.NaN : a.peak / 10d),
        SessionSeries.Metric.TEMP.display(b.peak == SessionSeries.UNKNOWN ? Double.NaN : b.peak / 10d));
    comparisonRow("平均电池净电流", a.stats.current(), b.stats.current());
    comparisonRow("平均电池净功率", a.stats.power(), b.stats.power());
    comparisonRow("可交互时的电量变化速度", a.stats.interactive.describe(), b.stats.interactive.describe());
    comparisonRow("非交互时的电量变化速度", a.stats.noninteractive.describe(), b.stats.noninteractive.describe());
    label("电流与功率取相邻有效样本两端的平均值，按间隔时长加权。正值表示流入电池。功率还需要同一时刻的电池电压。"
        + "电量速度只统计两端交互状态相同且电量有效的区间。缺报、断档或只有一个样本时，该区间不参与平均。");
    button("退出比较", this::endComparison);
  }

  private void comparisonRow(String title, String first, String second) {
    TextView heading = label(title);
    heading.setPadding(0, dp(12), 0, dp(2));
    heading.setTypeface(null, android.graphics.Typeface.BOLD);
    if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
    LinearLayout row = new LinearLayout(activity);
    body.addView(row);
    for (int i = 0; i < 2; i++) {
      TextView v = new TextView(activity);
      v.setTextSize(16);
      v.setText(selectionName(i) + "　" + (i == 0 ? first : second));
      row.addView(v, new LinearLayout.LayoutParams(-1, -2));
    }
    row.setOrientation(LinearLayout.VERTICAL);
    row.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
      boolean wide = r - l >= dp(520) * activity.getResources().getConfiguration().fontScale;
      int target = wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL;
      if (row.getOrientation() == target) return;
      row.setOrientation(target);
      for (int i = 0; i < row.getChildCount(); i++) {
        row.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 1 : 0));
      }
    });
  }
  private void samples(SessionSeries.Span span, long fromId) {
    load(true, (db, signal) -> db.sessionSamples(span, fromId, signal), values -> draw(span, values, 0));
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
