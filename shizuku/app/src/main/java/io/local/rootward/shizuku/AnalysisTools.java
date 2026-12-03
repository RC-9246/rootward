package io.local.rootward.shizuku;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.CancellationSignal;
import android.text.InputFilter;
import android.widget.EditText;
import io.local.rootward.analysis.DeviceDiagnostics;
import java.text.DateFormat;
import java.util.Date;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public final class AnalysisTools {
  private interface Result<T> {
    void accept(T result);
  }

  private static final Executor IO = Executors.newSingleThreadExecutor();

  static void show(Activity a) {
    show(a, null);
  }

  public static void show(Activity a, DeviceDiagnostics.WakeSource wakeSource) {
    new AlertDialog.Builder(a)
        .setTitle("养护分析")
        .setItems(
            new String[] {"容量月报与换电记录", "夜间待机诊断", "充电配件对比", "部件能耗对比"},
            (d, which) -> {
              switch (which) {
                case 0:
                  history(a);
                  break;
                case 1:
                  DeviceDiagnostics.showNight(a, wakeSource);
                  break;
                case 2:
                  pick(a, System.currentTimeMillis(), Long.MAX_VALUE, null);
                  break;
                case 3:
                  DeviceDiagnostics.showPower(a);
                  break;
              }
            })
        .setNegativeButton("关闭", null)
        .show();
  }

  private interface Task<T> {
    T run(Archive db);
  }

  private static <T> void query(Activity a, Task<T> task, Result<T> success) {
    IO.execute(
        () -> {
          try (Archive db = new Archive(a.getApplicationContext())) {
            T result = task.run(db);
            a.runOnUiThread(
                () -> {
                  if (!a.isFinishing() && !a.isDestroyed()) success.accept(result);
                });
          } catch (RuntimeException e) {
            a.runOnUiThread(
                () -> {
                  if (!a.isFinishing() && !a.isDestroyed()) message(a, "养护分析", "无法读取或保存本机记录，请重试。");
                });
          }
        });
  }

  private static void message(Activity a, String title, String text) {
    new AlertDialog.Builder(a)
        .setTitle(title)
        .setMessage(text)
        .setPositiveButton("关闭", null)
        .show();
  }

  public static final int EXPORT_HISTORY = 694;

  public static void saveHistory(Activity a, android.net.Uri target) {
    IO.execute(
        () -> {
          String message;
          try (Archive db = new Archive(a.getApplicationContext());
              java.io.OutputStream out = a.getContentResolver().openOutputStream(target, "wt")) {
            if (out == null) throw new java.io.IOException();
            LongTerm.exportCsv(db.getReadableDatabase(), out);
            message = "容量与换电记录已导出。";
          } catch (java.io.IOException | RuntimeException problem) {
            message = "未完成导出，请检查文件位置和可用空间。";
          }
          String result = message;
          a.runOnUiThread(
              () -> {
                if (!a.isFinishing() && !a.isDestroyed()) message(a, "容量记录", result);
              });
        });
  }

  private static void chooseHistoryFile(Activity a) {
    android.content.Intent file =
        new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(android.content.Intent.CATEGORY_OPENABLE)
            .setType("text/csv")
            .putExtra(android.content.Intent.EXTRA_TITLE, "Rootward-capacity.csv");
    try {
      a.startActivityForResult(file, EXPORT_HISTORY);
    } catch (android.content.ActivityNotFoundException e) {
      message(a, "容量记录", "系统未提供文件选择器。");
    }
  }

  private static void history(Activity a) {
    query(
        a,
        db -> LongTerm.report(db.getReadableDatabase()),
        text ->
            new AlertDialog.Builder(a)
                .setTitle("容量月报与换电记录")
                .setMessage(text)
                .setNegativeButton("导出 CSV", (d, w) -> chooseHistoryFile(a))
                .setPositiveButton("关闭", null)
                .setNeutralButton(
                    "标记刚更换电池",
                    (dlg, w) ->
                        new AlertDialog.Builder(a)
                            .setTitle("从现在起单独统计新电池？")
                            .setMessage("原电池的月份和样本量会保留。之后取得的读数归入新电池。")
                            .setPositiveButton(
                                "确认已更换",
                                (di, i) ->
                                    query(
                                        a,
                                        db -> {
                                          LongTerm.replace(
                                              db.getWritableDatabase(), System.currentTimeMillis());
                                          return true;
                                        },
                                        ok -> history(a)))
                            .setNegativeButton("取消", null)
                            .show())
                .show());
  }

  private static final class Choice {
    final SessionSeries.Span span;
    final String tag;

    Choice(SessionSeries.Span span, String tag) {
      this.span = span;
      this.tag = tag;
    }

    String label() {
      return (tag.isEmpty() ? "未标记配件" : tag)
          + " · "
          + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
              .format(new Date(span.first.time))
          + " · "
          + span.levels();
    }
  }

  private static void pick(Activity a, long until, long before, Choice first) {
    query(
        a,
        db -> {
          SessionSeries.Page page =
              db.sessionPage(
                  until, before, SessionSeries.Filter.CONNECTED, new CancellationSignal());
          java.util.ArrayList<Choice> all = new java.util.ArrayList<>();
          for (SessionSeries.Span span : page.spans) all.add(new Choice(span, db.accessory(span)));
          if (page.hasOlder) all.add(null);
          return all;
        },
        all -> {
          if (all.isEmpty()) {
            message(a, "充电配件对比", "尚无接电记录。启用记录后，给两段采样标记所用充电器或线材。");
            return;
          }
          String[] labels = new String[all.size()];
          for (int i = 0; i < labels.length; i++)
            labels[i] = all.get(i) == null ? "查看更早记录" : all.get(i).label();
          new AlertDialog.Builder(a)
              .setTitle(first == null ? "选择第一段接电记录" : "选择第二段接电记录")
              .setItems(
                  labels,
                  (d, index) -> {
                    Choice selected = all.get(index);
                    if (selected == null) {
                      pick(a, until, all.get(index - 1).span.first.id, first);
                      return;
                    }
                    if (first != null && selected.span.first.id == first.span.first.id) {
                      message(a, "充电配件对比", "请选择不同的接电记录。");
                      return;
                    }
                    EditText name = new EditText(a);
                    name.setSingleLine();
                    name.setHint("例如 办公桌的充电头与原装线");
                    name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(60)});
                    name.setText(selected.tag);
                    new AlertDialog.Builder(a)
                        .setTitle("标记本段使用的配件")
                        .setView(name)
                        .setPositiveButton(
                            first == null ? "选择第二段" : "比较相同条件",
                            (di, w) -> {
                              Choice chosen =
                                  new Choice(selected.span, name.getText().toString().trim());
                              query(
                                  a,
                                  db -> {
                                    db.labelAccessory(chosen.span, chosen.tag);
                                    if (first == null) return "";
                                    AccessoryTrial one = db.trial(first.span),
                                        two = db.trial(chosen.span);
                                    return one.compare(
                                        two,
                                        first.tag.isEmpty() ? "第一段" : first.tag,
                                        chosen.tag.isEmpty() ? "第二段" : chosen.tag);
                                  },
                                  result -> {
                                    if (first == null) pick(a, until, Long.MAX_VALUE, chosen);
                                    else message(a, "充电配件对比", result);
                                  });
                            })
                        .setNegativeButton("取消", null)
                        .show();
                  })
              .setNegativeButton("关闭", null)
              .show();
        });
  }
}
